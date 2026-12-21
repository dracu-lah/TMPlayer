package com.tmplayer.data

/**
 * The "up next" cards of Continue watching: for a show whose episode the viewer finished, the
 * episode after it, so the show does not drop off Home when its last record is removed on finishing
 * ([SettingsStore] drops a finished video's resume line).
 *
 * Pure: the same answer on every platform. A card is a [ResumeRecord] at position 0 dated when the
 * show was last watched, so it folds and sorts with the real ones ([HomeRows.foldSeries]).
 *
 * No card when: the show already has a resume record (it stands for the show), the finished episode
 * was the show's last (no wrapping back to the start), the next one is in no chat read, the files
 * name no season and episode, or the viewer removed the card since they last watched the show
 * ([dismissed], by [HomeRows.seriesKeyOf], with the time it was removed).
 */
object UpNext {

    fun cards(
        shows: List<ShowReached>,
        pools: Map<String, List<MediaItem>>,
        resume: List<ResumeRecord>,
        watched: Collection<WatchedRecord>,
        dismissed: Map<String, Long> = emptyMap(),
        memo: Memo? = null,
        onShow: () -> Unit = {},
    ): List<ResumeRecord> {
        if (shows.isEmpty()) return emptyList()
        val inProgress = resume.mapNotNullTo(HashSet()) { HomeRows.seriesKeyOf(it) }
        val finishedKeys = watched.mapTo(HashSet()) { it.key }
        val chatTitles = HashMap<Long, String>()
        watched.forEach { if (it.chatTitle.isNotBlank() && it.chatId !in chatTitles) chatTitles[it.chatId] = it.chatTitle }
        resume.forEach { if (it.chatTitle.isNotBlank()) chatTitles[it.chatId] = it.chatTitle }
        val positions = resume.associate { ProgressKeys.of(it.chatId, it.messageId) to it.fraction }
        val byShow = LinkedHashMap<String, ResumeRecord>()
        for (show in shows) {
            if (show.lesson != null) continue
            // A show with a resume record stands for itself: skip the work of arranging its pool.
            if (inProgress.isNotEmpty() && HomeRows.seriesKeyOf(stand(show)) in inProgress) continue
            // A cooperative stop: the caller's coroutine, when it is one, can be cancelled between shows.
            onShow()
            val card = runCatching { next(show, pools[show.key].orEmpty(), finishedKeys, positions, chatTitles, memo) }.getOrNull() ?: continue
            val key = HomeRows.seriesKeyOf(card) ?: continue
            if (key in inProgress) continue
            if ((dismissed[key] ?: Long.MIN_VALUE) >= show.at) continue
            val held = byShow[key]
            if (held == null || card.updatedAt > held.updatedAt) byShow[key] = card
        }
        return byShow.values.toList()
    }

    /** Test hook: told each time a show's pool is really arranged (a memo miss). */
    internal var onArrange: (() -> Unit)? = null

    private fun arranged(items: List<MediaItem>, show: ShowReached): Series? = SeriesShelf.arrange(items.also { onArrange?.invoke() }).asSequence()
        .filterIsInstance<ShelfEntry.Show>().map { it.series }
        .firstOrNull { s -> s.episodes.any { e -> e.copies.any { it.id == show.item.id } || e.alsoIn.any { it.id == show.item.id } } }

    /**
     * What arranging a show's videos found, kept between passes while the videos (and the viewer's
     * corrections) stay as they were, so a pass only arranges the shows whose pool moved. Holds at
     * most [LIMIT] shows; copy on write, so passes on different threads never trip over each other.
     */
    class Memo {
        internal class Found(val series: Series?)

        @kotlin.concurrent.Volatile private var kept: Map<String, Pair<Long, Found>> = emptyMap()

        private fun fingerprint(show: ShowReached, items: List<MediaItem>): Long {
            var h = 17L * 31 + show.item.id.hashCode()
            for (item in items) {
                h = h * 31 + item.id.hashCode() * 31L + item.title.hashCode() + item.fileName.hashCode()
                h = h * 31 + item.caption.hashCode() * 31L + item.thumbnailFileId + item.onDevice.hashCode() + item.locality.hashCode()
            }
            return h * 31 + VideoCorrections.current.hashCode()
        }

        internal fun get(show: ShowReached, items: List<MediaItem>): Found? =
            kept[show.key]?.takeIf { it.first == fingerprint(show, items) }?.second

        internal fun put(show: ShowReached, items: List<MediaItem>, found: Found) {
            val print = fingerprint(show, items)
            val now = kept
            if (now[show.key]?.first == print) return
            val next = LinkedHashMap(now)
            next.remove(show.key)
            next[show.key] = print to found
            while (next.size > LIMIT) next.remove(next.keys.first())
            kept = next
        }

        companion object { const val LIMIT = 32 }
    }

    /** The show's furthest episode as the record that would stand for it, only to ask its series key. */
    private fun stand(show: ShowReached) = ResumeRecord(
        chatId = show.item.chatId,
        messageId = show.item.messageId,
        fileId = show.item.fileId,
        title = show.item.title,
        chatTitle = "",
        sizeBytes = show.item.sizeBytes,
        durationSec = show.item.durationSec,
        positionMs = 0L,
        durationMs = 0L,
        updatedAt = show.at,
        fileName = show.item.fileName.ifBlank { null },
        caption = show.item.caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() },
    )

    private fun next(
        show: ShowReached,
        pool: List<MediaItem>,
        finishedKeys: Set<String>,
        positions: Map<String, Float>,
        chatTitles: Map<Long, String>,
        memo: Memo?,
    ): ResumeRecord? {
        val items = (pool.filter { it.chatId == show.chatId } + show.item).distinctBy { it.id }
        fun finished(item: MediaItem) = item.id == show.item.id || ProgressKeys.of(item.chatId, item.messageId) in finishedKeys
        val series = (memo?.get(show, items) ?: Memo.Found(arranged(items, show))).also { memo?.put(show, items, it) }.series
            ?: return null
        val reached = series.episodes.firstOrNull { e -> e.copies.any { it.id == show.item.id } || e.alsoIn.any { it.id == show.item.id } }
            ?: return null
        if (!reached.watched(::finished)) return null
        val next = SeriesShelf.progress(series, ::finished) { positions[ProgressKeys.of(it.chatId, it.messageId)] ?: 0f }.next ?: return null
        // After the one finished, never a wrap to the start; and never the specials of season 0.
        if (next.season <= 0) return null
        if (compareValuesBy(next, reached, { it.season }, { it.episode }, { it.part }) <= 0) return null
        val item = next.item
        return ResumeRecord(
            chatId = item.chatId,
            messageId = item.messageId,
            fileId = item.fileId,
            title = item.title,
            chatTitle = chatTitles[item.chatId].orEmpty(),
            sizeBytes = item.sizeBytes,
            durationSec = item.durationSec,
            positionMs = 0L,
            durationMs = item.durationSec.toLong() * 1_000L,
            updatedAt = show.at,
            fileName = item.fileName.ifBlank { null },
            caption = item.caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() },
        )
    }
}

/** How the removed up next cards are kept: "time|show key" lines, the newest [LIMIT] of them. */
object UpNextDismissals {
    const val LIMIT = 200

    fun decode(lines: Set<String>?): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (line in lines.orEmpty()) {
            val at = line.substringBefore('|').toLongOrNull() ?: continue
            val key = line.substringAfter('|', "").takeIf { it.isNotEmpty() } ?: continue
            if (at > (out[key] ?: Long.MIN_VALUE)) out[key] = at
        }
        return out
    }

    fun encode(dismissed: Map<String, Long>): Set<String> =
        dismissed.entries.sortedByDescending { it.value }.take(LIMIT).mapTo(LinkedHashSet()) { "${it.value}|${it.key}" }
}
