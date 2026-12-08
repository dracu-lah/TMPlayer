package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The seek bar card's rules (TP1, 2026-12-08): only real frames, the nearest one dimmed where none
 * is of the moment, the time alone with none; which devices decode; our own storyboard's slots.
 */
class PreviewFramesTest {

    @Test
    fun `a frame whose step holds the moment is the moment's, any other is only the nearest`() {
        val held = listOf(0L, 10_000L, 60_000L)
        assertEquals(PreviewFrames.Held(10_000, exact = true), PreviewFrames.pick(19_999, held))
        assertEquals(PreviewFrames.Held(10_000, exact = true), PreviewFrames.pick(10_000, held))
        // 30 s: 10 s from the step of 10 000 (which ends at 19 999), 30 s from 60 000.
        assertEquals(PreviewFrames.Held(10_000, exact = false), PreviewFrames.pick(30_000, held))
        assertEquals(PreviewFrames.Held(60_000, exact = false), PreviewFrames.pick(55_000, held))
        // Far past every frame: still the nearest one there is, never nothing.
        assertEquals(PreviewFrames.Held(60_000, exact = false), PreviewFrames.pick(7_000_000, held))
    }

    @Test
    fun `of two frames as near, the earlier one`() {
        // 25 000 is 5 001 past the step of 10 000 (ending 19 999) and 5 000 before 30 000.
        assertEquals(30_000L, PreviewFrames.pick(25_000, listOf(10_000L, 30_000L))!!.atMs)
        assertEquals(10_000L, PreviewFrames.pick(24_999, listOf(30_000L, 10_000L))!!.atMs)
        // 5 001 either way.
        assertEquals(10_000L, PreviewFrames.pick(25_000, listOf(30_001L, 10_000L))!!.atMs)
    }

    @Test
    fun `no frame held is the time alone, never a poster`() {
        assertNull(PreviewFrames.pick(5_000, emptyList()))
        assertNull(PreviewFrames.pick(5_000, listOf(-1L, -10_000L)))
        // There is no face for a poster: a source with nothing real gives the time alone.
        assertEquals(PreviewFace.TimeOnly, PreviewFrames.face(null))
        assertEquals(PreviewFace.Exact, PreviewFrames.face(PreviewFrames.Held(0, exact = true)))
        assertEquals(PreviewFace.Nearest, PreviewFrames.face(PreviewFrames.Held(0, exact = false)))
        assertEquals(setOf("Exact", "Nearest", "TimeOnly"), PreviewFace.entries.map { it.name }.toSet())
    }

    @Test
    fun `a frame of the moment beats a nearer stand in, and the closer of two stand ins wins`() {
        val exact = PreviewFrames.Held(20_000, exact = true)
        val near = PreviewFrames.Held(29_000, exact = false)
        val far = PreviewFrames.Held(90_000, exact = false)
        assertEquals(exact, PreviewFrames.better(29_500, near, exact))
        assertEquals(exact, PreviewFrames.better(29_500, exact, near))
        assertEquals(near, PreviewFrames.better(30_000, far, near))
        assertEquals(near, PreviewFrames.better(30_000, near, far))
        assertEquals(near, PreviewFrames.better(30_000, null, near))
        assertNull(PreviewFrames.better(30_000, null, null))
    }

    @Test
    fun `the very start and the very end look up a moment inside the video`() {
        assertEquals(0L, PreviewFrames.clamp(-500, 600_000))
        assertEquals(0L, PreviewFrames.clamp(0, 600_000))
        assertEquals(599_999L, PreviewFrames.clamp(600_000, 600_000))
        assertEquals(599_999L, PreviewFrames.clamp(Long.MAX_VALUE, 600_000))
        // The last slot of our own storyboard holds the end.
        assertEquals(PreviewFrames.Held(590_000, exact = true), PreviewFrames.pick(PreviewFrames.clamp(600_000, 600_000), listOf(0L, 590_000L)))
        assertEquals(PreviewFrames.Held(0, exact = true), PreviewFrames.pick(PreviewFrames.clamp(0, 600_000), listOf(0L, 590_000L)))
    }

    @Test
    fun `a live stream of no known length`() {
        assertEquals(42_000L, PreviewFrames.clamp(42_000, 0))
        assertEquals(0L, PreviewFrames.clamp(-1, -1))
        // Frames already in memory are still picked from, nearest first.
        assertEquals(PreviewFrames.Held(40_000, exact = true), PreviewFrames.pick(42_000, listOf(40_000L)))
        // Nothing of our own is built for it.
        assertFalse(PreviewFrames.buildsOwn(on = true, tv = false, memoryAllows = true, durationMs = 0))
        assertFalse(PreviewFrames.buildsOwn(on = true, tv = false, memoryAllows = true, durationMs = -1))
        assertNull(PreviewFrames.nextBuildSlot(42_000, 0, emptySet()) { true })
    }

    @Test
    fun `a television never decodes, a short memory never decodes, the storyboard goes wherever the switch is on`() {
        val bigTv = Trickplay.memoryAllows(4L * 1024 * 1024 * 1024, lowRamDevice = false)
        assertFalse(PreviewFrames.decodes(on = true, tv = true, memoryAllows = bigTv))
        assertFalse(PreviewFrames.buildsOwn(on = true, tv = true, memoryAllows = true, durationMs = 600_000))
        val stick = Trickplay.memoryAllows(1_000_000_000L, lowRamDevice = false)
        assertFalse(stick)
        assertFalse(PreviewFrames.decodes(on = true, tv = false, memoryAllows = stick))
        assertFalse(PreviewFrames.decodes(on = true, tv = false, memoryAllows = Trickplay.memoryAllows(8L shl 30, lowRamDevice = true)))
        assertTrue(PreviewFrames.decodes(on = true, tv = false, memoryAllows = true))
        assertFalse(PreviewFrames.decodes(on = false, tv = false, memoryAllows = true))
        assertTrue(PreviewFrames.usesStoryboard(on = true))
        assertFalse(PreviewFrames.usesStoryboard(on = false))
    }

    @Test
    fun `our own storyboard fills the playing slot first, then outward, only where the bytes are here`() {
        val downloaded = 100_000L..300_000L
        val covered: (Long) -> Boolean = { it in downloaded }
        assertEquals(150_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, emptySet(), covered = covered))
        assertEquals(160_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, setOf(150_000L), covered = covered))
        assertEquals(140_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, setOf(150_000L, 160_000L), covered = covered))
        // Every downloaded slot made: nothing more, never a slot whose bytes are not here.
        val all = (100_000L..300_000L step 10_000L).toSet()
        assertNull(PreviewFrames.nextBuildSlot(155_000, 600_000, all, covered = covered))
        // One frame about every ten seconds.
        assertEquals(21, all.size)
    }

    @Test
    fun `building at the very start and the very end stays inside the video`() {
        assertEquals(0L, PreviewFrames.nextBuildSlot(0, 600_000, emptySet()) { true })
        assertEquals(590_000L, PreviewFrames.nextBuildSlot(600_000, 600_000, emptySet()) { true })
        assertEquals(590_000L, PreviewFrames.nextBuildSlot(Long.MAX_VALUE, 600_000, emptySet()) { true })
        assertEquals(0L, PreviewFrames.nextBuildSlot(-5_000, 600_000, emptySet()) { true })
        val asked = mutableListOf<Long>()
        PreviewFrames.nextBuildSlot(300_000, 600_000, emptySet()) { asked += it; false }
        assertTrue(asked.all { it in 0..599_999 })
        assertEquals(60, asked.size)
    }

    // ---- security review (TP1): garbage lengths and span lists, protected videos --------------

    @Test
    fun `a garbage length builds nothing and a long one walks only sixty slots either way, fast`() {
        for (bad in listOf(0L, -1L, -600_000L, Long.MIN_VALUE, Long.MAX_VALUE, 10L * 24 * 60 * 60 * 1000, 999L)) {
            var asked = 0
            assertNull("length $bad", PreviewFrames.nextBuildSlot(300_000, bad, emptySet()) { asked++; true })
            assertEquals("length $bad asks nothing", 0, asked)
            assertFalse(PreviewFrames.buildsOwn(on = true, tv = false, memoryAllows = true, durationMs = bad))
        }
        // Twenty hours, nothing here: at most 121 slots looked at, around the playing one.
        val asked = mutableListOf<Long>()
        val started = System.nanoTime()
        assertNull(PreviewFrames.nextBuildSlot(36_000_000, 20L * 60 * 60 * 1000, emptySet()) { asked += it; false })
        assertTrue("asked ${asked.size}", asked.size <= 121)
        assertTrue(asked.all { kotlin.math.abs(it - 36_000_000) <= 600_000 })
        assertTrue((System.nanoTime() - started) / 1_000_000 < 500)
        assertTrue(PreviewFrames.buildableLength(1_000))
        assertTrue(PreviewFrames.buildableLength(24L * 60 * 60 * 1000))
    }

    @Test
    fun `a hundred thousand downloaded runs are merged once and walked in a small time budget`() {
        val duration = 7_200_000L
        val size = 4_000_000_000L
        // Every other 20 kB of a 4 GB file, as a hostile or broken list of updates could say.
        val runs = (0 until 100_000).map { Trickplay.Span(it * 40_000L, it * 40_000L + 20_000L) } + Trickplay.Span(0, Trickplay.HEAD_BYTES)
        val started = System.nanoTime()
        val merged = Trickplay.merge(runs)
        val slot = PreviewFrames.nextBuildSlot(3_600_000, duration, emptySet()) { Trickplay.coveredIn(it, duration, size, merged) }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertNull(slot)
        assertTrue("took $tookMs ms", tookMs < 2_000)
    }

    @Test
    fun `only a video Telegram says may be saved keeps frames on the disk`() {
        assertTrue(PreviewFrames.mayKeepOnDisk(true))
        assertFalse("protected", PreviewFrames.mayKeepOnDisk(false))
        assertFalse("not checked yet", PreviewFrames.mayKeepOnDisk(null))
    }

    // ---- owner 2026-12-08: the nearest real frame, whenever there is one ----------------------

    @Test
    fun `the nearest pick over an empty ring, one frame and many`() {
        // Empty: no frame, the time alone (the one case the card may show only the time).
        assertNull(PreviewFrames.pick(40_000, emptyList()))
        assertEquals(PreviewFace.TimeOnly, PreviewFrames.face(PreviewFrames.pick(40_000, emptyList())))
        // One frame, however far: it is the nearest, dimmed, wherever the finger is.
        for (at in listOf(0L, 9_999L, 10_000L, 40_000L, 5_000_000L)) {
            val one = PreviewFrames.pick(at, listOf(0L))
            assertEquals("at $at", 0L, one?.atMs)
            assertEquals("at $at", if (at < 10_000) PreviewFace.Exact else PreviewFace.Nearest, PreviewFrames.face(one))
        }
        // Many: the closest wins, an earlier one on a tie, a frame of the moment over all.
        val many = listOf(0L, 10_000L, 20_000L, 120_000L, 500_000L)
        assertEquals(PreviewFrames.Held(120_000, exact = false), PreviewFrames.pick(100_000, many))
        assertEquals(PreviewFrames.Held(20_000, exact = false), PreviewFrames.pick(60_000, many))
        assertEquals(PreviewFrames.Held(500_000, exact = true), PreviewFrames.pick(505_000, many))
        // A garbage entry in the held set never wins.
        assertEquals(PreviewFrames.Held(10_000, exact = true), PreviewFrames.pick(12_000, listOf(-5L, 10_000L)))
        assertNull(PreviewFrames.pick(12_000, listOf(-5L, -1L)))
    }

    @Test
    fun `the card has three states and no other`() {
        assertEquals(PreviewFace.Exact, PreviewFrames.face(PreviewFrames.Held(0, exact = true)))
        assertEquals(PreviewFace.Nearest, PreviewFrames.face(PreviewFrames.Held(0, exact = false)))
        assertEquals(PreviewFace.TimeOnly, PreviewFrames.face(null))
        // A storyboard with nothing and our own frame: the own one is shown (nearest), not the time alone.
        val own = PreviewFrames.Held(0, exact = false)
        assertEquals(own, PreviewFrames.better(50_000, null, own))
        assertEquals(own, PreviewFrames.better(50_000, own, null))
    }

    @Test
    fun `a whole file on this device is walked from end to end, a streamed one only ten minutes either way`() {
        val duration = 7_200_000L
        // Nothing near the playing slot is missing: the walk reaches the far end of a whole file.
        val have = (0L..duration step 10_000L).filter { it in (3_000_000L..4_200_000L) }.toSet()
        assertNull(PreviewFrames.nextBuildSlot(3_600_000, duration, have, covered = { true }))
        assertEquals(4_210_000L, PreviewFrames.nextBuildSlot(3_600_000, duration, have, covered = { true }, whole = true))
        // The far slots are asked in a bounded time and never outside the video.
        val asked = mutableListOf<Long>()
        assertNull(PreviewFrames.nextBuildSlot(0, duration, (0L until duration step 10_000L).toSet(), covered = { asked += it; true }, whole = true))
        assertTrue(asked.isEmpty())
        assertEquals(0L, PreviewFrames.nextBuildSlot(0, duration, emptySet(), covered = { true }, whole = true))
        assertEquals(7_190_000L, PreviewFrames.nextBuildSlot(Long.MAX_VALUE, duration, emptySet(), covered = { true }, whole = true))
        // A garbage length is still refused for a whole file.
        assertNull(PreviewFrames.nextBuildSlot(0, Long.MAX_VALUE, emptySet(), covered = { true }, whole = true))
    }

    @Test
    fun `the first frame is made at once, then every three seconds, a seek lands a frame fast`() {
        val clock = PreviewBuildClock()
        // The first frame rendered: due right away.
        assertTrue(clock.due(0))
        // A look that made nothing (bytes not here, a file that would not open yet) is repeated every second.
        clock.tried(0, made = false)
        assertFalse(clock.due(500))
        assertTrue(clock.due(PreviewFrames.EARLY_EVERY_MS))
        clock.tried(1_000, made = true)
        // Frame made: about every three seconds from then.
        assertFalse(clock.due(3_999))
        assertTrue(clock.due(4_000))
        clock.tried(4_000, made = true)
        // A seek lands: due at once, and until a frame of the place is made.
        clock.seeked(5_000)
        assertTrue(clock.due(5_001))
        clock.tried(5_001, made = false)
        assertTrue(clock.due(5_100))
        clock.tried(5_100, made = true)
        assertFalse(clock.due(5_200))
        // A seek whose bytes never arrive stops asking after the window.
        clock.seeked(10_000)
        clock.tried(10_000, made = false)
        assertTrue(clock.due(10_100))
        clock.tried(10_000 + PreviewFrames.SEEK_WINDOW_MS + 1, made = false)
        assertFalse(clock.due(10_000 + PreviewFrames.SEEK_WINDOW_MS + 2))
    }

    @Test
    fun `the first look after the first video frame renders is due even when an earlier one failed`() {
        val clock = PreviewBuildClock()
        clock.tried(0, made = false)
        assertFalse(clock.due(10))
        clock.rendered()
        assertTrue(clock.due(10))
        assertFalse(clock.hasAny)
        clock.noteMade()
        assertTrue(clock.hasAny)
    }

    @Test
    fun `a frame is made at the video's shape inside 320 by 180, never larger than the video`() {
        assertEquals(320 to 180, PreviewFrames.frameSize(1920, 1080))
        assertEquals(180 to 180, PreviewFrames.frameSize(1080, 1080))
        assertEquals(180, PreviewFrames.frameSize(1080, 1944)!!.second)
        assertTrue(PreviewFrames.frameSize(1080, 1944)!!.first in 99..100)
        assertEquals(160 to 90, PreviewFrames.frameSize(160, 90))
        assertNull(PreviewFrames.frameSize(0, 1080))
        assertNull(PreviewFrames.frameSize(1920, -1))
        val (w, h) = PreviewFrames.frameSize(1, 100_000)!!
        assertTrue(w >= 1 && h in 1..180)
    }
}
