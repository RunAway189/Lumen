package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Help > About & credits credits IGDB and RAWG, with RAWG's link as its terms ask; the D-pad reaches it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class AboutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val router = InputRouter(scope, swapConfirmBack = { false })

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    @Test
    fun creditsIgdbAndRawgWithALink() {
        assertTrue("RAWG asks for a link", "https://rawg.io" in GAME_INFO_CREDIT)
        assertTrue(GAME_INFO_CREDIT.startsWith("Game info from IGDB (via Playnite's service) and RAWG"))
        val controller = ShellController(FakeShell(games = listOf(fakeGame(1)), scope = scope).deps, startWithOnboarding = false)
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.About) }
        compose.waitForIdle()

        repeat(5) {
            compose.runOnUiThread {
                router.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN)
                router.onKeyUp(KeyEvent.KEYCODE_DPAD_DOWN)
            }
            compose.waitForIdle()
        }
        assertTrue(compose.onAllNodes(hasText(GAME_INFO_CREDIT), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText(GAME_INFO_CREDIT, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun creditsGameNativesCompatibilityListWithALink() {
        assertTrue("the list asks for a link back", "https://github.com/GameNative/gamenative-compat" in GAMENATIVE_COMPAT_CREDIT)
        val controller = ShellController(FakeShell(games = listOf(fakeGame(1)), scope = scope).deps, startWithOnboarding = false)
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.About) }
        compose.waitForIdle()

        repeat(6) {
            compose.runOnUiThread {
                router.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN)
                router.onKeyUp(KeyEvent.KEYCODE_DPAD_DOWN)
            }
            compose.waitForIdle()
        }
        compose.onNodeWithText(GAMENATIVE_COMPAT_CREDIT, useUnmergedTree = true).assertIsDisplayed()
    }
}
