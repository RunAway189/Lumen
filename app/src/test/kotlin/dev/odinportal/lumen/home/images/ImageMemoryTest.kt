package dev.odinportal.lumen.home.images

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lumen's image cache gives memory back when it goes behind a game: on TRIM_MEMORY_UI_HIDDEN the memory cache shrinks to
 * [LumenImages.BACKGROUND_CACHE_SHARE] of its size (what's on screen stays, held by the screen itself), and it grows back
 * once Lumen is in front again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageMemoryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theMemoryCacheShrinksWhileHiddenAndGrowsBackInFront() {
        val loader = LumenImages.newImageLoader(app)
        val cache = checkNotNull(loader.memoryCache)
        val full = cache.maxSize
        assertTrue(full > 0)
        // the first request registers Coil's memory callbacks, as it does in the app
        val result = runBlocking { loader.execute(ImageRequest.Builder(app).data(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)).build()) }
        assertTrue(result is SuccessResult)

        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals((full * LumenImages.BACKGROUND_CACHE_SHARE).toLong(), cache.maxSize)

        Robolectric.buildActivity(ComponentActivity::class.java).create().start()
        assertEquals("back in front, the cache has its full size again", full, cache.maxSize)
        loader.shutdown()
    }
}
