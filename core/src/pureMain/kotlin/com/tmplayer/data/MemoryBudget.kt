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
}
