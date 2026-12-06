package dev.odinportal.lumen.home.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class RowGlideTest {
    /** A tap: pure exponential ease-out (Selene's single press, b = 0), never past rest. */
    @Test
    fun aTapEasesOutExponentiallyWithoutOvershoot() {
        val glide = RowGlide()
        var x = 178f
        glide.velocity = -RowGlide.OMEGA * x
        var t = 0f
        val dt = 1f / 120f
        while (!glide.settled(x)) {
            val next = glide.step(x, dt)
            t += dt
            assertTrue("no overshoot", next >= 0f && next < x)
            assertEquals(178f * exp(-RowGlide.OMEGA * t), next, 0.01f)
            x = next
        }
        assertTrue("settles in about 350 ms (the last 2 px by 250 ms), took $t", t in 0.3f..0.4f)
    }

    /** A press while the row moves keeps its speed: the spring takes the new target without a fresh kick. */
    @Test
    fun aChainedPressKeepsTheSpeed() {
        val glide = RowGlide()
        glide.velocity = -500f
        val x = glide.step(178f + 60f, 1f / 120f)
        assertTrue(x < 238f)
        assertTrue("the speed carries on instead of jumping to w * x", glide.velocity > -RowGlide.OMEGA * 238f)
    }
}
