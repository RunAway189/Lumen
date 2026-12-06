package dev.odinportal.lumen.home.launch

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuickScreenshotTest {
    private var now = 10_000L
    private val log = mutableListOf<String>()
    private val waiting = mutableListOf<Pair<Long, Runnable>>()
    private var shot: Bitmap? = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
    private var saves = true
    private val savedNames = mutableListOf<String>()

    private val screenshot = QuickScreenshot(
        clock = { now },
        post = { delay, run ->
            log += "wait $delay"
            waiting += delay to run
        },
        capture = { onShot ->
            log += "capture"
            onShot(shot?.let { it.copy(it.config!!, false) })
        },
        save = { bitmap, name ->
            log += "save"
            savedNames += name
            assertFalse(bitmap.isRecycled)
            saves
        },
        background = { it.run() },
        main = { it.run() },
        name = { "Hades_$now.png" },
        feedback = { ok, message -> log += "${if (ok) "ok" else "error"}: $message" },
    )

    /** The posted shot runs after its delay. */
    private fun runWaiting() {
        val (delay, run) = waiting.removeAt(0)
        now += delay
        run.run()
    }

    @Test
    fun thePanelGoesFirstAndTheShotWaitsTillItIsOffTheScreen() {
        assertTrue(screenshot.take { log += "hide" })
        assertEquals(listOf("hide", "wait ${QuickScreenshot.OFF_SCREEN_MS}"), log)
        runWaiting()
        assertEquals(listOf("hide", "wait ${QuickScreenshot.OFF_SCREEN_MS}", "capture", "save", "ok: Screenshot saved"), log)
        assertEquals(listOf("Hades_10120.png"), savedNames)
        assertFalse(screenshot.busy)
    }

    @Test
    fun aSecondShotWaitsOutAndroidsOneASecondAndOneUnderWayIsDropped() {
        screenshot.take { }
        // asked again before the first was taken: dropped
        assertFalse(screenshot.take { log += "hide again" })
        runWaiting()
        log.clear()
        now += 200
        assertTrue(screenshot.take { log += "hide" })
        assertEquals(listOf("hide", "wait ${QuickScreenshot.MIN_GAP_MS - 200}"), log)
        runWaiting()
        assertEquals(2, savedNames.size)
        log.clear()
        // long after: only the time to get the panel off the screen
        now += 60_000
        screenshot.take { }
        assertEquals(listOf("wait ${QuickScreenshot.OFF_SCREEN_MS}"), log)
    }

    @Test
    fun aRefusedOrUnsavedShotSaysSoOnceAndFreesTheButton() {
        shot = null
        screenshot.take { }
        runWaiting()
        assertEquals("error: Couldn't take a screenshot", log.last())
        assertFalse(screenshot.busy)
        shot = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        saves = false
        now += 5_000
        screenshot.take { }
        runWaiting()
        assertEquals("error: Couldn't save the screenshot", log.last())
        assertEquals(1, log.count { it.startsWith("error") && it.contains("save") })
    }

    @Test
    fun theFileIsNamedAfterTheGameAndTheTime() {
        val utc = ZoneId.of("UTC")
        // 2026-12-06 14:38:05 UTC
        val at = 1_796_567_885_000L
        assertEquals("Hollow Knight_2026-12-06_14-38-05.png", QuickScreenshot.fileName("Hollow Knight", at, utc))
        assertEquals("ACDC Live_2026-12-06_14-38-05.png", QuickScreenshot.fileName("AC/DC: Live", at, utc))
        assertEquals("Game_2026-12-06_14-38-05.png", QuickScreenshot.fileName(null, at, utc))
        assertEquals("Game_2026-12-06_14-38-05.png", QuickScreenshot.fileName(" ?*|. ", at, utc))
        assertTrue(QuickScreenshot.fileName("x".repeat(200), at, utc).length < 90)
    }

    @Test
    fun itIsSavedThroughTheMediaStoreWhereCapturesLooks() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val bitmap = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        shadowOf(resolver).registerOutputStream(android.net.Uri.withAppendedPath(collection, "1"), out)

        assertTrue(MediaStoreScreenshots(resolver).save(bitmap, "Hades_2026-12-06_14-38-05.png", 1234L))

        val insert = shadowOf(resolver).insertStatements.single()
        assertEquals(collection, insert.uri)
        val values: ContentValues = insert.contentValues
        assertEquals("Hades_2026-12-06_14-38-05.png", values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
        assertEquals("image/png", values.getAsString(MediaStore.MediaColumns.MIME_TYPE))
        assertEquals("Pictures/Screenshots/Lumen/", values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
        // Captures reads everything under Pictures/Screenshots/
        assertTrue(values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH).startsWith("Pictures/Screenshots/"))
        assertEquals(1, values.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
        // a PNG was written, then published
        val bytes = out.toByteArray()
        assertTrue(bytes.size > 8 && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte())
        val update = shadowOf(resolver).updateStatements.single()
        assertEquals(0, update.contentValues.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
    }
}
