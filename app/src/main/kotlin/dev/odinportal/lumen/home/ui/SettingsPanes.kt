package dev.odinportal.lumen.home.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su

/** A group in the settings' left column (Selene's `Listed` with its icon); [dividerAfter] draws Selene's thin line under it. */
@Immutable
data class SettingsPaneGroup(val key: String, val label: String, val icon: LumenIcon, val dividerAfter: Boolean = false)

/**
 * The shade over the theme's wallpaper behind every settings page (Settings, its search, About, Hidden games...). Selene
 * draws its settings over a 0.98 shade (`OverlayShade`), a black page; the user decided Settings shows the wallpaper
 * (DECISIONS.md D-3), so this is light: the backdrop's own veil (0.45 to 0.72) and the rows' glass keep the words clear.
 */
const val SETTINGS_SCRIM = 0.35f

/** Selene's `Ui.Rise(row, 40 + i * 40, 12, 260)` for the groups as the screen opens. */
private const val GROUP_RISE_DELAY = 40
private const val GROUP_RISE_STEP = 40
private const val GROUP_RISE_SU = 12f
private const val GROUP_RISE_MILLIS = 260

/** Selene's `Ui.Rise(row, i * 40, 10, 220)` for a group's rows as it is chosen. */
private const val ROW_RISE_STEP = 40
private const val ROW_RISE_SU = 10f
private const val ROW_RISE_MILLIS = 220

/** Rows further down than this rise with the last of them (they start off screen). */
private const val ROW_RISE_MAX_INDEX = 16

/**
 * How far one element of a staggered rise has got at [clockMs] of the whole rise ([endMs] long): 0 before its [delayMs],
 * eased out over [durationMs], and 1 for everything once the rise is over.
 */
internal fun riseProgress(clockMs: Float, delayMs: Int, durationMs: Int, endMs: Float): Float {
    if (clockMs >= endMs) return 1f
    return LumenEasing.CubicOut.transform(((clockMs - delayMs) / durationMs).coerceIn(0f, 1f))
}

/** Fades this in and lifts it [distancePx] as [clock] runs (read while drawing, so the rise never recomposes). */
private fun Modifier.rise(clock: Animatable<Float, AnimationVector1D>, endMs: Float, delayMs: Int, durationMs: Int, distancePx: Float): Modifier =
    graphicsLayer {
        val p = riseProgress(clock.value, delayMs, durationMs, endMs)
        alpha = p
        translationY = (1f - p) * distancePx
    }

/**
 * The group column's height: what stays (the title's and the group names' lines) and what shrinks on a short screen (the
 * top margin, the rows' padding and the gaps), so the last group stays clear of the hints. The column scrolls past that.
 */
private const val SIDE_SU = 120f
private const val SIDE_NARROW_SU = 48f
private const val GROUP_COLUMN_SU = 400f
private const val GROUP_COLUMN_NARROW_SU = 300f
private const val GROUP_COLUMN_FIXED_SU = 390f
private const val GROUP_COLUMN_GAPS_SU = 440f

/**
 * Selene's settings (`SettingsScreen`): a 400-wide column of groups on the left, the chosen group's rows on the right under
 * its name. [inRows] says where the focus is: the chosen group is filled while the focus is on the groups, and dimmed to a
 * soft ink while it is in the rows. [rightContent], when given, takes the right pane's place (an empty group's look).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsPanes(
    title: String,
    groups: List<SettingsPaneGroup>,
    chosenKey: String,
    inRows: Boolean,
    focus: ScreenFocus,
    onGroupFocused: (String) -> Unit,
    onGroupActivated: (String) -> Unit,
    rowsTitle: String,
    items: List<SettingsItem>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    rightContent: (@Composable () -> Unit)? = null,
    /** Bumped each time a group is chosen by moving to it: its rows rise in, one after another. */
    rowsGeneration: Int = 0,
    /** A choice's list, open over its value. */
    picker: ChoicePickerState? = null,
    onOpenChoice: (SettingsItem.Choice) -> Unit = {},
    onPick: (Int) -> Unit = {},
    onClosePicker: () -> Unit = {},
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    // the lines grow with the text size beyond the default (Lumen's Text size above 115 %, Android's font size above
    // 100 %), so the gaps give way for them
    val textGrowth = (scale.textMultiplier * LocalDensity.current.fontScale / dev.odinportal.lumen.core.settings.TextSize.P115.multiplier).coerceAtLeast(1f)
    val k = ((scale.viewHeightSu - LumenSpacing.HINT_BAR_HEIGHT - GROUP_COLUMN_FIXED_SU * textGrowth) / GROUP_COLUMN_GAPS_SU).coerceIn(0.5f, 1f)
    val groupsEnd = (GROUP_RISE_DELAY + groups.size * GROUP_RISE_STEP + GROUP_RISE_MILLIS).toFloat()
    val groupsClock = remember { Animatable(if (reduced) groupsEnd else 0f) }
    LaunchedEffect(Unit) {
        if (groupsClock.value < groupsEnd) groupsClock.animateTo(groupsEnd, tween(groupsEnd.toInt(), easing = LinearEasing))
    }
    val rowsEnd = (minOf(items.size, ROW_RISE_MAX_INDEX) * ROW_RISE_STEP + ROW_RISE_MILLIS).toFloat()
    val rowsClock = remember { Animatable(Float.MAX_VALUE) }
    LaunchedEffect(rowsGeneration) {
        if (rowsGeneration == 0 || reduced) return@LaunchedEffect
        rowsClock.snapTo(0f)
        rowsClock.animateTo(rowsEnd, tween(rowsEnd.toInt(), easing = LinearEasing))
    }
    val groupRisePx = scale.px(GROUP_RISE_SU)
    val rowRisePx = scale.px(ROW_RISE_SU)
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .background(colors.scrimAt(SETTINGS_SCRIM))
            .onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        // the margins and the groups' column give way on a narrow panel (4:3, near-square), so the rows keep room
        // for their labels; the Odin's are unchanged
        val side = scale.byWidth(SIDE_NARROW_SU, SIDE_SU)
        // the rows are what a choice's list frosts over (it sits beside them, not inside)
        Row(Modifier.fillMaxSize().panelBlurSource(PANEL_SOURCE_SCREEN).padding(start = side.su, end = side.su, top = (80f * k).su)) {
            // the groups scroll above the hints, never under them; the last one fades out while more are below it
            val groupsScroll = rememberScrollState()
            val groupsFadePx = scale.px(LumenSpacing.S40)
            Column(
                Modifier
                    .width(scale.byWidth(GROUP_COLUMN_NARROW_SU, GROUP_COLUMN_SU).su)
                    .fillMaxHeight()
                    .padding(bottom = LumenSpacing.HINT_BAR_HEIGHT.su)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (groupsScroll.canScrollForward) {
                            drawRect(
                                brush = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - groupsFadePx, endY = size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                    .verticalScroll(groupsScroll),
            ) {
                LText(title, type.screenTitle, Modifier.padding(start = 14.su, bottom = (30f * k).su))
                groups.forEachIndexed { index, group ->
                    SettingsGroupRow(
                        group = group,
                        chosen = group.key == chosenKey,
                        inRows = inRows,
                        focus = focus,
                        k = k,
                        onFocused = { onGroupFocused(group.key) },
                        onActivate = { onGroupActivated(group.key) },
                        modifier = Modifier.rise(groupsClock, groupsEnd, GROUP_RISE_DELAY + index * GROUP_RISE_STEP, GROUP_RISE_MILLIS, groupRisePx),
                    )
                    if (group.dividerAfter) {
                        Box(
                            Modifier
                                .padding(start = 20.su, end = 44.su, top = (8f * k).su, bottom = (14f * k).su)
                                .fillMaxWidth()
                                .height(1.su)
                                .background(colors.inkAt(0.16f)),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.su)) {
                LText(rowsTitle.uppercase(), type.captionStrong, Modifier.padding(start = 8.su, top = (14f * k).su, bottom = 16.su))
                if (rightContent != null) {
                    Box(Modifier.rise(rowsClock, rowsEnd, 0, ROW_RISE_MILLIS, rowRisePx)) { rightContent() }
                } else {
                    SettingsRows(items, focus, listState, picker, onOpenChoice) { index ->
                        Modifier.rise(rowsClock, rowsEnd, minOf(index, ROW_RISE_MAX_INDEX) * ROW_RISE_STEP, ROW_RISE_MILLIS, rowRisePx)
                    }
                }
            }
        }
        val anchor = picker?.anchor
        if (picker != null && anchor != null) ChoiceList(picker, anchor.translate(-origin), onPick, onClosePicker)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsRows(
    items: List<SettingsItem>,
    focus: ScreenFocus,
    listState: LazyListState,
    picker: ChoicePickerState?,
    onOpenChoice: (SettingsItem.Choice) -> Unit,
    rise: (Int) -> Modifier,
) {
    val scale = Lumen.scale
    val footPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40)
    val bringIntoViewSpec = remember(footPx, listState) { ClearOfFootBringIntoViewSpec(footPx, listState) }
    val fadeStartPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S80)
    val fadeEndPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT / 2f)
    // once a scroll settles (a jump from the search, a group opened on its last row), nothing stays cut across the top
    LaunchedEffect(listState, footPx) {
        snapshotFlow { if (listState.isScrollInProgress) 0f else wholeTopCorrection(listState.layoutInfo, focus.focusedKey, footPx) }
            .collect { distance -> if (distance != 0f) listState.scrollBy(distance) }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxSize()
                .testTag(SETTINGS_ROWS_TAG)
                .rowSwipe(items, focus, listState)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            1f to Color.Transparent,
                            startY = size.height - fadeStartPx,
                            endY = size.height - fadeEndPx,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
            // (a row's height more at the end: room for the last rows to scroll on until the top row is whole)
            contentPadding = PaddingValues(bottom = (LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40 + SETTINGS_END_ROOM_SU).su),
            verticalArrangement = Arrangement.spacedBy(LumenSpacing.S8.su),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                if (item is SettingsItem.Header) {
                    SettingsSectionHeading(item.title, first = index == 0, modifier = rise(index))
                } else {
                    SettingsRow(
                        item,
                        focus,
                        rise(index),
                        onOpenChoice = onOpenChoice,
                        onValueBounds = if (picker?.key == item.key) ({ picker.anchor = it }) else null,
                    )
                }
            }
        }
    }
}

/** A choice's list while it is open (Selene's `ChoiceList`): [index] is the highlighted one, [current] the value now. */
@Stable
class ChoicePickerState(val key: String, val options: List<String>, val current: Int) {
    var index by mutableIntStateOf(current.coerceIn(0, (options.size - 1).coerceAtLeast(0)))

    /** Where the choice's value sits on screen (root coordinates), once laid out. */
    var anchor by mutableStateOf<Rect?>(null)

    /** Up / Down: false at either end. */
    fun move(step: Int): Boolean {
        val next = index + step
        if (next !in options.indices) return false
        index = next
        return true
    }
}

internal const val SETTINGS_ROWS_TAG = "settings:rows"
private const val SETTINGS_END_ROOM_SU = 120f

private const val CHOICE_ROW_SU = 46f
private const val CHOICE_PAD_SU = 6f
private const val CHOICE_EDGE_SU = 40f

/**
 * Selene's `ChoiceList`: the choices on deep glass over the value, right edges lined up (20 past it) and the current one
 * level with it, kept on the screen; it opens with a 150 ms fade and grows from 96 %. A tap picks; a tap outside closes.
 */
@Composable
private fun ChoiceList(state: ChoicePickerState, anchor: Rect, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    val appear = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(180, easing = LumenEasing.CubicOut)) }
    val shape = RoundedCornerShape(18.su)
    Layout(
        content = {
            Column(
                Modifier
                    .graphicsLayer {
                        alpha = (appear.value * 180f / 150f).coerceAtMost(1f)
                        val grow = 0.96f + 0.04f * appear.value
                        scaleX = grow
                        scaleY = grow
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                    .widthIn(min = maxOf(220f * scale.pxPerSu, anchor.width + 40f * scale.pxPerSu).let { with(LocalDensity.current) { it.toDp() } })
                    // as wide as the longest option, so every highlight spans the whole list
                    .width(IntrinsicSize.Max)
                    // frosted glass over the rows (a blur leaves nothing of them legible); without a blur, opaque: the list
                    // sits over its own rows' controls, which mustn't read through
                    .lumenGlassPanel(shape, fallbackGlass = colors.panelGlassOverControls)
                    .padding(CHOICE_PAD_SU.su)
                    .testTag(ChoiceListKeys.LIST),
            ) {
                state.options.forEachIndexed { i, name ->
                    val on = i == state.index
                    val ink = if (on) colors.onFocus else colors.inkAt(0.9f)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(CHOICE_ROW_SU.su)
                            .background(if (on) colors.focus else Color.Transparent, RoundedCornerShape(12.su))
                            .pointerInput(i) { detectTapGestures { onPick(i) } }
                            .testTag(ChoiceListKeys.option(i))
                            .padding(start = 18.su, end = 12.su, bottom = 2.su),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LText(name, Lumen.typography.label, Modifier.weight(1f, fill = false), color = ink)
                        Spacer(Modifier.width(10.su))
                        Box(Modifier.width(26.su)) { if (i == state.current) TickGlyph(ink) }
                    }
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onClose() } },
    ) { measurables, constraints ->
        val panel = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val edge = scale.px(CHOICE_EDGE_SU)
        val row = scale.px(CHOICE_ROW_SU)
        val left = (anchor.right - panel.width + scale.px(20f)).coerceAtLeast(scale.px(20f))
        // placed once, from the value chosen when it opened: the list stays still and only the highlight moves (it used
        // to follow the highlight, so the whole list slid on every Up / Down)
        val top = anchor.center.y - scale.px(CHOICE_PAD_SU) - row / 2f - state.current * row
        // kept above the hint bar (QA 2026-12-05: a six-choice list on the last row ran over it)
        val floor = constraints.maxHeight - scale.px(LumenSpacing.HINT_BAR_HEIGHT)
        val clamped = top.coerceIn(edge, (floor - panel.height).coerceAtLeast(edge))
        layout(constraints.maxWidth, constraints.maxHeight) { panel.place(left.toInt(), clamped.toInt()) }
    }
}

object ChoiceListKeys {
    const val LIST = "choice_list"
    fun option(index: Int) = "choice_list:$index"
}

@Composable
private fun TickGlyph(color: Color) {
    Canvas(Modifier.size(20.su)) {
        val w = size.width
        val h = size.height
        val tick = Path().apply {
            moveTo(w * 0.2f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.72f)
            lineTo(w * 0.8f, h * 0.3f)
        }
        drawPath(tick, color, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Selene's section heading over its first row: sentence case, 17 SemiBold, in the accent colour. */
@Composable
private fun SettingsSectionHeading(title: String, first: Boolean, modifier: Modifier = Modifier) {
    LText(
        title,
        Lumen.typography.chip,
        modifier.padding(start = 8.su, top = (if (first) 0f else 18f).su, bottom = 2.su),
        color = Lumen.colors.accentInk,
    )
}

/** A group in the left column: its icon and name on Selene's 14-radius row (filled when chosen, soft while in its rows). */
@Composable
private fun SettingsGroupRow(
    group: SettingsPaneGroup,
    chosen: Boolean,
    inRows: Boolean,
    focus: ScreenFocus,
    k: Float,
    onFocused: () -> Unit,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Lumen.colors
    val filled = chosen && !inRows
    val background = when {
        filled -> colors.focus
        chosen -> colors.inkAt(0.1f)
        else -> Color.Transparent
    }
    val ink = when {
        filled -> colors.onFocus
        chosen -> colors.ink
        else -> colors.ink70
    }
    Row(
        modifier
            .padding(end = 24.su, bottom = (6f * k).su)
            .fillMaxWidth()
            .background(background, RoundedCornerShape(14.su))
            .lumenFocusable(focus, group.key, onActivate, onFocusChanged = { if (it) onFocused() })
            .padding(horizontal = 20.su, vertical = (14f * k).su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LumenIconImage(group.icon, ink, Modifier.size(26.su))
        Spacer(Modifier.width(16.su))
        LText(group.label, Lumen.typography.body, color = ink)
    }
}
