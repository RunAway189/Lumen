package dev.odinportal.lumen.home.media

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** D-4: the background track ships in the APK, is credited, and follows the music volume. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AmbientTrackTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    @Test
    fun theTrackIsBundledAsOggOpusAndCredited() {
        val head = app.assets.open(MediaPlayerAmbientPlayer.ASSET).use { it.readNBytes(64) }
        assertEquals("OggS", String(head, 0, 4, Charsets.US_ASCII))
        assertTrue(String(head, Charsets.ISO_8859_1).contains("OpusHead"))
        val credits = app.assets.open("third_party/CREDITS.txt").bufferedReader().readText()
        assertTrue(credits.contains("third_party/music/selene-ost.ogg"))
        assertTrue(credits.contains("Aniki ReMake"))
    }

    @Test
    fun theMusicVolumeIsTheGain() {
        assertEquals(0f, MediaPlayerAmbientPlayer.gainOf(0))
        assertEquals(0.5f, MediaPlayerAmbientPlayer.gainOf(50))
        assertEquals(1f, MediaPlayerAmbientPlayer.gainOf(100))
        assertEquals(1f, MediaPlayerAmbientPlayer.gainOf(140))
        assertEquals(0f, MediaPlayerAmbientPlayer.gainOf(-5))
    }
}
