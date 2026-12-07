package com.tmplayer.data

/**
 * What [HomeCache] keeps and when it is believed (UX2, 2026-12-06): the pure rules, apart from the
 * file, so each is pinned by a test and the same on every platform.
 *
 * The cache is Home's own first screen (the rows of the last run, drawn before Telegram answers),
 * so it holds what the first screen needs and no more: the first rows whole, the deeper rows only
 * as far as their first cards, a bounded Recently added and a bounded set of carousel pictures.
 * A huge account (3,000 chats, 100,000 videos) writes the same few hundred cards as a small one,
 * which keeps the read at start-up short on the slowest TV stick.
 */
object HomeCacheRules {

    /** Rows drawn from the first answers (HomeViewModel.EAGER_CHATS): kept whole, as Home holds them. */
    const val WHOLE_ROWS = 8

    /** A row past the first ones keeps this many cards: its first screen, then the refresh brings the rest. */
    const val DEEP_ROW_CARDS = 12

    /** A whole row keeps at most this many (HomeViewModel.ROW_KEEP is 60). */
    const val WHOLE_ROW_CARDS = 60

    /** Recently added and the carousel's pictures. */
    const val RECENT_CARDS = 60
    const val ART_CARDS = 40

    /**
     * [snapshot] cut to what the first screen needs. A row cut short is marked partial, so Home
     * knows the chat has more and the refresh reads on. The rows keep Home's order: the chats of
     * [HomeCache.Snapshot.chats] first, then any others in the order they were stored.
     *
     * An empty row, or an empty Recently added, is not kept: on the next start it would read as
     * Telegram's answer before Telegram was asked, and Home said "Nothing to show" at once. Left
     * out, that row waits for this run's answer like any other (Mi TV, 2026-12-07).
     */
    fun capped(snapshot: HomeCache.Snapshot): HomeCache.Snapshot {
        val order = snapshot.chats.map { it.id }
        val rank = HashMap<Long, Int>(order.size * 2)
        order.forEachIndexed { index, id -> rank.putIfAbsent(id, index) }
        val ordered = snapshot.loaded.entries.filter { it.value.isNotEmpty() }.sortedBy { rank[it.key] ?: Int.MAX_VALUE }
        val cut = LinkedHashSet<Long>()
        val loaded = LinkedHashMap<Long, List<MediaItem>>()
        ordered.forEachIndexed { index, (chatId, items) ->
            val room = if (index < WHOLE_ROWS) WHOLE_ROW_CARDS else DEEP_ROW_CARDS
            if (items.size > room) cut += chatId
            loaded[chatId] = if (items.size > room) items.take(room) else items
        }
        val recent = snapshot.recent?.takeIf { it.isNotEmpty() }?.take(RECENT_CARDS)
        val art = if (snapshot.art.size > ART_CARDS) snapshot.art.entries.take(ART_CARDS).associate { it.key to it.value } else snapshot.art
        val unchanged = cut.isEmpty() && recent == snapshot.recent && art === snapshot.art && ordered.map { it.key } == snapshot.loaded.keys.toList()
        if (unchanged) return snapshot
        val empty = snapshot.loaded.keys - loaded.keys
        return snapshot.copy(loaded = loaded, recent = recent, partial = snapshot.partial - empty + cut, art = art)
    }

    /**
     * Whether a snapshot written at [savedAt] is younger than [staleMs], so Home need not ask again
     * at once. A clock set back (a saved time after [now]) or never set (0) is not believed:
     * the wall clock moved, so Home asks again.
     */
    fun isFresh(savedAt: Long, now: Long, staleMs: Long): Boolean = savedAt > 0 && now - savedAt in 0 until staleMs

    /**
     * The rows with the viewer's current size limits applied ([keep]), as a live row has them: a
     * limit changed since the rows were written takes effect on the cached rows too (Hide small
     * clips raised after the last run must not show the small clips again for the first
     * seconds). The same map comes back when nothing is cut, so a state holding it does not change.
     */
    fun <K> within(rows: Map<K, List<MediaItem>>, keep: (MediaItem) -> Boolean): Map<K, List<MediaItem>> {
        var cut = false
        val kept = rows.mapValues { (_, items) ->
            val now = items.filter(keep)
            if (now.size != items.size) cut = true
            if (now.size == items.size) items else now
        }
        return if (cut) kept else rows
    }

    /** [within] for one list (Recently added); null stays null. */
    fun within(items: List<MediaItem>?, keep: (MediaItem) -> Boolean): List<MediaItem>? =
        items?.let { all -> all.filter(keep).let { now -> if (now.size == all.size) all else now } }
}
