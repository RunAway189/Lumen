package dev.odinportal.lumen.core.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NewsParserTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test
    fun rockPaperShotgunsItemsHaveTheirPicturesAndDates() {
        val items = NewsParser.parse(fixture("news_rps.xml"), "https://www.rockpapershotgun.com/feed", "Rock Paper Shotgun")
        assertEquals(3, items.size)
        val first = items.first()
        assertTrue(first.title.startsWith("Motive Studio's Iron Man flies"))
        assertTrue(first.url.startsWith("https://www.rockpapershotgun.com/motive-studios-iron-man"))
        assertTrue(first.image!!.startsWith("https://assetsio.gnwcdn.com/marvels-iron-man.jpg?width=690&quality=85"))
        assertEquals(java.time.Instant.parse("2026-12-03T17:30:00Z").toEpochMilli(), first.publishedAt)
        assertTrue("the text becomes a plain summary", first.summary.isNotEmpty() && !first.summary.contains("<"))
        assertEquals("Rock Paper Shotgun", first.source)
    }

    @Test
    fun pcGamersCdataTitlesAndEntitiesReadPlainly() {
        val items = NewsParser.parse(fixture("news_pcgamer.xml"), "https://www.pcgamer.com/rss/", "PC Gamer")
        assertEquals(3, items.size)
        assertTrue(items.first().title.startsWith("I just found my favorite car yet in GTA 6"))
        assertTrue(items.all { it.image?.startsWith("https://cdn.mos.cms.futurecdn.net/") == true })
        val pcgamesn = NewsParser.parse(fixture("news_pcgamesn.xml"), "https://www.pcgamesn.com/mainrss.xml", "PCGamesN")
        assertTrue(pcgamesn.any { it.title.startsWith("Gray Zone Warfare's most realistic update yet makes every shot count: \"No more bullet sponges\"") })
    }

    @Test
    fun aSteamGamesNewsUsesItsArtWhenAPostHasNoPicture() {
        val items = NewsParser.parse(fixture("news_steam.xml"), "https://store.steampowered.com/feeds/news/app/1091500/", "Cyberpunk 2077", game = true, fallbackImage = "file:///art.jpg")
        assertEquals(3, items.size)
        assertTrue(items.all { it.game && it.source == "Cyberpunk 2077" })
        assertTrue(items.all { it.image != null })
        assertTrue(items.first().title.startsWith("It’s All About You!"))
    }

    @Test
    fun onlyHttpsLinksAreKept() {
        assertNull(NewsParser.resolve("https://a.com/feed", "javascript:alert(1)"))
        assertNull(NewsParser.resolve("https://a.com/feed", "http://a.com/x"))
        assertEquals("https://a.com/post/1", NewsParser.resolve("https://a.com/feed/", "/post/1"))
    }

    @Test
    fun datesReadInBothFeedFormats() {
        assertEquals(java.time.Instant.parse("2026-11-27T14:20:26Z").toEpochMilli(), NewsParser.parseDate("Fri, 27 Nov 2026 14:20:26 +0000"))
        assertEquals(java.time.Instant.parse("2026-12-03T08:00:00Z").toEpochMilli(), NewsParser.parseDate("2026-12-03T10:00:00+02:00"))
        assertEquals(0L, NewsParser.parseDate("someday"))
    }
}
