package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import kotlinx.coroutines.flow.StateFlow

/**
 * A short message over the game ("Screenshot saved"): Lumen's glass pill at the top of the screen for [SHOW_MS], drawn in an
 * accessibility overlay that takes no touch and no focus, so the game keeps playing under it. Gone at once when the next
 * screenshot is taken. Main thread.
 */
internal class OverlayToast(private val service: AccessibilityService, private val uiSettings: StateFlow<UiSettings>) {
    private val main = Handler(Looper.getMainLooper())
    private var shown: Pair<ComposeView, OverlayOwner>? = null
    private val removal = Runnable { removeNow() }

    fun show(message: String, ok: Boolean) {
        removeNow()
        val settings = uiSettings.value
        val owner = OverlayOwner()
        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                val alpha = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    val motion = if (settings.reducedMotion) 0 else FADE_MS
                    alpha.animateTo(1f, tween(motion, easing = LumenEasing.CubicOut))
                    kotlinx.coroutines.delay(SHOW_MS - 2L * motion)
                    alpha.animateTo(0f, tween(motion, easing = LumenEasing.CubicOut))
                }
                LumenTheme(settings = settings, reducedMotion = settings.reducedMotion) {
                    QuickToast(message, ok, Modifier.graphicsLayer { this.alpha = alpha.value })
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (service.resources.displayMetrics.heightPixels * TOP_SHARE).toInt()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "LumenToast"
        }
        val added = runCatching { service.getSystemService(WindowManager::class.java).addView(view, params) }
            .onFailure { LumenLog.w(TAG, "toast: add failed", error = it) }
            .isSuccess
        if (!added) {
            owner.destroy()
            return
        }
        shown = view to owner
        main.postDelayed(removal, SHOW_MS + REMOVE_GRACE_MS)
    }

    fun removeNow() {
        main.removeCallbacks(removal)
        val (view, owner) = shown ?: return
        shown = null
        owner.destroy()
        runCatching { service.getSystemService(WindowManager::class.java).removeView(view) }
    }

    private companion object {
        const val TAG = "LumenToast"
        const val SHOW_MS = 1_600L
        const val FADE_MS = 160
        const val REMOVE_GRACE_MS = 100L

        /** The pill's top, as a share of the screen's height. */
        const val TOP_SHARE = 0.05f
    }
}

/** The toast's pill: a tick or an error sign and one short line, on Lumen's glass. */
@Composable
internal fun QuickToast(message: String, ok: Boolean, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    Row(
        modifier
            .padding(12.su)
            .background(colors.glass97, Lumen.shapes.chip)
            .border(Lumen.strokes.hairline, colors.ink15, Lumen.shapes.chip)
            .testTag(TOAST_TAG)
            .padding(horizontal = 26.su, vertical = 14.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LumenIconImage(if (ok) LumenIcon.DONE else LumenIcon.ERROR, if (ok) colors.success else colors.warning, Modifier.size(28.su))
        LText(message, Lumen.typography.bodyStrong, Modifier.padding(start = 12.su), maxLines = 1)
    }
}

internal const val TOAST_TAG = "quick:toast"
