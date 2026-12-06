package dev.odinportal.lumen.home.shell

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.media.GameMusic
import dev.odinportal.lumen.home.media.SongGame
import dev.odinportal.lumen.home.media.SongPlayer
import dev.odinportal.lumen.home.media.SongSource
import dev.odinportal.lumen.home.media.TrailerFormat
import dev.odinportal.lumen.home.media.TrailerRequest
import dev.odinportal.lumen.home.media.TrailerSlot
import dev.odinportal.lumen.home.media.TrailerSource
import dev.odinportal.lumen.home.media.TrailerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The shell frees the trailer and song players when Lumen goes out of sight (onStop) or the system trims memory from
 * TRIM_MEMORY_UI_HIDDEN up, and only stops them on pause, dim or idle.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MediaPlayerReleaseShellTest {
    private class FakeSongPlayer : SongPlayer {
        override var listener: SongPlayer.Listener? = null
        var released = false
        override fun play(videoId: String, volume: Int) = Unit
        override fun setVolume(volume: Int) = Unit
        override fun stop() = Unit
        override fun release() {
            released = true
        }

        @Composable
        override fun Host() = Unit
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val songPlayers = mutableListOf<FakeSongPlayer>()
    private val songs = object : SongSource {
        override suspend fun songsFor(game: SongGame): List<String> = listOf("songAAAAAAA")
        override fun skip(game: SongGame, videoId: String) = Unit
    }
    private val shell = FakeShell(
        games = listOf(fakeGame(1)),
        scope = scope,
        songs = songs,
        songPlayers = { FakeSongPlayer().also { songPlayers += it } },
    )
    private val controller by lazy { ShellController(shell.deps, startWithOnboarding = false) }
    private val owner = Any()

    @After
    fun tearDown() = scope.cancel()

    private fun settle(millis: Long = 3_000) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun startTrailerAndSong() {
        controller.onLumenResumed()
        controller.trailers.request(
            owner,
            TrailerRequest(TrailerSlot.LIBRARY_BOX, "g", TrailerSource("https://example.test/g.mpd", TrailerFormat.DASH)),
        )
        controller.music.select(SongGame("g", "G"))
        settle()
    }

    @Test
    fun pausingStopsThePlayersAndHidingFreesThem() {
        shell.preferences.songs.value = true
        shell.preferences.songsAlone.value = true
        startTrailerAndSong()
        val trailer = shell.trailerPlayers.created.single()
        assertTrue(trailer.isPlaying)
        val song = songPlayers.single()

        controller.onLumenPaused()
        settle(GameMusic.SETTLE_MS)
        assertFalse(trailer.isPlaying)
        assertFalse("a pause only stops the trailer player", trailer.released)
        assertFalse(song.released)

        controller.onLumenStopped()
        assertTrue(trailer.released)
        assertNull(controller.trailers.player)
        assertTrue(song.released)
        assertNull(controller.music.player)

        controller.onLumenResumed()
        settle()
        assertEquals("the next trailer makes a new player", 2, shell.trailerPlayers.created.size)
        assertTrue(shell.trailerPlayers.created.last().isPlaying)
        assertEquals(2, songPlayers.size)
        assertFalse(songPlayers.last().released)
    }

    @Test
    fun trimMemoryFromUiHiddenUpFreesThePlayers() {
        shell.preferences.songs.value = true
        shell.preferences.songsAlone.value = true
        startTrailerAndSong()
        val trailer = shell.trailerPlayers.created.single()

        controller.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertFalse(trailer.released)
        assertFalse(songPlayers.single().released)

        controller.onLumenPaused()
        controller.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue(trailer.released)
        assertTrue(songPlayers.single().released)
        assertNull(controller.music.player)
        assertEquals(TrailerState.Idle, controller.trailers.state)
    }
}
