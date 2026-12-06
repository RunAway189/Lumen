package dev.odinportal.lumen.home.launch

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/** Written with commit(): the record has to be on disk before the game is frozen, in case Lumen dies right after. */
class PrefsFrozenPackages(context: Context) : FrozenPackages {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun read(): Set<String> = prefs.getStringSet(KEY, null)?.toSet().orEmpty()

    @SuppressLint("ApplySharedPref")
    override fun write(packages: Set<String>) {
        prefs.edit().putStringSet(KEY, packages).commit()
    }

    private companion object {
        const val PREFS = "lumen_game_pause"
        const val KEY = "frozen_packages"
    }
}

/** Selene mutes the paused game; on Android Lumen takes audio focus from it and gives it back on resume. */
class AndroidPauseAudio(context: Context) : PauseAudio {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener { }
        .build()
    private var held = false

    override fun hold() {
        if (held) return
        held = audioManager?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun release() {
        if (!held) return
        held = false
        audioManager?.abandonAudioFocusRequest(request)
    }
}
