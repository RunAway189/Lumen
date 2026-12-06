package dev.odinportal.lumen.privileged

import android.content.ContentResolver
import android.provider.Settings

sealed interface AppUidRead {
    data class Readable(val value: String?) : AppUidRead
    data class Denied(val reason: String) : AppUidRead
    data object NotASetting : AppUidRead
}

/** Reads each snapshot key's System setting from Lumen's own uid, without any privileged backend (U8). */
class AppUidSettingsReader(private val resolver: ContentResolver) {
    fun readAll(): Map<SnapshotKey, AppUidRead> = SnapshotKey.entries.associateWith(::read)

    fun read(key: SnapshotKey): AppUidRead {
        val read = SnapshotReads.of(key) as? SnapshotRead.SystemSetting ?: return AppUidRead.NotASetting
        return try {
            AppUidRead.Readable(SnapshotValues.decode(Settings.System.getString(resolver, read.name)))
        } catch (denied: SecurityException) {
            AppUidRead.Denied(denied.message ?: "SecurityException")
        } catch (invalid: PrivilegedFailure.InvalidReply) {
            AppUidRead.Denied(invalid.message ?: "invalid value")
        }
    }
}
