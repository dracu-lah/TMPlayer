package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** HX114: the picture choices' defaults and meanings per engine, and the log line a report carries. */
class PictureColourTest {

    @Test
    fun `both choices default to Automatic, so a viewer who never opens them plays as before`() {
        assertEquals(ToneMapChoice.Auto, ToneMapChoice.from(null))
        assertEquals(ToneMapChoice.Auto, ToneMapChoice.from(""))
        assertEquals(ToneMapChoice.Auto, ToneMapChoice.from("bright"))
        assertEquals(ToneMapChoice.On, ToneMapChoice.from(" ON "))
        assertEquals(RangeChoice.Auto, RangeChoice.from(null))
        assertEquals(RangeChoice.Auto, RangeChoice.from("16-235"))
        assertEquals(RangeChoice.Full, RangeChoice.from("full"))
        ToneMapChoice.entries.forEach { assertEquals(it, ToneMapChoice.from(it.key)) }
        RangeChoice.entries.forEach { assertEquals(it, RangeChoice.from(it.key)) }
    }

    @Test
    fun `Automatic changes nothing in mpv or in the Android decoder`() {
        // mpv's own default, and no video filter at all.
        assertEquals("auto", PictureColour.mpvToneMapping(ToneMapChoice.Auto))
        assertEquals("", PictureColour.mpvVideoFilter(RangeChoice.Auto))
        // Media3's range from the container stays, and no SDR request on any Android.
        assertNull(PictureColour.mediaCodecRange(RangeChoice.Auto))
        assertFalse(PictureColour.requestsSdr(ToneMapChoice.Auto, 35))
        assertEquals("system", PictureColour.androidToneMapping(ToneMapChoice.Auto, 35))
    }

    @Test
    fun `the forced choices map to mpv's words and MediaFormat's numbers`() {
        assertEquals("bt.2390", PictureColour.mpvToneMapping(ToneMapChoice.On))
        assertEquals("clip", PictureColour.mpvToneMapping(ToneMapChoice.Off))
        assertEquals("format=colorlevels=limited", PictureColour.mpvVideoFilter(RangeChoice.Limited))
        assertEquals("format=colorlevels=full", PictureColour.mpvVideoFilter(RangeChoice.Full))
        // MediaFormat.COLOR_RANGE_LIMITED is 2 and COLOR_RANGE_FULL is 1.
        assertEquals(2, PictureColour.mediaCodecRange(RangeChoice.Limited))
        assertEquals(1, PictureColour.mediaCodecRange(RangeChoice.Full))
    }

    @Test
    fun `the decoder is asked for SDR only when On, and only from Android 12`() {
        assertTrue(PictureColour.requestsSdr(ToneMapChoice.On, 31))
        assertFalse(PictureColour.requestsSdr(ToneMapChoice.On, 30))
        assertFalse(PictureColour.requestsSdr(ToneMapChoice.Off, 35))
        assertEquals("decoder asked for sdr", PictureColour.androidToneMapping(ToneMapChoice.On, 33))
        assertTrue("android 12" in PictureColour.androidToneMapping(ToneMapChoice.On, 28))
    }

    @Test
    fun `the HDR format comes from the transfer, Dolby Vision and HDR10+ first`() {
        assertEquals("hdr10", PictureColour.hdrFormat(PictureColour.Facts(transfer = "pq")))
        assertEquals("hlg", PictureColour.hdrFormat(PictureColour.Facts(transfer = "HLG")))
        assertEquals("none", PictureColour.hdrFormat(PictureColour.Facts(transfer = "bt.1886")))
        assertEquals("unknown", PictureColour.hdrFormat(PictureColour.Facts()))
        assertEquals("dolby-vision", PictureColour.hdrFormat(PictureColour.Facts(transfer = "pq", dolbyVision = true)))
        assertEquals("hdr10+", PictureColour.hdrFormat(PictureColour.Facts(transfer = "pq", hdr10Plus = true)))
    }

    @Test
    fun `the line says the colour, the choices and the engine, and nothing else`() {
        val line = PictureColour.line(
            engine = "mpv",
            facts = PictureColour.Facts("bt.2020", "pq", "bt.2020-ncl", "limited", 10),
            tone = ToneMapChoice.Auto,
            range = RangeChoice.Full,
            toneMapping = "bt.2390",
            extra = listOf("shown-range" to "full"),
        )
        assertEquals(
            "Picture (mpv): primaries=bt.2020 transfer=pq matrix=bt.2020-ncl range=limited depth=10 hdr=hdr10; " +
                "tone mapping setting=auto engine=bt.2390; range setting=full; shown-range=full",
            line,
        )
    }

    @Test
    fun `what an engine says is outside data, unknown when missing, trimmed and capped when odd`() {
        val line = PictureColour.line(
            engine = "",
            facts = PictureColour.Facts(primaries = "  ", transfer = null, range = "full\n; rm -rf /", bitDepth = 9_999),
            tone = ToneMapChoice.Off,
            range = RangeChoice.Auto,
            toneMapping = "x".repeat(500),
            extra = List(50) { "k" to "v" },
        )
        assertTrue(line.startsWith("Picture (unknown): primaries=unknown transfer=unknown"), line)
        assertTrue("range=fullrm-rf" in line, line)
        assertTrue("depth=unknown" in line, line)
        assertFalse('\n' in line)
        assertTrue(line.length < 1_000, "capped: ${line.length}")
    }
}
