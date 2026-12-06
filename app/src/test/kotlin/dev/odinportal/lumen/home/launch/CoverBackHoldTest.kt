package dev.odinportal.lumen.home.launch

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** User, 2026-12-06: Back on the loading cover showed GameNative behind it. A press does nothing; a hold still lifts it. */
class CoverBackHoldTest {
    private val queued = mutableListOf<Runnable>()
    private var lifted = 0
    private val hold = CoverBackHold(schedule = { queued += it }, cancel = { queued -= it })

    private fun elapse() = queued.toList().also { queued.clear() }.forEach { it.run() }

    @Test
    fun aPressDoesNothing() {
        hold.onKey(KeyEvent.ACTION_DOWN, 0) { lifted++ }
        hold.onKey(KeyEvent.ACTION_UP, 0) { lifted++ }
        elapse()
        assertEquals(0, lifted)
    }

    @Test
    fun holdingLiftsTheCoverOnce() {
        hold.onKey(KeyEvent.ACTION_DOWN, 0) { lifted++ }
        hold.onKey(KeyEvent.ACTION_DOWN, 1) { lifted++ } // key repeat doesn't restart or add a second lift
        assertEquals(1, queued.size)
        elapse()
        hold.onKey(KeyEvent.ACTION_UP, 0) { lifted++ }
        assertEquals(1, lifted)
    }

    @Test
    fun cancelDropsAPendingHold() {
        hold.onKey(KeyEvent.ACTION_DOWN, 0) { lifted++ }
        hold.cancel()
        elapse()
        assertEquals(0, lifted)
    }

    @Test
    fun backKeysFollowTheConfirmSwap() {
        assertTrue(CoverBackHold.isBack(KeyEvent.KEYCODE_BACK, swapConfirmBack = false))
        assertTrue(CoverBackHold.isBack(KeyEvent.KEYCODE_BUTTON_B, swapConfirmBack = false))
        assertFalse(CoverBackHold.isBack(KeyEvent.KEYCODE_BUTTON_A, swapConfirmBack = false))
        assertTrue(CoverBackHold.isBack(KeyEvent.KEYCODE_BUTTON_A, swapConfirmBack = true))
        assertFalse(CoverBackHold.isBack(KeyEvent.KEYCODE_BUTTON_B, swapConfirmBack = true))
    }
}
