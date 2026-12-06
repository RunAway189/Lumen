package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Recorded `api.steamcmd.net/v1/info/<appid>` answers (2026-12-05) and the fallback's silent degradation (D-6). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SteamAppInfoTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("steam/$name")) { "missing fixture $name" }.readText()

    @Test
    fun ballXPitsHashedLibraryArtIsRead() {
        val art = SteamAppInfo.parse(2062430, fixture("steamcmd-2062430.json"))!!

        assertEquals(
            listOf("776432359d586a2cf428b40cab1c3f827fc8e2dc/logo_2x.png", "776432359d586a2cf428b40cab1c3f827fc8e2dc/logo.png"),
            art.logo,
        )
        assertEquals("1d72e463611ac3e4c6f7c80a835931ce6af67893/library_hero_2x.jpg", art.hero.first())
        assertEquals("b6cabe1940c55119820eee4ed2d0b604bd5b3af4/library_600x900_2x.jpg", art.capsule.first())
        // the URL verified with curl: 200, a 640 x 360 RGBA PNG
        assertEquals(
            "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/2062430/776432359d586a2cf428b40cab1c3f827fc8e2dc/logo.png",
            SteamAppInfo.urls(2062430, art.logo).last(),
        )
    }

    @Test
    fun onlyTheEnglishArtIsTakenWhenThereAreLanguageVariants() {
        val art = SteamAppInfo.parse(1687950, fixture("steamcmd-1687950.json"))!!

        assertEquals(listOf("logo_2x.png", "logo.png"), art.logo)
        assertEquals(listOf("library_600x900_2x.jpg", "library_600x900.jpg"), art.capsule)
        assertEquals(listOf("library_hero_2x.jpg", "library_hero.jpg"), art.hero)
    }

    @Test
    fun anUnknownAppOrAChangedShapeIsNoArt() {
        assertNull(SteamAppInfo.parse(999999999, """{"data": {"999999999": {}}, "status": "success"}"""))
        assertNull(SteamAppInfo.parse(5, """{"data": [], "status": "success"}"""))
        assertNull(SteamAppInfo.parse(5, """{"data": {"5": {"common": {"library_assets_full": "x"}}}}"""))
        val noLogo = SteamAppInfo.parse(5, """{"data": {"5": {"common": {"library_assets_full": {"library_logo": {"image": 7}}}}}}""")!!
        assertTrue(noLogo.logo.isEmpty())
    }

    @Test
    fun fileNamesThatAreNotPlainAssetNamesAreIgnored() {
        val json = """{"data": {"5": {"common": {"library_assets_full": {"library_logo": {
            "image2x": {"english": "../../evil/logo.png"},
            "image": {"english": "https://evil.example/logo.png"}}}}}}}"""
        assertEquals(emptyList<String>(), SteamAppInfo.parse(5, json)!!.logo)
    }

    @Test
    fun answersAreCachedAndAMissIsNotAskedAgainSoon() = runBlocking {
        val http = ScriptedHttp { url -> if ("2062430" in url) fixture("steamcmd-2062430.json") else throw HttpNotFoundException(url, 404) }
        var now = 0L
        val source = SteamAppInfoSource(http, clock = { now })

        assertEquals(2, source.art(2062430)!!.logo.size)
        assertEquals(2, source.art(2062430)!!.logo.size)
        assertNull(source.art(1))
        assertNull(source.art(1))
        assertEquals(2, http.requests.size)

        now += SteamAppInfoSource.CACHE_MS
        source.art(2062430)
        assertEquals("asked again once the cache expired", 3, http.requests.size)
    }

    @Test
    fun aRateLimitOrServerErrorPausesEveryLookupAndThenRecovers() = runBlocking {
        var fail = true
        val http = ScriptedHttp { url -> if (fail) throw HttpStatusException(url, 429) else fixture("steamcmd-2062430.json") }
        var now = 0L
        val source = SteamAppInfoSource(http, clock = { now })

        assertNull(source.art(2062430))
        assertNull("no request while paused", source.art(1687950))
        assertEquals(1, http.requests.size)

        fail = false
        now += SteamAppInfoSource.BACKOFF_MS
        assertEquals(2, source.art(2062430)!!.logo.size)
    }

    @Test
    fun unreadableJsonOrATimeoutIsNoArt() = runBlocking {
        var body = "<html>Bad gateway</html>"
        val http = ScriptedHttp { url -> if (body == "timeout") throw java.net.SocketTimeoutException("read timed out") else body }
        val source = SteamAppInfoSource(http, clock = { 0L })

        assertNull(source.art(2062430))
        body = "timeout"
        assertNull(source.art(1687950))
    }

    @Test
    fun cancellationIsNotSwallowed() = runBlocking {
        val source = SteamAppInfoSource(ScriptedHttp { throw CancellationException("stopped") }, clock = { 0L })
        try {
            source.art(2062430)
            fail("expected the cancellation to pass through")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun theMirrorIsAllowedButNeverRetried() {
        assertTrue(UrlConnectionHttp.isAllowedHost(SteamAppInfo.HOST))
        assertEquals(0, UrlConnectionHttp.maxRetriesFor(SteamAppInfo.HOST))
        assertEquals(3, UrlConnectionHttp.maxRetriesFor(SteamStore.API_HOST))
    }

    private class ScriptedHttp(private val answer: (String) -> String) : MetadataHttp {
        val requests = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            requests += url
            return answer(url).toByteArray()
        }

        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
            get(url, headers, maxBytes)
    }
}
