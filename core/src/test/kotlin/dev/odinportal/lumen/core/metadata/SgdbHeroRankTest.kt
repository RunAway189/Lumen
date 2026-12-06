package dev.odinportal.lumen.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Test

/** Blurry backgrounds (user, 2026-12-05): a hero that can fill 1920x1080 without stretching wins over a better-voted small one. */
class SgdbHeroRankTest {
    private fun hero(name: String, width: Int, height: Int, score: Int) = SgdbImage("https://cdn/$name.jpg", width, height, "image/jpeg", score)

    @Test
    fun aHeroTallEnoughToFillTheScreenComesFirstThenVotesThenSize() {
        val small = hero("small", 1920, 620, score = 40)
        val big = hero("big", 3840, 1240, score = 2)
        val bigger = hero("bigger", 3840, 1240, score = 9)
        val mid = hero("mid", 1600, 650, score = 50)

        val ranked = SteamGridDb.sharpestHeroesFirst(listOf(small, big, mid, bigger))

        assertEquals(listOf(bigger, big, mid, small), ranked)
    }
}
