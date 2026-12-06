package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.odinportal.lumen.core.library.GameArtwork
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The user's report (2026-12-05): quit from the game's own menu, and Lumen still said Now playing. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class NowPlayingExitTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private val game = fakeGame(1).copy(packageName = "pkg.one", artwork = GameArtwork(coverUri = "file:///missing/g1.png"))

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(game), scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        // usage access keeps saying the game is open after it finished its activity
        shell.processes.running["pkg.one"] = true
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scope.cancel()

    private fun nowPlaying(): Int = compose.onAllNodesWithText("NOW PLAYING").fetchSemanticsNodes().size

    private fun resume(): Int = compose.onAllNodesWithText("Resume").fetchSemanticsNodes().size

    private fun launchAndLeave() {
        compose.runOnUiThread {
            controller.launch(game)
            controller.onLumenPaused()
            controller.onLumenStopped()
        }
        compose.waitForIdle()
    }

    @Test
    fun nowPlayingStaysAfterHomeAndGoesWhenTheGameQuitsByItself() {
        launchAndLeave()
        // Home: Lumen as the home app gets the Home intent before it resumes
        compose.runOnUiThread {
            controller.onLumenIntent()
            controller.onLumenResumed()
        }
        compose.waitForIdle()
        assertEquals("g1", controller.runningGameId)
        assertTrue(nowPlaying() > 0)
        assertTrue(resume() > 0)

        // back to the game (Resume), then the game's own Quit: Lumen comes to the front by itself
        compose.runOnUiThread { controller.launch(game) }
        compose.waitForIdle()
        compose.runOnUiThread {
            controller.onLumenPaused()
            controller.onLumenStopped()
        }
        compose.waitForIdle()
        compose.runOnUiThread { controller.onLumenResumed() }
        compose.waitForIdle()

        assertEquals(null, controller.runningGameId)
        assertEquals(0, nowPlaying())
        assertEquals(0, resume())
        assertTrue(compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty())
    }
}
