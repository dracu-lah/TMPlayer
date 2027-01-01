package com.tmplayer.data

/**
 * A chat's videos are three Telegram searches (videos, documents, silent clips), each paged from
 * its own position. A page of forty answers reaches further back for one search than for another:
 * forty videos are a day of a busy chat, forty documents (PDFs, archives, cut video parts among
 * them) can be a year. Appending each page as it came listed the old documents of page one above
 * the new videos of page two: "some are new, some very old in between, new ones missing" (issue
 * 44, 1.29.0).
 *
 * The rule here: a page lists only what every search still open has been read back past (the
 * horizon, as [FeedMerge] does for several chats). What a search read beyond it is dropped and
 * that search asked again from the horizon, and the next page asks only the searches furthest back
 * toward the newest posts, so a deep search is not asked again and again for pages that would be
 * dropped. A page therefore only ever adds to the foot of the list, newest first.
 *
 * Pure: [ChatRepository.mediaPage] gives it the three answers.
 */
object PageHorizon {

    /** One search's place: where its next page starts (0 before the first page) and whether it ran out. */
    data class Lane(val next: Long, val done: Boolean)

    /** What one search answered: its [items] (already screened to videos), where it stopped, whether it ran out. */
    class Read(val items: List<MediaItem>, val next: Long, val done: Boolean)

    /** What a page lists and where each search stands afterwards, in the order the lanes were given. */
    class Settled(
        val items: List<MediaItem>,
        val lanes: List<Lane>,
        /** The lanes whose answer is read again from the horizon: what they counted (hidden videos) waits for that read. */
        val again: List<Boolean>,
    )

    /** Where a search stands, newest first: one not read yet is furthest forward. */
    private fun rank(lane: Lane): Long = if (lane.next <= 0L) Long.MAX_VALUE else lane.next

    /** Which of [lanes] the next page asks: the open ones furthest toward the newest posts (the unread first). */
    fun toAsk(lanes: List<Lane>): List<Boolean> {
        val open = lanes.filterNot { it.done }
        if (open.isEmpty()) return lanes.map { false }
        val front = open.maxOf(::rank)
        return lanes.map { !it.done && rank(it) == front }
    }

    /**
     * The page: what [reads] (one per lane, null for one not asked or one that failed) found,
     * kept only down to the horizon, and the lanes as they stand after it. [asked] says which
     * lanes were asked: one that was asked and answered nothing failed, and holds nothing back
     * (its next page asks it again), as the page listing what the others found has always done.
     */
    fun settle(before: List<Lane>, asked: List<Boolean>, reads: List<Read?>): Settled {
        val after = before.indices.map { i -> reads[i]?.let { Lane(it.next, it.done) } ?: before[i] }
        val line = line(before, asked, reads)
        val items = ArrayList<MediaItem>()
        val settled = after.toMutableList()
        val again = MutableList(after.size) { false }
        for (i in after.indices) {
            val read = reads[i] ?: continue
            val (kept, dropped) = read.items.partition { it.messageId >= line }
            items += kept
            // A search that read videos beyond the line is asked again from it: those are not final.
            if (dropped.isNotEmpty()) {
                settled[i] = Lane(next = line, done = false)
                again[i] = true
            }
        }
        // One chat's answers only: its message ids are its order.
        return Settled(items.distinctBy { it.messageId }.sortedByDescending { it.messageId }, settled, again)
    }

    /** How far back every open search of this page has been read: nothing older is listed. */
    internal fun line(before: List<Lane>, asked: List<Boolean>, reads: List<Read?>): Long =
        before.indices.maxOfOrNull { i ->
            val read = reads[i]
            when {
                read != null -> if (read.done) 0L else read.next
                // One left waiting counts where it stands; one asked that failed does not.
                asked[i] || before[i].done -> 0L
                else -> rank(before[i])
            }
        } ?: 0L

    /**
     * Whether [lane]'s answer alone holds the page back: it found no video, it is the one read back
     * the least, and another search has videos past it in hand. A chat with a run of PDFs and
     * subtitles newer than its videos, which the document search meets first.
     * [ChatRepository.mediaPage] then reads that search on before it settles.
     */
    fun holdsBack(before: List<Lane>, asked: List<Boolean>, reads: List<Read?>, lane: Int): Boolean {
        val read = reads[lane] ?: return false
        if (read.done || read.items.isNotEmpty() || read.next < line(before, asked, reads)) return false
        return reads.indices.any { i -> i != lane && reads[i]?.items.orEmpty().any { it.messageId < read.next } }
    }

    /**
     * [more] added to the foot of [listed]: each message once, newest first. The pages arrive in
     * order, so the sort is a safeguard for a listing kept from an older version (cached on the
     * disk with its pages out of order), never a way to slip a video in above what is on screen.
     */
    fun append(listed: List<MediaItem>, more: List<MediaItem>): List<MediaItem> {
        if (more.isEmpty()) return listed
        val merged = (listed + more).distinctBy { it.id }
        return if (isNewestFirst(merged)) merged else merged.sortedWith(ChatTimeline.NEWEST_FIRST)
    }

    private fun isNewestFirst(items: List<MediaItem>): Boolean {
        for (i in 1 until items.size) if (ChatTimeline.NEWEST_FIRST.compare(items[i - 1], items[i]) > 0) return false
        return true
    }
}
