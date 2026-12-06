package dev.odinportal.lumen.home.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class StoreSlideshowTest {
    @Test
    fun theSlideshowStaysOnTheStripWhileTheStripHasFocus() {
        // ten shots, six in the strip
        var shot = 0
        repeat(20) {
            shot = nextSlide(shot, shots = 10, strip = 6, stripFocused = true)
            assertEquals("the highlight stays on a strip tile", true, shot in 0 until 6)
        }
        assertEquals(1, nextSlide(5, shots = 10, strip = 6, stripFocused = true).let { nextSlide(it, 10, 6, true) })
    }

    @Test
    fun elsewhereItGoesThroughEveryShot() {
        assertEquals(6, nextSlide(5, shots = 10, strip = 6, stripFocused = false))
        assertEquals(0, nextSlide(9, shots = 10, strip = 6, stripFocused = false))
        assertEquals(3, nextSlide(3, shots = 0, strip = 0, stripFocused = true))
    }
}
