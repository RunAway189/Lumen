package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.home.input.InputAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeQuickControls(
    var brightness: Int? = 50,
    var brightnessAllowed: Boolean = true,
    var steps: Int = 15,
    var step: Int = 6,
    var mutedNow: Boolean = false,
    var installedTuner: Tuner? = null,
    var autoAvailable: Boolean = true,
    var autoOn: Boolean = false,
    var dndAllowed: Boolean = true,
    var dndOn: Boolean = false,
    var wifiNow: WifiStatus? = WifiStatus.CONNECTED,
    var bluetoothNow: BluetoothStatus? = BluetoothStatus(on = false),
) : QuickControls {
    val calls = mutableListOf<String>()
    var accessOpens = true

    /** The brightness set by hand before automatic brightness took over, shown again when it is turned off. */
    private var manualBrightness = brightness ?: 50

    override fun brightnessPercent(): Int? = if (autoOn) null else brightness
    override fun canSetBrightness(): Boolean = brightnessAllowed
    override fun setBrightnessPercent(percent: Int) {
        calls += "brightness $percent"
        brightness = percent
    }
    override fun openBrightnessAccess(): Boolean {
        calls += "access"
        return accessOpens
    }
    override fun hasAutoBrightness(): Boolean = autoAvailable
    override fun isAutoBrightness(): Boolean = autoOn
    override fun setAutoBrightness(on: Boolean) {
        calls += if (on) "auto on" else "auto off"
        if (on) manualBrightness = brightness ?: manualBrightness else brightness = brightness ?: manualBrightness
        autoOn = on
    }
    override fun volumeSteps(): Int = steps
    override fun volumeStep(): Int = step
    override fun setVolumeStep(step: Int) {
        calls += "volume $step"
        this.step = step
    }
    override fun isMuted(): Boolean = mutedNow
    override fun setMuted(muted: Boolean) {
        calls += if (muted) "mute" else "unmute"
        mutedNow = muted
    }
    override fun canSetDoNotDisturb(): Boolean = dndAllowed
    override fun isDoNotDisturb(): Boolean = dndOn
    override fun setDoNotDisturb(on: Boolean) {
        calls += if (on) "dnd on" else "dnd off"
        dndOn = on
    }
    override fun openDoNotDisturbAccess(): Boolean {
        calls += "dnd access"
        return accessOpens
    }
    override fun wifi(): WifiStatus? = wifiNow
    override fun openWifi(): Boolean {
        calls += "wifi panel"
        return true
    }
    override fun bluetooth(): BluetoothStatus? = bluetoothNow
    override fun openBluetooth(): Boolean {
        calls += "bluetooth settings"
        return true
    }
    override fun tuner(): Tuner? = installedTuner
    override fun openTuner(tuner: Tuner): Boolean {
        calls += "open ${tuner.label}"
        return true
    }
}

class FakeQuickActions : QuickActions {
    val calls = mutableListOf<String>()
    override fun close() {
        calls += "close"
    }
    override fun goHome() {
        calls += "home"
    }
    override fun closeGame() {
        calls += "closeGame"
    }
    override fun screenshot() {
        calls += "screenshot"
    }
    override fun openNotifications() {
        calls += "notifications"
    }
}

class QuickPanelStateTest {
    private val controls = FakeQuickControls()
    private val actions = FakeQuickActions()

    private fun state(initial: QuickItem? = null) = QuickPanelState(controls, actions, "Hades", initial)

    private fun QuickPanelState.press(vararg actions: InputAction) = actions.forEach { onAction(it, isRepeat = false) }

    @Test
    fun onlyRealControlsGetARowInTheOrderTheyAreUsed() {
        assertEquals(
            listOf(
                listOf(QuickItem.HOME, QuickItem.SCREENSHOT),
                listOf(QuickItem.VOLUME),
                listOf(QuickItem.BRIGHTNESS),
                listOf(QuickItem.AUTO_BRIGHTNESS),
                listOf(QuickItem.DO_NOT_DISTURB),
                listOf(QuickItem.WIFI),
                listOf(QuickItem.BLUETOOTH),
                listOf(QuickItem.NOTIFICATIONS),
                listOf(QuickItem.CLOSE_GAME),
            ),
            state().rows,
        )
        // automatic brightness, no light sensor, a fixed volume, no Wi-Fi or Bluetooth, no performance app
        controls.brightness = null
        controls.autoAvailable = false
        controls.steps = 0
        controls.wifiNow = null
        controls.bluetoothNow = null
        assertEquals(
            listOf(
                listOf(QuickItem.HOME, QuickItem.SCREENSHOT),
                listOf(QuickItem.DO_NOT_DISTURB),
                listOf(QuickItem.NOTIFICATIONS),
                listOf(QuickItem.CLOSE_GAME),
            ),
            state().rows,
        )
        controls.installedTuner = Tuner.PULSE
        assertEquals(listOf(QuickItem.NOTIFICATIONS), state().rows[2])
        assertEquals(listOf(QuickItem.PERFORMANCE), state().rows[3])
    }

    @Test
    fun upAndDownWalkEveryRowAndStopAtTheEnds() {
        controls.installedTuner = Tuner.PULSE
        val panel = state(QuickItem.HOME)
        val walked = mutableListOf(panel.focused)
        repeat(12) {
            panel.press(InputAction.DOWN)
            walked += panel.focused
        }
        assertEquals(
            listOf(
                QuickItem.HOME, QuickItem.VOLUME, QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.DO_NOT_DISTURB,
                QuickItem.WIFI, QuickItem.BLUETOOTH, QuickItem.NOTIFICATIONS, QuickItem.PERFORMANCE, QuickItem.CLOSE_GAME,
            ),
            walked.distinct(),
        )
        assertEquals(QuickItem.CLOSE_GAME, panel.focused)
        repeat(12) { panel.press(InputAction.UP) }
        assertEquals(QuickItem.HOME, panel.focused)
        panel.press(InputAction.RIGHT)
        assertEquals(QuickItem.SCREENSHOT, panel.focused)
        panel.press(InputAction.RIGHT)
        assertEquals(QuickItem.SCREENSHOT, panel.focused)
        panel.press(InputAction.DOWN)
        assertEquals(QuickItem.VOLUME, panel.focused)
        panel.press(InputAction.UP)
        assertEquals(QuickItem.HOME, panel.focused)
    }

    @Test
    fun closeGameAsksFirstAndBOrAMoveTakesItBack() {
        val panel = state(QuickItem.CLOSE_GAME)
        panel.press(InputAction.CONFIRM)
        assertTrue(panel.closeArmed)
        assertEquals(emptyList<String>(), actions.calls)
        panel.press(InputAction.BACK)
        assertFalse(panel.closeArmed)
        assertEquals(emptyList<String>(), actions.calls)
        panel.press(InputAction.CONFIRM, InputAction.UP)
        assertFalse(panel.closeArmed)
        panel.press(InputAction.DOWN, InputAction.CONFIRM, InputAction.CONFIRM)
        assertEquals(listOf("closeGame"), actions.calls)
        assertFalse(panel.closeArmed)
    }

    @Test
    fun screenshotAndNotificationsAreTheServicesToDo() {
        val panel = state(QuickItem.SCREENSHOT)
        panel.press(InputAction.CONFIRM)
        panel.tap(QuickItem.NOTIFICATIONS)
        assertEquals(listOf("screenshot", "notifications"), actions.calls)
        assertEquals(emptyList<String>(), controls.calls)
    }

    @Test
    fun autoBrightnessOffShowsTheSliderAndOnHidesIt() {
        controls.autoOn = true
        val panel = state()
        assertFalse(QuickItem.BRIGHTNESS in panel.rows.flatten())
        assertTrue(panel.autoBrightness)
        // the remembered brightness row is gone while it is automatic: focus starts on Volume
        assertEquals(QuickItem.VOLUME, panel.focused)
        panel.press(InputAction.DOWN)
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("auto off"), controls.calls)
        assertFalse(panel.autoBrightness)
        assertTrue(QuickItem.BRIGHTNESS in panel.rows.flatten())
        assertEquals(50, panel.brightness)
        // focus stays on the switch; the slider is right above it
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        panel.press(InputAction.UP, InputAction.RIGHT)
        assertEquals(55, panel.brightness)
        panel.press(InputAction.DOWN, InputAction.CONFIRM)
        assertTrue(panel.autoBrightness)
        assertFalse(QuickItem.BRIGHTNESS in panel.rows.flatten())
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
    }

    @Test
    fun autoBrightnessWithoutTheGrantAsksAndNeverWrites() {
        controls.brightnessAllowed = false
        val panel = state(QuickItem.AUTO_BRIGHTNESS)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
        assertFalse(controls.autoOn)
    }

    @Test
    fun doNotDisturbTogglesWithAccessAndAsksWithout() {
        val panel = state(QuickItem.DO_NOT_DISTURB)
        panel.press(InputAction.CONFIRM)
        assertTrue(panel.doNotDisturb)
        panel.press(InputAction.CONFIRM)
        assertFalse(panel.doNotDisturb)
        assertEquals(listOf("dnd on", "dnd off"), controls.calls)
        assertEquals(emptyList<String>(), actions.calls)

        controls.calls.clear()
        controls.dndAllowed = false
        val asking = state(QuickItem.DO_NOT_DISTURB)
        asking.press(InputAction.CONFIRM)
        assertEquals(listOf("dnd access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun doNotDisturbTurnedOnElsewhereShowsOnRefresh() {
        val panel = state()
        assertFalse(panel.doNotDisturb)
        controls.dndOn = true
        panel.refresh()
        assertTrue(panel.doNotDisturb)
    }

    @Test
    fun wifiAndBluetoothCloseThePanelFirstThenOpenAndroidsPage() {
        val panel = state(QuickItem.WIFI)
        val order = mutableListOf<String>()
        panel.press(InputAction.CONFIRM)
        order += actions.calls + controls.calls
        assertEquals(listOf("close", "wifi panel"), order)
        actions.calls.clear()
        controls.calls.clear()
        state(QuickItem.BLUETOOTH).press(InputAction.CONFIRM)
        assertEquals(listOf("close"), actions.calls)
        assertEquals(listOf("bluetooth settings"), controls.calls)
    }

    @Test
    fun theNextOpeningNeverStartsOnAOneOffAction() {
        assertTrue(QuickItem.SCREENSHOT in QuickPanelState.ONE_OFF)
        assertTrue(QuickItem.NOTIFICATIONS in QuickPanelState.ONE_OFF)
        assertFalse(QuickItem.DO_NOT_DISTURB in QuickPanelState.ONE_OFF)
    }

    @Test
    fun itOpensOnBrightnessOrWhereItWasLeft() {
        assertEquals(QuickItem.BRIGHTNESS, state().focused)
        assertEquals(QuickItem.VOLUME, state(QuickItem.VOLUME).focused)
        controls.steps = 0
        // the remembered row is gone: the first slider there is
        assertEquals(QuickItem.BRIGHTNESS, state(QuickItem.VOLUME).focused)
        controls.brightness = null
        assertEquals(QuickItem.HOME, state().focused)
    }

    @Test
    fun leftAndRightOnASliderAdjustItAlongTheSystemCurve() {
        val panel = state()
        panel.onAction(InputAction.RIGHT, isRepeat = false)
        panel.onAction(InputAction.RIGHT, isRepeat = true)
        assertEquals(60, panel.brightness)
        assertEquals(listOf("brightness 55", "brightness 60"), controls.calls)
        controls.brightness = 3
        panel.refresh()
        panel.press(InputAction.LEFT, InputAction.LEFT)
        // never all the way to off
        assertEquals(QuickPanelState.BRIGHTNESS_MIN, panel.brightness)
        assertEquals(QuickItem.BRIGHTNESS, panel.focused)
    }

    @Test
    fun volumeStepsByTheDevicesOwnStepsAndRightUnmutes() {
        val panel = state(QuickItem.VOLUME)
        assertEquals(40, panel.volumePercent)
        panel.press(InputAction.LEFT)
        assertEquals(5, controls.step)
        panel.press(InputAction.CONFIRM)
        assertTrue(panel.muted)
        panel.press(InputAction.RIGHT)
        assertFalse(panel.muted)
        assertEquals(6, controls.step)
        assertEquals(listOf("volume 5", "mute", "unmute", "volume 6"), controls.calls)
        controls.step = 15
        panel.refresh()
        panel.press(InputAction.RIGHT)
        assertEquals(15, controls.step)
    }

    @Test
    fun brightnessNotAllowedAsksOnceAndNeverWrites() {
        controls.brightnessAllowed = false
        val panel = state()
        panel.press(InputAction.RIGHT, InputAction.LEFT)
        assertEquals(emptyList<String>(), controls.calls)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("access"), controls.calls)
        // Android's page is in front: the panel gets out of its way
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun aHeldConfirmNeverConfirmsTheCloseItArmed() {
        val panel = state(QuickItem.CLOSE_GAME)
        panel.onAction(InputAction.CONFIRM, isRepeat = false)
        panel.onAction(InputAction.CONFIRM, isRepeat = true)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun homeGoesToLumenAndBCloses() {
        val panel = state(QuickItem.HOME)
        panel.press(InputAction.CONFIRM)
        panel.press(InputAction.BACK)
        assertEquals(listOf("home", "close"), actions.calls)
    }

    @Test
    fun performanceOpensTheTunerAndCloses() {
        controls.installedTuner = Tuner.CLUSTERTUNE
        val panel = state(QuickItem.PERFORMANCE)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("open ClusterTune"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun aTapFocusesAndActs() {
        val panel = state()
        panel.tap(QuickItem.VOLUME)
        assertEquals(QuickItem.VOLUME, panel.focused)
        assertTrue(panel.muted)
    }

    @Test
    fun refreshPicksUpVolumeChangedOutside() {
        val panel = state()
        controls.step = 12
        panel.refresh()
        assertEquals(80, panel.volumePercent)
    }
}

class BrightnessCurveTest {
    @Test
    fun theOdinsStoredValueReadsAsTheSlidersPercent() {
        // screen_brightness=82 on the Odin [VERIFIED 2026-12-03]: about four fifths along Android's slider
        assertEquals(79, BrightnessCurve.percentOf(82))
        assertEquals(0, BrightnessCurve.percentOf(1))
        assertEquals(100, BrightnessCurve.percentOf(255))
        assertEquals(50, BrightnessCurve.percentOf(BrightnessCurve.settingOf(50)))
    }

    @Test
    fun everyPercentRoundTripsWithinOneAndStaysInRange() {
        for (percent in 0..100) {
            val setting = BrightnessCurve.settingOf(percent)
            assertTrue(setting in BrightnessCurve.SETTING_MIN..BrightnessCurve.SETTING_MAX)
            // at the bottom several percents share one stored step (1 to 255 is coarse there), so only from 20 % up
            if (percent >= 20) assertTrue("$percent -> $setting", kotlin.math.abs(BrightnessCurve.percentOf(setting) - percent) <= 1)
        }
        assertEquals(BrightnessCurve.SETTING_MAX, BrightnessCurve.settingOf(100))
    }

    @Test
    fun higherPercentsNeverStoreLessLight() {
        var last = 0
        for (percent in 0..100) {
            val setting = BrightnessCurve.settingOf(percent)
            assertTrue(setting >= last)
            last = setting
        }
    }
}
