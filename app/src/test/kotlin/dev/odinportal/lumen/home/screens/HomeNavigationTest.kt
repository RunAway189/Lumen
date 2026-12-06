package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.launch.LaunchResult
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HomeNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..6).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun spotlightOpensOnTheFirstGameWithTheCardsBesideIt() {
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.SURPRISE.key)).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun dpadRightMovesFocusAlongTheRow() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("tile:g3").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }

    @Test
    fun theSectionCardsStayAtTheFrontOfAFilteredRow() {
        press(KeyEvent.KEYCODE_BUTTON_L2) // All games -> Recently played
        press(KeyEvent.KEYCODE_BUTTON_L2) // -> Installed: every fake game
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.SURPRISE.key)).assertExists()
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.SURPRISE.key)).assertIsFocused()
    }

    @Test
    fun buttonALaunchesTheFocusedGame() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("g2"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun failedLaunchShowsANotice() {
        shell.launcher.result = LaunchResult.Failed("activity not found")
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Couldn't start Game 1").assertExists()
        compose.onNodeWithText("activity not found").assertExists()
    }

    @Test
    fun upStaysInTheRowBecauseTheSourcesChangeWithTheShouldersOnly() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }

    @Test
    fun viewButtonSwitchesToLibraryModeAndBackKeepingTheGame() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("tile:g3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        assertEquals(HomeMode.LIBRARY, shell.preferences.homeMode.value)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        compose.onNodeWithTag("cover:g3").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("cover:g4").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        assertEquals(HomeMode.SPOTLIGHT, shell.preferences.homeMode.value)
        compose.onNodeWithTag("tile:g4").assertIsFocused()
    }

    @Test
    fun startOpensTheMenuWhereSettingsIs() {
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals("the menu opens over the home", Destination.Home, controller.navigator.current.destination)
        openSettingsFromMenu()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
    }

    @Test
    fun bClosesTheMenu() {
        press(KeyEvent.KEYCODE_BUTTON_START)
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_START)
        openSettingsFromMenu()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
    }

    /** The menu opens on Power (Selene); Lumen settings is four to its left, past Sound, Apps and Search. */
    private fun openSettingsFromMenu() {
        // the menu opens on Search, in the middle; Lumen settings is just right of it
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
    }

    @Test
    fun topBarHoldsOnlyTheSourceCarousel() {
        compose.onNodeWithTag(HomeKeys.tab(SourceTab.ALL)).assertExists()
        compose.onNodeWithTag("top:settings").assertDoesNotExist()
        compose.onNodeWithTag("top:status").assertDoesNotExist()
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun systemStatusOpensFromSettings() {
        press(KeyEvent.KEYCODE_BUTTON_START)
        openSettingsFromMenu()
        compose.showSettingsRow(SettingsKeys.SYSTEM_STATUS)
        compose.onNodeWithTag(SettingsKeys.SYSTEM_STATUS).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Capabilities, controller.navigator.current.destination)
    }
}
