package com.tmplayer.player

import com.tmplayer.data.CacheShelf
import com.tmplayer.player.LowStorageWindow.Range
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Low storage mode against a model of TDLib: what was asked for, what really landed, and the free
 * space, driven by seeded random play. The player's side follows `TdByteWindow`: roll when due,
 * ask again when the read is outside what the running download will bring.
 */
class LowStorageSimulationTest {

    private val mb = 1024L * 1024
    private val floor = CacheShelf.HEADROOM_BYTES

    private class Totals {
        var requests = 0
        var deletes = 0
        var probes = 0
        var longestWait = 0
    }

    private inner class Model(val startFree: Long, val size: Long, seed: Int, val totals: Totals) {
        val random = Random(seed)
        val window = LowStorageWindow.windowBytes(startFree, floor)
        var ranges = emptyList<Range>()
        var real = emptyList<Range>()
        var others = 0L
        var from = 0L
        var until = 0L
        var position = 0L
        var waited = 0
        var deletesThisSeek = 0
        var where = ""

        val held get() = LowStorageWindow.bytes(real)
        val free get() = (startFree - others - held).coerceAtLeast(0)

        fun ready(at: Long): Long = real.firstOrNull { at >= it.start && at < it.end }?.let { it.end - at } ?: 0L

        private fun downloading(): Boolean = until > from && from + ready(from) < until

        /** The rules a request that may bring `[start, end)` has to keep. */
        private fun check(start: Long, end: Long) {
            val worst = LowStorageWindow.bytes(real + Range(start, end))
            val adds = worst - held
            assertTrue(
                "$where: ${free / mb} MB free, adds ${adds / mb}, holds ${worst / mb}",
                adds == 0L || free - adds >= floor || worst <= LowStorageWindow.MIN_WINDOW_BYTES + 2 * mb,
            )
            val budget = LowStorageWindow.keepBudget(window, held, free)
            assertTrue("$where: holds ${worst / mb}, budget ${budget / mb}", worst <= maxOf(budget, held) + 2 * mb)
            assertTrue("$where: holds ${worst / mb}", worst <= LowStorageWindow.MAX_KEEP_BYTES + 2 * mb)
        }

        fun ask(offset: Long, roll: Boolean = false) {
            val disk = LowStorageWindow.Disk(held, free, ready(offset))
            val request = LowStorageWindow.planKeeping(ranges, offset, size, window, roll, disk = disk)
            totals.requests++
            assertTrue("$where: asked ${request.limit}", request.limit in 1..window)
            if (request.deleteFirst) {
                assertTrue("$where: deleted with ${ready(offset) / mb} MB there", ready(offset) < 8 * mb)
                assertTrue("$where: second delete for one seek", ++deletesThisSeek <= 1)
                totals.deletes++
                val fresh = minOf(window, size - offset) - ready(offset)
                assertTrue("$where: deleted with room to spare", held == 0L || held + fresh > LowStorageWindow.keepBudget(window, held, free) || free - fresh < floor)
                real = emptyList()
            }
            ranges = request.ranges
            from = offset
            until = minOf(size, offset + request.limit)
            check(from, until)
        }

        fun land(bytes: Long) {
            if (!downloading()) return
            val at = from + ready(from)
            real = LowStorageWindow.merge(real + Range(at, minOf(until, at + bytes)))
        }

        fun seek(to: Long) {
            position = to.coerceIn(0, size - mb)
            waited = 0
            deletesThisSeek = 0
            if (ready(position) == 0L || ranges.none { position >= it.start && position < it.end }) ask(position)
        }

        /** One read of up to [bytes], with [speed] bytes landing first. */
        fun play(bytes: Long, speed: Long) {
            if (position >= size - mb) return seek(random.nextLong(size))
            if (LowStorageWindow.shouldRoll(position, ranges, size)) ask(LowStorageWindow.rollStart(position), roll = true)
            if (ready(position) == 0L &&
                (position < from || position >= until || DownloadWindow.needsRestart(position, from, ready(from), downloading(), false))
            ) {
                ask(position)
            }
            land(speed)
            val got = minOf(bytes, ready(position))
            if (got == 0L) {
                if (speed > 0) totals.longestWait = maxOf(totals.longestWait, ++waited)
                assertTrue("$where: no byte at ${position / mb} MB after $waited steps", waited <= 8)
            } else {
                position += got
                waited = 0
                deletesThisSeek = 0
            }
        }

        /** A read of the index at the end: a fetch of its own, then the stream goes back. */
        fun probe() {
            val start = size - mb
            val disk = LowStorageWindow.Disk(held, free, ready(start))
            if (!LowStorageWindow.probeFits(ranges, start, size, size, window, disk = disk)) return
            totals.probes++
            check(start, size)
            real = LowStorageWindow.merge(real + Range(start, size))
            ranges = LowStorageWindow.merge(ranges + Range(start, size))
            val back = LowStorageWindow.Disk(held, free, ready(position))
            if (!LowStorageWindow.planKeeping(ranges, position, size, window, disk = back).deleteFirst) ask(position)
        }

        fun step(number: Int) {
            where = "free ${startFree / mb} MB, file ${size / mb} MB, step $number"
            val line = when (random.nextInt(10)) {
                0 -> 0L
                1, 2 -> mb
                else -> random.nextLong(2 * mb, 24 * mb)
            }
            when (random.nextInt(100)) {
                in 0..3 -> seek(position - random.nextLong(mb, 300 * mb))
                in 4..6 -> seek(position + random.nextLong(mb, 300 * mb))
                in 7..8 -> seek(random.nextLong(size))
                in 9..10 -> probe()
                11 -> others = (others + random.nextLong(-200 * mb, 200 * mb)).coerceIn(0, (startFree - held).coerceAtLeast(0))
                // Asked again over a download already running: a nudge or a put-back.
                12 -> ask(position)
                else -> play(random.nextLong(mb, 16 * mb), line)
            }
        }
    }

    @Test
    fun `random play keeps the disk, the held bytes and the next bytes`() {
        val totals = Totals()
        for (free in listOf(300 * mb, 500 * mb, 1_200 * mb, 2_048 * mb, 3_072 * mb, 50 * 1024 * mb)) {
            for (size in listOf(700 * mb, 12 * 1024 * mb)) {
                for (seed in 0 until 4) {
                    val model = Model(free, size, seed, totals)
                    model.seek(0)
                    for (step in 0 until 3_000) model.step(step)
                }
            }
        }
        println("simulation: 144000 steps, ${totals.requests} requests, ${totals.deletes} deletes, ${totals.probes} probes, longest wait ${totals.longestWait}")
        assertTrue(totals.deletes > 0 && totals.probes > 0)
    }
}
