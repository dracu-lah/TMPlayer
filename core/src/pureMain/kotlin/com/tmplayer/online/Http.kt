package com.tmplayer.online

import com.tmplayer.platform.IOException

/**
 * One request to an online provider. [body] is sent as JSON when present. [connectTimeoutMs] is how
 * long to wait for the connection (DNS aside, which the system resolver times), 0 for the
 * transport's own default; metadata asks for less than that ([SourceHealth.API_CONNECT_MS]), so a
 * blocked host costs a tile seconds, not a quarter of a minute. [readTimeoutMs] is how long to wait
 * for the answer once connected, 0 for the transport's own; the cache route asks for less
 * ([MetaProxy]), since the API itself is there to ask instead.
 */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val connectTimeoutMs: Int = 0,
    val readTimeoutMs: Int = 0,
    /** Held only while the request is on the wire, never while it waits its turn: the pictures' permits. */
    val gate: TurnGate? = null,
    /**
     * With a [gate]: once on the wire the request is finished though its caller has gone, and the
     * answer is handed here, so a picture already coming is kept.
     */
    val keep: ((HttpResponse) -> Unit)? = null,
)

/** The status, the headers (names in lower case) and the body, read whole. */
class HttpResponse(
    val code: Int,
    headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    val headers: Map<String, String> = headers.mapKeys { it.key.lowercase() }

    val text: String get() = body.decodeToString()

    fun header(name: String): String? = headers[name.lowercase()]
}

/**
 * A request that got no answer, sorted by where it failed: the platform transports throw this, so
 * [SourceHealth] can tell a host the network will not let through ([connecting]: DNS, the
 * connection, the secure handshake) from an answer that was slow to arrive, which never counts
 * against the host. Its message names the platform's own exception, never the address.
 */
class NetworkFailure(val kind: Kind, val connecting: Boolean, message: String) : IOException(message) {
    enum class Kind(val word: String) {
        /** The name did not resolve. */
        Dns("dns"),

        /** The name resolved to a loopback or all-zero address, a DNS block's usual answer. */
        BogusAddress("bogus-address"),

        /** Connection refused, or no route to the host. */
        Refused("refused-connection"),

        /** The connection was reset or dropped, often during the secure handshake (SNI filtering). */
        Reset("reset"),

        /** The secure handshake failed: a certificate a portal or filter put in the way, mostly. */
        Tls("tls"),

        /** No connection within the connect timeout: a blackholed host. */
        ConnectTimeout("connect-timeout"),

        /** Connected, then the answer did not come in time. */
        ReadTimeout("read-timeout"),

        /** The device has no network at all. */
        Offline("offline"),

        /** Skipped without asking: the host's breaker is open ([SourceHealth]). */
        Skipped("skipped"),

        Other("other"),
    }

    companion object {
        /**
         * The kind of failure [e] is, and whether it happened while connecting, for a transport or a
         * fake that throws the platform's own exceptions. Read from the class's simple name, so the
         * pure code needs no JDK: an UnknownHostException is DNS, a SocketTimeoutException is a
         * connect timeout only when its message says so (the JDK's "connect timed out", Android's
         * "failed to connect to ..."), anything unknown is [Kind.Other] and never counts.
         */
        fun sort(e: Throwable): Pair<Kind, Boolean> {
            if (e is NetworkFailure) return e.kind to e.connecting
            val name = e::class.simpleName.orEmpty()
            val said = e.message.orEmpty().lowercase()
            return when {
                name == "UnknownHostException" -> Kind.Dns to true
                name == "ConnectException" || name == "NoRouteToHostException" || name == "PortUnreachableException" -> Kind.Refused to true
                name == "SocketTimeoutException" || name == "InterruptedIOException" ->
                    if ("connect" in said) Kind.ConnectTimeout to true else Kind.ReadTimeout to false
                name.startsWith("SSL") -> if ("reset" in said) Kind.Reset to true else Kind.Tls to true
                name == "SocketException" && ("reset" in said || "abort" in said) -> Kind.Reset to true
                else -> e.cause?.takeIf { it !== e }?.let { cause -> sort(cause) } ?: (Kind.Other to false)
            }
        }
    }
}

/**
 * The one way the online providers reach the network, so the tests can stand a fake in its place.
 * A failure to connect at all is an [IOException]; any answer, an error status included, is a
 * [HttpResponse].
 */
fun interface HttpTransport {
    suspend fun send(request: HttpRequest): HttpResponse
}
