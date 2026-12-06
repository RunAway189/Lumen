package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.ImageView
import dev.odinportal.lumen.home.MainActivity

/**
 * Selene's guidefade on Android. A picture of the game goes over the screen at once (an accessibility overlay), Lumen
 * comes forward under it with no window animation, and the picture shrinks a little and fades. Lumen is in front where
 * the player left it, not sent home. A game that can't be pictured (a secure window, a screenshot asked too soon) gets
 * a plain fade into Lumen instead. Main thread.
 */
internal class GuideFade(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private var picture: ImageView? = null
    private var buffer: HardwareBuffer? = null
    private var fading = false

    fun enter() {
        removePicture()
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            service.mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    // The overlay can end up drawn in software, which throws on a hardware bitmap: draw a software copy.
                    val bitmap = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        ?.let { hardware -> hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() } }
                    if (bitmap == null || !showPicture(bitmap, result.hardwareBuffer)) {
                        result.hardwareBuffer.close()
                        openLumen(fade = true)
                        return
                    }
                    openLumen(fade = false)
                    main.postDelayed(::fadePicture, REVEAL_LATEST_MS)
                    main.postDelayed(::removePicture, GIVE_UP_MS)
                }

                override fun onFailure(errorCode: Int) {
                    openLumen(fade = true)
                }
            },
        )
    }

    private fun showPicture(bitmap: Bitmap, hardwareBuffer: HardwareBuffer): Boolean {
        val view = ImageView(service).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(bitmap)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "LumenGuideFade"
        }
        val added = runCatching { service.getSystemService(WindowManager::class.java).addView(view, params) }.isSuccess
        if (added) {
            picture = view
            buffer = hardwareBuffer
        }
        return added
    }

    /** Lumen's window is in front: its first frames are drawn a moment later, under the picture. */
    fun lumenInFront() {
        if (picture == null || fading) return
        main.postDelayed(::fadePicture, REVEAL_AFTER_MS)
    }

    /** Selene's StartGuideCrossfade: the game's picture shrinks a little and fades over 240 ms, easing out. */
    private fun fadePicture() {
        val view = picture ?: return
        if (fading) return
        fading = true
        view.animate()
            .alpha(0f)
            .scaleX(PICTURE_END_SCALE)
            .scaleY(PICTURE_END_SCALE)
            .setDuration(FADE_MS)
            .setInterpolator(PathInterpolator(0.33f, 1f, 0.68f, 1f))
            .withEndAction { if (picture === view) removePicture() }
            .start()
    }

    private fun removePicture() {
        main.removeCallbacksAndMessages(null)
        val view = picture
        picture = null
        fading = false
        if (view != null) runCatching { service.getSystemService(WindowManager::class.java).removeView(view) }
        buffer?.close()
        buffer = null
    }

    private fun openLumen(fade: Boolean) {
        val intent = Intent(service, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (!fade) intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val options = if (fade) {
            ActivityOptions.makeCustomAnimation(service, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
        } else {
            null
        }
        runCatching { service.startActivity(intent, options) }
    }

    private companion object {
        /** Lumen draws its first frames under the picture before the crossfade starts. */
        const val REVEAL_AFTER_MS = 50L

        /** The crossfade starts by then even if Lumen's window was never seen in front. */
        const val REVEAL_LATEST_MS = 700L
        const val FADE_MS = 240L
        const val GIVE_UP_MS = 1_500L
        const val PICTURE_END_SCALE = 0.96f
    }
}
