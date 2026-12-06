package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The artwork server address (D-6) and which way SteamGridDB is reached. */
class ArtServerTest {
    private val key = "0123456789abcdef0123456789abcdef"

    @Test
    fun anHttpsAddressIsNormalized() {
        assertEquals("https://lumen-art.me.workers.dev", ArtServer.normalize("https://lumen-art.me.workers.dev"))
        assertEquals("https://lumen-art.me.workers.dev", ArtServer.normalize("  HTTPS://Lumen-Art.me.workers.dev/ "))
        assertEquals("https://lumen-art.me.workers.dev", ArtServer.normalize("https://lumen-art.me.workers.dev/api/v2/"))
        assertEquals("https://art.example.com:8443/lumen", ArtServer.normalize("https://art.example.com:8443/lumen/"))
        assertEquals("https://art.example.com", ArtServer.normalize("https://art.example.com:443"))
    }

    @Test
    fun anythingButAPlainHttpsAddressIsRefused() {
        for (bad in listOf(
            null, "", "   ", "http://lumen-art.me.workers.dev", "lumen-art.me.workers.dev", "ftp://x.example",
            "https://", "https:///path", "https://user:pass@x.example", "https://x.example/?key=1", "https://x.example/#a",
            "https://x example.com", "javascript:alert(1)", "https://" + "a".repeat(ArtServer.MAX_URL_LENGTH) + ".com",
        )) {
            assertNull(bad, ArtServer.normalize(bad))
        }
    }

    @Test
    fun aPersonalKeyWinsOverTheArtworkServer() {
        val access = SgdbAccess.resolve(key, "https://lumen-art.me.workers.dev")
        assertTrue(access is SgdbAccess.PersonalKey)
        assertEquals("https://www.steamgriddb.com/api/v2/", access!!.apiBase)
        assertEquals(mapOf("Authorization" to "Bearer $key"), access.headers)
        assertEquals("the key is never printed", "PersonalKey", access.toString())
    }

    @Test
    fun withoutAKeyTheArtworkServerIsAskedWithNoAuthorization() {
        val access = SgdbAccess.resolve(null, "https://lumen-art.me.workers.dev/")!!
        assertTrue(access is SgdbAccess.Proxy)
        assertEquals("https://lumen-art.me.workers.dev/api/v2/", access.apiBase)
        assertEquals(mapOf("X-Lumen-Client" to "1"), access.headers)
        assertEquals(
            "https://lumen-art.me.workers.dev/api/v2/logos/game/42?types=static&nsfw=false&humor=false&epilepsy=false",
            SteamGridDb.logosUrl(42, access.apiBase),
        )
        assertEquals("https://lumen-art.me.workers.dev/api/v2/games/steam/2062430", SteamGridDb.steamGameUrl(2062430, access.apiBase))
        assertEquals("https://lumen-art.me.workers.dev/api/v2/search/autocomplete/Ball%20x%20Pit", SteamGridDb.searchUrl("Ball x Pit", access.apiBase))
    }

    @Test
    fun withNeitherOrAnInvalidOneSteamGridDbIsNotAsked() {
        assertNull(SgdbAccess.resolve(null, null))
        assertNull(SgdbAccess.resolve("not-a-key", "http://insecure.example"))
        assertTrue("a malformed key falls through to the server", SgdbAccess.resolve("not-a-key", "https://a.example") is SgdbAccess.Proxy)
    }

    @Test
    fun theHttpClientAllowsOnlyTheConfiguredServerBesidesItsList() {
        assertEquals("lumen-art.me.workers.dev", ArtServer.host("https://lumen-art.me.workers.dev"))
        assertTrue(!UrlConnectionHttp.isAllowedHost("lumen-art.me.workers.dev"))
        val http = UrlConnectionHttp("test", extraHosts = { setOf("lumen-art.me.workers.dev") })
        for (refused in listOf("https://other.workers.dev/api/v2/x", "http://lumen-art.me.workers.dev/api/v2/x")) {
            assertThrows(refused, IllegalArgumentException::class.java) { runBlocking { http.get(refused) } }
        }
    }
}
