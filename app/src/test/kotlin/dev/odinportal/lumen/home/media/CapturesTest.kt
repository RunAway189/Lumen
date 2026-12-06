package dev.odinportal.lumen.home.media

import androidx.compose.ui.graphics.ImageBitmap
import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.screens.filterCaptures
import dev.odinportal.lumen.home.screens.gridMove
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class CapturesTest {
    private val titles = mapOf("g1" to "Genshin Impact", "g2" to "Peanuts")

    private fun shot(at: Long, video: Boolean = false) = CaptureFile("content://media/$at", at, video)

    @Test
    fun capturesTakeTheNameOfTheGameRunningThen() {
        val sessions = listOf(PlaySession("g1", 1_000, 5_000), PlaySession("g2", 10_000, 20_000))
        val named = nameCaptures(listOf(shot(3_000), shot(15_000, video = true), shot(100_000)), sessions, titles)
        assertEquals(listOf("Genshin Impact", "Peanuts", "Screenshot"), named.map { it.game })
        assertEquals(listOf("g1", "g2", null), named.map { it.gameId })
    }

    @Test
    fun aCaptureJustAfterTheSessionClosedStillCounts() {
        val named = nameCaptures(listOf(shot(5_000 + 20_000), shot(5_000 + 40_000)), listOf(PlaySession("g1", 1_000, 5_000)), titles)
        assertEquals(listOf("Genshin Impact", "Screenshot"), named.map { it.game })
    }

    @Test
    fun theLatestOverlappingSessionWins() {
        val sessions = listOf(PlaySession("g1", 1_000, 50_000), PlaySession("g2", 10_000, 20_000))
        assertEquals("Peanuts", nameCaptures(listOf(shot(12_000)), sessions, titles).single().game)
    }

    @Test
    fun aRemovedGameLeavesItsCaptureUnnamed() {
        val named = nameCaptures(listOf(shot(3_000, video = true)), listOf(PlaySession("gone", 1_000, 5_000)), titles).single()
        assertEquals("Screen recording", named.game)
        assertNull(named.gameId)
    }

    @Test
    fun countsReadAsSelene() {
        fun list(shots: Int, clips: Int) = List(shots) { Capture(shot(it.toLong()), null, "") } + List(clips) { Capture(shot(it.toLong(), true), null, "") }
        assertEquals("None found yet", captureCounts(emptyList()))
        assertEquals("1 screenshot", captureCounts(list(1, 0)))
        assertEquals("2 clips", captureCounts(list(0, 2)))
        assertEquals("12 screenshots · 1 clip", captureCounts(list(12, 1)))
    }

    @Test
    fun agoReadsAsSelene() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 4)
        fun at(date: LocalDate) = date.atTime(12, 0).toInstant(zone).toEpochMilli()
        assertEquals("Today", captureAgo(at(today), today, zone))
        assertEquals("Yesterday", captureAgo(at(today.minusDays(1)), today, zone))
        assertEquals("3 days ago", captureAgo(at(today.minusDays(3)), today, zone))
        assertEquals("Nov 20, 2026", captureAgo(at(today.minusDays(14)), today, zone))
    }

    @Test
    fun clipClockShowsHoursOnlyWhenNeeded() {
        assertEquals("0:42", clipClock(42_000))
        assertEquals("12:05", clipClock(725_000))
        assertEquals("1:02:09", clipClock(3_729_000))
    }

    @Test
    fun gridMovesStopAtTheEdges() {
        // 7 captures in rows of 5: 0 1 2 3 4 / 5 6
        assertNull(gridMove(0, InputAction.LEFT, 7, 5))
        assertNull(gridMove(4, InputAction.RIGHT, 7, 5))
        assertNull(gridMove(6, InputAction.RIGHT, 7, 5))
        assertNull(gridMove(2, InputAction.UP, 7, 5))
        assertEquals(6, gridMove(3, InputAction.DOWN, 7, 5))
        assertEquals(5, gridMove(0, InputAction.DOWN, 7, 5))
        assertEquals(1, gridMove(6, InputAction.UP, 7, 5))
        assertNull(gridMove(5, InputAction.DOWN, 7, 5))
    }

    @Test
    fun filtersSplitScreenshotsAndClips() {
        val all = listOf(Capture(shot(1), null, ""), Capture(shot(2, true), null, ""), Capture(shot(3), null, ""))
        assertEquals(3, filterCaptures(all, 0).size)
        assertEquals(listOf(1L, 3L), filterCaptures(all, 1).map { it.takenAt })
        assertEquals(listOf(2L), filterCaptures(all, 2).map { it.takenAt })
    }

    private class FakeStore(var access: Boolean, var grant: Boolean) : CaptureStore {
        var settingsOpened = 0
        override fun hasAccess() = access
        override fun requestAccess(onResult: (Boolean) -> Unit): Boolean {
            access = grant
            onResult(grant)
            return true
        }
        override fun openAppSettings(): Boolean {
            settingsOpened++
            return true
        }
        override suspend fun files() = listOf(CaptureFile("content://1", 3_000, false))
        override suspend fun still(uri: String, widthPx: Int, heightPx: Int): ImageBitmap? = null
    }

    @Test
    fun allowingLoadsTheCapturesAndARefusalSendsToAppInfoNextTime() = runTest {
        val store = FakeStore(access = false, grant = false)
        val library = CaptureLibrary(this, store, { listOf(PlaySession("g1", 1_000, 5_000)) }, titles = { titles }, now = { 10_000 })
        library.refresh()
        assertEquals(CaptureState.NoAccess(refused = false), library.state.value)
        library.requestAccess()
        runCurrent()
        assertEquals(CaptureState.NoAccess(refused = true), library.state.value)
        store.grant = true
        library.requestAccess()
        assertEquals(1, store.settingsOpened)
        store.access = true
        library.refresh()
        runCurrent()
        assertEquals(listOf("Genshin Impact"), (library.state.value as CaptureState.Loaded).captures.map { it.game })
    }
}
