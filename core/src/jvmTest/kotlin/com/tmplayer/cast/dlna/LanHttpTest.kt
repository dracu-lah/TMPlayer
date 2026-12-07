package com.tmplayer.cast.dlna

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * The DLNA-only HTTP client (T2, #44: Android refused cleartext to the TV and "Add a TV" said
 * nothing answered): which links it sends to, how it reads answers, and how a refusal by the
 * device itself is told apart from a TV that is off.
 */
class LanHttpTest {

    // Which links it sends to

    @Test
    fun aLinkOnTheLocalNetworkIsATarget() {
        val t = LanHttp.target("http://192.168.1.20:49152/description.xml")!!
        assertEquals("192.168.1.20", t.address.hostAddress)
        assertEquals(49152, t.port)
        assertEquals("/description.xml", t.pathAndQuery)
        assertEquals("192.168.1.20:49152", t.hostHeader)
        val bare = LanHttp.target("HTTP://10.0.0.5")!!
        assertEquals(80, bare.port)
        assertEquals("/", bare.pathAndQuery)
        assertEquals("10.0.0.5", bare.hostHeader)
        assertEquals("/?a=1", LanHttp.target("http://10.0.0.5?a=1")!!.pathAndQuery)
        assertEquals("/ctl?x=1", LanHttp.target("http://10.0.0.5:8080/ctl?x=1#frag")!!.pathAndQuery)
        // A fragment ends the authority: what follows it is never the host.
        assertEquals("192.168.1.20", LanHttp.target("http://192.168.1.20#@8.8.8.8/")!!.address.hostAddress)
        for (ok in listOf("172.16.0.1", "172.31.255.254", "169.254.3.4", "100.64.0.1", "100.127.255.1", "127.0.0.1")) {
            assertNotNull(ok, LanHttp.target("http://$ok:1900/x"))
        }
    }

    @Test
    fun anythingOffTheLanOrOddIsRefusedBeforeAnythingIsSent() {
        val refused = listOf(
            null, "", " ", "192.168.1.20", "https://192.168.1.20/", "ftp://192.168.1.20/", "file:///etc/hosts",
            "http://", "http:///x", "http://8.8.8.8/", "http://1.1.1.1:80/description.xml", "http://172.32.0.1/",
            "http://100.128.0.1/", "http://0.0.0.0/", "http://224.0.0.1/", "http://239.255.255.250:1900/",
            "http://255.255.255.255/", "http://256.1.1.1/", "http://192.168.1/", "http://192.168.1.2.3/",
            "http://127.1/", "http://0x7f.0.0.1/", "http://2130706433/", "http://localhost/", "http://tv.local/",
            "http://[::1]/", "http://[fe80::1]:80/", "http://user@192.168.1.20/", "http://a:b@192.168.1.20/",
            "http://192.168.1.20:0/", "http://192.168.1.20:65536/", "http://192.168.1.20:/", "http://192.168.1.20:8a/",
            "http://192.168.1.20:123456/", "http://192.168.1.20/a b", "http://192.168.1.20/\r\nHost: evil",
            "http://192.168.1.20/\u0000", "http://192.168.1.20/café", "http://١٩٢.168.1.1/",
            "http://192.168.1.20/" + "a".repeat(2000),
        )
        for (url in refused) assertNull(url.toString(), LanHttp.target(url))
    }

    @Test
    fun garbageNeverThrowsAndNeverLeavesTheLan() {
        val random = Random(44)
        val alphabet = "http:/.0123456789[]@#?%:abcxyz \r\n\u0000ÿ١"
        repeat(20_000) {
            val text = buildString { repeat(random.nextInt(0, 40)) { append(alphabet[random.nextInt(alphabet.length)]) } }
            val prefixed = if (random.nextBoolean()) "http://$text" else text
            val t = LanHttp.target(prefixed) ?: return@repeat
            val a = t.address
            assertTrue(prefixed, a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress || (a.address[0].toInt() and 0xFF) == 100)
            assertTrue(prefixed, t.pathAndQuery.startsWith("/"))
        }
    }

    @Test
    fun anAddressOffTheLanIsNeverConnectedTo() {
        try {
            LanHttp.exchange("http://8.8.8.8/description.xml", "GET", emptyList(), null, 200, 1024)
            fail("sent to the internet")
        } catch (e: LanHttp.NotLan) {
            // Thrown before a socket is made.
        }
        assertEquals(DlnaDiscovery.Fetch.Failed, DlnaDiscovery.fetch("https://192.168.1.20/description.xml", 200))
    }

    @Test
    fun headerInjectionIsRefused() {
        for (headers in listOf(listOf("X-A" to "b\r\nHost: evil"), listOf("Bad Name" to "v"), listOf("" to "v"))) {
            try {
                LanHttp.exchange("http://127.0.0.1:9/", "GET", headers, null, 200, 1024)
                fail("sent $headers")
            } catch (e: IllegalArgumentException) {
                // Refused before connecting.
            }
        }
    }

    // Reading an answer

    private fun read(raw: String, max: Int = 1024) = LanHttp.read(ByteArrayInputStream(raw.toByteArray(Charsets.ISO_8859_1)), max)

    @Test
    fun aLengthAChunkedBodyAndABodyToTheEndAreRead() {
        val a = read("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: 5\r\n\r\nhelloEXTRA")
        assertEquals(200, a.status)
        assertEquals("text/xml", a.header("content-type"))
        assertArrayEquals("hello".toByteArray(), a.body)
        val b = read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3;ext=1\r\nhel\r\n2\r\nlo\r\n0\r\nTrailer: x\r\n\r\n")
        assertEquals("hello", String(b.body))
        assertEquals("hello", String(read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n").body))
        assertEquals("hello", String(read("HTTP/1.0 200 OK\n\nhello").body))
        assertEquals(500, read("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 2\r\n\r\nno").status)
        val redirect = read("HTTP/1.1 302 Found\r\nLocation: http://8.8.8.8/\r\nContent-Length: 0\r\n\r\n")
        assertEquals(302, redirect.status)
        assertEquals(0, redirect.body.size)
    }

    @Test
    fun interimAnswersAreSkippedAndNoContentHasNoBody() {
        assertEquals("ok", String(read("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok").body))
        assertEquals(0, read("HTTP/1.1 204 No Content\r\n\r\nignored").body.size)
        assertFails { read("HTTP/1.1 100 Continue\r\n\r\n".repeat(10)) }
    }

    @Test
    fun aBodyPastTheCapIsTooBigWhateverItsFraming() {
        assertFails(LanHttp.TooBig::class.java) { read("HTTP/1.1 200 OK\r\nContent-Length: 2000\r\n\r\n", max = 1000) }
        assertFails(LanHttp.TooBig::class.java) { read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n7d1\r\n" + "x".repeat(2001), max = 2000) }
        assertFails(LanHttp.TooBig::class.java) { read("HTTP/1.1 200 OK\r\n\r\n" + "x".repeat(1001), max = 1000) }
        assertEquals(1000, read("HTTP/1.1 200 OK\r\n\r\n" + "x".repeat(1000), max = 1000).body.size)
    }

    @Test
    fun brokenAnswersFailAsIoErrorsNeverAnythingElse() {
        val broken = listOf(
            "", "garbage", "HTTP/1.1\r\n\r\n", "HTTP/1.1 2000 OK\r\n\r\n", "HTTP/1.1 99 X\r\n\r\n", "ICY 200 OK\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nshort", "HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: 1e3\r\n\r\n", "HTTP/1.1 200 OK\r\nContent-Length: 99999999999999999\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n", "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhi",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nffffffffff\r\n", "HTTP/1.1 200 OK\r\nX: " + "a".repeat(9000) + "\r\n\r\n",
            "HTTP/1.1 200 OK\r\n" + "X: y\r\n".repeat(200) + "\r\n", "HTTP/1.1 200 OK\r\nX: y",
        )
        for (raw in broken) assertFails(raw.take(60)) { read(raw) }
        val random = Random(9)
        repeat(5_000) {
            val bytes = ByteArray(random.nextInt(0, 200)) { random.nextInt(256).toByte() }
            val head = if (random.nextBoolean()) "HTTP/1.1 200 OK\r\n".toByteArray() else ByteArray(0)
            try {
                LanHttp.read(ByteArrayInputStream(head + bytes), 64)
            } catch (e: IOException) {
                // The only way garbage may fail.
            }
        }
    }

    @Test
    fun aTvThatTricklesIsCutOffAtTheDeadline() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            runCatching {
                server.accept().use { c ->
                    val out = c.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\n".toByteArray())
                    repeat(200) {
                        out.write('X'.code)
                        out.flush()
                        Thread.sleep(50)
                    }
                }
            }
        }
        val started = System.nanoTime()
        try {
            LanHttp.exchange("http://127.0.0.1:${server.localPort}/description.xml", "GET", emptyList(), null, 200, 1024)
            fail("a trickling TV held the thread")
        } catch (e: IOException) {
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $ms ms", ms < 3_000)
        } finally {
            server.close()
        }
    }

    // A refusal by the device is not "nothing answered"

    @Test
    fun theDeviceRefusingIsToldApartFromATvThatIsOff() {
        val cleartext = UnknownServiceException("CLEARTEXT communication to 192.168.1.20 not permitted by network security policy")
        assertTrue(LanHttp.isBlocked(cleartext))
        assertTrue(LanHttp.isBlocked(IOException("wrapped", cleartext)))
        assertTrue(LanHttp.isBlocked(SecurityException("Permission denied (missing INTERNET permission?)")))
        assertTrue(LanHttp.isBlocked(SocketException("connect failed: EPERM (Operation not permitted)")))
        assertTrue(LanHttp.isBlocked(SocketException("socket failed: EACCES (Permission denied)")))
        assertFalse(LanHttp.isBlocked(ConnectException("failed to connect to /192.168.1.20 (port 49152): ECONNREFUSED (Connection refused)")))
        assertFalse(LanHttp.isBlocked(SocketTimeoutException("connect timed out")))
        assertFalse(LanHttp.isBlocked(IOException()))
        assertFalse(LanHttp.isBlocked(null))
        assertEquals(DlnaDiscovery.Fetch.Blocked, DlnaDiscovery.failed(cleartext))
        assertEquals(DlnaDiscovery.Fetch.Failed, DlnaDiscovery.failed(ConnectException("Connection refused")))
    }

    @Test
    fun aBlockedFetchSaysSoInsteadOfSilent() {
        val address = "192.168.1.20:49152"
        assertEquals(ManualAddress.Outcome.Blocked(address), ManualAddress.outcomeOf(address, listOf(DlnaDiscovery.Fetch.Failed, DlnaDiscovery.Fetch.Blocked)))
        assertEquals(ManualAddress.Outcome.Broken(address), ManualAddress.outcomeOf(address, listOf(DlnaDiscovery.Fetch.Blocked, DlnaDiscovery.Fetch.Status(404))))
        assertEquals(ManualAddress.Outcome.Broken(address), ManualAddress.outcomeOf(address, listOf(DlnaDiscovery.Fetch.TooBig)))
        assertEquals(ManualAddress.Outcome.Silent(address), ManualAddress.outcomeOf(address, listOf(DlnaDiscovery.Fetch.Failed)))
        assertEquals(ManualAddress.Outcome.Silent(address), ManualAddress.outcomeOf(address, emptyList()))
        val outcome = ManualAddress.resolve("http://$address/description.xml", fetch = { _, _ -> DlnaDiscovery.Fetch.Blocked })
        assertEquals(ManualAddress.Outcome.Blocked(address), outcome)
    }

    private fun assertFails(label: String = "", block: () -> Unit) = assertFails(IOException::class.java, label, block)

    private fun <T : Throwable> assertFails(type: Class<T>, label: String = "", block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (type.isInstance(e)) return
            throw AssertionError("$label: expected ${type.simpleName}, got $e", e)
        }
        fail("$label: expected ${type.simpleName}, nothing was thrown")
    }
}
