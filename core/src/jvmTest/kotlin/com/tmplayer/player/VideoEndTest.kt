package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real failure shapes of the reports, replayed as invented facts: each must give its cause. */
class VideoEndTest {

    private fun run() = VideoRun(0)

    private fun VideoRun.video(w: Int, h: Int, dec: String) = facts(mapOf("fmt.size" to "${w}x$h", "dec.name" to dec))

    private fun assertEnd(run: VideoRun, at: Long, outcome: EndOutcome, cause: EndCause) {
        assertEquals(outcome, run.outcome(at))
        assertEquals(cause, run.cause(at))
    }

    /** TMP-9USY: stuck on a line slower than the video, once blamed on the decoder. */
    @Test
    fun slowLineIsNotTheDecoder() {
        val run = run()
        run.video(1920, 1080, "c2.vendor.hevc.decoder")
        run.line = LineState.Arriving
        run.picture(2_000)
        run.reading(20_000, 40, 0, 20_000, 0)
        run.waitBegan(22_000, 200)
        val wait = run.waitEnded(30_000, 7_500)!!
        assertTrue(wait.startsWith("Wait: cause=data for=8000ms at=playing"), wait)
        run.failed(EndFailure.Stuck, 31_000)
        assertEnd(run, 40_000, EndOutcome.Stopped, EndCause.LineWaiting)
    }

    /** TMP-FZCF: 4K 10 bit in software on a phone whose chip stops at 1080p. */
    @Test
    fun fourKInSoftwareIsTooLarge() {
        val run = run()
        run.video(3840, 2160, "ffmpegLavc63-hevc")
        run.reading(15_000, 0, 0, 30_000, 0)
        run.failed(EndFailure.Stuck, 15_000)
        assertEnd(run, 20_000, EndOutcome.NeverStarted, EndCause.TooLarge)
    }

    /** TMP-RZ9D: the hardware session waited for bytes, the software pick then froze. */
    @Test
    fun hardwareWaitedThenSoftwareFroze() {
        val hardware = run()
        hardware.video(3840, 2160, "OMX.vendor.video.decoder.hevc")
        hardware.picture(3_000)
        repeat(6) {
            hardware.waitBegan(10_000L + it * 5_000, 100)
            hardware.waitEnded(14_000L + it * 5_000, 3_900)
        }
        hardware.reading(65_000, 0, 0, 2_000, 0)
        assertEnd(hardware, 70_000, EndOutcome.Played, EndCause.LineWaiting)

        val software = run()
        software.video(3840, 2160, "c2.android.hevc.decoder")
        software.picture(3_000)
        software.failed(EndFailure.Stuck, 20_000)
        assertEnd(software, 21_000, EndOutcome.Stopped, EndCause.TooLarge)
    }

    /** TMP-U228: ZIP parts under a name the archive path did not know, joined as raw video. */
    @Test
    fun zipBytesNothingCouldRead() {
        val run = run()
        run.head = VideoRun.headWord(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 20, 0, 0, 0))
        run.ending = VideoRun.endingOf("Invented_name_zip.001")
        run.parts = 2
        run.failed(EndFailure.NoExtractor, 4_000)
        assertEnd(run, 9_000, EndOutcome.NeverStarted, EndCause.ArchivePacked)
        val line = run.end(9_000)!!
        assertTrue("head=zip" in line && "ending=001" in line && "Invented" !in line, line)
    }

    /** GitHub issue 77: the desktop engine has no decoder for the codec. */
    @Test
    fun noDecoderForTheCodec() {
        val run = run()
        run.codec = "vc1image"
        run.failed(EndFailure.Decoder, 1_000)
        assertEnd(run, 2_000, EndOutcome.NeverStarted, EndCause.DecoderError)
    }

    /** TMP-787U: a TV chip dropping a thousand frames with the buffer full. */
    @Test
    fun droppedWithAFullBufferIsTheDecoder() {
        val run = run()
        run.video(1920, 816, "OMX.vendor.VIDEO.DECODER.HEVC")
        run.picture(2_500)
        run.reading(20_000, 0, 0, 55_000, 0)
        val wait = run.reading(5_000, 1031, 0, 28_000, 0)!!
        assertTrue(wait.startsWith("Wait: cause=decoder"), wait)
        run.reading(300_000, 800, 0, 40_000, 0)
        assertEnd(run, 340_000, EndOutcome.Played, EndCause.DecoderSlow)
    }

    @Test
    fun silentDecoderAndCleanPlay() {
        val silent = run()
        silent.frames = 0
        silent.aheadMs = 12_000
        silent.video(1920, 1080, "c2.vendor.av1.decoder")
        assertEnd(silent, 9_200, EndOutcome.NeverStarted, EndCause.DecoderSilent)

        val clean = run()
        clean.picture(900)
        clean.reading(90_000, 2, 0, 40_000, 0)
        assertEnd(clean, 95_000, EndOutcome.Played, EndCause.None)

        val left = run()
        assertEnd(left, 2_000, EndOutcome.LeftEarly, EndCause.None)
    }

    @Test
    fun aSeekIsNotARebuffer() {
        val run = run()
        run.picture(1_000)
        run.seeked()
        run.waitBegan(5_000, 0)
        assertTrue("at=seek" in run.waitEnded(9_000, 3_800)!!)
        run.reading(70_000, 0, 0, 30_000, 0)
        assertTrue("waits: data=0/0.0s" in run.end(90_000)!!)
        assertNull(run.end(90_000))
    }

    @Test
    fun missingAndAbsurdFiguresSayUnknown() {
        val bare = Wait(WaitAt.Playing, 2_000)
        assertEquals(WaitCause.Unknown, bare.cause())
        assertTrue("buffered=unknown readWait=unknown line=unknown rate=unknown" in bare.line())
        assertEquals(WaitCause.Unknown, Wait(WaitAt.Playing, -5, bufferedMs = -1, readWaitMs = -1).cause())

        val run = run()
        run.facts(mapOf("fmt.size" to "99999999999x-3", "fmt.depth" to "x", "cnt.rendered" to "", "fmt.codecs" to "http://a b/@chat"))
        val line = run.end(20_000)!!
        assertTrue("file=unknown/" in line && "/unknown/unknown/unknown parts=unknown" in line, line)
        assertTrue("rate=unknown" in line && "@" !in line && "://" !in line, line)
    }

    /** Every video buffers as it opens: that is not a slow line. */
    @Test
    fun slowOpeningThenCleanOrDroppingPlayIsNotTheLine() {
        val clean = run()
        clean.waitBegan(0, 0)
        clean.waitEnded(9_000, 8_900)
        clean.picture(9_100)
        clean.reading(90_000, 0, 0, 30_000, 0)
        assertEnd(clean, 100_000, EndOutcome.Played, EndCause.None)

        val dropping = run()
        dropping.waitBegan(0, 0)
        dropping.waitEnded(3_000, 2_900)
        dropping.picture(3_100)
        dropping.reading(60_000, 400, 0, 30_000, 0)
        assertEnd(dropping, 70_000, EndOutcome.Played, EndCause.DecoderSlow)
    }

    @Test
    fun aPressAndBackIsNothing() {
        val run = run()
        run.waitBegan(100, 0)
        run.waitEnded(1_900, 1_800)
        assertEnd(run, 2_000, EndOutcome.LeftEarly, EndCause.None)
    }

    @Test
    fun framesAndDropsNobodyCountedStayUnknown() {
        val run = run()
        run.aheadMs = 12_000
        run.failed(EndFailure.Stuck, 20_000)
        assertEnd(run, 20_000, EndOutcome.NeverStarted, EndCause.Unknown)

        val played = run()
        played.picture(1_000)
        played.reading(70_000, null, null, 30_000, 0)
        assertTrue("dropped=unknown" in played.end(80_000)!!)

        val unmeasured = run()
        unmeasured.picture(1_000)
        assertEnd(unmeasured, 80_000, EndOutcome.Played, EndCause.Unknown)

        val wait = run()
        wait.picture(1_000)
        wait.waitBegan(2_000, 100)
        assertTrue("drops=unknown" in wait.waitEnded(5_000, 2_900)!!)
    }

    @Test
    fun aCastIsNotAVideoThatDidNotStart() {
        val run = run()
        run.elsewhere = "cast"
        assertEnd(run, 600_000, EndOutcome.LeftEarly, EndCause.None)
        assertTrue("on=cast" in run.end(600_000)!!)
    }

    @Test
    fun anUnrecognisedHeadIsNotANonVideoAndTheSoundHasItsOwnCause() {
        val run = run()
        run.head = VideoRun.headWord(byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0))
        run.failed(EndFailure.NoExtractor, 1_000)
        assertEnd(run, 2_000, EndOutcome.NeverStarted, EndCause.Unknown)

        val sound = run()
        sound.failed(EndFailure.Sound, 1_000)
        assertEnd(sound, 2_000, EndOutcome.NeverStarted, EndCause.SoundError)
    }

    @Test
    fun noPieceOfAFileNameIsWritten() {
        fun line(name: String, container: String = "mkv") = run().also {
            it.ending = VideoRun.endingOf(name)
            it.container = container
            it.codec = "Paris"
        }.end(1_000)!!
        for (name in listOf("Show.S01.Paris", "Apollo.13", "Invented.2019", "a.b.kiran")) {
            val line = line(name, container = "Paris")
            assertTrue("ending=other" in line && "file=other/other/" in line, line)
            assertTrue("aris" !in line && "kiran" !in line && "2019" !in line, line)
        }
        for (name in listOf("x.mkv", "x.zip.001", "x.z01", "x.r00")) {
            assertTrue("ending=other" !in line(name), name)
        }
    }

    @Test
    fun aSeekWithNoWaitDoesNotTakeTheNextStall() {
        val run = run()
        run.picture(1_000)
        run.seeked()
        run.settled()
        run.waitBegan(5_000, 0)
        assertTrue("at=playing" in run.waitEnded(9_000, 3_800)!!)
    }

    @Test
    fun aDecoderOrFileSwitchForgetsWhatWasSaidBefore() {
        val run = run()
        run.facts(mapOf("fmt.size" to "3840x2160", "dec.name" to "c2.android.hevc.decoder", "cnt.rendered" to "0"))
        run.newDecoder()
        assertTrue("/3840x2160/unknown parts=unknown decoder=unknown unknown" in run.soFar(1_000, null)!!)
        run.newFile()
        assertTrue("file=unknown/unknown/unknown/unknown/unknown" in run.end(2_000)!!)
    }

    @Test
    fun theLineSoFarLeavesTheRunGoingAndCountsTheWaitInHand() {
        val run = run()
        run.waitBegan(0, 0)
        run.shown("playerStalledTitle", 12_000)
        val soFar = run.soFar(12_000, 11_000)!!
        assertTrue(soFar.startsWith("Video so far: outcome=never-started cause=line-waiting"), soFar)
        assertTrue(run.end(20_000)!!.startsWith("Video end:"))
        assertNull(run.soFar(21_000, null))
    }
}
