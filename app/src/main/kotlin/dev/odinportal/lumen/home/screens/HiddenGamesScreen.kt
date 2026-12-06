package dev.odinportal.lumen.home.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.odinportal.lumen.home.ui.rememberSettingsRowSteps
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsScreenFrame
import dev.odinportal.lumen.home.ui.isFocusable
import dev.odinportal.lumen.home.ui.label

object HiddenGamesKeys {
    const val EMPTY = "hidden:none"
    fun row(game: GameEntry) = "hidden:${game.id}"
    fun removed(game: GameEntry) = "removed:${game.id}"
}

@Composable
fun HiddenGamesScreen(controller: ShellController, entry: BackStackEntry) {
    val hidden by controller.deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    // games taken out with Remove from library: put back from here
    val removed by controller.deps.libraryActions.removedGames.collectAsStateWithLifecycle()
    val focus = rememberScreenFocus(entry)
    val colors = Lumen.colors
    var lastFocusedIndex by remember { mutableIntStateOf(0) }

    val items = buildList {
        if (hidden.isEmpty()) {
            add(SettingsItem.Action(HiddenGamesKeys.EMPTY, "No hidden games", "Press Y on a game and turn Hidden on.", onActivate = null))
        }
        hidden.forEach { game ->
            add(
                SettingsItem.Action(
                    key = HiddenGamesKeys.row(game),
                    label = game.title,
                    about = game.source.label(),
                    onActivate = { controller.setHidden(game, hidden = false) },
                    trailingText = "Unhide",
                    trailingColor = colors.accentInk,
                    chevron = false,
                ),
            )
        }
        if (removed.isNotEmpty()) add(SettingsItem.Header("Removed from library"))
        removed.forEach { game ->
            add(
                SettingsItem.Action(
                    key = HiddenGamesKeys.removed(game),
                    label = game.title,
                    about = game.source.label(),
                    onActivate = { controller.restoreToLibrary(game) },
                    trailingText = "Restore",
                    trailingColor = colors.accentInk,
                    chevron = false,
                ),
            )
        }
    }
    val keys = items.filter { it.isFocusable }.map { it.key }

    LaunchedEffect(focus.focusedKey) {
        val index = keys.indexOf(focus.focusedKey)
        if (index >= 0) lastFocusedIndex = index
    }
    InitialFocus(focus, hidden.size + removed.size) {
        listOfNotNull(keys.getOrNull(lastFocusedIndex), keys.getOrNull(lastFocusedIndex - 1)) + keys.take(1)
    }

    val listState = rememberLazyListState()
    val rowSteps = rememberSettingsRowSteps(items, focus, listState)
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> rowSteps.move(action, keys.take(1))
            InputAction.CONFIRM -> focus.activateFocused()
            InputAction.LEFT, InputAction.RIGHT -> true
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = when (focus.focusedKey?.substringBefore(':')) {
                "hidden" -> listOf(Hint(InputAction.CONFIRM, "Unhide"))
                "removed" -> listOf(Hint(InputAction.CONFIRM, "Restore"))
                else -> emptyList()
            },
        ),
    )

    SettingsScreenFrame(title = "Hidden games", items = items, focus = focus, listState = listState)
}
