package dev.odinportal.lumen.core.metadata

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Apps grid's tile art: the adaptive layers' placement and the fill behind a legacy icon. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AppTileTest {
    private val blue = Color.rgb(20, 60, 200)
    private val red = Color.rgb(210, 30, 40)

    private fun pixels(size: Int, at: (x: Int, y: Int) -> Int) = IntArray(size * size) { at(it % size, it / size) }

    @Test
    fun aFullSquareIconIsFilledWithItsOwnEdgeColour() {
        val icon = pixels(16) { x, y -> if (x in 4..11 && y in 4..11) Color.WHITE else blue }
        assertEquals(blue, ArtMath.appTileFill(icon, 16, 16))
    }

    @Test
    fun aRoundIconIsFilledWithItsDominantColourDarkened() {
        val icon = pixels(16) { x, y -> if ((x - 7.5) * (x - 7.5) + (y - 7.5) * (y - 7.5) < 49) red else Color.TRANSPARENT }
        assertEquals(ArtMath.darken(red, AppTile.FILL_DARKEN), ArtMath.appTileFill(icon, 16, 16))
    }

    @Test
    fun aBlackMarkGetsALightTileAndNothingGetsTheDefault() {
        val mark = pixels(16) { x, y -> if (x in 5..10 && y in 3..12) Color.BLACK else Color.TRANSPARENT }
        assertEquals(AppTile.LIGHT_FILL, ArtMath.appTileFill(mark, 16, 16))
        assertEquals(AppTile.DEFAULT_FILL, ArtMath.appTileFill(IntArray(256), 16, 16))
        assertEquals(AppTile.DEFAULT_FILL, ArtMath.appTileFill(IntArray(3), 16, 16))
    }

    @Test
    fun layersAreCentredAtTheirScales() {
        assertEquals(CropRect(-60, -60, 360, 360), AppTile.backgroundRect(240))
        assertEquals(CropRect(-36, -36, 312, 312), AppTile.foregroundRect(240))
        assertEquals(CropRect(48, 48, 144, 144), AppTile.legacyRect(240))
    }

    @Test
    fun anAdaptiveIconFillsTheTileWithItsBackgroundAndCentresItsForeground() {
        val tile = ArtProcessor.renderAppTile(AdaptiveIconDrawable(ColorDrawable(blue), CentreMark(red)), 240)
        assertEquals(blue, tile.getPixel(1, 1))
        assertEquals(blue, tile.getPixel(238, 238))
        // the mark is the middle third of the 312 px foreground layer centred on the tile: 68..172
        assertEquals(red, tile.getPixel(120, 120))
        assertEquals(red, tile.getPixel(70, 120))
        assertEquals(blue, tile.getPixel(64, 120))
    }

    @Test
    fun aLegacyIconSitsAtSixtyPercentOnItsOwnColour() {
        val tile = ArtProcessor.renderAppTile(Disc(red), 240)
        // (the disc's anti-aliased rim shifts the probe's average by a step or two)
        assertNear(ArtMath.darken(red, AppTile.FILL_DARKEN), tile.getPixel(1, 1))
        assertEquals(red, tile.getPixel(120, 120))
        // the 144 px icon spans 48..192; just outside it is the same fill
        assertEquals(tile.getPixel(1, 1), tile.getPixel(44, 120))
    }

    private fun assertNear(expected: Int, actual: Int) {
        val close = listOf(16, 8, 0).all { shift -> kotlin.math.abs(((expected shr shift) and 0xFF) - ((actual shr shift) and 0xFF)) <= 4 }
        assertEquals("${Integer.toHexString(expected)} vs ${Integer.toHexString(actual)}", true, close)
    }

    /** Paints the middle third of its bounds. */
    private class CentreMark(private val color: Int) : TestDrawable() {
        override fun draw(canvas: Canvas) {
            val b = bounds
            val third = b.width() / 3
            canvas.drawRect((b.left + third).toFloat(), (b.top + third).toFloat(), (b.right - third).toFloat(), (b.bottom - third).toFloat(), paint(color))
        }
    }

    /** A filled circle over its whole bounds, transparent corners (a typical legacy icon). */
    private class Disc(private val color: Int) : TestDrawable() {
        override fun draw(canvas: Canvas) {
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() / 2f, paint(color))
        }
    }

    private abstract class TestDrawable : Drawable() {
        fun paint(color: Int) = Paint().apply { this.color = color }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
