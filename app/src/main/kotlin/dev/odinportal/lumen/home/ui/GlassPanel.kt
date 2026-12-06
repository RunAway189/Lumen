package dev.odinportal.lumen.home.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenColors

/**
 * What the popup panels blur (Haze, Apache-2.0): the shell's background art and each screen's content are its sources
 * ([panelBlurSource]); null where nothing is marked (the in-game panel's own window, previews).
 */
val LocalPanelHaze = staticCompositionLocalOf<HazeState?> { null }

/** Where a panel's frost can come from: Android 12's RenderEffect blur. Robolectric draws no RenderEffect, so tests get the glass. */
object PanelBlur {
    @Volatile
    var supported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.FINGERPRINT != "robolectric"
}

/** The shell's background art, under everything. */
const val PANEL_SOURCE_BACKDROP = 0f

/** A screen's content (Home's views, Settings' rows): over the art, under the panels it opens. */
const val PANEL_SOURCE_SCREEN = 0.5f

/**
 * Marks this content as what the popup panels frost over, at [zIndex] ([PANEL_SOURCE_BACKDROP], [PANEL_SOURCE_SCREEN]).
 * A panel never blurs a source it sits inside, so mark the content beside the panel, not around it. Nothing is recorded
 * until a panel asks for it (Haze records the sources only while an effect draws).
 */
fun Modifier.panelBlurSource(zIndex: Float): Modifier = composed {
    val state = LocalPanelHaze.current
    if (state == null || !PanelBlur.supported) this else this.hazeSource(state, zIndex = zIndex)
}

/** Whether a panel draws frosted glass: a blur source is there, the device can blur, and high contrast is off. */
internal fun panelFrosted(colors: LumenColors, state: HazeState?, supported: Boolean = PanelBlur.supported): Boolean =
    state != null && supported && !colors.highContrast

/**
 * The popup panels' look, as frosted glass (user, 2026-12-06: "like frosted glass"): what's behind is blurred hard (Haze,
 * [PANEL_BLUR_DP]) under the theme's glass tint ([LumenColors.panelFrost]) with a little grain, so its colour bleeds
 * through but no detail; a faint sheen across the top, a hairline edge brighter at the top, and a soft shadow drawn only
 * outside the panel. Where nothing can be blurred (before Android 12, no source) and with high contrast it is plain glass:
 * [fallbackGlass], [LumenColors.panelGlass] (near-opaque) unless given, opaque with high contrast.
 */
fun Modifier.lumenGlassPanel(
    shape: Shape,
    shadowSu: Float = PANEL_SHADOW_SU,
    shadowAlpha: Float = PANEL_SHADOW_ALPHA,
    fallbackGlass: Color? = null,
): Modifier = composed {
    val colors = Lumen.colors
    val state = LocalPanelHaze.current
    val frosted = panelFrosted(colors, state)
    val sheen = colors.inkAt(PANEL_SHEEN)
    val edge = Brush.verticalGradient(listOf(colors.inkAt(PANEL_EDGE_TOP), colors.inkAt(PANEL_EDGE_BOTTOM)))
    val tint = colors.panelFrost
    val frost = remember(tint) {
        HazeBlurStyle {
            blurRadius(PANEL_BLUR_DP.dp)
            noiseFactor(PANEL_NOISE)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
        }
    }
    this
        .then(if (shadowAlpha > 0f) Modifier.lumenDropShadow(shape, Shadow(radius = Lumen.scale.dp(shadowSu), color = Color.Black, alpha = shadowAlpha), outsideOnly = true) else Modifier)
        .clip(shape)
        .then(
            if (frosted && state != null) {
                Modifier.hazeBlur(HazeInput.Sources(state), style = frost)
            } else {
                Modifier.background(fallbackGlass ?: colors.panelGlass)
            },
        )
        .drawBehind { drawRect(Brush.verticalGradient(0f to sheen, PANEL_SHEEN_DEPTH to Color.Transparent)) }
        .border(Lumen.strokes.hairline, edge, shape)
}

const val PANEL_SHADOW_SU = 28f
const val PANEL_SHADOW_ALPHA = 0.45f

/** The frost's blur radius: strong enough that no tile, word or stripe behind stays legible. */
const val PANEL_BLUR_DP = 36f
private const val PANEL_NOISE = 0.08f
private const val PANEL_SHEEN = 0.06f
private const val PANEL_SHEEN_DEPTH = 0.35f
private const val PANEL_EDGE_TOP = 0.22f
private const val PANEL_EDGE_BOTTOM = 0.08f
