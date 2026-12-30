package com.tmplayer.data

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TDLib's warnings about the line, as they may be put into a log the viewer sends. */
class TdlibWarningsTest {

    @Test
    fun `only the test build raises parts of TDLib's log`() {
        assertEquals(listOf("file_loader", "net_query"), TdlibWarnings.tagsFor("preview"))
        for (type in listOf("release", "debug", "promo", "")) assertEquals(type, emptyList<String>(), TdlibWarnings.tagsFor(type))
    }

    @Test
    fun `the test build's part and query lines stay out of Send logs`() {
        val part = "12-30 10:00:00.000 1 2 W DLTD : [ 2][t 1][1.0][FileDownloader.cpp:616][!Down] Start part [id:3][size:524288]"
        val query = "12-30 10:00:00.000 1 2 W DLTD : [ 2][t 1][1.0][Session.cpp:1165][!Session] Send query to connection [Query:[id:7]]"
        assertEquals(emptyList<String>(), TdlibWarnings.inLogcat(listOf(part, query)))
    }

    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")

    private fun line(text: String, file: String = "ConnectionCreator.cpp", level: Int = 2) =
        "[ $level][t 5][1798450000.123456789][$file:871][!ConnectionCreator]\t$text"

    private fun logcat(level: String, message: String) = "12-28 19:18:20.821  123  456 $level DLTD    : $message"

    @Test
    fun `a connection warning is kept with its source and reason`() {
        val kept = TdlibWarnings.redacted(line("Failed to open connection: [Error : 0 : Connection timed out]"))
        assertEquals("ConnectionCreator.cpp:871 Failed to open connection: [Error : 0 : Connection timed out]", kept)
    }

    @Test
    fun `only the test build writes warnings`() {
        assertEquals(TdlibWarnings.WARNING, TdlibWarnings.levelFor("preview"))
        for (type in listOf("release", "debug", "promo", "")) assertEquals(type, 1, TdlibWarnings.levelFor(type))
    }

    @Test
    fun `a part told to wait, with its file reference, never reaches a sent log`() {
        val delay = line("Delay: [Query:1][upload.getFile][file_reference = 0xAB12] FLOOD_PREMIUM_WAIT_7", "NetQueryDelayer.cpp")
        assertEquals(emptyList<String>(), TdlibWarnings.inLogcat(listOf(logcat("W", delay), logcat("W", "  file_reference = 0xAB12"))))
    }

    @Test
    fun `addresses, numbers, names, paths and keys are taken out`() {
        val secret = "0123456789abcdef0123456789abcdef"
        val kept = TdlibWarnings.redacted(
            line(
                "to 192.168.1.23:443 and [2001:db8::7334]:443 via proxy.example.org +91 98765 43210 " +
                    "user 123456789 auth_key $secret chat \"Family videos\" @someone /data/user/0/app/files/Holiday clip.mp4",
                "Session.cpp",
            ),
        )!!
        for (gone in listOf("192.168", "2001:db8", "example.org", "98765", "123456789", secret, "Family", "someone", "Holiday", "clip")) {
            assertFalse("$gone in $kept", kept.contains(gone))
        }
    }

    @Test
    fun `nothing but the line's own files, and nothing below a warning`() {
        assertNull(TdlibWarnings.redacted(line("Receive message in chat", "MessagesManager.cpp")))
        assertNull(TdlibWarnings.redacted(line("Handshake done", "HandshakeActor.cpp", level = 3)))
        assertNull(TdlibWarnings.redacted("not a TDLib line"))
        assertNull(TdlibWarnings.redacted(""))
        assertNull(TdlibWarnings.redacted("[ 99999999999][t 1][1.0][Session.cpp:1] m"))
        assertNotNull(TdlibWarnings.redacted(line("Handshake failed", "HandshakeActor.cpp", level = 1)))
        assertTrue(TdlibWarnings.redacted(line("no ".repeat(5_000)))!!.length <= TdlibWarnings.MAX_LENGTH)
    }

    @Test
    fun `logcat keeps the app's lines and TDLib's errors, and only the last warnings, redacted`() {
        val app = "12-28 19:18:20.821  123  456 I Td      : connection: Connecting"
        val error = logcat("E", line("Handshake failed", level = 1))
        val other = logcat("W", line("chat \"x\"", "MessagesManager.cpp"))
        val warnings = (0 until 100).map { logcat("W", line("closed by 10.0.0.1 try $it")) }
        val out = TdlibWarnings.inLogcat(listOf(app, error, other) + warnings)
        assertEquals(listOf(app, error), out.take(2))
        assertEquals(TdlibWarnings.MAX_LINES + 2, out.size)
        assertEquals(logcat("W", "ConnectionCreator.cpp:871 closed by [address] try 99"), out.last())
    }

    @Test
    fun `TDLib's log file gives its connection lines with their time, and only the last ones`() {
        val lines = (0 until 100).map { line("closed $it") } + "cut sho" + line("x", "Td.cpp")
        val out = TdlibWarnings.inFile(lines) { LocalTime.ofSecondOfDay(it % 86_400).format(CLOCK) }
        assertEquals(TdlibWarnings.MAX_LINES, out.size)
        assertEquals("TDLib 09:26:40 ConnectionCreator.cpp:871 closed 99", out.last())
        // The export scrubs it again, and the time must still read.
        assertEquals(out.last(), LogScrubber().scrub(out.last()))
    }
}
