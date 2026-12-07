package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * What a chat's header says about its videos: how many, and how long they run in all
 * ("3,904 videos, 120h 05m"). One figure for every platform: the phone, the TV, the desktop and,
 * through the web rules, the web player.
 *
 * It counts the videos the listing holds that pass the size limits and Hide small clips (the ones
 * the grid draws), not what a search or the Sort menu's Show filter narrows it to, so the line
 * never jumps while typing. [hidden] is how many the size limits keep out of the pages read so far;
 * when it is above zero the line says "N of M videos". While more pages are still being read
 * ([loading]) the count is a floor: "1,204+ videos so far", and the length is "at least".
 *
 * A video whose length Telegram does not state ([unknownLength], 0 seconds) adds nothing to the
 * length, and the length is then "at least"; when no video states one the line is the count alone.
 * Never a made-up number.
 */
data class ChatTotals(
    val videos: Int,
    val seconds: Long,
    val unknownLength: Int = 0,
    val hidden: Int = 0,
    val loading: Boolean = false,
) {
    /** The header line, or null for a chat with nothing to count. */
    fun label(): String? {
        if (videos <= 0 && hidden <= 0) return null
        val formatter = L.messages.formatter
        val count = when {
            loading -> L.gridTotalsSoFar(videos)
            hidden > 0 -> L.gridTotalsOf(shown = formatter.number(videos), total = videos.toLong() + hidden)
            else -> L.gridTotalsVideos(videos)
        }
        val known = videos - unknownLength
        val length = if (known > 0) formatter.duration(seconds) else ""
        if (length.isEmpty()) return count
        val said = if (loading || unknownLength > 0) L.gridTotalsAtLeast(length) else length
        return L.gridTotalsWithLength(count, said)
    }
}

/**
 * Counts a chat's videos as pages arrive, so a chat of 50,000 is never added up again from the
 * start: a list that only grew at the end costs the new videos alone. Not thread safe: one
 * tally belongs to one screen, read where it is composed.
 */
class ChatTotalsTally {
    private var counted = 0
    private var seconds = 0L
    private var unknown = 0
    private var firstId: String? = null
    private var lastId: String? = null

    /** The totals of [items], with the hidden count and loading state the caller knows. */
    fun totals(items: List<MediaItem>, hidden: Int = 0, loading: Boolean = false): ChatTotals {
        val grew = counted in 1..items.size && items[0].id == firstId && items[counted - 1].id == lastId
        if (!grew) {
            counted = 0
            seconds = 0L
            unknown = 0
        }
        for (index in counted until items.size) {
            val length = items[index].durationSec
            if (length > 0) seconds += length else unknown++
        }
        counted = items.size
        firstId = items.firstOrNull()?.id
        lastId = items.lastOrNull()?.id
        return ChatTotals(videos = items.size, seconds = seconds, unknownLength = unknown, hidden = hidden.coerceAtLeast(0), loading = loading)
    }
}
