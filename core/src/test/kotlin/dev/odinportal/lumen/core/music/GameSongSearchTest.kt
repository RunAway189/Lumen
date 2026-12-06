package dev.odinportal.lumen.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSongSearchTest {
    private fun fixture(): String = checkNotNull(javaClass.classLoader).getResource("youtube_search_cyberpunk.html").readText()

    @Test
    fun readsResultsFromYouTubesSearchPage() {
        val results = GameSongSearch.parseResults(fixture())

        assertTrue(results.size >= 3)
        assertEquals("tAxrYT06PSM", results.first().videoId)
        assertEquals("Cyberpunk 2077 - Main Menu Music | Best Quality | HQ 💽 🎼", results.first().title)
        assertEquals(616, results.first().seconds)
    }

    @Test
    fun picksTheGamesOwnMusicFirst() {
        val candidates = listOf(
            SongCandidate("aaaaaaaaaaa", "Cyberpunk 2077 Review - Is It Worth It?", 900),
            SongCandidate("bbbbbbbbbbb", "Hyper - Spoiler", 210),
            SongCandidate("ccccccccccc", "Cyberpunk 2077 music", 240),
            SongCandidate("ddddddddddd", "Cyberpunk 2077 - Main Menu Theme (OST)", 300),
            SongCandidate("eeeeeeeeeee", "Cyberpunk 2077 main theme #shorts", 20),
            SongCandidate("fffffffffff", "Cyberpunk 2077 on Snapdragon 8 Gen 2 | 60 fps", 600),
            SongCandidate("ggggggggggg", "Cyberpunk 2077 - Night City at dawn", 300),
        )

        assertEquals(listOf("ddddddddddd", "ccccccccccc"), GameSongSearch.pick("Cyberpunk 2077™", candidates))
    }

    @Test
    fun lengthsAndQuery() {
        assertEquals(245, GameSongSearch.parseLength("4:05"))
        assertEquals(3723, GameSongSearch.parseLength("1:02:03"))
        assertEquals("Hades II main theme OST", GameSongSearch.query("Hades II™"))
    }
}
