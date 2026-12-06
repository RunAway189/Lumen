package dev.odinportal.lumen.home.media

import androidx.compose.runtime.Composable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameMusicTest {
    private class FakeSongPlayer : SongPlayer {
        override var listener: SongPlayer.Listener? = null
        val played = mutableListOf<String>()
        var stops = 0
        var level = -1

        override fun play(videoId: String, volume: Int) {
            played += videoId
            level = volume
        }

        override fun setVolume(volume: Int) {
            level = volume
        }

        override fun stop() {
            stops++
        }

        override fun release() = Unit

        @Composable
        override fun Host() = Unit
    }

    private class FakeSource(private val songs: Map<String, List<String>>) : SongSource {
        val skipped = mutableListOf<String>()
        override suspend fun songsFor(game: SongGame): List<String> = songs[game.id].orEmpty().filter { it !in skipped }
        override fun skip(game: SongGame, videoId: String) {
            skipped += videoId
        }
    }

    private val player = FakeSongPlayer()
    private val source = FakeSource(mapOf("a" to listOf("songAAAAAAA", "songAAAAAA2"), "b" to listOf("songBBBBBBB")))

    private fun TestScope.music(withoutTrailers: Boolean = false) = GameMusic(this, source) { player }.apply {
        setPreferences(songs = true, withoutTrailers = withoutTrailers, volume = 50)
        setActive(true)
    }

    @Test
    fun theSongComesWithTheTrailerCardByDefault() = runTest {
        val music = music()
        music.select(SongGame("a", "A"))
        advanceTimeBy(5_000)
        assertTrue(player.played.isEmpty())

        music.setTrailer(cardShowing = true, soundOn = false)
        runCurrent()
        assertEquals(listOf("songAAAAAAA"), player.played)
        assertEquals(50, player.level)

        music.setTrailer(cardShowing = true, soundOn = true)
        runCurrent()
        assertEquals(1, player.stops)
    }

    @Test
    fun withoutTrailersTheSongWaitsForTheSelectionToRest() = runTest {
        val music = music(withoutTrailers = true)
        music.select(SongGame("a", "A"))
        advanceTimeBy(500)
        music.select(SongGame("b", "B"))
        advanceTimeBy(900)
        assertTrue(player.played.isEmpty())
        advanceTimeBy(200)
        assertEquals(listOf("songBBBBBBB"), player.played)
    }

    @Test
    fun leavingTheHomeOrAGameStartingStopsTheSong() = runTest {
        val music = music(withoutTrailers = true)
        music.select(SongGame("a", "A"))
        advanceTimeBy(1_100)
        music.setActive(false)
        runCurrent()
        assertEquals(1, player.stops)
        music.setActive(true)
        advanceTimeBy(1_100)
        assertEquals(listOf("songAAAAAAA", "songAAAAAAA"), player.played)
    }

    @Test
    fun anUnplayableVideoIsSkippedForTheNext() = runTest {
        val music = music(withoutTrailers = true)
        music.select(SongGame("a", "A"))
        advanceTimeBy(1_100)
        player.listener!!.onUnplayable("songAAAAAAA")
        runCurrent()
        assertEquals(listOf("songAAAAAAA", "songAAAAAA2"), player.played)
        assertEquals(listOf("songAAAAAAA"), source.skipped)
    }

    @Test
    fun volumeChangesFollowAndOffStops() = runTest {
        val music = music(withoutTrailers = true)
        music.select(SongGame("a", "A"))
        advanceTimeBy(1_100)
        music.setPreferences(songs = true, withoutTrailers = true, volume = 75)
        assertEquals(75, player.level)
        music.setPreferences(songs = true, withoutTrailers = true, volume = 0)
        runCurrent()
        assertEquals(1, player.stops)
    }

    @Test
    fun theSongCountsAsPlayingOnlyOnceItIsHeardUntilItStops() = runTest {
        val music = music()
        music.select(SongGame("a", "A"))
        music.setTrailer(cardShowing = true, soundOn = false)
        runCurrent()
        // asked for, not heard yet: the background music carries on
        assertEquals(listOf("songAAAAAAA"), player.played)
        assertEquals(false, music.songPlaying)
        player.listener!!.onPlaying("songAAAAAAA")
        assertEquals(true, music.songPlaying)

        music.setTrailer(cardShowing = false, soundOn = false)
        runCurrent()
        assertEquals(false, music.songPlaying)
    }

    @Test
    fun aGameWithNoPlayableSongLeavesTheBackgroundMusic() = runTest {
        val music = music()
        music.select(SongGame("b", "B"))
        music.setTrailer(cardShowing = true, soundOn = false)
        runCurrent()
        player.listener!!.onPlaying("songBBBBBBB")
        assertEquals(true, music.songPlaying)
        // the only song stops playing in the embed: none is left
        player.listener!!.onUnplayable("songBBBBBBB")
        runCurrent()
        assertEquals(false, music.songPlaying)

        music.select(SongGame("none", "None"))
        runCurrent()
        assertEquals(false, music.songPlaying)
    }
}
