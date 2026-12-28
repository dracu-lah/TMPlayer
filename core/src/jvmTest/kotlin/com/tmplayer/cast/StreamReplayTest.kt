package com.tmplayer.cast

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class StreamReplayTest {

    private val bytes = ByteArray(100_000) { (it * 13 + 1).toByte() }

    private fun StreamReplay.readAll(from: Long = 0): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var at = from
        while (true) {
            val n = read(at, buffer, buffer.size)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            at += n
            took(at)
        }
    }

    private fun await(check: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!check() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue("timed out", check())
    }

    @Test
    fun `the producer waits when the window is full and the whole stream still arrives`() {
        val replay = StreamReplay(emptyMap(), { System.nanoTime() / 1_000_000 }, capacity = 16_384)
        replay.attach()
        replay.start({ it.write(bytes) }, {})
        await { replay.made > 0 }
        Thread.sleep(200)
        assertTrue("bounded: ${replay.made}", replay.made <= 16_384)
        assertFalse(replay.ended)
        assertArrayEquals(bytes, replay.readAll())
        assertFalse("byte 0 has left the window", replay.canServe(0))
        assertTrue(replay.canServe(bytes.size - 1000L))
    }

    @Test
    fun `a producer nobody reads is stopped`() {
        var now = 0L
        val replay = StreamReplay(emptyMap(), { synchronized(this) { now } }, capacity = 16_384)
        val ended = CountDownLatch(1)
        var broke = false
        replay.start({ out -> try { out.write(bytes) } finally { ended.countDown() } }, { broke = true })
        Thread.sleep(200)
        assertEquals(1L, ended.count)
        synchronized(this) { now = 30_000 }
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        await { replay.ended }
        assertFalse(replay.canServe(0))
        assertFalse("stopped, not broken", replay.failed)
        assertFalse(broke)
    }

    private val loopback = InetAddress.getLoopbackAddress()

    private fun get(server: CastServer, name: String, range: String? = null): String =
        Socket(loopback, server.boundPort).use { s ->
            s.soTimeout = 10_000
            val extra = range?.let { "Range: $it\r\n" }.orEmpty()
            s.getOutputStream().write("GET /${server.token}/$name HTTP/1.1\r\nConnection: close\r\n$extra\r\n".toByteArray())
            s.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
        }

    @Test
    fun `a source that breaks is told apart from a TV that hangs up`() {
        for (serving in listOf(null, DlnaServing("DLNA.ORG_OP=00"))) {
            val server = CastServer(loopback).apply { start() }
            try {
                // The TV hangs up on a stream that never ends by itself.
                server.publish("live.mp4", CastResource.Stream("video/mp4") { _, out -> while (true) out.write(bytes) }, serving)
                Socket(loopback, server.boundPort).use { s ->
                    s.getOutputStream().write("GET /${server.token}/live.mp4 HTTP/1.1\r\n\r\n".toByteArray())
                    s.getInputStream().read()
                }
                Thread.sleep(300)
                assertNull("serving=$serving", server.sourceBrokeAgoMs())
                server.publish("live.mp4", CastResource.Stream("video/mp4") { _, out -> out.write(bytes); throw IOException("Telegram stopped sending") }, serving)
                get(server, "live.mp4")
                await { server.sourceBrokeAgoMs() != null }
                assertNotNull(server.sourceBrokeAgoMs())
            } finally {
                server.stop()
            }
        }
    }

    @Test
    fun `a file whose source breaks is noted too`() {
        val server = CastServer(loopback).apply { start() }
        try {
            val broken = object : CastSource {
                override val length = 1000L
                override fun open(position: Long): CastReader = throw IOException("Telegram stopped sending")
            }
            server.publish("video.mp4", CastResource.Ranged(broken, "video/mp4"))
            get(server, "video.mp4")
            await { server.sourceBrokeAgoMs() != null }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `each request is logged with what was answered, and never the token`() {
        val lines = java.util.concurrent.CopyOnWriteArrayList<String>()
        val before = com.tmplayer.platform.Logger.sink
        com.tmplayer.platform.Logger.sink = object : com.tmplayer.platform.LogSink {
            override fun i(tag: String, message: String) { lines += message }
            override fun w(tag: String, message: String, error: Throwable?) { lines += message }
        }
        val server = CastServer(loopback).apply { start() }
        try {
            server.publish("video.mp4", CastResource.Ranged(BytesCastSource(bytes), "video/mp4"))
            get(server, "video.mp4", "bytes=99000-")
            await { lines.any { it == "GET /video.mp4 range=bytes=99000- answered 206, 1000 bytes, done" } }
            assertTrue(lines.none { server.token in it })
        } finally {
            server.stop()
            com.tmplayer.platform.Logger.sink = before
        }
    }
    @Test
    fun `a request the window cannot serve does not cut the one playing`() {
        val server = CastServer(loopback).apply { start() }
        try {
            val total = 16 * 1024 * 1024
            server.publish("stream1.mp4", CastResource.Stream("video/mp4") { _, out ->
                val chunk = ByteArray(64 * 1024)
                repeat(total / chunk.size) { out.write(chunk) }
            }, DlnaServing("DLNA.ORG_OP=00"))
            Socket(loopback, server.boundPort).use { s ->
                s.soTimeout = 10_000
                s.getOutputStream().write("GET /${server.token}/stream1.mp4 HTTP/1.1\r\n\r\n".toByteArray())
                val input = s.getInputStream()
                val buffer = ByteArray(64 * 1024)
                var got = 0L
                while (got < 10L * 1024 * 1024) got += input.read(buffer).also { assertTrue(it > 0) }
                // Byte 0 has left the window: the header read again.
                assertTrue(get(server, "stream1.mp4", "bytes=0-99").startsWith("HTTP/1.1 206"))
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    got += n
                }
                assertTrue("cut after $got", got >= total)
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a break is forgotten once a later answer has played on`() {
        val server = CastServer(loopback).apply { start() }
        try {
            val broken = object : CastSource {
                override val length = 1000L
                override fun open(position: Long): CastReader = throw IOException("Telegram stopped sending")
            }
            server.publish("broken.mp4", CastResource.Ranged(broken, "video/mp4"))
            server.publish("video.mp4", CastResource.Ranged(BytesCastSource(ByteArray(3 * 1024 * 1024)), "video/mp4"))
            get(server, "broken.mp4")
            await { server.sourceBrokeAgoMs() != null }
            get(server, "video.mp4", "bytes=0-999")
            assertNotNull("a few bytes are no recovery", server.sourceBrokeAgoMs())
            get(server, "video.mp4")
            assertNull(server.sourceBrokeAgoMs())
        } finally {
            server.stop()
        }
    }

}
