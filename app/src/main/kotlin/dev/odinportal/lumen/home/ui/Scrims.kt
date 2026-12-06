package dev.odinportal.lumen.home.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A vertical shade that eases from [topAlpha] to [bottomAlpha] between [start] and [end] (fractions of the height)
 * along a smoothstep, so it has no visible start edge.
 */
@Immutable
data class EasedScrim(
    val color: Color,
    val topAlpha: Float,
    val bottomAlpha: Float,
    val start: Float = 0f,
    val end: Float = 1f,
) {
    fun alphaAt(fraction: Float): Float = topAlpha + (bottomAlpha - topAlpha) * smoothstep(start, end, fraction)
}

fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** [count] gradient stops along a smoothstep from [from] to [to], for brushes that must not show a seam. */
fun easedStops(from: Color, to: Color, count: Int = 16, start: Float = 0f, end: Float = 1f): Array<Pair<Float, Color>> =
    Array(count) { index ->
        val position = start + (end - start) * index / (count - 1f)
        position to androidx.compose.ui.graphics.lerp(from, to, smoothstep(start, end, position))
    }

private val Bayer8 = intArrayOf(
    0, 32, 8, 40, 2, 34, 10, 42,
    48, 16, 56, 24, 50, 18, 58, 26,
    12, 44, 4, 36, 14, 46, 6, 38,
    60, 28, 52, 20, 62, 30, 54, 22,
    3, 35, 11, 43, 1, 33, 9, 41,
    51, 19, 59, 27, 49, 17, 57, 25,
    15, 47, 7, 39, 13, 45, 5, 37,
    63, 31, 55, 23, 61, 29, 53, 21,
)

private const val DITHER_TILE_PX = 64

/**
 * Draws [scrim] behind the content from a bitmap rendered once per height with an 8x8 ordered dither on the alpha,
 * tiled across the width: 8-bit alpha steps over a tall, faint shade otherwise show as bands. [alpha] is read at
 * draw time, so animating it only redraws.
 */
fun Modifier.easedScrim(scrim: EasedScrim, alpha: () -> Float = { 1f }): Modifier = this then EasedScrimElement(scrim, alpha)

private data class EasedScrimElement(val scrim: EasedScrim, val alpha: () -> Float) : ModifierNodeElement<EasedScrimNode>() {
    override fun create() = EasedScrimNode(scrim, alpha)

    override fun update(node: EasedScrimNode) {
        node.scrim = scrim
        node.alpha = alpha
        node.invalidateDraw()
    }
}

private class EasedScrimNode(var scrim: EasedScrim, var alpha: () -> Float) : Modifier.Node(), DrawModifierNode {
    private var builtFor: EasedScrim? = null
    private var builtHeightPx = -1
    private var brush: Brush? = null

    override fun ContentDrawScope.draw() {
        val heightPx = ceil(size.height).toInt().coerceAtLeast(1)
        val shown = brush.takeIf { builtFor == scrim && builtHeightPx == heightPx } ?: ditheredBrush(scrim, heightPx).also {
            brush = it
            builtFor = scrim
            builtHeightPx = heightPx
        }
        val a = alpha().coerceIn(0f, 1f)
        if (a > 0f) drawRect(shown, alpha = a)
        drawContent()
    }
}

private fun ditheredBrush(scrim: EasedScrim, heightPx: Int): Brush {
    val rgb = scrim.color.toArgb() and 0xFFFFFF
    val pixels = IntArray(DITHER_TILE_PX * heightPx)
    for (y in 0 until heightPx) {
        val level = scrim.alphaAt((y + 0.5f) / heightPx).coerceIn(0f, 1f) * 255f
        val row = y * DITHER_TILE_PX
        val bayerRow = (y and 7) * 8
        for (x in 0 until DITHER_TILE_PX) {
            val threshold = (Bayer8[bayerRow + (x and 7)] + 0.5f) / 64f
            val a = floor(level + threshold).toInt().coerceIn(0, 255)
            pixels[row + x] = (a shl 24) or rgb
        }
    }
    val bitmap = Bitmap.createBitmap(pixels, DITHER_TILE_PX, heightPx, Bitmap.Config.ARGB_8888).asImageBitmap()
    return ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Clamp))
}
