package dev.odinportal.lumen.home.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * The [TrailerPlayer] the controller owns: each source plays on its backend ([TrailerFormat.backend]), Media3 for
 * Steam's streams or the YouTube embed for YouTube videos. Backends are created on first use and reused; starting one
 * stops the other, so only one ever plays. Its [Surface] is the slot every trailer view composes.
 */
class RoutingTrailerPlayer(private val factories: Map<TrailerBackend, () -> TrailerPlayer>) : TrailerPlayer {
    constructor(exoPlayer: () -> TrailerPlayer, webView: () -> TrailerPlayer) :
        this(mapOf(TrailerBackend.EXOPLAYER to exoPlayer, TrailerBackend.WEBVIEW to webView))

    override var listener: TrailerPlayer.Listener? = null

    private val backends = mutableMapOf<TrailerBackend, TrailerPlayer>()

    var activeBackend: TrailerBackend? by mutableStateOf(null)
        private set

    override fun play(source: TrailerSource, muted: Boolean, loop: Boolean) {
        val backend = source.format.backend
        val player = backends.getOrPut(backend) { create(backend) }
        backends.filterKeys { it != backend }.values.forEach { it.stop() }
        activeBackend = backend
        player.play(source, muted, loop)
    }

    override fun setMuted(muted: Boolean) {
        backends.values.forEach { it.setMuted(muted) }
    }

    override fun stop() {
        activeBackend?.let { backends[it] }?.stop()
    }

    override fun release() {
        activeBackend = null
        backends.values.forEach { player ->
            player.listener = null
            player.release()
        }
        backends.clear()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        val backend = activeBackend ?: return
        backends[backend]?.Surface(modifier)
    }

    private fun create(backend: TrailerBackend): TrailerPlayer {
        val factory = checkNotNull(factories[backend]) { "No trailer player for $backend" }
        return factory().also { it.listener = Forwarder(backend) }
    }

    /** Passes on events only from the backend that is playing; a stopped one's late events are dropped. */
    private inner class Forwarder(private val backend: TrailerBackend) : TrailerPlayer.Listener {
        override fun onFirstFrame() {
            if (activeBackend == backend) listener?.onFirstFrame()
        }

        override fun onEnded() {
            if (activeBackend == backend) listener?.onEnded()
        }

        override fun onError(message: String) {
            if (activeBackend == backend) listener?.onError(message)
        }

        override fun onUnplayable(message: String) {
            if (activeBackend == backend) listener?.onUnplayable(message)
        }
    }
}
