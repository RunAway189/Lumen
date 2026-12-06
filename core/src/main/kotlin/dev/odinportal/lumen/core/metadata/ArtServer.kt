package dev.odinportal.lumen.core.metadata

import java.net.URI
import java.net.URISyntaxException

/**
 * The artwork server: a SteamGridDB proxy the user deploys (D-6, `server/art-proxy`), which holds one SteamGridDB key so
 * Lumen gets SteamGridDB art without a personal key. Its paths mirror SteamGridDB's `/api/v2/...`.
 */
object ArtServer {
    const val MAX_URL_LENGTH = 200

    /**
     * [input] as the server's base address (`https://host[:port][/path]`, no trailing slash or `/api/v2`), or null when
     * it isn't an https address with a host and nothing else (no user info, query or fragment).
     */
    fun normalize(input: String?): String? {
        val trimmed = input?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URL_LENGTH } ?: return null
        val uri = try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        val path = uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/api/v2").trimEnd('/')
        return "https://$host$port$path"
    }

    fun isValid(input: String?): Boolean = normalize(input) != null

    /** The host of a normalized address, for the HTTP client's allowlist. */
    fun host(baseUrl: String): String? = try {
        URI(baseUrl).host?.lowercase()
    } catch (_: URISyntaxException) {
        null
    }
}

/**
 * How SteamGridDB is reached (D-6): the user's own key wins; else the artwork server; else not at all. Only the key route
 * sends an Authorization header, and only to SteamGridDB.
 */
sealed class SgdbAccess {
    /** SteamGridDB's API v2 root, ending in a slash. */
    abstract val apiBase: String
    abstract val headers: Map<String, String>

    class PersonalKey(key: String) : SgdbAccess() {
        override val apiBase = SteamGridDb.API
        override val headers = SteamGridDb.authHeaders(key)
        override fun toString() = "PersonalKey"
    }

    class Proxy(val baseUrl: String) : SgdbAccess() {
        override val apiBase = "$baseUrl/api/v2/"
        override val headers = mapOf("X-Lumen-Client" to "1")
        override fun toString() = "Proxy($baseUrl)"
    }

    companion object {
        fun resolve(personalKey: String?, artServer: String?): SgdbAccess? = when {
            SteamGridDb.isValidKey(personalKey) -> PersonalKey(personalKey!!)
            else -> ArtServer.normalize(artServer)?.let(::Proxy)
        }
    }
}

/** The artwork server host the metadata HTTP client may reach besides its fixed allowlist; set when the address is read. */
class ArtServerHosts {
    @Volatile var hosts: Set<String> = emptySet()
}
