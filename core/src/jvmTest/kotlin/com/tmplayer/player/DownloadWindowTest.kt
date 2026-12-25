package com.tmplayer.player

import com.tmplayer.data.CacheShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The seek matrix in docs/ARCHITECTURE.md ("Seeking"), expressed against the arithmetic that decides whether a
 * read can be served or the download has to be moved.
 */
class DownloadWindowTest {

    private val size = 1_000_000L

    @Test
    fun `reads inside the downloaded window return what is left of it`() {
        val available = DownloadWindow.availableAt(
            position = 500,
            size = size,
            downloadOffset = 0,
            downloadedPrefixSize = 2_000,
            completed = false,
        )
        assertEquals(1_500, available)
    }

    @Test
    fun `a byte before the window is not readable`() {
        val available = DownloadWindow.availableAt(
            position = 100,
            size = size,
            downloadOffset = 5_000,
            downloadedPrefixSize = 2_000,
            completed = false,
        )
        assertEquals(0, available)
    }

    @Test
    fun `a byte past the window is not readable`() {
        val available = DownloadWindow.availableAt(
            position = 9_000,
            size = size,
            downloadOffset = 0,
            downloadedPrefixSize = 8_000,
            completed = false,
        )
        assertEquals(0, available)
    }

    @Test
    fun `the byte exactly at the window edge is not readable yet`() {
        val available = DownloadWindow.availableAt(
            position = 8_000,
            size = size,
            downloadOffset = 0,
            downloadedPrefixSize = 8_000,
            completed = false,
        )
        assertEquals(0, available)
    }

    @Test
    fun `a fully downloaded file reads to the end from anywhere`() {
        val available = DownloadWindow.availableAt(
            position = 999_000,
            size = size,
            downloadOffset = 0,
            downloadedPrefixSize = 0,
            completed = true,
        )
        assertEquals(1_000, available)
    }

    @Test
    fun `reading past the end of a finished file yields nothing rather than a negative count`() {
        val available = DownloadWindow.availableAt(
            position = size + 10,
            size = size,
            downloadOffset = 0,
            downloadedPrefixSize = 0,
            completed = true,
        )
        assertEquals(0, available)
    }

    // --- Seek case 1: backwards into an area TDLib has moved past ---
    @Test
    fun `seeking backwards restarts the download`() {
        assertTrue(
            DownloadWindow.needsRestart(
                position = 1_000,
                downloadOffset = 500_000,
                downloadedPrefixSize = 10_000,
                active = true,
                completed = false,
            ),
        )
    }

    // --- Seek case 2: a long jump forward the running download will never reach in time ---
    @Test
    fun `seeking far forward restarts the download`() {
        assertTrue(
            DownloadWindow.needsRestart(
                position = 500_000_000,
                downloadOffset = 0,
                downloadedPrefixSize = 1_000,
                active = true,
                completed = false,
            ),
        )
    }

    // --- Seek case 3: a small nudge forward is cheaper to wait out than to restart ---
    @Test
    fun `seeking just ahead of the buffer lets the running download catch up`() {
        assertFalse(
            DownloadWindow.needsRestart(
                position = 1_000_000 + 1_000,
                downloadOffset = 0,
                downloadedPrefixSize = 1_000_000,
                active = true,
                completed = false,
            ),
        )
    }

    // --- Seek case 4: normal sequential playback inside the window ---
    @Test
    fun `reading inside the window never restarts`() {
        assertFalse(
            DownloadWindow.needsRestart(
                position = 400_000,
                downloadOffset = 0,
                downloadedPrefixSize = 500_000,
                active = true,
                completed = false,
            ),
        )
    }

    // --- Seek case 5: TDLib gave up while we sat at the edge of the window ---
    @Test
    fun `a stalled download at the buffer edge is restarted`() {
        assertTrue(
            DownloadWindow.needsRestart(
                position = 500_000,
                downloadOffset = 0,
                downloadedPrefixSize = 500_000,
                active = false,
                completed = false,
            ),
        )
    }

    // --- Seek case 6: everything is already on disk, so any position is fine ---
    @Test
    fun `a completed file never restarts`() {
        assertFalse(
            DownloadWindow.needsRestart(
                position = 0,
                downloadOffset = 900_000,
                downloadedPrefixSize = 0,
                active = false,
                completed = true,
            ),
        )
    }

    /**
     * The sequence that took playback down on a real film: seek forward, watch, seek back.
     *
     * TDLib had moved its window to the forward position, so the far end of that window was a
     * long way past the byte the player now wanted. Judging the read on that end alone said
     * "half a megabyte available" for bytes that had been freed, and the partial file keeps its
     * length, so the read succeeded and returned a hole. The extractor died on the zeroes.
     * Only the near end of the window rules that out.
     */
    @Test
    fun `a byte behind a window that has moved forward is not readable`() {
        val available = DownloadWindow.availableAt(
            position = 120_000,
            size = size,
            downloadOffset = 600_000,
            downloadedPrefixSize = 500_000,
            completed = false,
        )
        assertEquals(0, available)
    }

    @Test
    fun `a negative position reads nothing`() {
        assertEquals(
            0,
            DownloadWindow.availableAt(
                position = -1,
                size = size,
                downloadOffset = 0,
                downloadedPrefixSize = 5_000,
                completed = false,
            ),
        )
    }

    // --- Low storage mode: the rolling window, the same seek matrix with a budget on disk ---

    private val mb = 1024L * 1024
    private val film = 4_000L * 1024 * 1024
    private val w = LowStorageWindow.WINDOW_BYTES
    private fun r(start: Long, end: Long) = LowStorageWindow.Range(start, end)

    @Test
    fun `the first request asks for one window, not the whole film`() {
        val request = LowStorageWindow.plan(emptyList(), 0, film, w)
        assertEquals(w, request.limit)
        assertFalse(request.deleteFirst)
        assertEquals(listOf(r(0, w)), request.ranges)
    }

    @Test
    fun `a window that reaches the end of the film asks for the rest, and no more`() {
        val request = LowStorageWindow.plan(emptyList(), film - 50 * mb, film, w)
        // Never 0: TDLib reads that as no limit and, past the end, fetches the film from the start.
        assertEquals(50 * mb, request.limit)
        assertEquals(listOf(r(film - 50 * mb, film)), request.ranges)
    }

    @Test
    fun `reading in the middle of the window does not roll`() {
        assertFalse(LowStorageWindow.shouldRoll(100 * mb, listOf(r(0, w)), film))
    }

    @Test
    fun `reading near the end of the window rolls`() {
        assertTrue(LowStorageWindow.shouldRoll(w - 1 * mb, listOf(r(0, w)), film))
        assertTrue(LowStorageWindow.shouldRoll(w - LowStorageWindow.ROLL_MARGIN_BYTES, listOf(r(0, w)), film))
        assertFalse(LowStorageWindow.shouldRoll(w - LowStorageWindow.ROLL_MARGIN_BYTES - 1, listOf(r(0, w)), film))
    }

    @Test
    fun `the last window of the film never rolls`() {
        assertFalse(LowStorageWindow.shouldRoll(film - 1, listOf(r(film - w, film)), film))
    }

    @Test
    fun `a read outside every range is a seek, which the seek path restarts`() {
        assertFalse(LowStorageWindow.shouldRoll(900 * mb, listOf(r(0, w)), film))
    }

    @Test
    fun `a roll deletes the file and restarts a little behind the read position`() {
        val position = w - 3 * mb
        val from = LowStorageWindow.rollStart(position)
        assertTrue(from <= position - LowStorageWindow.BACK_BYTES)
        assertTrue(position - from < LowStorageWindow.BACK_BYTES + LowStorageWindow.ALIGN_BYTES)
        assertEquals(0, from % LowStorageWindow.ALIGN_BYTES)
        val request = LowStorageWindow.plan(listOf(r(0, w)), from, film, w, roll = true)
        assertTrue(request.deleteFirst)
        assertEquals(listOf(r(from, from + w)), request.ranges)
        assertTrue(LowStorageWindow.bytes(request.ranges) <= w)
    }

    @Test
    fun `after a roll the read position is within the wait that does not restart`() {
        // The roll lands behind the read position; a restart there would undo it.
        val position = 777 * mb + 12_345
        val from = LowStorageWindow.rollStart(position)
        assertFalse(
            DownloadWindow.needsRestart(
                position = position,
                downloadOffset = from,
                downloadedPrefixSize = 0,
                active = true,
                completed = false,
            ),
        )
    }

    @Test
    fun `a roll at the start of the file does not go below zero`() {
        assertEquals(0, LowStorageWindow.rollStart(1 * mb))
    }

    @Test
    fun `a far seek forward deletes first`() {
        val request = LowStorageWindow.plan(listOf(r(0, w)), 2_000 * mb, film, w)
        assertTrue(request.deleteFirst)
        assertEquals(listOf(r(2_000 * mb, 2_000 * mb + w)), request.ranges)
    }

    @Test
    fun `seeking back past the window deletes and fetches again`() {
        val request = LowStorageWindow.plan(listOf(r(1_000 * mb, 1_000 * mb + w)), 10 * mb, film, w)
        assertTrue(request.deleteFirst)
        assertEquals(listOf(r(10 * mb, 10 * mb + w)), request.ranges)
    }

    @Test
    fun `a short seek back keeps what is on disk when it stays inside the budget`() {
        // Ten megabytes back from a window that started at 300 MB: the two overlap, so the disk
        // holds one window and a little, inside the slack.
        val request = LowStorageWindow.plan(listOf(r(300 * mb, 300 * mb + w)), 290 * mb, film, w)
        assertFalse(request.deleteFirst)
        assertEquals(listOf(r(290 * mb, 300 * mb + w)), request.ranges)
    }

    @Test
    fun `the Matroska index at the far end fits in the slack beside the first window`() {
        val tail = film - 3 * mb
        val request = LowStorageWindow.plan(listOf(r(0, w)), tail, film, w)
        assertFalse(request.deleteFirst)
        assertEquals(3 * mb, request.limit)
        assertEquals(w + 3 * mb, LowStorageWindow.bytes(request.ranges))
    }

    @Test
    fun `a whole film played through never holds more than a window and its slack`() {
        var ranges = LowStorageWindow.plan(emptyList(), 0, film, w).ranges
        var rolls = 0
        var position = 0L
        while (position < film) {
            if (LowStorageWindow.shouldRoll(position, ranges, film)) {
                val request = LowStorageWindow.plan(ranges, LowStorageWindow.rollStart(position), film, w, roll = true)
                assertTrue(request.deleteFirst)
                ranges = request.ranges
                rolls++
            }
            assertTrue(LowStorageWindow.bytes(ranges) <= w + LowStorageWindow.SLACK_BYTES)
            position += 512 * 1024
        }
        // Each roll moves on by the window less its margin and the back buffer.
        assertTrue(rolls in 19..22)
    }

    @Test
    fun `a seek back inside what is on disk keeps it, after the index at the far end was read`() {
        // Seen on the TV emulator with an MP4 whose index sits at the end: the head window and the
        // index are on disk, and a seek to 135 MB, inside the head, used to delete them both and
        // fetch the same bytes again.
        val held = listOf(r(0, w), r(film - 10 * mb, film))
        val request = LowStorageWindow.plan(held, 135 * mb, film, w)
        assertFalse(request.deleteFirst)
        // Grown only as far as the budget allows, and the reading position stays readable.
        assertTrue(LowStorageWindow.bytes(request.ranges) <= w + LowStorageWindow.SLACK_BYTES)
        assertEquals(w + LowStorageWindow.SLACK_BYTES - 10 * mb, request.limit + 135 * mb)
        // And once reading nears that end, the window rolls on in the ordinary way.
        assertTrue(LowStorageWindow.shouldRoll(135 * mb + request.limit - 1 * mb, request.ranges, film))
    }

    @Test
    fun `a seek inside what is on disk with no room left to grow still deletes`() {
        // Right at the end of a full window there is nothing to read before a roll would be due.
        val held = listOf(r(0, w + LowStorageWindow.SLACK_BYTES))
        val request = LowStorageWindow.plan(held, w + LowStorageWindow.SLACK_BYTES - 2 * mb, film, w)
        assertTrue(request.deleteFirst)
    }

    @Test
    fun `the window shrinks on a nearly full disk but never below the minimum`() {
        val headroom = 400 * mb
        assertEquals(w, LowStorageWindow.windowBytes(5_000 * mb, headroom))
        assertEquals(98 * mb, LowStorageWindow.windowBytes(500 * mb, headroom))
        assertEquals(LowStorageWindow.MIN_WINDOW_BYTES, LowStorageWindow.windowBytes(100 * mb, headroom))
    }

    @Test
    fun `the room a stream needs is the window and its back buffer, or the rest when that is less`() {
        assertEquals(w + LowStorageWindow.BACK_BYTES, LowStorageWindow.roomNeeded(film, w))
        assertEquals(30 * mb, LowStorageWindow.roomNeeded(30 * mb, w))
    }

    // --- Low storage mode: bytes TDLib already has on the disk ---


    @Test
    fun `a head on the disk at the start is read and the window carries on from its end`() {
        val answer = LowStorageWindow.onDisk(emptyList(), 0, 1 * mb, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.ReadAndFollow, answer.use)
        assertEquals(listOf(r(0, 1 * mb)), answer.ranges)
        // The request from its end that follows fits, and the stretch joins it: no roll at once.
        val follow = LowStorageWindow.plan(answer.ranges, 1 * mb, film, w)
        assertFalse(follow.deleteFirst)
        assertFalse(LowStorageWindow.shouldRoll(0, follow.ranges, film))
        assertTrue(LowStorageWindow.bytes(follow.ranges) <= w + LowStorageWindow.SLACK_BYTES)
    }

    @Test
    fun `an index at the end of the file on the disk is read without moving the download`() {
        val held = listOf(r(0, w))
        val answer = LowStorageWindow.onDisk(held, film - 300 * 1024, 300 * 1024, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.Read, answer.use)
        // Counted against the budget, and never a reason to roll.
        assertEquals(w + 300 * 1024, LowStorageWindow.bytes(answer.ranges))
        assertFalse(LowStorageWindow.shouldRoll(film - 100 * 1024, answer.ranges, film))
        // The jump back to the picture is inside what is held, and deletes nothing.
        assertFalse(LowStorageWindow.plan(answer.ranges, 2 * mb, film, w).deleteFirst)
    }

    @Test
    fun `an index part way through the last megabytes is held to the end, so reading it never rolls`() {
        // Cues on the disk, Tags after them not: the stretch stops short of the end.
        val start = film - 3 * mb
        val answer = LowStorageWindow.onDisk(listOf(r(0, w)), start, 512 * 1024, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.Read, answer.use)
        assertTrue(answer.ranges.contains(r(start, film)))
        assertFalse(LowStorageWindow.shouldRoll(start + 400 * 1024, answer.ranges, film))
    }

    @Test
    fun `a long stretch on the disk from an earlier play is read, and the window rolls near its end`() {
        // 300 MB of the film from a play without the mode, the window full elsewhere.
        val held = listOf(r(1_000 * mb, 1_000 * mb + w))
        val answer = LowStorageWindow.onDisk(held, 0, 300 * mb, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.ReadThenRoll, answer.use)
        assertFalse(LowStorageWindow.shouldRoll(10 * mb, answer.ranges, film))
        assertTrue(LowStorageWindow.shouldRoll(298 * mb, answer.ranges, film))
        // The roll there starts afresh, back within the window.
        val roll = LowStorageWindow.plan(answer.ranges, LowStorageWindow.rollStart(298 * mb), film, w, roll = true)
        assertTrue(roll.deleteFirst)
        assertTrue(LowStorageWindow.bytes(roll.ranges) <= w)
    }

    @Test
    fun `a scrap on the disk where the window cannot carry on is fetched the ordinary way`() {
        val held = listOf(r(0, w + LowStorageWindow.SLACK_BYTES / 2))
        val answer = LowStorageWindow.onDisk(held, 2_000 * mb, 1 * mb, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.Fetch, answer.use)
        // Nothing recorded for it: the seek's own request deletes and starts afresh.
        assertEquals(held, answer.ranges)
        assertTrue(LowStorageWindow.plan(answer.ranges, 2_000 * mb, film, w).deleteFirst)
    }

    @Test
    fun `nothing on the disk is nothing to read`() {
        assertEquals(LowStorageWindow.OnDisk.Use.Fetch, LowStorageWindow.onDisk(listOf(r(0, w)), 5 * mb, 0, film, w).use)
    }

    @Test
    fun `a seek back into the window's own stretch is read from the disk`() {
        val held = listOf(r(0, w))
        // TDLib's download had reached 120 MB: the window grows from there within its budget.
        val answer = LowStorageWindow.onDisk(held, 50 * mb, 70 * mb, film, w)
        assertEquals(LowStorageWindow.OnDisk.Use.ReadAndFollow, answer.use)
        assertEquals(held, answer.ranges)
        // Had it reached the end of the window, there is no room to grow: read, then roll.
        assertEquals(LowStorageWindow.OnDisk.Use.ReadThenRoll, LowStorageWindow.onDisk(held, 50 * mb, w - 50 * mb, film, w).use)
    }

    @Test
    fun `an index probe is held to the end of the file and fits only within the budget`() {
        val tail = film - 2 * mb
        assertEquals(r(tail, film), LowStorageWindow.indexRange(tail, tail + 1 * mb, film))
        // Away from the end, a probe is held as fetched.
        assertEquals(r(100 * mb, 101 * mb), LowStorageWindow.indexRange(100 * mb, 101 * mb, film))
        assertTrue(LowStorageWindow.probeFits(listOf(r(0, w)), tail, tail + 1 * mb, film, w))
        val full = listOf(r(0, w + LowStorageWindow.SLACK_BYTES - 1 * mb))
        assertFalse(LowStorageWindow.probeFits(full, tail, tail + 1 * mb, film, w))
    }

    @Test
    fun `only the last megabytes of a file count as its index`() {
        assertTrue(LowStorageWindow.nearTheEnd(film - 1, film))
        assertTrue(LowStorageWindow.nearTheEnd(film - LowStorageWindow.INDEX_TAIL_BYTES, film))
        assertFalse(LowStorageWindow.nearTheEnd(film - LowStorageWindow.INDEX_TAIL_BYTES - 1, film))
        assertFalse(LowStorageWindow.nearTheEnd(film, film))
        assertFalse(LowStorageWindow.nearTheEnd(5, 0))
        assertTrue(LowStorageWindow.INDEX_TAIL_BYTES <= LowStorageWindow.SLACK_BYTES)
    }

    @Test
    fun `a start, its index and a seek to the end keep the disk within the budget`() {
        // Head found on the disk, the window followed from it, the Cues read at the end, the jump
        // back, then the viewer jumps to the last minutes: never more than the window and slack,
        // save what was on the disk before the mode began.
        var ranges = LowStorageWindow.onDisk(emptyList(), 0, 1 * mb, film, w).ranges
        ranges = LowStorageWindow.plan(ranges, 1 * mb, film, w).ranges
        ranges = LowStorageWindow.onDisk(ranges, film - 400 * 1024, 400 * 1024, film, w).ranges
        assertTrue(LowStorageWindow.bytes(ranges) <= w + LowStorageWindow.SLACK_BYTES)
        val back = LowStorageWindow.plan(ranges, 2 * mb, film, w)
        assertFalse(back.deleteFirst)
        ranges = back.ranges
        val toTheEnd = LowStorageWindow.plan(ranges, film - 30 * mb, film, w)
        assertTrue(toTheEnd.deleteFirst)
        assertTrue(LowStorageWindow.bytes(toTheEnd.ranges) <= w + LowStorageWindow.SLACK_BYTES)
    }

    @Test
    fun `a probe hands its read the bytes once enough at the read's byte is on the disk`() {
        val mb = 1024L * 1024
        val ready = 64L * 1024
        // An MKV's Cues 300 KB into a two megabyte probe: 300 KB before the byte, 64 KB after it.
        assertEquals(300 * 1024 + ready, DownloadWindow.probeReady(10 * mb, 12 * mb, 10 * mb + 300 * 1024, ready))
        // At the probe's first byte: only the first 64 KB.
        assertEquals(ready, DownloadWindow.probeReady(10 * mb, 11 * mb, 10 * mb, ready))
    }

    @Test
    fun `a probe that ends sooner than the ready amount waits for all of itself`() {
        val start = 50L * 1024 * 1024
        // The last 20 KB of the file: the probe is cut at its end, so the whole of it is the amount.
        val end = start + 120 * 1024
        assertEquals(end - start, DownloadWindow.probeReady(start, end, end - 20 * 1024, 64L * 1024))
    }

    @Test
    fun `the ready amount never runs outside the probe`() {
        assertEquals(1_000L, DownloadWindow.probeReady(0, 1_000, 5_000, 64L * 1024))
        assertEquals(64L * 1024, DownloadWindow.probeReady(100, 1_000_000, 0, 64L * 1024))
    }

    @Test
    fun `the back buffer and its alignment stay inside the seek slack`() {
        assertTrue(LowStorageWindow.BACK_BYTES + LowStorageWindow.ALIGN_BYTES <= DownloadWindow.FORWARD_SLACK_BYTES)
    }

    @Test
    fun `wake reconnects only after a long away and not twice in a row`() {
        assertFalse(DownloadWindow.wakeNeedsReconnect(30_000, 1_000_000))
        assertTrue(DownloadWindow.wakeNeedsReconnect(30_001, 1_000_000))
        assertFalse(DownloadWindow.wakeNeedsReconnect(120_000, 5_000))
        // A line that still brings bytes is left alone (BG-1d).
        assertFalse(DownloadWindow.wakeNeedsReconnect(120_000, 1_000_000, flowing = true))
        // Garbage: negative or absurd values never throw.
        assertFalse(DownloadWindow.wakeNeedsReconnect(-1, 1_000_000))
        assertFalse(DownloadWindow.wakeNeedsReconnect(Long.MIN_VALUE, Long.MIN_VALUE))
        assertTrue(DownloadWindow.wakeNeedsReconnect(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun `playing a file never deletes it, a roll or a far seek asks from the offset and keeps what is held`() {
        val held = listOf(r(0, w))
        val rolled = LowStorageWindow.planKeeping(held, w - 1 * mb, film, w, roll = true)
        assertFalse(rolled.deleteFirst)
        assertTrue(rolled.ranges.any { it.start == 0L })
        val far = LowStorageWindow.planKeeping(held, 700 * mb, film, w)
        assertFalse(far.deleteFirst)
        assertTrue(far.limit > 0)
        assertTrue(far.ranges.any { it.start <= 700 * mb && it.end > 700 * mb })
        // Garbage: unknown size, offset 0 on an empty disk.
        assertFalse(LowStorageWindow.planKeeping(emptyList(), 0, 0, w, roll = true).deleteFirst)
        assertFalse(LowStorageWindow.planKeeping(emptyList(), 0, film, 0, roll = true).deleteFirst)
        // Where nothing would be deleted anyway the answer is the plain plan.
        assertEquals(LowStorageWindow.plan(emptyList(), 0, film, w), LowStorageWindow.planKeeping(emptyList(), 0, film, w))
    }

    @Test
    fun `a played file is never reported as to be deleted`() {
        LowStorageStreams.allow(4242, w)
        try {
            LowStorageStreams.plan(4242, 0, film)
            assertFalse(LowStorageStreams.plan(4242, 800 * mb, film, roll = true)!!.deleteFirst)
            assertFalse(LowStorageStreams.wouldDelete(4242, 900 * mb, film))
        } finally {
            LowStorageStreams.revoke(4242)
        }
    }

    @Test
    fun `held bytes stay bounded over a long play of a huge file on little free space`() {
        val big = 40L * 1024 * mb
        val window = LowStorageWindow.windowBytes(3L * 1024 * mb, 0)
        var ranges = emptyList<LowStorageWindow.Range>()
        var pos = 0L
        var peak = 0L
        var deletes = 0
        var req = LowStorageWindow.planKeeping(ranges, 0, big, window)
        ranges = req.ranges
        while (pos < big - window) {
            pos += 1 * mb
            if (LowStorageWindow.shouldRoll(pos, ranges, big)) {
                req = LowStorageWindow.planKeeping(ranges, pos, big, window, roll = true)
                if (req.deleteFirst) deletes++
                ranges = req.ranges
            }
            peak = maxOf(peak, LowStorageWindow.bytes(ranges))
        }
        assertTrue("peak $peak", peak <= LowStorageWindow.keepBudget(window) + window)
        assertTrue("it deletes once over budget", deletes > 0)
    }

    @Test
    fun `the budget grows with the free space, from today's figure to 1_5 GB`() {
        val least = 2 * w + LowStorageWindow.SLACK_BYTES
        assertEquals(least, LowStorageWindow.keepBudget(w))
        assertEquals(least, LowStorageWindow.keepBudget(w, 0, 1_200 * mb))
        assertEquals(824 * mb, LowStorageWindow.keepBudget(w, 0, 2_048 * mb))
        assertEquals(LowStorageWindow.MAX_KEEP_BYTES, LowStorageWindow.keepBudget(w, 0, 3_500 * mb))
        assertEquals(LowStorageWindow.MAX_KEEP_BYTES, LowStorageWindow.keepBudget(w, 0, 200L * 1024 * mb))
        // The file growing takes from the free space what it adds: the budget stays.
        for (held in listOf(0L, 100 * mb, 800 * mb, 2_000 * mb)) {
            assertEquals(824 * mb, LowStorageWindow.keepBudget(w, held, 2_048 * mb - held))
        }
    }

    @Test
    fun `garbage figures never break the budget or the room`() {
        val least = 2 * w + LowStorageWindow.SLACK_BYTES
        val max = LowStorageWindow.MAX_KEEP_BYTES
        for (free in listOf<Long?>(null, -1L, Long.MIN_VALUE, 0L)) {
            assertEquals(least, LowStorageWindow.keepBudget(w, 0, free))
        }
        assertEquals(least, LowStorageWindow.keepBudget(w, Long.MIN_VALUE, 0))
        assertEquals(max, LowStorageWindow.keepBudget(w, Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(max, LowStorageWindow.keepBudget(w, 0, Long.MAX_VALUE))
        assertEquals(LowStorageWindow.SLACK_BYTES, LowStorageWindow.keepBudget(Long.MIN_VALUE))
        assertTrue(LowStorageWindow.keepBudget(Long.MAX_VALUE, 0, Long.MAX_VALUE) > 0)
        assertTrue(LowStorageWindow.room(w, Long.MIN_VALUE, Long.MIN_VALUE) >= 0)
        assertEquals(0L, LowStorageWindow.room(w, Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun `open and five far seeks, each loaded in full, delete nothing from 4 GB free`() {
        for (free in listOf(2_048 * mb, 4_096 * mb, 50L * 1024 * mb)) {
            var ranges = emptyList<LowStorageWindow.Range>()
            var held = 0L
            var deletes = 0
            for (at in 0..5) {
                val disk = LowStorageWindow.Disk(held = held, free = free - held)
                val request = LowStorageWindow.planKeeping(ranges, at * 600 * mb, film, w, disk = disk)
                if (request.deleteFirst) {
                    deletes++
                    held = 0
                }
                ranges = request.ranges
                held += request.limit
                assertTrue("free ${free / mb}", free - held >= CacheShelf.HEADROOM_BYTES)
            }
            assertEquals("free ${free / mb}", if (free >= 4_096 * mb) 0 else 1, deletes)
        }
    }

    @Test
    fun `a roll with no room asks once, near the end, and the video never runs dry`() {
        val id = 4343
        LowStorageStreams.allow(id, 64 * mb)
        try {
            val end = LowStorageStreams.plan(id, 0, film)!!.limit
            var requests = 0
            var at = end - 17 * mb
            var request: LowStorageWindow.Request? = null
            while (request?.deleteFirst != true) {
                assertTrue("dry at ${at / mb} MB", at < end)
                if (LowStorageStreams.rollDue(id, at, film)) {
                    val from = LowStorageWindow.rollStart(at)
                    val disk = LowStorageWindow.Disk(held = end, free = 400 * mb, ready = end - from)
                    request = LowStorageStreams.plan(id, from, film, roll = true, disk = disk)
                    requests++
                }
                at += mb / 4
            }
            assertEquals(1, requests)
        } finally {
            LowStorageStreams.revoke(id)
        }
    }

    @Test
    fun `over budget a played file may be deleted again`() {
        val huge = listOf(r(0, 2 * w + LowStorageWindow.SLACK_BYTES))
        assertTrue(LowStorageWindow.planKeeping(huge, 700 * mb, film, w, roll = true).deleteFirst)
    }

    @Test
    fun `many far seeks count what is on the disk, not what was asked for`() {
        var ranges = LowStorageWindow.planKeeping(emptyList(), 0, film, w).ranges
        var held = 0L
        for (at in 1..30) {
            val request = LowStorageWindow.planKeeping(ranges, at * 100 * mb, film, w, disk = LowStorageWindow.Disk(held = held + 1))
            assertFalse("seek $at", request.deleteFirst)
            ranges = request.ranges
            held += 5 * mb
        }
    }

    @Test
    fun `many far seeks that each fetch a window never pass the budget`() {
        var ranges = emptyList<LowStorageWindow.Range>()
        var held = 0L
        var peak = 0L
        var deletes = 0
        for (at in 0..40) {
            val offset = (at % 19) * 210 * mb
            val request = LowStorageWindow.planKeeping(ranges, offset, film, w, roll = at % 7 == 3, disk = LowStorageWindow.Disk(held = held))
            if (request.deleteFirst) {
                deletes++
                held = 0
            }
            ranges = request.ranges
            held += request.limit
            peak = maxOf(peak, held)
        }
        assertTrue("peak $peak", peak <= LowStorageWindow.keepBudget(w))
        assertTrue(deletes > 0)
    }

    @Test
    fun `a nearly full disk deletes however little is held`() {
        val held = listOf(r(0, w))
        val headroom = CacheShelf.HEADROOM_BYTES
        fun far(free: Long) = LowStorageWindow.planKeeping(held, 700 * mb, film, w, disk = LowStorageWindow.Disk(held = 5 * mb, free = free))
        assertTrue(far(headroom + w - 1).deleteFirst)
        assertTrue(far(0).deleteFirst)
        assertFalse(far(headroom + w).deleteFirst)
        // Not known, or garbage: the held bytes alone decide.
        assertFalse(far(-1).deleteFirst)
        assertFalse(far(Long.MAX_VALUE).deleteFirst)
    }

    @Test
    fun `an unknown or wrong size never lets a stream grow past the budget`() {
        for (size in listOf(0L, -1L, 3 * mb)) {
            var ranges = emptyList<LowStorageWindow.Range>()
            var held = 0L
            for (at in 0..20) {
                val request = LowStorageWindow.planKeeping(ranges, at * 500 * mb, size, w, disk = LowStorageWindow.Disk(held = held))
                if (request.deleteFirst) held = 0
                assertTrue(request.limit in 1..w)
                ranges = request.ranges
                held += request.limit
                assertTrue("size $size held $held", held <= LowStorageWindow.keepBudget(w))
            }
        }
        // A held figure TDLib cannot mean falls back to the ranges, which overstate.
        val two = listOf(r(0, w), r(500 * mb, 500 * mb + w))
        for (bad in listOf<Long?>(null, 0L, -5L)) {
            assertTrue(LowStorageWindow.planKeeping(two, 1_500 * mb, film, w, disk = LowStorageWindow.Disk(held = bad)).deleteFirst)
        }
        assertTrue(LowStorageWindow.planKeeping(two, 1_500 * mb, film, w, disk = LowStorageWindow.Disk(held = Long.MAX_VALUE)).deleteFirst)
    }

    @Test
    fun `a seek inside a long merged range asks for one window at most`() {
        // Scrubbed back from 3 GB in 150 MB steps: the asked windows merged into one long range.
        val merged = listOf(r(0, 3_200 * mb))
        val plain = LowStorageWindow.plan(merged, 100 * mb, film, w)
        assertTrue("asked ${plain.limit / mb} MB", plain.limit <= w)
        val kept = LowStorageWindow.planKeeping(merged, 100 * mb, film, w)
        assertTrue("asked ${kept.limit / mb} MB", kept.limit <= w)
    }
}
