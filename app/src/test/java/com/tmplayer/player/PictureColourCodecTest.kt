package com.tmplayer.player

import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** HX114: what the picture choices write into a decoder's configuration, and the log's words for a format. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PictureColourCodecTest {

    private fun video() = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, 1920, 1080)

    @Test
    fun `Automatic writes nothing, so the decoder is configured as before`() {
        val format = video()
        assertFalse(PictureColourCodec.configure(format, ToneMapChoice.Auto, RangeChoice.Auto, sdk = 34))
        assertFalse(format.containsKey("color-transfer-request"))
        assertFalse(format.containsKey(MediaFormat.KEY_COLOR_RANGE))
        // Off leaves the HDR picture to the screen too: no request.
        assertFalse(PictureColourCodec.configure(format, ToneMapChoice.Off, RangeChoice.Auto, sdk = 34))
    }

    @Test
    fun `On asks for SDR from Android 12, and a forced range replaces Media3's`() {
        val format = video().apply { setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED) }
        assertTrue(PictureColourCodec.configure(format, ToneMapChoice.On, RangeChoice.Full, sdk = 34))
        assertEquals(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, format.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST))
        assertEquals(MediaFormat.COLOR_RANGE_FULL, format.getInteger(MediaFormat.KEY_COLOR_RANGE))
    }

    @Test
    fun `before Android 12 there is no SDR request, and Android 6 gets no colour key at all`() {
        val eleven = video()
        PictureColourCodec.configure(eleven, ToneMapChoice.On, RangeChoice.Limited, sdk = 30)
        assertFalse(eleven.containsKey("color-transfer-request"))
        assertEquals(MediaFormat.COLOR_RANGE_LIMITED, eleven.getInteger(MediaFormat.KEY_COLOR_RANGE))
        val six = video()
        assertFalse(PictureColourCodec.configure(six, ToneMapChoice.On, RangeChoice.Full, sdk = 23))
        assertFalse(six.containsKey(MediaFormat.KEY_COLOR_RANGE))
    }

    @Test
    fun `a format's colour reads in the log's words`() {
        val hdr = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setColorInfo(
                ColorInfo.Builder()
                    .setColorSpace(C.COLOR_SPACE_BT2020)
                    .setColorTransfer(C.COLOR_TRANSFER_ST2084)
                    .setColorRange(C.COLOR_RANGE_LIMITED)
                    .setLumaBitdepth(10)
                    .build(),
            )
            .build()
        val facts = PictureColourCodec.facts(hdr)
        assertEquals(PictureColour.Facts("bt.2020", "pq", "bt.2020", "limited", 10), facts)
        assertEquals("hdr10", PictureColour.hdrFormat(facts))
        // An untagged stream: nothing known, said as unknown rather than guessed.
        val bare = PictureColourCodec.facts(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).build())
        assertEquals("unknown", PictureColour.hdrFormat(bare))
        val dv = PictureColourCodec.facts(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.05.06").build())
        assertTrue(dv.dolbyVision)
        // Media3's and MediaFormat's range numbers are the same.
        assertEquals(C.COLOR_RANGE_FULL, MediaFormat.COLOR_RANGE_FULL)
        assertEquals(C.COLOR_RANGE_LIMITED, MediaFormat.COLOR_RANGE_LIMITED)
    }

    @Test
    fun `the screen's HDR types read as words`() {
        assertEquals("none", PictureColourCodec.displayHdr("none"))
        assertEquals("hdr10,hlg", PictureColourCodec.displayHdr("2,3"))
        assertEquals("dolby-vision,hdr10+,other", PictureColourCodec.displayHdr("1,4,9"))
        assertEquals("unknown", PictureColourCodec.displayHdr(null))
    }

    @Test
    fun `the decoder's output line says whether it tone mapped`() {
        val out = video().apply {
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        assertEquals(
            "Picture out (c2.mtk.hevc.decoder): standard=bt.2020 transfer=sdr range=limited",
            PictureColourCodec.outputLine(out, "c2.mtk.hevc.decoder"),
        )
        assertEquals(
            "Picture out (x): standard=unknown transfer=unknown range=unknown",
            PictureColourCodec.outputLine(video(), "x\n; y".take(1)),
        )
    }
}
