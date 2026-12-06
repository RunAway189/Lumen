package dev.odinportal.lumen.home.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleHomeDetectorTest {
    private var now = 1_000L
    private val detector = DoubleHomeDetector(clock = { now })

    @Test
    fun twoPressesWithinTheWindowAreADoublePress() {
        assertEquals(DoubleHomeDetector.Press.FIRST, detector.press())
        now += 200
        assertEquals(DoubleHomeDetector.Press.SECOND, detector.press())
        now += DoubleHomeDetector.WINDOW_MILLIS
        assertFalse(detector.expire())
    }

    @Test
    fun aPressAtTheEdgeOfTheWindowStillCounts() {
        detector.press()
        now += DoubleHomeDetector.WINDOW_MILLIS
        assertEquals(DoubleHomeDetector.Press.SECOND, detector.press())
    }

    @Test
    fun aLonePressExpiresOnceIntoTheSystemsHome() {
        detector.press()
        now += 80
        assertFalse(detector.release())
        now += DoubleHomeDetector.WINDOW_MILLIS - 81
        assertFalse(detector.expire())
        now += 1
        assertTrue(detector.expire())
        assertFalse(detector.expire())
    }

    @Test
    fun aSecondPressAfterTheWindowStartsAgain() {
        detector.press()
        now += DoubleHomeDetector.WINDOW_MILLIS + 1
        assertEquals(DoubleHomeDetector.Press.FIRST, detector.press())
        now += 100
        assertEquals(DoubleHomeDetector.Press.SECOND, detector.press())
    }

    @Test
    fun aThirdPressStartsANewPair() {
        detector.press()
        now += 100
        detector.press()
        now += 100
        assertEquals(DoubleHomeDetector.Press.FIRST, detector.press())
    }

    @Test
    fun aPressStillDownIsNotSentAtTheEndOfTheWindow() {
        detector.press()
        now += DoubleHomeDetector.WINDOW_MILLIS
        assertFalse(detector.expire())
        assertFalse(detector.holdExpired())
        // let go between the window and the hold: the system's Home after all, once
        now += 50
        assertTrue(detector.release())
        assertFalse(detector.expire())
        assertFalse(detector.holdExpired())
    }

    @Test
    fun aPressHeldPastTheHoldIsAHoldAndOwesNoHome() {
        detector.press()
        assertEquals(DoubleHomeDetector.HOLD_MILLIS, detector.millisToHold())
        now += DoubleHomeDetector.HOLD_MILLIS - 1
        assertFalse(detector.holdExpired())
        assertEquals(1L, detector.millisToHold())
        now += 1
        assertTrue(detector.holdExpired())
        assertFalse(detector.holdExpired())
        assertFalse(detector.release())
        assertFalse(detector.expire())
        assertFalse(detector.cancel())
    }

    @Test
    fun aReleasedPressIsNeverAHold() {
        detector.press()
        now += 100
        detector.release()
        assertNull(detector.millisToHold())
        now += DoubleHomeDetector.HOLD_MILLIS
        assertFalse(detector.holdExpired())
        assertTrue(detector.expire())
    }

    @Test
    fun theHoldIsLongerThanTheDoublePressWindow() {
        assertTrue(DoubleHomeDetector.HOLD_MILLIS > DoubleHomeDetector.WINDOW_MILLIS)
    }

    @Test
    fun resetDropsAWaitingPress() {
        detector.press()
        detector.reset()
        now += DoubleHomeDetector.WINDOW_MILLIS
        assertFalse(detector.expire())
        assertEquals(DoubleHomeDetector.Press.FIRST, detector.press())
    }

    @Test
    fun expireWithNoPressDoesNothing() {
        assertFalse(detector.expire())
    }

    @Test
    fun cancelSaysWhetherAPressWasStillOwedToTheSystem() {
        assertFalse(detector.cancel())
        detector.press()
        assertTrue(detector.cancel())
        now += DoubleHomeDetector.WINDOW_MILLIS
        assertFalse(detector.expire())
    }
}
