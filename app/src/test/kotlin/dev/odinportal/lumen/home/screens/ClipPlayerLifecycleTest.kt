package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.odinportal.lumen.home.media.Capture
import dev.odinportal.lumen.home.media.CaptureFile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A clip in the viewer doesn't play on behind a game or with the screen off: Lumen stopping pauses it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ClipPlayerLifecycleTest {
    @get:Rule
    val compose = createComposeRule()

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun lumenStoppingPausesThePlayingClip() {
        val owner = Owner().apply { registry.currentState = Lifecycle.State.RESUMED }
        val viewer = ViewerControls()
        val clip = Capture(CaptureFile("content://media/external/video/media/1", takenAt = 0L, isVideo = true, durationMillis = 10_000L), null, "Game")
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { ClipPlayer(clip, viewer, playing = true) }
        }
        compose.waitForIdle()
        val player = checkNotNull(viewer.player)
        assertEquals(true, player.playWhenReady)

        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        assertEquals("paused once Lumen is stopped", false, player.playWhenReady)
        assertEquals("the viewer shows it paused on the way back", true, viewer.paused)
    }
}
