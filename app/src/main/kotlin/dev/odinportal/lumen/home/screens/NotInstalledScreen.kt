package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ActionPill
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.lumenGlassPanel
import dev.odinportal.lumen.home.ui.label

object NotInstalledKeys {
    const val OPEN = "notinstalled:open"
}

/** Selene-style prompt for an owned Steam game its app hasn't installed. A opens the app (GameNative, DroidDeck) with the title copied, B closes. */
@Composable
fun NotInstalledScreen(controller: ShellController, entry: BackStackEntry, gameId: String) {
    val game = controller.deps.library.game(gameId)
    val focus = rememberScreenFocus(entry)
    val colors = Lumen.colors
    val type = Lumen.typography

    LaunchedEffect(game == null) {
        if (game == null && controller.navigator.current == entry) controller.navigator.back()
    }
    if (game == null) return
    val app = game.source.label()

    InitialFocus(focus) { listOf(NotInstalledKeys.OPEN) }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.CONFIRM -> {
                controller.installInProvider(game)
                true
            }
            else -> action.isMove
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Open $app"))),
    )

    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.62f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(LumenSpacing.DIALOG_WIDTH.su)
                .lumenGlassPanel(Lumen.shapes.dialog, shadowSu = 60f, shadowAlpha = 0.55f)
                .padding(LumenSpacing.S40.su),
        ) {
            LText(game.title, type.captionStrong, maxLines = 1)
            LText("Not installed", type.title)
            Spacer(Modifier.height(LumenSpacing.S14.su))
            LText(
                "Lumen copies the title so you can paste it into $app's search.",
                type.label,
                maxLines = 3,
                color = colors.ink75,
            )
            Spacer(Modifier.height(LumenSpacing.S34.su))
            ActionPill("Open $app", focus, NotInstalledKeys.OPEN, onActivate = { controller.installInProvider(game) })
        }
    }
}
