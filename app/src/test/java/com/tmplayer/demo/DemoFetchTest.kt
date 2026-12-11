package com.tmplayer.demo

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest

/** The demo's fetch (CP35) against a local server: what it accepts, and that a failure leaves no file. */
class DemoFetchTest {

    @get:Rule
    val dir = TemporaryFolder()

    private lateinit var server: HttpServer
    private val body = ByteArray(300_000) { (it * 31).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
    private lateinit var target: File

    @Before
    fun start() {
        target = File(dir.newFolder(), "clip.mp4")
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok") { reply(it, 200, "video/mp4", body) }
        server.createContext("/typed") { reply(it, 200, "video/mp4; charset=binary", body) }
        server.createContext("/gone") { reply(it, 404, "text/plain", "no".toByteArray()) }
        server.createContext("/text") { reply(it, 200, "text/html", body) }
        server.createContext("/wrong") { reply(it, 200, "video/mp4", ByteArray(body.size) { 7 }) }
        server.createContext("/short") { reply(it, 200, "video/mp4", body.copyOf(1000)) }
        server.createContext("/huge") { reply(it, 200, "video/mp4", ByteArray(DemoFetch.MAX_BYTES.toInt() + 1)) }
        server.createContext("/long") { reply(it, 200, "video/mp4", body + ByteArray(5000)) }
        // Chunked, no Content-Length: the bytes past the expected size still stop it.
        server.createContext("/chunked") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(body + ByteArray(5000)) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun reply(exchange: com.sun.net.httpserver.HttpExchange, status: Int, type: String, bytes: ByteArray) {
        exchange.responseHeaders.add("Content-Type", type)
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun get(path: String, sha: String = hash, size: Long = body.size.toLong(), cancelled: () -> Boolean = { false }, progress: (Long, Long) -> Unit = { _, _ -> }) =
        DemoFetch.fetch("http://127.0.0.1:${server.address.port}$path", sha, size, target, cancelled, progress, allowHttp = true)

    private fun assertNothingLeft() {
        assertFalse(target.exists())
        assertEquals(emptyList<String>(), target.parentFile!!.list()!!.toList())
    }

    private fun assertFailed(reason: DemoFetch.Reason, result: DemoFetch.Result) {
        assertEquals(DemoFetch.Result.Failed(reason), result)
        assertNothingLeft()
    }

    @Test
    fun `a 200 with the right type, size and hash is saved`() {
        val ticks = mutableListOf<Long>()
        val result = get("/ok", progress = { done, _ -> ticks += done })
        assertEquals(DemoFetch.Result.Done(target), result)
        assertTrue(target.readBytes().contentEquals(body))
        assertEquals(listOf("clip.mp4"), target.parentFile!!.list()!!.toList())
        assertEquals(body.size.toLong(), ticks.last())
    }

    @Test
    fun `a type with parameters still counts`() {
        assertEquals(DemoFetch.Result.Done(target), get("/typed"))
    }

    @Test
    fun `a 404 gives nothing`() = assertFailed(DemoFetch.Reason.NotFound, get("/gone"))

    @Test
    fun `a wrong hash gives nothing`() = assertFailed(DemoFetch.Reason.Hash, get("/wrong"))

    @Test
    fun `the hash given for other bytes gives nothing`() = assertFailed(DemoFetch.Reason.Hash, get("/ok", sha = "0".repeat(64)))

    @Test
    fun `a body shorter than the size gives nothing`() = assertFailed(DemoFetch.Reason.Size, get("/short"))

    @Test
    fun `a body over the cap gives nothing`() =
        assertFailed(DemoFetch.Reason.TooBig, get("/huge", size = DemoFetch.MAX_BYTES * 2))

    @Test
    fun `a body longer than the expected size gives nothing`() = assertFailed(DemoFetch.Reason.TooBig, get("/long"))

    @Test
    fun `a body with no length that runs past the size stops`() = assertFailed(DemoFetch.Reason.TooBig, get("/chunked"))

    @Test
    fun `a type other than mp4 gives nothing`() = assertFailed(DemoFetch.Reason.WrongType, get("/text"))

    @Test
    fun `cancel before the first byte gives nothing and does not connect`() {
        server.stop(0)
        assertFailed(DemoFetch.Reason.Cancelled, get("/ok", cancelled = { true }))
    }

    @Test
    fun `cancel part way leaves no part file`() {
        var reads = 0
        val result = get("/ok", progress = { _, _ -> reads++ }, cancelled = { reads >= 1 })
        assertFailed(DemoFetch.Reason.Cancelled, result)
    }

    @Test
    fun `plain http is refused outside a test`() {
        val result = DemoFetch.fetch("http://127.0.0.1:${server.address.port}/ok", hash, body.size.toLong(), target, { false })
        assertFailed(DemoFetch.Reason.Insecure, result)
    }

    @Test
    fun `a server that is not there is a network failure with nothing left`() {
        server.stop(0)
        assertFailed(DemoFetch.Reason.Network, get("/ok"))
    }
}
