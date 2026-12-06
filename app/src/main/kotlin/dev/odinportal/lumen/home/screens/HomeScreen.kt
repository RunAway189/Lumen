package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.swipeSteps
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import dev.odinportal.lumen.core.pchost.FoundHost
import dev.odinportal.lumen.core.pchost.PcHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.ui.LumenTabs
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.steamCopyKey
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.media.SongGame
import dev.odinportal.lumen.home.media.TrailerSlot
import dev.odinportal.lumen.home.media.TrailerState
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.HOME_START_LAST_USED
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.shell.GameCollection
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.GameViewCache
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.panelBlurSource
import dev.odinportal.lumen.home.ui.TopBar
import dev.odinportal.lumen.home.ui.label
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

object HomeKeys {
    const val PILL_PLAY = "pill:play"
    const val PILL_DETAILS = "pill:details"
    const val EMPTY_ACTION = "empty:action"
    const val EMPTY_SECONDARY = "empty:secondary"
    const val PILL_FAV = "pill:fav"
    const val SPOTLIGHT_NAME = "spotlight:name"
    const val PILL_ACH = "pill:achievements"

    /** The signed-in profile's avatar in the top bar (Up from the row; A opens the profile menu). */
    const val AVATAR = "home:avatar"

    /** Holds focus, unseen, while the row is replaced (a new source, filter or mode). */
    const val HOLD = "home:hold"
    val PILLS = listOf(PILL_PLAY, PILL_DETAILS, PILL_FAV, PILL_ACH)
    fun tile(id: String) = "tile:$id"
    fun cover(id: String) = "cover:$id"
    fun card(key: String) = "card:$key"
    fun shot(index: Int) = "shot:$index"

    /** A picture under a Spotlight card (Selene's CardShowcase). */
    fun pic(card: SpotlightCard, index: Int) = "pic:${card.key}:$index"
    fun tab(tab: SourceTab) = "tab:${tab.name}"
}

/** Top-bar tabs: every game (in the middle of the carousel) and one per library source. */
enum class SourceTab(val label: String, val source: GameSource?) {
    ALL("All", null),
    GAMENATIVE("GameNative", GameSource.GAMENATIVE),
    DROIDDECK("DroidDeck", GameSource.DROIDDECK),
    ANDROID("Android", GameSource.ANDROID_NATIVE),
    MOONLIGHT("Moonlight", GameSource.MOONLIGHT),
    EMULATION("Emulators", GameSource.EMULATION);

    fun matches(game: GameEntry): Boolean = source == null || game.source == source
}

/**
 * An owned Steam game shows in both GameNative's and DroidDeck's tabs; All keeps one copy: the installed one, else
 * GameNative's. Other games pass through untouched.
 */
fun oneCopyPerSteamGame(games: List<GameView>): List<GameView> {
    fun steamAppId(game: GameView): String? {
        val id = game.entry.id
        return if (id.startsWith("gamenative:STEAM:") || id.startsWith("droiddeck:STEAM:")) id.substringAfterLast(':') else null
    }
    // an installed copy first; otherwise GameNative's, which knows it isn't installed and offers Install (a DroidDeck copy
    // of unknown state used to win and showed Play, user 2026-12-05)
    fun rank(game: GameView): Int = when {
        game.entry.installState == InstallState.INSTALLED -> 0
        game.entry.source == GameSource.GAMENATIVE -> 1
        game.entry.installState == InstallState.UNKNOWN -> 2
        else -> 3
    }
    val best = games.filter { steamAppId(it) != null }.groupBy(::steamAppId).mapValues { (_, copies) -> copies.minBy(::rank).entry.id }
    return games.filter { game -> steamAppId(game)?.let { best[it] == game.entry.id } ?: true }
}

/**
 * Which of [shown] a play session belongs to: the game itself, or the copy shown for a Steam game played from its other
 * source; null for a game not shown (gone from the library, hidden, or not allowed). Activity figures counted this way
 * add up to the shown games' play time (QA 2026-12-05: "played this week" was more than "all play time").
 */
fun shownGameIdFor(shown: List<GameView>): (String) -> String? {
    val ids = shown.mapTo(HashSet()) { it.entry.id }
    val bySteamKey = shown.mapNotNull { game -> steamCopyKey(game.entry.id)?.let { it to game.entry.id } }.toMap()
    return { id -> if (id in ids) id else steamCopyKey(id)?.let(bySteamKey::get) }
}

/** [games] without any copy of a Steam game that has a hidden copy (one game, several sources). */
fun withoutHiddenCopies(games: List<GameEntry>, hidden: List<GameEntry>): List<GameEntry> {
    val hiddenSteam = hidden.mapNotNull { steamAppIdOf(it.id) }.toSet()
    if (hiddenSteam.isEmpty()) return games
    return games.filterNot { steamAppIdOf(it.id) in hiddenSteam }
}

/** All, then each source whose app is installed or that has games, in [SourceTab] order. */
fun visibleSourceTabs(games: List<GameEntry>, installed: Set<GameSource>): List<SourceTab> {
    val sources = SourceTab.entries.filter { tab -> tab.source != null && (tab.source in installed || games.any { it.source == tab.source }) }
    // All sits in the middle of the carousel, with sources on both sides of it
    return sources.toMutableList().apply { add(sources.size / 2, SourceTab.ALL) }
}

/** Spotlight keeps recency with favourites first; Library (Selene's Collection) is alphabetical. */
/** One entry of the L2 / R2 strip: a built-in filter ([HomeFilter]) or one of the player's collections ([CollectionFilter]). */
sealed interface RowFilter {
    /** Kept across recompositions and trips away (rememberSaveable), and the row's identity. */
    val key: String
    val label: String
    fun matches(game: GameView): Boolean

    /** The row's order given the view's; the view's by default. */
    fun order(games: List<GameView>): List<GameView> = games
}

/** One of the player's collections as a filter: its games (any it holds that are in the library), in the view's order. */
class CollectionFilter(val collection: GameCollection) : RowFilter {
    override val key: String get() = KEY_PREFIX + collection.id
    override val label: String get() = collection.name
    override fun matches(game: GameView): Boolean = collection.holds(game.entry.id)

    // the same collection is the same row, whatever it holds now (adding a game mustn't restart the row)
    override fun equals(other: Any?): Boolean = other is CollectionFilter && other.collection.id == collection.id
    override fun hashCode(): Int = collection.id.hashCode()

    companion object {
        const val KEY_PREFIX = "collection:"
    }
}

/** The strip: the built-in filters, then the player's collections in the order they were made (empty ones too). */
fun homeFilters(collections: List<GameCollection>): List<RowFilter> = HomeFilter.entries + collections.map(::CollectionFilter)

/** Selene's home-row filters (`BuiltInFilters`), on L2 / R2. All games sits in the middle of the strip, centred on screen. */
enum class HomeFilter(override val label: String) : RowFilter {
    INSTALLED("Installed"),
    RECENT("Recently played"),
    ALL("All games"),
    FAVOURITES("Favourites"),
    UNPLAYED("Not played yet");

    override val key: String get() = name

    override fun matches(game: GameView): Boolean = when (this) {
        ALL -> true
        INSTALLED -> game.entry.installState == dev.odinportal.lumen.core.library.InstallState.INSTALLED
        RECENT -> game.entry.lastPlayedAtMillis != null
        FAVOURITES -> game.entry.isFavourite
        UNPLAYED -> game.entry.lastPlayedAtMillis == null && game.entry.totalPlayMillis == 0L
    }

    /** Recently played reads newest first whatever the view; the others keep the view's order. */
    override fun order(games: List<GameView>): List<GameView> =
        if (this == RECENT) games.sortedByDescending { it.entry.lastPlayedAtMillis ?: 0L } else games
}

/** The source tab the home starts on: [choice] (Settings > Start-up > Opens on), or [last] for Last used. */
internal fun startTabName(choice: String, last: String): String {
    val name = if (choice == HOME_START_LAST_USED) last else choice
    return SourceTab.entries.firstOrNull { it.name == name }?.name ?: SourceTab.ALL.name
}

/** The filter the home's row starts with (Settings > Start-up > Starting filter); All games for anything unknown. */
internal fun startFilterKey(choice: String): String = (HomeFilter.entries.firstOrNull { it.name == choice } ?: HomeFilter.ALL).key

fun homeOrder(
    games: List<GameView>,
    mode: HomeMode,
    order: SpotlightOrder = SpotlightOrder.LAST_PLAYED,
    collectionOrder: CollectionOrder = CollectionOrder.NAME,
    /** Games the player moved (Selene's pinned games): first, in Spotlight's last-played order only. */
    pins: List<String> = emptyList(),
): List<GameView> = when (mode) {
    HomeMode.SPOTLIGHT -> {
        val sorted = when (order) {
            // the time Details shows (a Steam game's copies share it), never played last; ties keep the library's order.
            // The library's own order is by each copy's time, so a Steam game played from its other source came late.
            SpotlightOrder.LAST_PLAYED -> games.sortedByDescending { it.entry.lastPlayedAtMillis ?: Long.MIN_VALUE }
            SpotlightOrder.NAME -> games.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            SpotlightOrder.MOST_PLAYED -> games.sortedByDescending { it.entry.totalPlayMillis }
        }
        val (favourites, rest) = sorted.partition { it.entry.isFavourite }
        if (order == SpotlightOrder.LAST_PLAYED) pinnedFirst(favourites + rest, pins) { it.id } else favourites + rest
    }
    HomeMode.LIBRARY -> collectionSorted(games, collectionOrder)
}

/** The Collection in [order]; ties (and games never played, or from before Lumen kept the time) go by name. */
fun collectionSorted(games: List<GameView>, order: CollectionOrder): List<GameView> {
    val byName = compareBy<GameView, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id }
    return when (order) {
        CollectionOrder.NAME -> games.sortedWith(byName)
        CollectionOrder.LAST_PLAYED -> games.sortedWith(compareByDescending<GameView> { it.entry.lastPlayedAtMillis ?: Long.MIN_VALUE }.then(byName))
        CollectionOrder.MOST_PLAYED -> games.sortedWith(compareByDescending<GameView> { it.entry.totalPlayMillis }.then(byName))
        CollectionOrder.RECENTLY_ADDED -> games.sortedWith(compareByDescending<GameView> { it.entry.addedAtMillis }.then(byName))
    }
}

/** Keeps the focused item [marginPx] clear of the list's edges. */
@OptIn(ExperimentalFoundationApi::class)
class MarginBringIntoViewSpec(
    private val marginPx: Float,
    private val animationSpec: AnimationSpec<Float>,
) : BringIntoViewSpec {
    @Deprecated("Kept for the scroll animation of focus moves")
    override val scrollAnimationSpec: AnimationSpec<Float> get() = animationSpec

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < marginPx -> offset - marginPx
        offset + size > containerSize - marginPx -> offset + size - (containerSize - marginPx)
        else -> 0f
    }
}

@Composable
fun HomeScreen(controller: ShellController, entry: BackStackEntry) {
    val deps = controller.deps
    val menu = remember(controller) { ControlCenter(controller) }
    val profileMenu = remember(controller) { ProfileMenu(controller) }
    val homePresses = controller.homePresses
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            menu.close()
            profileMenu.close()
        }
    }
    val allGames by deps.library.games.collectAsStateWithLifecycle()
    // a kids' profile sees only the games it is allowed
    val kids = controller.profiles.activeKids
    val library = androidx.compose.runtime.remember(allGames, kids) { dev.odinportal.lumen.home.shell.KidsRules.visible(allGames, kids) }
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val mode by deps.preferences.homeMode.collectAsStateWithLifecycle()
    val gameNativeFolder by deps.libraryActions.gameNativeFolder.collectAsStateWithLifecycle()
    val droidDeckFolder by deps.libraryActions.droidDeckFolder.collectAsStateWithLifecycle()
    val romsFolder by deps.libraryActions.romsFolder.collectAsStateWithLifecycle()
    // an ES-DE ROMs folder on storage, offered when the ROMs have no folder yet
    val romsFound by produceState<String?>(null, romsFolder) { value = if (romsFolder == null) deps.libraryActions.suggestedRomsFolder() else null }
    val steamAccount by deps.steam.state.collectAsStateWithLifecycle()
    val downloads by deps.mediaStorage.downloads.collectAsStateWithLifecycle()
    var installed by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    OnResume { installed = deps.sourceApps.installedSources() }

    // a fresh install starts with downloads allowed (no question); only an older install that never answered is asked
    val askForMedia = downloads?.consent == MediaConsent.UNASKED && library.isNotEmpty()
    LaunchedEffect(askForMedia) {
        if (askForMedia) controller.askMediaDownloads(unasked = true)
    }

    val viewCache = remember { GameViewCache() }
    // a hidden Steam game is hidden in every source: its other copy (GameNative's or DroidDeck's) used to take its place
    // in All (device check 2026-12-05)
    val hidden by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val visibleLibrary = remember(library, hidden) { withoutHiddenCopies(library, hidden) }
    val views = remember(visibleLibrary, metadata) { viewCache.build(visibleLibrary, metadata) }
    val tabs = remember(library, installed) { visibleSourceTabs(library, installed) }
    // Settings > Start-up > Opens on: the chosen source, or the last one (a source not shown falls back to All)
    var tabName by rememberSaveable { mutableStateOf(startTabName(deps.preferences.homeStartTab.value, deps.preferences.lastHomeTab.value)) }
    val tab = tabs.firstOrNull { it.name == tabName } ?: SourceTab.ALL
    val collections by controller.collections.all.collectAsStateWithLifecycle()
    val filters = remember(collections) { homeFilters(collections) }
    // Settings > Start-up > Starting filter
    var filterKey by rememberSaveable { mutableStateOf(startFilterKey(deps.preferences.homeStartFilter.value)) }
    // a collection removed while it was the filter: All games
    val filter = filters.firstOrNull { it.key == filterKey } ?: HomeFilter.ALL
    val filterIndex = filters.indexOf(filter)

    /** The filter's place now (quick L2 / R2 presses come before the recomposition that would update [filterIndex]). */
    fun currentFilterIndex(): Int = filters.indexOfFirst { it.key == filterKey }.coerceAtLeast(0)
    var filterFlash by remember { mutableIntStateOf(0) }
    // the side the last filter change went to (Selene's PlayFilterSwitch slides the new row in from it)
    var filterStep by remember { mutableIntStateOf(0) }
    val inTabCount = remember(views, tab) { views.count { tab.matches(it.entry) } }
    val spotlightOrder by deps.preferences.spotlightOrder.collectAsStateWithLifecycle()
    val collectionOrder by deps.preferences.collectionOrder.collectAsStateWithLifecycle()
    val gamePins by deps.preferences.gamePins.collectAsStateWithLifecycle()
    val cardOrder by deps.preferences.cardOrder.collectAsStateWithLifecycle()
    // a card or game being moved along Spotlight's row (Selene's Move): the row shows its order until A drops it or B
    // puts it back. Not saveable: leaving the home mid-move leaves everything where it was.
    var rowMove by remember { mutableStateOf<RowMove?>(null) }
    // a dropped move's order, kept until the saved order comes back from the preferences (a frame or two later), so the row
    // never shows the old order in between
    var droppedMove by remember { mutableStateOf<RowMove?>(null) }
    LaunchedEffect(gamePins, cardOrder) { droppedMove = null }
    // (collections too: a collection's filter stays the same row whatever it holds, but its games change)
    val rowGames = remember(views, tab, mode, filter, collections, spotlightOrder, collectionOrder, gamePins) {
        val inTab = views.filter { tab.matches(it.entry) && filter.matches(it) }
        filter.order(homeOrder(if (tab == SourceTab.ALL) oneCopyPerSteamGame(inTab) else inTab, mode, spotlightOrder, collectionOrder, gamePins))
    }
    val arranging = rowMove ?: droppedMove
    val games = remember(rowGames, arranging) { arranging?.takeIf { !it.isCard }?.arrange(rowGames) { it.id } ?: rowGames }
    // the Spotlight cards' figures are for the whole library as All shows it, whatever the filter
    val everyGame = remember(views) { oneCopyPerSteamGame(views) }

    // Selene's section cards lead Spotlight's row in All, whatever the filter (`HomeNav.cs` PassesRowFilter lets them through),
    // those Settings > Spotlight leave on.
    val uiSettings by deps.uiSettings.collectAsStateWithLifecycle()
    // in the order the player moved them to (Selene's card Move)
    val shownCards = if (mode == HomeMode.SPOTLIGHT && tab == SourceTab.ALL && games.isNotEmpty()) {
        orderedCards(
            SpotlightCard.entries.filter {
                (it != SpotlightCard.STORE || (controller.deps.store != null && kids == null)) &&
                    (it != SpotlightCard.NEWS || (controller.deps.news != null && kids == null)) && it.shownBy(uiSettings.spotlight)
            },
            cardOrder,
        )
    } else {
        emptyList()
    }
    val spotlightCards = arranging?.takeIf { it.isCard }?.arrange(shownCards) { it.key } ?: shownCards
    val focus = rememberScreenFocus(entry)
    val focusManager = LocalFocusManager.current
    val selection = rememberSaveable { mutableStateOf<String?>(null) }
    val focusedTileIndex = remember { mutableIntStateOf(-1) }
    var libraryLoaded by rememberSaveable { mutableStateOf(false) }
    var userNavigated by rememberSaveable { mutableStateOf(false) }
    var contentFocusRequest by remember { mutableIntStateOf(0) }
    // the row starts again on the selected game (L1 / R1's source and L2 / R2's filter select the first; a game picked in search)
    var rowStart by remember { mutableIntStateOf(0) }
    // moves made before a new row's first game has focus, played from it once it has
    val heldMoves = remember { ArrayList<InputAction>() }
    var contentFocusPending by remember { mutableStateOf(false) }
    // the signed-in profile (none until profiles are set up): their avatar in the top bar, and the row's place Up left
    val signedIn = controller.profiles.active
    var avatarFrom by rememberSaveable { mutableStateOf<String?>(null) }

    val steamSignedIn = steamAccount is SteamAccountState.SignedIn
    val pcState by deps.pcHosts.state.collectAsStateWithLifecycle()
    val pcFound by deps.pcHosts.found.collectAsStateWithLifecycle()
    // the empty Moonlight tab with no PC set up searches the network for one while it is the screen shown
    val searchForPcs = tab == SourceTab.MOONLIGHT && inTabCount == 0 && pcState.loaded && pcState.host == null && controller.navigator.current == entry
    androidx.compose.runtime.DisposableEffect(searchForPcs) {
        if (searchForPcs) deps.pcHosts.startDiscovery()
        onDispose { if (searchForPcs) deps.pcHosts.stopDiscovery() }
    }
    val emptyAction = if (games.isEmpty() && inTabCount > 0 && filter != HomeFilter.ALL) {
        filterEmptyAction(filter)
    } else {
        emptySourceAction(tab, controller, installed, SourceFolders(gameNativeFolder, droidDeckFolder, romsFolder, romsFound), steamSignedIn, pcState, pcFound)
    }

    fun selectedGame(): GameView? = games.firstOrNull { it.id == selection.value } ?: games.firstOrNull()

    val songGame = selectedGame()?.let { SongGame(it.id, it.title) }
    LaunchedEffect(songGame) { controller.music.select(songGame) }

    fun contentKey(game: GameView): String = if (mode == HomeMode.SPOTLIGHT) HomeKeys.tile(game.id) else HomeKeys.cover(game.id)

    fun contentCandidates(): List<String> =
        listOfNotNull(selectedGame()?.let(::contentKey)) + games.take(3).map(::contentKey) +
            listOfNotNull(HomeKeys.EMPTY_ACTION.takeIf { emptyAction != null })

    fun topCandidates(): List<String> = listOf(HomeKeys.tab(tab))

    val hasGames = games.isNotEmpty()
    // read here, not in the effect: an older run resuming in the frame before the recomposition that restarts it must not
    // take a newer request with the old row's candidates
    val focusRequest = contentFocusRequest
    LaunchedEffect(focus, hasGames, mode, tab, focusRequest) {
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequest > 0 && contentFocusPending) {
            // the row scrolls to the game first: give it the frames it takes to compose it
            var landed = focus.focusFirst(contentCandidates())
            var frames = 0
            while (!landed && hasGames && frames++ < CONTENT_FOCUS_FRAMES) {
                withFrameNanos { }
                landed = focus.focusFirst(contentCandidates())
            }
            contentFocusPending = false
            if (!landed) focus.focusFirst(contentCandidates() + topCandidates())
            withFrameNanos { }
            val moves = heldMoves.toList()
            heldMoves.clear()
            // only into the row they were meant for (not a menu, dialog or screen opened since)
            moves.forEach { if (!menu.open && controller.dialog == null && controller.navigator.current === entry) controller.onAction(it, isRepeat = false) }
            return@LaunchedEffect
        }
        // back on a card's picture: its card first (the pictures show only while the card or one of them has focus), then it
        val savedPicture = entry.focusKey?.takeIf { !focus.hasFocus }
        val pictureCard = SpotlightCard.ofPictureKey(savedPicture)
        if (savedPicture != null && pictureCard != null && focus.focus(HomeKeys.card(pictureCard.key))) {
            repeat(CONTENT_FOCUS_FRAMES) {
                withFrameNanos { }
                if (focus.focus(savedPicture)) return@LaunchedEffect
            }
            return@LaunchedEffect
        }
        if (hasGames && !libraryLoaded) {
            // Spotlight opens on the first game (or the saved/selected one); there is no Collection card any more (user, 2026-12-05)
            libraryLoaded = true
            if (!userNavigated && focus.focusFirst(contentCandidates())) return@LaunchedEffect
        }
        // the saved game or the selected one; if neither is drawn (the row was left scrolled elsewhere, e.g. after a game
        // was hidden), the row is brought back to the selected game before focus goes anywhere else (user, 2026-12-05)
        if (!focus.ensureFocus(contentCandidates())) {
            if (hasGames) {
                // as focusNewRow (declared below): the row scrolls to the selected game and focus waits for it
                rowStart++
                focus.focus(HomeKeys.HOLD)
                entry.focusKey = null
                contentFocusPending = true
                contentFocusRequest++
            } else {
                focus.focusFirst(topCandidates())
            }
        }
    }

    /**
     * Focus waits on [HomeKeys.HOLD] while the row is replaced, then lands on the new row's selected game once the row
     * has composed it. A focused tile removed from under it would otherwise hand focus to whatever Android finds nearest
     * (a game of the old row, or the source carousel hidden under the filter strip).
     */
    fun focusNewRow(fallbackKey: String? = null) {
        focus.focus(HomeKeys.HOLD)
        entry.focusKey = fallbackKey
        contentFocusPending = true
        contentFocusRequest++
    }

    /**
     * Focus on the row's selected game, or the row scrolled back to it first when it isn't drawn: never the sources hidden
     * under the filter strip while there are games (focus stranded there left the D-pad dead). [move] is replayed from the
     * game once it has focus.
     */
    fun bringRowToFocus(move: InputAction? = null): Boolean {
        if (focus.focusFirst(contentCandidates())) {
            move?.let { controller.onAction(it, isRepeat = false) }
            return true
        }
        if (!hasGames) return focus.focusFirst(topCandidates())
        rowStart++
        focusNewRow()
        move?.let { heldMoves += it }
        return true
    }

    // A new sort (the menu's Sort): the focused game moves along the row; the row scrolls to its new place and it keeps the
    // focus. Left behind off screen, the row stayed put with nothing focused (QA 2026-12-05).
    val rowOrder = collectionOrder to spotlightOrder
    var sortedOrder by remember { mutableStateOf(rowOrder) }
    LaunchedEffect(rowOrder) {
        if (rowOrder == sortedOrder) return@LaunchedEffect
        sortedOrder = rowOrder
        val game = selectedGame() ?: return@LaunchedEffect
        val key = focus.focusedKey
        if (key != null && !key.startsWith("cover:") && !key.startsWith("tile:")) return@LaunchedEffect
        rowStart++
        focusNewRow(contentKey(game))
    }

    // A game picked in search: shown in the row, in All with no filter if this tab or filter hides it.
    val wanted = controller.gameToShow
    LaunchedEffect(wanted, games) {
        val id = wanted ?: return@LaunchedEffect
        val game = games.firstOrNull { it.id == id }
        if (game == null) {
            if (tab != SourceTab.ALL || filter != HomeFilter.ALL) {
                tabName = SourceTab.ALL.name
                filterKey = HomeFilter.ALL.key
            } else {
                controller.gameShown()
            }
            return@LaunchedEffect
        }
        // the row scrolls to it (it may be far along, not composed yet) and focus lands on it
        selection.value = game.id
        focusedTileIndex.intValue = -1
        rowStart++
        focusNewRow(contentKey(game))
        controller.gameShown()
    }

    fun switchTab(target: SourceTab, keepTopFocus: Boolean) {
        if (target == tab) return
        controller.sounds.play(UiSound.MOVE)
        tabName = target.name
        deps.preferences.setLastHomeTab(target.name)
        selection.value = null
        focusedTileIndex.intValue = -1
        rowStart++
        if (keepTopFocus) {
            focus.focus(HomeKeys.tab(target))
        } else {
            focusNewRow()
        }
    }

    fun stepTab(step: Int, keepTopFocus: Boolean) {
        val index = tabs.indexOf(tab).coerceAtLeast(0)
        switchTab(tabs[Math.floorMod(index + step, tabs.size)], keepTopFocus)
    }

    fun switchMode() {
        val next = if (mode == HomeMode.SPOTLIGHT) HomeMode.LIBRARY else HomeMode.SPOTLIGHT
        val selected = selectedGame()
        val onTop = focus.focusedKey?.startsWith("tab:") == true
        focusedTileIndex.intValue = -1
        if (!onTop) focusNewRow(selected?.let { if (next == HomeMode.SPOTLIGHT) HomeKeys.tile(it.id) else HomeKeys.cover(it.id) })
        controller.setHomeMode(next)
    }

    /** L2 / R2 (or a tap on the filter strip): [target]'s row, gliding in from the side of [step]. */
    fun changeFilter(target: RowFilter, step: Int) {
        filterKey = target.key
        filterFlash++
        filterStep = step
        selection.value = null
        focusedTileIndex.intValue = -1
        rowStart++
        // the new row keeps the focus (it went up to the sources, where Left / Right then changed them)
        focusNewRow()
        controller.sounds.play(UiSound.MOVE)
    }

    /** Up from the row: the avatar in the top bar (when someone is signed in); Down or B comes back to [from]. */
    fun toAvatar(from: String): Boolean {
        if (signedIn == null) return true
        avatarFrom = from
        focus.focus(HomeKeys.AVATAR)
        return true
    }

    /** [key]'s place in the row as it is without a move (cards first, then games); -1 when it isn't in the row. */
    fun restingIndexOf(key: String?): Int {
        val card = shownCards.indexOfFirst { HomeKeys.card(it.key) == key }
        if (card >= 0) return card
        val game = rowGames.indexOfFirst { HomeKeys.tile(it.id) == key }
        return if (game >= 0) shownCards.size + game else -1
    }

    /** Selene's Move: [move]'s card or game is picked up (it lowers a little); Left / Right carry it, A drops it, B puts it back. */
    fun startMove(move: RowMove) {
        droppedMove = null
        rowMove = move
        controller.sounds.play(UiSound.MOVE)
    }

    fun stepMove(step: Int) {
        val next = rowMove?.step(step) ?: return
        rowMove = next
        // the focused item didn't change, only its place: the row glides to keep it in the anchor slot
        focusedTileIndex.intValue = if (next.isCard) next.index else shownCards.size + next.index
        controller.sounds.play(UiSound.MOVE)
    }

    /** A drop keeps the new order (saved as Selene does: the cards' order, or the games pinned up to the move); else as it was. */
    fun endMove(drop: Boolean) {
        val move = rowMove ?: return
        rowMove = null
        if (drop && move.order != move.startOrder) {
            if (move.isCard) {
                val saved = savedCardOrder(move.order, cardOrderNow(deps))
                if (saved != cardOrderNow(deps)) droppedMove = move
                deps.preferences.setCardOrder(saved)
            } else {
                val saved = movedPins(move, gamePinsNow(deps))
                if (saved != gamePinsNow(deps)) droppedMove = move
                deps.preferences.setGamePins(saved)
            }
        } else {
            restingIndexOf(focus.focusedKey).takeIf { it >= 0 }?.let { focusedTileIndex.intValue = it }
        }
        controller.sounds.play(if (drop) UiSound.CONFIRM else UiSound.BACK)
    }

    // the moving item lost the focus (a tap elsewhere) or Home was pressed: the move is called off
    LaunchedEffect(rowMove != null) {
        if (rowMove == null) return@LaunchedEffect
        snapshotFlow { focus.focusedKey }.collect { key -> if (rowMove != null && key != rowMove?.focusKey) endMove(drop = false) }
    }
    LaunchedEffect(homePresses) { if (homePresses > 0) endMove(drop = false) }

    // Game options > Move: Spotlight's All row with no filter, the game focused, then picked up
    val toMove = controller.gameToMove
    LaunchedEffect(toMove, rowGames, mode) {
        val id = toMove ?: return@LaunchedEffect
        if (mode != HomeMode.SPOTLIGHT) return@LaunchedEffect
        if (tab != SourceTab.ALL || filter != HomeFilter.ALL) {
            tabName = SourceTab.ALL.name
            filterKey = HomeFilter.ALL.key
            return@LaunchedEffect
        }
        if (rowGames.none { it.id == id }) return@LaunchedEffect controller.gameMoveTaken()
        selection.value = id
        if (focus.focusedKey != HomeKeys.tile(id)) {
            focusedTileIndex.intValue = -1
            rowStart++
            focusNewRow(HomeKeys.tile(id))
            val landed = withTimeoutOrNull(MOVE_FOCUS_WAIT_MILLIS) { snapshotFlow { focus.focusedKey }.first { it == HomeKeys.tile(id) } }
            if (landed == null) return@LaunchedEffect controller.gameMoveTaken()
        }
        controller.gameMoveTaken()
        RowMove.game(id, rowGames.map { it.id })?.let(::startMove)
    }

    /** A drag along the row (touch): Left / Right from the row's game, taking the focus back to the row first. */
    fun rowStep(step: Int) {
        val move = if (step > 0) InputAction.RIGHT else InputAction.LEFT
        val key = focus.focusedKey
        if (key != null && (key.startsWith("tile:") || key.startsWith("cover:") || key.startsWith("card:"))) {
            controller.onAction(move, isRepeat = false)
        } else {
            bringRowToFocus(move)
        }
    }

    /** A drag across the top bar (touch): the next or previous filter, as R2 / L2. */
    fun filterStep(step: Int) = controller.onAction(if (step > 0) InputAction.NEXT_FILTER else InputAction.PREV_FILTER, isRepeat = false)

    ScreenInput(controller, entry) { action, isRepeat ->
        if (menu.open) return@ScreenInput menu.handle(action)
        if (profileMenu.open) return@ScreenInput profileMenu.handle(action)
        userNavigated = true
        // moving a card or game: only Left / Right, the drop and the cancel mean anything (Selene: no filters, no menu)
        if (rowMove != null) {
            when (action) {
                InputAction.LEFT, InputAction.RIGHT -> stepMove(if (action == InputAction.RIGHT) 1 else -1)
                InputAction.CONFIRM, InputAction.ALT -> if (!isRepeat) endMove(drop = true)
                InputAction.BACK -> if (!isRepeat) endMove(drop = false)
                else -> Unit
            }
            return@ScreenInput true
        }
        if (contentFocusPending && action.isMove) {
            heldMoves += action
            return@ScreenInput true
        }
        val key = focus.focusedKey
        when {
            action == InputAction.MENU -> { menu.show(); true }
            action == InputAction.SETTINGS -> { controller.navigate(Destination.Settings); true }
            action == InputAction.OPTIONS -> { if (!isRepeat) switchMode(); true }
            action == InputAction.SEARCH -> { controller.navigate(Destination.Search); true }
            action == InputAction.PREV_FILTER || action == InputAction.NEXT_FILTER -> {
                val step = if (action == InputAction.NEXT_FILTER) 1 else -1
                changeFilter(filters[Math.floorMod(currentFilterIndex() + step, filters.size)], step)
                true
            }
            action == InputAction.PREV_TAB || action == InputAction.NEXT_TAB -> {
                if (!isRepeat) {
                    stepTab(if (action == InputAction.NEXT_TAB) 1 else -1, keepTopFocus = key?.startsWith("tab:") == true)
                }
                true
            }
            key == null -> if (action.isMove || action == InputAction.CONFIRM) bringRowToFocus() else false
            key == HomeKeys.HOLD -> bringRowToFocus()
            key == HomeKeys.AVATAR -> when (action) {
                InputAction.CONFIRM -> { profileMenu.show(); true }
                // back down to the game (or card) Up left, else the row's selected game
                InputAction.DOWN, InputAction.BACK -> {
                    val from = avatarFrom
                    if (from == null || !focus.focus(from)) bringRowToFocus()
                    true
                }
                else -> action.isMove
            }
            key.startsWith("tab:") -> when (action) {
                // sources change with L1 / R1 only, filters with L2 / R2 only: any direction or A takes the focus back down
                // to the row, so it is never stuck up here. Up goes to the avatar, as from a game: an empty filter with
                // nothing to press leaves the focus here, unseen (QA 2026-12-05)
                InputAction.LEFT, InputAction.RIGHT, InputAction.DOWN, InputAction.CONFIRM, InputAction.BACK -> bringRowToFocus()
                InputAction.UP -> toAvatar(key)
                else -> action.isMove
            }
            key == HomeKeys.EMPTY_ACTION || key == HomeKeys.EMPTY_SECONDARY -> when (action) {
                InputAction.UP -> toAvatar(key)
                InputAction.RIGHT -> { if (key == HomeKeys.EMPTY_ACTION) focus.focus(HomeKeys.EMPTY_SECONDARY); true }
                InputAction.LEFT -> { focus.focus(HomeKeys.EMPTY_ACTION); true }
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.BACK -> true
                else -> action.isMove
            }
            key.startsWith("card:") -> {
                val at = spotlightCards.indexOfFirst { HomeKeys.card(it.key) == key }
                when (action) {
                    InputAction.LEFT -> spotlightCards.getOrNull(at - 1)?.let { focus.focus(HomeKeys.card(it.key)) }
                    InputAction.RIGHT -> {
                        val next = spotlightCards.getOrNull(at + 1)
                        if (next != null) focus.focus(HomeKeys.card(next.key)) else games.firstOrNull()?.let { focus.focus(HomeKeys.tile(it.id)) }
                    }
                    InputAction.CONFIRM -> focus.activateFocused()
                    // Selene: Y on a card is Move
                    InputAction.ALT -> if (!isRepeat) {
                        spotlightCards.getOrNull(at)?.let { RowMove.card(it.key, spotlightCards.map(SpotlightCard::key)) }?.let(::startMove)
                    }
                    InputAction.UP -> toAvatar(key)
                    // Selene's CardShowcase: Down goes into the card's pictures
                    InputAction.DOWN -> spotlightCards.getOrNull(at)?.let { focus.focus(HomeKeys.pic(it, 0)) }
                    else -> Unit
                }
                true
            }
            key.startsWith("pic:") -> {
                val card = SpotlightCard.ofPictureKey(key)
                val index = key.substringAfterLast(':').toIntOrNull() ?: 0
                when (action) {
                    InputAction.LEFT, InputAction.RIGHT -> {
                        val next = index + if (action == InputAction.RIGHT) 1 else -1
                        if (card != null && next >= 0) focus.focus(HomeKeys.pic(card, next))
                        true
                    }
                    InputAction.UP, InputAction.BACK -> {
                        card?.let { focus.focus(HomeKeys.card(it.key)) }
                        true
                    }
                    InputAction.DOWN -> true
                    InputAction.CONFIRM -> focus.activateFocused()
                    else -> false
                }
            }
            key.startsWith("tile:") -> handleRowAction(
                action,
                key,
                games,
                HomeKeys::tile,
                focus,
                focusManager,
                controller,
                beforeFirst = spotlightCards.lastOrNull()?.let { card -> { focus.focus(HomeKeys.card(card.key)) } },
            ) {
                when (action) {
                    // the sources on top change with L1 / R1 only; Up goes to the profile's avatar (or stays)
                    InputAction.UP -> toAvatar(key)
                    InputAction.DOWN -> focus.focus(HomeKeys.PILL_PLAY)
                    InputAction.BACK -> true
                    else -> false
                }
            }
            key.startsWith("cover:") -> handleRowAction(action, key, games, HomeKeys::cover, focus, focusManager, controller) {
                when (action) {
                    // the sources on top change with L1 / R1 only; Up goes to the profile's avatar (or stays)
                    InputAction.UP -> toAvatar(key)
                    InputAction.DOWN, InputAction.BACK -> true
                    else -> false
                }
            }
            key.startsWith("pill:") -> when (action) {
                InputAction.LEFT, InputAction.RIGHT -> {
                    val index = HomeKeys.PILLS.indexOf(key) + if (action == InputAction.RIGHT) 1 else -1
                    HomeKeys.PILLS.getOrNull(index)?.let(focus::focus)
                    true
                }
                InputAction.UP, InputAction.BACK -> focus.focusFirst(contentCandidates())
                InputAction.DOWN -> { focus.focus(HomeKeys.shot(0)); true }
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.INFO -> { selectedGame()?.let { controller.navigate(Destination.Details(it.id)) }; true }
                else -> action.isMove
            }
            key.startsWith("shot:") -> when (action) {
                InputAction.LEFT, InputAction.RIGHT -> {
                    val index = key.removePrefix("shot:").toInt() + if (action == InputAction.RIGHT) 1 else -1
                    if (index >= 0) focus.focus(HomeKeys.shot(index))
                    true
                }
                InputAction.UP, InputAction.BACK -> focus.focusFirst(contentCandidates())
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.INFO -> { selectedGame()?.let { controller.navigate(Destination.Details(it.id)) }; true }
                else -> action.isMove
            }
            else -> false
        }
    }

    HomeHints(controller, entry, focus, mode, hasGames, emptyAction, menu, profileMenu, library, moving = rowMove != null)

    Box(Modifier.fillMaxSize()) {
        val motion = Lumen.motion
        // Selene's live crossfade between Spotlight and Collection (SeleneShell.cs:271-297): the view being left stays live
        // and fades out over 200 ms while the new one fades in, never a cut to the bare background
        val modeAlpha = remember { mutableStateMapOf(mode to Animatable(1f)) }
        var shownMode by remember { mutableStateOf(mode) }
        var leavingMode by remember { mutableStateOf<HomeMode?>(null) }
        LaunchedEffect(mode) {
            if (shownMode == mode) return@LaunchedEffect
            val leaving = shownMode
            shownMode = mode
            leavingMode = leaving
            val incoming = modeAlpha.getOrPut(mode) { Animatable(0f) }
            val outgoing = modeAlpha.getOrPut(leaving) { Animatable(1f) }
            incoming.snapTo(0f)
            coroutineScope {
                launch { outgoing.animateTo(0f, motion.fade(MODE_FADE_OUT_MILLIS)) }
                incoming.animateTo(1f, motion.fade(motion.exit))
            }
            leavingMode = null
        }
        // the views are what the profile menu and the control center frost over
        Box(Modifier.fillMaxSize().panelBlurSource(dev.odinportal.lumen.home.ui.PANEL_SOURCE_SCREEN)) {
            // each view keeps its own composition (key), so the one being left fades out as it was, not rebuilt
            for (m in HomeMode.entries) {
                if (m != mode && m != leavingMode) continue
                key(m) {
                    val alpha = modeAlpha[m]
                    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha?.value ?: 1f }) {
                        when (m) {
                            HomeMode.SPOTLIGHT -> SpotlightContent(controller, games, focus, selection, focusedTileIndex, spotlightCards, cardGames = everyGame, rowKey = filter.key, rowStep = filterStep, rowStart = rowStart, onRowStep = ::rowStep, movingKey = rowMove?.focusKey, onDrop = { endMove(drop = true) }) { card ->
                                when (card) {
                                    SpotlightCard.CAPTURES -> controller.navigate(Destination.Captures)
                                    SpotlightCard.ACTIVITY -> controller.navigate(Destination.Activity)
                                    SpotlightCard.SURPRISE -> controller.navigate(Destination.Surprise)
                                    // Selene: the first time, the currency is asked before the Store opens
                                    SpotlightCard.STORE -> {
                                        val store = controller.deps.store
                                        controller.navigate(if (store != null && store.chosenCountry == null) Destination.StoreCurrency else Destination.Store)
                                    }
                                    SpotlightCard.NEWS -> controller.navigate(Destination.News)
                                }
                            }
                            HomeMode.LIBRARY -> LibraryContent(controller, games, focus, selection, rowKey = filter.key, rowStart = rowStart, onRowStep = ::rowStep)
                        }
                    }
                }
            }
            if (!hasGames) {
                EmptySourceHero(
                    tab,
                    emptyAction,
                    focus,
                    tab.source?.takeIf { it in installed }?.let(deps.sourceApps::packageName),
                    Modifier
                        .fillMaxSize()
                        .padding(
                            start = LumenSpacing.CONTENT_LEFT.su,
                            end = LumenSpacing.CONTENT_LEFT.su,
                            top = LumenSpacing.TOP_BAR_HEIGHT.su,
                            bottom = LumenSpacing.HINT_BAR_HEIGHT.su,
                        ),
                )
            }
        }
        Box(Modifier.lumenFocusable(focus, HomeKeys.HOLD))
        TopBar(
            // touch: a swipe across the top bar is L2 / R2 (one filter a swipe); the clock and battery do nothing
            modifier = Modifier.testTag(HOME_TOP_BAR_TAG).swipeSteps(horizontal = true, stepPx = Lumen.scale.px(FILTER_SWIPE_SU), fling = false, onStep = ::filterStep),
            beforeClock = { signedIn?.let { TopBarAvatar(it, focus, profileMenu) } },
            center = {
                val stripShown = remember { Animatable(0f) }
                LaunchedEffect(filterFlash) {
                    if (filterFlash == 0) return@LaunchedEffect
                    stripShown.animateTo(1f, motion.fade(motion.fast))
                    kotlinx.coroutines.delay(FILTER_STRIP_HOLD_MILLIS)
                    stripShown.animateTo(0f, motion.fade(motion.exit))
                }
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.graphicsLayer { alpha = 1f - stripShown.value }) {
                        SourceCarousel(
                            tabs = tabs,
                            selected = tab,
                            focus = focus,
                            logoPackage = { source -> source.source?.takeIf { it in installed }?.let(deps.sourceApps::packageName) },
                            // (only a tap picks here: A on a source goes back down to the row) the new row takes the focus
                            onPick = { switchTab(it, keepTopFocus = false) },
                            onFilterTap = { filterStep(1) },
                            filterLabel = filter.takeIf { it != HomeFilter.ALL }?.label,
                        )
                    }
                    if (stripShown.value > 0f) {
                        HomeFilterTabs(filters, filterIndex, filterFlash, Modifier.graphicsLayer { alpha = stripShown.value }) { i ->
                            val now = currentFilterIndex()
                            if (i != now) changeFilter(filters[i], if (i > now) 1 else -1)
                        }
                    }
                }
            },
        )
        ProfileMenuOverlay(profileMenu)
        ControlCenterOverlay(menu)
    }
}

@Composable
private fun HomeHints(
    controller: ShellController,
    entry: BackStackEntry,
    focus: ScreenFocus,
    mode: HomeMode,
    hasGames: Boolean,
    emptyAction: EmptyAction?,
    menu: ControlCenter,
    profileMenu: ProfileMenu,
    library: List<GameEntry>,
    moving: Boolean = false,
) {
    val key = focus.focusedKey
    // Selene's R3 hint (`HomeHints`, `LibraryStage`): shown while a trailer plays, naming what R3 does next.
    val trailer = (controller.trailers.state as? TrailerState.Playing)?.takeIf { it.showingFrames }
    val soundHint = trailer?.let { listOf(Hint(InputAction.STICK_PRESS, if (controller.trailers.soundOn) "Trailer sound off" else "Trailer sound")) }.orEmpty()
    val right = when {
        key == null || key == HomeKeys.HOLD || key.startsWith("tile:") || key.startsWith("cover:") ->
            if (hasGames) {
                val focusedId = key?.substringAfter(':')
                val running = focusedId != null && focusedId == controller.runningGameId
                val install = !running && library.firstOrNull { it.id == focusedId }?.installState == InstallState.NOT_INSTALLED
                soundHint + listOf(
                    Hint(InputAction.INFO, if (running) "Close game" else "Details"),
                    Hint(InputAction.ALT, "Game options"),
                    Hint(InputAction.CONFIRM, if (running) "Resume" else if (library.firstOrNull { it.id == focusedId }?.hostOffline == true) PC_OFFLINE else if (install) "Install" else "Play"),
                )
            } else {
                emptyList()
            }
        key.startsWith("shot:") -> listOf(Hint(InputAction.CONFIRM, "View"))
        key.startsWith("pic:") -> listOf(Hint(InputAction.CONFIRM, "Open"))
        // Selene's card hints: "Y Move · A Open"
        key.startsWith("card:") -> listOf(Hint(InputAction.ALT, "Move"), Hint(InputAction.CONFIRM, "Open"))
        key.startsWith("tab:") -> listOf(Hint(InputAction.CONFIRM, "Browse"))
        key == HomeKeys.AVATAR -> listOf(Hint(InputAction.CONFIRM, "Open"))
        key == HomeKeys.EMPTY_ACTION && emptyAction?.label != null -> listOf(Hint(InputAction.CONFIRM, emptyAction.label))
        key == HomeKeys.EMPTY_SECONDARY && emptyAction?.secondaryLabel != null ->
            listOf(Hint(InputAction.CONFIRM, emptyAction.secondaryLabel))
        else -> listOf(Hint(InputAction.CONFIRM, "Select"))
    }
    ScreenHints(
        controller,
        entry,
        when {
            menu.open -> menu.hints()
            profileMenu.open -> profileMenu.hints()
            // Selene's move hints: "A Drop · B Cancel"
            moving -> HintSet(left = emptyList(), right = listOf(Hint(InputAction.BACK, "Cancel"), Hint(InputAction.CONFIRM, "Drop")))
            else -> HintSet(
                left = listOf(
                    Hint(InputAction.OPTIONS, if (mode == HomeMode.SPOTLIGHT) "Collection" else "Spotlight", hold = "Hold: Search"),
                    Hint(InputAction.MENU, "Menu", hold = "Hold: Settings"),
                ),
                right = right,
            )
        },
    )
}

/** Left/Right along a row of games; other actions go to [other]. A plays (resumes), X opens details (closes a running game), Y the game options. */
private fun handleRowAction(
    action: InputAction,
    key: String,
    games: List<GameView>,
    keyOf: (String) -> String,
    focus: ScreenFocus,
    focusManager: FocusManager,
    controller: ShellController,
    beforeFirst: (() -> Unit)? = null,
    other: () -> Boolean,
): Boolean {
    val index = games.indexOfFirst { keyOf(it.id) == key }
    val game = games.getOrNull(index)
    return when (action) {
        InputAction.LEFT, InputAction.RIGHT -> {
            val step = if (action == InputAction.RIGHT) 1 else -1
            val target = games.getOrNull(index + step)
            if (target == null && step < 0 && beforeFirst != null) {
                beforeFirst()
            } else if (target != null && !focus.focus(keyOf(target.id))) {
                focusManager.moveFocus(if (step > 0) FocusDirection.Right else FocusDirection.Left)
            }
            true
        }
        InputAction.CONFIRM -> focus.activateFocused()
        InputAction.INFO -> {
            when {
                game == null -> Unit
                controller.isRunning(game.entry) -> controller.closeRunningGame()
                else -> controller.navigate(Destination.Details(game.id))
            }
            true
        }
        InputAction.ALT -> {
            if (game != null) controller.navigate(Destination.GameOptions(game.id))
            true
        }
        else -> other()
    }
}

/** The setup steps offered by an empty source tab: a main one and an optional second one to its right. */
class EmptyAction(
    val title: String,
    val body: String,
    val label: String?,
    val run: (() -> Unit)?,
    val secondaryLabel: String? = null,
    val secondaryRun: (() -> Unit)? = null,
    /** Shown in place of the title and body: the live Steam sign-in, given the source's badge and the actions to place. */
    val panel: (@Composable (badge: @Composable () -> Unit, actions: @Composable () -> Unit) -> Unit)? = null,
    /** The Moonlight tab's PC card, when the panel shows one. */
    val pc: PcCardState? = null,
) {
    /** Two actions: both show as pills; one shows only in the bottom bar. */
    val hasSecondary: Boolean get() = secondaryLabel != null && secondaryRun != null
}

/** The library's folders as an empty tab needs them: each source's (null: none yet) and an ES-DE ROMs folder found. */
private class SourceFolders(val gameNative: String?, val droidDeck: String?, val roms: String?, val romsFound: String?)

/** What the system folder picker asks, said before it opens (it is the one step outside Lumen). */
private const val MODE_FADE_OUT_MILLIS = 200

internal const val PICKER_STEPS = "choose Use this folder, then Allow."

internal fun gameNativeExportStep(folder: String) =
    "In GameNative, open Settings > Interface > Frontend Sync and choose ${treeFolderLabel(folder)}."

internal fun droidDeckExportStep(folder: String) =
    "In DroidDeck, press Frontend files at the top of the Games page and choose ${treeFolderLabel(folder)}."

/**
 * A source that reads an export folder (GameNative, DroidDeck), empty. Signed out of Steam: the Steam code first, with the
 * folder as its action. No folder yet: the library folder in one action. A folder: the step in the source app that fills
 * it, with the app to open, and another folder as the second action.
 */
private fun exportSourceSetup(
    controller: ShellController,
    source: GameSource,
    folder: String?,
    steamSignedIn: Boolean,
    appInstalled: Boolean,
    exportStep: (String) -> String,
    pickAnother: () -> Unit,
): EmptyAction {
    val title = "No ${source.label()} games yet"
    if (!steamSignedIn) {
        return EmptyAction(
            title,
            "",
            if (folder == null) "Set up" else "Choose another folder",
            if (folder == null) openGameSources(controller) else pickAnother,
            panel = steamQrPanel(controller),
        )
    }
    if (folder == null) return EmptyAction(title, "", "Set up", openGameSources(controller))
    val pkg = controller.deps.sourceApps.packageName(source)?.takeIf { appInstalled }
    return if (pkg != null) {
        EmptyAction(
            title,
            exportStep(folder),
            "Open ${source.label()}",
            { controller.openApp(pkg, source.label()) },
            secondaryLabel = "Choose another folder",
            secondaryRun = pickAnother,
        )
    } else {
        EmptyAction(title, exportStep(folder), "Choose another folder", pickAnother)
    }
}

/**
 * The empty Moonlight tab: Lumen adds the PC's games itself. No PC yet: the PC found on the network (A signs in to it)
 * or, none found yet, PC streaming (searching, or an address). A PC set up with no games yet: what it is doing (adding
 * games, offline, an error) and Sync now. The PC stands beside the words as the Steam code does on the GameNative tab.
 */
internal fun moonlightSetup(controller: ShellController, pc: PcHostState, found: List<FoundHost>, steamSignedIn: Boolean = true): EmptyAction {
    val openPcStreaming = { controller.navigate(Destination.PcStreaming) }
    val host = pc.host
    if (host == null) {
        val first = found.firstOrNull()
        if (first == null) {
            return pcHeroAction(
                "Play your PC games here", "Lumen finds your PC running Sunshine or Apollo and adds its games.",
                "Set up", openPcStreaming, card = PcCardState(null, "Sunshine or Apollo", lit = false),
            )
        }
        return pcHeroAction(
            "Found ${first.name}", "Sign in with its Sunshine or Apollo login.",
            "Sign in", { controller.navigate(Destination.PcStreamingLogin(first.address.text, first.name)) },
            secondaryLabel = if (found.size > 1) "Other PC" else "Enter address",
            secondaryRun = if (found.size > 1) openPcStreaming else { { controller.navigate(Destination.PcStreamingLogin(null, null)) } },
            card = PcCardState(first.name, first.address.text, lit = true),
        )
    }
    val syncNow = { controller.deps.pcHosts.syncNow() }
    val steam = pc.steam
    return when {
        pc.syncing -> pcHeroAction(
            "Adding games from ${host.name}", "", "PC streaming", openPcStreaming,
            card = PcCardState(host.name, "Syncing…", lit = true, accent = true),
        )
        pc.reachable == false -> pcHeroAction(
            "${host.name} is offline", "Turn it on, then sync.", "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, PC_OFFLINE, lit = false, warning = true),
        )
        pc.error != null -> pcHeroAction(
            "No games from ${host.name}", pc.error.orEmpty(), "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, host.address, lit = true, warning = true),
        )
        // the PC lists only utilities (Desktop, Sleep…): Lumen adds the player's Steam games to it itself (user,
        // 2026-12-06: "Sync now" alone did nothing they could see)
        steam?.running == true -> pcHeroAction(
            "Adding your Steam games to ${host.name}", "${steam.done} of ${steam.total}", "PC streaming", openPcStreaming,
            card = PcCardState(host.name, "Adding games…", lit = true, accent = true),
        )
        host.autoAddSteam && steam != null && steam.error == null -> pcHeroAction(
            "No games on ${host.name} yet", "No played Steam games to add. Add apps in Sunshine or Apollo, then sync.", "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, host.address, lit = true),
        )
        // Lumen not signed in to Steam (user, 2026-12-06: the button did nothing): A goes to the sign-in, and the games
        // are added once Steam has sent them (AppGraph)
        !steamSignedIn -> pcHeroAction(
            "No games on ${host.name} yet", "Sign in to Steam and Lumen adds your games to ${host.name}.",
            "Sign in to Steam", {
                if (!host.autoAddSteam) controller.deps.pcHosts.setAutoAddSteam(true)
                controller.navigate(Destination.SteamSignIn)
            },
            secondaryLabel = "Sync now", secondaryRun = syncNow,
            card = PcCardState(host.name, host.address, lit = true),
        )
        else -> pcHeroAction(
            "No games on ${host.name} yet",
            steam?.error ?: "Lumen can add your Steam games to ${host.name} so you can stream them.",
            "Add my Steam games", { controller.deps.pcHosts.setAutoAddSteam(true) },
            secondaryLabel = "Sync now", secondaryRun = syncNow,
            card = PcCardState(host.name, host.address, lit = true),
        )
    }
}

/** What the PC card beside the Moonlight tab's words shows. */
class PcCardState(val name: String?, val detail: String, val lit: Boolean, val accent: Boolean = false, val warning: Boolean = false)

private fun pcHeroAction(
    title: String,
    body: String,
    label: String,
    run: () -> Unit,
    secondaryLabel: String? = null,
    secondaryRun: (() -> Unit)? = null,
    card: PcCardState,
): EmptyAction = EmptyAction(
    title,
    body,
    label,
    run,
    secondaryLabel = secondaryLabel,
    secondaryRun = secondaryRun,
    pc = card,
    panel = { _, actions ->
        val colors = Lumen.colors
        val type = Lumen.typography
        HeroWithCard(
            card = { sizeSu ->
                val tone = when {
                    card.warning -> colors.warning
                    card.accent -> colors.accentInk
                    else -> colors.ink60
                }
                PcHeroCard(sizeSu, card.name, card.detail, tone, card.lit)
            },
            badge = null, // no Moonlight logo above the words (user, 2026-12-06)
            title = title,
            lines = { if (body.isNotEmpty()) LText(body, type.bodyLarge, maxLines = 2, color = colors.ink70) },
            status = null,
            actions = actions,
            hasActions = secondaryLabel != null && secondaryRun != null,
        )
    },
)

/** The one way to set up the library's folders: the Game sources screen. */
private fun openGameSources(controller: ShellController): () -> Unit = { controller.navigate(Destination.GameSources) }

private fun steamQrPanel(controller: ShellController): @Composable (@Composable () -> Unit, @Composable () -> Unit) -> Unit =
    { _, actions -> SteamQrInline(controller, actions = actions, hasActions = false) }

private fun emptySourceAction(
    tab: SourceTab,
    controller: ShellController,
    installed: Set<GameSource>,
    folders: SourceFolders,
    steamSignedIn: Boolean,
    pc: PcHostState,
    pcFound: List<FoundHost>,
): EmptyAction? {
    return when (tab) {
        SourceTab.ALL -> EmptyAction("No games yet", "", null, null)
        SourceTab.ANDROID -> EmptyAction("No Android games yet", "", null, null)
        SourceTab.GAMENATIVE -> exportSourceSetup(
            controller, GameSource.GAMENATIVE, folders.gameNative, steamSignedIn, GameSource.GAMENATIVE in installed,
            ::gameNativeExportStep, controller::pickGameNativeFolder,
        )
        SourceTab.DROIDDECK -> exportSourceSetup(
            controller, GameSource.DROIDDECK, folders.droidDeck, steamSignedIn, GameSource.DROIDDECK in installed,
            ::droidDeckExportStep, controller::pickDroidDeckFolder,
        )
        SourceTab.MOONLIGHT -> moonlightSetup(controller, pc, pcFound, steamSignedIn)
        SourceTab.EMULATION -> when {
            folders.roms != null -> EmptyAction(
                "No emulator games yet",
                "Put games in a folder per system in ${treeFolderLabel(folders.roms)} (nes, snes, gba, psx, psp...).",
                "Choose another folder",
                controller::pickRomsFolder,
            )
            folders.romsFound != null -> EmptyAction(
                "No emulator games yet",
                "Found ${treeFolderLabel(folders.romsFound)} on this device: $PICKER_STEPS",
                "Use ROMs folder",
                controller::pickRomsFolder,
            )
            else -> EmptyAction("No emulator games yet", "", "Set up", openGameSources(controller))
        }
    }
}

/** The selected game id, shared by both modes so it survives mode switches and trips to details. */
typealias Selection = MutableState<String?>

/** What an empty filter says (the tab has games, none of them this filter's). */
private fun filterEmptyAction(filter: RowFilter): EmptyAction = when (filter) {
    is CollectionFilter -> EmptyAction("Nothing in ${filter.label} yet", "Press Y on a game and choose Add to collection.", null, null)
    HomeFilter.FAVOURITES -> EmptyAction("No favourites yet", "Press Y on a game and turn Favourite on.", null, null)
    HomeFilter.RECENT -> EmptyAction("Nothing played yet", "", null, null)
    HomeFilter.INSTALLED -> EmptyAction("Nothing installed here", "", null, null)
    HomeFilter.UNPLAYED -> EmptyAction("You've played them all", "", null, null)
    HomeFilter.ALL -> EmptyAction("No games yet", "", null, null)
}

/**
 * Selene's filter tabs (`RenderFilterTabs`): the five filters and the player's collections as Lumen's tabs (the chosen one
 * underlined, popping in at 0.86 → 1 over 200 ms), without Selene's L2 / R2 glyphs (user, 2026-12-05). They take the top
 * bar's middle for a moment when L2 / R2 changes the filter. With many collections only [MAX_FILTER_TABS] show, around
 * the chosen one (Selene's `visibletabs`).
 */
@Composable
private fun HomeFilterTabs(filters: List<RowFilter>, selected: Int, flash: Int, modifier: Modifier, onTap: (Int) -> Unit) {
    val shown = filterTabWindow(filters.size, selected)
    Row(modifier.testTag(HOME_FILTER_STRIP_TAG), verticalAlignment = Alignment.CenterVertically) {
        LumenTabs(filters.subList(shown.first, shown.last + 1).map { it.label }, selected - shown.first, flash = flash) { i -> onTap(i + shown.first) }
    }
}

/** The filters the strip shows: all of them up to [max], else [max] in a row with [selected] as near the middle as fits. */
internal fun filterTabWindow(count: Int, selected: Int, max: Int = MAX_FILTER_TABS): IntRange {
    if (count <= max) return 0 until count
    val start = (selected - max / 2).coerceIn(0, count - max)
    return start until start + max
}

private const val MAX_FILTER_TABS = 7

internal const val HOME_FILTER_STRIP_TAG = "home:filters"

private const val FILTER_STRIP_HOLD_MILLIS = 1_400L

/** How far a swipe across the top bar goes for one filter. */
private const val FILTER_SWIPE_SU = 160f

internal const val HOME_TOP_BAR_TAG = "home:topBar"

/**
 * How many frames a new row gets to compose its first game before focus falls back to the sources: about half a second
 * at 120 Hz. Ten frames was too short on the Odin for Collection's covers (focus fell back to the hidden sources).
 */
private const val CONTENT_FOCUS_FRAMES = 60

/** How long Game options' Move waits for the game to be focused in the All row before it gives up. */
private const val MOVE_FOCUS_WAIT_MILLIS = 2_000L

private fun gamePinsNow(deps: dev.odinportal.lumen.home.shell.ShellDependencies): List<String> = deps.preferences.gamePins.value

private fun cardOrderNow(deps: dev.odinportal.lumen.home.shell.ShellDependencies): List<String> = deps.preferences.cardOrder.value

