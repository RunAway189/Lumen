package dev.odinportal.lumen.privileged

import android.os.Parcel
import android.os.Parcelable
import kotlinx.coroutines.flow.StateFlow

data class ServiceInfo(val uid: Int, val pid: Int, val backend: String, val apiVersion: Int) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(uid)
        dest.writeInt(pid)
        dest.writeString(backend)
        dest.writeInt(apiVersion)
    }

    companion object {
        const val UNKNOWN_ID = -1

        @JvmField
        val CREATOR: Parcelable.Creator<ServiceInfo> = object : Parcelable.Creator<ServiceInfo> {
            override fun createFromParcel(source: Parcel): ServiceInfo = ServiceInfo(
                uid = source.readInt(),
                pid = source.readInt(),
                backend = requireNotNull(source.readString()) { "ServiceInfo.backend is missing" },
                apiVersion = source.readInt(),
            )

            override fun newArray(size: Int): Array<ServiceInfo?> = arrayOfNulls(size)
        }
    }
}

sealed interface PrivilegedState {
    data object NotInstalled : PrivilegedState
    data object NotRunning : PrivilegedState
    data object PermissionRequired : PrivilegedState
    data object Connecting : PrivilegedState
    data class Connected(val info: ServiceInfo) : PrivilegedState
    data class Failed(val reason: String) : PrivilegedState
}

enum class SnapshotKey {
    MIN_REFRESH_RATE,
    PEAK_REFRESH_RATE,
    FAN_MODE,
    PERFORMANCE_MODE,
    CHARGING_SEPARATION,
    DEVICE_IDLE_ENABLED,
    SCREEN_BRIGHTNESS,
}

/** A key absent from [values] was not read; a key mapped to null was read and is unset. */
data class DeviceSnapshot(val values: Map<SnapshotKey, String?>, val capturedAtMillis: Long)

sealed interface SnapshotResult {
    data class Success(val snapshot: DeviceSnapshot) : SnapshotResult
    data class Unavailable(val state: PrivilegedState) : SnapshotResult
    data class Failed(val failure: PrivilegedFailure) : SnapshotResult
}

interface PrivilegedGateway {
    val state: StateFlow<PrivilegedState>
    fun start()
    fun requestPermission()
    suspend fun readSnapshot(): DeviceSnapshot?
    fun stop()

    /** Re-evaluates the backend, retrying from a failed or missing state. Starts it if it was stopped. */
    fun reconnect() {
        stop()
        start()
    }

    suspend fun readSnapshotResult(): SnapshotResult =
        readSnapshot()?.let { SnapshotResult.Success(it) } ?: SnapshotResult.Unavailable(state.value)

    /** Freezes [packageName]'s processes (a game paused behind Lumen). A backend that can't says [FreezeResult.Unavailable]. */
    suspend fun freezeApp(packageName: String): FreezeResult = FreezeResult.Unavailable(state.value)

    suspend fun unfreezeApp(packageName: String): FreezeResult = FreezeResult.Unavailable(state.value)

    /**
     * Whether [packageName] still runs: its task and processes as the shell uid sees them (read-only, ADR-0019
     * amendment). A backend that can't look says [RunStateResult.Unavailable].
     */
    suspend fun readRunState(packageName: String): RunStateResult = RunStateResult.Unavailable(state.value)

    /** The id of [packageName]'s newest task (read-only); null when none, or no backend can read it. */
    suspend fun taskIdOf(packageName: String): Int? = null

    /**
     * Puts Lumen's own accessibility service back in Android's enabled list (a force-stop of Lumen takes it out, D-4). The
     * caller names nothing; a backend that can't write secure settings says [AccessibilityEnableResult.Unavailable].
     */
    suspend fun enableOwnAccessibilityService(): AccessibilityEnableResult = AccessibilityEnableResult.Unavailable(state.value)

    /** A game that may be frozen later is starting: a backend that needs time to connect may start now. */
    fun prepareAppFreeze() = Unit

    /** Asks for the permission freezing needs (Shizuku's prompt), when that is what [freezeApp] lacked. */
    fun requestAppFreezePermission() = requestPermission()
}
