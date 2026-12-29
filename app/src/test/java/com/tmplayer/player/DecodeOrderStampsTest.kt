package com.tmplayer.player

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stamp lists are what `ffprobe` shows for an AVI with B-frames (testsrc2, `-bf 2`): the file
 * stamps by place, and the decoder puts the pictures out in display order.
 */
class DecodeOrderStampsTest {

    private val frame = 40_000L

    /** Stamps as the decoder repeats them, in pictures: display order of a two B-frame stream. */
    private val reordered = listOf(0, 2, 3, 1, 5, 6, 4, 8, 9, 7)

    /** Feeds [out] through, everything up to [depth] pictures ahead of the output queued first. */
    private fun DecodeOrderStamps.play(out: List<Long>, depth: Int = 8, queue: List<Long> = out.sorted()): List<Long> {
        var queued = 0
        return out.mapIndexed { i, us ->
            while (queued < queue.size && queued <= i + depth) queued(queue[queued++])
            output(us)
        }
    }

    private fun stamps(pictures: List<Int>) = pictures.map { 1_000_000_000L + it * frame }

    @Test
    fun `decode order stamps come out rising, and in step after the first`() {
        val stamps = DecodeOrderStamps()
        val result = stamps.play(stamps(reordered))
        assertEquals(result.sorted(), result)
        assertEquals(result.size, result.toSet().size)
        assertEquals(stamps((4..9).toList()), result.drop(4))
        assertTrue(stamps.sorting)
    }

    @Test
    fun `a correct video is not touched`() {
        val stamps = DecodeOrderStamps()
        val correct = stamps((0 until 500).toList())
        assertEquals(correct, stamps.play(correct))
        assertFalse(stamps.sorting)
    }

    @Test
    fun `a seek starts over, and a correct part after it is left as it is`() {
        val stamps = DecodeOrderStamps()
        stamps.play(stamps(reordered))
        stamps.clear()
        assertFalse(stamps.sorting)
        val later = stamps((2000..2020).toList())
        assertEquals(later, stamps.play(later))
        stamps.clear()
        val back = stamps(reordered)
        val result = stamps.play(back)
        assertEquals(result.sorted(), result)
        assertEquals(back.sorted().drop(4), result.drop(4))
    }

    @Test
    fun `a picture the decoder swallows costs a second, not the rest of the video`() {
        val stamps = DecodeOrderStamps()
        val all = stamps((0 until 40).flatMap { g -> listOf(3, 1, 2).map { g * 3 + it - 1 } })
        val lost = all[20]
        val out = all.filter { it != lost }
        val result = stamps.play(out, queue = all.sorted())
        assertEquals(result.sorted(), result)
        assertEquals(out.sorted().takeLast(30), result.takeLast(30))
    }

    @Test
    fun `a lost picture in a correct video changes nothing`() {
        val stamps = DecodeOrderStamps()
        val all = stamps((0 until 200).toList())
        val out = all.filterIndexed { i, _ -> i != 10 }
        assertEquals(out, stamps.play(out, queue = all))
        assertFalse(stamps.sorting)
    }

    @Test
    fun `a jump back in the stream itself is passed on`() {
        val stamps = DecodeOrderStamps()
        val jump = stamps((500..520).toList()) + stamps((0..20).toList())
        assertEquals(jump, stamps.play(jump, depth = 0, queue = jump))
        assertFalse(stamps.sorting)
    }

    @Test
    fun `random orders within the window never throw and never run backward`() {
        val random = Random(7)
        repeat(1_000) {
            val order = stamps((0..20).toList().shuffled(random))
            val result = DecodeOrderStamps().play(order, depth = random.nextInt(0, 30))
            val from = order.indices.drop(1).firstOrNull { order[it] < order[it - 1] } ?: return@repeat
            assertEquals(result.drop(from - 1).sorted(), result.drop(from - 1))
        }
    }

    @Test
    fun `garbage stamps never throw`() {
        val random = Random(11)
        val odd = listOf(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE, Long.MAX_VALUE / 2)
        val stamps = DecodeOrderStamps()
        repeat(20_000) {
            val us = if (it % 3 == 0) odd.random(random) else random.nextLong()
            val near = random.nextLong(0, 3_000_000)
            stamps.queued(if (it % 2 == 0) us else near)
            stamps.queued(near)
            stamps.output(if (it % 5 == 0) us else near)
            if (it % 997 == 0) stamps.clear()
        }
    }
}
