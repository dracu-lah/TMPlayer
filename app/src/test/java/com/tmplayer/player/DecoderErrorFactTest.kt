package com.tmplayer.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TMP-8H4B: a decoder hop records the failed decoder's own words, in a key the trace accepts. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DecoderErrorFactTest {

    private val chip = MediaCodecInfo.newInstance(
        "OMX.realtek.video.decoder", MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, null, false, true, false, false, false,
    )

    private val h264 = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(1920).setHeight(1080).build()

    private fun asPlayerSaw(cause: Exception, code: Int) =
        ExoPlaybackException.createForRenderer(cause, "MediaCodecVideoRenderer", 0, h264, C.FORMAT_HANDLED, false, code)

    @Test
    fun `a codec that failed while decoding is named`() {
        val error = asPlayerSaw(MediaCodecDecoderException(IllegalStateException("codec"), chip), PlaybackException.ERROR_CODE_DECODING_FAILED)
        val fact = SessionFacts.decoderError(error)["dec.error"]
        assertTrue(fact, fact!!.startsWith("OMX.realtek.video.decoder code 0"))
        assertTrue(TraceFacts.clean(SessionFacts.decoderError(error)).containsKey("dec.error"))
    }

    @Test
    fun `a codec that would not start says so`() {
        val init = MediaCodecRenderer.DecoderInitializationException(h264, IllegalStateException("no memory"), false, chip)
        val fact = SessionFacts.decoderError(asPlayerSaw(init, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))["dec.error"]
        assertEquals("OMX.realtek.video.decoder init IllegalStateException", fact)
    }

    @Test
    fun `the app's own decoder keeps its message, and anything else records nothing`() {
        val ffmpeg = asPlayerSaw(DecoderException("Failed to decode, error: -11"), PlaybackException.ERROR_CODE_DECODING_FAILED)
        assertEquals("DecoderException Failed to decode, error: -11", SessionFacts.decoderError(ffmpeg)["dec.error"])
        val network = ExoPlaybackException.createForSource(java.io.IOException("cut"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertTrue(SessionFacts.decoderError(network).isEmpty())
        assertTrue(SessionFacts.decoderError(null).isEmpty())
    }
}
