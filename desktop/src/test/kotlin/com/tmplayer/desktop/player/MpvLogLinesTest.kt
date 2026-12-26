package com.tmplayer.desktop.player

import com.tmplayer.data.LogScrubber
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** mpv's own warnings, kept for the log and for the codec that would not start (GitHub #77). */
class MpvLogLinesTest {

    private val lines = MpvLogLines()
    private fun vd(codec: String) = lines.accept(20, "vd", "Failed to initialize a decoder for codec '$codec'.")
    private val nothing = "mpv playback failed (mpv_error=-16)"

    @Test
    fun theCodecThatWouldNotStartReachesTheSheet() {
        assertEquals("[vd] Failed to initialize a decoder for codec 'vp8'.", vd("vp8"))
        assertEquals("VP8", failedFrom(-16, lines, MpvFormats.Failure.NONE).line)
        assertTrue("VP8" in failedFrom(-16, lines, MpvFormats.Failure.NONE).block)
    }

    @Test
    fun aSoundCodecIsNamedToo() {
        lines.accept(20, "ad", "Failed to initialize a decoder for codec 'pcm_f32le'.")
        assertEquals("pcm_f32le", lines.audioCodec)
        assertNull(lines.videoCodec)
        assertTrue(failedFrom(-16, lines, MpvFormats.Failure.NONE).line.isNotBlank())
    }

    @Test
    fun anotherErrorOrNoCodecKeepsWhatWasListed() {
        val listed = MpvFormats.Failure("H.264", "H.264")
        assertEquals(listed, failedFrom(-16, lines, listed))
        vd("vp8")
        assertEquals(listed, failedFrom(-17, lines, listed))
        assertEquals(listed, failedFrom(null, lines, listed))
    }

    @Test
    fun repeatsAreDroppedAndAVideoHasAtMostTwentyLines() {
        assertTrue(vd("vp8") != null)
        assertNull(vd("vp8"))
        val kept = (1..10_000).mapNotNull { lines.accept(30, "ffmpeg", "broken packet $it") }
        assertEquals(19, kept.size)
        lines.reset()
        assertNull(lines.videoCodec)
        assertTrue(vd("vp8") != null)
    }

    @Test
    fun aCodecIsRememberedPastTheCap() {
        repeat(100) { lines.accept(30, "ffmpeg", "broken packet $it") }
        assertNull(vd("mjpeg"))
        assertEquals("mjpeg", lines.videoCodec)
    }

    @Test
    fun quietLevelsAreNotKept() {
        assertNull(lines.accept(40, "cplayer", "Playing something"))
        assertNull(lines.accept(70, "vd", "Failed to initialize a decoder for codec 'vp8'."))
        assertNull(lines.videoCodec)
    }

    @Test
    fun garbageIsOnlyTextAndStaysInsideTheLimits() {
        assertNull(lines.accept(30, "vd", ""))
        assertNull(lines.accept(30, "vd", "\u0000\u0007 \n\r\t"))
        val control = lines.accept(30, "v\nd", "a\u0000b\nc\u001bd")!!
        assertFalse(control, control.any { it.isISOControl() })
        val long = lines.accept(30, "x".repeat(5_000), "y".repeat(1_000_000))!!
        assertTrue(long.length <= 340)
        vd("v'p8")
        vd("a".repeat(33))
        vd("vp 8")
        lines.accept(20, "cplayer", "Failed to initialize a decoder for codec 'vp8'.")
        assertNull(lines.videoCodec)
    }

    @Test
    fun noFileNameChatNameOrLinkIsKept() {
        val secrets = listOf("Holiday", "Secret", "example", "t.me", "Family")
        val said = listOf(
            "Cannot open file '/home/someone/Secret Family/Holiday 2026.mkv': No such file",
            "Cannot open C:\\Users\\Family\\Holiday.mkv",
            "Failed to open https://example.org/Secret?a=1.",
            "join t.me/Secret now",
            "Holiday at sea.mp4 is broken",
            "Error opening memory font: 'Secret Family'",
            "Cannot read tg:Secret",
            "title \"Holiday\" rejected",
        ).mapNotNull { lines.accept(30, "ffmpeg", it) }
        assertTrue(said.isNotEmpty())
        for (line in said) {
            val saved = LogScrubber().scrub("W mpv: $line")
            for (secret in secrets) assertFalse(saved, secret in saved)
        }
    }

    @Test
    fun aPlainMessageIsKeptAsItIs() {
        assertEquals("[ffmpeg/demuxer] mov: can't find codec, isn't it", lines.accept(30, "ffmpeg/demuxer", "mov: can't find codec, isn't it"))
    }

    @Test
    fun theSheetSaysUnsupportedOnlyWithACodec() {
        assertTrue(MpvErrors.describe(nothing, null, codecKnown = true).startsWith(L.playerMpvUnsupported))
        assertTrue(MpvErrors.describe(nothing, null, codecKnown = true).endsWith("(mpv_error=-16)"))
        assertTrue(MpvErrors.describe(nothing, null).startsWith(L.playerMpvNothingToPlay))
        assertTrue(MpvErrors.describe("mpv_error=-17", null, codecKnown = true).startsWith(L.playerMpvUnknownFormat))
    }
}
