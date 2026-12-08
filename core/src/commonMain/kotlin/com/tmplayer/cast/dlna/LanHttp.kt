package com.tmplayer.cast.dlna

import com.tmplayer.cast.CastServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Plain HTTP to a TV on the home network, over a socket of its own: what DLNA alone needs (the
 * description fetch and SOAP), and nothing else in the app uses it.
 *
 * Why not HttpURLConnection: Android 9 and later refuse cleartext HTTP to any host the app's network
 * security config does not name ("CLEARTEXT communication not permitted"), and that config cannot
 * name "any private address" (no ranges, no wildcards on IP addresses). So the app's config refuses
 * cleartext everywhere but loopback (res/xml/network_security_config.xml, security audit L9), every
 * other client stays https only, and this one makes the check the policy cannot make, before any
 * byte is sent ([target]): an `http` link whose host is an IPv4 address written as digits, on the
 * local network ([CastServer.isLocalNetwork]), with no user name. No name lookup, no redirect (a 3xx
 * is handed back as a status), no keep-alive, capped headers and body, and a deadline on the whole
 * exchange so a TV that trickles a byte at a time cannot hold a thread.
 */
object LanHttp {

    /** Where a link may be sent: checked, with the parts the request needs. */
    data class Target(val address: Inet4Address, val port: Int, val pathAndQuery: String) {
        /** The Host header: the address, and the port when it is not 80. */
        val hostHeader: String get() = (address.hostAddress ?: "") + if (port != 80) ":$port" else ""
    }

    /** What came back. [headers] keeps each line as sent (for a trace); [header] reads one by name. */
    class Response(val status: Int, val statusLine: String, val headers: List<Pair<String, String>>, val body: ByteArray) {
        fun header(name: String): String? = headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second
    }

    /** The link is not one this client sends to (not http, not a LAN address, a name): nothing was sent. */
    class NotLan(url: String) : IOException("Not a link on this network: ${url.take(80)}")

    /** The answer was longer than the cap. */
    class TooBig : IOException("The answer was too large")

    private const val MAX_URL = 1024
    private const val MAX_LINE = 8 * 1024
    private const val MAX_HEAD = 32 * 1024
    private const val MAX_HEADERS = 100
    private const val MAX_INTERIM = 5

    // [0-9], not \d: on Android \d also matches digits of other scripts.
    private val IPV4 = Regex("""([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})""")
    private val TOKEN = Regex("""[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}""")

    /**
     * [url] as a [Target] when this client may send to it, else null. Refused: anything but `http`,
     * a user name, a host that is not four decimal numbers (a name, IPv6, `0x7f.1`), an address off
     * the local network (the internet, 0.0.0.0, multicast), a port outside 1 to 65535, and any byte
     * outside printable ASCII (a space or a line break would split the request line).
     */
    fun target(url: String?): Target? {
        val text = url ?: return null
        if (text.isEmpty() || text.length > MAX_URL || text.any { it.code < 0x21 || it.code > 0x7E }) return null
        if (!text.startsWith("http://", ignoreCase = true)) return null
        val rest = text.substring("http://".length)
        val authorityEnd = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        if ('@' in authority || '[' in authority || authority.count { it == ':' } > 1) return null
        val hostPart = authority.substringBefore(':')
        val port = if (':' in authority) {
            val p = authority.substringAfter(':')
            if (p.isEmpty() || p.length > 5 || !p.all { it in '0'..'9' }) return null
            p.toInt().takeIf { it in 1..65535 } ?: return null
        } else {
            80
        }
        val octets = IPV4.matchEntire(hostPart)?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: return null } ?: return null
        if (octets.any { it > 255 }) return null
        val address = runCatching { InetAddress.getByAddress(ByteArray(4) { octets[it].toByte() }) as? Inet4Address }.getOrNull() ?: return null
        if (address.isAnyLocalAddress || address.isMulticastAddress || !CastServer.isLocalNetwork(address)) return null
        var path = rest.substring(authorityEnd).substringBefore('#')
        if (path.isEmpty() || path.startsWith("?")) path = "/$path"
        return Target(address, port, path)
    }

    /**
     * One request and its answer. [headers] are sent as given after Host (names must be tokens and
     * values plain text, or nothing is sent); Content-Length is added for a [body]. Throws
     * [NotLan] before connecting, [TooBig] past [maxBody], and an IOException for anything the
     * network or the TV did wrong. [timeoutMs] is the connect and per-read timeout; the whole
     * exchange gets three times that.
     */
    fun exchange(
        url: String,
        method: String,
        headers: List<Pair<String, String>>,
        body: ByteArray?,
        timeoutMs: Int,
        maxBody: Int,
    ): Response {
        val target = target(url) ?: throw NotLan(url)
        require(TOKEN.matches(method)) { "bad method" }
        val head = StringBuilder()
            .append(method).append(' ').append(target.pathAndQuery).append(" HTTP/1.1\r\n")
            .append("Host: ").append(target.hostHeader).append("\r\n")
        for ((name, value) in headers) {
            require(TOKEN.matches(name) && value.all { it.code in 0x20..0x7E }) { "bad header" }
            head.append(name).append(": ").append(value).append("\r\n")
        }
        if (body != null) head.append("Content-Length: ").append(body.size).append("\r\n")
        head.append("\r\n")
        val deadline = System.nanoTime() + timeoutMs * 3L * 1_000_000L
        Socket().use { socket ->
            socket.connect(InetSocketAddress(target.address, target.port), timeoutMs)
            socket.soTimeout = timeoutMs
            runCatching { socket.tcpNoDelay = true }
            socket.getOutputStream().let { out ->
                out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
                if (body != null) out.write(body)
                out.flush()
            }
            return read(Deadline(socket.getInputStream(), deadline, socket, timeoutMs), maxBody, method.equals("HEAD", ignoreCase = true))
        }
    }

    /** Reads one answer from [input]: interim 1xx answers are skipped. Public for the parser tests. */
    fun read(input: InputStream, maxBody: Int, headRequest: Boolean = false): Response {
        val buffered = if (input.markSupported()) input else java.io.BufferedInputStream(input)
        var interim = 0
        while (true) {
            val statusLine = readLine(buffered) ?: throw IOException("No answer")
            val status = parseStatus(statusLine) ?: throw IOException("Not an HTTP answer")
            val headers = readHeaders(buffered)
            if (status in 100..199) {
                if (++interim > MAX_INTERIM) throw IOException("Too many interim answers")
                continue
            }
            val noBody = headRequest || status == 204 || status == 304
            val bytes = if (noBody) ByteArray(0) else readBody(buffered, headers, maxBody)
            return Response(status, statusLine, headers, bytes)
        }
    }

    /** `HTTP/1.1 200 OK` to 200; null when it is not a status line. */
    fun parseStatus(line: String): Int? {
        if (!line.startsWith("HTTP/")) return null
        val parts = line.split(' ', limit = 3)
        val code = parts.getOrNull(1)?.takeIf { it.length == 3 && it.all { c -> c in '0'..'9' } }?.toInt() ?: return null
        return code.takeIf { it in 100..599 }
    }

    private fun readHeaders(input: InputStream): List<Pair<String, String>> {
        val headers = ArrayList<Pair<String, String>>()
        var total = 0
        while (true) {
            val line = readLine(input) ?: throw IOException("Cut short in the headers")
            if (line.isEmpty()) return headers
            total += line.length
            if (total > MAX_HEAD || headers.size >= MAX_HEADERS) throw IOException("Headers too large")
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers += line.substring(0, colon).trim() to line.substring(colon + 1).trim()
        }
    }

    private fun readBody(input: InputStream, headers: List<Pair<String, String>>, maxBody: Int): ByteArray {
        val encoding = headers.lastOrNull { it.first.equals("Transfer-Encoding", true) }?.second
        if (encoding != null && encoding.contains("chunked", ignoreCase = true)) return readChunked(input, maxBody)
        val lengths = headers.filter { it.first.equals("Content-Length", true) }.map { it.second }.toSet()
        if (lengths.size > 1) throw IOException("Two lengths")
        val lengthText = lengths.firstOrNull()
        if (lengthText != null) {
            val length = lengthText.takeIf { it.isNotEmpty() && it.length <= 12 && it.all { c -> c in '0'..'9' } }?.toLong()
                ?: throw IOException("Bad length")
            if (length > maxBody) throw TooBig()
            val out = ByteArray(length.toInt())
            var read = 0
            while (read < out.size) {
                val n = input.read(out, read, out.size - read)
                if (n < 0) throw IOException("Cut short")
                read += n
            }
            return out
        }
        // HTTP/1.0 style: the body runs to the end of the connection.
        val out = ByteArrayOutputStream()
        copy(input, out, Long.MAX_VALUE, maxBody)
        return out.toByteArray()
    }

    private fun readChunked(input: InputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readLine(input) ?: throw IOException("Cut short in a chunk")
            val sizeText = line.substringBefore(';').trim()
            if (sizeText.isEmpty() || sizeText.length > 8 || !sizeText.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                throw IOException("Bad chunk")
            }
            val size = sizeText.toLong(16)
            if (size == 0L) {
                // Trailers, if any, up to the blank line; a TV that just closes is fine too.
                repeat(MAX_HEADERS) { if (readLine(input).isNullOrEmpty()) return out.toByteArray() }
                return out.toByteArray()
            }
            if (out.size() + size > maxBody) throw TooBig()
            if (copy(input, out, size, maxBody) != size) throw IOException("Cut short in a chunk")
            readLine(input) ?: throw IOException("Cut short in a chunk")
        }
    }

    /** Copies up to [limit] bytes; [TooBig] past [maxBody]. Returns how many were copied. */
    private fun copy(input: InputStream, out: ByteArrayOutputStream, limit: Long, maxBody: Int): Long {
        val buffer = ByteArray(8 * 1024)
        var copied = 0L
        while (copied < limit) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - copied).toInt())
            if (n < 0) break
            out.write(buffer, 0, n)
            copied += n
            if (out.size() > maxBody) throw TooBig()
        }
        return copied
    }

    /** One line without its CR LF, as Latin-1; null at the end of the stream before any byte. */
    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (line.isEmpty()) null else line.toString()
            if (b == '\n'.code) return line.toString().removeSuffix("\r")
            if (line.length >= MAX_LINE) throw IOException("Line too long")
            line.append(b.toChar())
        }
    }

    /** Each read from the socket waits at most the socket timeout and never past [deadline] (nanoTime). */
    private class Deadline(input: InputStream, private val deadline: Long, private val socket: Socket, private val timeoutMs: Int) :
        java.io.BufferedInputStream(input, 8 * 1024) {
        private var wait = timeoutMs

        private fun check() {
            if (pos < count) return
            val left = (deadline - System.nanoTime()) / 1_000_000L
            if (left <= 0) throw SocketTimeoutException("Took too long")
            val next = minOf(left, timeoutMs.toLong()).toInt().coerceAtLeast(1)
            if (next != wait) {
                socket.soTimeout = next
                wait = next
            }
        }

        override fun read(): Int {
            check()
            return super.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check()
            return super.read(b, off, len)
        }
    }

    /**
     * True when [e] (or a cause) is the device refusing the connection rather than the network: the
     * cleartext policy ("CLEARTEXT communication ... not permitted"), a SecurityException, or EPERM or
     * EACCES from the socket (Android's local network permission, a firewall app). These get their
     * own message instead of "Nothing answered", which sends people to check a TV that is fine.
     */
    fun isBlocked(e: Throwable?): Boolean {
        var t = e
        var depth = 0
        while (t != null && depth++ < 8) {
            if (t is SecurityException) return true
            if (t is java.net.UnknownServiceException) return true
            val m = t.message.orEmpty()
            if (m.contains("CLEARTEXT", ignoreCase = true) || m.contains("network security policy", ignoreCase = true)) return true
            if (m.contains("EPERM") || m.contains("EACCES") || m.contains("Operation not permitted", ignoreCase = true) ||
                m.contains("Permission denied", ignoreCase = true)
            ) {
                return true
            }
            t = t.cause
        }
        return false
    }
}
