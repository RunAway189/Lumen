package dev.odinportal.lumen.home.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing

/** Selene's Collection row edges (`LibraryStage.EdgePx`): a cover cut by the screen dissolves over the last 200. */
private const val EDGE_SU = 200f
private const val EDGE_FADE_MILLIS = 220

/** Where the solid middle of the mask starts, as a share of [widthPx]; null when the row is too narrow for a fade (Selene: 3 edges). */
internal fun rowEdgeFadeStop(widthPx: Float, edgePx: Float): Float? = if (widthPx > edgePx * 3) edgePx / widthPx else null

/**
 * Selene's `LibraryStage.ShowFades`: each edge of the row dissolves only while a cover is cut off on that side (the
 * row's start and end stay solid), the change easing over 220 ms. Drawn as a mask, so only the layer redraws.
 */
@Composable
internal fun Modifier.libraryEdgeFade(state: LazyListState): Modifier {
    val spec = tween<Float>(EDGE_FADE_MILLIS, easing = LumenEasing.CubicOut)
    val left = animateFloatAsState(if (state.canScrollBackward) 1f else 0f, spec, label = "edgeLeft")
    val right = animateFloatAsState(if (state.canScrollForward) 1f else 0f, spec, label = "edgeRight")
    val edgePx = Lumen.scale.px(EDGE_SU)
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val stop = rowEdgeFadeStop(size.width, edgePx) ?: return@drawWithContent
            val l = left.value
            val r = right.value
            if (l == 0f && r == 0f) return@drawWithContent
            drawRect(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 1f - l),
                    stop to Color.Black,
                    1f - stop to Color.Black,
                    1f to Color.Black.copy(alpha = 1f - r),
                ),
                blendMode = BlendMode.DstIn,
            )
        }
}
