package dev.odinportal.lumen.home.images

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.odinportal.lumen.home.screens.balancedBox
import dev.odinportal.lumen.home.screens.opticalBox
import dev.odinportal.lumen.home.ui.drawAndroidHead
import dev.odinportal.lumen.home.ui.drawCrescent
import dev.odinportal.lumen.home.ui.drawGamepad
import dev.odinportal.lumen.home.ui.drawGrid
import dev.odinportal.lumen.home.ui.drawHandheld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The carousel's logos look even (user, 2026-12-05: "the classic carousel but all the logos are even"): a sparse logo gets a
 * bigger box than a dense one, so the ink each one shows evens out.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class SourceLogoEvennessTest {
    /** The ink a drawn glyph shows in the carousel: its balanced box's area times the share of it the ink fills. */
    private fun ink(draw: DrawScope.() -> Unit): Float {
        val glyph = SourceLogos.rasterize(draw)
        assertNotNull(glyph)
        val (w, h) = balancedBox(glyph!!.bitmap.width.toFloat() / glyph.bitmap.height, glyph.coverage)
        return w * h * glyph.coverage
    }

    @Test
    fun aSparseLogoGetsABiggerBoxThanADenseOne() {
        val sparse = balancedBox(1f, 0.3f).first
        val dense = balancedBox(1f, 0.8f).first
        val plain = opticalBox(1f).first
        assertTrue(sparse > plain && dense < plain)
        // bounded, so a hairline logo never balloons
        assertEquals(balancedBox(1f, 0.01f).first, balancedBox(1f, 0.05f).first, 0.0001f)
    }

    @Test
    fun drawnLogosCarryAboutTheSameInk() {
        val inks = listOf<DrawScope.() -> Unit>(
            { drawGrid(Color.White) },
            { drawAndroidHead(Color.White) },
            { drawGamepad(Color.White) },
            { drawHandheld(Color.White) },
            { drawCrescent(Color.White) },
        ).map(::ink)
        val spread = inks.max() / inks.min()
        assertTrue("ink spread $spread (${inks.joinToString { "%.0f".format(it) }})", spread < 1.6f)
    }

    @Test
    fun aMaskTrimsToItsInkAndMeasuresItsShare() {
        val alpha = IntArray(10 * 10).also { for (y in 2..5) for (x in 3..4) it[y * 10 + x] = 255 }
        val glyph = SourceLogos.glyphFromAlpha(alpha, 10, 10)!!
        assertEquals(2, glyph.bitmap.width)
        assertEquals(4, glyph.bitmap.height)
        assertEquals(1f, glyph.coverage, 0.001f)
        assertEquals(null, SourceLogos.glyphFromAlpha(IntArray(100), 10, 10))
    }
}
