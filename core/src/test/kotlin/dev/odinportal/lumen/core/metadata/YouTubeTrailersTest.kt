package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YouTubeTrailersTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("youtube/$name")) { "missing fixture $name" }.readText()

    private val want = TitleMatcher.compact("Genshin Impact")

    private fun result(title: String, seconds: Int?) = YouTubeTrailers.Result("abcdefghijk", title, seconds)

    @Test
    fun resultsPageRenderersAreParsedInOrder() {
        val results = YouTubeTrailers.parseResults(fixture("genshin_results.html"))

        assertEquals(3, results.size)
        assertEquals(YouTubeTrailers.Result("TAlKhARUcoY", "Teyvat Chapter Storyline Preview: Travail｜Genshin Impact (Contains spoilers)", 259), results[0])
        assertEquals(YouTubeTrailers.Result("HLUY1nICQRY", "Genshin Impact - Official Launch Trailer", 123), results[1])
    }

    @Test
    fun theFirstResultPassingSelenesFiltersWins() {
        val picked = YouTubeTrailers.pick("Genshin Impact", YouTubeTrailers.parseResults(fixture("genshin_results.html")))!!
        assertEquals("HLUY1nICQRY", picked.videoId)

        val trailer = YouTubeTrailers.toTrailer(picked)
        assertEquals("HLUY1nICQRY", trailer.youtubeId)
        assertEquals("https://i.ytimg.com/vi/HLUY1nICQRY/hqdefault.jpg", trailer.posterUri)
        assertNull(trailer.dashUrl)
        assertNull(trailer.mp4Url)
    }

    @Test
    fun filtersAcceptOfficialTrailersOnly() {
        assertTrue(YouTubeTrailers.accepts(want, result("Genshin Impact - Official Trailer", 120)))
        assertTrue(YouTubeTrailers.accepts(want, result("Version 7.2 Trailer | GENSHIN IMPACT", 30)))
        assertTrue(YouTubeTrailers.accepts(want, result("Genshin Impact Launch Trailer", 330)))
        assertFalse("reaction", YouTubeTrailers.accepts(want, result("Genshin Impact Official Trailer REACTION", 120)))
        assertFalse("review", YouTubeTrailers.accepts(want, result("Genshin Impact Trailer Review", 120)))
        assertFalse("fan made", YouTubeTrailers.accepts(want, result("Genshin Impact Fan Made Trailer", 120)))
        assertFalse("mod", YouTubeTrailers.accepts(want, result("Genshin Impact Mod Trailer", 120)))
        assertFalse("too long", YouTubeTrailers.accepts(want, result("Genshin Impact - Official Trailer", 331)))
        assertFalse("too short", YouTubeTrailers.accepts(want, result("Genshin Impact - Official Trailer", 29)))
        assertFalse("no length (live)", YouTubeTrailers.accepts(want, result("Genshin Impact - Official Trailer", null)))
        assertFalse("name missing", YouTubeTrailers.accepts(want, result("Official Launch Trailer", 120)))
        assertFalse("part of the name", YouTubeTrailers.accepts(want, result("Genshin Official Trailer", 120)))
        assertFalse("not a trailer", YouTubeTrailers.accepts(want, result("Genshin Impact - Official Teaser", 120)))
    }

    @Test
    fun durationsAndSearchUrl() {
        assertEquals(259, YouTubeTrailers.parseDuration("4:19"))
        assertEquals(3723, YouTubeTrailers.parseDuration("1:02:03"))
        assertNull(YouTubeTrailers.parseDuration("LIVE"))
        assertEquals(
            "https://www.youtube.com/results?search_query=Honkai%3A+Star+Rail+official+trailer&hl=en",
            YouTubeTrailers.searchUrl("Honkai: Star Rail"),
        )
        assertNull(YouTubeTrailers.pick("GO", listOf(result("GO official trailer", 60))))
    }

    @Test
    fun searchFetchesTheResultsPageWithADesktopBrowserAgent() = runBlocking {
        val requests = mutableListOf<Pair<String, Map<String, String>>>()
        val http = object : MetadataHttp {
            override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
                requests += url to headers
                assertEquals(MetadataHttp.MAX_PAGE_BYTES, maxBytes)
                return fixture("genshin_results.html").toByteArray()
            }

            override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int) =
                error("no POST expected")
        }

        val trailer = YouTubeTrailerSearch(http).find("Genshin Impact")

        assertEquals("HLUY1nICQRY", trailer!!.youtubeId)
        val (url, headers) = requests.single()
        assertEquals("https://www.youtube.com/results?search_query=Genshin+Impact+official+trailer&hl=en", url)
        assertTrue(headers.getValue("User-Agent").startsWith("Mozilla/5.0"))
    }
}
