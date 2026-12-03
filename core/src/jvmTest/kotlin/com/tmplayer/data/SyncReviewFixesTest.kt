package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The fixes for the HX96 sync review: one test (or more) per finding. */
class SyncReviewFixesTest {

    private val t0 = 1_780_000_000_000L
    private val day = 24 * 60 * 60 * 1000L
    private val chat = -100L

    private fun place(m: Long, at: Long) = ResumeRecord(
        chatId = chat, messageId = m, fileId = 7, title = "Video $m", chatTitle = "", sizeBytes = 1_000,
        durationSec = 600, positionMs = 60_000, durationMs = 600_000, updatedAt = at,
    )

    private fun later(m: Long, at: Long) = WatchLaterRecord(
        chatId = chat, messageId = m, fileId = 0, title = "Video $m", fileName = "", chatTitle = "",
        sizeBytes = 1_000, durationSec = 600, mimeType = "video/mp4", addedAt = at,
    )

    private fun keyOf(r: ResumeRecord) = ProgressKeys.of(r.chatId, r.messageId)

    private fun rawPlaces(records: List<ResumeRecord>): Map<String, Any> = buildMap {
        for (r in records) {
            put("resume_${r.chatId}_${r.messageId}", r.positionMs)
            put(
                "meta_${r.chatId}_${r.messageId}",
                ResumeRecord.encode(fileId = r.fileId, title = r.title, chatTitle = "", sizeBytes = r.sizeBytes, durationSec = r.durationSec, updatedAt = r.updatedAt),
            )
        }
    }

    private val dirs = mutableListOf<java.io.File>()

    private fun store(): SettingsStore {
        val dir = Files.createTempDirectory("tm-review").toFile().also { dirs += it }
        return SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    }

    @AfterTest
    fun tidy() {
        dirs.forEach { it.deleteRecursively() }
        SyncAnswerBackup.file = null
    }

    // ---- 1: a destructive answer asks twice and keeps a copy first --------------------------------

    @Test
    fun `the question counts what each answer takes from every device, and only those two confirm`() {
        val local = SyncDocument(account = 1L, resume = listOf(place(1, t0), place(2, t0)), favourites = mapOf(9L to t0))
        val remote = SyncDocument(account = 1L, resume = listOf(place(2, t0), place(3, t0)), watchLater = listOf(later(4, t0)))
        val asked = assertNotNull(SyncConflicts.check(local, remote, SyncBase()))
        assertEquals(SyncSide(1, 0, 1), asked.onlyHere)
        assertEquals(SyncSide(1, 1, 0), asked.onlyThere)
        assertEquals(asked.onlyThere, asked.removes(SyncChoice.KeepHere))
        assertEquals(asked.onlyHere, asked.removes(SyncChoice.TakeThere))
        assertNull(asked.removes(SyncChoice.Merge))
        // Kept in the settings and read back; a question stored before the counts reads them as unknown.
        assertEquals(asked, SyncConflict.decode(asked.encode()))
        assertNull(SyncConflict.decode(asked.copy(onlyHere = null, onlyThere = null).encode())?.onlyHere)
    }

    @Test
    fun `the copy keeps both sides and, put back, beats the removals the answer wrote`() {
        val local = SyncDocument(account = 1L, resume = listOf(place(1, t0)), favourites = mapOf(9L to t0))
        val remote = SyncDocument(account = 1L, resume = listOf(place(2, t0)), watchLater = listOf(later(4, t0)))
        val copy = SyncConflicts.snapshot(local, remote, t0 + 10)
        assertEquals(setOf(1L, 2L), copy.resume.map { it.messageId }.toSet())
        assertEquals(listOf(4L), copy.watchLater.map { it.messageId })
        assertEquals(setOf(9L), copy.favourites.keys)
        assertTrue(copy.removed.isEmpty())
        // "Use this device": the file's place and Watch later line go from every device.
        val (l, r) = SyncConflicts.resolve(SyncChoice.KeepHere, local, remote, t0 + 10)
        val answered = SyncDocuments.merge(r, l, t0 + 10)
        assertEquals(listOf(1L), answered.resume.map { it.messageId })
        // Put back a minute later: everything is there again, newest first in the copy's order.
        val back = SyncDocuments.merge(answered, SyncConflicts.restored(copy, t0 + 60_000), t0 + 60_000)
        assertEquals(setOf(1L, 2L), back.resume.map { it.messageId }.toSet())
        assertEquals(listOf(4L), back.watchLater.map { it.messageId })
        assertEquals(setOf(9L), back.favourites.keys)
    }

    @Test
    fun `the backup file is kept 30 days, per profile, and a cut file is no backup`() {
        val dir = Files.createTempDirectory("tm-backup").toFile().also { dirs += it }
        SyncAnswerBackup.file = dir.resolve("before.json")
        // The real clock: setting the file reads it back in the background with it.
        val t0 = System.currentTimeMillis()
        Thread.sleep(50)
        val copy = SyncConflicts.snapshot(SyncDocument(account = 1L, resume = listOf(place(1, t0))), SyncDocument(account = 1L), t0)
        assertTrue(SyncAnswerBackup.save(copy))
        assertEquals(t0, SyncAnswerBackup.savedAt.value)
        assertEquals(listOf(1L), SyncAnswerBackup.load(now = t0 + day)?.resume?.map { it.messageId })
        assertTrue(SyncAnswerBackup.fresh(t0, t0 + SyncAnswerBackup.KEEP_MS - 1))
        assertFalse(SyncAnswerBackup.fresh(t0, t0 + SyncAnswerBackup.KEEP_MS))
        // Past 30 days: gone, file and all.
        assertNull(SyncAnswerBackup.load(now = t0 + SyncAnswerBackup.KEEP_MS))
        assertEquals(0L, SyncAnswerBackup.savedAt.value)
        // Garbage on the disk reads as none.
        dir.resolve("before.json").writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 1, 2, 3))
        assertNull(SyncAnswerBackup.load(now = t0))
        // With no place set (a test, a build that never set it) nothing is kept.
        SyncAnswerBackup.file = null
        assertFalse(SyncAnswerBackup.save(copy))
    }

    @Test
    fun `an answer is kept until it is applied, and garbage reads as none`() {
        val answer = SyncAnswer(SyncChoice.TakeThere, fileAt = t0, answeredAt = t0 + 5)
        assertEquals(answer, SyncAnswer.decode(answer.encode()))
        for (bad in listOf(null, "", "x", "there|1", "nope|1|2", "there|-1|2", "there|1|x", "there|1|2|3", "a".repeat(500))) {
            assertNull(SyncAnswer.decode(bad), bad)
        }
        val settings = store()
        runBlocking {
            // Off: neither the answer nor a question is kept (finding 10).
            settings.setSyncConflictAnswer(answer)
            assertNull(settings.syncConflictAnswerNow())
            settings.setResumeSync(true)
            val asked = SyncConflict("TV", t0, SyncSide(1), SyncSide(2), firstSync = true)
            settings.setSyncConflictIfOn(asked)
            assertEquals(asked, settings.syncConflictNow())
            // Answering keeps the answer and takes the question away in one edit.
            settings.setSyncConflictAnswer(answer)
            assertEquals(answer, settings.syncConflictAnswerNow())
            assertNull(settings.syncConflictNow())
            // Turning sync off forgets it.
            settings.setResumeSync(false)
            assertNull(settings.syncConflictAnswerNow())
        }
    }

    // ---- 2: a removal is dated with the time it was made -------------------------------------------

    @Test
    fun `a removal noted by the viewer carries its own time, kept between the last sync and now`() {
        val base = SyncBase(resumeKeys = setOf(ProgressKeys.of(chat, 1), ProgressKeys.of(chat, 2)), favourites = setOf(9L), at = t0)
        val now = t0 + 200 * day
        val made = now - day
        val settings = mapOf<String, Any>(
            SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(chat, 1) to made,
            SyncDocuments.FAVOURITE_REMOVAL_PREFIX + "9" to made,
        )
        val local = SyncDocuments.collect(settings, emptyMap(), base, emptyMap(), 1L, now, "t")
        val at = local.removed.associate { it.key to it.at }
        assertEquals(made, at[ProgressKeys.of(chat, 1)])
        assertEquals(made, at["9"])
        // Not noted (an older build, a path that does not note): a guess, but never so old the merge forgets it.
        assertEquals(now - SyncDocuments.UNKNOWN_REMOVAL_FLOOR_DAYS * day, at[ProgressKeys.of(chat, 2)])
        // Both survive the merge, and take the old places with them: before the fix they were dated
        // just after a sync 200 days ago, forgotten by the merge, and the places came back.
        val file = SyncDocument(account = 1L, resume = listOf(place(1, t0 - 10), place(2, t0 - 10)), favourites = mapOf(9L to t0 - 10))
        val merged = SyncDocuments.merge(file, local, now)
        assertTrue(merged.resume.isEmpty())
        assertTrue(merged.favourites.isEmpty())
        // A noted time from a clock gone wrong stays between the last sync and now.
        assertEquals(t0 + 1, SyncDocuments.baseRemovalAt(t0 - 5_000, t0, now))
        assertEquals(now, SyncDocuments.baseRemovalAt(now + day, t0, now))
        // A place played on another device after the removal stands.
        assertEquals(1, SyncDocuments.merge(SyncDocument(account = 1L, resume = listOf(place(1, made + 1))), local, now).resume.size)
    }

    @Test
    fun `the stores note the viewer's removals and forget them when the entry is back`() = runBlocking {
        val settings = store()
        settings.importSyncedResume(place(1, t0), 7, "Video 1", "")
        settings.clearResumePosition(chat, 1)
        val raw = settings.rawEntries()
        assertNotNull(raw[SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(chat, 1)])
        // Back from another device: the removal no longer stands.
        settings.importSyncedResume(place(1, t0 + 5), 7, "Video 1", "")
        assertNull(settings.rawEntries()[SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(chat, 1)])
        // Unstarred, then starred again.
        settings.toggleFavorite(9L)
        settings.toggleFavorite(9L)
        assertNotNull(settings.rawEntries()[SyncDocuments.FAVOURITE_REMOVAL_PREFIX + "9"])
        settings.toggleFavorite(9L)
        assertNull(settings.rawEntries()[SyncDocuments.FAVOURITE_REMOVAL_PREFIX + "9"])
        // Clearing the whole history notes each place, and nothing for the sync's own settings.
        settings.setResumeSync(true)
        settings.importSyncedResume(place(2, t0), 7, "Video 2", "")
        settings.clearWatchHistory()
        val after = settings.rawEntries().keys.filter { it.startsWith(SyncDocuments.RESUME_REMOVAL_PREFIX) }
        assertTrue(SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(chat, 2) in after)
        assertTrue(after.none { it.contains("sync") }, "$after")
    }

    // ---- 3: the one-day stop counts from the last failure ------------------------------------------

    @Test
    fun `a run that found no connection or waits for the viewer does not make the stop last longer`() {
        var held: SyncStatus? = null
        for (i in 0 until 3) held = SyncStreak.carry(held, SyncStatus(SyncStatus.Kind.Failed, t0 + i, detail = "no"))
        assertEquals(t0 + 2, held?.failedAt)
        assertTrue(SyncStreak.stopped(held, now = t0 + 3))
        // Hours later, runs with no line and a question: the count and its time stay.
        held = SyncStreak.carry(held, SyncStatus(SyncStatus.Kind.NoConnection, t0 + 20 * 60 * 60 * 1000L))
        held = SyncStreak.carry(held, SyncStatus(SyncStatus.Kind.Choose, t0 + 23 * 60 * 60 * 1000L))
        assertEquals(3, held?.failures)
        assertEquals(t0 + 2, held?.failedAt)
        // A day after the last failure the stop ends, whatever ran since.
        assertFalse(SyncStreak.stopped(held, now = t0 + 2 + day))
        assertEquals(1, SyncStreak.carry(held, SyncStatus(SyncStatus.Kind.Failed, t0 + 2 + day)).failures)
        // Stored and read back; a line without the time reads it as the run's own.
        assertEquals(held, SyncStatus.decode(held!!.encode()))
        val old = held.encode().split('\u001F').take(6).joinToString("\u001F")
        assertEquals(held.at, SyncStatus.decode(old)?.lastFailureAt)
        assertEquals(0L, SyncStreak.carry(held, SyncStatus(SyncStatus.Kind.Done, t0 + 5)).failedAt)
    }

    // ---- 4: a question put off still pulls what loses nothing --------------------------------------

    @Test
    fun `while a question waits only entries both sides hold move, and no removal is taken in`() {
        val local = SyncDocument(account = 1L, resume = listOf(place(1, t0), place(2, t0)), removed = listOf(SyncRemoval(SyncList.Resume, ProgressKeys.of(chat, 8), t0)))
        val remote = SyncDocument(
            account = 1L,
            resume = listOf(place(2, t0 + 50), place(3, t0)),
            watched = listOf(WatchedRecord(chatId = chat, messageId = 5, fileId = 0, title = "Video 5", chatTitle = "", sizeBytes = 1, durationSec = 1, watchedAt = t0, manual = true)),
            favourites = mapOf(9L to t0),
            removed = listOf(SyncRemoval(SyncList.Resume, ProgressKeys.of(chat, 1), t0 + 100)),
        )
        val (l, r) = SyncConflicts.pullOnly(local, remote)
        val merged = SyncDocuments.merge(r, l, t0 + 200)
        val apply = SyncDocuments.apply(local, merged)
        assertEquals(listOf(2L), apply.resumeIn.map { it.messageId }, "the newer place of the one both hold")
        assertTrue(apply.resumeOut.isEmpty(), "no removal taken in")
        assertTrue(apply.favouritesIn.isEmpty() && apply.favouritesOut.isEmpty())
        assertEquals(setOf(1L, 2L), merged.resume.map { it.messageId }.toSet())
        assertTrue(merged.removed.isEmpty())
        assertTrue(merged.watched.any { it.messageId == 5L }, "marks join")
    }

    @Test
    fun `the sync row asks the question again while one waits`() {
        assertEquals(com.tmplayer.i18n.L.syncplaceConflictChoose, SyncWords.action(SyncStatus(SyncStatus.Kind.Choose, t0)))
        assertEquals(com.tmplayer.i18n.L.settingsResumeSyncNow, SyncWords.action(SyncStatus(SyncStatus.Kind.Done, t0)))
        assertEquals(com.tmplayer.i18n.L.settingsResumeSyncNow, SyncWords.action(null))
    }

    // ---- 9: a real removal at the history cap ------------------------------------------------------

    @Test
    fun `at exactly the cap a removal the viewer noted is a removal, the cap's own letting go is not`() {
        val now = t0 + day
        val held = (1..SettingsStore.MAX_HISTORY).map { place(1_000L + it, t0 + it * 10L) }
        val removedKey = ProgressKeys.of(chat, 1)
        val evictedKey = ProgressKeys.of(chat, 2)
        val base = SyncBase(resumeKeys = held.map(::keyOf).toSet() + removedKey + evictedKey, at = t0 + 5_000)
        val remote = listOf(place(1, t0 - 100), place(2, t0 - 100))
        val settings = rawPlaces(held) + (SyncDocuments.RESUME_REMOVAL_PREFIX + removedKey to t0 + 6_000)
        val local = SyncDocuments.collect(settings, emptyMap(), base, emptyMap(), 1L, now, "t", remoteResume = remote)
        assertEquals(listOf(removedKey), local.removed.filter { it.list == SyncList.Resume }.map { it.key })
    }

    // ---- 10: a removal at the clock's limit beats the entry it removes -----------------------------

    @Test
    fun `an answer's removal of an entry at or past the clock's limit wins`() {
        val now = t0
        val limit = now + SyncDocuments.MAX_SKEW_MS
        for (at in listOf(limit - 1, limit, limit + 1, limit + 30 * day)) {
            val local = SyncDocument(account = 1L, resume = listOf(place(1, now)))
            val remote = SyncDocument(account = 1L, resume = listOf(place(2, at)))
            val (l, r) = SyncConflicts.resolve(SyncChoice.KeepHere, local, remote, now)
            val merged = SyncDocuments.merge(r, l, now)
            assertEquals(listOf(1L), merged.resume.map { it.messageId }, "entry at ${at - now}")
        }
    }
}
