package com.tmplayer.data

/**
 * Mark as watched for a show (HX20): what a show's page and a show's menu offer, a season or the
 * whole show at a time, and which videos each choice marks or unmarks.
 *
 * Worked out here, away from any screen, so the phone, the television, the desktop and their
 * tests agree on it. A choice says how many episodes it covers, which is what the viewer confirms:
 * nothing is marked until a choice is picked, and the list names each one's count, since a show of
 * 500 episodes marked by a slip would bury the Watched list.
 */
object ShowMarks {

    /**
     * What a choice covers. [Through] and [Following] are an episode's own lines (HX108): that
     * episode and every one before it, or every one after it.
     */
    enum class Scope { Season, Show, Through, Following }

    /**
     * One line of the choice: mark (or unmark) [episodes] of [scope]. [season] is the season's
     * number for [Scope.Season], else null.
     */
    data class Choice(
        val scope: Scope,
        val watched: Boolean,
        val season: Int?,
        val episodes: List<SeriesEpisode>,
        /** The episode the menu was opened on, for [Scope.Through] and [Scope.Following]; null otherwise. */
        val anchor: SeriesEpisode? = null,
    ) {
        /** How many episodes this changes: those not yet in the state it puts them in. */
        val count: Int get() = episodes.size
    }

    /**
     * The choices for [series] with [season] shown, in the order they are offered: the season
     * first (it is what the page shows), then the whole show when it has more than that season.
     * Each is offered only when it would change something: Mark watched while some of it is
     * unwatched, Mark unwatched while some is watched.
     *
     * @param finished whether an episode counts as watched (any copy, or a file that holds it).
     */
    fun choices(series: Series, season: SeriesSeason?, finished: (SeriesEpisode) -> Boolean): List<Choice> = buildList {
        val whole = series.episodes
        val wholeTodo = whole.filterNot(finished)
        val wholeDone = whole.filter(finished)
        val several = season == null || series.seasons.size > 1
        if (season != null) {
            val todo = season.episodes.filterNot(finished)
            val done = season.episodes.filter(finished)
            if (todo.isNotEmpty()) add(Choice(Scope.Season, true, season.number, todo))
            if (several && wholeTodo.isNotEmpty()) add(Choice(Scope.Show, true, null, wholeTodo))
            if (done.isNotEmpty()) add(Choice(Scope.Season, false, season.number, done))
            if (several && wholeDone.isNotEmpty()) add(Choice(Scope.Show, false, null, wholeDone))
        } else {
            if (wholeTodo.isNotEmpty()) add(Choice(Scope.Show, true, null, wholeTodo))
            if (wholeDone.isNotEmpty()) add(Choice(Scope.Show, false, null, wholeDone))
        }
    }

    /** The season specials are filed under. */
    const val SPECIALS_SEASON = 0

    /**
     * The episode of [series] that [item] is a copy of (or a file holding it), or null when the
     * show has no such episode: a video with no number is no episode of it (see [SeriesShelf]), so
     * it has no place in an order to mark from.
     */
    fun anchorOf(series: Series, item: MediaItem): SeriesEpisode? =
        series.episodes.firstOrNull { episode -> episode.item.id == item.id || episode.copies.any { it.id == item.id } }
            ?: series.episodes.firstOrNull { episode -> episode.alsoIn.any { it.id == item.id } }

    /**
     * An episode's own lines (HX108): Mark this and earlier as watched, Mark following as watched,
     * each only when it would change something, each naming how many episodes it changes.
     *
     * The order is the one the show's page lists: season, then episode, then part, with the copies
     * of an episode folded into its row ([Series.episodes]); a second row under the same number (a
     * copy the viewer set apart) comes after the first. An episode already watched is left out of
     * the lines, so its day on the Watched list is not touched.
     *
     * Specials (season 0) are a run of their own: they are neither before the first episode nor
     * after the last, so marking from episode 3 never ticks a special and marking from a special
     * never ticks a season. A show of one episode offers nothing: its own page says Mark as watched.
     */
    fun around(series: Series, anchor: SeriesEpisode, finished: (SeriesEpisode) -> Boolean): List<Choice> {
        val special = anchor.season == SPECIALS_SEASON
        val run = series.episodes.filter { (it.season == SPECIALS_SEASON) == special }
        if (run.size < 2) return emptyList()
        val at = run.indexOfFirst { it.item.id == anchor.item.id }.takeIf { it >= 0 } ?: run.indexOfFirst { it.sameAs(anchor) }
        if (at < 0) return emptyList()
        val before = run.subList(0, at).filterNot(finished)
        val through = before + run[at].takeUnless(finished)?.let(::listOf).orEmpty()
        val following = run.subList(at + 1, run.size).filterNot(finished)
        return buildList {
            // "And earlier" needs something earlier to change: from the first episode it is the page's own line.
            if (before.isNotEmpty()) add(Choice(Scope.Through, true, null, through, anchor))
            if (following.isNotEmpty()) add(Choice(Scope.Following, true, null, following, anchor))
        }
    }

    /**
     * The videos to mark watched for [episodes]: one copy each, the one the list would play
     * ([pick]), since an episode counts as watched once any copy is ([SeriesEpisode.watched]).
     * Marking every copy of a show posted in three sizes would put each episode on the Watched
     * list three times.
     */
    fun toMark(episodes: List<SeriesEpisode>, pick: (SeriesEpisode) -> MediaItem): List<MediaItem> =
        episodes.map(pick).distinctBy { it.id }

    /**
     * The videos to unmark for [episodes]: every copy and every file of several episodes that holds
     * one, since any of them left marked keeps the episode ticked.
     */
    fun toUnmark(episodes: List<SeriesEpisode>): List<MediaItem> =
        episodes.flatMap { it.copies + it.alsoIn }.distinctBy { it.id }

    /** The other copies of [marked]'s episodes, which leave Watch later with them. */
    fun copiesOf(episodes: List<SeriesEpisode>, marked: List<MediaItem>): List<MediaItem> {
        val ids = marked.mapTo(HashSet()) { it.id }
        return episodes.flatMap { it.copies }.filterNot { it.id in ids }.distinctBy { it.id }
    }
}
