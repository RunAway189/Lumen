package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightIntroTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun width(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.width

    /** Selene's first-open fly-in: the tiles grow from 0.35 into place, then rest at their size. */
    @Test
    fun theTilesFlyInTheFirstTimeSpotlightShows() {
        spotlightIntroPlayed = false
        val shell = FakeShell(games = (1..6).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.mainClock.autoAdvance = false
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.mainClock.advanceTimeBy(600)
        val inFlight = width("tile:g2")
        compose.mainClock.advanceTimeBy(3_000)
        val atRest = width("tile:g2")
        assertTrue("mid-flight the tile is smaller ($inFlight vs $atRest)", inFlight < atRest * 0.95f)
        assertTrue(spotlightIntroPlayed)
        assertEquals(atRest, width("tile:g3"), 0.5f)
    }

    /** Settings > Start-up > Start-up animation off: Spotlight opens with its tiles already at rest. */
    @Test
    fun withTheStartUpAnimationOffTheTilesAreAtRestAtOnce() {
        spotlightIntroPlayed = false
        val shell = FakeShell(games = (1..6).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.preferences.setStartUpAnimation(false)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.mainClock.autoAdvance = false
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.mainClock.advanceTimeBy(600)
        val early = width("tile:g2")
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals("no fly-in: the tile is its size from the start", width("tile:g2"), early, 0.5f)
    }
}
