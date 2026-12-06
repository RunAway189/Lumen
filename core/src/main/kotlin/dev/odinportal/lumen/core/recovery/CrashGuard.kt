package dev.odinportal.lumen.core.recovery

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import dev.odinportal.lumen.core.diagnostics.RecentLog
import java.io.File

/**
 * Crash-loop guard (ADR-0014). Plain files in `noBackupFilesDir`, no database, synchronous on purpose:
 * - [markLaunchStarted] runs in `Application.onCreate` and writes a marker with the start time.
 * - [markLaunchHealthy] runs after the first frame + [HEALTHY_AFTER_MS] and clears marker and counter.
 * - A launch counts as crashed when the uncaught handler fires before it was healthy, or when the next
 *   start still finds a recent marker and the system recorded a crash or ANR as the last exit (a low
 *   memory kill, swipe-away or app update leaves a marker too). Without an exit record the marker counts.
 * - After [CRASH_LAUNCH_THRESHOLD] consecutive crashed launches, [shouldEnterRecovery] is true.
 */
class CrashGuard(
    private val context: Context,
    private val lastExitReason: () -> Int? = { lastMainProcessExitReason(context) },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dir: File get() = File(context.noBackupFilesDir, "crash_guard").apply { mkdirs() }
    private val markerFile: File get() = File(dir, "launch_marker")
    private val counterFile: File get() = File(dir, "crash_launches")
    private val summaryFile: File get() = File(dir, "last_crash.txt")

    @Volatile
    private var handlerInstalled = false

    @Synchronized
    fun installUncaughtHandler() {
        if (handlerInstalled) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrash(thread, throwable)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
        handlerInstalled = true
    }

    fun shouldEnterRecovery(): Boolean = crashLaunches() >= CRASH_LAUNCH_THRESHOLD

    @Synchronized
    fun markLaunchStarted() {
        val now = clock()
        val previousStart = markerFile.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        if (previousStart != null && now - previousStart in 0..CRASH_LOOP_WINDOW_MS && lastExitWasCrash()) {
            writeCrashLaunches(crashLaunches() + 1)
        }
        markerFile.writeText(now.toString())
    }

    @Synchronized
    fun markLaunchHealthy() {
        markerFile.delete()
        writeCrashLaunches(0)
    }

    @Synchronized
    fun reset() {
        markerFile.delete()
        counterFile.delete()
        summaryFile.delete()
    }

    fun lastCrashSummary(): String? = summaryFile.takeIf { it.exists() }?.readText()

    @Synchronized
    private fun recordCrash(thread: Thread, throwable: Throwable) {
        RecentLog.record('F', "LumenCrash", if (thread.name == "main") "crash on the main thread" else "crash on a background thread", throwable)
        if (markerFile.exists()) {
            writeCrashLaunches(crashLaunches() + 1)
            markerFile.delete()
        }
        summaryFile.writeText(redactedSummary(thread, throwable, clock()))
    }

    private fun crashLaunches(): Int = counterFile.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0

    private fun writeCrashLaunches(count: Int) = counterFile.writeText(count.toString())

    private fun lastExitWasCrash(): Boolean {
        val reason = lastExitReason() ?: return true
        return reason in CRASH_EXIT_REASONS
    }

    companion object {
        const val CRASH_LAUNCH_THRESHOLD = 2
        const val HEALTHY_AFTER_MS = 10_000L
        const val CRASH_LOOP_WINDOW_MS = 2 * 60_000L
        private const val MAX_FRAMES = 12
        private const val MAX_CAUSES = 4
        private const val MAX_SUMMARY_CHARS = 4_096
        private const val EXIT_HISTORY_SIZE = 5
        private val CRASH_EXIT_REASONS = setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
        )

        /** Most recent exit of the main process, or null when the system kept no record. */
        fun lastMainProcessExitReason(context: Context): Int? {
            val activityManager = context.getSystemService(ActivityManager::class.java)
            val processName = context.applicationInfo.processName ?: context.packageName
            return activityManager
                .getHistoricalProcessExitReasons(context.packageName, 0, EXIT_HISTORY_SIZE)
                .filter { it.processName == processName }
                .maxByOrNull { it.timestamp }
                ?.reason
        }

        /**
         * Exception types and stack frames only. Messages are dropped because they can carry paths,
         * host names or ids.
         */
        fun redactedSummary(thread: Thread, throwable: Throwable, atMillis: Long): String {
            val text = buildString {
                appendLine("time=$atMillis thread=${if (thread.name == "main") "main" else "background"}")
                var current: Throwable? = throwable
                var depth = 0
                while (current != null && depth < MAX_CAUSES) {
                    appendLine(if (depth == 0) current.javaClass.name else "Caused by: ${current.javaClass.name}")
                    current.stackTrace.take(MAX_FRAMES).forEach { frame ->
                        appendLine("  at ${frame.className}.${frame.methodName}:${frame.lineNumber}")
                    }
                    current = current.cause?.takeIf { it !== current }
                    depth++
                }
            }
            return text.take(MAX_SUMMARY_CHARS)
        }
    }
}
