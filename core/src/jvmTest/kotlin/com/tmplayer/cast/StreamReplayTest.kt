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

    /** A transcode over DLNA, as the app publishes it: one conversion at a time, out of a fake that never ends. */
    private class Converting(clock: () -> Long = { System.nanoTime() / 1_000_000 }) : AutoCloseable {
        val starts = java.util.concurrent.CopyOnWriteArrayList<Long>()

        /** The start times of the conversions that are over, however they were ended. */
        val ended = java.util.concurrent.CopyOnWriteArrayList<Long>()

        @Volatile var stops = 0

        private val slot = TranscodeSlot({
            object : Transcoder {
                @Volatile private var cancelled = false

                override fun write(job: TranscodeJob, out: java.io.OutputStream, made: (Long) -> Unit) {
                    starts += job.startMs
                    val chunk = ByteArray(64 * 1024)
                    try {
                        while (!cancelled) {
                            out.write(chunk)
                            // A later start ends by itself, so a test can read it to its end.
                            if (job.startMs == 1_000L) return
                        }
                        throw IOException("Cancelled")
                    } finally {
                        ended += job.startMs
                    }
                }

                override fun cancel() {
                    cancelled = true
                    stops++
                }
            }
        })
        val server = CastServer(InetAddress.getLoopbackAddress(), allowed = { true }, clock = clock).apply { start() }
        private val probe = MediaProbe(Container.Mp4, 10_000, VideoTrack(1, Codecs.HEVC, 1920, 1080), listOf(AudioTrack(2, Codecs.AAC)))
        private val route = CastRoute.Transcode(0, TranscodeReason.VideoCodec, TranscodeTarget(false, 1280, 720, 4000, 30, TranscodeAudio.Aac, 192, 2))
        val url = CastStreams(server, recovery = null, serving = { DlnaServing("DLNA.ORG_OP=00") }, transcodes = slot)
            .publish(BytesCastSource(ByteArray(16)), probe, route, 0, "video.mkv").url

        fun ask(range: String? = null, query: String = "t=0"): Socket {
            val s = Socket(InetAddress.getLoopbackAddress(), server.boundPort)
            s.soTimeout = 10_000
            val path = java.net.URI(url).path
            val extra = range?.let { "Range: $it\r\n" }.orEmpty()
            s.getOutputStream().write("GET $path?$query HTTP/1.1\r\nConnection: close\r\n$extra\r\n".toByteArray())
            return s
        }

        /** Reads past the window, so byte 0 is gone. */
        fun play(): Socket = ask().also { read(it, 10L * 1024 * 1024) }

        fun read(s: Socket, count: Long) {
            val buffer = ByteArray(64 * 1024)
            var got = 0L
            while (got < count) {
                val n = s.getInputStream().read(buffer)
                assertTrue("cut after $got", n > 0)
                got += n
            }
        }

        /**
         * Moves [now] past the silence limit until [range] is answered with a stream. The
         * connection being played goes on filling its buffers for as long as a machine takes to,
         * and every byte of that counts as not silent.
         */
        fun askAfterSilence(now: java.util.concurrent.atomic.AtomicLong, range: String? = null): Socket {
            val end = System.nanoTime() + 30_000_000_000
            while (true) {
                now.addAndGet(31_000)
                val s = ask(range)
                val answer = status(s)
                if (answer == "HTTP/1.1 200 OK") return s
                s.close()
                assertEquals("HTTP/1.1 503 Service Unavailable", answer)
                assertTrue("still refused", System.nanoTime() < end)
            }
        }

        fun status(s: Socket): String {
            val line = StringBuilder()
            while (true) {
                val c = s.getInputStream().read()
                if (c < 0 || c == '\n'.code) return line.toString().trim()
                line.append(c.toChar())
            }
        }

        override fun close() = server.stop()
    }

    @Test
    fun `a second read does not cancel the conversion being played`() {
        Converting().use { tv ->
            tv.play().use { playing ->
                for (range in listOf("bytes=0-99", "bytes=0-", null, "bytes=900000000-")) {
                    tv.ask(range).use { assertEquals(range, "HTTP/1.1 503 Service Unavailable", tv.status(it)) }
                }
                tv.read(playing, 4L * 1024 * 1024)
                assertEquals(listOf(0L), tv.starts.toList())
                assertEquals(emptyList<Long>(), tv.ended.toList())
                assertEquals(0, tv.stops)
            }
        }
    }

    @Test
    fun `a new start time replaces the conversion`() {
        Converting().use { tv ->
            tv.play().use {
                tv.ask(query = "t=1000").use {
                    assertEquals("HTTP/1.1 200 OK", tv.status(it))
                    tv.read(it, 64L * 1024)
                }
                // Cancelled by the slot, or out of the window it wrote into first: either way over.
                await { 0L in tv.ended }
                assertEquals(listOf(0L, 1_000L), tv.starts.toList())
            }
        }
    }

    @Test
    fun `a TV that dropped its connection gets a stream again`() {
        Converting().use { tv ->
            tv.play().close()
            tv.ask().use {
                assertEquals("HTTP/1.1 200 OK", tv.status(it))
                tv.read(it, 1L * 1024 * 1024)
            }
            assertEquals(2, tv.starts.size)
        }
    }

    @Test
    fun `a TV that went silent without closing gets a stream when it comes back`() {
        val now = java.util.concurrent.atomic.AtomicLong()
        Converting(now::get).use { tv ->
            tv.play().use {
                tv.askAfterSilence(now).use { s -> tv.read(s, 64L * 1024) }
                assertEquals(2, tv.starts.size)
            }
        }
    }

    @Test
    fun `a silent TV that retries with a closed range gets a stream`() {
        val now = java.util.concurrent.atomic.AtomicLong()
        Converting(now::get).use { tv ->
            tv.play().use {
                tv.askAfterSilence(now, "bytes=900000000-900000099").use { s -> tv.read(s, 64L * 1024) }
                assertEquals(2, tv.starts.size)
            }
        }
    }

    @Test
    fun `a refused read starts nothing once its stream is taken down or the server stopped`() {
        // What the waiting request hears: not found. From a stopped server nothing at all, unless it
        // wakes after the listener closed and before stop() reached its socket: then not found too.
        val notFound = "HTTP/1.1 404 Not Found"
        val takeDown: List<Pair<Set<String>, Converting.() -> Unit>> = listOf(
            setOf(notFound) to { server.unpublish(java.net.URI(url).path.substringAfterLast('/')) },
            setOf("", notFound) to { server.stop() },
        )
        for ((answers, end) in takeDown) {
            Converting().use { tv ->
                tv.play().use {
                    tv.ask("bytes=0-99").use { probe ->
                        await { tv.server.served.get() == 2 }
                        // Nothing says a refusal has begun to wait; it takes far less than this.
                        Thread.sleep(300)
                        tv.end()
                        val answer = runCatching { tv.status(probe) }.getOrDefault("")
                        assertTrue(answer, answer in answers)
                        assertEquals(listOf(0L), tv.starts.toList())
                    }
                }
            }
        }
    }

}
