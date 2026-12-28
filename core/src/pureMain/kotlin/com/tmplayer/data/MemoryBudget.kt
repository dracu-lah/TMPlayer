package com.tmplayer.data

/**
 * How much of what the screens read stays in memory once they are left, sized from the device:
 * Android's per-app heap ([memoryClassMb], `ActivityManager.memoryClass`) and whether the device's
 * memory is tight ([LowEndDevice.tightMemory]). Pure, so the bounds are tested alone.
 *
 * Mi TV stick, 2026-12-06 (Android 9, 32-bit, 1 GB, a 160 MB heap): Home, Search, then three chats
 * left each chat's whole listing behind, and a chat of archives read itself to its start, until
 * the heap stood at 116 of 120 MB with the main thread in the collector.
 */
object MemoryBudget {

    /** A heap this small or smaller counts as tight whatever else is known. */
    const val SMALL_HEAP_MB = 192

    /** Videos a chat's listing keeps once its grid is left, on a tight device. */
    const val GRID_ITEMS_TIGHT = 240

    /** The same on a mid device (a heap up to 256 MB). */
    const val GRID_ITEMS_MID = 600

    /** The same with room to spare. */
    const val GRID_ITEMS_ROOMY = 2_000

    /** Whether the heap is to be treated as small: [tight], or a known heap of [SMALL_HEAP_MB] or less. */
    fun small(memoryClassMb: Int, tight: Boolean): Boolean = tight || memoryClassMb in 1..SMALL_HEAP_MB

    /** Videos a chat's listing keeps in memory once its grid is left. An unknown heap (0) counts as roomy. */
    fun keptGridItems(memoryClassMb: Int, tight: Boolean): Int = when {
        small(memoryClassMb, tight) -> GRID_ITEMS_TIGHT
        memoryClassMb in 1..256 -> GRID_ITEMS_MID
        else -> GRID_ITEMS_ROOMY
    }

    /** Chats whose laid out shelf is kept for a quick reopen: two on a small heap, six otherwise. */
    fun keptShelves(memoryClassMb: Int, tight: Boolean): Int = if (small(memoryClassMb, tight)) 2 else 6

    /** A shelf of more videos than this is not kept for a reopen on a small heap: it is laid out again. */
    fun shelfItems(memoryClassMb: Int, tight: Boolean): Int = if (small(memoryClassMb, tight)) GRID_ITEMS_TIGHT * 2 else Int.MAX_VALUE

    /** The player's buffer on a [tight] device with a heap of [SMALL_HEAP_MB] or less: see [playerBufferBytes]. */
    const val PLAYER_BUFFER_SMALLEST = 16 * 1024 * 1024

    /** The player's buffer on a low RAM device, a heap under [SMALL_HEAP_MB], a TV short of [LARGE_HEAP_MB] or a tight device. */
    const val PLAYER_BUFFER_LOW = 20 * 1024 * 1024

    /** The player's buffer elsewhere, by the heap: about 13 s of a 40 Mbps remux, and twice that. */
    const val PLAYER_BUFFER_MID = 64 * 1024 * 1024
    const val PLAYER_BUFFER_LARGE = 128 * 1024 * 1024

    /** A heap this big or bigger gets [PLAYER_BUFFER_LARGE] (and lets a TV off [PLAYER_BUFFER_LOW]). */
    const val LARGE_HEAP_MB = 384

    /**
     * How many bytes the player may hold ahead (Media3's target buffer bytes), by Android's own say
     * on memory: the low RAM flag, the heap the buffer lives in ([memoryClassMb], 0 when not known),
     * [tight] ([LowEndDevice.tightMemory]) and whether this is a TV. The size cap is the one that
     * bites on a high rate stream: 20 MB is about four seconds of a 40 Mbps remux.
     *
     * [PLAYER_BUFFER_SMALLEST], 16 MB, for a tight device with a heap of 192 MB or less (the 1 GB
     * Mi TV stick at 160 MB, TMP-8H4B's TCL G07 at 192 MB, a 32-bit process on 2 GB): the device's
     * memory, not the heap, is what ran out there, with TDLib, the codec and the picture beside the
     * buffer. 16 MB is still 18 s of that TCL's 7 Mbps file (H.264 at 6.4 Mbps and E-AC3), more
     * than the 15 s the player asks for, and 6 s of a 20 Mbps one, more than the 4 s it asks after
     * a stall; the bytes behind it are already on the disk, where TDLib wrote them.
     *
     * A TV stick or box reports a roomy heap but has 1 to 2 GB in all, shared with the decoder and
     * the picture: 1.27.1's 20 MB played there, the 64 MB that followed lagged.
     */
    fun playerBufferBytes(
        lowRamDevice: Boolean,
        memoryClassMb: Int,
        tight: Boolean,
        tv: Boolean,
        availRamBytes: Long = 0,
    ): Int {
        val base = when {
            tight && memoryClassMb in 1..SMALL_HEAP_MB -> PLAYER_BUFFER_SMALLEST
            lowRamDevice || memoryClassMb < SMALL_HEAP_MB || tight -> PLAYER_BUFFER_LOW
            tv && memoryClassMb < LARGE_HEAP_MB -> PLAYER_BUFFER_LOW
            memoryClassMb >= LARGE_HEAP_MB -> PLAYER_BUFFER_LARGE
            else -> PLAYER_BUFFER_MID
        }
        return if (tv && base <= PLAYER_BUFFER_LOW) scaledBufferBytes(base, memoryClassMb, availRamBytes) else base
    }

    /**
     * A TV's small buffer ([base], never lowered: it is the floor that 1.5 GB boxes ran on) grown
     * with the RAM free right now ([availRamBytes], `ActivityManager.MemoryInfo.availMem`): an
     * eighth of it, and never past a fifth of the heap ([memoryClassMb]) or [PLAYER_BUFFER_TV_MAX].
     * 4K at 40 to 80 Mbps fills 16 MB in 2 to 3 s, which RZ9D showed as `readWaitMs` of 3 to 5 s.
     * An unknown or garbage reading (0, negative) or heap leaves [base].
     */
    fun scaledBufferBytes(base: Int, memoryClassMb: Int, availRamBytes: Long): Int {
        if (availRamBytes <= 0 || memoryClassMb <= 0) return base
        val byHeap = memoryClassMb.toLong() * 1024 * 1024 / 5
        val cap = minOf(availRamBytes / 8, byHeap, PLAYER_BUFFER_TV_MAX.toLong())
        return maxOf(base.toLong(), cap).toInt()
    }

    /** The most a TV's buffer grows to with free RAM: about 13 s of a 40 Mbps remux, under [PLAYER_BUFFER_MID]. */
    const val PLAYER_BUFFER_TV_MAX = 48 * 1024 * 1024

    /**
     * How far past its byte target ([targetBytes]) the player may load to reach the time it needs
     * ([com.tmplayer.player.AheadFirstLoadControl]): half again on [PLAYER_BUFFER_SMALLEST] (24 MB),
     * twice it on [PLAYER_BUFFER_LOW], half again on a grown TV buffer, where a big buffer is what gets the app
     * killed, else three fifths of the heap ([maxHeapBytes]), never under the target itself.
     */
    fun playerBufferCeiling(targetBytes: Int, maxHeapBytes: Long): Long = when {
        targetBytes <= PLAYER_BUFFER_SMALLEST -> targetBytes.toLong() * 3 / 2
        targetBytes <= PLAYER_BUFFER_LOW -> 2L * targetBytes
        targetBytes < PLAYER_BUFFER_MID -> minOf(targetBytes.toLong() * 3 / 2, maxOf(targetBytes.toLong(), maxHeapBytes / 5 * 3))
        else -> maxOf(targetBytes.toLong(), maxHeapBytes / 5 * 3)
    }

    /**
     * The ceiling for the one try after a video stuck at [usualCeiling]: twice that, never over
     * three fifths of the heap ([maxHeapBytes]) nor a quarter of the RAM free now
     * ([availRamBytes]). Null when that is not at least a quarter more, or a figure is unknown: then
     * another try would fail the same way, and a device short of memory gets its app killed
     * (TMP-8H4B).
     */
    fun playerBufferRetryCeiling(usualCeiling: Long, maxHeapBytes: Long, availRamBytes: Long): Long? {
        if (usualCeiling <= 0 || maxHeapBytes <= 0 || availRamBytes <= 0) return null
        val twice = if (usualCeiling > Long.MAX_VALUE / 2) Long.MAX_VALUE else usualCeiling * 2
        val bigger = minOf(twice, maxHeapBytes / 5 * 3, availRamBytes / 4)
        return bigger.takeIf { it - usualCeiling >= usualCeiling / 4 }
    }
}

/** The one try with more room a video gets after it stuck at the byte ceiling. */
class RoomRetry {
    private var used = false

    /**
     * The larger ceiling for the try ([MemoryBudget.playerBufferRetryCeiling]), or null for the
     * failure sheet: had already, not [possible] here (casting, another engine) or no memory.
     */
    fun take(possible: Boolean, usualCeiling: Long, maxHeapBytes: Long, availRamBytes: Long): Long? {
        if (used || !possible) return null
        val ceiling = MemoryBudget.playerBufferRetryCeiling(usualCeiling, maxHeapBytes, availRamBytes) ?: return null
        used = true
        return ceiling
    }

    /** Another video. */
    fun reset() {
        used = false
    }
}
