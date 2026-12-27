package com.tmplayer.desktop.player

import com.tmplayer.desktop.os.RenderCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMeterTest {

    private class Fake(private val values: Map<String, Any> = emptyMap()) : MpvFormats.Props {
        override fun string(name: String) = values[name] as? String
        override fun int(name: String) = values[name] as? Int
        override fun double(name: String) = values[name] as? Double
        override fun bool(name: String) = values[name] as? Boolean
    }

    private var time = 0L
    private val meter = PlaybackMeter { time }
    private val screen = PlaybackMeter.Screen("OPENGL", "OpenGLSurfaceRingBackend", "Mesa Intel Graphics", 143.98)

    private fun sample(props: MpvFormats.Props, playing: Boolean = true, pausedForCache: Boolean = false, seen: PlaybackMeter.Screen = screen) {
        meter.sample(props, playing, pausedForCache, seen)
        time += 250
    }

    @Test
    fun nothingPlayedIsNoLine() {
        assertNull(meter.line())
        assertNull(meter.take())
    }

    @Test
    fun aSampleOrPingLandingAfterTheCloseIsDropped() {
        var open = true
        val props = Fake(mapOf("video-codec-name" to "h264", "frame-drop-count" to 9))
        meter.sample(props, true, false, screen) { open }
        open = false
        meter.take()
        meter.sample(props, true, false, screen) { open }
        meter.stall(500) { open }
        assertNull(meter.line())
        sample(Fake(mapOf("video-codec-name" to "hevc")))
        val line = meter.line()!!
        assertTrue(line, "dropped=unknown" in line)
        assertTrue(line, "longest stall=0 ms" in line)
    }

    @Test
    fun theCodecOfAnMpvWithoutCodecNames() {
        sample(Fake(mapOf("video-format" to "hevc")))
        val line = meter.line()!!
        assertTrue(line, "hevc" in line)
    }

    @Test
    fun aFullLine() {
        val props = Fake(
            mapOf(
                "video-codec-name" to "hevc", "video-params/w" to 3840, "video-params/h" to 2160,
                "video-params/pixelformat" to "yuv420p10le", "container-fps" to 23.976, "hwdec-current" to "no",
                "frame-drop-count" to 3, "decoder-frame-drop-count" to 1, "vo-delayed-frame-count" to 7,
            ),
        )
        repeat(5) { sample(props) }
        repeat(4) { sample(props, pausedForCache = true) }
        meter.stall(40)
        meter.stall(240)
        assertEquals(
            "Playback: renderer=OPENGL surface=OpenGLSurfaceRingBackend card=Mesa Intel Graphics display=144.0 Hz, " +
                "hevc 3840x2160 10-bit 24.0 fps, decoder=software, played 1 s, dropped=3 decoder-dropped=1 late=7, " +
                "shown=unknown skipped=unknown uneven=unknown longest hold=unknown, " +
                "cache pauses=1 (1 s), longest stall=240 ms, stalls over 100 ms=1",
            meter.take(),
        )
        assertNull(meter.take())
    }

    @Test
    fun missingValuesReadAsUnknown() {
        sample(Fake(), seen = PlaybackMeter.Screen())
        sample(Fake(), seen = PlaybackMeter.Screen())
        sample(Fake(mapOf("video-codec-name" to "h264")), seen = PlaybackMeter.Screen())
        val line = meter.line()!!
        assertTrue(line, "renderer=unknown surface=unknown card=unknown display=unknown Hz" in line)
        assertTrue(line, "unknown-bit unknown fps, decoder=unknown" in line)
        assertTrue(line, "dropped=unknown decoder-dropped=unknown late=unknown" in line)
    }

    @Test
    fun garbageStaysOutOfTheNumbers() {
        val props = Fake(
            mapOf(
                "video-codec-name" to "h264", "container-fps" to Double.NaN, "video-params/w" to -5,
                "frame-drop-count" to -1, "video-params/pixelformat" to "???",
            ),
        )
        sample(props, seen = screen.copy(displayHz = Double.POSITIVE_INFINITY))
        time += 3_600_000
        sample(props, seen = screen.copy(displayHz = Double.POSITIVE_INFINITY))
        val line = meter.line()!!
        assertTrue(line, "display=unknown Hz" in line)
        assertTrue(line, "0x0 8-bit unknown fps" in line)
        assertTrue(line, "played 2 s, dropped=unknown" in line)
    }

    @Test
    fun aRateThatChangedShowsItsRangeAndTheNextVideoStartsClean() {
        val props = Fake(mapOf("video-codec-name" to "h264"))
        for (hz in listOf(null, 144.0, 0.0, 60.0, Double.NaN, 144.0, null)) sample(props, seen = screen.copy(displayHz = hz))
        val line = meter.take()!!
        assertTrue(line, "display=144.0 (60.0 to 144.0) Hz," in line)
        sample(props, seen = screen.copy(displayHz = 60.0))
        sample(props, seen = screen.copy(displayHz = 60.01))
        val next = meter.take()!!
        assertTrue(next, "display=60.0 Hz," in next)
    }

    @Test
    fun theCardIsReadFromSkikosRenderInfo() {
        assertEquals("NVIDIA GeForce RTX 4050", RenderCheck.cardName("GraphicsApi: DIRECT3D\nVideo card: NVIDIA GeForce RTX 4050\nTotal VRAM: 6000 MB\n"))
        assertEquals("llvmpipe", RenderCheck.cardName("GraphicsApi: OPENGL\nVendor: Mesa\nModel: llvmpipe\n"))
        assertNull(RenderCheck.cardName(null))
        assertNull(RenderCheck.cardName("garbage\nModel: \n"))
    }
}
