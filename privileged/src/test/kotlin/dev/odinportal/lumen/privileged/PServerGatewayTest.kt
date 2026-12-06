package dev.odinportal.lumen.privileged

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PServerGatewayTest {
    private val transport = FakeTransport()
    private val cache = MemoryCache()

    private fun gateway(fingerprint: String = "ayn/odin3/1", timeoutMillis: Long = 1_000) = PServerGateway(
        transport = transport,
        probeCache = cache,
        fingerprint = fingerprint,
        worker = Executor { it.run() },
        bounded = BoundedCaller("test-pserver-call", timeoutMillis),
        clock = { 9L },
    )

    @Test
    fun successfulProbeConnectsAndIsCachedPerFingerprint() {
        val gateway = gateway()
        gateway.start()
        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), gateway.state.value)
        assertEquals(PServerProbeResult.AVAILABLE, cache.entries["ayn/odin3/1"])
        assertEquals(listOf(PServerReadCommand.of(SnapshotKey.SCREEN_BRIGHTNESS).text), transport.commands)
    }

    @Test
    fun absentServiceIsNotInstalledAndNeverExecutes() {
        transport.present = false
        val gateway = gateway()
        gateway.start()
        assertEquals(PrivilegedState.NotInstalled, gateway.state.value)
        assertNull(cache.entries["ayn/odin3/1"])
        assertTrue(transport.commands.isEmpty())
    }

    @Test
    fun failedProbeIsNotCachedAndIsRetriedOnTheNextStart() {
        transport.present = false
        val gateway = gateway()
        gateway.start()
        assertEquals(PrivilegedState.NotInstalled, gateway.state.value)

        transport.present = true
        gateway.reconnect()

        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), gateway.state.value)
        assertEquals(PServerProbeResult.AVAILABLE, cache.entries["ayn/odin3/1"])
    }

    @Test
    fun failureCachedByAnOlderVersionIsProbedAgain() {
        cache.entries["ayn/odin3/1"] = PServerProbeResult.READ_FAILED
        val gateway = gateway()
        gateway.start()
        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), gateway.state.value)
        assertEquals(listOf(PServerReadCommand.of(SnapshotKey.SCREEN_BRIGHTNESS).text), transport.commands)
    }

    @Test
    fun cachedPassOnlyConfirmsPresenceUntilTheCacheIsCleared() {
        val first = gateway()
        first.start()
        transport.commands.clear()

        val second = gateway()
        second.start()
        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), second.state.value)
        assertTrue(transport.commands.isEmpty())

        second.clearProbeCache()
        assertNull(cache.entries["ayn/odin3/1"])
        second.reconnect()
        assertEquals(listOf(PServerReadCommand.of(SnapshotKey.SCREEN_BRIGHTNESS).text), transport.commands)
    }

    @Test
    fun nonNumericProbeOutputFails() {
        transport.output = { "sh: settings: not found" }
        val gateway = gateway()
        gateway.start()
        assertTrue(gateway.state.value is PrivilegedState.Failed)
        assertNull(cache.entries["ayn/odin3/1"])
    }

    @Test
    fun hungProbeTimesOutInsteadOfBlocking() {
        val release = CountDownLatch(1)
        transport.output = {
            release.await()
            "128"
        }
        val gateway = gateway(timeoutMillis = 100)
        gateway.start()
        release.countDown()
        assertTrue(gateway.state.value is PrivilegedState.Failed)
        assertNull(cache.entries["ayn/odin3/1"])
    }

    @Test
    fun readSnapshotRunsOnlyTheAllowlistedCommands() = runBlocking {
        val gateway = gateway()
        gateway.start()
        transport.commands.clear()
        val snapshot = gateway.readSnapshot()!!
        assertEquals(SnapshotKey.entries.map { PServerReadCommand.of(it).text }, transport.commands)
        assertEquals(SnapshotKey.entries.toSet(), snapshot.values.keys)
        assertEquals(9L, snapshot.capturedAtMillis)
    }

    @Test
    fun hungReadFailsTheBackend() = runBlocking {
        val gateway = gateway(timeoutMillis = 100)
        gateway.start()
        val release = CountDownLatch(1)
        transport.output = {
            release.await()
            "1"
        }
        val result = gateway.readSnapshotResult()
        release.countDown()
        assertTrue(result is SnapshotResult.Failed && result.failure is PrivilegedFailure.TimedOut)
        assertTrue(gateway.state.value is PrivilegedState.Failed)
    }

    @Test
    fun compositeFallsBackWhenPServerIsAbsent() = runBlocking {
        transport.present = false
        val fallback = FakeGateway()
        val composite = CompositeGateway(
            primary = gateway(),
            fallback = fallback,
            fallbackAvailable = { true },
            appUidReads = { mapOf(SnapshotKey.SCREEN_BRIGHTNESS to AppUidRead.Readable("100")) },
            scope = CoroutineScope(Dispatchers.Unconfined),
            clock = { 3L },
        )
        composite.start()
        assertTrue(fallback.started)
        assertEquals(PrivilegedState.PermissionRequired, composite.state.value)

        composite.requestPermission()
        assertTrue(fallback.permissionRequested)

        val partial = composite.readSnapshot()!!
        assertEquals(mapOf(SnapshotKey.SCREEN_BRIGHTNESS to "100"), partial.values)

        fallback.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 1, PrivilegedApi.BACKEND_SHIZUKU, 1))
        assertTrue(composite.state.value is PrivilegedState.Connected)
        val merged = composite.readSnapshot()!!
        assertEquals("100", merged.values[SnapshotKey.SCREEN_BRIGHTNESS])
        assertEquals("fallback", merged.values[SnapshotKey.FAN_MODE])
        composite.stop()
        assertTrue(fallback.stopped)
    }

    @Test
    fun compositeReportsNoneWhenNothingIsAvailable() {
        transport.present = false
        val fallback = FakeGateway()
        val composite = CompositeGateway(
            primary = gateway(),
            fallback = fallback,
            fallbackAvailable = { false },
            appUidReads = { emptyMap() },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        composite.start()
        assertEquals(PrivilegedState.NotInstalled, composite.state.value)
        assertTrue(!fallback.started)
    }

    @Test
    fun compositePrefersPServerWhenItsProbePasses() {
        val fallback = FakeGateway()
        val composite = CompositeGateway(
            primary = gateway(),
            fallback = fallback,
            fallbackAvailable = { true },
            appUidReads = { emptyMap() },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        composite.start()
        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), composite.state.value)
        assertTrue(!fallback.started)
    }

    @Test
    fun compositeReconnectSwitchesToPServerRegisteredAfterBoot() {
        transport.present = false
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        assertTrue(fallback.started)

        transport.present = true
        composite.reconnect()

        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), composite.state.value)
        assertTrue(composite.activeBackend !== fallback)
        assertTrue(fallback.stopped)
    }

    @Test
    fun compositeReconnectDetectsShizukuInstalledAfterStart() {
        transport.present = false
        var shizukuInstalled = false
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { shizukuInstalled })
        composite.start()
        assertEquals(PrivilegedState.NotInstalled, composite.state.value)

        shizukuInstalled = true
        composite.reconnect()

        assertTrue(fallback.started)
        assertEquals(PrivilegedState.PermissionRequired, composite.state.value)
    }

    @Test
    fun compositeReconnectRetriesAFailedFallback() {
        transport.present = false
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        fallback.mutableState.value = PrivilegedState.Failed("service died")
        assertTrue(composite.state.value is PrivilegedState.Failed)

        composite.reconnect()

        assertEquals(1, fallback.reconnects)
        assertEquals(PrivilegedState.PermissionRequired, composite.state.value)
    }

    @Test
    fun compositeReconnectKeepsAConnectedPServer() {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        val checks = transport.presenceChecks

        composite.reconnect()

        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), composite.state.value)
        assertEquals(checks, transport.presenceChecks)
        assertTrue(!fallback.started)
    }

    @Test
    fun compositeReconnectStartsAStoppedComposite() {
        val composite = composite(FakeGateway(), fallbackAvailable = { true })

        composite.reconnect()

        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), composite.state.value)
    }

    @Test
    fun pserverAloneNeverFreezes() = runBlocking {
        val gateway = gateway()
        gateway.start()
        assertEquals(FreezeResult.Unavailable(PrivilegedState.Connected(PServerGateway.SERVICE_INFO)), gateway.freezeApp("com.retroarch"))
        assertEquals(listOf(PServerReadCommand.of(SnapshotKey.SCREEN_BRIGHTNESS).text), transport.commands)
    }

    @Test
    fun compositeFreezesThroughShizukuStartedBesidePServer() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        assertTrue(!fallback.started)

        composite.prepareAppFreeze()
        assertTrue(fallback.started)
        fallback.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 7, PrivilegedApi.BACKEND_SHIZUKU, PrivilegedApi.VERSION))

        assertEquals(FreezeResult.Done(1), composite.freezeApp("com.retroarch"))
        assertEquals(listOf("com.retroarch"), fallback.freezeRequests)
        assertEquals(PrivilegedState.Connected(PServerGateway.SERVICE_INFO), composite.state.value)

        composite.requestAppFreezePermission()
        assertTrue(fallback.permissionRequested)

        composite.stop()
        assertTrue(fallback.stopped)
    }

    @Test
    fun compositeWithoutShizukuCantFreeze() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { false })
        composite.start()
        assertTrue(composite.freezeApp("com.retroarch") is FreezeResult.Unavailable)
        assertTrue(!fallback.started)
        assertTrue(fallback.freezeRequests.isEmpty())
    }

    @Test
    fun compositeReadsRunStateThroughShizukuBesidePServer() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        assertTrue(gateway().readRunState("com.retroarch") is RunStateResult.Unavailable)
        // a first read starts Shizuku beside PServer, as a freeze does
        composite.prepareAppFreeze()
        // not granted yet: no wait, nothing seen
        assertEquals(RunStateResult.Unavailable(PrivilegedState.PermissionRequired), composite.readRunState("com.retroarch"))
        fallback.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 7, PrivilegedApi.BACKEND_SHIZUKU, PrivilegedApi.VERSION))
        assertEquals(RunStateResult.Seen(PackageRunState(true, true, false)), composite.readRunState("com.retroarch"))
        assertTrue(fallback.started)
        assertEquals(listOf("com.retroarch", "com.retroarch"), fallback.runStateRequests)
    }

    @Test
    fun compositeWithoutShizukuCantReadRunState() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { false })
        composite.start()
        assertTrue(composite.readRunState("com.retroarch") is RunStateResult.Unavailable)
        assertTrue(fallback.runStateRequests.isEmpty())
    }

    @Test
    fun compositeTurnsTheServiceBackOnThroughShizukuBesidePServer() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        assertTrue(gateway().enableOwnAccessibilityService() is AccessibilityEnableResult.Unavailable)
        // Shizuku is started beside PServer; not granted: not waited for, nothing written
        assertEquals(
            AccessibilityEnableResult.Unavailable(PrivilegedState.PermissionRequired),
            composite.enableOwnAccessibilityService(),
        )
        assertTrue(fallback.started)
        fallback.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 7, PrivilegedApi.BACKEND_SHIZUKU, PrivilegedApi.VERSION))
        assertEquals(AccessibilityEnableResult.Enabled, composite.enableOwnAccessibilityService())
        assertEquals(2, fallback.accessibilityRequests)
    }

    @Test
    fun compositeWaitsForAShizukuThatIsStillComingUp() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { true })
        composite.start()
        composite.prepareAppFreeze()
        fallback.mutableState.value = PrivilegedState.Connecting
        launch {
            delay(50)
            fallback.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 7, PrivilegedApi.BACKEND_SHIZUKU, PrivilegedApi.VERSION))
        }
        assertEquals(AccessibilityEnableResult.Enabled, composite.enableOwnAccessibilityService())
    }

    @Test
    fun compositeWithoutShizukuCantTurnTheServiceOn() = runBlocking {
        val fallback = FakeGateway()
        val composite = composite(fallback, fallbackAvailable = { false })
        composite.start()
        assertTrue(composite.enableOwnAccessibilityService() is AccessibilityEnableResult.Unavailable)
        assertEquals(0, fallback.accessibilityRequests)
        val stopped = composite(FakeGateway(), fallbackAvailable = { true })
        assertEquals(AccessibilityEnableResult.Unavailable(PrivilegedState.NotRunning), stopped.enableOwnAccessibilityService())
    }

    @Test
    fun stoppedCompositeCantFreeze() = runBlocking {
        val composite = composite(FakeGateway(), fallbackAvailable = { true })
        assertEquals(FreezeResult.Unavailable(PrivilegedState.NotRunning), composite.freezeApp("com.retroarch"))
    }

    private fun composite(fallback: FakeGateway, fallbackAvailable: () -> Boolean) = CompositeGateway(
        primary = gateway(),
        fallback = fallback,
        fallbackAvailable = fallbackAvailable,
        appUidReads = { emptyMap() },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    private class FakeTransport : PServerTransport {
        var present = true
        var presenceChecks = 0
        var output: (PServerReadCommand) -> String? = { "128\n" }
        val commands = mutableListOf<String>()

        override fun isServicePresent(): Boolean {
            presenceChecks += 1
            return present
        }
        override fun read(command: PServerReadCommand): String? {
            synchronized(commands) { commands += command.text }
            return output(command)
        }
    }

    private class MemoryCache : PServerProbeCache {
        val entries = mutableMapOf<String, PServerProbeResult>()
        override fun read(fingerprint: String) = entries[fingerprint]
        override fun write(fingerprint: String, result: PServerProbeResult) {
            entries[fingerprint] = result
        }

        override fun clear() {
            entries.clear()
        }
    }

    private class FakeGateway : PrivilegedGateway {
        val mutableState = MutableStateFlow<PrivilegedState>(PrivilegedState.NotRunning)
        override val state: StateFlow<PrivilegedState> = mutableState
        var started = false
        var stopped = false
        var permissionRequested = false
        var reconnects = 0
        val freezeRequests = mutableListOf<String>()

        override fun start() {
            started = true
            mutableState.value = PrivilegedState.PermissionRequired
        }

        override fun reconnect() {
            reconnects += 1
            mutableState.value = PrivilegedState.PermissionRequired
        }

        override fun requestPermission() {
            permissionRequested = true
        }

        override suspend fun readSnapshot(): DeviceSnapshot? =
            if (state.value is PrivilegedState.Connected) {
                DeviceSnapshot(SnapshotKey.entries.associateWith { "fallback" }, 1L)
            } else {
                null
            }

        override suspend fun freezeApp(packageName: String): FreezeResult {
            freezeRequests += packageName
            return if (state.value is PrivilegedState.Connected) FreezeResult.Done(1) else FreezeResult.Unavailable(state.value)
        }

        val runStateRequests = mutableListOf<String>()

        override suspend fun readRunState(packageName: String): RunStateResult {
            runStateRequests += packageName
            return if (state.value is PrivilegedState.Connected) {
                RunStateResult.Seen(PackageRunState(hasTask = true, hasAppProcess = true, hasChildProcess = false))
            } else {
                RunStateResult.Unavailable(state.value)
            }
        }

        var accessibilityRequests = 0

        override suspend fun enableOwnAccessibilityService(): AccessibilityEnableResult {
            accessibilityRequests += 1
            return if (state.value is PrivilegedState.Connected) {
                AccessibilityEnableResult.Enabled
            } else {
                AccessibilityEnableResult.Unavailable(state.value)
            }
        }

        override fun stop() {
            stopped = true
        }
    }
}
