package dev.odinportal.lumen.core.pchost

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager

/** A host address as the player entered it or discovery found it: host name or IP, and the HTTP port (47989). */
data class HostAddress(val host: String, val httpPort: Int = PcHostApi.DEFAULT_HTTP_PORT) {
    /** Sunshine's web UI is on the port above the HTTP one. */
    val webPort: Int get() = httpPort + 1

    /** How it is shown and stored: `host` or `host:port`, IPv6 in brackets. */
    val text: String get() {
        val shown = if (host.contains(':')) "[$host]" else host
        return if (httpPort == PcHostApi.DEFAULT_HTTP_PORT) shown else "$shown:$httpPort"
    }

    fun url(path: String, https: Boolean = true): String {
        val shown = if (host.contains(':')) "[$host]" else host
        return if (https) "https://$shown:$webPort$path" else "http://$shown:$httpPort$path"
    }

    companion object {
        private val HOST = Regex("[A-Za-z0-9.-]{1,253}")

        /**
         * `192.168.1.20`, `gaming-pc.local`, `pc:47989`, `[fe80::1]:47989`, with or without `http(s)://`. A web UI port (47990)
         * is taken for the HTTP one below it. Null when it isn't an address.
         */
        fun parse(input: String): HostAddress? {
            var text = input.trim().substringAfter("://").substringBefore('/').trim()
            if (text.isEmpty() || text.any(Char::isWhitespace)) return null
            var port: Int? = null
            val host: String
            if (text.startsWith("[")) {
                val end = text.indexOf(']').takeIf { it > 1 } ?: return null
                host = text.substring(1, end)
                text = text.substring(end + 1)
                if (text.startsWith(":")) port = text.drop(1).toIntOrNull() ?: return null else if (text.isNotEmpty()) return null
                if (!host.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }) return null
            } else {
                val colons = text.count { it == ':' }
                if (colons > 1) {
                    host = text // bare IPv6
                } else {
                    host = text.substringBefore(':')
                    if (colons == 1) port = text.substringAfter(':').toIntOrNull() ?: return null
                }
                if (colons <= 1 && !HOST.matches(host)) return null
            }
            if (port != null && port !in 1..65534) return null
            val httpPort = when (port) {
                null -> PcHostApi.DEFAULT_HTTP_PORT
                PcHostApi.DEFAULT_HTTP_PORT + 1 -> PcHostApi.DEFAULT_HTTP_PORT
                else -> port
            }
            return HostAddress(host, httpPort)
        }

        /**
         * Whether [host] is on the local network: private, link-local, loopback or carrier-grade NAT (Tailscale) IPs, and
         * `.local` / `.lan` / `.home.arpa` / single-label names. Only such hosts are offered from discovery.
         */
        fun isLocal(host: String): Boolean {
            val lower = host.lowercase().trimEnd('.')
            if (lower.endsWith(".local") || lower.endsWith(".lan") || lower.endsWith(".home.arpa") || lower.endsWith(".internal")) return true
            if (looksLikeIp(lower)) {
                val address = try {
                    InetAddress.getByName(lower)
                } catch (_: Exception) {
                    return false
                }
                return when (address) {
                    is Inet4Address -> {
                        val b = address.address.map { it.toInt() and 0xff }
                        address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress ||
                            (b[0] == 100 && b[1] in 64..127)
                    }
                    is Inet6Address -> address.isLinkLocalAddress || address.isLoopbackAddress || address.isSiteLocalAddress ||
                        (address.address[0].toInt() and 0xfe) == 0xfc
                    else -> false
                }
            }
            return !lower.contains('.') && lower.isNotEmpty()
        }

        private fun looksLikeIp(host: String) = host.contains(':') || host.all { it.isDigit() || it == '.' }
    }
}

/** One HTTP answer. [setCookie] is the `Set-Cookie` header's first value. */
class HostResponse(val status: Int, val body: String, val setCookie: String? = null)

/** The host's certificate isn't the one Lumen trusted when the PC was set up. */
class HostCertificateChangedException : IOException("The PC's certificate changed")

/**
 * Trust on first use for the host's self-signed certificate. With no [expected] fingerprint (setting up), any certificate is
 * taken and its fingerprint kept in [seen]; after that only that certificate is.
 */
class CertPin(val expected: String?) {
    @Volatile
    var seen: String? = null
        private set

    /** Throws [HostCertificateChangedException] on a different certificate. */
    fun check(encoded: ByteArray) {
        val print = fingerprint(encoded)
        seen = print
        if (expected != null && !MessageDigest.isEqual(expected.toByteArray(), print.toByteArray())) throw HostCertificateChangedException()
    }

    companion object {
        /** SHA-256 of the DER certificate, lowercase hex. */
        fun fingerprint(encoded: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(encoded).joinToString("") { "%02x".format(it) }
    }
}

/** The only door to a PC host: plain HTTP for `/serverinfo`, HTTPS with [CertPin] for the web API. Nothing is logged. */
interface HostHttp {
    /** `/serverinfo` (no login). Throws [IOException] when the host doesn't answer. */
    suspend fun serverInfo(address: HostAddress): String

    /** [headers] carry the login; never logged. Non-2xx answers are returned. */
    suspend fun request(address: HostAddress, method: String, path: String, headers: Map<String, String>, body: String?, pin: CertPin): HostResponse
}

class LanHostHttp(private val connectTimeoutMs: Int = 2_500, private val readTimeoutMs: Int = 8_000) : HostHttp {
    /**
     * A raw HTTP/1.0 GET: Lumen allows no cleartext traffic through Android's HTTP stack, and this one read-only request
     * to the LAN host (the same Moonlight makes) needs none of it.
     */
    override suspend fun serverInfo(address: HostAddress): String = withContext(Dispatchers.IO) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address.host, address.httpPort), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val hostHeader = if (address.host.contains(':')) "[${address.host}]" else address.host
            socket.getOutputStream().apply {
                write("GET /serverinfo HTTP/1.0\r\nHost: $hostHeader:${address.httpPort}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                flush()
            }
            val raw = String(readCapped(socket.getInputStream(), PcHostApi.MAX_SERVERINFO_BYTES), Charsets.UTF_8)
            val status = raw.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
            if (status != 200) throw IOException("The PC answered ${status ?: "something else"}")
            raw.substringAfter("\r\n\r\n", "")
        }
    }

    override suspend fun request(address: HostAddress, method: String, path: String, headers: Map<String, String>, body: String?, pin: CertPin): HostResponse =
        withContext(Dispatchers.IO) {
            val connection = URL(address.url(path)).openConnection() as HttpsURLConnection
            try {
                val context = SSLContext.getInstance("TLS")
                context.init(null, arrayOf(PinningTrustManager(pin)), null)
                connection.sslSocketFactory = context.socketFactory
                // the name on a host's self-signed certificate never matches its address: the pinned certificate is the check
                connection.hostnameVerifier = HostnameVerifier { _, session ->
                    try {
                        val leaf = session.peerCertificates.firstOrNull() ?: return@HostnameVerifier false
                        pin.seen != null && pin.seen == CertPin.fingerprint(leaf.encoded)
                    } catch (_: SSLPeerUnverifiedException) {
                        false
                    }
                }
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.requestMethod = method
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                if (body != null) {
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.use { String(readCapped(it, PcHostApi.MAX_APPS_BYTES), Charsets.UTF_8) } ?: ""
                HostResponse(status, text, connection.getHeaderField("Set-Cookie"))
            } catch (e: IOException) {
                // the certificate check's own exception comes wrapped in the handshake's
                if (generateSequence<Throwable>(e) { it.cause }.any { it is HostCertificateChangedException }) throw HostCertificateChangedException()
                throw IOException(e.javaClass.simpleName)
            } finally {
                connection.disconnect()
            }
        }

    private class PinningTrustManager(private val pin: CertPin) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("Not a server")

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            try {
                pin.check(leaf.encoded)
            } catch (e: HostCertificateChangedException) {
                throw CertificateException(e.message, e)
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun readCapped(stream: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > max) throw IOException("The PC's answer is larger than $max bytes")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
