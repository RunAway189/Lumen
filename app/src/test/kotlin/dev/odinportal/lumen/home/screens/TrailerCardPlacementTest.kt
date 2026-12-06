package dev.odinportal.lumen.home.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerCardPlacementTest {
    @Test
    fun aTileCarriedOffToTheLeftIsPlacedOffScreenNotAtTheEdge() {
        // first laid-out item is index 9 at x 40 with a 160 px pitch: index 7 has gone off the left
        val x = estimatedItemX(index = 7, knownIndex = 9, knownX = 40, pitch = 160)
        assertEquals(-280, x)
        assertTrue(x < 0)
    }

    @Test
    fun theKnownItemStaysWhereItIs() {
        assertEquals(40, estimatedItemX(index = 9, knownIndex = 9, knownX = 40, pitch = 160))
    }
}
