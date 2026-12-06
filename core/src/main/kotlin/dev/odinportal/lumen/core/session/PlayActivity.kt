package dev.odinportal.lumen.core.session

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One closed play session, in wall-clock millis. */
data class PlaySession(val gameId: String, val startedAt: Long, val endedAt: Long) {
    val millis: Long get() = (endedAt - startedAt).coerceAtLeast(0)
}

/** A game's sessions in figures (Selene's Sessions.Facts): how many, the longest and about how long each. */
data class SessionFacts(val count: Int, val longestMillis: Long, val averageMillis: Long)

/**
 * Selene's Activity figures from Lumen's sessions: this week Monday to Sunday ([weekMillis]), the streak of days played
 * up to today (or yesterday), this month and last month by game, and each game's session facts.
 */
data class PlayActivity(
    val weekMillis: List<Long>,
    val streakDays: Int,
    val monthByGame: Map<String, Long>,
    val lastMonthMillis: Long,
    val facts: Map<String, SessionFacts>,
) {
    companion object {
        val EMPTY = PlayActivity(List(7) { 0L }, 0, emptyMap(), 0L, emptyMap())

        /** [gameIdFor] names the game each session counts for (one Steam game's copies as one), or null to leave it out. */
        fun from(sessions: List<PlaySession>, today: LocalDate, zone: ZoneId, gameIdFor: (String) -> String? = { it }): PlayActivity =
            count(sessions.mapNotNull { session -> gameIdFor(session.gameId)?.let { if (it == session.gameId) session else session.copy(gameId = it) } }, today, zone)

        private fun count(sessions: List<PlaySession>, today: LocalDate, zone: ZoneId): PlayActivity {
            fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val week = LongArray(7)
            val byDay = HashMap<LocalDate, Long>()
            val month = HashMap<String, Long>()
            var lastMonth = 0L
            val thisMonth = today.withDayOfMonth(1)
            val previousMonth = thisMonth.minusMonths(1)
            for (session in sessions) {
                val day = dayOf(session.startedAt)
                byDay.merge(day, session.millis, Long::plus)
                val index = java.time.temporal.ChronoUnit.DAYS.between(monday, day).toInt()
                if (index in 0..6) week[index] += session.millis
                when {
                    !day.isBefore(thisMonth) && !day.isAfter(today) -> month.merge(session.gameId, session.millis, Long::plus)
                    !day.isBefore(previousMonth) && day.isBefore(thisMonth) -> lastMonth += session.millis
                }
            }
            var streak = 0
            var cursor = if ((byDay[today] ?: 0L) > 0) today else today.minusDays(1)
            while ((byDay[cursor] ?: 0L) > 0) {
                streak++
                cursor = cursor.minusDays(1)
            }
            val facts = sessions.filter { it.millis > 0 }.groupBy { it.gameId }.mapValues { (_, list) ->
                SessionFacts(list.size, list.maxOf { it.millis }, list.sumOf { it.millis } / list.size)
            }
            return PlayActivity(week.toList(), streak, month.filterValues { it > 0 }, lastMonth, facts)
        }
    }
}
