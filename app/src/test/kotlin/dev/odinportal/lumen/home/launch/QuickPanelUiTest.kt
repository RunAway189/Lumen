package dev.odinportal.lumen.home.launch

import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.theme.LumenTheme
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

/** The in-game quick panel driven like the device drives it: controller keys through Lumen's [InputRouter]. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class QuickPanelUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controls = FakeQuickControls()
    private val actions = FakeQuickActions()
    private lateinit var state: QuickPanelState
    private lateinit var router: InputRouter

    private fun start(battery: BatteryInfo? = BatteryInfo(53, charging = false)) {
        state = QuickPanelState(controls, actions, "Hades")
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = dev.odinportal.lumen.home.input.InputSink { action, repeat -> state.onAction(action, repeat) }
        compose.setContent {
            LumenTheme(settings = UiSettings(reducedMotion = true), reducedMotion = true) {
                QuickPanel(state, battery, "2:38 PM")
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, times: Int = 1) {
        repeat(times) {
            compose.runOnUiThread {
                router.onKeyDown(keyCode)
                router.onKeyUp(keyCode)
            }
            compose.waitForIdle()
        }
    }

    private fun assertFocused(item: QuickItem) {
        compose.onNodeWithTag(tagOf(item)).assertIsSelected()
        for (other in QuickItem.entries - item) {
            if (compose.onAllNodesWithTag(tagOf(other)).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithTag(tagOf(other)).assertIsNotSelected()
            }
        }
    }

    @Test
    fun itShowsTheGameTheStatusAndOnlyTheRealControls() {
        start()
        compose.onNodeWithText("Hades").assertExists()
        compose.onNodeWithText("53%").assertExists()
        compose.onNodeWithText("2:38 PM").assertExists()
        compose.onNodeWithText("Brightness").assertExists()
        compose.onNodeWithText("50%").assertExists()
        compose.onNodeWithText("Volume").assertExists()
        compose.onNodeWithText("40%").assertExists()
        // no performance app installed: no performance row, and nothing PULSE owns is offered
        compose.onNodeWithText("Performance").assertDoesNotExist()
        compose.onNodeWithText("Refresh rate").assertDoesNotExist()
        compose.onNodeWithText("Night light").assertDoesNotExist()
        assertFocused(QuickItem.BRIGHTNESS)
    }

    @Test
    fun theDpadWalksEveryRowAndTheFocusedRowScrollsIntoView() {
        controls.installedTuner = Tuner.PULSE
        start()
        assertFocused(QuickItem.BRIGHTNESS)
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        assertFocused(QuickItem.HOME)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(QuickItem.SCREENSHOT)
        val order = listOf(
            QuickItem.VOLUME, QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.DO_NOT_DISTURB, QuickItem.WIFI,
            QuickItem.BLUETOOTH, QuickItem.NOTIFICATIONS, QuickItem.PERFORMANCE, QuickItem.CLOSE_GAME,
        )
        for (item in order) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertFocused(item)
            assertInView(item)
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused(QuickItem.CLOSE_GAME)
        press(KeyEvent.KEYCODE_DPAD_UP, order.size)
        assertFocused(QuickItem.HOME)
        assertInView(QuickItem.HOME)
    }

    @Test
    fun noHintBarAndTheRowsUseThePanelDownToItsBottomPadding() {
        // the owner, 2026-12-06: the panel shows no button hints; B, Home and the rows work as before
        start()
        for (hint in listOf("Close", "Adjust", "Take", "Cancel")) compose.onNodeWithText(hint).assertDoesNotExist()
        val perSu = compose.onRoot().fetchSemanticsNode().size.height / 1080f
        val panel = compose.onNodeWithTag(PANEL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val gap = (panel.positionInRoot.y + panel.size.height) - (area.positionInRoot.y + area.size.height)
        assertTrue("the rows end ${gap / perSu} su above the panel's bottom", gap >= 0f && gap <= 40f * perSu)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 10)
        assertFocused(QuickItem.CLOSE_GAME)
        assertInView(QuickItem.CLOSE_GAME)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(listOf("close"), actions.calls)
    }

    private fun assertTagInView(tag: String) {
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        val areaBottom = area.positionInRoot.y + area.size.height
        assertTrue("$tag at $top..$bottom, area ${area.positionInRoot.y}..$areaBottom", top >= area.positionInRoot.y - 1f && bottom <= areaBottom + 1f)
    }

    /** [item]'s whole box is drawn inside the panel's scrolling area (real bounds: position and size, not clipped bounds). */
    private fun assertInView(item: QuickItem) {
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val areaTop = area.positionInRoot.y
        val areaBottom = areaTop + area.size.height
        val node = compose.onNodeWithTag(tagOf(item)).fetchSemanticsNode()
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        assertTrue("$item at $top..$bottom, area $areaTop..$areaBottom", top >= areaTop - 1f && bottom <= areaBottom + 1f)
    }

    @Test
    fun theHeaderShowsThePlayTimeAndAKidsTimeLeft() {
        start()
        compose.onNodeWithTag(PLAY_TAG).assertDoesNotExist()
        compose.runOnUiThread { state.play = PlayFigures(sessionMillis = 72 * 60_000L, todayMillis = 125 * 60_000L) }
        compose.waitForIdle()
        compose.onNodeWithText("Playing for 1h 12m · Today 2h 5m").assertExists()
        compose.onNodeWithTag(LEFT_TAG).assertDoesNotExist()
        compose.runOnUiThread { state.play = PlayFigures(sessionMillis = 20 * 60_000L, todayMillis = 40 * 60_000L, leftMillis = 8 * 60_000L) }
        compose.waitForIdle()
        compose.onNodeWithText("8m left today").assertExists()
    }

    @Test
    fun theTogglesSwitchAndAskWhenNotAllowed() {
        controls.dndAllowed = false
        start()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused(QuickItem.AUTO_BRIGHTNESS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        // automatic now: the slider goes, the switch keeps the focus
        compose.onNodeWithText("Brightness").assertDoesNotExist()
        assertFocused(QuickItem.AUTO_BRIGHTNESS)
        assertTrue(state.autoBrightness)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Brightness").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused(QuickItem.DO_NOT_DISTURB)
        compose.onNodeWithText("Lets Lumen turn Do Not Disturb on and off.").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("auto on", "auto off", "dnd access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun wifiAndBluetoothShowTheirStatus() {
        controls.bluetoothNow = BluetoothStatus(on = true, audioDevice = "WH-1000XM5")
        start()
        compose.onNodeWithText("Wi-Fi").assertExists()
        compose.onNodeWithText("Connected").assertExists()
        compose.onNodeWithText("WH-1000XM5").assertExists()
        compose.runOnUiThread {
            controls.wifiNow = WifiStatus.OFF
            controls.bluetoothNow = BluetoothStatus(on = false)
            state.refresh()
        }
        compose.waitForIdle()
        assertEquals(2, compose.onAllNodesWithText("Off").fetchSemanticsNodes().size)
    }

    @Test
    fun aOnScreenshotAndNotificationsHandsThemToTheService() {
        start()
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(QuickItem.SCREENSHOT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        assertFocused(QuickItem.NOTIFICATIONS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("screenshot", "notifications"), actions.calls)
    }

    @Test
    fun rightOnBrightnessRaisesItAndKeepsFocus() {
        start()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.onNodeWithText("60%").assertExists()
        assertFocused(QuickItem.BRIGHTNESS)
        assertEquals(60, controls.brightness)
    }

    @Test
    fun closeGameAsksThenClosesAndBTakesItBack() {
        start()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 10)
        assertFocused(QuickItem.CLOSE_GAME)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Close game?").assertExists()
        compose.onNodeWithText("Unsaved progress is lost.").assertExists()
        // the only cue for the second A now the hints are gone: drawn whole in the scrolling area
        compose.waitForIdle()
        assertTagInView(CLOSE_WARNING_TAG)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("Unsaved progress is lost.").assertDoesNotExist()
        assertEquals(emptyList<String>(), actions.calls)
        press(KeyEvent.KEYCODE_BUTTON_A, 2)
        assertEquals(listOf("closeGame"), actions.calls)
    }

    @Test
    fun brightnessNotAllowedSaysWhyAndAOpensAndroidsPage() {
        controls.brightnessAllowed = false
        start()
        assertTrue(compose.onAllNodesWithText("Allow").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Lets Lumen change the screen brightness.").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun bClosesAndATapOnARowActs() {
        start()
        // on its name (its slider line follows the finger instead)
        compose.onNodeWithTag(tagOf(QuickItem.VOLUME)).performTouchInput { click(Offset(centerX, height * 0.2f)) }
        compose.waitForIdle()
        assertFocused(QuickItem.VOLUME)
        compose.onNodeWithText("Muted").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun theSlidersFollowTheFinger() {
        start()
        compose.onNodeWithTag(sliderTagOf(QuickItem.BRIGHTNESS), useUnmergedTree = true).performTouchInput {
            swipe(Offset(width * 0.5f, centerY), Offset(width - 1f, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
        assertEquals(100, controls.brightness)
        assertFocused(QuickItem.BRIGHTNESS)
        compose.onNodeWithTag(sliderTagOf(QuickItem.VOLUME), useUnmergedTree = true).performTouchInput { click(Offset(1f, centerY)) }
        compose.waitForIdle()
        assertEquals(0, controls.step)
        assertFocused(QuickItem.VOLUME)
    }
}
