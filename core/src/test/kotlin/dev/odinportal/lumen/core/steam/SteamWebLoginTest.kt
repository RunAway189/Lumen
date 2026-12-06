package dev.odinportal.lumen.core.steam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SteamWebLoginTest {
    @Test
    fun finalizeKeepsOnlyTransfersToAllowedHosts() {
        val transfers = SteamWebLogin.parseFinalize(finalizeAnswer(), STEAM_ID)

        assertEquals(listOf(TRANSFER_URL), transfers.map { it.url })
        assertEquals(mapOf("nonce" to "store-nonce", "auth" to "store-auth"), transfers.single().params)
        assertEquals(TRANSFER_URL, SteamWebLogin.pickTransfer(transfers)!!.url)
    }

    @Test
    fun finalizeRefusalCarriesSteamsEresult() {
        val refused = assertThrows(SteamApiException::class.java) {
            SteamWebLogin.parseFinalize(SteamHttpResponse(200, null, """{"error":15}"""), STEAM_ID)
        }
        assertEquals(15, refused.eresult)
        assertTrue(refused.isUnauthorized)

        val limited = assertThrows(SteamApiException::class.java) {
            SteamWebLogin.parseFinalize(SteamHttpResponse(429, null, "Too Many Requests"), STEAM_ID)
        }
        assertTrue(SteamWebLogin.isRateLimited(limited.status, limited.eresult))
        assertTrue(SteamWebLogin.isRateLimited(200, 25))
        assertFalse(SteamWebLogin.isRateLimited(200, 15))

        assertThrows(SteamApiException::class.java) { SteamWebLogin.parseFinalize(finalizeAnswer("76561198000000002"), STEAM_ID) }
        assertThrows(SteamApiException::class.java) { SteamWebLogin.parseFinalize(SteamHttpResponse(200, null, "{}"), STEAM_ID) }
    }

    @Test
    fun loginSecureCookieMustBeTheAccountsWellFormedJwt() {
        val token = jwt(exp = 2_000_000_000L)

        assertEquals(token, SteamWebLogin.loginSecure(transferAnswer(token), STEAM_ID)!!.jwt)
        assertNull("another account's", SteamWebLogin.loginSecure(transferAnswer(jwt(sub = "76561198000000002"), "76561198000000002"), STEAM_ID))
        assertNull("no cookie", SteamWebLogin.loginSecure(SteamHttpResponse(200, null, "{}"), STEAM_ID))
        assertNull("not a JWT", SteamWebLogin.loginSecure(SteamHttpResponse(200, null, "", mapOf("steamLoginSecure" to "$STEAM_ID%7C%7Cnope")), STEAM_ID))
        assertEquals("LoginSecure", SteamWebLogin.loginSecure(transferAnswer(token), STEAM_ID).toString())
    }

    @Test
    fun asyncConfigTokenIsValidated() {
        val token = jwt(exp = 2_000_000_000L)

        assertEquals(token, SteamWebLogin.parseAsyncConfig(asyncConfigAnswer(token), STEAM_ID))
        assertNull(SteamWebLogin.parseAsyncConfig(asyncConfigAnswer(null), STEAM_ID))
        assertNull(SteamWebLogin.parseAsyncConfig(asyncConfigAnswer(jwt(sub = "76561198000000002")), STEAM_ID))
        assertNull(SteamWebLogin.parseAsyncConfig(SteamHttpResponse(200, null, "<html>"), STEAM_ID))
    }

    @Test
    fun setCookiesAreReducedToNameAndValue() {
        val cookies = UrlConnectionSteamHttp.parseSetCookies(
            listOf(
                "steamLoginSecure=$STEAM_ID%7C%7Cabc; Path=/; Secure; HttpOnly; SameSite=None",
                "sessionid=0123456789abcdef01234567; Path=/",
                "=novalue",
                "bad name=x",
            ),
        )

        assertEquals(mapOf("steamLoginSecure" to "$STEAM_ID%7C%7Cabc", "sessionid" to "0123456789abcdef01234567"), cookies)
        assertEquals("a=1; b=2", UrlConnectionSteamHttp.cookieHeader(mapOf("a" to "1", "b" to "2")))
        assertThrows(IllegalArgumentException::class.java) { UrlConnectionSteamHttp.cookieHeader(mapOf("a" to "1\r\nX: y")) }
    }

    @Test
    fun multipartBodyIsWhatABrowserSends() {
        val body = String(UrlConnectionSteamHttp.multipartBody(mapOf("nonce" to "n", "steamID" to STEAM_ID), "B"), Charsets.UTF_8)

        assertEquals(
            "--B\r\nContent-Disposition: form-data; name=\"nonce\"\r\n\r\nn\r\n" +
                "--B\r\nContent-Disposition: form-data; name=\"steamID\"\r\n\r\n$STEAM_ID\r\n--B--\r\n",
            body,
        )
        assertThrows(IllegalArgumentException::class.java) { UrlConnectionSteamHttp.multipartBody(mapOf("x" to "a\r\n--B"), "B") }
    }

    @Test
    fun sessionIdIsTwelveRandomBytesInHex() {
        val a = SteamWebLogin.newSessionId()

        assertTrue(Regex("[0-9a-f]{24}").matches(a))
        assertFalse(a == SteamWebLogin.newSessionId())
    }
}
