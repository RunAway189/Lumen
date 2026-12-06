package dev.odinportal.lumen.home.theme

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.ContextThemeWrapper
import dev.odinportal.lumen.home.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Lumen's home window shows the wallpaper so a game that quits by itself goes home with Android's wallpaper
 * transition (the game slides down over a still Lumen) instead of the sideways task-close slide (device 2026-12-06).
 * The window background must stay opaque so the wallpaper itself never shows through Lumen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WallpaperWindowTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun homeTheme(): ContextThemeWrapper {
        val info = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), PackageManager.GET_META_DATA)
        return ContextThemeWrapper(app, info.themeResource)
    }

    @Test
    fun homeWindowShowsTheWallpaper() {
        val a = homeTheme().obtainStyledAttributes(intArrayOf(android.R.attr.windowShowWallpaper))
        try {
            assertTrue(a.getBoolean(0, false))
        } finally {
            a.recycle()
        }
    }

    @Test
    fun homeWindowBackgroundStaysOpaque() {
        val a = homeTheme().obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
        val background: Drawable = try {
            a.getDrawable(0)!!
        } finally {
            a.recycle()
        }
        @Suppress("DEPRECATION")
        assertEquals(PixelFormat.OPAQUE, background.opacity)
    }
}
