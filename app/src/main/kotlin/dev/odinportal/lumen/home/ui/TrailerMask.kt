package dev.odinportal.lumen.home.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import dev.odinportal.lumen.home.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Selene's trailer mask (a soft-edged 1920 x 1080 picture), decoded once for all of Lumen and off the main thread: decoded
 * where a trailer appeared, it held that frame up for some 20 ms. Half size is plenty for a gradient.
 */
object TrailerMask {
    @Volatile
    private var cached: ImageBitmap? = null

    fun cachedOrNull(): ImageBitmap? = cached

    suspend fun load(context: Context): ImageBitmap = cached ?: withContext(Dispatchers.IO) {
        cached ?: BitmapFactory.decodeResource(context.resources, R.drawable.trailer_mask, BitmapFactory.Options().apply { inSampleSize = 2 })
            .asImageBitmap()
            .also { cached = it }
    }
}

/** The trailer mask, or null for the moment it's still being read (the trailer waits for it rather than show unmasked). */
@Composable
fun rememberTrailerMask(): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val mask by produceState(TrailerMask.cachedOrNull(), context) { value = TrailerMask.load(context) }
    return mask
}
