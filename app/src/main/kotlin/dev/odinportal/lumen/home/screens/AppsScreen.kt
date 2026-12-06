package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import dev.odinportal.lumen.home.ui.lumenDropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import dev.odinportal.lumen.home.images.LumenImages
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.InstalledApp
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.focusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * Every app on the device, from the menu's Apps, as a console's All apps page (user, 2026-12-05): the header top left,
 * square tiles five across, each filled with the app's own art; the focused tile grows a little, takes the ring and
 * shows the name. A opens an app, B goes back.
 */
@Composable
fun AppsScreen(controller: ShellController, entry: BackStackEntry) {
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { controller.deps.systemActions.installedApps() }
    }
    val list = apps.orEmpty()
    var index by rememberSaveable { mutableIntStateOf(0) }
    var firstRow by rememberSaveable { mutableIntStateOf(0) }
    // (an app removed while Lumen was away can leave the kept place past the end)
    val focused = index.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    val rows = (list.size + APPS_COLUMNS - 1) / APPS_COLUMNS
    val first = appsWindowStart(firstRow, focused / APPS_COLUMNS, APPS_FULL_ROWS, rows)

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.LEFT, InputAction.RIGHT, InputAction.UP, InputAction.DOWN -> gridMove(focused, action, list.size, APPS_COLUMNS)?.let {
                index = it
                firstRow = appsWindowStart(first, it / APPS_COLUMNS, APPS_FULL_ROWS, rows)
                controller.sounds.play(UiSound.MOVE)
            }
            InputAction.CONFIRM -> list.getOrNull(focused)?.let { controller.openApp(it.packageName, it.label) }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = if (list.isNotEmpty()) listOf(Hint(InputAction.CONFIRM, "Open")) else emptyList()),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    // the five columns always fit across: on a near-square panel the grid shrinks a little rather than run off the side
    val k = minOf(scale.seleneFit, scale.viewWidthSu / (APPS_COLUMNS * TILE + (APPS_COLUMNS - 1) * GAP + 2 * APPS_SIDE))
    // the grid centred on the screen, the header lined up with its left edge (no empty band on the right, user 2026-12-05)
    val side = appsSide(scale.viewWidthSu / k)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = (side * k).su, top = (56f * k).su)) {
            AppsHeader(k)
            if (apps != null && list.isEmpty()) {
                LText("No apps found", type.bodyLarge.copy(fontSize = scale.sp(21f * k)), Modifier.padding(top = (24f * k).su), color = colors.ink70)
            }
        }
        if (list.isNotEmpty()) {
            AppsGrid(
                list,
                focused,
                first,
                k,
                Modifier.offset(x = ((side - GRID_PAD) * k).su, y = ((GRID_TOP - GRID_PAD) * k).su),
            ) { i ->
                index = i
                firstRow = appsWindowStart(first, i / APPS_COLUMNS, APPS_FULL_ROWS, rows)
            }
        }
    }
}

/**
 * The first row the window shows: it moves only as far as it must to keep [focusedRow] among the [fullRows] whole rows
 * (the next row peeks in below, faded), and never past the last row.
 */
internal fun appsWindowStart(current: Int, focusedRow: Int, fullRows: Int, rows: Int): Int {
    val start = when {
        focusedRow < current -> focusedRow
        focusedRow > current + fullRows - 1 -> focusedRow - fullRows + 1
        else -> current
    }
    return start.coerceIn(0, (rows - fullRows).coerceAtLeast(0))
}

/** A small rounded tile with the grid glyph, then the title in the regular weight. */
@Composable
private fun AppsHeader(k: Float) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((18f * k).su)) {
        Box(
            Modifier
                .size((52f * k).su)
                .background(colors.glass86, RoundedCornerShape((14f * k).su))
                .border(Lumen.strokes.hairline, colors.ink15, RoundedCornerShape((14f * k).su)),
            contentAlignment = Alignment.Center,
        ) {
            LumenIconImage(LumenIcon.APPS, colors.ink, Modifier.size((28f * k).su))
        }
        LText("Apps", Lumen.typography.title.copy(fontSize = scale.sp(44f * k)))
    }
}

/**
 * Five across, [TILE] px squares [GAP] apart. The window glides (220 ms) only when the focus leaves its three whole rows;
 * rows leaving over the top fade out, and the next row peeks in faded below when there is more. Each tile is drawn from its cached art; only the focused one carries the ring, the
 * glow and the name.
 */
@Composable
private fun AppsGrid(apps: List<InstalledApp>, focused: Int, firstRow: Int, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    val scale = Lumen.scale
    val dispatch = LocalInputDispatch.current
    val colors = Lumen.colors
    val pitch = TILE + GAP
    val rows = (apps.size + APPS_COLUMNS - 1) / APPS_COLUMNS
    val shift = remember { Animatable(firstRow.toFloat()) }
    LaunchedEffect(firstRow) { shift.animateTo(firstRow.toFloat(), tween(220, easing = LumenEasing.CubicOut)) }
    val bottomFade = scale.px(if (firstRow + APPS_FULL_ROWS < rows) BOTTOM_FADE * k else 0f)
    val tileShape = RoundedCornerShape((TILE_RADIUS * k).su)
    val decode = remember(scale, k) { (ceil(scale.px(TILE * k) * FOCUS_SCALE / 16f) * 16f).toInt() }
    Box(
        modifier
            .width(((APPS_COLUMNS * pitch - GAP + 2 * GRID_PAD) * k).su)
            .height(((GRID_PAD + APPS_FULL_ROWS * pitch + PEEK) * k).su)
            .testTag(APPS_WINDOW_TAG)
            // touch: a drag steps the focus a row at a time (the window glides as for Up / Down)
            .swipeSteps(horizontal = false, stepPx = scale.px((TILE + GAP) * k)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val h = size.height
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black,
                        ((h - bottomFade) / h).coerceIn(0.5f, 1f) to Color.Black,
                        1f to (if (bottomFade > 0f) Color.Transparent else Color.Black),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        apps.forEachIndexed { i, app ->
            val r = i / APPS_COLUMNS
            if (r < firstRow - 1 || r > firstRow + APPS_FULL_ROWS + 1) return@forEachIndexed
            val c = i % APPS_COLUMNS
            val on = i == focused
            val lift by animateFloatAsState(if (on) 1f else 0f, Lumen.motion.focusSpec(), label = "appFocus")
            Box(
                Modifier
                    .offset(x = ((GRID_PAD + c * pitch) * k).su, y = (GRID_PAD * k).su)
                    .zIndex(if (on) 1f else 0f)
                    .graphicsLayer {
                        translationY = (r - shift.value) * pitch * k * scale.pxPerSu
                        // a row leaving over the top fades out as it goes (the window's top edge stays crisp for the
                        // focused row's ring)
                        alpha = (1f - (shift.value - r)).coerceIn(0f, 1f)
                        val grow = 1f + (FOCUS_SCALE - 1f) * lift
                        scaleX = grow
                        scaleY = grow
                    }
                    .size((TILE * k).su)
                    .testTag(appTileTag(app.packageName))
                    // touch: the first tap focuses an app, the next opens it (A)
                    .tapToFocus(on, onFocus = { onTap(i) })
                    .lumenDropShadow(tileShape, Shadow(radius = scale.dp(LumenFocus.cover.glowRadiusSu * k), color = colors.focus, alpha = LumenFocus.cover.glowAlpha)) {
                        lift
                    }
                    .focusRing(
                        progress = { lift },
                        currentScale = { 1f + (FOCUS_SCALE - 1f) * lift },
                        gapPx = scale.px(RING_GAP * k),
                        strokePx = Lumen.strokes.focusRingPx,
                        cornerPx = scale.px(TILE_RADIUS * k),
                        color = colors.focus,
                        sweepColors = null,
                        sweepPhase = { 0f },
                    ),
            ) {
                Box(Modifier.fillMaxSize().clip(tileShape).background(colors.glass86)) {
                    ArtImage(LumenImages.appTileModel(app.packageName), Modifier.fillMaxSize(), decode, decode, fallback = {})
                    if (lift > 0f) AppName(app.label, k, Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = lift })
                }
            }
        }
    }
}

/** The focused tile's name, centred at the foot over a soft shade that rises from it. */
@Composable
private fun AppName(label: String, k: Float, modifier: Modifier) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(0.5f)
            .background(Brush.verticalGradient(0f to Color.Transparent, 1f to colors.scrim65)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LText(
            label,
            Lumen.typography.bodyStrong.copy(fontSize = scale.sp(20f * k)),
            Modifier.padding(start = (16f * k).su, end = (16f * k).su, bottom = (14f * k).su),
            color = colors.ink,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

internal fun appTileTag(packageName: String) = "appTile:$packageName"

internal const val APPS_WINDOW_TAG = "appsWindow"
internal const val APPS_COLUMNS = 6
internal const val APPS_FULL_ROWS = 3

// px on a 1080-line screen (× k)
/** The least margin beside the grid (a near-square panel); the Odin's is far wider, the grid being centred. */
private const val APPS_SIDE = 40f

/** The grid's left edge on a [widthPx]-wide screen (× k): centred, never closer to the edge than [APPS_SIDE]. */
internal fun appsSide(widthPx: Float): Float = maxOf(APPS_SIDE, (widthPx - (APPS_COLUMNS * TILE + (APPS_COLUMNS - 1) * GAP)) / 2f)
private const val GRID_TOP = 150f
/** Room inside the clipped window for the focused tile's growth, ring and glow. */
private const val GRID_PAD = 24f
private const val TILE = 230f
private const val GAP = 18f
private const val TILE_RADIUS = 26f
private const val RING_GAP = 6f
/** How much of the row after the last whole one shows (faded) when there is more below. */
private const val PEEK = 72f
private const val BOTTOM_FADE = 70f
private const val FOCUS_SCALE = 1.06f
