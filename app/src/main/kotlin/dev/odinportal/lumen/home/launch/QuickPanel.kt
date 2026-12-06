package dev.odinportal.lumen.home.launch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.home.input.InputAction
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The app that owns performance on the device (ADR-0005): the panel only opens it, it never sets a profile. */
enum class Tuner(val label: String) { PULSE("PULSE"), CLUSTERTUNE("ClusterTune") }

/** Wi-Fi as an app without location access may know it: on or off, and whether it carries the connection (no network name). */
enum class WifiStatus { OFF, ON, CONNECTED }

/** Bluetooth on or off, and the audio device playing through it when Android names one with no permission ([audioDevice]). */
data class BluetoothStatus(val on: Boolean, val audioDevice: String? = null)

/**
 * The device controls the in-game quick panel reaches (ADR-0020). Only what a stock Odin lets an app do with no root, no
 * ADB grant and no Shizuku: the media volume, the screen brightness and its automatic mode once the player allows Lumen to
 * change system settings, Do Not Disturb once the player allows Lumen to, the Wi-Fi and Bluetooth status and Android's own
 * pages for them, and opening the performance app.
 */
interface QuickControls {
    /** The brightness as the system slider shows it, 0 to 100; null when it can't be set by hand (automatic brightness). */
    fun brightnessPercent(): Int?

    /** Lumen may change the brightness and its mode (Android's "Modify system settings", granted by the player). */
    fun canSetBrightness(): Boolean
    fun setBrightnessPercent(percent: Int)

    /** Android's page where the player allows Lumen to change system settings. */
    fun openBrightnessAccess(): Boolean

    /** The device can set the brightness by itself (it has a light sensor): only then is there an Auto-brightness row. */
    fun hasAutoBrightness(): Boolean = false
    fun isAutoBrightness(): Boolean = false
    fun setAutoBrightness(on: Boolean) = Unit

    /** The media volume in the device's own steps; [volumeSteps] is 0 when the volume is fixed (no row). */
    fun volumeSteps(): Int
    fun volumeStep(): Int
    fun setVolumeStep(step: Int)
    fun isMuted(): Boolean
    fun setMuted(muted: Boolean)

    /** Lumen may turn Do Not Disturb on and off (Android's "Do Not Disturb access", granted by the player). */
    fun canSetDoNotDisturb(): Boolean = false

    /** Do Not Disturb is on, however it was turned on. */
    fun isDoNotDisturb(): Boolean = false
    fun setDoNotDisturb(on: Boolean) = Unit

    /** Android's page where the player allows Lumen to change Do Not Disturb. */
    fun openDoNotDisturbAccess(): Boolean = false

    /** Wi-Fi now; null when the device has none (no row). */
    fun wifi(): WifiStatus? = null

    /** Android's own Wi-Fi panel. */
    fun openWifi(): Boolean = false

    /** Bluetooth now; null when the device has none (no row). */
    fun bluetooth(): BluetoothStatus? = null

    /** Android's Bluetooth settings. */
    fun openBluetooth(): Boolean = false

    /** The performance app installed with a screen to open, PULSE first; null when there is none. */
    fun tuner(): Tuner?
    fun openTuner(tuner: Tuner): Boolean
}

/** What the panel's buttons do outside it. */
interface QuickActions {
    fun close()

    /** Lumen over the paused game (as Guide or Home twice). */
    fun goHome()

    /** Lumen's Close game for the running game (unsaved progress is lost: the panel asks first). */
    fun closeGame()

    /** The panel goes at once and a screenshot of the game alone is saved ([QuickScreenshot]). */
    fun screenshot() = Unit

    /** The panel goes at once and Android's notification shade comes down. */
    fun openNotifications() = Unit
}

/** The panel's items, in their order on screen: the most used first, Close game last. */
enum class QuickItem {
    HOME, SCREENSHOT, VOLUME, BRIGHTNESS, AUTO_BRIGHTNESS, DO_NOT_DISTURB, WIFI, BLUETOOTH, NOTIFICATIONS, PERFORMANCE, CLOSE_GAME,
}

/**
 * The in-game quick panel's state: its rows, the focused item and the values shown. Rows without a real control on this
 * device are left out (no disabled placeholders). Focus is Lumen's own, moved by [onAction] from the controller (the
 * panel's window never takes a key from the game). Main thread.
 */
class QuickPanelState(
    private val controls: QuickControls,
    private val actions: QuickActions,
    val title: String?,
    initialFocus: QuickItem? = null,
) {
    var rows: List<List<QuickItem>> by mutableStateOf(emptyList())
        private set
    var focused: QuickItem by mutableStateOf(QuickItem.HOME)
        private set

    /** Close game was pressed once: the next A closes the game, B or a move takes it back. */
    var closeArmed: Boolean by mutableStateOf(false)
        private set

    var brightness: Int? by mutableStateOf(null)
        private set
    var canSetBrightness: Boolean by mutableStateOf(false)
        private set
    var autoBrightness: Boolean by mutableStateOf(false)
        private set
    var volumeSteps: Int by mutableIntStateOf(0)
        private set
    var volumeStep: Int by mutableIntStateOf(0)
        private set
    var muted: Boolean by mutableStateOf(false)
        private set
    var canSetDoNotDisturb: Boolean by mutableStateOf(false)
        private set
    var doNotDisturb: Boolean by mutableStateOf(false)
        private set
    var wifi: WifiStatus? by mutableStateOf(null)
        private set
    var bluetooth: BluetoothStatus? by mutableStateOf(null)
        private set
    var tuner: Tuner? by mutableStateOf(null)
        private set

    /** This session's play time, today's and a kids' profile's time left, set once a minute while the panel is open. */
    var play: PlayFigures? by mutableStateOf(null)

    val volumePercent: Int get() = if (volumeSteps <= 0) 0 else (volumeStep * 100f / volumeSteps).roundToInt()

    init {
        refresh()
        focused = initialFocus?.takeIf { it in rows.flatten() }
            ?: QuickItem.BRIGHTNESS.takeIf { it in rows.flatten() }
            ?: QuickItem.VOLUME.takeIf { it in rows.flatten() }
            ?: QuickItem.HOME
    }

    /**
     * Reads every value again (the panel opened, volume keys went to the system, Do Not Disturb, Wi-Fi or Bluetooth
     * changed while it is open).
     */
    fun refresh() {
        brightness = controls.brightnessPercent()
        canSetBrightness = controls.canSetBrightness()
        val hasAuto = controls.hasAutoBrightness()
        autoBrightness = hasAuto && controls.isAutoBrightness()
        volumeSteps = controls.volumeSteps()
        volumeStep = controls.volumeStep()
        muted = controls.isMuted()
        canSetDoNotDisturb = controls.canSetDoNotDisturb()
        doNotDisturb = controls.isDoNotDisturb()
        wifi = controls.wifi()
        bluetooth = controls.bluetooth()
        tuner = controls.tuner()
        rows = buildList {
            add(listOf(QuickItem.HOME, QuickItem.SCREENSHOT))
            if (volumeSteps > 0) add(listOf(QuickItem.VOLUME))
            if (brightness != null) add(listOf(QuickItem.BRIGHTNESS))
            if (hasAuto) add(listOf(QuickItem.AUTO_BRIGHTNESS))
            add(listOf(QuickItem.DO_NOT_DISTURB))
            if (wifi != null) add(listOf(QuickItem.WIFI))
            if (bluetooth != null) add(listOf(QuickItem.BLUETOOTH))
            add(listOf(QuickItem.NOTIFICATIONS))
            if (tuner != null) add(listOf(QuickItem.PERFORMANCE))
            add(listOf(QuickItem.CLOSE_GAME))
        }
        if (focused !in rows.flatten()) focused = QuickItem.HOME
    }

    fun onAction(action: InputAction, isRepeat: Boolean) {
        when (action) {
            InputAction.UP -> moveRow(-1)
            InputAction.DOWN -> moveRow(1)
            InputAction.LEFT -> sideways(-1)
            InputAction.RIGHT -> sideways(1)
            InputAction.CONFIRM -> if (!isRepeat) activate(focused)
            InputAction.BACK -> if (!isRepeat) back()
            else -> Unit
        }
    }

    /** A tap on [item]: it takes focus and does what A does. */
    fun tap(item: QuickItem) {
        if (item !in rows.flatten()) return
        if (item != focused) {
            closeArmed = false
            focused = item
        }
        activate(item)
    }

    private fun back() {
        if (closeArmed) closeArmed = false else actions.close()
    }

    private fun moveRow(step: Int) {
        val row = rowOf(focused)
        val target = rows.getOrNull(row + step) ?: return
        val column = rows[row].indexOf(focused)
        closeArmed = false
        focused = target[column.coerceAtMost(target.lastIndex)]
    }

    private fun sideways(step: Int) {
        when (focused) {
            QuickItem.BRIGHTNESS -> adjustBrightness(step)
            QuickItem.VOLUME -> adjustVolume(step)
            else -> {
                val row = rows[rowOf(focused)]
                val target = row.getOrNull(row.indexOf(focused) + step) ?: return
                closeArmed = false
                focused = target
            }
        }
    }

    private fun activate(item: QuickItem) {
        when (item) {
            QuickItem.HOME -> actions.goHome()
            QuickItem.SCREENSHOT -> actions.screenshot()
            QuickItem.CLOSE_GAME -> if (closeArmed) {
                closeArmed = false
                actions.closeGame()
            } else {
                closeArmed = true
            }
            QuickItem.BRIGHTNESS -> if (!canSetBrightness && controls.openBrightnessAccess()) actions.close()
            QuickItem.AUTO_BRIGHTNESS -> if (canSetBrightness) {
                controls.setAutoBrightness(!autoBrightness)
                // the Brightness slider is there only while the brightness is set by hand
                refresh()
            } else if (controls.openBrightnessAccess()) {
                actions.close()
            }
            QuickItem.VOLUME -> {
                controls.setMuted(!muted)
                muted = controls.isMuted()
            }
            QuickItem.DO_NOT_DISTURB -> if (canSetDoNotDisturb) {
                controls.setDoNotDisturb(!doNotDisturb)
                doNotDisturb = controls.isDoNotDisturb()
            } else if (controls.openDoNotDisturbAccess()) {
                actions.close()
            }
            // Android's page comes up over the game, which keeps running behind it: the panel is out of its way first
            QuickItem.WIFI -> {
                actions.close()
                controls.openWifi()
            }
            QuickItem.BLUETOOTH -> {
                actions.close()
                controls.openBluetooth()
            }
            QuickItem.NOTIFICATIONS -> actions.openNotifications()
            QuickItem.PERFORMANCE -> tuner?.let { if (controls.openTuner(it)) actions.close() }
        }
    }

    /** A slider dragged or tapped (touch): [item]'s level at [fraction] of its line, in the buttons' steps. */
    fun setLevel(item: QuickItem, fraction: Float) {
        if (item !in rows.flatten()) return
        focused = item
        closeArmed = false
        when (item) {
            QuickItem.BRIGHTNESS -> {
                val current = brightness ?: return
                if (!canSetBrightness) return
                val target = ((fraction * 100f / BRIGHTNESS_STEP).roundToInt() * BRIGHTNESS_STEP).coerceIn(BRIGHTNESS_MIN, 100)
                if (target != current) {
                    controls.setBrightnessPercent(target)
                    brightness = target
                }
            }
            QuickItem.VOLUME -> adjustVolume((fraction * volumeSteps).roundToInt() - volumeStep)
            else -> Unit
        }
    }

    private fun adjustBrightness(step: Int) {
        val current = brightness ?: return
        if (!canSetBrightness) return
        val next = (current + step * BRIGHTNESS_STEP).coerceIn(BRIGHTNESS_MIN, 100)
        if (next == current) return
        controls.setBrightnessPercent(next)
        brightness = next
    }

    private fun adjustVolume(step: Int) {
        val next = (volumeStep + step).coerceIn(0, volumeSteps)
        if (muted && step > 0) controls.setMuted(false)
        if (next != volumeStep) controls.setVolumeStep(next)
        volumeStep = controls.volumeStep()
        muted = controls.isMuted()
    }

    private fun rowOf(item: QuickItem): Int = rows.indexOfFirst { item in it }.coerceAtLeast(0)

    companion object {
        /** One press moves the brightness 5 % along the system slider's curve. */
        const val BRIGHTNESS_STEP = 5

        /** Never all the way down: the slider's lowest point is the darkest the panel shows, not off. */
        const val BRIGHTNESS_MIN = 1

        /** Items that do one thing and close the panel: the next opening starts on a control instead. */
        val ONE_OFF = setOf(QuickItem.HOME, QuickItem.SCREENSHOT, QuickItem.NOTIFICATIONS, QuickItem.CLOSE_GAME)
    }
}

/**
 * Android's brightness slider curve (SettingsLib `BrightnessUtils`, the HLG gamma): the slider's position is not the
 * stored value. `Settings.System.SCREEN_BRIGHTNESS` is 1 to 255, linear; the panel shows and steps the slider's percent,
 * so its 50 % is the system slider's 50 %. The device's minimum and maximum are assumed to span the whole range.
 */
object BrightnessCurve {
    private const val R = 0.5f
    private const val A = 0.17883277f
    private const val B = 0.28466892f
    private const val C = 0.55991073f
    const val SETTING_MIN = 1
    const val SETTING_MAX = 255

    /** The stored value (1 to 255) as the slider's percent. */
    fun percentOf(setting: Int): Int {
        val linear = (setting.coerceIn(SETTING_MIN, SETTING_MAX) - SETTING_MIN).toFloat() / (SETTING_MAX - SETTING_MIN)
        val normal = linear * 12f
        val gamma = if (normal <= 1f) sqrt(normal) * R else A * ln(normal - B) + C
        return (gamma * 100f).roundToInt().coerceIn(0, 100)
    }

    /** The slider's [percent] as the stored value (1 to 255). */
    fun settingOf(percent: Int): Int {
        val gamma = percent.coerceIn(0, 100) / 100f
        val ret = if (gamma <= R) (gamma / R) * (gamma / R) else exp((gamma - C) / A) + B
        val linear = (ret / 12f).coerceIn(0f, 1f)
        return (SETTING_MIN + linear * (SETTING_MAX - SETTING_MIN)).roundToInt().coerceIn(SETTING_MIN, SETTING_MAX)
    }
}
