package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.home.shell.KidsSettings
import dev.odinportal.lumen.home.shell.PlayTime
import dev.odinportal.lumen.home.shell.SignedInSpan
import java.time.ZoneId

/**
 * The quick panel's play figures (ADR-0020): how long this session has been in front ([sessionMillis], null when Lumen
 * has no open session for the game), today's total for every game, and a kids' profile's time left today ([leftMillis],
 * null for anyone else or with no limit).
 */
data class PlayFigures(val sessionMillis: Long?, val todayMillis: Long, val leftMillis: Long? = null) {
    /** "Playing for 1h 12m · Today 2h 5m" (the session part only while there is one). */
    val line: String
        get() = listOfNotNull(sessionMillis?.let { "Playing for ${short(it)}" }, "Today ${short(todayMillis)}").joinToString(" · ")

    /** "48m left today", or that the day's time is used up; null without a limit. */
    val leftLine: String?
        get() = leftMillis?.let { if (it <= 0L) "No play time left today" else "${short(it)} left today" }

    /** Ten minutes or less left: the line is shown in the warning colour. */
    val lowOnTime: Boolean get() = leftMillis != null && leftMillis <= LOW_MILLIS

    companion object {
        private const val LOW_MILLIS = 10 * 60_000L

        /** "1h 12m", "12m", "under a minute"; minutes are rounded down, as a clock does. */
        fun short(millis: Long): String {
            val minutes = millis.coerceAtLeast(0L) / 60_000L
            val hours = minutes / 60
            return when {
                minutes < 1 -> "under a minute"
                hours == 0L -> "${minutes}m"
                else -> "${hours}h ${minutes % 60}m"
            }
        }

        /**
         * The figures at [now]: [played] is every session as long as its game was in front (the open one so far),
         * [wallClock] every session from its start to its end (the open one to now), as the kids' limit counts it when it
         * stops a launch ([dev.odinportal.lumen.home.shell.ShellController.kidsPlayedToday]), so the time left here is
         * the time left there.
         */
        fun of(
            sessionMillis: Long?,
            played: List<PlaySession>,
            wallClock: List<PlaySession>,
            kids: KidsSettings?,
            now: Long,
            zone: ZoneId,
        ): PlayFigures {
            val today = PlayTime.playedToday(played, listOf(SignedInSpan(Long.MIN_VALUE, null)), now, zone)
            val limit = kids?.limit?.millis
            val left = if (kids == null || limit == null) null else (limit - PlayTime.playedToday(wallClock, kids.signedIn, now, zone)).coerceAtLeast(0L)
            return PlayFigures(sessionMillis, today, left)
        }

        /** When the shown minutes next change: on the session's next whole minute, at most a minute away. */
        fun nextChangeMillis(figures: PlayFigures?): Long {
            val session = figures?.sessionMillis ?: return 60_000L
            return 60_000L - session.coerceAtLeast(0L) % 60_000L
        }
    }
}
