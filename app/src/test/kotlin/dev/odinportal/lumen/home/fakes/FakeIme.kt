package dev.odinportal.lumen.home.fakes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import dev.odinportal.lumen.home.ui.LocalImeHeight
import dev.odinportal.lumen.home.ui.LocalImeVisible

/** The system keyboard as a switch: [show] and [hide] from the screens turn it on and off (Robolectric has no IME). */
class FakeIme {
    val visible = mutableStateOf(false)

    /** How tall the keyboard is while it shows, in px (0: no height known, as before insets arrive). */
    var heightPx = 0
    private val height = derivedStateOf { if (visible.value) heightPx else 0 }
    var shows = 0
        private set

    private val controller = object : SoftwareKeyboardController {
        override fun show() {
            shows++
            visible.value = true
        }

        override fun hide() {
            visible.value = false
        }
    }

    /** The user put the keyboard away themselves (its own hide key, or the system Back). */
    fun dismiss() {
        visible.value = false
    }

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalSoftwareKeyboardController provides controller, LocalImeVisible provides visible, LocalImeHeight provides height, content = content)
    }
}
