package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.home.shell.KidsSettings
import dev.odinportal.lumen.home.shell.PlayLimit
import dev.odinportal.lumen.home.shell.SignedInSpan
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPlayTimeTest {
    private val zone = ZoneId.of("Europe/London")
    private fun at(hour: Int, minute: Int = 0, day: Int = 6): Long = LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    private val minute = 60_000L

    @Test
    fun theHeaderSaysHowLongThisSessionAndTodayHaveRun() {
        assertEquals("Playing for 1h 12m · Today 2h 5m", PlayFigures(72 * minute, 125 * minute).line)
        assertEquals("Playing for 12m · Today 12m", PlayFigures(12 * minute + 59_000, 12 * minute).line)
        assertEquals("Playing for under a minute · Today 3h 0m", PlayFigures(30_000, 180 * minute).line)
        // no open session for the game (Lumen didn't see it start): today's total only
        assertEquals("Today 45m", PlayFigures(null, 45 * minute).line)
        assertNull(PlayFigures(5 * minute, 5 * minute).leftLine)
    }

    @Test
    fun aKidsProfileSeesItsTimeLeftAndTheWarningNearTheEnd() {
        assertEquals("48m left today", PlayFigures(null, 0, leftMillis = 48 * minute + 30_000).leftLine)
        assertEquals("1h 0m left today", PlayFigures(null, 0, leftMillis = 60 * minute).leftLine)
        assertEquals("No play time left today", PlayFigures(null, 0, leftMillis = 0).leftLine)
        assertFalse(PlayFigures(null, 0, leftMillis = 11 * minute).lowOnTime)
        assertTrue(PlayFigures(null, 0, leftMillis = 10 * minute).lowOnTime)
        assertFalse(PlayFigures(null, 0).lowOnTime)
    }

    @Test
    fun todayCountsFromMidnightAndTheKidsLimitCountsAsTheLaunchCheckDoes() {
        val now = at(15)
        val played = listOf(
            // last night across midnight: only its 30 minutes after midnight count today
            PlaySession("a", at(23, 30, day = 5), at(0, 30)),
            PlaySession("b", at(10), at(11)),
            // the open session: 20 minutes in front so far
            PlaySession("c", at(14), at(14, 20)),
        )
        // as the kids' limit counts them: the open one from its start to now
        val wallClock = played.dropLast(1) + PlaySession("c", at(14), now)
        val kids = KidsSettings(limit = PlayLimit.H_2, signedIn = listOf(SignedInSpan(at(9), null)))

        val figures = PlayFigures.of(20 * minute, played, wallClock, kids, now, zone)

        assertEquals(20 * minute, figures.sessionMillis)
        assertEquals(110 * minute, figures.todayMillis)
        // signed in from 9:00: b (60 min) and c (60 min so far) count, last night's doesn't
        assertEquals(0L, figures.leftMillis)
        assertEquals(60 * minute, PlayFigures.of(20 * minute, played, wallClock, kids.copy(limit = PlayLimit.H_3), now, zone).leftMillis)
        // no limit, or not a kids' profile: no time left shown
        assertNull(PlayFigures.of(20 * minute, played, wallClock, kids.copy(limit = PlayLimit.OFF), now, zone).leftMillis)
        assertNull(PlayFigures.of(20 * minute, played, wallClock, null, now, zone).leftMillis)
    }

    @Test
    fun itReadsAgainWhenTheShownMinuteChanges() {
        assertEquals(60_000L, PlayFigures.nextChangeMillis(null))
        assertEquals(60_000L, PlayFigures.nextChangeMillis(PlayFigures(null, 0)))
        assertEquals(15_000L, PlayFigures.nextChangeMillis(PlayFigures(12 * minute + 45_000, 0)))
        assertEquals(60_000L, PlayFigures.nextChangeMillis(PlayFigures(12 * minute, 0)))
    }
}
