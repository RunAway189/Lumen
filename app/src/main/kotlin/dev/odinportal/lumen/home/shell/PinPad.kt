package dev.odinportal.lumen.home.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.home.input.InputAction

/** What a press did on the PIN pad, for its sound and whether it closes. */
enum class PinOutcome { NONE, MOVED, TYPED, WRONG, DONE, CANCELLED }

/**
 * The parent's PIN on an on-screen number pad, for the D-pad and touch: 1 to 9 in rows of three, then Cancel, 0 and
 * Delete. A presses the focused key, B deletes the last digit (or cancels with none). The fourth digit enters it.
 *
 * [Mode.VERIFY] checks the PIN with [check]; after [MAX_TRIES] wrong ones the pad waits [LOCK_MILLIS] (the count lives in
 * [tries], which outlasts the pad). [Mode.CREATE] asks for a new PIN twice and gives it to [onCreated].
 */
@Stable
class PinPad(
    val title: String,
    val mode: Mode,
    private val tries: PinTries,
    private val check: (String) -> Boolean = { false },
    private val onVerified: () -> Unit = {},
    private val onCreated: (String) -> Unit = {},
    private val onCancelled: () -> Unit = {},
) {
    enum class Mode { VERIFY, CREATE }

    var entered by mutableStateOf("")
        private set

    /** The focused key: 0 to 11 ([KEYS]). */
    var focused by mutableIntStateOf(KEY_FIRST_DIGIT)
        private set

    /** Creating: the first entry, waiting for the same again. */
    var first by mutableStateOf<String?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** What to do once the pad has closed (after [PinOutcome.DONE] or [PinOutcome.CANCELLED]). */
    private var pending: (() -> Unit)? = null

    /** Runs what the closing press decided; the shell calls it once the pad is gone, so it may open another. */
    fun finish() {
        val next = pending ?: return
        pending = null
        next()
    }

    val prompt: String
        get() = when {
            mode == Mode.VERIFY -> "Enter PIN"
            first == null -> "Choose a 4-digit PIN"
            else -> "Enter it again"
        }

    fun handle(action: InputAction, now: Long): PinOutcome = when (action) {
        InputAction.UP -> move(-COLUMNS)
        InputAction.DOWN -> move(COLUMNS)
        InputAction.LEFT -> if (focused % COLUMNS > 0) move(-1) else PinOutcome.NONE
        InputAction.RIGHT -> if (focused % COLUMNS < COLUMNS - 1) move(1) else PinOutcome.NONE
        InputAction.CONFIRM -> press(focused, now)
        InputAction.BACK -> if (entered.isEmpty()) cancel() else delete()
        else -> PinOutcome.NONE
    }

    /** A tap on key [index] (touch): focuses it and presses it. */
    fun tap(index: Int, now: Long): PinOutcome {
        if (index !in KEYS.indices) return PinOutcome.NONE
        focused = index
        return press(index, now)
    }

    private fun move(by: Int): PinOutcome {
        val next = focused + by
        if (next !in KEYS.indices) return PinOutcome.NONE
        focused = next
        return PinOutcome.MOVED
    }

    private fun press(index: Int, now: Long): PinOutcome = when (val key = KEYS[index]) {
        CANCEL -> cancel()
        DELETE -> delete()
        else -> type(key, now)
    }

    private fun cancel(): PinOutcome {
        pending = onCancelled
        return PinOutcome.CANCELLED
    }

    private fun delete(): PinOutcome {
        if (entered.isEmpty()) return PinOutcome.NONE
        entered = entered.dropLast(1)
        return PinOutcome.TYPED
    }

    private fun type(digit: String, now: Long): PinOutcome {
        val wait = tries.waitSeconds(now)
        if (wait > 0) {
            error = "Try again in $wait s"
            return PinOutcome.WRONG
        }
        error = null
        entered += digit
        if (entered.length < ParentalPin.LENGTH) return PinOutcome.TYPED
        val pin = entered
        entered = ""
        return when (mode) {
            Mode.VERIFY -> if (check(pin)) {
                tries.reset()
                pending = onVerified
                PinOutcome.DONE
            } else {
                tries.failed(now)
                val locked = tries.waitSeconds(now)
                error = if (locked > 0) "Try again in $locked s" else "Wrong PIN"
                PinOutcome.WRONG
            }
            Mode.CREATE -> when (val chosen = first) {
                null -> {
                    first = pin
                    PinOutcome.TYPED
                }
                pin -> {
                    pending = { onCreated(pin) }
                    PinOutcome.DONE
                }
                else -> {
                    first = null
                    error = "The PINs didn't match"
                    PinOutcome.WRONG
                }
            }
        }
    }

    companion object {
        const val COLUMNS = 3
        const val CANCEL = "Cancel"
        const val DELETE = "Delete"
        val KEYS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", CANCEL, "0", DELETE)
        const val KEY_FIRST_DIGIT = 0
        const val MAX_TRIES = 5
        const val LOCK_MILLIS = 30_000L
    }
}

/** Wrong PIN entries in a row, and the wait after [PinPad.MAX_TRIES] of them (for as long as Lumen runs). */
class PinTries {
    private var wrong = 0
    private var lockedUntil = 0L

    fun failed(now: Long) {
        wrong++
        if (wrong >= PinPad.MAX_TRIES) {
            wrong = 0
            lockedUntil = now + PinPad.LOCK_MILLIS
        }
    }

    fun reset() {
        wrong = 0
        lockedUntil = 0L
    }

    /** Seconds left to wait before the next try (0: none). */
    fun waitSeconds(now: Long): Long = if (now >= lockedUntil) 0L else (lockedUntil - now + 999) / 1000
}
