package dev.odinportal.lumen.home.ui

import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.input.ControllerMap
import dev.odinportal.lumen.home.theme.LumenEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.IdleState
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su

@Immutable
data class ChromeState(
    val idle: IdleState = IdleState(),
    val swapConfirmBack: Boolean = false,
    val batterySaving: Boolean = false,
    /** The percentage inside the top bar's battery (Settings > Look > Battery percentage). */
    val batteryPercent: Boolean = true,
)

val LocalChrome = compositionLocalOf { ChromeState() }
val LocalBattery = compositionLocalOf<State<BatteryInfo?>?> { null }
val LocalClockText = compositionLocalOf<State<String>?> { null }

private val OrbitPath = listOf(
    IntOffset(0, 0), IntOffset(1, 0), IntOffset(2, 1), IntOffset(2, 2), IntOffset(1, 3),
    IntOffset(0, 2), IntOffset(-1, 2), IntOffset(-2, 1), IntOffset(-3, 0), IntOffset(-2, -1),
    IntOffset(-1, -2), IntOffset(0, -3), IntOffset(1, -2), IntOffset(2, -1),
)

fun orbitOffset(step: Int): IntOffset = OrbitPath[Math.floorMod(step, OrbitPath.size)]

/** Static chrome layer: pixel orbit (±3 px, whole pixels, no relayout). */
fun Modifier.orbit(step: Int): Modifier = this.offset { orbitOffset(step) }

@Composable
fun LText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    wholeWords: Boolean = false,
) {
    val resolved = when {
        color != Color.Unspecified && textAlign != null -> style.copy(color = color, textAlign = textAlign)
        color != Color.Unspecified -> style.copy(color = color)
        textAlign != null -> style.copy(textAlign = textAlign)
        else -> style
    }
    // a word too long for the line is otherwise split across two ("RetroAchieveme / nts", QA 2026-12-05)
    val autoSize = if (wholeWords && maxLines > 1 && resolved.fontSize.isSp) {
        remember(resolved.fontSize) { WholeWordsAutoSize(resolved.fontSize.value) }
    } else {
        null
    }
    BasicText(text = text, style = resolved, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis, autoSize = autoSize)
}

/**
 * The style's size, stepped down (to [MIN_SCALE] of it) until no line of the text ends inside a word and none is cut
 * short; a word too long even then still shows at the smallest size.
 */
internal class WholeWordsAutoSize(private val maxSp: Float) : androidx.compose.foundation.text.TextAutoSize {
    override fun androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope.getFontSize(
        constraints: androidx.compose.ui.unit.Constraints,
        text: androidx.compose.ui.text.AnnotatedString,
    ): androidx.compose.ui.unit.TextUnit {
        var size = maxSp
        val min = maxSp * MIN_SCALE
        while (size > min) {
            val result = performLayout(constraints, text, size.sp)
            if (wholeWords(result, text.text)) return size.sp
            size -= STEP_SP
        }
        return min.sp
    }

    override fun equals(other: Any?): Boolean = other is WholeWordsAutoSize && other.maxSp == maxSp

    override fun hashCode(): Int = maxSp.hashCode()

    companion object {
        const val MIN_SCALE = 0.7f
        const val STEP_SP = 0.5f

        /** No line ends between two letters or digits of a word, and nothing is cut short. */
        fun wholeWords(result: androidx.compose.ui.text.TextLayoutResult, text: String): Boolean {
            if (result.hasVisualOverflow || result.isLineEllipsized(result.lineCount - 1)) return false
            return (0 until result.lineCount - 1).none { line ->
                val end = result.getLineEnd(line)
                end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
            }
        }
    }
}

/** [LText] for text with styled spans (a bold count and a dim total, say). */
@Composable
fun LText(
    text: androidx.compose.ui.text.AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    BasicText(text = text, style = style, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Action-fill pill (DESIGN_SYSTEM §15): glass at rest, focus fill + glow when focused. */
@Composable
fun ActionPill(
    label: String,
    focus: ScreenFocus,
    key: String,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    minWidthSu: Float = LumenSpacing.PILL_MIN_WIDTH,
    heightSu: Float = LumenSpacing.PILL_HEIGHT,
    leading: (@Composable (Color) -> Unit)? = null,
    paddingSu: Float = 36f,
) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val motion = Lumen.motion
    val scale = Lumen.scale
    var focused by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (focused) 1f else 0f, motion.focusSpec(), label = "pill")
    val fill = lerpColor(colors.glass86, colors.focus, progress)
    val textColor = lerpColor(colors.ink, colors.onFocus, progress)
    Box(
        modifier
            // The focused pill grows 6 % from its centre; it also takes that room in the row, so the gaps either side stay even.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val grow = ((LumenFocus.action.scale - 1f) * progress * placeable.width / 2f).roundToInt()
                layout(placeable.width + grow * 2, placeable.height) { placeable.place(grow, 0) }
            }
            .graphicsLayer {
                val s = 1f + (LumenFocus.action.scale - 1f) * progress
                scaleX = s
                scaleY = s
            }
            .lumenDropShadow(shapes.pill, Shadow(radius = scale.dp(LumenFocus.action.glowRadiusSu), color = colors.focus, alpha = LumenFocus.action.glowAlpha)) {
                progress
            }
            .height(heightSu.su)
            .widthIn(min = minWidthSu.su)
            .background(fill, shapes.pill)
            .border(Lumen.strokes.hairline, colors.ink15.copy(alpha = colors.ink15.alpha * (1f - progress)), shapes.pill)
            .lumenFocusable(focus, key, onActivate, onFocusChanged = { focused = it })
            .padding(horizontal = paddingSu.su),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S10.su)) {
            leading?.invoke(textColor)
            if (label.isNotEmpty()) LText(label, Lumen.typography.body, color = textColor)
        }
    }
}

fun lerpColor(from: Color, to: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(from, to, t.coerceIn(0f, 1f))

/** [logo] stands in for [value] when given (a source's logo); [value] stays its spoken name. [leading] goes before [value]. */
@Immutable
data class Stat(
    val caption: String,
    val value: String,
    val logo: (@Composable () -> Unit)? = null,
    val leading: (@Composable () -> Unit)? = null,
)

/** A stat value's line: bodyStrong (21 su) at its 1.33 line height, a little taller for a logo. */
private const val STAT_VALUE_HEIGHT_SU = 30f

/**
 * Stats side by side, a divider between each, every value centred under its caption. With [stackWhenNarrow], stats that
 * don't fit side by side (a narrow column: Game options' 300-su cover cut "LAST PLAYED" and "Today" to "LAST PL…" and
 * "Tod…", QA 2026-12-05) go one under the other instead, whole.
 */
@Composable
fun StatRow(stats: List<Stat>, modifier: Modifier = Modifier, stackWhenNarrow: Boolean = false) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val gapPx = Lumen.scale.px(LumenSpacing.S26).roundToInt()
    val stackGapPx = Lumen.scale.px(LumenSpacing.S14).roundToInt()
    Layout(
        content = {
            stats.forEachIndexed { index, stat ->
                if (index > 0) {
                    Box(Modifier.width(Lumen.strokes.divider).height(40.su).background(colors.ink25))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LText(stat.caption.uppercase(), type.microCaps)
                    Spacer(Modifier.height(LumenSpacing.S2.su))
                    val logo = stat.logo
                    if (logo != null) {
                        Box(Modifier.height(STAT_VALUE_HEIGHT_SU.su).semantics { contentDescription = "${stat.caption} ${stat.value}" }, contentAlignment = Alignment.Center) {
                            logo()
                        }
                    } else {
                        val leading = stat.leading
                        if (leading != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                leading()
                                LText(stat.value, type.bodyStrong)
                            }
                        } else {
                            LText(stat.value, type.bodyStrong)
                        }
                    }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(0, 0) {}
        // stats at the even indices, the dividers between them at the odd ones
        val natural = measurables.withIndex().sumOf { (i, m) -> m.maxIntrinsicWidth(constraints.maxHeight) + if (i % 2 == 1) 2 * gapPx else 0 }
        val stacked = stackWhenNarrow && constraints.hasBoundedWidth && natural > constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (stacked) {
            val placeables = measurables.filterIndexed { i, _ -> i % 2 == 0 }.map { it.measure(loose) }
            val width = placeables.maxOf { it.width }.coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = placeables.sumOf { it.height } + stackGapPx * (placeables.size - 1)
            layout(width, height) {
                var y = 0
                placeables.forEach {
                    it.place((width - it.width) / 2, y)
                    y += it.height + stackGapPx
                }
            }
        } else {
            var room = constraints.maxWidth
            val placeables = measurables.mapIndexed { i, m ->
                val pad = if (i % 2 == 1) 2 * gapPx else 0
                m.measure(loose.copy(maxWidth = (room - pad).coerceAtLeast(0))).also { room = (room - it.width - pad).coerceAtLeast(0) }
            }
            val width = placeables.withIndex().sumOf { (i, p) -> p.width + if (i % 2 == 1) 2 * gapPx else 0 }.coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = placeables.maxOf { it.height }
            layout(width, height) {
                var x = 0
                placeables.forEachIndexed { i, p ->
                    if (i % 2 == 1) x += gapPx
                    p.place(x, (height - p.height) / 2)
                    x += p.width + if (i % 2 == 1) gapPx else 0
                }
            }
        }
    }
}

@Composable
fun HintItem(action: InputAction, label: String, swapConfirmBack: Boolean, hold: String? = null) {
    // a tap is the button, a long press holding it ("Hold: Search")
    Row(Modifier.testTag(hintTag(action)).tapAction(action, hold = hold != null), verticalAlignment = Alignment.CenterVertically) {
        ButtonGlyph(action, swapConfirmBack)
        Spacer(Modifier.width(LumenSpacing.S10.su))
        if (hold == null) {
            LText(label, Lumen.typography.label)
        } else {
            // Selene's HomeHints.Hold / HintHold: what holding the button does, 13 su at 60 % under the label
            Column {
                LText(label, Lumen.typography.label)
                LText(hold, Lumen.typography.label.copy(fontSize = Lumen.scale.sp(HINT_HOLD_SU), color = Lumen.colors.ink60))
            }
        }
    }
}

private const val HINT_HOLD_SU = 13f

/** A hint's test tag: the hint bar shows each button at most once. */
fun hintTag(action: InputAction): String = "hint:${action.name}"

/**
 * How wide the hint bar's left and right groups are, in px, for a notice to sit in the free middle of the bar: the one
 * strip of the screen no list or focusable row ever uses (QA 2026-12-05).
 */
@Stable
class HintExtents {
    var leftPx by mutableIntStateOf(0)
    var rightPx by mutableIntStateOf(0)
}

/** Bottom hint bar (104 su, side margins 64). Auto-hides with the idle timer; orbit layer. [extents] learns its groups' widths. */
@Composable
fun HintBar(hintSet: HintSet?, modifier: Modifier = Modifier, extents: HintExtents? = null) {
    val chrome = LocalChrome.current
    val motion = Lumen.motion
    val visible = chrome.idle.hintsVisible && hintSet != null
    val alpha = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = motion.fade(if (visible) motion.hintShow else motion.hintHide),
        label = "hints",
    )
    // (the fade is read in the layer only: the bar isn't recomposed on every frame of it)
    val drawn by remember { derivedStateOf { alpha.value > 0f } }
    // a screen without hints frees the whole bar; hints faded out at idle keep their room (they come back on input)
    if (hintSet == null && extents != null) SideEffect { extents.leftPx = 0; extents.rightPx = 0 }
    if (!drawn || hintSet == null) return
    Row(
        modifier
            .fillMaxWidth()
            .height(LumenSpacing.HINT_BAR_HEIGHT.su)
            .orbit(chrome.idle.orbitStep)
            .graphicsLayer { this.alpha = alpha.value }
            .padding(horizontal = LumenSpacing.CHROME_MARGIN.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.onSizeChanged { extents?.leftPx = it.width }, horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S34.su)) {
            hintSet.left.forEach { HintItem(it.action, it.label, chrome.swapConfirmBack, it.hold) }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.onSizeChanged { extents?.rightPx = it.width }, horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S34.su)) {
            hintSet.right.forEach { HintItem(it.action, it.label, chrome.swapConfirmBack, it.hold) }
        }
    }
}

/**
 * Top bar (110 su): battery left, the clock right in the same type, [center] centred on the screen (or in the free
 * space when it would collide), [beforeClock] (the signed-in profile's avatar) just left of the clock. Orbit layer, dims
 * at idle-calm.
 */
@Composable
fun TopBar(modifier: Modifier = Modifier, beforeClock: @Composable () -> Unit = {}, center: @Composable () -> Unit = {}) {
    val chrome = LocalChrome.current
    val motion = Lumen.motion
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val dim by animateFloatAsState(if (chrome.idle.chromeDimmed) 0.6f else 1f, motion.fade(motion.shade), label = "topbar")
    val gapPx = scale.px(LumenSpacing.S22).roundToInt()
    Layout(
        content = {
            Box {
                val battery = if (chrome.idle.screenDimmed) null else LocalBattery.current?.value
                if (battery != null) {
                    // iOS 27's battery: a solid pill, its level inside; green charging, yellow on battery saver, red when low
                    PillBattery(battery.levelPercent, battery.charging, chrome.batterySaving, showPercent = chrome.batteryPercent, plugged = battery.plugged, passthrough = battery.passthrough)
                }
            }
            Box { center() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                beforeClock()
                val clock = if (chrome.idle.screenDimmed) null else LocalClockText.current
                if (clock != null) LText(clock.value, type.bodyLarge, color = colors.ink90)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(LumenSpacing.TOP_BAR_HEIGHT.su)
            .orbit(chrome.idle.orbitStep)
            .graphicsLayer { alpha = dim }
            .padding(horizontal = LumenSpacing.CHROME_MARGIN.su),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val left = measurables[0].measure(loose)
        val right = measurables[2].measure(loose)
        val width = constraints.maxWidth
        val leftEdge = if (left.width > 0) left.width + gapPx else 0
        val rightEdge = width - right.width - gapPx
        val center = measurables[1].measure(loose.copy(maxWidth = (rightEdge - leftEdge).coerceAtLeast(0)))
        val ideal = (width - center.width) / 2
        val centerX = ideal.coerceAtMost(rightEdge - center.width).coerceAtLeast(leftEdge)
        val height = constraints.maxHeight
        layout(width, height) {
            left.place(0, (height - left.height) / 2)
            center.place(centerX, (height - center.height) / 2)
            right.place(width - right.width, (height - right.height) / 2)
        }
    }
}

@Composable
fun SwitchVisual(on: Boolean, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val motion = Lumen.motion
    val travelPx = Lumen.scale.px(26f)
    val progress by animateFloatAsState(if (on) 1f else 0f, motion.tween(motion.press), label = "switch")
    Box(
        modifier
            .size(56.su, 30.su)
            .background(lerpColor(colors.inkAt(0.2f), colors.accent, progress), Lumen.shapes.switchTrack)
            .padding(horizontal = 4.su),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset((progress * travelPx).roundToInt(), 0) }
                .size(22.su)
                .background(Color.White, Lumen.shapes.circle),
        )
    }
}

@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(color.copy(alpha = 0.16f), Lumen.shapes.chip)
            .border(Lumen.strokes.hairline, color.copy(alpha = 0.45f), Lumen.shapes.chip)
            .padding(horizontal = LumenSpacing.S12.su, vertical = LumenSpacing.S4.su),
    ) {
        LText(text, Lumen.typography.chip, color = color)
    }
}

/**
 * Selene's "now playing" chip (`Main.xaml` under the logo): a pulsing success dot and NOW PLAYING, on light glass with an
 * ink-25 edge. Selene's "Continue where you left off" after it is left out (it restates the chip; AGENTS.md §1a).
 */
@Composable
fun NowPlayingChip(modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val motion = Lumen.motion
    // the ring grows and fades from the dot every 1.4 s (CubicOut), at the ambient rate; it rests hidden once calm
    // (45 s without input), with reduced motion or the battery saver, so a resting home draws nothing
    var ring by remember { mutableFloatStateOf(1f) }
    val pulsing = LocalChrome.current.idle.ambientActive && !motion.reduced
    LaunchedEffect(pulsing) {
        if (!pulsing) {
            ring = 1f
            return@LaunchedEffect
        }
        ambientFrames(motion) { t -> ring = LumenEasing.CubicOut.transform((t % NOW_PLAYING_PULSE_MS) / NOW_PLAYING_PULSE_MS.toFloat()) }
    }
    val shape = RoundedCornerShape(19.su)
    Row(
        modifier
            .background(colors.glass45, shape)
            .border(scale.strokeDp(1f), colors.ink25, shape)
            .padding(start = 12.su, end = 18.su, top = 6.su, bottom = 7.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.su), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(20.su)
                    .graphicsLayer {
                        val grow = 0.5f + 0.5f * ring
                        scaleX = grow
                        scaleY = grow
                        alpha = 0.45f * (1f - ring)
                    }
                    .background(colors.success, Lumen.shapes.circle),
            )
            Box(Modifier.size(9.su).background(colors.success, Lumen.shapes.circle))
        }
        Spacer(Modifier.width(9.su))
        LText("NOW PLAYING", type.badge.copy(fontSize = scale.sp(14f)), color = colors.success)
    }
}

private const val NOW_PLAYING_PULSE_MS = 1_400L

/**
 * Selene's action pill with its button inside (`Ui.ActionPill`): a 26-su disc with the letter, then the label; the main
 * one filled in the focus colour (dark disc, light letter), the others ink 12 % with an ink-20 edge.
 */
@Composable
fun SeleneActionPill(button: InputAction, label: String, main: Boolean, modifier: Modifier = Modifier, onTap: (() -> Unit)? = null) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val swap = LocalChrome.current.swapConfirmBack
    val letter = when (button) {
        InputAction.CONFIRM -> ControllerMap.confirmButton(swap).letter
        InputAction.BACK -> ControllerMap.backButton(swap).letter
        InputAction.INFO -> "X"
        InputAction.ALT -> "Y"
        else -> "•"
    }
    val shape = RoundedCornerShape(20.su)
    Row(
        modifier
            // a tap is the button the pill shows
            .tapAction(button, onTap = onTap)
            .background(if (main) colors.focus else colors.inkAt(0.12f), shape)
            .border(Lumen.scale.strokeDp(1f), if (main) colors.focus else colors.inkAt(0.2f), shape)
            .padding(start = 6.su, top = 6.su, end = 16.su, bottom = 6.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(26.su).background(if (main) colors.onFocus else colors.ink90, Lumen.shapes.circle), contentAlignment = Alignment.Center) {
            LText(letter, type.keyLetter, color = if (main) colors.focus else colors.scrim)
        }
        Spacer(Modifier.width(10.su))
        LText(label, type.chip, Modifier.padding(end = 4.su), color = if (main) colors.onFocus else colors.ink)
    }
}

