package com.tmplayer.data

/**
 * A folder's newest videos, exactly as a read of every member would list them, from as few reads as
 * will do (folders plan, section 3). TDLib cannot search a folder, so this starts from one search
 * over the whole account (the [Window], shared by every folder) and reads members one page at a time
 * only while the list is not yet final ([FeedMerge]).
 *
 * Pure: the caller makes the requests and feeds the answers in.
 */
object FolderFeed {

    /** Videos a folder's Home row shows. */
    const val ROW_VIDEOS = 10

    /** What the account-wide search saw: [videos] newer than [horizon] are all there are; null is all of them. */
    class Window(val videos: List<MediaItem>, val horizon: Int?)

    /** The window from the searches' findings: only what every search was read back past is kept. */
    fun window(videos: List<MediaItem>, answers: List<RecentHorizon.Answer>): Window {
        val horizon = horizon(answers)
        return Window(videos.filter { RecentHorizon.settled(it.date, horizon) }, horizon)
    }

    /**
     * [RecentHorizon.horizon], except that a search which found nothing yet has more to give was read
     * back to nowhere: then nothing is known, and every member is read itself.
     */
    fun horizon(answers: List<RecentHorizon.Answer>): Int? =
        if (answers.any { it.more && it.dates.isEmpty() }) Int.MAX_VALUE else RecentHorizon.horizon(answers)

    /** One folder's read so far: a lane for each member, what was found, and the pages asked for. */
    data class State(val lanes: List<FeedLane>, val videos: List<MediaItem>, val reads: Int = 0)

    /**
     * Where reading [members] starts. A member can hold nothing unseen that is newer than the window's
     * horizon, nor newer than its last message ([lastDates], absent when not known).
     */
    fun start(members: List<Long>, lastDates: Map<Long, Int>, window: Window): State {
        val ids = members.toSet()
        val horizon = window.horizon
        val lanes = ids.map { id ->
            val oldest = horizon?.let { minOf(lastDates[id] ?: Int.MAX_VALUE, it) }
            FeedLane(chatId = id, oldest = oldest, done = horizon == null)
        }
        return State(lanes, window.videos.filter { it.chatId in ids })
    }

    /**
     * The member to read a page of next, or null when the list is as far as it goes: [wanted] videos
     * are final, every member is read to its end, or [cap] pages were asked for.
     */
    fun next(state: State, wanted: Int, cap: Int): FeedLane? {
        if (state.reads >= cap) return null
        if (FeedMerge.settled(state.videos, state.lanes).size >= wanted) return null
        return FeedMerge.next(state.lanes)
    }

    /**
     * [state] after [chatId]'s [page]. A page another row already asked for costs nothing, so it is
     * fed with [counted] false and stays outside the cap.
     */
    fun read(state: State, chatId: Long, page: MediaPage, counted: Boolean = true): State = State(
        lanes = FeedMerge.advance(state.lanes, chatId, page),
        videos = state.videos + page.items,
        reads = state.reads + if (counted) 1 else 0,
    )

    /**
     * What to show: while more will be read, only videos already in their final place, so the list
     * never jumps; once reading stops, everything found. Newest first, at most [wanted].
     */
    fun shown(state: State, wanted: Int, cap: Int): List<MediaItem> {
        val from = if (next(state, wanted, cap) == null) {
            state.videos.distinctBy { it.id }.sortedWith(FeedMerge.newestFirst)
        } else {
            FeedMerge.settled(state.videos, state.lanes)
        }
        return from.take(wanted)
    }

    /**
     * [videos], newest first, as a folder's page draws them: as a chat's grid does (a show one tile, a film's copies one),
     * and one title once across the folder's chats. Not [grouping] (a search), every episode stands on its own.
     * A tile stands where its newest video did. [unwatched] leaves out the tiles [finished] says are watched through.
     */
    fun shelf(
        videos: List<MediaItem>,
        grouping: Boolean = true,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
        unwatched: Boolean = false,
        finished: (MediaItem) -> Boolean = { false },
    ): List<ShelfEntry> {
        val arranged = if (grouping) {
            SeriesShelf.arrange(videos, corrections)
        } else {
            SeriesShelf.foldFilmCopies(videos, corrections).map { ShelfEntry.File(it) }
        }
        val once = SameTitle.dedupe(arranged)
        if (!unwatched) return once
        return VideoFiltering.filter(once, VideoFilter.Unwatched, progress = { item ->
            if (finished(item)) VideoSorting.Progress.Watched else VideoSorting.Progress.Untouched
        })
    }

    /**
     * [next] with every one of [before] still in it, newest first: a video once shown is not taken back because
     * a chat read after it might hold newer ones.
     */
    fun keeping(before: List<MediaItem>, next: List<MediaItem>, wanted: Int): List<MediaItem> =
        if (before.isEmpty()) next else (next + before).distinctBy { it.id }.sortedWith(FeedMerge.newestFirst).take(wanted)

    /**
     * [videos], newest first, as a folder's page lists them: one card a video with its other versions behind it, by
     * the rule Home and a chat's grid group with. A show is no tile here, so its episodes stand one card each.
     */
    fun cards(videos: List<MediaItem>): List<MediaItem> {
        val files = SeriesShelf.arrange(videos).flatMap { entry ->
            when (entry) {
                is ShelfEntry.File -> listOf(entry.item)
                is ShelfEntry.Show ->
                    entry.series.episodes.map { if (it.copies.size > 1) it.item.copy(versions = it.copies) else it.item } +
                        entry.series.packs.map { it.item }
            }
        }
        val folded = SameTitle.dedupe(files.map { ShelfEntry.File(it) }).mapNotNull { (it as? ShelfEntry.File)?.item }
        val place = videos.withIndex().associate { (index, video) -> video.id to index }
        // A card stands where its newest version did, whichever version leads it.
        return folded.sortedBy { card -> card.versions.ifEmpty { listOf(card) }.minOf { place[it.id] ?: Int.MAX_VALUE } }
    }
}
