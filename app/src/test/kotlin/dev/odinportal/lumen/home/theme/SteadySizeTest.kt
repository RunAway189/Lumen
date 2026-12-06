package dev.odinportal.lumen.home.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/** The scale ignores the system bars' brief share at start-up (user, 2026-12-05: the start-up animation jumped). */
class SteadySizeTest {
    @Test
    fun theBarsShareIsIgnoredButARealSmallerWindowIsNot() {
        assertEquals(1080, steadySize(laidOutPx = 1010, fullPx = 1080)) // status and navigation bars still showing
        assertEquals(1080, steadySize(laidOutPx = 1080, fullPx = 1080))
        assertEquals(540, steadySize(laidOutPx = 540, fullPx = 1080)) // split screen: its own size
        assertEquals(1010, steadySize(laidOutPx = 1010, fullPx = null))
    }
}
