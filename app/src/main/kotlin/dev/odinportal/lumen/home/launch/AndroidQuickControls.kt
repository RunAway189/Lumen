package dev.odinportal.lumen.home.launch

import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Settings
import dev.odinportal.lumen.core.library.Integrations

/**
 * The quick panel's controls on Android (ADR-0020): the media volume through [AudioManager] (no permission, no system
 * volume panel), the brightness and its automatic mode through `Settings.System` once the player has allowed "Modify
 * system settings", Do Not Disturb through [NotificationManager] once the player has allowed "Do Not Disturb access", the
 * Wi-Fi and Bluetooth status (install-time permissions only: no location, no nearby devices, so no network name), Android's
 * own pages for them, and the performance app's own screen. Nothing privileged, no ADB grant, no Shizuku.
 */
class AndroidQuickControls(
    private val context: Context,
    /** "Modify system settings" granted (tests stand in for Android's own check). */
    private val canWrite: () -> Boolean = { Settings.System.canWrite(context) },
) : QuickControls {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val resolver get() = context.contentResolver

    override fun brightnessPercent(): Int? {
        val mode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        // automatic brightness moves the value itself: a slider here would not hold
        if (mode != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) return null
        val setting = runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull() ?: return null
        return BrightnessCurve.percentOf(setting)
    }

    override fun canSetBrightness(): Boolean = canWrite()

    override fun setBrightnessPercent(percent: Int) {
        if (!canSetBrightness()) return
        runCatching { Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, BrightnessCurve.settingOf(percent)) }
    }

    override fun openBrightnessAccess(): Boolean {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    override fun hasAutoBrightness(): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) != null

    override fun isAutoBrightness(): Boolean =
        Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) ==
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    override fun setAutoBrightness(on: Boolean) {
        if (!canSetBrightness()) return
        val mode = if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        runCatching { Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode) }
    }

    override fun volumeSteps(): Int {
        val audio = audio ?: return 0
        if (audio.isVolumeFixed) return 0
        return audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    override fun volumeStep(): Int = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0

    override fun setVolumeStep(step: Int) {
        // flag 0: no system volume panel over the game and the panel
        audio?.setStreamVolume(AudioManager.STREAM_MUSIC, step.coerceIn(0, volumeSteps()), 0)
    }

    override fun isMuted(): Boolean = audio?.isStreamMute(AudioManager.STREAM_MUSIC) == true

    override fun setMuted(muted: Boolean) {
        audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
    }

    override fun canSetDoNotDisturb(): Boolean = notifications?.isNotificationPolicyAccessGranted == true

    override fun isDoNotDisturb(): Boolean {
        val filter = notifications?.currentInterruptionFilter ?: return false
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    /**
     * Priority only, or everything again. From Android 15, for an app targeting it, Android may keep this as Lumen's own
     * Do Not Disturb rule: turning it off then ends Lumen's, not one the player or a schedule turned on (the row then still
     * reads On, as it should).
     */
    override fun setDoNotDisturb(on: Boolean) {
        if (!canSetDoNotDisturb()) return
        val filter = if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        runCatching { notifications?.setInterruptionFilter(filter) }
    }

    override fun openDoNotDisturbAccess(): Boolean = start(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    override fun wifi(): WifiStatus? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) return null
        val wifi = context.getSystemService(WifiManager::class.java) ?: return null
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val onWifi = runCatching {
            connectivity?.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)
        return wifiStatus(runCatching { wifi.isWifiEnabled }.getOrDefault(false), onWifi)
    }

    override fun openWifi(): Boolean = start(Intent(Settings.Panel.ACTION_WIFI))

    override fun bluetooth(): BluetoothStatus? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        // isEnabled needs no permission from Android 12; the audio device comes from the audio outputs, which need none either
        val on = runCatching { adapter.isEnabled }.getOrDefault(false)
        val outputs = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().map { it.type to it.productName?.toString() }
        return bluetoothStatus(on, outputs)
    }

    override fun openBluetooth(): Boolean = start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    private fun start(intent: Intent): Boolean = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    override fun tuner(): Tuner? = Tuner.entries.firstOrNull { launchIntent(it) != null }

    override fun openTuner(tuner: Tuner): Boolean {
        val intent = launchIntent(tuner)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    private fun launchIntent(tuner: Tuner): Intent? = context.packageManager.getLaunchIntentForPackage(
        when (tuner) {
            Tuner.PULSE -> Integrations.PULSE_PACKAGE
            Tuner.CLUSTERTUNE -> Integrations.CLUSTERTUNE_PACKAGE
        },
    )
}

/** Wi-Fi as the panel shows it: off, on with nothing joined, or carrying the connection. */
internal fun wifiStatus(enabled: Boolean, activeOnWifi: Boolean): WifiStatus = when {
    activeOnWifi -> WifiStatus.CONNECTED
    enabled -> WifiStatus.ON
    else -> WifiStatus.OFF
}

/** The audio output types that are a Bluetooth device. */
internal val BLUETOOTH_AUDIO = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST,
    AudioDeviceInfo.TYPE_HEARING_AID,
)

/** Bluetooth from its switch and the audio outputs ([outputs]: type and product name): the first Bluetooth one is named. */
internal fun bluetoothStatus(on: Boolean, outputs: List<Pair<Int, String?>>): BluetoothStatus {
    if (!on) return BluetoothStatus(on = false)
    val device = outputs.firstOrNull { it.first in BLUETOOTH_AUDIO }
    return BluetoothStatus(on = true, audioDevice = device?.let { it.second?.trim()?.takeIf(String::isNotEmpty) ?: "Audio device" })
}
