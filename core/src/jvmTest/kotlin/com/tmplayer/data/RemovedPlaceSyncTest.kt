package com.tmplayer.data

import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Test

/** A removed or watched place must not come back from the sync file. */
class RemovedPlaceSyncTest {

    private val now = 1_000_000_000_000L
    private val day = 86_400_000L

    private fun place(at: Long) = ResumeRecord(
        chatId = -100L, messageId = 5L, fileId = 1, title = "Harbour.Notes.S01E05.mkv", chatTitle = "Show",
        sizeBytes = 1, durationSec = 2_700, positionMs = 2_376_000L, durationMs = 2_700_000L, updatedAt = at,
    )

    private fun mark(at: Long) = WatchedRecord(
        chatId = -100L, messageId = 5L, fileId = 1, title = "Harbour.Notes.S01E05.mkv", chatTitle = "Show",
        sizeBytes = 1, durationSec = 2_700, watchedAt = at, manual = true,
    )

    @Test
    fun `a removal travels although the last sync never held the place`() {
        val local = SyncDocuments.collect(
            settings = mapOf(SyncDocuments.RESUME_REMOVAL_PREFIX + "-100_5" to now - 1_000),
            watched = emptyMap(), base = SyncBase(), remoteFavourites = emptyMap(), account = 1, now = now, appVersion = "t",
        )
        val merged = SyncDocuments.merge(SyncDocument(account = 1, resume = listOf(place(now - day))), local, now)
        assertEquals(emptyList<ResumeRecord>(), merged.resume)
    }

    @Test
    fun `a place older than the watched mark stays gone, a rewatch stays`() {
        val marked = SyncDocument(account = 1, watched = listOf(mark(now - 1_000)))
        val older = SyncDocument(account = 1, resume = listOf(place(now - day)))
        // The device still holding it lets it go, and one that marked it does not take it back.
        assertEquals(setOf("-100_5"), SyncDocuments.apply(older, SyncDocuments.merge(older, marked, now)).resumeOut.keys)
        assertEquals(emptyList<ResumeRecord>(), SyncDocuments.apply(marked, SyncDocuments.merge(older, marked, now)).resumeIn)
        val rewatch = SyncDocument(account = 1, resume = listOf(place(now)))
        val merged = SyncDocuments.merge(rewatch, marked, now)
        assertEquals(emptySet<String>(), SyncDocuments.apply(rewatch, merged).resumeOut.keys)
        assertEquals(1, SyncDocuments.apply(marked, merged).resumeIn.size)
    }

    private val dir = java.nio.file.Files.createTempDirectory("tm-removed").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))

    @Test
    fun `a place removed here is not taken in again from the file`() = kotlinx.coroutines.runBlocking {
        val then = System.currentTimeMillis() - day
        settings.importSyncedResume(place(then), 1, "Video", "")
        settings.takeResume(listOf("-100_5"))
        assertEquals(false, settings.importSyncedResume(place(then), 1, "Video", ""))
        // Watched again on the other device afterwards: that place is taken in.
        assertEquals(true, settings.importSyncedResume(place(System.currentTimeMillis() + 1_000), 1, "Video", ""))
    }

    @Test
    fun `mark as watched with no place here still notes the removal`() = kotlinx.coroutines.runBlocking {
        val video = place(now).toMediaItem()
        HistoryEdits.markWatched(settings, watched, video, "Show")
        assertEquals(false, settings.importSyncedResume(place(System.currentTimeMillis() - day), 1, "Video", ""))
    }

    private suspend fun syncFile(base: SyncBase = SyncBase()) = SyncDocuments.collect(
        settings = settings.rawEntries(), watched = watched.rawEntries(), base = base,
        remoteFavourites = emptyMap(), account = 1, now = System.currentTimeMillis(), appVersion = "t",
    )

    /** Betty, sync off and on: the card is gone here, and the other device's same paused point goes too. */
    private fun goneHereAndThere(act: suspend (MediaItem) -> Unit) = kotlinx.coroutines.runBlocking {
        val saved = place(System.currentTimeMillis() - day)
        settings.importSyncedResume(saved, 1, saved.title, "Show")
        act(saved.toMediaItem())
        assertEquals(emptyList<ResumeRecord>(), settings.continueWatching.first())
        val other = SyncDocument(account = 1, resume = listOf(saved))
        val now = System.currentTimeMillis()
        val merged = SyncDocuments.merge(other, syncFile(), now)
        assertEquals(emptyList<ResumeRecord>(), merged.resume)
        assertEquals(setOf("-100_5"), SyncDocuments.apply(other, merged).resumeOut.keys)
        assertEquals(false, settings.importSyncedResume(saved, 1, saved.title, "Show"))
    }

    @Test
    fun `remove takes the same paused point off both devices`() = goneHereAndThere { HistoryEdits.removeVideo(settings, watched, it) }

    @Test
    fun `mark as watched takes the same paused point off both devices`() =
        goneHereAndThere { HistoryEdits.markWatched(settings, watched, it, "Show") }

    @Test
    fun `undo of a mark with no place here forgets its note`() = kotlinx.coroutines.runBlocking {
        val undo = HistoryEdits.markWatched(settings, watched, place(now).toMediaItem(), "Show")
        HistoryEdits.undo(settings, watched, undo)
        assertEquals(true, settings.importSyncedResume(place(System.currentTimeMillis() - day), 1, "Video", ""))
    }

    @Test
    fun `take there beats this device's noted removal`() {
        val local = SyncDocument(account = 1, removed = listOf(SyncRemoval(SyncList.Resume, "-100_5", now - 1)))
        val there = SyncDocument(account = 1, resume = listOf(place(now - day)))
        val (mine, theirs) = SyncConflicts.resolve(SyncChoice.TakeThere, local, there, now)
        assertEquals(1, SyncDocuments.merge(theirs, mine, now).resume.size)
    }

    /** One television and nothing else writing: its own place, taken off, stays off. */
    private fun oneDevice(syncOn: Boolean, held: Boolean, act: suspend (MediaItem) -> Unit) = kotlinx.coroutines.runBlocking {
        val video = place(now).toMediaItem()
        val before = System.currentTimeMillis() - 60_000
        settings.importSyncedResume(place(before), 1, video.title, "Show")
        // What the last sync left in the file: this device's own place, held in the base or not.
        val file = syncFile()
        val base = if (held) SyncBase(resumeKeys = setOf("-100_5"), at = System.currentTimeMillis() - 30_000) else SyncBase()
        act(video)
        // A tick taken before the press and written after it.
        settings.heartbeatResumePosition(-100L, 5L, 2_376_000L, 2_700_000L, null, nowMs = before)
        assertEquals(emptyList<ResumeRecord>(), settings.continueWatching.first())
        if (!syncOn) return@runBlocking
        val local = syncFile(base)
        val apply = SyncDocuments.apply(local, SyncDocuments.merge(file, local, System.currentTimeMillis()))
        assertEquals(emptyList<ResumeRecord>(), apply.resumeIn)
    }

    @Test
    fun `one device, sync off, remove`() = oneDevice(false, false) { HistoryEdits.removeVideo(settings, watched, it) }

    @Test
    fun `one device, sync off, mark as watched`() = oneDevice(false, false) { HistoryEdits.markWatched(settings, watched, it, "Show") }

    @Test
    fun `one device, sync on, remove, the last sync held the place`() = oneDevice(true, true) { HistoryEdits.removeVideo(settings, watched, it) }

    @Test
    fun `one device, sync on, remove, the last sync did not hold the place`() = oneDevice(true, false) { HistoryEdits.removeVideo(settings, watched, it) }

    @Test
    fun `one device, sync on, mark as watched`() = oneDevice(true, false) { HistoryEdits.markWatched(settings, watched, it, "Show") }

    private val newerAt = now - 3_000

    /** The upgrading device's stale place goes; the other device's newer, unsynced rewatch stays. */
    @Test
    fun `tidy drops a stale place without taking another device's newer rewatch`() = kotlinx.coroutines.runBlocking {
        val stale = place(now - day)
        settings.importSyncedResume(stale, 1, stale.title, "Show")
        watched.markWatched(mark(now - day + 1_000))
        settings.setResumeSyncBase(SyncBase(resumeKeys = setOf("-100_5"), at = now - 1_000))
        HistoryEdits.tidyFinished(settings, watched)
        assertEquals(emptyList<ResumeRecord>(), settings.continueWatching.first())
        val other = SyncDocument(account = 1, resume = listOf(place(newerAt)))
        val merged = SyncDocuments.merge(other, syncFile(settings.resumeSyncBaseNow()), System.currentTimeMillis())
        assertEquals(listOf(newerAt), merged.resume.map { it.updatedAt })
        assertEquals(emptySet<String>(), SyncDocuments.apply(other, merged).resumeOut.keys)
    }

    @Test
    fun `tidy keeps a rewatch at 85 percent`() = kotlinx.coroutines.runBlocking {
        val rewatch = place(now).copy(positionMs = 2_295_000L)
        watched.markWatched(mark(now - day))
        settings.importSyncedResume(rewatch, 1, rewatch.title, "Show")
        HistoryEdits.tidyFinished(settings, watched)
        assertEquals(listOf(2_295_000L), settings.continueWatching.first().map { it.positionMs })
    }

    @Test
    fun `undo after a sync keeps the place`() = kotlinx.coroutines.runBlocking {
        settings.setResumeSync(true)
        val saved = place(System.currentTimeMillis() - day)
        settings.importSyncedResume(saved, 1, saved.title, "Show")
        val undo = HistoryEdits.removeVideo(settings, watched, saved.toMediaItem())
        val pushed = SyncDocuments.merge(
            SyncDocument(account = 1, resume = listOf(saved)),
            syncFile(SyncBase(resumeKeys = setOf("-100_5"), at = System.currentTimeMillis() - 1_000)),
            System.currentTimeMillis(),
        )
        HistoryEdits.undo(settings, watched, undo)
        val local = syncFile()
        val merged = SyncDocuments.merge(pushed, local, System.currentTimeMillis())
        assertEquals(1, merged.resume.size)
        assertEquals(emptySet<String>(), SyncDocuments.apply(local, merged).resumeOut.keys)
    }
}
