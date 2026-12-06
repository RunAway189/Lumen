package dev.odinportal.lumen.home.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Screenshot strips (Spotlight's, a game page's screenshots and captures) sit symmetrically: they start at the page's margin
 * and end at the same margin on the right, with only whole shots between (user, 2026-12-05). Every other row (Store, News,
 * "More like this", the cards' pictures) keeps its next item peeking in on the right, so it's clear it scrolls on.
 */
object StripFit {
    /** How many items fit across [availableSu] with [gapSu] between them, as near [preferredSu] wide as can be (at least 1). */
    fun count(availableSu: Float, preferredSu: Float, gapSu: Float): Int =
        max(1, ((availableSu + gapSu) / (preferredSu + gapSu)).roundToInt())

    /** The item width (su) that makes [count] items exactly fill [availableSu] with [gapSu] between them. */
    fun itemWidth(availableSu: Float, preferredSu: Float, gapSu: Float): Float {
        val n = count(availableSu, preferredSu, gapSu)
        return (availableSu - gapSu * (n - 1)) / n
    }
}

/**
 * Draws only between the page's margins (plus [ringPx] for a focus ring or a focused item's growth), so an item scrolling
 * in or out never shows in the right margin while the left one is empty. Vertically nothing is clipped (items rise in).
 */
fun Modifier.clipToMargins(marginPx: Float, ringPx: Float, leftMarginPx: Float = marginPx): Modifier = drawWithContent {
    clipRect(left = leftMarginPx - ringPx, top = -size.height * 4f, right = size.width - marginPx + ringPx, bottom = size.height * 5f) {
        this@drawWithContent.drawContent()
    }
}

/** A focused item scrolls in only as far as keeps it [edgePx] (the page margin) from either edge, its ring whole. */
@OptIn(ExperimentalFoundationApi::class)
class MarginBringIntoViewSpec(private val edgePx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < edgePx -> offset - edgePx
        offset + size > containerSize - edgePx -> offset + size - (containerSize - edgePx)
        else -> 0f
    }
}
