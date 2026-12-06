package dev.odinportal.lumen.core.session

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class PlayActivityTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 3) // a Thursday

    private fun at(date: LocalDate, hour: Int) = date.atStartOfDay(zone).plusHours(hour.toLong()).toInstant().toEpochMilli()
    private fun session(game: String, date: LocalDate, minutes: Long) = PlaySession(game, at(date, 20), at(date, 20) + minutes * 60_000)

    @Test
    fun weekStreakMonthAndFacts() {
        val sessions = listOf(
            session("a", today, 30),
            session("a", today.minusDays(1), 90),
            session("b", today.minusDays(2), 10),
            session("b", today.minusDays(5), 60),
            session("a", LocalDate.of(2026, 11, 20), 120),
        )
        val activity = PlayActivity.from(sessions, today, zone)

        assertEquals(listOf(0L, 600_000L, 5_400_000L, 1_800_000L, 0L, 0L, 0L), activity.weekMillis)
        assertEquals(3, activity.streakDays)
        assertEquals(mapOf("a" to 7_200_000L, "b" to 600_000L), activity.monthByGame)
        assertEquals(7_200_000L + 3_600_000L, activity.lastMonthMillis)
        assertEquals(SessionFacts(3, 7_200_000L, 4_800_000L), activity.facts["a"])
    }

    @Test
    fun aStreakStillCountsBeforeTodaysFirstGame() {
        val activity = PlayActivity.from(listOf(session("a", today.minusDays(1), 5), session("a", today.minusDays(2), 5)), today, zone)
        assertEquals(2, activity.streakDays)
    }
}
