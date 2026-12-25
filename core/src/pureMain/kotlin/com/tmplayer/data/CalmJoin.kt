package com.tmplayer.data

/**
 * Whether a listing that a late match arranged again may take the place of the one on screen:
 * nothing may move under a finger, a pointer or the remote.
 */
object CalmJoin {

    /**
     * What the page is doing. [focused] is the card the remote is on and [lastVisible] the last one
     * on screen, as places in the listing (-1 for none); [moving] is a scroll, a press or a page
     * over the listing.
     */
    data class Guard(
        val tv: Boolean = false,
        val touched: Boolean = false,
        val moving: Boolean = false,
        val focused: Int = -1,
        val lastVisible: Int = -1,
    )

    /**
     * [old] and [new] are each card's videos ([videos]), in listing order. Every card up to the one
     * guarded must hold the same videos in the same place; the card under the remote may take copies in.
     */
    fun may(old: List<Set<String>>, new: List<Set<String>>, guard: Guard): Boolean {
        if (guard.moving) return false
        // A touch page or a window not used yet has nothing to keep in place. The remote always does.
        if (!guard.tv && !guard.touched) return true
        val onCard = guard.tv && guard.focused >= 0
        val last = minOf(if (onCard) guard.focused else guard.lastVisible, old.lastIndex)
        if (last < 0) return true
        if (new.size <= last) return false
        return (0..last).all { new[it] == old[it] || onCard && it == last && new[it].containsAll(old[it]) }
    }

    /** The videos behind one card: every copy of a file, a show by its name. */
    fun videos(entry: ShelfEntry): Set<String> = when (entry) {
        is ShelfEntry.File -> entry.item.versions.mapTo(HashSet()) { it.id }.apply { add(entry.item.id) }
        is ShelfEntry.Show -> setOf("show:" + entry.series.key)
    }
}

/**
 * Every id a tick on this card stands for: its own, its copies', and those of the split pieces and
 * parts that make any of them up.
 */
fun MediaItem.heldIds(): Set<String> = (sequenceOf(this) + versions)
    .flatMap { sequenceOf(it) + it.pieces + it.parts }
    .mapTo(HashSet()) { it.id }
