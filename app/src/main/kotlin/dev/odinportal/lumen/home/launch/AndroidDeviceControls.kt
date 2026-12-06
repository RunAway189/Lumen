package dev.odinportal.lumen.home.launch

import android.content.Context
import android.media.AudioManager
import dev.odinportal.lumen.home.shell.DeviceControls
import kotlin.math.roundToInt

/** The media volume through [AudioManager]; sleep and the power menu through Lumen's accessibility service when it's on. */
class AndroidDeviceControls(context: Context) : DeviceControls {
    private val audio = checkNotNull(context.getSystemService(AudioManager::class.java)) { "This device has no audio service" }

    override fun volumePercent(): Int {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
    }

    override fun setVolumePercent(percent: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max / 100f).roundToInt(), 0)
    }

    override fun isMuted(): Boolean = audio.isStreamMute(AudioManager.STREAM_MUSIC)

    override fun setMuted(muted: Boolean) {
        if (audio.isVolumeFixed) return
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
    }

    override fun canSleep(): Boolean = GameScreenService.service() != null

    override fun sleep(): Boolean =
        GameScreenService.service()?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true

    override fun canOpenPowerMenu(): Boolean = GameScreenService.service() != null

    override fun openPowerMenu(): Boolean =
        GameScreenService.service()?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) == true
}
