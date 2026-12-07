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
        assertEquals(150_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, emptySet(), covered))
        assertEquals(160_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, setOf(150_000L), covered))
        assertEquals(140_000L, PreviewFrames.nextBuildSlot(155_000, 600_000, setOf(150_000L, 160_000L), covered))
        // Every downloaded slot made: nothing more, never a slot whose bytes are not here.
        val all = (100_000L..300_000L step 10_000L).toSet()
        assertNull(PreviewFrames.nextBuildSlot(155_000, 600_000, all, covered))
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
}
