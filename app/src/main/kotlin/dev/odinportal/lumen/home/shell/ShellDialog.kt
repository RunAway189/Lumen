package dev.odinportal.lumen.home.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.ui.LumenIcon

/** A switch row inside a dialog, e.g. Game art in "Download game media?". */
data class DialogSwitch(val label: String, val about: String, val checked: Boolean)

/** What a press did to the dialog, so the shell can play its sound and close it. */
enum class DialogOutcome { NONE, MOVED, TOGGLED, YES, NO }

/**
 * A question over the whole shell (after Selene's `Ui.cs` Dialog): a small [icon] beside the title, one short line,
 * optional switches, and two answers with the safe one first. Up/Down move between the switches and the answers,
 * Left/Right pick an answer, A toggles a switch or answers, B is the safe answer. A dialog that came up on its own
 * ([unasked]) ignores A for its first 600 ms, so a press meant for the home does not answer it. [warning] marks a
 * destructive Yes: the icon and that answer are drawn in the warning colour.
 */
@Stable
class ShellDialog(
    val icon: LumenIcon,
    val title: String,
    val body: String,
    val yesLabel: String,
    val noLabel: String,
    val warning: Boolean,
    val widthSu: Float,
    /** The shade over the shell: Selene's dialog scrim, or the deep overlay shade of a question that opens on its own. */
    val scrimAlpha: Float = SCRIM,
    switches: List<DialogSwitch> = emptyList(),
    startOnYes: Boolean = false,
    private val unasked: Boolean = false,
    private val onYes: (List<Boolean>) -> Unit,
    private val onNo: () -> Unit,
    /** B when the other answer does something too (Play): leaves the question with neither. Null: B is the safe answer. */
    private val onBack: (() -> Unit)? = null,
) {
    var switches: List<DialogSwitch> by mutableStateOf(switches)
        private set

    /** The hint bar while it is open (QA 2026-12-05: the screen's own hints stayed behind it): B the safe answer, A select. */
    val hints: HintSet = HintSet(left = listOf(Hint(InputAction.BACK, if (onBack != null) "Cancel" else noLabel)), right = listOf(Hint(InputAction.CONFIRM, "Select")))

    /** The focused row: a switch index, or [switches].size for the answers. */
    var focusedRow: Int by mutableIntStateOf(switches.size)
        private set

    var onYesButton: Boolean by mutableStateOf(startOnYes)
        private set

    private var openedAt = Long.MIN_VALUE
    private var answered = false

    val answersFocused: Boolean get() = focusedRow == switches.size

    fun opened(now: Long) {
        openedAt = now
    }

    fun handle(action: InputAction, now: Long): DialogOutcome {
        if (answered) return DialogOutcome.NONE
        return when (action) {
            InputAction.UP -> move(-1)
            InputAction.DOWN -> move(1)
            InputAction.LEFT -> pick(yes = false)
            InputAction.RIGHT -> pick(yes = true)
            InputAction.CONFIRM -> when {
                unasked && now - openedAt < UNASKED_GUARD_MILLIS -> DialogOutcome.NONE
                !answersFocused -> toggle(focusedRow)
                else -> answer(onYesButton)
            }
            InputAction.BACK -> if (onBack == null) answer(false) else {
                answered = true
                onBack()
                DialogOutcome.NO
            }
            else -> DialogOutcome.NONE
        }
    }

    /** A tap on a switch row. */
    fun tapSwitch(index: Int): DialogOutcome {
        if (answered) return DialogOutcome.NONE
        focusedRow = index
        return toggle(index)
    }

    /** A tap on an answer. */
    fun answer(yes: Boolean): DialogOutcome {
        if (answered) return DialogOutcome.NONE
        answered = true
        if (yes) onYes(switches.map { it.checked }) else onNo()
        return if (yes) DialogOutcome.YES else DialogOutcome.NO
    }

    private fun move(step: Int): DialogOutcome {
        val next = (focusedRow + step).coerceIn(0, switches.size)
        if (next == focusedRow) return DialogOutcome.NONE
        focusedRow = next
        return DialogOutcome.MOVED
    }

    private fun pick(yes: Boolean): DialogOutcome {
        if (!answersFocused || onYesButton == yes) return DialogOutcome.NONE
        onYesButton = yes
        return DialogOutcome.MOVED
    }

    private fun toggle(index: Int): DialogOutcome {
        switches = switches.mapIndexed { i, switch -> if (i == index) switch.copy(checked = !switch.checked) else switch }
        return DialogOutcome.TOGGLED
    }

    companion object {
        const val UNASKED_GUARD_MILLIS = 600L
        const val SCRIM = 0.72f

        /** GamesAskScreen's OverlayShade: the home all but hidden behind a question that opened by itself. */
        const val DEEP_SCRIM = 0.94f
        const val WIDTH = 760f

        /** Selene's wide question ("Download game media?" opens at 900). */
        const val WIDE_WIDTH = 900f
    }
}
