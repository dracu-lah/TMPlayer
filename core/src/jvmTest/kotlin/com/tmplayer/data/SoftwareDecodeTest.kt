package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftwareDecodeTest {

    @Test
    fun `av1 in software is heavy on a weak device from 720p, cinema crops included`() {
        assertTrue(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 1920, 1080, hardware = false, weak = true))
        assertTrue(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 1280, 536, hardware = false, weak = true))
        assertTrue(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 0, 0, hardware = false, weak = true))
        assertFalse(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 854, 480, hardware = false, weak = true))
    }

    @Test
    fun `other formats in software are heavy from 1080p`() {
        assertTrue(SoftwareDecode.heavy(SoftwareDecode.MIME_HEVC, 1920, 800, hardware = false, weak = true))
        assertTrue(SoftwareDecode.heavy(SoftwareDecode.MIME_VP9, 3840, 2160, hardware = false, weak = true))
        assertFalse(SoftwareDecode.heavy(SoftwareDecode.MIME_HEVC, 1280, 720, hardware = false, weak = true))
        // A size not known yet is no reason for anything but AV1.
        assertFalse(SoftwareDecode.heavy(SoftwareDecode.MIME_HEVC, 0, 0, hardware = false, weak = true))
    }

    @Test
    fun `hardware, a strong device or no picture is never heavy`() {
        assertFalse(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 1920, 1080, hardware = true, weak = true))
        assertFalse(SoftwareDecode.heavy(SoftwareDecode.MIME_AV1, 1920, 1080, hardware = false, weak = false))
        assertFalse(SoftwareDecode.heavy(null, 1920, 1080, hardware = false, weak = true))
        assertFalse(SoftwareDecode.heavy("image/jpeg", 1920, 1080, hardware = false, weak = true))
    }

    @Test
    fun `a television or a phone short of memory counts as weak`() {
        assertTrue(SoftwareDecode.weak(tv = true, fit = DeviceFit.Fine))
        assertTrue(SoftwareDecode.weak(tv = false, fit = DeviceFit(shortOfMemory = true, shortOfStorage = false)))
        assertFalse(SoftwareDecode.weak(tv = false, fit = DeviceFit(shortOfMemory = false, shortOfStorage = true)))
    }

    @Test
    fun `the note is said once per video`() {
        assertTrue(SoftwareDecode.noteOnce(91, 1))
        assertFalse(SoftwareDecode.noteOnce(91, 1))
        assertTrue(SoftwareDecode.noteOnce(91, 2))
    }

    @Test
    fun `a heavy upload is remembered for the next open`() {
        assertFalse(SoftwareDecode.knownHeavy(92, 1))
        SoftwareDecode.rememberHeavy(92, 1)
        assertTrue(SoftwareDecode.knownHeavy(92, 1))
    }

    @Test
    fun `4k in software on a weak device is unwatchable, 1080p is only heavy`() {
        assertTrue(SoftwareDecode.unwatchable(SoftwareDecode.MIME_HEVC, 3840, 2160, hardware = false, weak = true))
        assertTrue(SoftwareDecode.unwatchable(SoftwareDecode.MIME_HEVC, 3840, 1600, hardware = false, weak = true))
        assertTrue(SoftwareDecode.unwatchable(SoftwareDecode.MIME_AV1, 3840, 2076, hardware = false, weak = true))
        assertFalse(SoftwareDecode.unwatchable(SoftwareDecode.MIME_HEVC, 1920, 1080, hardware = false, weak = true))
        assertFalse(SoftwareDecode.unwatchable(SoftwareDecode.MIME_HEVC, 3840, 2160, hardware = true, weak = true))
        assertFalse(SoftwareDecode.unwatchable(SoftwareDecode.MIME_HEVC, 3840, 2160, hardware = false, weak = false))
    }

    private val hevc = SoftwareDecode.MIME_HEVC

    @Test
    fun `a cpu judged 4k picture is beyond software on a device that is not weak`() {
        assertTrue(SoftwareDecode.beyondSoftware(hevc, 3840, 2160, hardware = false, weak = false, judgedTooSlow = true))
        assertFalse(SoftwareDecode.beyondSoftware(hevc, 3840, 2160, hardware = false, weak = false, judgedTooSlow = false))
        assertTrue(SoftwareDecode.beyondSoftware(hevc, 3840, 2160, hardware = false, weak = true, judgedTooSlow = false))
        assertFalse(SoftwareDecode.beyondSoftware(hevc, 1920, 1080, hardware = false, weak = false, judgedTooSlow = true))
        assertFalse(SoftwareDecode.beyondSoftware(hevc, 3840, 2160, hardware = true, weak = false, judgedTooSlow = true))
        assertTrue(SoftwareDecode.beyondSoftware(hevc, 3840, 1600, hardware = false, weak = false, judgedTooSlow = true))
    }

    @Test
    fun `a stuck stall beyond software needs stuck, not starved and the software decoder`() {
        fun stall(stuck: Boolean = true, starved: Boolean = false, software: Boolean = true) =
            SoftwareDecode.stallBeyondSoftware(stuck, starved, software, hevc, 3840, 2160, judgedTooSlow = true)
        assertTrue(stall())
        assertFalse(stall(starved = true))
        assertFalse(stall(software = false))
        assertFalse(stall(stuck = false))
        assertFalse(SoftwareDecode.stallBeyondSoftware(true, false, true, hevc, 3840, 2160, judgedTooSlow = false))
    }

    @Test
    fun `garbage mime or sizes never throw and are never beyond software`() {
        val mimes = listOf(null, "", "image/jpeg", "audio/eac3", "video/", "\u0000", "x".repeat(10_000))
        val sizes = listOf(0, -1, Int.MIN_VALUE, Int.MAX_VALUE)
        for (m in mimes) for (w in sizes) for (h in sizes) {
            SoftwareDecode.beyondSoftware(m, w, h, hardware = false, weak = true, judgedTooSlow = true)
            SoftwareDecode.stallBeyondSoftware(true, false, true, m, w, h, judgedTooSlow = true)
        }
        for (m in listOf(null, "", "image/jpeg", "audio/eac3")) {
            for (s in sizes) {
                assertFalse(SoftwareDecode.beyondSoftware(m, s, s, hardware = false, weak = true, judgedTooSlow = true))
                assertFalse(SoftwareDecode.stallBeyondSoftware(true, false, true, m, s, s, judgedTooSlow = true))
            }
        }
    }

    @Test
    fun `a software pick is set aside only on a tv, too slow, with a hardware decoder listed`() {
        fun veto(tv: Boolean = true, pick: Boolean = true, slow: Boolean = true, hw: Boolean = true) =
            SoftwareDecode.vetoSoftwarePick(tv, pick, slow, hw)
        assertTrue(veto())
        assertFalse(veto(tv = false))
        assertFalse(veto(pick = false))
        assertFalse(veto(slow = false))
        assertFalse(veto(hw = false))
    }

    @Test
    fun `a stuck stop on software hops back to hardware once, on a tv, never when starved`() {
        fun hop(
            tv: Boolean = true, stuck: Boolean = true, starved: Boolean = false,
            software: Boolean = true, hw: Boolean = true, hopped: Boolean = false,
        ) = SoftwareDecode.hopBackToHardware(tv, stuck, starved, software, hw, hopped)
        assertTrue(hop())
        assertFalse(hop(hopped = true))
        assertFalse(hop(tv = false))
        assertFalse(hop(stuck = false))
        assertFalse(hop(starved = true))
        assertFalse(hop(software = false))
        assertFalse(hop(hw = false))
    }

    @Test
    fun `a picture with no size, no codec or a nan frame rate never throws in the judge`() {
        val cpu = DecodeJudge.Cpu(4, 1.7f, false)
        for (mime in listOf("", "video/unknown", DecodeJudge.MIME_HEVC)) {
            for (fps in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
                val picture = DecodeJudge.Picture(mime, 8, 0, 0, fps)
                DecodeJudge.judge(picture, hardware = false, cpu = cpu)
                DecodeJudge.load(picture, cpu)
            }
        }
        assertFalse(SoftwareDecode.vetoSoftwarePick(tv = true, softwarePick = true, tooSlow = false, hardwareListed = false))
    }

    @Test
    fun `the hop back to hardware is once only`() {
        var hopped = false
        var hops = 0
        repeat(3) {
            if (SoftwareDecode.hopBackToHardware(true, true, false, true, true, hopped)) { hops++; hopped = true }
        }
        assertEquals(1, hops)
    }
}
