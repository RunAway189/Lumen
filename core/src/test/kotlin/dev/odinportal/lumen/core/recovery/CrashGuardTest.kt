package dev.odinportal.lumen.core.recovery

import android.app.ApplicationExitInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrashGuardTest {
    private var now = 1_000_000L
    private val context get() = RuntimeEnvironment.getApplication()
    private var originalHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        CrashGuard(context).reset()
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
    }

    @Test
    fun healthyLaunchesNeverEnterRecovery() {
        repeat(5) {
            val guard = newProcess()
            guard.markLaunchStarted()
            now += 15_000
            guard.markLaunchHealthy()
        }

        assertFalse(newProcess().shouldEnterRecovery())
    }

    @Test
    fun twoConsecutiveUnfinishedLaunchesEnterRecovery() {
        newProcess().markLaunchStarted()
        now += 3_000
        newProcess().markLaunchStarted()
        assertFalse(newProcess().shouldEnterRecovery())

        now += 3_000
        val third = newProcess()
        third.markLaunchStarted()

        assertTrue(third.shouldEnterRecovery())
    }

    @Test
    fun oneCrashAloneDoesNotEnterRecovery() {
        crashLaunch(after = 2_000)

        assertFalse(newProcess().shouldEnterRecovery())
    }

    @Test
    fun twoEarlyUncaughtCrashesEnterRecovery() {
        crashLaunch(after = 2_000)
        crashLaunch(after = 2_000)

        val next = newProcess()
        next.markLaunchStarted()

        assertTrue(next.shouldEnterRecovery())
    }

    @Test
    fun crashBeforeTheLaunchWasMarkedHealthyCountsHoweverLate() {
        crashLaunch(after = 2_000)
        crashLaunch(after = 30_000)

        assertTrue(newProcess().shouldEnterRecovery())
    }

    @Test
    fun crashAfterTheLaunchWasMarkedHealthyIsNotCounted() {
        crashLaunch(after = 2_000)
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
        val guard = newProcess()
        guard.markLaunchStarted()
        guard.installUncaughtHandler()
        now += 12_000
        guard.markLaunchHealthy()
        now += 60_000
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), RuntimeException("late"))
        Thread.setDefaultUncaughtExceptionHandler(handler)
        now += 1_000
        crashLaunch(after = 2_000)

        assertFalse(newProcess().shouldEnterRecovery())
    }

    @Test
    fun staleMarkersAfterLowMemoryKillsOrUpdatesAreNotCrashes() {
        newProcess().markLaunchStarted()
        now += 3_000
        newProcess(lastExit = ApplicationExitInfo.REASON_LOW_MEMORY).markLaunchStarted()
        now += 3_000
        val guard = newProcess(lastExit = ApplicationExitInfo.REASON_PACKAGE_UPDATED)
        guard.markLaunchStarted()

        assertFalse(guard.shouldEnterRecovery())
    }

    @Test
    fun staleMarkersAfterNativeCrashOrAnrEnterRecovery() {
        newProcess().markLaunchStarted()
        now += 3_000
        newProcess(lastExit = ApplicationExitInfo.REASON_CRASH_NATIVE).markLaunchStarted()
        now += 3_000
        val guard = newProcess(lastExit = ApplicationExitInfo.REASON_ANR)
        guard.markLaunchStarted()

        assertTrue(guard.shouldEnterRecovery())
    }

    @Test
    fun healthyLaunchResetsTheConsecutiveCount() {
        crashLaunch(after = 2_000)
        val healthy = newProcess()
        healthy.markLaunchStarted()
        now += 12_000
        healthy.markLaunchHealthy()
        crashLaunch(after = 2_000)

        assertFalse(newProcess().shouldEnterRecovery())
    }

    @Test
    fun staleMarkerFromLongAgoIsNotACrashLoop() {
        newProcess().markLaunchStarted()
        now += 60 * 60_000
        newProcess().markLaunchStarted()
        now += 60 * 60_000
        val guard = newProcess()
        guard.markLaunchStarted()

        assertFalse(guard.shouldEnterRecovery())
    }

    @Test
    fun resetLeavesRecovery() {
        crashLaunch(after = 1_000)
        crashLaunch(after = 1_000)
        val guard = newProcess()
        assertTrue(guard.shouldEnterRecovery())

        guard.reset()

        assertFalse(guard.shouldEnterRecovery())
        assertNull(guard.lastCrashSummary())
    }

    @Test
    fun uncaughtHandlerChainsAndWritesRedactedSummary() {
        val chained = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> chained += e }
        val guard = newProcess()
        guard.markLaunchStarted()
        guard.installUncaughtHandler()
        val crash = IllegalStateException("host tonky-pc at /sdcard/private", RuntimeException("secret 76561198000000000"))

        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), crash)

        assertEquals(listOf<Throwable>(crash), chained)
        val summary = guard.lastCrashSummary()!!
        assertTrue(summary.contains("java.lang.IllegalStateException"))
        assertTrue(summary.contains("Caused by: java.lang.RuntimeException"))
        assertTrue(summary.contains("CrashGuardTest"))
        assertFalse(summary.contains("tonky"))
        assertFalse(summary.contains("/sdcard"))
        assertFalse(summary.contains("7656119"))
    }

    private fun newProcess(lastExit: Int? = null) = CrashGuard(context, lastExitReason = { lastExit }) { now }

    private fun crashLaunch(after: Long) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
        val guard = newProcess()
        guard.markLaunchStarted()
        guard.installUncaughtHandler()
        now += after
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), RuntimeException("boom"))
        Thread.setDefaultUncaughtExceptionHandler(previous)
        now += 1_000
    }
}
