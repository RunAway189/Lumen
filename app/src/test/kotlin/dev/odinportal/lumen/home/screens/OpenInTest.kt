package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A PC game found in search opened GameNative's copy whatever the player wanted (user, 2026-12-15): Open in asks. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class OpenInTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun steam(source: GameSource, prefix: String) =
        fakeGame(0, source).copy(id = "$prefix:STEAM:1145360", title = "Hades", installState = InstallState.NOT_INSTALLED)

    private val gameNative = steam(GameSource.GAMENATIVE, "gamenative")
    private val droidDeck = steam(GameSource.DROIDDECK, "droiddeck")
    private val android = fakeGame(1)

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(
            games = listOf(gameNative, droidDeck, android),
            scope = scope,
            sourceApps = FakeSourceApps(setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK)),
        )
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(key: Int) {
        compose.runOnUiThread {
            router.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            router.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        compose.waitForIdle()
    }

    private fun pick(id: String) {
        compose.runOnUiThread { controller.openSearchResult(id) }
        compose.waitForIdle()
    }

    @Test
    fun aGameInTwoAppsAsksAndOpensInTheOnePicked() {
        pick(gameNative.id)
        assertEquals(Destination.GameOptions(gameNative.id, openIn = true), controller.navigator.current.destination)
        compose.onNodeWithText("DroidDeck").assertExists()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals(SourceTab.DROIDDECK.name, shell.deps.preferences.lastHomeTab.value)
        assertNull("shown", controller.gameToShow)
    }

    @Test
    fun theFirstPlaceIsGameNatives() {
        pick(droidDeck.id)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(SourceTab.GAMENATIVE.name, shell.deps.preferences.lastHomeTab.value)
        assertNull(controller.gameToShow)
    }

    @Test
    fun aGameInOneSourceShowsStraightAway() {
        pick(android.id)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertNull(controller.gameToShow)
    }
}
