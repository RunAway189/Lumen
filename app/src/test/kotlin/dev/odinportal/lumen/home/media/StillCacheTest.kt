package dev.odinportal.lumen.home.media

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillCacheTest {
    private fun still() = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).asImageBitmap()

    @Test
    fun stillsAreKeptWhileLumenIsInFront() {
        val cache = StillCache(1024 * 1024)
        cache.put("a", still())
        // a running-low signal while Lumen is in front keeps what the screen may show next
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertNotNull(cache.get("a"))
        assertEquals(16 * 9 * 4, cache.bytes)
    }

    @Test
    fun goingBehindAGameLetsTheStillsGo() {
        for (level in listOf(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)) {
            val cache = StillCache(1024 * 1024)
            cache.put("a", still())
            cache.onTrimMemory(level)
            assertNull(cache.get("a"))
            assertEquals(0, cache.bytes)
        }
    }
}
