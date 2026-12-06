package dev.odinportal.lumen.home.media

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The background track from the APK's assets in a [MediaPlayer], looping. Fades step the player's volume on the main
 * thread (not an animator, so Android's animation scale never makes them instant). It holds audio focus while it plays:
 * another app taking focus pauses it until Lumen asks again ([play]); a short loss pauses it and a duck lowers it, both
 * until focus comes back. Main thread.
 */
class MediaPlayerAmbientPlayer(context: Context, private val assetPath: String = ASSET) : AmbientPlayer {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, main)
        .build()

    private var player: MediaPlayer? = null
    private var prepared = false

    /** Lumen wants it heard. */
    private var wanted = false
    private var focusHeld = false

    /** A short focus loss paused it; focus coming back resumes it. */
    private var transientLoss = false
    private var duck = 1f

    /** The gain asked for (0-1), before ducking, and the gain applied now. */
    private var target = 0f
    private var level = 0f
    private var fade: Runnable? = null

    override fun play(volume: Int) {
        wanted = true
        target = gainOf(volume)
        if (!focusHeld) {
            focusHeld = audioManager?.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            transientLoss = false
            duck = 1f
        }
        if (!focusHeld) return
        val active = player ?: create() ?: return
        if (!prepared) return
        start(active)
    }

    override fun setVolume(volume: Int) {
        target = gainOf(volume)
        if (wanted && audible()) fadeTo(target * duck, VOLUME_FADE_MS) {}
    }

    override fun pause() {
        wanted = false
        val active = player
        if (active == null || !audible()) {
            giveUpFocus()
            return
        }
        fadeTo(0f, FADE_OUT_MS) {
            if (!wanted) {
                active.pause()
                giveUpFocus()
            }
        }
    }

    override fun release() {
        wanted = false
        cancelFade()
        player?.release()
        player = null
        prepared = false
        giveUpFocus()
    }

    private fun create(): MediaPlayer? = try {
        MediaPlayer().also { created ->
            player = created
            prepared = false
            created.setAudioAttributes(attributes)
            app.assets.openFd(assetPath).use { fd -> created.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
            created.isLooping = true
            created.setVolume(0f, 0f)
            created.setOnPreparedListener {
                if (player !== created) return@setOnPreparedListener
                prepared = true
                if (wanted && focusHeld && !transientLoss) start(created)
            }
            created.setOnErrorListener { _, what, extra ->
                LumenLog.w(TAG, "background music failed ($what, $extra)")
                if (player === created) release()
                true
            }
            created.prepareAsync()
        }
    } catch (e: Exception) {
        LumenLog.w(TAG, "background music could not be loaded", error = e)
        player?.release()
        player = null
        null
    }

    private fun start(active: MediaPlayer) {
        if (transientLoss) return
        if (!active.isPlaying) {
            level = 0f
            active.setVolume(0f, 0f)
            active.start()
        }
        fadeTo(target * duck, FADE_IN_MS) {}
    }

    private fun onFocusChange(change: Int) {
        val active = player
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                duck = 1f
                val resume = transientLoss
                transientLoss = false
                if (wanted && active != null && prepared) {
                    if (resume) start(active) else fadeTo(target, VOLUME_FADE_MS) {}
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duck = DUCK
                if (wanted && audible()) fadeTo(target * duck, VOLUME_FADE_MS) {}
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                transientLoss = true
                if (active != null && audible()) fadeTo(0f, FOCUS_FADE_MS) { if (transientLoss) active.pause() }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                // another app's music: paused until Lumen asks for it again
                focusHeld = false
                transientLoss = false
                if (active != null && audible()) fadeTo(0f, FOCUS_FADE_MS) { if (!focusHeld) active.pause() }
            }
        }
    }

    private fun audible(): Boolean = prepared && player?.isPlaying == true

    private fun giveUpFocus() {
        if (!focusHeld) return
        focusHeld = false
        transientLoss = false
        audioManager?.abandonAudioFocusRequest(focusRequest)
    }

    private fun fadeTo(gain: Float, durationMs: Long, then: () -> Unit) {
        cancelFade()
        val from = level
        val startedAt = SystemClock.uptimeMillis()
        val step = object : Runnable {
            override fun run() {
                val active = player ?: return
                val t = ((SystemClock.uptimeMillis() - startedAt).toFloat() / durationMs).coerceIn(0f, 1f)
                level = from + (gain - from) * t
                active.setVolume(level, level)
                if (t < 1f) {
                    main.postDelayed(this, FADE_STEP_MS)
                } else {
                    fade = null
                    then()
                }
            }
        }
        fade = step
        step.run()
    }

    private fun cancelFade() {
        fade?.let(main::removeCallbacks)
        fade = null
    }

    companion object {
        private const val TAG = "LumenAmbient"
        const val ASSET = "third_party/music/selene-ost.ogg"

        /** As the game songs: in over 1.5 s, out over 0.8 s, so one hands over to the other with no hard cut. */
        const val FADE_IN_MS = 1_500L
        const val FADE_OUT_MS = 800L
        const val VOLUME_FADE_MS = 250L
        const val FOCUS_FADE_MS = 300L
        const val FADE_STEP_MS = 40L
        const val DUCK = 0.2f

        /** The music volume as the player's gain, linear like the songs' and the interface sounds'. */
        fun gainOf(volume: Int): Float = volume.coerceIn(0, 100) / 100f
    }
}
