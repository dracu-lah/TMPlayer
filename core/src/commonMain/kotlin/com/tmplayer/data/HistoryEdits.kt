package com.tmplayer.data

import kotlinx.coroutines.flow.first

/**
 * What one Remove from history (or Clear history, or Remove from Watch later) took, kept so
 * Undo puts exactly that back: the places as stored, the watched ticks and the Watch later lines.
 * [count] is how many cards went, for the line that says so.
 */
class HistoryUndo internal constructor(
    internal val resume: Map<String, Any>,
    internal val marks: List<WatchedRecord>,
    internal val later: List<WatchLaterRecord>,
    val count: Int,
    /** The videos (chat id, message id) a Mark as watched ticked, which Undo unticks again. */
    internal val marked: List<Pair<Long, Long>> = emptyList(),
    /** The shows whose up next card this removal took, each with when it was removed before. */
    internal val dismissed: Map<String, Long?> = emptyMap(),
    /** The videos a Mark as watched noted as removed for the other devices, which Undo forgets. */
    internal val noted: List<String> = emptyList(),
) {
    /** Nothing was there to take, as when the same card is removed twice. */
    val isEmpty: Boolean get() = resume.isEmpty() && marks.isEmpty() && later.isEmpty() && marked.isEmpty() && dismissed.isEmpty()
}

/**
 * History's one removal, the same on every platform (user, 2026-10-27): "Remove from history" takes
 * a video out of Continue watching and off the Watched list together, so nobody meets two actions
 * that sound alike, and "Clear history" does that for every card. Each hands back a [HistoryUndo].
 *
 * With resume across devices on ([ResumeSync]) the change is pushed a little later, so the other
 * devices drop it too and it does not come back on the next sync; an Undo before then is pushed
 * the same way.
 */
object HistoryEdits {

    /** Every copy a Continue watching card stands for ([HomeRows.foldCopies]), by [ProgressKeys]. */
    fun idsOf(card: ResumeRecord, all: List<ResumeRecord>): List<String> =
        HomeRows.copiesOf(card, all).map { ProgressKeys.of(it.chatId, it.messageId) }

    /** Every copy a Watched card stands for ([HomeRows.foldWatched]). */
    fun idsOf(card: WatchedRecord, all: List<WatchedRecord>): List<String> {
        val item = HomeRows.watchedItem(card, all)
        return (listOf(item) + item.versions).map { ProgressKeys.of(it.chatId, it.messageId) }.distinct()
    }

    /** One video and every copy of it, from its page or hold menu. */
    fun idsOf(item: MediaItem): List<String> =
        (listOf(item) + item.versions).map { ProgressKeys.of(it.chatId, it.messageId) }.distinct()

    /** Remove from history for the videos [ids] name: their places and their watched ticks. */
    suspend fun remove(settings: SettingsStore, watched: WatchedStore, ids: Collection<String>, count: Int): HistoryUndo {
        val resume = settings.takeResume(ids)
        // Also with no place here (an up next card, a mark): another device may hold one.
        val noted = noteUnstored(settings, ids, resume, System.currentTimeMillis())
        val marks = watched.takeMarks(ids)
        pushLater(settings, resume.isNotEmpty() || marks.isNotEmpty())
        com.tmplayer.platform.Logger.i("Continue", "removed: places=${resume.keys.count { it.startsWith("resume_") }} marks=${marks.size}")
        return HistoryUndo(resume, marks, emptyList(), count, noted = noted)
    }

    /**
     * Every in-progress episode of the show a Continue watching card stands for
     * ([HomeRows.foldSeries]), with their copies; just [idsOf] for a film or a video that names no
     * show. A card that left only its own episode brought the show straight back through the next
     * one in progress (TV report, 1.29.0: "a deleted show comes back").
     */
    private fun showIdsOf(card: ResumeRecord, all: List<ResumeRecord>): List<String> {
        val show = HomeRows.seriesKeyOf(card) ?: return idsOf(card, all)
        val episodes = all.filter { HomeRows.seriesKeyOf(it) == show }
        return (listOf(card) + episodes).flatMap { idsOf(it, all) }.distinct()
    }

    /** Remove from history for Continue watching cards, each with the copies and the show's other episodes folded into it. */
    suspend fun removeContinueCards(settings: SettingsStore, watched: WatchedStore, cards: List<ResumeRecord>): HistoryUndo {
        if (cards.isEmpty()) return HistoryUndo(emptyMap(), emptyList(), emptyList(), 0)
        val all = settings.continueWatching.first()
        // An up next card has no stored place to take: the show's removal is remembered instead, until it is watched again.
        val dismissed = dismiss(settings, watched, all, cards.mapNotNull { HomeRows.seriesKeyOf(it) })
        return remove(settings, watched, cards.flatMap { showIdsOf(it, all) }.distinct(), cards.size).with(settings, dismissed)
    }

    private suspend fun HistoryUndo.with(settings: SettingsStore, dismissed: Map<String, Long?>): HistoryUndo {
        pushLater(settings, dismissed.isNotEmpty())
        return HistoryUndo(resume, marks, later, count, marked, dismissed, noted)
    }

    /**
     * Takes the up next cards of [shows] off Continue watching. Answers, for [HistoryUndo], the ones
     * that had not been removed since the show was last watched, so a second Remove takes nothing.
     */
    private suspend fun dismiss(
        settings: SettingsStore,
        watched: WatchedStore,
        continuing: List<ResumeRecord>,
        shows: List<String>,
    ): Map<String, Long?> {
        if (shows.isEmpty()) return emptyMap()
        val before = settings.upNextDismissed.first()
        val marks = watched.history.first()
        val changed = shows.distinct().filter { show ->
            val removed = before[show] ?: return@filter true
            val touched = continuing.filter { HomeRows.seriesKeyOf(it) == show }.map { it.updatedAt } +
                marks.filter { HomeRows.seriesKeyOf(it.toMediaItem()) == show }.map { it.watchedAt }
            touched.any { it > removed }
        }
        settings.dismissUpNext(shows.distinct())
        return changed.associateWith { before[it] }
    }

    /** Remove from history for Watched cards, each with the copies folded into it. */
    suspend fun removeWatchedCards(settings: SettingsStore, watched: WatchedStore, cards: List<WatchedRecord>): HistoryUndo {
        if (cards.isEmpty()) return HistoryUndo(emptyMap(), emptyList(), emptyList(), 0)
        val all = watched.history.first()
        return remove(settings, watched, cards.flatMap { idsOf(it, all) }.distinct(), cards.size)
    }

    /**
     * Remove from history for [item] from its page or menu: its own copies, and the copies of it
     * Continue watching folded into its card, so none comes back in its place. An episode takes its
     * show off Continue watching as its card would ([removeContinueCards]): the other episodes begun,
     * and the up next card that would bring this one straight back.
     */
    suspend fun removeVideo(settings: SettingsStore, watched: WatchedStore, item: MediaItem): HistoryUndo {
        val continuing = settings.continueWatching.first()
        val card = continuing.firstOrNull { it.chatId == item.chatId && it.messageId == item.messageId }
        val show = HomeRows.seriesKeyOf(item)
        val episodes = if (show == null) emptyList() else continuing.filter { HomeRows.seriesKeyOf(it) == show }
        val ids = idsOf(item) + (listOfNotNull(card) + episodes).flatMap { idsOf(it, continuing) }
        val dismissed = dismiss(settings, watched, continuing, listOfNotNull(show))
        return remove(settings, watched, ids.distinct(), 1).with(settings, dismissed)
    }

    /**
     * Clear history: every card on Continue watching and on Watched. Only what the lists show, so
     * the kids lock's hidden chats keep theirs. Watch later is a list of plans, not history, and stays.
     */
    suspend fun clear(settings: SettingsStore, watched: WatchedStore): HistoryUndo {
        val continuing = settings.continueWatching.first()
        val finished = watched.history.first()
        val ids = continuing.map { ProgressKeys.of(it.chatId, it.messageId) } + finished.map { it.key }
        val count = HomeRows.foldCopies(continuing).size + HomeRows.foldWatched(finished).size
        return remove(settings, watched, ids.distinct(), count)
    }

    /**
     * Mark as watched for [item] and every copy of it: ticked on the Watched list, off Watch later,
     * and its place forgotten, so it leaves Continue watching. What that took (the place as stored,
     * the earlier tick, the Watch later lines) is handed back as a [HistoryUndo], so Undo puts the
     * exact place back and takes the new tick off. The copies Continue watching folded into
     * [item]'s card lose their places too, as with Remove from history.
     */
    suspend fun markWatched(
        settings: SettingsStore,
        watched: WatchedStore,
        item: MediaItem,
        chatTitle: String,
        now: Long = System.currentTimeMillis(),
    ): HistoryUndo {
        val continuing = settings.continueWatching.first()
        val card = continuing.firstOrNull { it.chatId == item.chatId && it.messageId == item.messageId }
        val own = idsOf(item)
        val resume = settings.takeResume((own + (card?.let { idsOf(it, continuing) } ?: emptyList())).distinct())
        // Also with no place here: another device may hold one.
        val noted = noteUnstored(settings, own, resume, now)
        val later = watched.watchLater.take(own)
        val earlier = watched.takeMarks(own)
        watched.markWatched(WatchedRecord.of(item, chatTitle, now, manual = true), copies = item.versions)
        pushLater(settings, true)
        val marked = (listOf(item) + item.versions).map { it.chatId to it.messageId }.distinct()
        return HistoryUndo(resume, earlier, later, 1, marked, noted = noted)
    }

    /**
     * Mark as watched for many videos at once (a chat's selection, GitHub 59): one write for the ticks,
     * each taken off Watch later with its copies, every place forgotten so they leave Continue
     * watching. Only the ticks written here are taken off again by Undo, so a video that was already
     * watched keeps its day.
     */
    suspend fun markManyWatched(
        settings: SettingsStore,
        watched: WatchedStore,
        items: List<MediaItem>,
        chatTitle: String,
        now: Long = System.currentTimeMillis(),
    ): HistoryUndo = markManyWatched(settings, watched, items, titleOf = { chatTitle }, now)

    /** [markManyWatched] for ticks of several chats: each record gets its own chat's name, under one Undo. */
    suspend fun markManyWatched(
        settings: SettingsStore,
        watched: WatchedStore,
        items: List<MediaItem>,
        titleOf: (MediaItem) -> String,
        now: Long = System.currentTimeMillis(),
    ): HistoryUndo {
        val videos = items.distinctBy { it.chatId to it.messageId }
        if (videos.isEmpty()) return HistoryUndo(emptyMap(), emptyList(), emptyList(), 0)
        val every = videos.flatMap { idsOf(it) }.distinct()
        val already = watched.markedAmong(every)
        val later = watched.watchLater.take(every)
        val resume = settings.takeResume(every)
        // A moment apart, so the Watched list keeps the selection's order.
        val records = videos.mapIndexed { index, item ->
            WatchedRecord.of(item, titleOf(item), now - (videos.size - 1 - index), manual = true)
        }
        val noted = noteUnstored(settings, every, resume, now)
        watched.markAllWatched(records, videos.flatMap { it.versions })
        // The marks alone end the other devices' places (SyncDocuments.merge).
        pushLater(settings, true)
        val written = videos.flatMap { listOf(it) + it.versions }
            .filter { ProgressKeys.of(it.chatId, it.messageId) !in already }
            .map { it.chatId to it.messageId }.distinct()
        return HistoryUndo(resume, emptyList(), later, videos.size, written, noted = noted)
    }

    /** Mark as unwatched for many videos at once: the ticks off, on every copy, in one write. */
    suspend fun markManyUnwatched(watched: WatchedStore, items: List<MediaItem>) {
        watched.markUnwatchedMany(items.flatMap { listOf(it) + it.versions }.map { it.chatId to it.messageId })
    }

    /** Takes [ids] off Watch later. */
    suspend fun removeLater(watched: WatchedStore, ids: Collection<String>, count: Int): HistoryUndo =
        HistoryUndo(emptyMap(), emptyList(), watched.watchLater.take(ids), count)

    /** Empties Watch later, as the list shows it. */
    suspend fun clearLater(watched: WatchedStore): HistoryUndo {
        val all = watched.watchLater.items.first()
        return removeLater(watched, all.map { it.id }, all.size)
    }

    /**
     * Puts back what [undo] took. Safe to call twice: what is there already stays.
     *
     * An entry whose removal a sync has already written is dated now, or the file's removal takes it
     * again; the dates keep the old order. One whose removal has not gone out keeps its date and the
     * removal is withdrawn, so it never beats another device's newer one.
     */
    suspend fun undo(settings: SettingsStore, watched: WatchedStore, undo: HistoryUndo) {
        ResumeSync.betweenRuns {
            val syncOn = settings.resumeSyncNow()
            val syncedAt = if (syncOn) settings.resumeSyncBaseNow().at else 0L
            val notes = settings.rawEntries()
            val marks = watched.rawEntries()
            fun pushed(entries: Map<String, Any>, name: String) = (entries[name] as? Long)?.let { it <= syncedAt } == true
            // Every entry to date again, by its stored name, with the date it had.
            val old = buildMap<String, Long> {
                for ((name, value) in undo.resume) {
                    val id = if (name.startsWith("meta_")) name.removePrefix("meta_") else continue
                    if (!pushed(notes, SyncDocuments.RESUME_REMOVAL_PREFIX + id)) continue
                    put(name, ResumeRecord.updatedAtOf(value as? String) ?: continue)
                }
                for (m in undo.marks) if (pushed(marks, SyncDocuments.WATCHED_REMOVAL_PREFIX + m.key)) put("w" + m.key, m.watchedAt)
                for (l in undo.later) if (pushed(marks, SyncDocuments.LATER_REMOVAL_PREFIX + l.id)) put("l" + l.id, l.addedAt)
            }
            val from = maxOf(System.currentTimeMillis() - old.size, syncedAt) + 1
            val stamps = old.entries.sortedBy { it.value }.withIndex().associate { (i, e) -> e.key to from + i }
            // A tick Mark as watched made goes first, so the tick it replaced (if any) goes back after.
            // One no sync has written takes its removal note with it: there is nothing to take back.
            val unsent = if (syncOn) {
                val made = undo.marked.mapTo(HashSet()) { ProgressKeys.of(it.first, it.second) }
                watched.history.first().filter { it.key in made && it.watchedAt > syncedAt }.map { it.key }
            } else {
                emptyList()
            }
            watched.markUnwatchedMany(undo.marked)
            watched.forgetWatchedRemovals(unsent)
            settings.forgetResumeRemovals(undo.noted)
            settings.putBackResume(undo.resume, stamps)
            watched.putBackMarks(undo.marks.map { m -> stamps["w" + m.key]?.let { m.copy(watchedAt = it) } ?: m })
            watched.watchLater.putBack(undo.later.map { l -> stamps["l" + l.id]?.let { l.copy(addedAt = it) } ?: l })
            settings.restoreUpNextDismissals(undo.dismissed)
        }
        pushLater(settings, !undo.isEmpty)
    }

    /**
     * Once per profile: places left behind by a finish (before 1.29.13). A watched video loses a
     * place no newer than its mark; one saved after the mark is a rewatch and stays. The removal is
     * dated just after the place itself, so another device's newer, not yet synced one survives.
     */
    suspend fun tidyFinished(settings: SettingsStore, watched: WatchedStore) {
        if (settings.finishedPlacesTidied()) return
        val marks = watched.history.first().associateBy { it.key }
        val stale = settings.continueWatching.first()
            .associateBy { ProgressKeys.of(it.chatId, it.messageId) }
            .filter { (key, record) -> record.updatedAt <= (marks[key]?.watchedAt ?: Long.MIN_VALUE) }
        val taken = settings.takeResume(stale.keys, stale.mapValues { it.value.updatedAt + 1 })
        // Out of the base, or the next sync dates the removal after the last one instead.
        if (stale.isNotEmpty()) {
            val base = settings.resumeSyncBaseNow()
            settings.setResumeSyncBase(base.copy(resumeKeys = base.resumeKeys - stale.keys))
        }
        pushLater(settings, taken.isNotEmpty())
        settings.setFinishedPlacesTidied()
    }

    /**
     * The removal line for the [ids] that had no place in [taken]. A stored one already has its
     * line, dated past the place's own time, which a second note must not pull back.
     */
    internal suspend fun noteUnstored(settings: SettingsStore, ids: Collection<String>, taken: Map<String, Any>, at: Long): List<String> =
        settings.noteResumeRemovals(ids.filter { "resume_$it" !in taken }, at)

    internal suspend fun pushLater(settings: SettingsStore, changed: Boolean) {
        if (changed && runCatchingCancellable { settings.resumeSyncNow() }.getOrDefault(false)) ResumeSync.pushSoon(settings)
    }
}
