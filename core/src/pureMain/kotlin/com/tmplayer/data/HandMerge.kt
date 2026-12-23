package com.tmplayer.data

/**
 * "Same video as..." and its undo: which cards a video can be joined with, and what joining and
 * splitting write. A correction like any other ([VideoCorrection.same]), so it is kept per account,
 * backed up and synced with them.
 */
object HandMerge {

    /** Whether "Same video as..." is offered for [item]: a video that is no episode and no extra. */
    fun offered(item: MediaItem): Boolean {
        val name = SeriesShelf.episodeOf(item)
        return item.extra == null && name.extra == null && !name.isSeries
    }

    /** What to search a chat for: the longest word of [item]'s title, else the title. */
    fun query(item: MediaItem): String {
        val title = SeriesShelf.episodeOf(item).title.ifBlank { item.title }
        return title.split(' ').filter { it.length >= MIN_WORD }.maxByOrNull { it.length } ?: title
    }

    /** [candidates] from a search of the item's chat, [PAGES] pages at most; [page] answers one page for a query. */
    suspend fun find(item: MediaItem, page: suspend (query: String, cursors: MediaCursors) -> MediaPage?): List<MediaItem> {
        val query = query(item)
        val found = ArrayList<MediaItem>()
        var cursors = MediaCursors()
        for (read in 0 until PAGES) {
            val next = page(query, cursors) ?: break
            found += next.items
            if (next.endReached || next.cursors.allDone || next.cursors == cursors) break
            cursors = next.cursors
        }
        return candidates(item, found)
    }

    /** The cards among [found] with a name like [item]'s, its own files left out. */
    fun candidates(item: MediaItem, found: List<MediaItem>): List<MediaItem> {
        val own = VideoCorrections.filesOf(item).mapTo(HashSet()) { it.id }
        val words = wordsOf(item)
        if (words.isEmpty()) return emptyList()
        return SeriesShelf.foldFilmCopies(found.distinctBy { it.id }).filter { other ->
            if (!offered(other) || other.sensitive != item.sensitive) return@filter false
            if (VideoCorrections.filesOf(other).any { it.id in own }) return@filter false
            val theirs = wordsOf(other)
            theirs.isNotEmpty() && (
                words.joinToString("") == theirs.joinToString("") ||
                    words.zip(theirs).all { (a, b) -> a == b } ||
                    words.any { it.length >= MIN_WORD && it in theirs }
                )
        }.take(MOST)
    }

    /** Joins [other]'s card into [item]'s: every file of both gets one token. */
    suspend fun join(item: MediaItem, other: MediaItem, correct: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit) {
        val files = VideoCorrections.filesOf(item) + VideoCorrections.filesOf(other)
        val held = VideoCorrections.current
        val token = files.firstNotNullOfOrNull { held[it.id]?.same } ?: item.id
        correct(files) { it.copy(same = token, separate = false) }
    }

    /**
     * "Not the same video" on [item]'s card. Files joined by hand come apart first. A card the
     * names merged across years gives each year its own card again; a card of one year sets [item]
     * apart from its copies.
     */
    suspend fun split(item: MediaItem, correct: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit) {
        val files = VideoCorrections.filesOf(item)
        val held = VideoCorrections.current
        val joined = files.any { held[it.id]?.same != null }
        if (joined) correct(files) { it.copy(same = null) }
        val now = held + files.mapNotNull { file -> held[file.id]?.let { file.id to it.copy(same = null) } }
        val alone = files.map { it.copy(versions = emptyList(), parts = emptyList()).keptReads(it) }
        val cards = SameVideo.group(alone, now).size
        if (joined && cards > 1) return
        // Only where the years are what holds the card together does keeping them apart do anything.
        val apart = now + files.map { it.id to (now[it.id] ?: VideoCorrection()).copy(unmerged = true) }
        if (SameVideo.group(alone, apart).size > cards) {
            correct(files) { it.copy(unmerged = true) }
        } else {
            correct(listOf(item)) { it.copy(separate = true) }
        }
    }

    /** "Group with its copies again": undoes what [split] wrote on [item]'s card. */
    suspend fun rejoin(item: MediaItem, correct: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit) =
        correct(VideoCorrections.filesOf(item)) { it.copy(separate = false, unmerged = false) }

    private fun wordsOf(item: MediaItem): List<String> =
        SeriesShelf.foldAccents(SeriesShelf.episodeOf(item).titleKey).split(' ').filter { it.isNotEmpty() }

    private const val MIN_WORD = 4
    private const val MOST = 30
    private const val PAGES = 3
}
