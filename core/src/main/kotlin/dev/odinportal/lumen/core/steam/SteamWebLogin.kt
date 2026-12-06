package dev.odinportal.lumen.core.steam

import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * Renewing the sign-in through Steam's own browser sign-in, as steamcommunity.com does in a browser: Steam stopped
 * renewing a browser sign-in's access token through the Web API (`GenerateAccessTokenForApp`, refused since
 * 2025-04-30), but the browser sign-in still turns the refresh token into web cookies:
 *
 * 1. `POST login.steampowered.com/jwt/finalizelogin` (multipart `nonce` = refresh token, `sessionid`, `redir`) answers
 *    with `transfer_info`: one `{url, params}` per Steam site.
 * 2. `POST` the store's transfer (`params` + `steamID`) sets the store's `steamLoginSecure` cookie: `<steamid>||<JWT>`.
 * 3. `GET store.steampowered.com/pointssummary/ajaxgetasyncconfig` with that cookie answers `data.webapi_token`, an
 *    access token for the Web API (about a day). The JWT inside the cookie works as one too and is the fallback.
 *
 * Lumen keeps signing in as a web browser (`platform_type` 2) and only ever acts on the player's own account. Every
 * answer is untrusted: hosts, ids and tokens are validated. Nothing here logs.
 */
object SteamWebLogin {
    const val LOGIN_HOST = "login.steampowered.com"
    const val COMMUNITY_HOST = "steamcommunity.com"
    const val STORE_HOST = "store.steampowered.com"

    /** The sign-in page hosts [SteamHttp.browser] may call; nothing else. */
    val HOSTS = setOf(LOGIN_HOST, COMMUNITY_HOST, STORE_HOST)

    const val ORIGIN = "https://$COMMUNITY_HOST"
    const val FINALIZE_URL = "https://$LOGIN_HOST/jwt/finalizelogin"
    const val REDIRECT = "https://$COMMUNITY_HOST/login/home/?goto="
    const val ASYNC_CONFIG_URL = "https://$STORE_HOST/pointssummary/ajaxgetasyncconfig"
    const val LOGIN_SECURE_COOKIE = "steamLoginSecure"
    const val SESSION_ID_COOKIE = "sessionid"

    /** A plain mobile Chrome, as Steam's sign-in pages expect a browser. */
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    const val TRANSFER_ATTEMPTS = 5
    const val TRANSFER_RETRY_MS = 500L
    private const val MAX_TRANSFERS = 16
    private const val MAX_PARAMS = 16
    private const val MAX_PARAM_LENGTH = 8192
    private const val MAX_URL_LENGTH = 256
    private val PARAM_NAME = Regex("[A-Za-z0-9_]{1,64}")

    class Transfer(val url: String, val params: Map<String, String>) {
        override fun toString(): String = "Transfer(${url.substringBefore('?')})"
    }

    /** The JWT out of the store's `steamLoginSecure` [cookie] (sent back as it came). [toString] never prints them. */
    class LoginSecure(val cookie: String, val jwt: String) {
        override fun toString(): String = "LoginSecure"
    }

    /** A fresh `sessionid` as the browser makes one: 12 random bytes in hex. */
    fun newSessionId(random: SecureRandom = SecureRandom()): String =
        ByteArray(12).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    fun finalizeFields(refreshToken: String, sessionId: String) = mapOf(
        "nonce" to refreshToken,
        "sessionid" to sessionId,
        "redir" to REDIRECT,
    )

    /**
     * The transfers of finalizelogin's answer for [steamId]. Steam's refusal comes as `{"error": <eresult>}` (or a bare
     * HTTP error); it is thrown as [SteamApiException] with that eresult.
     */
    fun parseFinalize(response: SteamHttpResponse, steamId: String): List<Transfer> {
        val body = try {
            JSONObject(response.body)
        } catch (_: JSONException) {
            null
        }
        val error = body?.optInt("error", 0) ?: 0
        if (error != 0 && error != EResult.OK) {
            throw SteamApiException("Steam refused the browser sign-in: ${describe(response.status, error)}", response.status, error)
        }
        if (response.status !in 200..299 || body == null) {
            throw SteamApiException("Steam didn't renew the sign-in: ${SteamWebApi.describe(response)}", response.status, response.eresult)
        }
        val answeredId = body.optString("steamID")
        if (answeredId.isNotEmpty() && answeredId != steamId) {
            throw SteamApiException("Steam renewed a different account's sign-in", response.status, response.eresult)
        }
        val list = body.optJSONArray("transfer_info")
            ?: throw SteamApiException("Steam's sign-in answer was incomplete (${SteamWebApi.describe(response)})", response.status, response.eresult)
        return (0 until minOf(list.length(), MAX_TRANSFERS)).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val url = item.optString("url").takeIf(::isTransferUrl) ?: return@mapNotNull null
            val params = item.optJSONObject("params") ?: return@mapNotNull null
            val fields = LinkedHashMap<String, String>()
            for (name in params.keys().asSequence().take(MAX_PARAMS)) {
                val value = params.opt(name)
                if (!PARAM_NAME.matches(name) || value is JSONObject || value is org.json.JSONArray || value == null || value == JSONObject.NULL) continue
                val text = value.toString()
                if (text.length > MAX_PARAM_LENGTH || text.any { it.isISOControl() }) continue
                fields[name] = text
            }
            Transfer(url, fields)
        }
    }

    /** The store's transfer (its cookie reaches ajaxgetasyncconfig), else the community's (its JWT still works). */
    fun pickTransfer(transfers: List<Transfer>): Transfer? =
        transfers.firstOrNull { URI(it.url).host == STORE_HOST } ?: transfers.firstOrNull { URI(it.url).host == COMMUNITY_HOST }

    fun transferFields(transfer: Transfer, steamId: String): Map<String, String> = transfer.params + ("steamID" to steamId)

    /** The `steamLoginSecure` cookie of a transfer's answer, when it is [steamId]'s and holds a well-formed JWT. */
    fun loginSecure(response: SteamHttpResponse, steamId: String): LoginSecure? {
        val cookie = response.cookies[LOGIN_SECURE_COOKIE]?.takeIf { it.isNotEmpty() && it != "deleted" } ?: return null
        val decoded = try {
            URLDecoder.decode(cookie, "UTF-8")
        } catch (_: IllegalArgumentException) {
            return null
        }
        val id = decoded.substringBefore("||", missingDelimiterValue = "")
        val jwt = decoded.substringAfter("||", missingDelimiterValue = "")
        if (id != steamId || !SteamWebApi.isToken(jwt) || SteamJwt.steamId(jwt) != steamId) return null
        return LoginSecure(cookie, jwt)
    }

    /** ajaxgetasyncconfig's `data.webapi_token` when it is [steamId]'s well-formed JWT, else null. */
    fun parseAsyncConfig(response: SteamHttpResponse, steamId: String): String? {
        if (response.status !in 200..299) return null
        val token = try {
            JSONObject(response.body).optJSONObject("data")?.optString("webapi_token")
        } catch (_: JSONException) {
            null
        } ?: return null
        return token.takeIf { SteamWebApi.isToken(it) && SteamJwt.steamId(it) == steamId }
    }

    /** Steam asked Lumen to slow down: HTTP 429, or eresult 25 (limit exceeded) / 84 (rate limit exceeded). */
    fun isRateLimited(status: Int?, eresult: Int?): Boolean =
        status == 429 || eresult == EResult.LIMIT_EXCEEDED || eresult == EResult.RATE_LIMIT_EXCEEDED

    private fun describe(status: Int, eresult: Int) = "HTTP $status (eresult $eresult)"

    private fun isTransferUrl(url: String): Boolean {
        if (url.isEmpty() || url.length > MAX_URL_LENGTH) return false
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && (uri.host == STORE_HOST || uri.host == COMMUNITY_HOST)
    }
}
