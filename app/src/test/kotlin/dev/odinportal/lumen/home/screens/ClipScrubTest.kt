package dev.odinportal.lumen.home.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Selene's clip scrub (`CapturesScreen` SeekPress, ScrubStep, WaitAtSpot) on Lumen's presses and repeats. */
class ClipScrubTest {
    private val minute = 60_000L
    private val length = 10 * minute

    /** Holds [forward] from [from] ms for [heldMillis], with Lumen's repeats (the first after 250 ms, then every 50) and a frame every 16 ms. */
    private fun ClipScrub.hold(forward: Boolean, from: Long, heldMillis: Long, playerAt: Long): Long {
        press(forward, isRepeat = false, now = from, playerAt = playerAt, lengthMillis = length)
        var t = from + 250
        var nextRepeat = t
        while (t <= from + heldMillis) {
            if (t >= nextRepeat) {
                press(forward, isRepeat = true, now = t, playerAt = playerAt, lengthMillis = length)
                nextRepeat = t + 50
            }
            step(t, length)
            t += 16
        }
        return t
    }

    @Test
    fun aTapJumpsTenSecondsAtOnce() {
        val scrub = ClipScrub()
        assertEquals(70_000L, scrub.press(forward = true, isRepeat = false, now = 0, playerAt = minute, lengthMillis = length))
        assertEquals(50_000L, scrub.press(forward = false, isRepeat = false, now = 100, playerAt = minute, lengthMillis = length))
        assertFalse(scrub.active)
    }

    @Test
    fun aTapNeverGoesPastEitherEnd() {
        val scrub = ClipScrub()
        assertEquals(0L, scrub.press(forward = false, isRepeat = false, now = 0, playerAt = 3_000, lengthMillis = length))
        assertEquals(length - 500, scrub.press(forward = true, isRepeat = false, now = 0, playerAt = length - 2_000, lengthMillis = length))
    }

    @Test
    fun holdingGlidesFasterTheLongerItIsHeld() {
        val scrub = ClipScrub()
        scrub.press(forward = true, isRepeat = true, now = 0, playerAt = minute, lengthMillis = length)
        assertTrue(scrub.scrubbing)
        // a 10 min clip glides at max(8 s, 24 s) = 24 s a second, times (1 + seconds held)
        scrub.press(forward = true, isRepeat = true, now = 100, playerAt = minute, lengthMillis = length)
        scrub.step(100, length)
        val early = scrub.positionMillis - minute
        assertEquals(2_640.0, early.toDouble(), 30.0) // 0.1 s × 24 s × 1.1
        var t = 100L
        while (t < 2_000) {
            t += 50
            scrub.press(forward = true, isRepeat = true, now = t, playerAt = minute, lengthMillis = length)
            scrub.step(t, length)
        }
        val before = scrub.positionMillis
        scrub.press(forward = true, isRepeat = true, now = t + 100, playerAt = minute, lengthMillis = length)
        scrub.step(t + 100, length)
        // two seconds in: three times as fast as at the start
        assertEquals(24.0 * 3.1 * 100, (scrub.positionMillis - before).toDouble(), 60.0)
    }

    @Test
    fun lettingGoWaitsAtTheSpotForYAndGoesThereAfterFiveSeconds() {
        val scrub = ClipScrub()
        val end = scrub.hold(forward = true, from = 0, heldMillis = 1_000, playerAt = minute)
        val spot = scrub.positionMillis
        assertTrue(spot > minute)
        assertNull(scrub.step(end + SCRUB_LET_GO_MILLIS + 20, length))
        assertTrue(scrub.pending)
        assertFalse(scrub.scrubbing)
        assertNull(scrub.step(end + 4_000, length))
        assertEquals(spot, scrub.step(end + SCRUB_LET_GO_MILLIS + 20 + SCRUB_WAIT_MILLIS, length))
        assertFalse(scrub.active)
    }

    @Test
    fun yGoesToTheSpotAtOnceAndBLeavesIt() {
        val scrub = ClipScrub()
        val end = scrub.hold(forward = false, from = 0, heldMillis = 600, playerAt = 5 * minute)
        scrub.step(end + 400, length)
        val spot = scrub.positionMillis
        assertTrue(spot < 5 * minute)
        assertEquals(spot, scrub.jump())
        assertNull(scrub.jump())

        val again = ClipScrub()
        val end2 = again.hold(forward = true, from = 0, heldMillis = 600, playerAt = minute)
        again.step(end2 + 400, length)
        assertTrue(again.leave())
        assertFalse(again.active)
        assertFalse(again.leave())
        assertNull(again.step(end2 + 10_000, length))
    }

    @Test
    fun aTapMovesTheWaitingSpotAndHoldingAgainGlidesOnFromIt() {
        val scrub = ClipScrub()
        val end = scrub.hold(forward = true, from = 0, heldMillis = 600, playerAt = minute)
        scrub.step(end + 400, length)
        val spot = scrub.positionMillis
        assertNull(scrub.press(forward = true, isRepeat = false, now = end + 500, playerAt = minute, lengthMillis = length))
        assertEquals(spot + SCRUB_TAP_MILLIS, scrub.positionMillis)
        assertTrue(scrub.pending)
        // held again: it goes on from the spot, not from where the clip is playing
        scrub.press(forward = true, isRepeat = true, now = end + 800, playerAt = minute, lengthMillis = length)
        assertTrue(scrub.scrubbing)
        assertEquals(spot + SCRUB_TAP_MILLIS, scrub.positionMillis)
    }
}
