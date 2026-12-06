package dev.odinportal.lumen.home.launch

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import dev.odinportal.lumen.core.diagnostics.LumenLog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The quick panel's Screenshot (ADR-0020): the panel (and an earlier "Screenshot saved") goes first, the accessibility
 * service pictures the screen once they are off it, and the picture is saved as a PNG in Pictures/Screenshots/Lumen, where
 * Captures finds it. Android lets an accessibility service take about one screenshot a second, so a shot never starts
 * sooner than [MIN_GAP_MS] after the last; one asked for while another is under way is dropped. Nothing runs between
 * shots. Main thread, except [save] (on [background]).
 */
internal class QuickScreenshot(
    private val clock: () -> Long,
    /** Runs on the main thread after the delay. */
    private val post: (delayMillis: Long, Runnable) -> Unit,
    /** Pictures the screen; the callback gets a software bitmap, or null when Android refused (a secure window, too soon). */
    private val capture: (onShot: (Bitmap?) -> Unit) -> Unit,
    /** Saves the bitmap as a PNG named so; true when it was saved. Called on [background]. */
    private val save: (Bitmap, String) -> Boolean,
    private val background: (Runnable) -> Unit,
    private val main: (Runnable) -> Unit,
    /** The file name for a shot taken now. */
    private val name: () -> String,
    /** One short message: [ok] false for an error. */
    private val feedback: (ok: Boolean, message: String) -> Unit,
) {
    private var lastShotAt = Long.MIN_VALUE / 2
    var busy = false
        private set

    /** Takes a screenshot of the game alone: [hideOverlays] removes Lumen's windows first. False when one is under way. */
    fun take(hideOverlays: () -> Unit): Boolean {
        if (busy) return false
        busy = true
        hideOverlays()
        val wait = maxOf(OFF_SCREEN_MS, lastShotAt + MIN_GAP_MS - clock())
        post(wait, Runnable { shoot() })
        return true
    }

    private fun shoot() {
        lastShotAt = clock()
        val fileName = name()
        capture { bitmap ->
            if (bitmap == null) {
                busy = false
                feedback(false, FAILED)
                return@capture
            }
            background(
                Runnable {
                    val saved = runCatching { save(bitmap, fileName) }
                        .onFailure { LumenLog.w(TAG, "screenshot: save failed", error = it) }
                        .getOrDefault(false)
                    bitmap.recycle()
                    main(
                        Runnable {
                            busy = false
                            if (saved) feedback(true, SAVED) else feedback(false, NOT_SAVED)
                        },
                    )
                },
            )
        }
    }

    companion object {
        private const val TAG = "LumenScreenshot"

        /** A removed overlay window is off the screen within a few frames. */
        const val OFF_SCREEN_MS = 120L

        /** Android's limit for an accessibility service's screenshots is about one a second. */
        const val MIN_GAP_MS = 1_050L

        const val SAVED = "Screenshot saved"
        const val FAILED = "Couldn't take a screenshot"
        const val NOT_SAVED = "Couldn't save the screenshot"

        /** Where Lumen's screenshots go: under Pictures/Screenshots, which Captures reads. */
        const val FOLDER = "Pictures/Screenshots/Lumen/"

        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        private const val MAX_TITLE = 60

        /** "Hollow Knight_2026-12-06_14-38-05.png": the game (characters no file may hold left out) and the local time. */
        fun fileName(title: String?, epochMillis: Long, zone: ZoneId): String {
            val clean = title.orEmpty()
                .filterNot { it.isISOControl() || it in "\\/:*?\"<>|" }
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.')
                .take(MAX_TITLE)
                .trim()
                .ifEmpty { "Game" }
            return "${clean}_${STAMP.format(Instant.ofEpochMilli(epochMillis).atZone(zone))}.png"
        }
    }
}

/**
 * Saves screenshots through the media store, which needs no permission for Lumen's own files: pending while it is written,
 * so Captures and galleries never see half a picture, and removed again if writing fails.
 */
internal class MediaStoreScreenshots(private val resolver: ContentResolver) {
    fun save(bitmap: Bitmap, fileName: String, takenAt: Long): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, QuickScreenshot.FOLDER)
            put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return false
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        }.getOrDefault(false)
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return false
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return true
    }
}
