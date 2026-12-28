package com.tmplayer.player

import androidx.media3.common.PlaybackException
import com.tmplayer.player.demux.FfmpegFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.File
import java.io.IOException

/** TMP-K3EE: a broken file stops after one more try, and FFmpeg is not asked for what it cannot read. */
class BrokenFileRetryTest {
    private fun failure(code: Int, cause: Throwable? = null) = PlaybackException("Source error", cause, code)

    @Test
    fun `malformed and a bare end of file are a broken file`() {
        assertTrue(EngineFailures.isBrokenFile(failure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)))
        assertTrue(EngineFailures.isBrokenFile(failure(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, EOFException())))
    }

    @Test
    fun `the line and Telegram are not`() {
        val io = PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        assertFalse(EngineFailures.isBrokenFile(failure(io, java.net.SocketException("reset"))))
        assertFalse(EngineFailures.isBrokenFile(failure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, java.net.SocketTimeoutException())))
        assertFalse(EngineFailures.isBrokenFile(failure(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, ReadPastEnd(2, 1, "file"))))
        assertFalse(EngineFailures.isBrokenFile(failure(io, IOException("Telegram lost track of file 1", EOFException()))))
        assertFalse(EngineFailures.isBrokenFile(failure(io, EOFException("Telegram closed the stream"))))
        assertFalse(EngineFailures.isBrokenFile(failure(io)))
    }

    @Test
    fun `FFmpeg is not reopened for a container only Media3 reads`() {
        assertFalse(FfmpegFormats.mayRead("video/x-matroska", "a.mkv"))
        assertFalse(FfmpegFormats.mayRead("video/mp4", ""))
        assertFalse(FfmpegFormats.mayRead("", "a.MP4"))
        assertTrue(FfmpegFormats.mayRead("video/mp4", "a.asf"))
        assertTrue(FfmpegFormats.mayRead("", "a.wmv"))
        assertTrue(FfmpegFormats.mayRead("", ""))
    }

    @Test
    fun `the containers listed are the FFmpeg reader's own`() {
        val patch = File("../scripts/media3ext/tmplayer-decoders.patch").readText()
        val block = patch.substringAfter("kDemuxers[] = {").substringBefore("};")
        assertEquals(Regex("\"([a-z0-9]+)\"").findAll(block).map { it.groupValues[1] }.toSet(), FfmpegFormats.DEMUXERS)
    }
}
