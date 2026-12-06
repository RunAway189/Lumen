package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.theme.LumenTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Selene's backdrop video holds no decoder while Lumen is stopped (a game in front gets the memory), and is prepared
 * again when Lumen comes back. It reacts to the lifecycle directly: Compose doesn't recompose while stopped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class BackdropVideoLifecycleTest {
    @get:Rule
    val compose = createComposeRule()

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun theVideoLetsItsDecoderGoWhileStoppedAndComesBackInFront() {
        val owner = Owner().apply { registry.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                LumenTheme(UiSettings(), reducedMotion = false) { SeleneBackdrop(wallpaper = null, visible = true, ambient = true) }
            }
        }
        compose.waitForIdle()
        assertEquals(true, backdropVideoLoaded)
        assertEquals(true, backdropVideoPlaying)

        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.CREATED }
        assertEquals("stopped behind a game: the player is stopped, its decoder let go", false, backdropVideoLoaded)

        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals("back in front: prepared again", true, backdropVideoLoaded)
        assertEquals(true, backdropVideoPlaying)
    }

    @Test
    fun anotherThemeHasNoVideo() {
        compose.setContent { LumenTheme(UiSettings(), reducedMotion = false) { SeleneBackdrop(wallpaper = "nord/0-black-moon.jpg", visible = true, ambient = true) } }
        compose.waitForIdle()
        assertEquals(null, backdropVideoLoaded)
    }
}
