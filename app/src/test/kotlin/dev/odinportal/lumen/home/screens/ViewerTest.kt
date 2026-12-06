package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.viewerSwitch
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ViewerTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shots = (1..3).map { "/data/shots/$it.jpg" }
        val metadata = FakeMetadataRepository(mapOf("g1" to GameMetadata(gameId = "g1", screenshotUris = shots)))
        // hidden (from its Game options): its Details and media still open
        val shell = FakeShell(games = listOf(fakeGame(1).copy(isHidden = true), fakeGame(2)), scope = scope, metadata = metadata)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread {
            controller.navigate(Destination.Details("g1"))
            controller.navigate(Destination.Viewer("g1", 0))
        }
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
    fun theEndsWrapAroundAndTheCountShows() {
        compose.onNodeWithText("1 / 3").assertExists()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithText("3 / 3").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("1 / 3").assertExists()
    }

    @Test
    fun aClosesTheViewer() {
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Details("g1"), controller.navigator.current.destination)
    }

    @Test
    fun onlyOpeningAndClosingTheViewerUseItsFade() {
        assertEquals(true, viewerSwitch(Destination.Details("g1"), Destination.Viewer("g1", 0), forward = true))
        assertEquals(false, viewerSwitch(Destination.Viewer("g1", 0), Destination.Details("g1"), forward = false))
        assertNull(viewerSwitch(Destination.Home, Destination.Details("g1"), forward = true))
    }
}
