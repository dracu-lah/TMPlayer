package com.tmplayer.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.upstream.Loader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TMP-XQCC: a parser crash filed as IO_UNSPECIFIED must reach the FFmpeg extractor, not the retry loop. */
class ExtractorBugTest {
    private fun xqcc(): PlaybackException {
        val aioobe = ArrayIndexOutOfBoundsException("length=1; index=1")
        return PlaybackException("Source error", Loader.UnexpectedLoaderException(aioobe), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
    }

    @Test
    fun `the XQCC cause chain is an extractor bug, not recoverable, and the decoder's failure`() {
        val error = xqcc()
        assertTrue(EngineFailures.isExtractorBug(error))
        assertFalse(EngineFailures.isRecoverable(error))
        assertEquals(EngineFailure.Decoder, EngineFailures.of(error))
    }

    @Test
    fun `a plain IO failure keeps its retry`() {
        val error = PlaybackException("Source error", java.io.IOException("reset"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertFalse(EngineFailures.isExtractorBug(error))
        assertTrue(EngineFailures.isRecoverable(error))
        val io = PlaybackException("x", Loader.UnexpectedLoaderException(java.io.IOException("disk")), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertFalse(EngineFailures.isExtractorBug(io))
    }

    @Test
    fun `garbage with null, no cause and a cause loop never throw or hang`() {
        assertFalse(EngineFailures.isExtractorBug(null))
        assertFalse(EngineFailures.isExtractorBug(RuntimeException()))
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        assertFalse(EngineFailures.isExtractorBug(b))
        val loop = PlaybackException("x", a, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertFalse(EngineFailures.isExtractorBug(loop))
    }
}
