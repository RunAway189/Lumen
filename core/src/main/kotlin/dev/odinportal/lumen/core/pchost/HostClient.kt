package dev.odinportal.lumen.core.pchost

import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/** Why talking to the host failed, in words for the player. */
class PcHostException(val kind: Kind, message: String) : IOException(message) {
    enum class Kind { UNREACHABLE, NOT_A_HOST, LOGIN_REJECTED, NO_LOGIN_SET, FORBIDDEN, CERTIFICATE_CHANGED, BAD_ANSWER }
}

/**
 * The host's web API with its login. Sunshine (and Vibepollo) take HTTP Basic auth; upstream Apollo only a session cookie
 * from `POST /api/login`, tried when Basic is refused. The login is held in memory only and never logged.
 */
class HostClient(
    private val http: HostHttp,
    private val address: HostAddress,
    private val username: String,
    private val password: String,
    val pin: CertPin,
) {
    private var cookie: String? = null

    suspend fun apps(): HostApps {
        val response = call("GET", "/api/apps", null)
        return try {
            PcHostApi.parseApps(response.body)
        } catch (e: IllegalArgumentException) {
            throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC's app list couldn't be read.")
        }
    }

    /** Adds one app ([SteamToHost.body]). Throws [PcHostException] when the host refuses it. */
    suspend fun addApp(body: String) {
        val response = call("POST", "/api/apps", body)
        val refused = runCatching { JSONObject(response.body).optBoolean("status", true) == false }.getOrDefault(false)
        if (refused) throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC didn't add the game.")
    }

    private suspend fun call(method: String, path: String, body: String?): HostResponse {
        var response = send(method, path, body)
        if (response.status == 401 && cookie == null && login()) response = send(method, path, body)
        check(response)
        return response
    }

    private suspend fun send(method: String, path: String, body: String?): HostResponse {
        val headers = buildMap {
            val session = cookie
            if (session != null) {
                put("Cookie", session)
            } else {
                put("Authorization", "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8)))
            }
        }
        return try {
            http.request(address, method, path, headers, body, pin)
        } catch (e: HostCertificateChangedException) {
            throw PcHostException(PcHostException.Kind.CERTIFICATE_CHANGED, "The PC's certificate changed.")
        } catch (e: IOException) {
            throw PcHostException(PcHostException.Kind.UNREACHABLE, "The PC's web page didn't answer.")
        }
    }

    /** Upstream Apollo's login: a session cookie for the rest of this client's calls. */
    private suspend fun login(): Boolean {
        val body = JSONObject().put("username", username).put("password", password).toString()
        val response = try {
            http.request(address, "POST", "/api/login", emptyMap(), body, pin)
        } catch (e: IOException) {
            return false
        }
        if (response.status !in 200..299) return false
        val value = response.setCookie?.split(';')?.firstOrNull()?.trim()?.takeIf { it.startsWith("auth=") && it.length > 5 } ?: return false
        cookie = value
        return true
    }

    private fun check(response: HostResponse) {
        when (response.status) {
            in 200..299 -> Unit
            401 -> throw PcHostException(PcHostException.Kind.LOGIN_REJECTED, "Wrong username or password.")
            403 -> throw PcHostException(PcHostException.Kind.FORBIDDEN, "The PC only allows its web page from its own network.")
            301, 302, 303, 307, 308 -> throw PcHostException(PcHostException.Kind.NO_LOGIN_SET, "Set a username and password on the PC's web page first.")
            else -> throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC answered ${response.status}.")
        }
    }
}
