package dev.odinportal.lumen.privileged

import android.content.Context
import android.os.Build
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

internal enum class PServerProbeResult { AVAILABLE, SERVICE_ABSENT, READ_FAILED, TIMED_OUT }

internal interface PServerProbeCache {
    fun read(fingerprint: String): PServerProbeResult?
    fun write(fingerprint: String, result: PServerProbeResult)
    fun clear()
}

internal class SharedPreferencesProbeCache(private val context: Context) : PServerProbeCache {
    private val preferences by lazy { context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }

    override fun read(fingerprint: String): PServerProbeResult? {
        if (preferences.getString(KEY_FINGERPRINT, null) != fingerprint) return null
        val stored = preferences.getString(KEY_RESULT, null) ?: return null
        return PServerProbeResult.entries.firstOrNull { it.name == stored }
    }

    override fun write(fingerprint: String, result: PServerProbeResult) {
        preferences.edit()
            .putString(KEY_FINGERPRINT, fingerprint)
            .putString(KEY_RESULT, result.name)
            .apply()
    }

    override fun clear() {
        preferences.edit()
            .remove(KEY_FINGERPRINT)
            .remove(KEY_RESULT)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "lumen_privileged_probe"
        const val KEY_FINGERPRINT = "pserver.fingerprint"
        const val KEY_RESULT = "pserver.result"
    }
}

/**
 * Tier 1 backend through AYN's stock PServer, read-only. Probed on a background thread; only a passing
 * probe is cached per firmware fingerprint, so a failure (e.g. PServer not registered yet at boot) is
 * probed again on the next [start]. Every transact is bounded. It doesn't freeze apps (the default
 * [FreezeResult.Unavailable]): that command would carry a pid found from a package name, and PServer commands are built
 * only from fixed enums (SECURITY.md principle 7, ADR-0019).
 */
class PServerGateway internal constructor(
    private val transport: PServerTransport,
    private val probeCache: PServerProbeCache,
    private val fingerprint: String,
    private val worker: Executor,
    private val bounded: BoundedCaller,
    private val clock: () -> Long = System::currentTimeMillis,
) : PrivilegedGateway {

    constructor(context: Context) : this(
        transport = BinderPServerTransport(),
        probeCache = SharedPreferencesProbeCache(context.applicationContext),
        fingerprint = Build.FINGERPRINT,
        worker = Executors.newSingleThreadExecutor(daemonThreads("lumen-pserver-probe")),
        bounded = BoundedCaller("lumen-pserver-call", CALL_TIMEOUT_MILLIS),
    )

    private val lock = Any()
    private val mutableState = MutableStateFlow<PrivilegedState>(PrivilegedState.NotRunning)
    override val state: StateFlow<PrivilegedState> = mutableState.asStateFlow()

    private var started = false
    private var generation = 0

    override fun start() {
        val probeGeneration = synchronized(lock) {
            if (started) return
            started = true
            generation += 1
            mutableState.value = PrivilegedState.Connecting
            generation
        }
        worker.execute { resolve(probeGeneration) }
    }

    override fun requestPermission() = Unit

    override suspend fun readSnapshot(): DeviceSnapshot? =
        (readSnapshotResult() as? SnapshotResult.Success)?.snapshot

    override suspend fun readSnapshotResult(): SnapshotResult {
        val (readGeneration, currentState) = synchronized(lock) { generation to mutableState.value }
        if (currentState !is PrivilegedState.Connected) return SnapshotResult.Unavailable(currentState)
        return withContext(Dispatchers.IO) {
            try {
                val values = SnapshotKey.entries.associateWith { key ->
                    SnapshotValues.decode(bounded.call { transport.read(PServerReadCommand.of(key)) })
                }
                SnapshotResult.Success(DeviceSnapshot(values, clock()))
            } catch (failure: PrivilegedFailure) {
                if (failure is PrivilegedFailure.TimedOut || failure is PrivilegedFailure.StillHung) {
                    synchronized(lock) {
                        if (readGeneration == generation) {
                            mutableState.value = PrivilegedState.Failed("PServer call hung: ${failure.message}")
                        }
                    }
                }
                SnapshotResult.Failed(failure)
            }
        }
    }

    override fun stop() {
        synchronized(lock) {
            if (!started) return
            started = false
            generation += 1
            mutableState.value = PrivilegedState.NotRunning
        }
    }

    /** Forgets a passing probe so the next [start] probes PServer again. */
    fun clearProbeCache() {
        probeCache.clear()
    }

    private fun resolve(probeGeneration: Int) {
        val next = if (probeCache.read(fingerprint) == PServerProbeResult.AVAILABLE) {
            confirmPresent()
        } else {
            val result = probe()
            if (result == PServerProbeResult.AVAILABLE) probeCache.write(fingerprint, result)
            stateFor(result)
        }
        synchronized(lock) {
            if (probeGeneration == generation) mutableState.value = next
        }
    }

    private fun probe(): PServerProbeResult {
        try {
            if (!bounded.call { transport.isServicePresent() }) return PServerProbeResult.SERVICE_ABSENT
            val raw = bounded.call { transport.read(PServerReadCommand.of(PROBE_KEY)) }
            return if (SnapshotValues.decode(raw)?.toIntOrNull() != null) {
                PServerProbeResult.AVAILABLE
            } else {
                PServerProbeResult.READ_FAILED
            }
        } catch (timeout: PrivilegedFailure.TimedOut) {
            return PServerProbeResult.TIMED_OUT
        } catch (hung: PrivilegedFailure.StillHung) {
            return PServerProbeResult.TIMED_OUT
        } catch (failure: PrivilegedFailure) {
            return PServerProbeResult.READ_FAILED
        }
    }

    private fun confirmPresent(): PrivilegedState = try {
        if (bounded.call { transport.isServicePresent() }) {
            stateFor(PServerProbeResult.AVAILABLE)
        } else {
            PrivilegedState.Failed("PServer passed its probe on this firmware but is not registered now")
        }
    } catch (failure: PrivilegedFailure) {
        PrivilegedState.Failed("PServer lookup failed: ${failure.message}")
    }

    private fun stateFor(result: PServerProbeResult): PrivilegedState = when (result) {
        PServerProbeResult.AVAILABLE -> PrivilegedState.Connected(SERVICE_INFO)
        PServerProbeResult.SERVICE_ABSENT -> PrivilegedState.NotInstalled
        PServerProbeResult.READ_FAILED -> PrivilegedState.Failed("PServer probe read failed")
        PServerProbeResult.TIMED_OUT -> PrivilegedState.Failed("PServer probe timed out")
    }

    internal companion object {
        const val CALL_TIMEOUT_MILLIS = 3_000L
        val PROBE_KEY = SnapshotKey.SCREEN_BRIGHTNESS
        val SERVICE_INFO = ServiceInfo(
            uid = ServiceInfo.UNKNOWN_ID,
            pid = ServiceInfo.UNKNOWN_ID,
            backend = PrivilegedApi.BACKEND_PSERVER,
            apiVersion = PrivilegedApi.VERSION,
        )
    }
}
