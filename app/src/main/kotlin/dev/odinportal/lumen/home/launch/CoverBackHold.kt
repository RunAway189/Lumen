package dev.odinportal.lumen.home.launch

import android.view.KeyEvent

/**
 * B (or Back) on the launch cover: a press does nothing, as on a console (it used to lift the cover and show the runner,
 * e.g. GameNative, behind it). Holding it for [HOLD_MS] still lifts the cover, for a dialog waiting behind it.
 */
class CoverBackHold(private val schedule: (Runnable) -> Unit, private val cancel: (Runnable) -> Unit) {
    private var pending: Runnable? = null

    /** A key event for a back key; [onHeld] runs once the key has been held for [HOLD_MS]. */
    fun onKey(action: Int, repeatCount: Int, onHeld: () -> Unit) {
        when (action) {
            KeyEvent.ACTION_DOWN -> if (repeatCount == 0) {
                cancel()
                val held = Runnable {
                    pending = null
                    onHeld()
                }
                pending = held
                schedule(held)
            }
            KeyEvent.ACTION_UP -> cancel()
        }
    }

    fun cancel() {
        pending?.let(cancel)
        pending = null
    }

    companion object {
        const val HOLD_MS = 1_000L

        fun isBack(keyCode: Int, swapConfirmBack: Boolean): Boolean =
            keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE ||
                keyCode == (if (swapConfirmBack) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B)
    }
}
