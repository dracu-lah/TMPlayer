package com.tmplayer.data

/**
 * What the screen after the last episode, or a single video, offers to watch next (HX107): the
 * rows "More from this chat" and "Recently added", and a card for the next series that has
 * something unwatched. Pure: it works over lists the app already holds (the chat's cached
 * listing, Home's Recently added row) and asks Telegram for nothing.
 *
 * Mirrored in the web app (`webapp/src/player/endRows.ts`); change both together.
 */
object EndScreenRows {

    /** The most videos in one row. */
    const val ROW_MAX = 12

    /** The next series to start: its [title], and [play], its first unwatched episode. */
    data class NextSeries(val title: String, val play: MediaItem, val unwatched: Int)

    data class Rows(
        /** The chat's other videos not yet watched, newest first. Hidden when empty. */
        val moreFromChat: List<MediaItem> = emptyList(),
        /** Home's Recently added, less what is above or watched. Hidden when empty. */
        val recent: List<MediaItem> = emptyList(),
        val nextSeries: NextSeries? = null,
        /** The video was an episode and every episode of its show is now watched. */
        val seriesComplete: Boolean = false,
    ) {
        val isEmpty: Boolean get() = moreFromChat.isEmpty() && recent.isEmpty() && nextSeries == null
    }

    /**
     * @param current the video that ended.
     * @param chat its chat's cached listing, newest first (may or may not hold [current]).
     * @param recent Home's Recently added row, in its order.
     * @param watched whether the viewer has watched a video (the Watched list); [current] counts as
     *   watched whatever this says, as it has just ended.
     * @param allowed whether a video may be offered at all (the kids lock, the size limits).
     */
    fun select(
        current: MediaItem,
        chat: List<MediaItem>,
        recent: List<MediaItem>,
        watched: (MediaItem) -> Boolean,
        allowed: (MediaItem) -> Boolean = { true },
    ): Rows {
        val seen = { item: MediaItem -> item.id == current.id || watched(item) }
        val chatItems = chat.filter(allowed)
        val arranged = SeriesShelf.arrange(if (chatItems.any { it.id == current.id }) chatItems else chatItems + current)
        val ownShow = arranged.asSequence()
            .filterIsInstance<ShelfEntry.Show>()
            .firstOrNull { entry -> entry.series.episodes.any { episode -> episode.holds(current) } }
            ?.series
        val seriesComplete = ownShow != null && ownShow.episodes.isNotEmpty() && ownShow.episodes.all { it.watched(seen) }
        val ownIds = ownShow?.episodes?.flatMapTo(HashSet()) { episode -> episode.copies.map { it.id } + episode.alsoIn.map { it.id } }.orEmpty()
        val currentKey = SeriesShelf.sameVideoKey(current)

        fun isCurrent(item: MediaItem): Boolean =
            item.id == current.id || item.versions.any { it.id == current.id } ||
                (currentKey != null && SeriesShelf.sameVideoKey(item) == currentKey)

        // The chat in its own order; another show stands in it by its first unwatched episode.
        val candidates = ArrayList<MediaItem>()
        var next: NextSeries? = null
        for (entry in arranged) {
            when (entry) {
                is ShelfEntry.File -> {
                    val item = entry.item
                    if (isCurrent(item) || item.id in ownIds) continue
                    if (seen(item) || item.versions.any(seen)) continue
                    candidates += item
                }
                is ShelfEntry.Show -> {
                    val series = entry.series
                    if (series === ownShow || series.key == ownShow?.key) continue
                    val open = series.episodes.filter { !it.watched(seen) }
                    val first = open.firstOrNull() ?: continue
                    // The first show to be started wins the card; the rest are plain entries.
                    if (next == null) {
                        next = NextSeries(series.title, first.item, open.size)
                    } else {
                        candidates += first.item
                    }
                }
            }
        }
        // One tile per video: a cached chat list can hold the same id twice, and the row keys by id.
        val nextId = next?.play?.id
        val more = candidates.sortedByDescending { it.date }
            .distinctBy { it.id }
            .filter { it.id != nextId }
            .take(ROW_MAX)
        val offered = HashSet<String>().apply {
            more.forEach { add(it.id) }
            next?.let { add(it.play.id) }
        }
        val offeredKeys = more.mapNotNullTo(HashSet()) { SeriesShelf.sameVideoKey(it) }
        val taken = HashSet<String>()
        val recentRow = recent.asSequence()
            .filter(allowed)
            .filter { !isCurrent(it) && it.id !in ownIds && !seen(it) && it.id !in offered }
            .filter { item -> SeriesShelf.sameVideoKey(item)?.let { it !in offeredKeys } ?: true }
            .filter { item -> taken.add(SeriesShelf.sameVideoKey(item) ?: item.id) }
            .take(ROW_MAX)
            .toList()
        return Rows(more, recentRow, next, seriesComplete)
    }

    private fun SeriesEpisode.holds(item: MediaItem): Boolean =
        copies.any { it.id == item.id } || alsoIn.any { it.id == item.id }
}
