package com.tmplayer.data

/**
 * Search suggestions as you type (SRCH, 2026-12-06): up to [MAX] names the viewer already has,
 * from this device alone, so they show with the first letters and nothing is asked of Telegram or
 * anyone else. The names are the viewer's recent searches and the titles of the videos the app has
 * loaded (chat listings, Continue watching, downloads).
 *
 * Pure and bounded: at most [MAX_CANDIDATES] names are looked at, each cut to [MAX_NAME]
 * characters, so a huge account or a garbage name costs the same as a small one.
 */
object SearchSuggestions {

    /** Suggestions shown at once. */
    const val MAX = 5

    /** Names looked at per letter typed. */
    const val MAX_CANDIDATES = 4_000

    /** The longest name kept: longer than any real title. */
    const val MAX_NAME = 120

    /**
     * Up to [limit] of [history] and [titles] that answer [typed], best first: a name that starts
     * with the words before one that only holds them, then one [Fuzzy] forgives (a typo, an
     * accent, dots for spaces); a recent search before a title on a tie. Never the words as typed,
     * never the same name twice in two spellings ([Fuzzy.normalize] decides), nothing for an
     * empty or one letter query (one CJK character is a word, so it counts).
     */
    fun suggest(typed: String, titles: List<String>, history: List<String>, limit: Int = MAX): List<String> {
        val words = GlobalSearch.clean(typed)
        if (!GlobalSearch.searchable(words) || limit <= 0) return emptyList()
        val wanted = Fuzzy.normalize(words)
        if (wanted.isEmpty()) return emptyList()
        class Scored(val name: String, val rank: Int, val fromHistory: Boolean, val order: Int)
        val seen = HashSet<String>()
        seen += wanted
        val scored = ArrayList<Scored>()
        var order = 0
        val candidates = history.asSequence().map { it to true } + titles.asSequence().map { it to false }
        for ((raw, fromHistory) in candidates.take(MAX_CANDIDATES)) {
            val name = raw.trim().take(MAX_NAME).trim()
            if (name.isEmpty()) continue
            val key = Fuzzy.normalize(name)
            if (key.isEmpty() || !seen.add(key)) continue
            val rank = when {
                key.startsWith(wanted) -> 3
                key.split(' ').any { it.startsWith(wanted) } || key.contains(wanted) -> 2
                Fuzzy.score(name, words) > 0 -> 1
                else -> 0
            }
            if (rank > 0) scored += Scored(name, rank, fromHistory, order++)
        }
        return scored
            .sortedWith(compareByDescending<Scored> { it.rank }.thenByDescending { it.fromHistory }.thenBy { it.order })
            .take(limit)
            .map { it.name }
    }

    /**
     * Up to [max] distinct matched titles (e.g. from TMDB, never raw file names) for the rotating
     * search placeholder (T3.53). Returns empty when none are usable.
     */
    fun rotatingExamples(matchedTitles: List<String>, max: Int = 3): List<String> {
        if (max <= 0 || matchedTitles.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<String>(max)
        for (raw in matchedTitles.take(MAX_CANDIDATES)) {
            val clean = raw.trim().take(MAX_NAME).trim()
            if (clean.length < 2) continue
            val key = Fuzzy.normalize(clean)
            if (key.isEmpty() || !seen.add(key)) continue
            out += clean
            if (out.size >= max) break
        }
        return out
    }

    /**
     * Browse-before-typing rows built from already-loaded Home/known items with zero extra Telegram
     * RPCs (T3.52). Respects [allowedChats] (kids lock / added chats) and never returns duplicates.
     */
    data class BrowseRows(
        val recentlyAdded: List<MediaItem> = emptyList(),
        val shows: List<ResultGroup> = emptyList(),
        val films: List<ResultGroup> = emptyList(),
    )

    fun browseRows(
        known: List<MediaItem>,
        allowedChats: Set<Long>? = null,
        limit: Int = 10,
    ): BrowseRows {
        if (known.isEmpty() || limit <= 0) return BrowseRows()
        val visible = known
            .asSequence()
            .filter { KidsLock.allows(allowedChats, it.chatId) }
            .distinctBy { it.id }
            .sortedByDescending { it.date }
            .take(MAX_CANDIDATES)
            .toList()
        if (visible.isEmpty()) return BrowseRows()
        // A video posted twice is one card, placed by its newest post and led by the recommended
        // copy with every other behind it, as in the chats and Home.
        val recentlyAdded = SameVideo.group(visible).take(limit)
            .map { ResultGroup("video:${it.first().id}", GlobalSearch.copyOrder(it)).asItem() }
        val grouped = GlobalSearch.merge(emptyList(), visible, GlobalSearch.parse(""))
        val shows = grouped.filter { it.show != null }.take(limit)
        val films = grouped.filter { GlobalSearch.isFilm(it) }.take(limit)
        return BrowseRows(recentlyAdded = recentlyAdded, shows = shows, films = films)
    }
}
