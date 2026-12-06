package dev.odinportal.lumen.core.steam

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * One Steam answer. [eresult] is Steam's `x-eresult` header, which carries the real outcome of most calls. [cookies] holds
 * the name and value of each `Set-Cookie` of a sign-in page's answer (never logged, never kept beyond the renewal).
 */
class SteamHttpResponse(val status: Int, val eresult: Int?, val body: String, val cookies: Map<String, String> = emptyMap()) {
    override fun toString(): String = "SteamHttpResponse(status=$status, eresult=$eresult)"
}

/**
 * The only door to Steam's account endpoints. Non-2xx answers are returned, not thrown, so callers can show the status
 * and eresult; a network failure throws [IOException].
 */
interface SteamHttp {
    suspend fun get(url: String): SteamHttpResponse
    suspend fun postForm(url: String, fields: Map<String, String>): SteamHttpResponse

    /**
     * One of Steam's browser sign-in pages ([SteamWebLogin.HOSTS] only), asked for as a browser does: [fields] as a
     * multipart POST, or a GET when null, with [cookies] sent. The answer's `Set-Cookie`s come back in
     * [SteamHttpResponse.cookies]; nothing is kept between calls.
     */
    suspend fun browser(url: String, fields: Map<String, String>?, cookies: Map<String, String>): SteamHttpResponse
}

/**
 * HTTPS only: the Web API on api.steampowered.com, and Steam's browser sign-in pages on [SteamWebLogin.HOSTS]. No
 * redirects, no cookie jar, no caching, a size cap. URLs, cookies and tokens are never logged.
 */
class UrlConnectionSteamHttp(private val userAgent: String) : SteamHttp {
    override suspend fun get(url: String): SteamHttpResponse = request(url, null, null)

    override suspend fun postForm(url: String, fields: Map<String, String>): SteamHttpResponse {
        val body = fields.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
        return request(url, Body("application/x-www-form-urlencoded", body.toByteArray(Charsets.UTF_8)), null)
    }

    override suspend fun browser(url: String, fields: Map<String, String>?, cookies: Map<String, String>): SteamHttpResponse =
        request(url, fields?.let(::multipart), cookies)

    private class Body(val contentType: String, val bytes: ByteArray)

    private suspend fun request(url: String, body: Body?, cookies: Map<String, String>?): SteamHttpResponse = withContext(Dispatchers.IO) {
        val parsed = URL(url)
        requireAllowed(parsed.protocol, parsed.host, web = cookies != null)
        val connection = parsed.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (cookies != null) {
                // Steam's sign-in pages answer a browser: the headers steamcommunity.com's own page sends
                connection.setRequestProperty("User-Agent", SteamWebLogin.BROWSER_USER_AGENT)
                connection.setRequestProperty("Accept", "application/json, text/plain, */*")
                connection.setRequestProperty("Origin", SteamWebLogin.ORIGIN)
                connection.setRequestProperty("Referer", "${SteamWebLogin.ORIGIN}/")
                if (cookies.isNotEmpty()) connection.setRequestProperty("Cookie", cookieHeader(cookies))
            } else {
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "application/json")
            }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", body.contentType)
                connection.setFixedLengthStreamingMode(body.bytes.size)
                connection.outputStream.use { it.write(body.bytes) }
            }
            val status = connection.responseCode
            val eresult = connection.getHeaderField("x-eresult")?.trim()?.toIntOrNull()
            val received = if (cookies == null) {
                emptyMap()
            } else {
                parseSetCookies(connection.headerFields.entries.filter { it.key.equals("Set-Cookie", ignoreCase = true) }.flatMap { it.value })
            }
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { String(readCapped(it), Charsets.UTF_8) } ?: ""
            SteamHttpResponse(status, eresult, text, received)
        } catch (e: IOException) {
            val redacted = e.message?.replace(url, url.substringBefore('?'))
            throw IOException(listOfNotNull(e.javaClass.simpleName, redacted).joinToString(": "))
        } finally {
            connection.disconnect()
        }
    }

    private fun readCapped(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > MAX_BYTES) throw IOException("Steam's answer is larger than $MAX_BYTES bytes")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_BYTES = 8 * 1024 * 1024
        private const val MAX_COOKIES = 32
        private const val MAX_COOKIE_LENGTH = 8192
        private val COOKIE_NAME = Regex("[A-Za-z0-9_-]{1,64}")
        private val FIELD_NAME = Regex("[A-Za-z0-9_\\-\\[\\]]{1,64}")

        /**
         * Throws [IllegalArgumentException] unless the call is HTTPS to the Web API host, or with [web] to one of Steam's
         * sign-in page hosts. Every other host is refused.
         */
        fun requireAllowed(protocol: String, host: String, web: Boolean) {
            val allowed = if (web) SteamWebLogin.HOSTS else setOf(SteamWebApi.HOST)
            require(protocol.lowercase() == "https" && host.lowercase() in allowed) {
                "Lumen only talks to ${allowed.sorted().joinToString { "https://$it" }} for this Steam call"
            }
        }

        /** The name and value of each `Set-Cookie` line (attributes dropped); malformed or oversized ones are skipped. */
        fun parseSetCookies(lines: List<String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (line in lines.take(MAX_COOKIES)) {
                val pair = line.substringBefore(';')
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (!COOKIE_NAME.matches(name) || value.length > MAX_COOKIE_LENGTH || value.any { it.isISOControl() || it == ';' }) continue
                out[name] = value
            }
            return out
        }

        fun cookieHeader(cookies: Map<String, String>): String = cookies.entries.joinToString("; ") { (name, value) ->
            require(COOKIE_NAME.matches(name) && value.none { it.isISOControl() || it == ';' }) { "Lumen won't send a malformed cookie" }
            "$name=$value"
        }

        /** [fields] as `multipart/form-data`, the way Steam's sign-in page posts them. */
        fun multipartBody(fields: Map<String, String>, boundary: String): ByteArray = buildString {
            fields.forEach { (name, value) ->
                require(FIELD_NAME.matches(name) && value.none { it == '\r' || it == '\n' }) { "Lumen won't send a malformed form field" }
                append("--").append(boundary).append("\r\n")
                append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
                append(value).append("\r\n")
            }
            append("--").append(boundary).append("--\r\n")
        }.toByteArray(Charsets.UTF_8)

        private fun multipart(fields: Map<String, String>): Body {
            val boundary = "----LumenForm" + UUID.randomUUID().toString().replace("-", "")
            return Body("multipart/form-data; boundary=$boundary", multipartBody(fields, boundary))
        }
    }
}
