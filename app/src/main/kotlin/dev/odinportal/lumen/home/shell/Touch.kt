package dev.odinportal.lumen.home.shell

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import dev.odinportal.lumen.home.input.ControllerMap
import dev.odinportal.lumen.home.input.InputAction
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/*
 * Touch and mouse (a scrcpy mirror, the touchscreen). Lumen stays controller-first: a touch never has a behaviour of its
 * own, it only stands in for a button. A hint or an action pill sends its button's [InputAction] through the shell, a tap
 * on an item focuses it (the next tap is A on it), and a drag or a fling steps the focus the way the D-pad would, so the
 * row or list glides as it does for the controller and the focus is always the item in view.
 */

/** Sends an action through the shell as if its button were pressed (ShellController.onAction): every screen, dialog and menu sees it. */
val LocalInputDispatch = staticCompositionLocalOf<(InputAction) -> Unit> { {} }

/**
 * The tap rule for an item whose focus a screen keeps itself (an index): a tap on an item that isn't [focused] focuses it
 * ([onFocus]); a tap on the focused one activates it, by default A through the shell (the screen's own CONFIRM). With
 * [activateUnfocused] the first tap also activates (buttons and menu entries, where focusing first only costs a tap).
 */
@Composable
fun Modifier.tapToFocus(
    focused: Boolean,
    onFocus: () -> Unit,
    activateUnfocused: Boolean = false,
    onActivate: (() -> Unit)? = null,
): Modifier {
    val dispatch = LocalInputDispatch.current
    val isFocused by rememberUpdatedState(focused)
    val focusNow by rememberUpdatedState(onFocus)
    val activate by rememberUpdatedState(onActivate ?: { dispatch(InputAction.CONFIRM) })
    return pointerInput(activateUnfocused) {
        detectTapGestures {
            if (isFocused) {
                activate()
            } else {
                focusNow()
                if (activateUnfocused) activate()
            }
        }
    }
}

/**
 * A tap sends [action] through the shell, as its button would; a long press sends what holding the button does (Hold:
 * Search, Hold: Settings), when it has a held meaning. Pressed, it dims and sinks a little. [onTap] replaces the plain
 * dispatch where the button acts on the focused item and the pill must take the focus first.
 */
@Composable
fun Modifier.tapAction(action: InputAction, hold: Boolean = false, onTap: (() -> Unit)? = null): Modifier {
    val dispatch = LocalInputDispatch.current
    val tap by rememberUpdatedState(onTap ?: { dispatch(action) })
    val held = if (hold) ControllerMap.heldAction(action) else null
    var pressed by remember { mutableStateOf(false) }
    return this
        .graphicsLayer {
            val k = if (pressed) PRESSED_SCALE else 1f
            scaleX = k
            scaleY = k
            alpha = if (pressed) PRESSED_ALPHA else 1f
        }
        .pointerInput(action, held) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                    }
                },
                onLongPress = held?.let { { _ -> dispatch(it) } },
                onTap = { tap() },
            )
        }
}

private const val PRESSED_SCALE = 0.94f
private const val PRESSED_ALPHA = 0.6f

/**
 * A drag along the axis ([horizontal] or vertical) steps the focus: [onStep] gets +1 (the next item: the finger moved left
 * or up, the content follows it) or -1 for every [stepPx] dragged, and (with [fling]) a fling goes on stepping for a
 * moment, slowing.
 * A mouse wheel notch is one step. A drag across the axis is left to whatever lies under or around (taps under a drag are
 * cancelled once it moves past the touch slop).
 */
@Composable
fun Modifier.swipeSteps(horizontal: Boolean, stepPx: Float, enabled: Boolean = true, fling: Boolean = true, onStep: (Int) -> Unit): Modifier {
    if (!enabled || stepPx <= 0f) return this
    val step by rememberUpdatedState(onStep)
    return pointerInput(horizontal, stepPx, fling) {
        coroutineScope {
            var flinging: Job? = null
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Scroll) {
                        val change = event.changes.firstOrNull() ?: continue
                        val delta = change.scrollDelta
                        val along = if (horizontal && delta.x != 0f) delta.x else delta.y
                        if (along != 0f && !change.isConsumed) {
                            flinging?.cancel()
                            step(along.sign.toInt())
                            change.consume()
                        }
                        continue
                    }
                    // (a tap under it takes the press itself: the drag still follows it)
                    val down = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                    flinging?.cancel()
                    val pointer = down.id
                    val velocity = VelocityTracker()
                    velocity.addPosition(down.uptimeMillis, down.position)
                    val slop = viewConfiguration.touchSlop
                    var dragging = false
                    var along = 0f
                    var across = 0f
                    while (true) {
                        val move = awaitPointerEvent()
                        val change = move.changes.firstOrNull { it.id == pointer } ?: break
                        velocity.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            if (dragging) {
                                change.consume()
                                val v = velocity.calculateVelocity().let { if (horizontal) it.x else it.y }
                                val extra = if (fling) flingSteps(v, stepPx) else 0
                                if (extra != 0) {
                                    flinging = launch {
                                        repeat(abs(extra)) { i ->
                                            step(extra.sign)
                                            delay(FLING_FIRST_MILLIS + i * FLING_SLOWING_MILLIS)
                                        }
                                    }
                                }
                            }
                            break
                        }
                        val delta = change.positionChange()
                        val d = if (horizontal) delta.x else delta.y
                        if (!dragging) {
                            // something under took this gesture first (a row inside a list, a text field)
                            if (change.isConsumed) break
                            along += d
                            across += if (horizontal) delta.y else delta.x
                            when {
                                abs(along) > slop && abs(along) >= abs(across) -> {
                                    dragging = true
                                    along -= along.sign * slop
                                }
                                abs(across) > slop -> break
                                else -> continue
                            }
                        } else {
                            along += d
                        }
                        change.consume()
                        while (along <= -stepPx) {
                            step(1)
                            along += stepPx
                        }
                        while (along >= stepPx) {
                            step(-1)
                            along -= stepPx
                        }
                    }
                }
            }
        }
    }
}

/** How many more steps a fling at [velocity] px/s takes (signed like [Modifier.swipeSteps]'s steps), at most [FLING_MAX_STEPS]. */
internal fun flingSteps(velocity: Float, stepPx: Float): Int {
    if (abs(velocity) < FLING_MIN_VELOCITY || stepPx <= 0f) return 0
    val steps = (abs(velocity) * FLING_SECONDS / stepPx).roundToInt().coerceAtMost(FLING_MAX_STEPS)
    return -velocity.sign.toInt() * steps
}

private const val FLING_MIN_VELOCITY = 400f
private const val FLING_SECONDS = 0.18f
private const val FLING_MAX_STEPS = 12
private const val FLING_FIRST_MILLIS = 45L
private const val FLING_SLOWING_MILLIS = 12L

/**
 * Taps anywhere the modifier covers that nothing above took (a menu's or a dialog's dim, outside its card) send [action]
 * through the shell: B closes the menu as the button would.
 */
@Composable
fun Modifier.tapOutside(action: InputAction = InputAction.BACK): Modifier {
    val dispatch = LocalInputDispatch.current
    return pointerInput(action) { detectTapGestures { dispatch(action) } }
}

/**
 * A slider's line under the finger: a tap or a drag along it gives [onFraction] where the finger is (0 at the left end,
 * 1 at the right). The slider's owner rounds it to its steps.
 */
@Composable
fun Modifier.sliderDrag(onFraction: (Float) -> Unit): Modifier {
    val report by rememberUpdatedState(onFraction)
    return this
        .pointerInput(Unit) {
            detectTapGestures { report((it.x / size.width).coerceIn(0f, 1f)) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { report((it.x / size.width).coerceIn(0f, 1f)) },
            ) { change, _ ->
                change.consume()
                report((change.position.x / size.width).coerceIn(0f, 1f))
            }
        }
}
