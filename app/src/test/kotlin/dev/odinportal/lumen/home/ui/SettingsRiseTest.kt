package dev.odinportal.lumen.home.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRiseTest {
    @Test
    fun eachRowWaitsItsTurnThenRisesAndAllAreUpWhenTheRiseEnds() {
        // the third row of a group: 80 ms in, 220 ms long, the whole rise 400 ms
        assertEquals(0f, riseProgress(clockMs = 40f, delayMs = 80, durationMs = 220, endMs = 400f), 0f)
        assertEquals(0f, riseProgress(clockMs = 80f, delayMs = 80, durationMs = 220, endMs = 400f), 0f)
        assertEquals(1f, riseProgress(clockMs = 300f, delayMs = 80, durationMs = 220, endMs = 400f), 1e-6f)
        val halfway = riseProgress(clockMs = 190f, delayMs = 80, durationMs = 220, endMs = 400f)
        assertEquals(0.875f, halfway, 1e-4f)
        // a row far down that would start after the rise: up at the end
        assertEquals(1f, riseProgress(clockMs = 400f, delayMs = 900, durationMs = 220, endMs = 400f), 0f)
    }
}
