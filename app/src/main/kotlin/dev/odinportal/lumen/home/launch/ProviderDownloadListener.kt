package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.home.shell.GameDownloads
import dev.odinportal.lumen.home.shell.ProviderDownload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * GameNative has no download API, so Lumen reads the progress it shows in its own notification ("Downloading <game> ·
 * 45%", GameNative's `NotificationHelper.trackDownload`), with the user's notification access. Only GameNative's
 * notifications are looked at; nothing is kept.
 */
class ProviderDownloadListener : NotificationListenerService() {
    override fun onListenerConnected() = refresh()

    override fun onListenerDisconnected() {
        downloads.value = emptyList()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == Integrations.GAMENATIVE_PACKAGE) refresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == Integrations.GAMENATIVE_PACKAGE) refresh()
    }

    private fun refresh() {
        val active = try {
            activeNotifications.orEmpty()
        } catch (e: SecurityException) {
            LumenLog.w("LumenDownloads", "Notification access went away", e.message)
            emptyArray()
        }
        downloads.value = active.filter { it.packageName == Integrations.GAMENATIVE_PACKAGE }
            .mapNotNull { parse(it.notification) }
            .distinctBy { it.title }
    }

    companion object {
        private val downloads = MutableStateFlow<List<ProviderDownload>>(emptyList())
        private val DOWNLOADING = Regex("^Downloading (.+) · (\\d{1,3})%$")

        internal fun parse(notification: Notification): ProviderDownload? {
            val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
            val match = DOWNLOADING.find(text.trim()) ?: return null
            return ProviderDownload(match.groupValues[1], match.groupValues[2].toInt().coerceIn(0, 100))
        }

        fun ports(context: Context): GameDownloads = object : GameDownloads {
            override val active: StateFlow<List<ProviderDownload>> = downloads

            override fun hasAccess(): Boolean {
                val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                val me = ComponentName(context, ProviderDownloadListener::class.java)
                return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
            }

            override fun openAccessSettings(): Boolean = try {
                val me = ComponentName(context, ProviderDownloadListener::class.java)
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me.flattenToString())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            } catch (_: android.content.ActivityNotFoundException) {
                false
            }
        }
    }
}
