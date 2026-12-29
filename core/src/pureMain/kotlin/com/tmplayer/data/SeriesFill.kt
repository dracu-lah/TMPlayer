package com.tmplayer.data

/**
 * A show's page made whole: the show as a screen folded it holds only the episodes that screen
 * had read (Home's newest few dozen videos, a grid's first pages), so a show with forty episodes
 * a little further back in its chat opened with three. Its chat is searched for the show's name
 * ([EpisodeNeighbours.showOf]) and what turns up is folded in here.
 */
object SeriesFill {

    /** Search pages read for one show at most: [PAGE] results each, 4,000 in all, a long show's worth. */
    const val MAX_PAGES = 40

    /** Messages asked for per search (TDLib's largest). */
    const val PAGE = 100

    /** Pages read between two foldings, so the page grows while the rest is still being read. */
    const val FOLD_EVERY = 5

    /** What to search [series]'s chat for, or null for a show its files give no name to search by. */
    fun queryOf(series: Series): String? = EpisodeNeighbours.showOf(series.cover)?.takeIf { it.isNotBlank() }

    /**
     * [series] with the episodes and copies in [found] that belong to it (those the shelf folds
     * under the same show), or [series] as it is when they fold into no show of that key. Never
     * fewer episodes than it had: a search that misses some leaves what was there.
     */
    fun merge(series: Series, found: List<MediaItem>): Series {
        if (found.isEmpty()) return series
        val chatId = series.cover.chatId
        val own = series.episodes.flatMap { it.copies }
        val pool = (own + series.packs.map { it.item } + found.filter { it.chatId == chatId })
            .distinctBy { it.id }
            .sortedWith(FeedMerge.newestFirst)
        val ownIds = own.mapTo(HashSet()) { it.id }
        val ownSpelling = spellingOf(series)
        val shows = SeriesShelf.arrange(pool).mapNotNull { (it as? ShelfEntry.Show)?.series }
        // The same key, or its spelling twin (a larger pool can flip which spelling wins the key), or the show that holds most of its episodes.
        val whole = shows.firstOrNull { it.key == series.key }
            ?: shows.firstOrNull { ownSpelling.isNotEmpty() && spellingOf(it) == ownSpelling }
            ?: shows.maxByOrNull { show -> show.episodes.sumOf { e -> e.copies.count { it.id in ownIds } } }
                ?.takeIf { show -> show.episodes.sumOf { e -> e.copies.count { it.id in ownIds } } * 2 > ownIds.size }
            ?: return series
        return if (whole.episodeCount >= series.episodeCount && whole.episodes.sumOf { it.copies.size } >= own.size) whole else series
    }

    /**
     * [merge], where a file under [floor] (the smallest video shown) stays only as an episode the
     * show holds at no larger size: a small episode is in the chat and is listed, a short file
     * beside the full one is not. Whole-season files under it stay out.
     */
    fun mergeSmall(series: Series, found: List<MediaItem>, floor: Long): Series {
        val whole = merge(series, found)
        fun passes(item: MediaItem) = SizeFilter.matches(item.sizeBytes, floor, SizeFilter.DEFAULT_MAX)
        val seasons = whole.seasons.map { season ->
            season.copy(
                episodes = season.episodes.map { episode ->
                    val large = episode.copies.filter(::passes)
                    if (large.isEmpty() || large.size == episode.copies.size) episode
                    else episode.copy(item = episode.item.takeIf(::passes) ?: large.first(), copies = large)
                },
            )
        }
        return whole.copy(seasons = seasons, packs = whole.packs.filter { passes(it.item) })
    }

    private fun spellingOf(series: Series): String =
        queryOf(series)?.let { MediaName.spellingKey(it) }.orEmpty()
}
