package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.db.ArtUsageRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtMathTest {
    @Test
    fun aLogoNeedsSomeClearBackground() {
        assertTrue("a mark on a clear background", ArtMath.isSeeThrough(IntArray(100) { if (it < 60) 0 else 255 }))
        assertFalse("opaque: a box over the art", ArtMath.isSeeThrough(IntArray(100) { 255 }))
        assertFalse("on a grey plate", ArtMath.isSeeThrough(IntArray(100) { if (it < 50) 140 else 255 }))
        assertFalse("nothing to look at", ArtMath.isSeeThrough(IntArray(0)))
    }

    @Test
    fun derivativeSizesFollowTheDesignSystemTable() {
        assertEquals(Size(600, 900), Derivative.COVER.let { Size(it.width, it.height) })
        assertEquals(Size(512, 512), Derivative.SQUARE.let { Size(it.width, it.height) })
        assertEquals(Size(1920, 1080), Derivative.HERO.let { Size(it.width, it.height) })
        assertEquals(Size(240, 135), Derivative.HERO_BLUR.let { Size(it.width, it.height) })
        assertEquals(Size(480, 270), Derivative.SCREENSHOT_THUMB.let { Size(it.width, it.height) })
        assertTrue(Derivative.LOGO.fit)
    }

    @Test
    fun inSampleSizeKeepsBothSidesAtLeastTheTarget() {
        assertEquals(2, ArtMath.inSampleSize(1200, 1800, 600, 900))
        assertEquals(1, ArtMath.inSampleSize(600, 900, 600, 900))
        assertEquals(1, ArtMath.inSampleSize(3840, 1240, 1920, 1080))
        assertEquals(8, ArtMath.inSampleSize(1920, 1080, 240, 135))
        assertEquals(4, ArtMath.inSampleSize(1920, 1080, 480, 135))
        assertEquals(1, ArtMath.inSampleSize(300, 200, 600, 900))
    }

    @Test
    fun steamHeroIsCroppedToSixteenByNineFromTheCentre() {
        assertEquals(CropRect(818, 0, 2204, 1240), ArtMath.centerCrop(3840, 1240, 1920, 1080))
        assertEquals(CropRect(0, 0, 1920, 1080), ArtMath.centerCrop(1920, 1080, 1920, 1080))
        assertEquals(CropRect(0, 281, 600, 338), ArtMath.centerCrop(600, 900, 480, 270))
    }

    @Test
    fun coverCropOfAWidePictureKeepsFullHeight() {
        val crop = ArtMath.centerCrop(460, 215, 600, 900)
        assertEquals(215, crop.height)
        assertEquals(143, crop.width)
        assertEquals((460 - 143) / 2, crop.left)
    }

    @Test
    fun logoFitsTheBoxWithoutUpscaling() {
        assertEquals(Size(1280, 427), ArtMath.fitWithin(2560, 854, 1280, 720))
        assertEquals(Size(640, 720), ArtMath.fitWithin(1280, 1440, 1280, 720))
        assertEquals(Size(400, 150), ArtMath.fitWithin(400, 150, 1280, 720))
        assertEquals(Size(400, 150), ArtMath.decodeTarget(400, 150, Derivative.LOGO))
        assertEquals(Size(600, 900), ArtMath.decodeTarget(1200, 1800, Derivative.COVER))
    }

    @Test
    fun smartSquareFindsTheDetailedPartOfATallPicture() {
        val width = 10
        val height = 30
        val luma = IntArray(width * height) { i ->
            val y = i / width
            val x = i % width
            if (y in 18 until 28) (if ((x + y) % 2 == 0) 255 else 0) else 128
        }

        val crop = ArtMath.smartSquare(luma, width, height)

        assertEquals(width, crop.width)
        assertEquals(width, crop.height)
        assertTrue("window ${crop.top} should cover the detailed band", crop.top in 17..19)
    }

    @Test
    fun smartSquareOfAPlainTallPictureLeansToTheTop() {
        val crop = ArtMath.smartSquare(IntArray(10 * 20) { 100 }, 10, 20)
        assertEquals(0, crop.top)
    }

    @Test
    fun scaledCropStaysSquareAndInside() {
        val crop = ArtMath.scaleCrop(CropRect(0, 32, 64, 64), 64, 96, 600, 900)
        assertEquals(crop.width, crop.height)
        assertTrue(crop.top + crop.height <= 900)
        assertEquals(300, crop.top)
    }

    @Test
    fun boxBlurSpreadsAPointAndKeepsUniformAreas() {
        val width = 9
        val height = 9
        val pixels = IntArray(width * height) { 0xFF000000.toInt() }
        pixels[4 * width + 4] = 0xFFFFFFFF.toInt()

        ArtMath.boxBlur(pixels, width, height, radius = 1, passes = 1)

        val centre = pixels[4 * width + 4] and 0xFF
        val neighbour = pixels[4 * width + 5] and 0xFF
        assertTrue(centre in 1..254)
        assertTrue(neighbour > 0)
        assertEquals(0xFF, pixels[0] ushr 24)

        val flat = IntArray(16) { 0xFF336699.toInt() }
        ArtMath.boxBlur(flat, 4, 4, radius = 2)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun dominantColourPrefersTheColourfulMajority() {
        val red = 0xFFD02020.toInt()
        val grey = 0xFF808080.toInt()
        val pixels = IntArray(100) { if (it < 40) red else grey }

        val colour = ArtMath.dominantColor(pixels)

        assertEquals(red, colour)
    }

    @Test
    fun brightnessIsZeroForBlackAndOneForWhite() {
        assertEquals(0f, ArtMath.brightness(IntArray(4) { 0xFF000000.toInt() }), 0.001f)
        assertEquals(1f, ArtMath.brightness(IntArray(4) { 0xFFFFFFFF.toInt() }), 0.001f)
        val mid = ArtMath.brightness(IntArray(4) { 0xFF808080.toInt() })
        assertTrue(mid in 0.4f..0.6f)
    }

    @Test
    fun evictionRemovesNeverPlayedThenLeastRecentlyPlayed() {
        val rows = listOf(
            ArtUsageRow("recent", 400, lastPlayedAt = 9_000, fetchedAtMillis = 1),
            ArtUsageRow("old", 400, lastPlayedAt = 1_000, fetchedAtMillis = 1),
            ArtUsageRow("never-new", 400, lastPlayedAt = null, fetchedAtMillis = 500),
            ArtUsageRow("never-old", 400, lastPlayedAt = null, fetchedAtMillis = 100),
            ArtUsageRow("middle", 400, lastPlayedAt = 5_000, fetchedAtMillis = 1),
        )

        assertEquals(emptyList<String>(), ArtMath.evictionOrder(rows, capBytes = 2_400, incomingBytes = 400, keep = emptySet()))
        assertEquals(listOf("never-old"), ArtMath.evictionOrder(rows, capBytes = 2_000, incomingBytes = 300, keep = emptySet()))
        assertEquals(
            listOf("never-old", "never-new", "old", "middle"),
            ArtMath.evictionOrder(rows, capBytes = 800, incomingBytes = 400, keep = emptySet()),
        )
    }

    @Test
    fun evictionNeverTouchesTheGameBeingIngested() {
        val rows = listOf(
            ArtUsageRow("current", 1_000, lastPlayedAt = null, fetchedAtMillis = 0),
            ArtUsageRow("other", 1_000, lastPlayedAt = 10, fetchedAtMillis = 0),
        )

        assertEquals(listOf("other"), ArtMath.evictionOrder(rows, capBytes = 1_000, incomingBytes = 500, keep = setOf("current")))
    }
}
