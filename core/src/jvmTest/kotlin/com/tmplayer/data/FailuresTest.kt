package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FailuresTest {

    @Test
    fun `a revoked session tells the viewer to sign in again`() {
        val text = Failures.humanise("Unauthorized: AUTH_KEY_UNREGISTERED")
        assertTrue(text, text.contains("sign in again", ignoreCase = true))
    }

    @Test
    fun `a rate limit says how long to wait, in units people use`() {
        assertTrue(Failures.humanise("FLOOD_WAIT_42").contains("42 seconds"))
        assertTrue(Failures.humanise("FLOOD_WAIT_600").contains("10 minutes"))
        assertTrue(Failures.humanise("Too Many Requests: retry after 7200").contains("2 hours"))
    }

    @Test
    fun `a missing chat is explained, not just coded`() {
        val text = Failures.humanise("400: CHAT_NOT_FOUND")
        assertTrue(text, text.contains("isn't there any more"))
    }

    @Test
    fun `a file TDLib keeps outside its folder is said plainly, not blamed on Telegram (TMP-8H4B)`() {
        val text = Failures.humanise("File is not inside the cache")
        assertEquals(com.tmplayer.i18n.L.errorsFileOutsideCache, text)
        assertTrue(Failures.isOutsideCache("400: File is not inside the cache"))
        assertFalse(Failures.isOutsideCache("File not found"))
        assertFalse(Failures.isOutsideCache(null))
        assertFalse(Failures.isNetwork("File is not inside the cache"))
    }

    @Test
    fun `the exact TDLib text from the logs logs no unmapped warning, garbage still does (T2)`() {
        val warned = mutableListOf<String>()
        val before = com.tmplayer.platform.Logger.sink
        com.tmplayer.platform.Logger.sink = object : com.tmplayer.platform.LogSink {
            override fun i(tag: String, message: String) = Unit
            override fun w(tag: String, message: String, error: Throwable?) { warned += message }
        }
        try {
            assertEquals(com.tmplayer.i18n.L.errorsFileOutsideCache, Failures.humanise("File is not inside the cache"))
            assertTrue(warned.toString(), warned.isEmpty())
            assertEquals(Failures.DEFAULT, Failures.humanise("inside the cach\u0000e ~~ 400"))
            assertEquals(1, warned.size)
            assertTrue(Failures.isOutsideCache("NOT INSIDE THE CACHE"))
            assertFalse(Failures.isOutsideCache("\u0000� inside"))
            assertFalse(Failures.isOutsideCache(""))
        } finally {
            com.tmplayer.platform.Logger.sink = before
        }
    }

    @Test
    fun `too many tries and a blocked number are not called a wrong number`() {
        assertEquals(com.tmplayer.i18n.L.errorsPhoneFlood, Failures.humanise("400: PHONE_NUMBER_FLOOD"))
        assertEquals(com.tmplayer.i18n.L.errorsPhoneBanned, Failures.humanise("400: PHONE_NUMBER_BANNED"))
    }

    @Test
    fun `a private channel is distinguished from a deleted one`() {
        assertTrue(Failures.humanise("CHANNEL_PRIVATE").contains("not in this channel"))
    }

    @Test
    fun `a stale file reference suggests the refresh that actually fixes it`() {
        val text = Failures.humanise("FILE_REFERENCE_EXPIRED")
        assertTrue(text, text.contains("Refresh"))
    }

    @Test
    fun `network trouble points at the TV's connection`() {
        assertEquals(Failures.OFFLINE, Failures.humanise("Connection reset by peer"))
        assertEquals(Failures.OFFLINE, Failures.humanise("Timeout waiting for response"))
    }

    @Test
    fun `an IOException with no message is treated as being offline`() {
        assertEquals(Failures.OFFLINE, Failures.humanise(IOException()))
    }

    @Test
    fun `an IOException keeps its own message when it has one`() {
        val text = Failures.humanise(IOException("Telegram stopped sending file 7 at byte 900"))
        assertTrue(text, text.contains("byte 900"))
    }

    @Test
    fun `an unrecognised failure never shows the viewer a protocol code`() {
        // The fallback replaces the raw string rather than appending to it.
        val text = Failures.humanise("500: SOMETHING_NEW_AND_ODD")
        assertEquals(Failures.DEFAULT, text)
        assertTrue(text, !text.contains("SOMETHING_NEW_AND_ODD"))
    }

    @Test
    fun `nothing at all still produces a sentence`() {
        assertTrue(Failures.humanise(null as String?).isNotBlank())
        assertTrue(Failures.humanise("   ").isNotBlank())
        assertTrue(Failures.humanise(null as Throwable?).isNotBlank())
    }

    @Test
    fun `the flood wait number is available, not only the sentence built from it`() {
        assertEquals(42, Failures.floodWaitSeconds("FLOOD_WAIT_42"))
        assertEquals(42, Failures.floodWaitSeconds("Too Many Requests: retry after 42"))
        assertEquals(null, Failures.floodWaitSeconds("CHAT_NOT_FOUND"))
        assertEquals(null, Failures.floodWaitSeconds(null))
    }

    @Test
    fun `the errors that mean the file id has gone stale are the ones worth re-sourcing`() {
        for (raw in listOf(
            "400: FILE_REFERENCE_EXPIRED",
            "400: FILE_ID_INVALID",
            "Invalid file identifier",
            "Unknown file id",
            "File not found",
            "Can't download file",
            "File is not downloadable",
        )) {
            assertTrue(raw, Failures.needsFreshFileReference(raw))
        }
    }

    @Test
    fun `an ordinary failure is not answered by asking for the message again`() {
        assertFalse(Failures.needsFreshFileReference(null))
        assertFalse(Failures.needsFreshFileReference("   "))
        assertFalse(Failures.needsFreshFileReference("FLOOD_WAIT_42"))
        assertFalse(Failures.needsFreshFileReference("Canceled by another downloadFile request"))
        assertFalse(Failures.needsFreshFileReference("No space left on device"))
    }

    @Test
    fun `Media3's parser text is not logged as an unmapped Telegram failure (TMP-9USY)`() {
        val lines = mutableListOf<String>()
        val before = com.tmplayer.platform.Logger.sink
        com.tmplayer.platform.Logger.sink = object : com.tmplayer.platform.LogSink {
            override fun i(tag: String, message: String) { lines += message }
            override fun w(tag: String, message: String, error: Throwable?) { lines += message }
        }
        try {
            // As the 2026-12-11 log had it: garbage bytes read as a Matroska string's size.
            val parser = "String element size: 2147483649 {contentIsMalformed=true, dataType=1}"
            assertTrue(Failures.isPlayerParserText(parser))
            assertEquals(Failures.DEFAULT, Failures.humanise(parser))
            assertEquals(Failures.DEFAULT, Failures.humanise(RuntimeException(parser)))
            // Garbage near it: cut short, doubled, alone, null.
            for (raw in listOf("{contentIsMalformed=", "{contentIsMalformed".repeat(3), "contentIsMalformed=true", "{", "", null)) {
                Failures.humanise(raw)
                Failures.isPlayerParserText(raw)
            }
            assertFalse(Failures.isPlayerParserText("String element size: 2147483649"))
            assertFalse(Failures.isPlayerParserText(null))
        } finally {
            com.tmplayer.platform.Logger.sink = before
        }
        assertTrue(lines.joinToString(), lines.none { "String element size" in it })
        // A Telegram failure nobody mapped still goes to the log.
        assertTrue(lines.joinToString(), lines.any { it.startsWith("Unmapped failure: contentIsMalformed=true") })
    }
}
