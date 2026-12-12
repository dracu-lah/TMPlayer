package com.tmplayer.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI

/** [HttpTransport] over the JDK's own connection, which both Android and the desktop have. */
object UrlConnectionTransport : HttpTransport {

    /** Larger than any subtitle file or search page; past it the answer is cut off and refused. */
    private const val MAX_BYTES = 8 * 1024 * 1024

    override suspend fun send(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        // An address that does not parse, or is not http, is a failed request like any other
        // (HX10): the providers catch IOException only.
        val connection = try {
            URI(request.url).toURL().openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Not a web address: ${e.message}", e)
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.connectTimeoutMs.takeIf { it > 0 } ?: DEFAULT_CONNECT_MS
            connection.readTimeout = request.readTimeoutMs.takeIf { it > 0 } ?: 20_000
            connection.instanceFollowRedirects = true
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (request.body != null) connection.doOutput = true
            // Connecting on its own, so a failure here (DNS, the connection, the secure handshake)
            // is told apart from a slow answer: only the first counts against the host (SourceHealth).
            try {
                connection.connect()
            } catch (e: IOException) {
                throw connectFailure(e, connection.url.host)
            }
            if (request.body != null) connection.outputStream.use { it.write(request.body.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.use { read(it) } ?: ByteArray(0)
            val headers = connection.headerFields
                .filterKeys { it != null }
                .mapValues { it.value.firstOrNull().orEmpty() }
            HttpResponse(code, headers, body)
        } catch (e: IOException) {
            // Only a connection that failed is torn down. One read to its end goes back to the
            // JDK's keep-alive pool, so the next poster from the same host skips the TCP and TLS
            // handshakes: disconnecting after every answer cost one to three hundred milliseconds a
            // picture, which is most of a Home row's wait on a phone's connection.
            connection.disconnect()
            throw if (e is NetworkFailure) e else answerFailure(e)
        }
    }

    /** The JDK's own wait for a connection, where a request sets none. */
    private const val DEFAULT_CONNECT_MS = 15_000

    /**
     * A failure while connecting, sorted. A name that resolved only to a loopback or all-zero
     * address is a DNS block's usual answer, said as such; the JDK keeps the lookup, so asking
     * again costs nothing.
     */
    private fun connectFailure(e: IOException, host: String?): NetworkFailure {
        val (sorted, _) = NetworkFailure.sort(e)
        val said = e.message.orEmpty().lowercase()
        val kind = when {
            sorted != NetworkFailure.Kind.Dns && host != null && resolvesNowhere(host) -> NetworkFailure.Kind.BogusAddress
            "network is unreachable" in said || "enetunreach" in said -> NetworkFailure.Kind.Offline
            // A timeout in connect() is the connection's, whatever its message says.
            sorted == NetworkFailure.Kind.ReadTimeout -> NetworkFailure.Kind.ConnectTimeout
            else -> sorted
        }
        return NetworkFailure(kind, connecting = true, e.javaClass.simpleName).apply { initCause(e) }
    }

    /** A failure after the connection was made: a slow or dropped answer, never the host's fault. */
    private fun answerFailure(e: IOException): NetworkFailure {
        val (kind, _) = NetworkFailure.sort(e)
        return NetworkFailure(kind, connecting = false, e.javaClass.simpleName).apply { initCause(e) }
    }

    private fun resolvesNowhere(host: String): Boolean = runCatching {
        val all = InetAddress.getAllByName(host)
        all.isNotEmpty() && all.all { it.isLoopbackAddress || it.isAnyLocalAddress }
    }.getOrDefault(false)

    init {
        // Room for the posters fetched side by side ([OnlineMetadata.IMAGE_PARALLEL]) to keep
        // their connections between screens; the JDK keeps five per host otherwise.
        if (System.getProperty("http.maxConnections") == null) System.setProperty("http.maxConnections", "8")
    }

    private fun read(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            out.write(chunk, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("answer larger than $MAX_BYTES bytes")
        }
        return out.toByteArray()
    }
}
