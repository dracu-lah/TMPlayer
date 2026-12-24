package com.tmplayer.data

/**
 * A show's Mark as watched and Mark as unwatched (HX20), the same on the phone, the television and
 * the desktop: one [ShowMarks.Choice], written in one edit of each store however many episodes it
 * covers.
 *
 * Marking watched forgets the saved places of those episodes, as marking one video does, so the
 * show leaves Continue watching; marking unwatched takes the marks and the places both, so the
 * show starts again from its first episode rather than from one still part way.
 */
object ShowEdits {

    /**
     * [apply] for a Mark as watched, with the [HistoryUndo] that puts it back (HX108): the saved
     * places it forgot (the episode in progress among them), the Watch later lines it crossed off,
     * and the marks it wrote, only those it wrote itself, so an episode that was marked in the
     * meantime keeps its day when the others are undone. One write for the marks however many
     * episodes there are. Null undo when nothing changed (every episode was already watched).
     * An undo of marks that never synced still notes a removal for each ([WatchedStore.markUnwatchedMany]):
     * pruned to its cap, so not a cost at any real show size.
     */
    suspend fun applyWatched(
        settings: SettingsStore,
        watched: WatchedStore,
        choice: ShowMarks.Choice,
        chatTitle: String,
        now: Long,
        pick: (SeriesEpisode) -> MediaItem = { it.item },
    ): Pair<Int, HistoryUndo?> {
        if (!choice.watched || choice.episodes.isEmpty()) return apply(settings, watched, choice, chatTitle, now, pick) to null
        val items = ShowMarks.toMark(choice.episodes, pick)
        val every = ShowMarks.toUnmark(choice.episodes)
        val ids = every.map { ProgressKeys.of(it.chatId, it.messageId) }
        val already = watched.markedAmong(items.map { ProgressKeys.of(it.chatId, it.messageId) })
        val later = watched.watchLater.take(ids)
        val resume = settings.takeResume(ids)
        val noted = HistoryEdits.noteUnstored(settings, ids, resume, now)
        val records = items.mapIndexed { index, item ->
            WatchedRecord.of(item, chatTitle, now - (items.size - 1 - index), manual = true)
        }
        watched.markAllWatched(records, ShowMarks.copiesOf(choice.episodes, items))
        HistoryEdits.pushLater(settings, resume.isNotEmpty())
        val written = items.filter { ProgressKeys.of(it.chatId, it.messageId) !in already }.map { it.chatId to it.messageId }
        val undo = HistoryUndo(resume, emptyList(), later, choice.count, written, noted = noted)
        return choice.count to undo.takeUnless { it.isEmpty }
    }

    /**
     * Applies [choice]. [pick] is the copy of an episode the list would play ([ShowMarks.toMark]),
     * [chatTitle] the show's chat for the Watched list, [now] the time the marks get. Returns how
     * many episodes changed.
     */
    suspend fun apply(
        settings: SettingsStore,
        watched: WatchedStore,
        choice: ShowMarks.Choice,
        chatTitle: String,
        now: Long,
        pick: (SeriesEpisode) -> MediaItem = { it.item },
    ): Int {
        if (choice.episodes.isEmpty()) return 0
        if (choice.watched) {
            val items = ShowMarks.toMark(choice.episodes, pick)
            // A moment apart in watching order, so the Watched list keeps the episodes in it.
            val records = items.mapIndexed { index, item ->
                WatchedRecord.of(item, chatTitle, now - (items.size - 1 - index), manual = true)
            }
            watched.markAllWatched(records, ShowMarks.copiesOf(choice.episodes, items))
            val ids = ShowMarks.toUnmark(choice.episodes).map { ProgressKeys.of(it.chatId, it.messageId) }
            val resume = settings.takeResume(ids)
            HistoryEdits.noteUnstored(settings, ids, resume, now)
            HistoryEdits.pushLater(settings, resume.isNotEmpty())
        } else {
            // Or the episode before them comes back as an up next card.
            settings.dismissUpNext(choice.episodes.flatMap { it.copies }.mapNotNull { HomeRows.seriesKeyOf(it) }.distinct(), now)
            val ids = ShowMarks.toUnmark(choice.episodes).map { ProgressKeys.of(it.chatId, it.messageId) }
            watched.takeMarks(ids)
            val resume = settings.takeResume(ids)
            HistoryEdits.noteUnstored(settings, ids, resume, now)
            HistoryEdits.pushLater(settings, resume.isNotEmpty())
        }
        return choice.count
    }
}
