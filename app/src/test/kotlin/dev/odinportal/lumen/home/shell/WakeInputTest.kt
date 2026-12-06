package dev.odinportal.lumen.home.shell

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.screens.HomeKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class WakeInputTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var idleScheduler: TestCoroutineScheduler
    private lateinit var idleScope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        idleScheduler = TestCoroutineScheduler()
        idleScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(idleScheduler))
        val idle = IdleController(idleScope, clock = { idleScheduler.currentTime })
        shell = FakeShell(games = (1..6).map { fakeGame(it) }, scope = scope, idle = idle)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        controller.onWake = router::swallowHeld
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        // Spotlight opens on the first game
        compose.runOnUiThread { idle.start() }
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @After
    fun tearDown() {
        router.reset()
        idleScope.cancel()
        scope.cancel()
    }

    private fun dimScreen() {
        compose.runOnUiThread {
            idleScheduler.advanceTimeBy(IdlePolicy().dimMillis + 1)
            idleScheduler.runCurrent()
        }
        compose.waitForIdle()
        assertTrue(shell.idle.state.value.screenDimmed)
    }

    @Test
    fun tapOnADimmedScreenOnlyWakes() {
        dimScreen()
        compose.onNodeWithTag(HomeKeys.PILL_DETAILS).performClick()
        compose.waitForIdle()
        assertFalse(shell.idle.state.value.screenDimmed)
        assertEquals(Destination.Home, controller.navigator.current.destination)

        compose.onNodeWithTag(HomeKeys.PILL_DETAILS).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Details("g1"), controller.navigator.current.destination)
    }

    @Test
    fun tapOnTheFocusedTileWhileDimmedDoesNotLaunch() {
        dimScreen()
        compose.onNodeWithTag("tile:g1").performClick()
        compose.waitForIdle()
        assertTrue(shell.launcher.launched.isEmpty())
    }

    @Test
    fun heldDirectionThatWakesDoesNotMoveFocus() {
        dimScreen()
        compose.runOnUiThread { router.onStick(0.9f, 0f) }
        compose.waitForIdle()
        assertFalse(shell.idle.state.value.screenDimmed)
        compose.runOnUiThread { router.onStick(0.95f, 0.1f) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g1").assertIsFocused()

        compose.runOnUiThread {
            router.onStick(0f, 0f)
            router.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
            router.onKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }
}
