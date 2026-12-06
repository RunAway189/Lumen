package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.store.StoreCatalog
import dev.odinportal.lumen.core.store.StoreDetails
import dev.odinportal.lumen.core.store.StoreFeeds
import dev.odinportal.lumen.core.store.StoreItem
import dev.odinportal.lumen.core.store.StoreLookup
import dev.odinportal.lumen.core.store.StoreState
import dev.odinportal.lumen.core.store.storeKey
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LumenTabs
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LoadingCard
import dev.odinportal.lumen.home.ui.SeleneTile
import dev.odinportal.lumen.home.ui.StoreMark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val STORE_TABS = listOf("All", "Steam", "Epic Games", "GOG", "Xbox", "More stores")

/** Selene's Store row sizes, in its 1080p units. */
private const val TILE_W = 420f
private const val TILE_H = 236f
private const val PITCH = TILE_W + 26f
private const val ROW_H = 318f
private const val PEEK = 90f
private const val ROWS_TOP = 600f

/** The rows a tab shows and the lists each is made of (mixed in turn), as Selene's RowsFor. */
fun storeRows(tab: Int): List<Pair<String, List<String>>> = when (STORE_TABS[tab]) {
    "Steam" -> listOf("On sale" to listOf("steam:sale"), "Top sellers" to listOf("steam:top"), "New releases" to listOf("steam:new"), "Coming soon" to listOf("steam:soon"))
    "Epic Games" -> listOf("Free now" to listOf("epic:free"), "Free next" to listOf("epic:next"), "On sale" to listOf("epic:sale"))
    "GOG" -> listOf("On sale" to listOf("gog:sale"), "Bestsellers" to listOf("gog:best"))
    "Xbox" -> listOf("PC Game Pass" to listOf("xbox:gamepass"))
    "More stores" -> listOf("Best deals" to listOf("deals:best"))
    else -> listOf(
        "Free now" to listOf("epic:free"),
        "On sale" to listOf("steam:sale", "epic:sale", "gog:sale"),
        "Top sellers" to listOf("steam:top"),
        "New releases" to listOf("steam:new"),
        "PC Game Pass" to listOf("xbox:gamepass"),
        "Best deals in other stores" to listOf("deals:best"),
        "Coming soon" to listOf("epic:next", "steam:soon"),
    )
}

/** Lists mixed in turn (one from each, then the next of each), each game once. */
fun mixStoreLists(state: StoreState, keys: List<String>): List<StoreItem> {
    val lists = keys.map(state::list)
    val all = ArrayList<StoreItem>()
    val seen = HashSet<String>()
    var i = 0
    while (lists.any { i < it.size }) {
        lists.forEach { list -> if (i < list.size && seen.add(storeKey(list[i].title))) all += list[i] }
        i++
    }
    return all
}

data class StoreRow(val title: String, val keys: List<String>, val items: List<StoreItem>)

/** Where you were in the Store, so coming back from a game's page (or the Store again) puts you there (Selene's statics). */
internal class StoreSpot {
    var tab = 0
    var row = 0
    val index = HashMap<String, Int>()

    /** The "Store opens on" tab the spot was last started from: a new choice in Settings starts the Store there again. */
    private var startedFrom: Int? = null

    /** The tab to open on: where the player was, or [startTab] the first time and whenever the setting has changed. */
    fun open(startTab: Int): Int {
        val start = startTab.coerceIn(0, STORE_TABS.lastIndex)
        if (startedFrom != start) {
            startedFrom = start
            tab = start
            row = 0
        }
        return tab
    }
}

private val StoreMemory = StoreSpot()

/**
 * Selene's Store (`StorePage`): what's free, on sale and new across the stores, Spotlight-style. L1 / R1 pick the store,
 * rows of games underneath with the focused one big at the top. A opens a game's page, Y the store apps, X the currency.
 * Buying happens in the store's own app or page.
 */
@Composable
fun StoreScreen(controller: ShellController, entry: BackStackEntry) {
    val catalog = controller.deps.store ?: return
    val state by catalog.state.collectAsStateWithLifecycle()
    LaunchedEffect(catalog) { catalog.load() }

    var tab by remember { mutableIntStateOf(StoreMemory.open(controller.deps.preferences.storeStartTab.value)) }
    var rowIndex by remember { mutableIntStateOf(StoreMemory.row) }
    var tabFlash by remember { mutableIntStateOf(0) }
    var indices by remember { mutableStateOf(StoreMemory.index.toMap()) }
    val rows = remember(state.lists, tab) {
        storeRows(tab).mapNotNull { (title, keys) -> mixStoreLists(state, keys).takeIf { it.isNotEmpty() }?.let { StoreRow(title, keys, it) } }
    }
    val focusedRow = rowIndex.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    fun indexOf(row: StoreRow): Int = (indices["${STORE_TABS[tab]}/${row.title}"] ?: 0).coerceIn(0, (row.items.size - 1).coerceAtLeast(0))
    val focused = rows.getOrNull(focusedRow)?.let { it.items.getOrNull(indexOf(it)) }

    fun saveSpot() {
        StoreMemory.tab = tab
        StoreMemory.row = focusedRow
        StoreMemory.index.putAll(indices)
    }

    fun switchTab(next: Int) {
        saveSpot()
        tab = Math.floorMod(next, STORE_TABS.size)
        rowIndex = 0
        tabFlash++
        controller.sounds.play(UiSound.MOVE)
    }

    // touch: a tap focuses a game (the next tap is A on it), a drag along a row or down the rows steps the focus
    val dispatch = LocalInputDispatch.current
    fun focusAt(r: Int, i: Int) {
        val row = rows.getOrNull(r) ?: return
        if (i !in row.items.indices) return
        rowIndex = r
        indices = indices + ("${STORE_TABS[tab]}/${row.title}" to i)
        if (i >= row.items.size - 6) row.keys.forEach { catalog.more(it) }
    }
    val touch = StoreTouch(
        onTap = ::focusAt,
        onRowStep = { r, step -> if (r != focusedRow) focusAt(r, indexOf(rows[r])) else dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT) },
        onPageStep = { step -> dispatch(if (step > 0) InputAction.DOWN else InputAction.UP) },
    )

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.BACK -> {
                saveSpot()
                return@ScreenInput false
            }
            InputAction.ALT -> {
                saveSpot()
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.StoreApps)
            }
            InputAction.INFO -> {
                saveSpot()
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.StoreCurrency)
            }
            InputAction.PREV_TAB, InputAction.NEXT_TAB -> switchTab(tab + if (action == InputAction.NEXT_TAB) 1 else -1)
            InputAction.LEFT, InputAction.RIGHT -> {
                val row = rows.getOrNull(focusedRow) ?: return@ScreenInput true
                val next = indexOf(row) + if (action == InputAction.RIGHT) 1 else -1
                if (next in row.items.indices) {
                    indices = indices + ("${STORE_TABS[tab]}/${row.title}" to next)
                    controller.sounds.play(UiSound.MOVE)
                    if (next >= row.items.size - 6) row.keys.forEach { catalog.more(it) }
                }
            }
            InputAction.UP, InputAction.DOWN -> {
                val next = focusedRow + if (action == InputAction.DOWN) 1 else -1
                if (next in rows.indices) {
                    rowIndex = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> focused?.let { item ->
                saveSpot()
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.StoreGame(item.store, item.id))
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.ALT, "Store apps"), Hint(InputAction.INFO, "Currency")),
            right = if (focused != null) listOf(Hint(InputAction.CONFIRM, "Details")) else emptyList(),
        ),
    )

    val colors = Lumen.colors
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrim)) {
        StoreHero(catalog, focused, k)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to colors.scrimAt(0.85f), 0.45f to colors.scrimAt(0.35f), 0.7f to colors.scrimAt(0f)),
            ),
        )
        Box(
            Modifier.fillMaxWidth().height((170f * k).su).background(
                Brush.verticalGradient(0f to colors.scrimAt(0.6f), 0.55f to colors.scrimAt(0.3f), 1f to colors.scrimAt(0f)),
            ),
        )
        StoreTabs(tab, tabFlash, k, Modifier.align(Alignment.TopCenter).padding(top = (36f * k).su)) { if (it != tab) switchTab(it) }

        if (focused != null) {
            Rising(delayMillis = 60, fromSu = 16f * k, millis = 320) {
                StoreInfo(catalog, focused, state, k, Modifier.padding(start = (96f * k).su, top = (130f * k).su))
            }
        }

        if (rows.isNotEmpty()) {
            key(tab) {
                StoreRows(rows, focusedRow, k, touch) { row -> indexOf(row) }
            }
        } else if (state.busy || state.loadedAt == 0L) {
            LoadingCard("Loading the store…", Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun StoreTabs(tab: Int, flash: Int, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    LumenTabs(STORE_TABS, tab, modifier, flash = flash, style = Lumen.typography.label.copy(fontSize = Lumen.scale.sp(19f * k)), pills = true, onTap = onTap)
}

/** The focused game's picture: big, top right, melting into the dark (Selene's trailer mask); it follows once the focus rests. */
@Composable
private fun StoreHero(catalog: StoreCatalog, focused: StoreItem?, k: Float) {
    val scale = Lumen.scale
    // Selene's ShowHero: two pictures taking turns. Once the focus rests 160 ms the shown one fades out (300 ms, linear)
    // and the new one fades in (260 ms, cubic out) as soon as it has loaded
    val slots = remember { listOf(HeroSlot(), HeroSlot()) }
    var front by remember { mutableIntStateOf(0) }
    LaunchedEffect(focused) {
        if (focused == null) {
            slots.forEach { it.alpha.snapTo(0f) }
            return@LaunchedEffect
        }
        delay(160)
        val next = 1 - front
        val leaving = slots[front]
        front = next
        launch { leaving.alpha.animateTo(0f, tween(300, easing = LinearEasing)) }
        slots[next].url = null
        slots[next].alpha.snapTo(1f)
        slots[next].url = catalog.bigArt(focused)
    }
    val mask = dev.odinportal.lumen.home.ui.rememberTrailerMask()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .size((1500f * k).su, (844f * k).su)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    val trailerMask = mask ?: return@drawWithContent
                    drawContent()
                    drawImage(trailerMask, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), blendMode = BlendMode.DstIn)
                },
        ) {
            for (i in listOf(1 - front, front)) {
                key(i) {
                    val slot = slots[i]
                    val url = slot.url
                    if (url != null) {
                        ArtImage(
                            url,
                            Modifier.fillMaxSize().graphicsLayer { alpha = slot.alpha.value },
                            decodeWidth = scale.px(1500f * k).roundToInt(),
                            decodeHeight = scale.px(844f * k).roundToInt(),
                            fadeInMillis = 260,
                        )
                    }
                }
            }
        }
    }
}

/** One of the Store hero's two pictures. */
@Stable
private class HeroSlot {
    var url by mutableStateOf<String?>(null)
    val alpha = Animatable(0f)
}

/** The focused game: store, name, facts, price, note and a few lines about it. */
@Composable
private fun StoreInfo(catalog: StoreCatalog, item: StoreItem, state: StoreState, k: Float, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    // Selene empties the facts and the description at once on a focus move, filling them once the focus rests
    val lookup by produceState<StoreLookup?>(null, item) {
        value = null
        delay(160)
        value = StoreLookup(catalog.details(item))
    }
    val details = lookup?.details
    // Selene's ShowFocus(animate): a moved focus dips the words to 0.4 and fades them back over 180 ms; the first game
    // shown only rises in (no dip)
    val flash = remember { Animatable(1f) }
    var firstItem by remember { mutableStateOf<StoreItem?>(item) }
    LaunchedEffect(item) {
        if (item == firstItem) return@LaunchedEffect
        firstItem = null
        flash.snapTo(0.4f)
        flash.animateTo(1f, tween(180, easing = LumenEasing.CubicOut))
    }
    Column(modifier.widthIn(max = (860f * k).su).graphicsLayer { alpha = flash.value }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoreMark(item.storeName, colors.accentInk, Modifier.padding(end = (9f * k).su).size((18f * k).su))
            LText(item.storeName.uppercase(), type.microCaps.copy(fontSize = scale.sp(15f * k), fontWeight = FontWeight.SemiBold), color = colors.accentInk)
        }
        LText(item.title, type.displayLarge.copy(fontSize = scale.sp(54f * k), fontWeight = FontWeight.SemiBold), Modifier.padding(top = (6f * k).su), maxLines = 2)
        val facts = storeFacts(item, details)
        if (facts.isNotEmpty() || storeFactsRoom(item, lookup)) {
            LText(facts.ifEmpty { " " }, type.label.copy(fontSize = scale.sp(17f * k)), Modifier.padding(top = (10f * k).su), color = colors.ink60)
        }
        StorePriceLine(item, k, Modifier.padding(top = (18f * k).su), big = false)
        val shownPrice = if (item.free) "Free" else item.price.orEmpty()
        val notes = listOfNotNull(
            item.note?.takeIf { it != shownPrice },
            if (state.fromDisk && state.loadedAt > 0) "Offline: prices from ${storeAgo(state.loadedAt)} ago" else null,
        )
        if (notes.isNotEmpty()) LText(notes.joinToString("   ·   "), type.label.copy(fontSize = scale.sp(18f * k)), Modifier.padding(top = (12f * k).su), color = colors.ink70)
        val about = details?.about
        if (!about.isNullOrEmpty()) {
            val appear by animateFloatAsState(1f, tween(220), label = "storeAbout")
            LText(
                about,
                type.body.copy(fontSize = scale.sp(19f * k), lineHeight = scale.sp(28f * k)),
                Modifier.padding(top = (14f * k).su).graphicsLayer { alpha = appear },
                maxLines = 3,
                color = colors.ink82,
            )
        }
    }
}

/** A Store game's facts line: genres, release date and score, from its details once they're in, else from its list (GOG's). */
internal fun storeFacts(item: StoreItem, details: StoreDetails?): String =
    listOfNotNull(details?.genres ?: item.genres, (details?.released ?: item.released)?.let(::releaseDay), details?.score).joinToString("   ·   ")

/**
 * Whether the facts line keeps its room while the details are still being looked up ([lookup] null): only when facts are
 * sure to come (Steam's details always carry genres and a date), so the price under it doesn't drop when they arrive,
 * and a game that has none (Epic's, Xbox's) gets no empty line.
 */
internal fun storeFactsRoom(item: StoreItem, lookup: StoreLookup?): Boolean = lookup == null && item.steamAppId.let { it != null && it != "0" }

/**
 * Whether a game page keeps a line for the description: while it's being looked up (so the buttons drop less when it
 * comes), and when there is one; a game known to have none leaves no gap.
 */
internal fun storeAboutRoom(lookup: StoreLookup?): Boolean = lookup == null || !lookup.details?.about.isNullOrEmpty()

private fun storeAgo(at: Long): String {
    val minutes = (System.currentTimeMillis() - at) / 60_000
    return if (minutes >= 60) "${minutes / 60} h" else "${minutes.coerceAtLeast(1)} min"
}

/** The discount chip, the struck-out old price, the price and "In your library". */
@Composable
internal fun StorePriceLine(item: StoreItem, k: Float, modifier: Modifier, big: Boolean) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (item.discount > 0) {
            Box(
                Modifier.padding(end = (14f * k).su)
                    .background(colors.focus, RoundedCornerShape((8f * k).su))
                    .padding(start = (10f * k).su, end = (10f * k).su, top = (3f * k).su, bottom = (4f * k).su),
            ) {
                LText(if (item.free) "Free to keep" else "-${item.discount}%", type.bodyStrong.copy(fontSize = scale.sp(20f * k)), color = colors.onFocus)
            }
        }
        item.oldPrice?.let {
            LText(
                it,
                type.body.copy(fontSize = scale.sp((if (big) 22f else 21f) * k), textDecoration = TextDecoration.LineThrough),
                Modifier.padding(end = (12f * k).su),
                color = colors.inkAt(0.5f),
            )
        }
        val price = if (item.free) "Free" else item.price ?: if (big) item.note.orEmpty() else ""
        if (price.isNotEmpty()) LText(price, type.bodyStrong.copy(fontSize = scale.sp((if (big) 34f else 30f) * k)))
        if (item.owned) {
            Box(
                Modifier.padding(start = (16f * k).su)
                    .background(colors.inkAt(0.16f), RoundedCornerShape((8f * k).su))
                    .padding(start = (10f * k).su, end = (10f * k).su, top = (3f * k).su, bottom = (4f * k).su),
            ) {
                LText("In your library", type.label.copy(fontSize = scale.sp(17f * k)))
            }
        }
    }
}

/** The rows: the focused one at the top of its area, the next peeking in below, blurred and fading to dark. */
@Composable
private fun StoreRows(rows: List<StoreRow>, focusedRow: Int, k: Float, touch: StoreTouch, indexOf: (StoreRow) -> Int) {
    val scale = Lumen.scale
    val pxPerSu = scale.pxPerSu
    val last = focusedRow == rows.size - 1
    val targetShift = -focusedRow * ROW_H + if (last) PEEK else 0f
    val shift = remember { Animatable(targetShift) }
    LaunchedEffect(targetShift) { shift.animateTo(targetShift, tween(260, easing = LumenEasing.CubicOut)) }
    val lastness by animateFloatAsState(if (last) 1f else 0f, tween(260, easing = LinearEasing), label = "storeLastRow")
    val h = ROW_H + PEEK
    val fadeIn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fadeIn.animateTo(1f, tween(220, easing = LumenEasing.CubicOut)) }
    Box(
        Modifier
            .padding(top = (ROWS_TOP * k).su)
            .fillMaxWidth()
            .height((h * k).su)
            .swipeSteps(horizontal = false, stepPx = scale.px(ROW_H * k), onStep = touch.onPageStep)
            .clipToBounds()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = fadeIn.value
            }
            .drawWithContent {
                drawContent()
                val top = (ROW_H / h) + (1f - ROW_H / h) * lastness
                val mid = ((ROW_H + 30f) / h) + (1f - (ROW_H + 30f) / h) * lastness
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 1f - lastness),
                        ((PEEK - 16f) / h) to Color.Black,
                        top.coerceAtMost(0.999f) to Color.Black,
                        mid.coerceAtMost(0.9995f) to Color.Black.copy(alpha = 0x70 / 255f + (1f - 0x70 / 255f) * lastness),
                        1f to Color.Transparent,
                        endY = size.height,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        // a row above and two below, so the row peeking in slides out instead of vanishing (Selene's LoadNearby range)
        for (r in maxOf(0, focusedRow - 1)..minOf(rows.size - 1, focusedRow + 2)) {
            val row = rows[r]
            key(row.title) {
                val blur by animateFloatAsState(if (r == focusedRow) 0f else 5f, tween(240), label = "storeRowBlur")
                Column(
                    Modifier
                        .padding(start = (96f * k).su)
                        .graphicsLayer { translationY = (r * ROW_H + shift.value) * k * pxPerSu }
                        .then(if (blur > 0.1f) Modifier.blur((blur * k).dp) else Modifier),
                ) {
                    LText(row.title, Lumen.typography.bodyStrong.copy(fontSize = scale.sp(21f * k)), Modifier.padding(start = (2f * k).su, bottom = (14f * k).su))
                    StoreRowTiles(row, indexOf(row), r == focusedRow, k, onTap = { i -> touch.onTap(r, i) }, onStep = { touch.onRowStep(r, it) })
                }
            }
        }
    }
}

@Composable
private fun StoreRowTiles(row: StoreRow, index: Int, focusedRow: Boolean, k: Float, onTap: (Int) -> Unit, onStep: (Int) -> Unit) {
    val pxPerSu = Lumen.scale.pxPerSu
    val target = -maxOf(0, index - 1) * PITCH
    val shift = remember(row.title) { Animatable(target) }
    LaunchedEffect(target) { shift.animateTo(target, tween(220, easing = LumenEasing.CubicOut)) }
    Box(Modifier.height(((TILE_H + 16f) * k).su).fillMaxWidth().swipeSteps(horizontal = true, stepPx = Lumen.scale.px(PITCH * k), onStep = onStep)) {
        val from = maxOf(0, index - 3)
        val to = minOf(row.items.size, index + 6)
        for (i in from until to) {
            val item = row.items[i]
            key(item.store + ":" + item.id) {
                Box(
                    Modifier.offset(x = (i * PITCH * k).su).graphicsLayer { translationX = shift.value * k * pxPerSu }
                        .testTag("$STORE_TILE_TAG:${row.title}:$i")
                        .tapToFocus(focusedRow && i == index, onFocus = { onTap(i) }),
                ) {
                    StoreTile(item, focusedRow && i == index, k)
                }
            }
        }
    }
}

@Composable
private fun StoreTile(item: StoreItem, focused: Boolean, k: Float) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    SeleneTile(TILE_W * k, TILE_H * k, 16f * k, focused, gapSu = 5f * k, strokeSu = 3f * k, focusScale = 1.06f) {
        val url = StoreFeeds.sharp(item)
        if (url != null) ArtImage(url, Modifier.fillMaxSize(), decodePx(scale, TILE_W * k, 1.06f), decodePx(scale, TILE_H * k, 1.06f), fadeInMillis = 260)
        val label = if (item.free) "Free" else item.price ?: item.note
        if (item.discount > 0 && !item.free || !label.isNullOrEmpty()) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = (10f * k).su, bottom = (10f * k).su)
                    .background(Color(0xCC000000), RoundedCornerShape((10f * k).su))
                    .padding(start = (6f * k).su, end = (10f * k).su, top = (4f * k).su, bottom = (4f * k).su),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.discount > 0 && !item.free) {
                    Box(
                        Modifier.padding(end = (6f * k).su).background(colors.focus, RoundedCornerShape((6f * k).su))
                            .padding(start = (6f * k).su, end = (6f * k).su, top = (1f * k).su, bottom = (2f * k).su),
                    ) {
                        LText("-${item.discount}%", type.bodyStrong.copy(fontSize = scale.sp(17f * k)), color = colors.onFocus)
                    }
                }
                if (!label.isNullOrEmpty()) LText(label, type.bodyStrong.copy(fontSize = scale.sp(18f * k)), color = Color.White)
            }
        }
        if (item.owned) {
            Box(
                Modifier.align(Alignment.TopStart).padding((8f * k).su)
                    .background(Color(0xCC000000), RoundedCornerShape((8f * k).su))
                    .padding(start = (8f * k).su, end = (8f * k).su, top = (2f * k).su, bottom = (3f * k).su),
            ) {
                LText("Owned", type.microCaps.copy(fontSize = scale.sp(13f * k), fontWeight = FontWeight.SemiBold), color = Color.White)
            }
        }
    }
}

/** What a touch does on the Store's rows: [onTap] focuses a game, [onRowStep] steps along a row, [onPageStep] between rows. */
private class StoreTouch(val onTap: (Int, Int) -> Unit, val onRowStep: (Int, Int) -> Unit, val onPageStep: (Int) -> Unit)

internal const val STORE_TILE_TAG = "store:tile"

/** Finds a game in the Store's lists (the game page and its "More from" row open by store and id). */
fun findStoreItem(state: StoreState, store: String, id: String): StoreItem? =
    state.lists.values.asSequence().flatten().firstOrNull { it.store == store && it.id == id }
