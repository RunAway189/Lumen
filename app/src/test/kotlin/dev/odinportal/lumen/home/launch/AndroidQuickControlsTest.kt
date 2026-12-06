package dev.odinportal.lumen.home.launch

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioDeviceInfo
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidQuickControlsTest {
    private val app = RuntimeEnvironment.getApplication()
    private var writable = false
    private val controls = AndroidQuickControls(app, canWrite = { writable })
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Test
    fun wifiIsOffOnOrCarryingTheConnection() {
        assertEquals(WifiStatus.OFF, wifiStatus(enabled = false, activeOnWifi = false))
        assertEquals(WifiStatus.ON, wifiStatus(enabled = true, activeOnWifi = false))
        assertEquals(WifiStatus.CONNECTED, wifiStatus(enabled = true, activeOnWifi = true))
    }

    @Test
    fun bluetoothNamesTheAudioDeviceWhenAndroidDoes() {
        val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Odin"
        assertEquals(BluetoothStatus(on = false), bluetoothStatus(false, listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Buds")))
        assertEquals(BluetoothStatus(on = true), bluetoothStatus(true, listOf(speaker)))
        assertEquals(BluetoothStatus(true, "Buds"), bluetoothStatus(true, listOf(speaker, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to " Buds ")))
        assertEquals(BluetoothStatus(true, "Audio device"), bluetoothStatus(true, listOf(AudioDeviceInfo.TYPE_BLE_HEADSET to "")))
        assertEquals("Buds", bluetoothStatus(true, listOf(AudioDeviceInfo.TYPE_BLE_HEADSET to "Buds")).audioDevice)
    }

    @Test
    fun autoBrightnessWritesTheModeOnlyWithTheGrant() {
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 82)
        writable = false
        assertTrue(controls.isAutoBrightness())
        // automatic: no slider
        assertNull(controls.brightnessPercent())
        controls.setAutoBrightness(false)
        assertTrue(controls.isAutoBrightness())

        writable = true
        controls.setAutoBrightness(false)
        assertFalse(controls.isAutoBrightness())
        assertEquals(79, controls.brightnessPercent())
        controls.setAutoBrightness(true)
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
    }

    @Test
    fun doNotDisturbNeedsThePlayersAccessAndReadsTheSystemsState() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(false)
        assertFalse(controls.canSetDoNotDisturb())
        controls.setDoNotDisturb(true)
        assertFalse(controls.isDoNotDisturb())

        // turned on elsewhere (the shade, a schedule): the row reads it
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertTrue(controls.isDoNotDisturb())

        assertTrue(controls.canSetDoNotDisturb())
        controls.setDoNotDisturb(false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
        assertFalse(controls.isDoNotDisturb())
        controls.setDoNotDisturb(true)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)
        assertTrue(controls.isDoNotDisturb())
    }

    @Test
    fun theAllowRowsAndTheStatusRowsOpenAndroidsOwnPages() {
        assertTrue(controls.openDoNotDisturbAccess())
        assertEquals(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, nextActivity().action)
        assertTrue(controls.openWifi())
        assertEquals(Settings.Panel.ACTION_WIFI, nextActivity().action)
        assertTrue(controls.openBluetooth())
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, nextActivity().action)
    }

    private fun nextActivity(): Intent {
        val intent = shadowOf(app).nextStartedActivity
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        return intent
    }
}
