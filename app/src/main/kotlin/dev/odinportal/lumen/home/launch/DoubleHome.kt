package dev.odinportal.lumen.home.launch

/**
 * Home in a game Lumen started (D-1, ADR-0020): pressed twice it opens Lumen over the game (Selene's Guide); held it opens
 * the quick panel over the running game. One short press is the system's Home, sent once [windowMillis] has gone by with
 * no second press and the button is up again. Count only key downs that aren't repeats, and report each up with
 * [release]. Main thread.
 */
class DoubleHomeDetector(
    private val clock: () -> Long,
    private val windowMillis: Long = WINDOW_MILLIS,
    private val holdMillis: Long = HOLD_MILLIS,
) {
    enum class Press { FIRST, SECOND }

    private var firstAt: Long? = null

    /** The first press is still down. */
    private var held = false

    /** On [Press.FIRST], call [expire] after [windowMillis]; on [Press.SECOND], open Lumen. */
    fun press(): Press {
        val now = clock()
        val first = firstAt
        if (first != null && now - first <= windowMillis) {
            firstAt = null
            held = false
            return Press.SECOND
        }
        firstAt = now
        held = true
        return Press.FIRST
    }

    /**
     * The button came up. True once when the first press outlasted the double-press window without becoming a hold:
     * send the system's Home now.
     */
    fun release(): Boolean {
        if (!held) return false
        held = false
        val first = firstAt ?: return false
        if (clock() - first < windowMillis) return false
        firstAt = null
        return true
    }

    /** True once when a first press has waited out the window alone and is up again: send the system's Home now. */
    fun expire(): Boolean {
        val first = firstAt ?: return false
        if (held || clock() - first < windowMillis) return false
        firstAt = null
        return true
    }

    /** True once when the first press has been held for [holdMillis]: open the quick panel (no Home is owed). */
    fun holdExpired(): Boolean {
        val first = firstAt ?: return false
        if (!held || clock() - first < holdMillis) return false
        firstAt = null
        held = false
        return true
    }

    /** How long until a press held now becomes a hold; null when no press is down. */
    fun millisToHold(): Long? {
        val first = firstAt ?: return null
        if (!held) return null
        return (first + holdMillis - clock()).coerceAtLeast(0L)
    }

    fun reset() {
        firstAt = null
        held = false
    }

    /** Drops a waiting first press; true when there was one (its Home is still owed to the system). */
    fun cancel(): Boolean {
        val waiting = firstAt != null
        reset()
        return waiting
    }

    companion object {
        const val WINDOW_MILLIS = 350L

        /** Longer than the double-press window, so a slow double press is never taken for a hold. */
        const val HOLD_MILLIS = 450L
    }
}
