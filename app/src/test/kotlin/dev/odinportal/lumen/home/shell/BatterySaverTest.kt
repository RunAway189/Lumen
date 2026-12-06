package dev.odinportal.lumen.home.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatterySaverTest {
    @Test
    fun whenLowSavesAtTwentyPercentOrLessUnplugged() {
        assertTrue(BatterySaver.WHEN_LOW.active(20, charging = false))
        assertFalse(BatterySaver.WHEN_LOW.active(21, charging = false))
        assertFalse(BatterySaver.WHEN_LOW.active(5, charging = true))
        assertFalse(BatterySaver.WHEN_LOW.active(null, charging = false))
        assertTrue(BatterySaver.ON.active(90, charging = true))
        assertFalse(BatterySaver.OFF.active(3, charging = false))
    }
}
