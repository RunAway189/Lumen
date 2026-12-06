package dev.odinportal.lumen.core.diagnostics

import android.util.Log
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Lumen's warnings and errors: to logcat as before, and the last [RecentLog.CAPACITY] to [RecentLog] for Settings >
 * Report a problem. [message] must be fixed text (no game titles, names, paths, URLs or ids): only it and the
 * exception's class reach the report. [detail] (anything variable, e.g. `e.message` or a title) goes to logcat only.
 */
object LumenLog {
    fun w(tag: String, message: String, detail: Any? = null, error: Throwable? = null) {
        Log.w(tag, logcatText(message, detail), error)
        RecentLog.record('W', tag, message, error)
    }

    fun e(tag: String, message: String, detail: Any? = null, error: Throwable? = null) {
        Log.e(tag, logcatText(message, detail), error)
        RecentLog.record('E', tag, message, error)
    }

    private fun logcatText(message: String, detail: Any?): String = if (detail == null) message else "$message: $detail"
}

/** The recent warnings, errors and crashes of this run, in memory only (nothing is written anywhere). */
object RecentLog {
    const val CAPACITY = 50
    private const val MAX_LINE = 160
    private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun record(level: Char, tag: String, message: String, error: Throwable? = null, at: LocalTime = LocalTime.now()) {
        val cause = error?.let { " (${it.javaClass.simpleName})" }.orEmpty()
        lines.addLast("${TIME.format(at)} $level $tag: $message$cause".take(MAX_LINE))
        while (lines.size > CAPACITY) lines.removeFirst()
    }

    /** Oldest first. */
    @Synchronized
    fun lines(): List<String> = lines.toList()

    @Synchronized
    fun clear() = lines.clear()
}
