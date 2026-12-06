package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.pchost.PcHostState
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ChevronGlyph
import dev.odinportal.lumen.home.ui.LText

object GameSourcesKeys {
    const val ACCESS = "access"
    const val GAMENATIVE = "gamenative"
    const val DROIDDECK = "droiddeck"
    const val ROMS = "roms"
    const val PC = "pc"
    const val ADVANCED = "sources:advanced"
    fun card(key: String) = "sources:card:$key"
    fun folder(key: String) = "sources:folder:$key"
}

/** Where the picker's two buttons are, said before it opens. */
internal const val FOLDER_ACCESS_STEP = "Choose Use this folder, then Allow."

internal const val ROMS_LAYOUT = "One folder per system inside (nes, snes, gba, psx…), as in ES-DE."

/** A folder the Advanced section lets the player choose or clear by hand. */
private class FolderRow(val key: String, val label: String, val folder: String?, val choose: () -> Unit, val clear: () -> Unit)

/**
 * Game sources: everything the library reads from folders, set up in one place. A card per step in Selene's setup-card
 * style: folder access (one picker confirmation, Lumen makes each source's folder in it), then each installed export app
 * (GameNative, DroidDeck: connected with its game count, or the one place to tap in that app) and the ROMs. The panel
 * under the cards says what the focused one needs; A does it. Coming back to Lumen (from the picker or the app) checks
 * again at once. Advanced holds the four folders to choose or clear by hand.
 */
@Composable
fun GameSourcesScreen(controller: ShellController, entry: BackStackEntry) {
    val deps = controller.deps
    val actions = deps.libraryActions
    var installed by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    var checks by remember { mutableIntStateOf(0) }
    val library by actions.libraryFolder.collectAsStateWithLifecycle()
    val gameNativeFolder by actions.gameNativeFolder.collectAsStateWithLifecycle()
    val droidDeckFolder by actions.droidDeckFolder.collectAsStateWithLifecycle()
    val romsFolder by actions.romsFolder.collectAsStateWithLifecycle()
    val games by deps.library.games.collectAsStateWithLifecycle()
    val hidden by actions.hiddenGames.collectAsStateWithLifecycle()
    val pc by deps.pcHosts.state.collectAsStateWithLifecycle()
    val romsFound by produceState<String?>(null, romsFolder, checks) {
        value = if (romsFolder == null) runCatching { actions.suggestedRomsFolder() }.getOrNull() else null
    }
    OnResume {
        installed = deps.sourceApps.installedSources()
        checks++
        // the export may have been turned on in the app just now
        controller.refreshLibrary()
    }
    val folders = StoredFolders(library, gameNativeFolder, droidDeckFolder, romsFolder)
    val status = remember(installed, folders, games, hidden, romsFound, checks) {
        gameSourcesStatus(installed, folders, actions::hasAccess, games + hidden, romsFound)
    }

    val cards = gameSourceCards(controller, status, folders) + pcCard(controller, pc, GameSource.MOONLIGHT in installed)
    val rows = folderRows(controller, installed, folders)
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    // focus: 0 until cards.size are the cards, then Advanced, then its rows when open
    val advancedIndex = cards.size
    val lastIndex = if (advancedOpen) advancedIndex + rows.size else advancedIndex
    var index by rememberSaveable { mutableIntStateOf(cards.indexOfFirst { !it.ready && !it.optional }.coerceAtLeast(0)) }
    var lastCard by rememberSaveable { mutableIntStateOf(index.coerceAtMost(cards.lastIndex)) }
    index = index.coerceIn(0, lastIndex)

    val scroll = rememberScrollState()
    LaunchedEffect(index >= advancedIndex, advancedOpen) {
        scroll.animateScrollTo(if (index >= advancedIndex) scroll.maxValue else 0)
    }

    fun moveTo(next: Int) {
        if (next == index) return
        index = next
        if (next < cards.size) lastCard = next
        controller.sounds.play(UiSound.MOVE)
    }

    ScreenInput(controller, entry) { action, isRepeat ->
        val onCard = index < cards.size
        when (action) {
            InputAction.LEFT -> {
                if (onCard && index > 0) moveTo(index - 1)
                true
            }
            InputAction.RIGHT -> {
                if (onCard && index < cards.lastIndex) moveTo(index + 1)
                true
            }
            InputAction.DOWN -> {
                moveTo(if (onCard) advancedIndex else (index + 1).coerceAtMost(lastIndex))
                true
            }
            InputAction.UP -> {
                if (!onCard) moveTo(if (index == advancedIndex) lastCard else index - 1)
                true
            }
            InputAction.CONFIRM -> {
                if (isRepeat) return@ScreenInput true
                when {
                    onCard -> cards[index].run()
                    index == advancedIndex -> {
                        controller.sounds.play(UiSound.CONFIRM)
                        advancedOpen = !advancedOpen
                    }
                    else -> rows[index - advancedIndex - 1].choose()
                }
                true
            }
            InputAction.INFO -> {
                val row = rows.getOrNull(index - advancedIndex - 1)?.takeIf { !onCard && index > advancedIndex }
                if (row?.folder != null && !isRepeat) row.clear()
                true
            }
            else -> false
        }
    }
    val focusedCard = cards.getOrNull(index)
    val focusedRow = rows.getOrNull(index - advancedIndex - 1)?.takeIf { index > advancedIndex }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = listOfNotNull(
                focusedRow?.takeIf { it.folder != null }?.let { Hint(InputAction.INFO, "Clear") },
                Hint(
                    InputAction.CONFIRM,
                    when {
                        focusedCard != null -> focusedCard.action
                        focusedRow != null -> "Choose"
                        advancedOpen -> "Hide"
                        else -> "Show"
                    },
                ),
            ),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.62f))) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(top = 72.su, bottom = (LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40).su),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LText("Game sources", type.title)
            val fit = setupRowFit(cards.size, Lumen.scale)
            Row(Modifier.padding(top = 46.su), horizontalArrangement = Arrangement.spacedBy(fit.gapSu.su)) {
                cards.forEachIndexed { i, card ->
                    Box(Modifier.testTag(GameSourcesKeys.card(card.key)).semantics { selected = i == index }) {
                        SetupCard(card, focused = i == index, pop = 0, widthSu = fit.cardSu, tag = null, refresh = checks)
                    }
                }
            }
            Box(Modifier.padding(top = 34.su).height(SETUP_PANEL_HEIGHT_SU.su), contentAlignment = Alignment.TopCenter) {
                val shown = focusedCard ?: cards[lastCard.coerceIn(0, cards.lastIndex)]
                // A acts on the panel's item only while its card has the focus
                DetailPanel(shown, widthSu = setupPanelWidth(Lumen.scale), refresh = checks)
            }
            Column(Modifier.width(LumenSpacing.SETTINGS_WIDTH.su), verticalArrangement = Arrangement.spacedBy(LumenSpacing.S8.su)) {
                SourceRow(GameSourcesKeys.ADVANCED, "Advanced", value = null, focused = index == advancedIndex, chevron = true, open = advancedOpen)
                if (advancedOpen) {
                    rows.forEachIndexed { i, row ->
                        SourceRow(
                            GameSourcesKeys.folder(row.key),
                            row.label,
                            value = row.folder?.let(::treeFolderLabel) ?: "Not set",
                            focused = index == advancedIndex + 1 + i,
                            chevron = false,
                            dim = row.folder == null,
                        )
                    }
                }
            }
        }
    }
}

/** One row of the Advanced section, styled as a Settings row. */
@Composable
private fun SourceRow(tag: String, label: String, value: String?, focused: Boolean, chevron: Boolean, dim: Boolean = false, open: Boolean = false) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.glass70, shapes.settingsRow)
            .border(Lumen.strokes.focusBorder, if (focused) colors.focus else Color.Transparent, shapes.settingsRow)
            .testTag(tag)
            .semantics { selected = focused }
            .padding(start = LumenSpacing.S26.su, top = LumenSpacing.S18.su, end = 24.su, bottom = LumenSpacing.S18.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LText(label, Lumen.typography.bodyStrong, Modifier.weight(1f))
        if (value != null) {
            Spacer(Modifier.width(LumenSpacing.S22.su))
            LText(value, Lumen.typography.label, maxLines = 1, color = if (dim) colors.ink60 else colors.ink85)
        }
        if (chevron) {
            Spacer(Modifier.width(LumenSpacing.S10.su))
            // points down while the section is open
            ChevronGlyph(colors.ink70, Modifier.rotate(if (open) 90f else 0f))
        }
    }
}

/** The cards: folder access, then GameNative and DroidDeck when installed, then ROMs. */
private fun gameSourceCards(controller: ShellController, status: GameSourcesStatus, folders: StoredFolders): List<SetupItem> = buildList {
    add(
        SetupItem(
            key = GameSourcesKeys.ACCESS,
            title = "Folder access",
            icon = SetupIcon.FOLDER,
            about = folders.library?.takeIf { status.accessAllowed }?.let(::treeFolderLabel) ?: FOLDER_ACCESS_STEP,
            ready = status.accessAllowed,
            optional = !status.accessNeeded,
            readyWord = "Allowed",
            missingWord = if (status.accessNeeded) "Not allowed" else "Optional",
            action = if (status.accessAllowed) "Change folder" else "Allow",
            run = if (status.accessAllowed) controller::pickLibraryFolder else controller::setUpLibraryFolder,
        ),
    )
    status.gameNative?.let { add(exportCard(controller, GameSource.GAMENATIVE, it, ::gameNativeExportStep, controller::pickGameNativeFolder)) }
    status.droidDeck?.let { add(exportCard(controller, GameSource.DROIDDECK, it, ::droidDeckExportStep, controller::pickDroidDeckFolder)) }
    add(romsCard(controller, status.roms))
}

private fun exportCard(
    controller: ShellController,
    source: GameSource,
    state: ExportState,
    exportStep: (String) -> String,
    pickFolder: () -> Unit,
): SetupItem {
    val name = if (source == GameSource.GAMENATIVE) "GameNative" else "DroidDeck"
    val key = if (source == GameSource.GAMENATIVE) GameSourcesKeys.GAMENATIVE else GameSourcesKeys.DROIDDECK
    val pkg = controller.deps.sourceApps.packageName(source)
    val openApp = {
        if (pkg != null) controller.openApp(pkg, name)
    }
    fun item(about: String, ready: Boolean, status: String, action: String, run: () -> Unit) = SetupItem(
        key = key,
        title = name,
        icon = if (source == GameSource.GAMENATIVE) SetupIcon.GAMENATIVE else SetupIcon.DROIDDECK,
        about = about,
        ready = ready,
        optional = false,
        readyWord = status,
        missingWord = status,
        action = action,
        run = run,
        iconPackage = pkg,
    )
    return when (state) {
        ExportState.NeedsAccess -> item("Allow folder access first.", false, "Needs folder access", "Allow", controller::setUpLibraryFolder)
        ExportState.AccessLost -> item(FOLDER_ACCESS_STEP, false, "Access lost", "Choose folder", pickFolder)
        is ExportState.NotExporting -> item(exportStep(state.folder), false, "Not exporting yet", "Open $name", openApp)
        is ExportState.Connected -> item(treeFolderLabel(state.folder), true, "Connected · ${gamesLabel(state.games)}", "Open $name", openApp)
    }
}

private fun romsCard(controller: ShellController, state: RomsState): SetupItem {
    fun item(about: String, ready: Boolean, optional: Boolean, status: String, action: String) = SetupItem(
        key = GameSourcesKeys.ROMS,
        title = "ROMs",
        icon = SetupIcon.ROMS,
        about = about,
        ready = ready,
        optional = optional,
        readyWord = status,
        missingWord = status,
        action = action,
        run = controller::pickRomsFolder,
    )
    return when (state) {
        RomsState.NotSet -> item(ROMS_LAYOUT, false, true, "Optional", "Choose ROMs folder")
        is RomsState.Found -> item("Found ${treeFolderLabel(state.folder)} on this device: ${PICKER_STEPS}", false, true, "Found", "Use this folder")
        RomsState.AccessLost -> item(FOLDER_ACCESS_STEP, false, false, "Access lost", "Choose folder")
        is RomsState.Empty -> item(
            "Put games in a folder per system in ${treeFolderLabel(state.folder)} (nes, snes, gba, psx…).",
            false,
            true,
            "No games yet",
            "Change folder",
        )
        is RomsState.Connected -> item(
            treeFolderLabel(state.folder),
            true,
            false,
            "${systemsLabel(state.systems)} · ${gamesLabel(state.games)}",
            "Change folder",
        )
    }
}

/** PC streaming: the Sunshine or Apollo host's games through Moonlight (its icon when installed); A opens its screen. */
private fun pcCard(controller: ShellController, pc: PcHostState, moonlight: Boolean): SetupItem {
    val host = pc.host
    val status = when {
        host == null -> "Optional"
        pc.reachable == false -> PC_OFFLINE
        else -> pc.games?.let { "${host.name} · ${gamesLabel(it)}" } ?: host.name
    }
    return SetupItem(
        key = GameSourcesKeys.PC,
        title = "PC streaming",
        icon = SetupIcon.PC,
        about = host?.address ?: PC_STREAMING_ABOUT,
        ready = host != null && pc.reachable != false,
        optional = host == null,
        readyWord = status,
        missingWord = status,
        action = if (host == null) "Set up" else "Open",
        run = { controller.navigate(Destination.PcStreaming) },
        iconPackage = controller.deps.sourceApps.packageName(GameSource.MOONLIGHT)?.takeIf { moonlight },
    )
}

/** Advanced: the library folder and each source's folder, by hand (GameNative's and DroidDeck's when installed or set). */
private fun folderRows(controller: ShellController, installed: Set<GameSource>, folders: StoredFolders): List<FolderRow> = listOfNotNull(
    FolderRow(GameSourcesKeys.ACCESS, "Library folder", folders.library, controller::pickLibraryFolder, controller::clearLibraryFolder),
    FolderRow(GameSourcesKeys.GAMENATIVE, "GameNative folder", folders.gameNative, controller::pickGameNativeFolder, controller::clearGameNativeFolder)
        .takeIf { GameSource.GAMENATIVE in installed || folders.gameNative != null },
    FolderRow(GameSourcesKeys.DROIDDECK, "DroidDeck folder", folders.droidDeck, controller::pickDroidDeckFolder, controller::clearDroidDeckFolder)
        .takeIf { GameSource.DROIDDECK in installed || folders.droidDeck != null },
    FolderRow(GameSourcesKeys.ROMS, "ROMs folder", folders.roms, controller::pickRomsFolder, controller::clearRomsFolder),
)
