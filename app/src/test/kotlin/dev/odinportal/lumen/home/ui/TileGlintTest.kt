package dev.odinportal.lumen.home.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TileGlintTest {
    /** Selene's ShineShift keyframes: -1.5 until 0.6 s, across to 1.5 by 2.4 s (SineInOut), then still until 5 s. */
    @Test
    fun theGlintFollowsSelenesKeyframes() {
        assertEquals(-1.5f, shineOffset(0), 0f)
        assertEquals(-1.5f, shineOffset(599), 0f)
        assertEquals(0f, shineOffset(1500), 0.001f)
        assertEquals(1.5f, shineOffset(2400), 0.001f)
        assertEquals(1.5f, shineOffset(4999), 0f)
    }
}
