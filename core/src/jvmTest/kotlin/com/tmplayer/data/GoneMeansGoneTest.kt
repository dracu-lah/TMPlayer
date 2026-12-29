package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** TG-A stage 2: a finished or removed place cannot come back, whatever writes it. */
class GoneMeansGoneTest {

    private val dir: File = Files.createTempDirectory("tm-gone").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    private val length = 2_700_000L
    private val now = System.currentTimeMillis()

    /** When the viewing on screen began: before anything the test does. */
    private val opened = now - 60_000L

    private fun line(at: Long = System.currentTimeMillis()) =
        ResumeRecord.encode(fileId = 1, title = "Harbour E05", chatTitle = "Show", sizeBytes = 1, durationSec = 2_700, updatedAt = at)

    private suspend fun save(position: Long, session: Long = opened) =
        settings.saveResumePosition(-100L, 5L, position, length, line(), sessionAt = session)

    private suspend fun places() = settings.continueWatching.first().map { it.positionMs }

    private fun removalNoted(entries: Map<String, Any>) = SyncDocuments.RESUME_REMOVAL_PREFIX + "-100_5" in entries

    @Test
    fun `a finish is noted with no place stored, and the same viewing writes none after it`() = runBlocking {
        save(length - 10_000)
        assertEquals(true, removalNoted(settings.rawEntries()))
        save(2_365_000)
        assertEquals(false, settings.heartbeatResumePosition(-100L, 5L, 2_365_000, length, line(), sessionAt = opened))
        assertEquals(emptyList<Long>(), places())
    }

    @Test
    fun `a removal keeps the running viewing out, one begun after is kept`() = runBlocking {
        save(1_000_000)
        settings.clearResumePosition(-100L, 5L)
        save(1_100_000)
        assertEquals(emptyList<Long>(), places())
        save(1_200_000, session = System.currentTimeMillis() + 1)
        assertEquals(listOf(1_200_000L), places())
        assertEquals(false, removalNoted(settings.rawEntries()))
    }

    @Test
    fun `a removal is dated past a place from a clock ahead, and a new viewing still shows`() = runBlocking {
        val ahead = System.currentTimeMillis() + 2 * 3_600_000L
        settings.saveResumePosition(-100L, 5L, 1_000_000, length, line(ahead))
        settings.takeResume(listOf("-100_5"))
        val removed = settings.rawEntries()[SyncDocuments.RESUME_REMOVAL_PREFIX + "-100_5"] as Long
        assertEquals(ahead + 1, removed)
        save(1_200_000, session = System.currentTimeMillis() + 1)
        assertEquals(listOf(1_200_000L), places())
        assertEquals(removed + 1, settings.continueWatching.first().single().updatedAt)
    }

    @Test
    fun `a crash file older than the removal is not folded in`() = runBlocking {
        settings.takeResume(emptyList())
        settings.noteResumeRemovals(listOf("-100_5"), System.currentTimeMillis() + 60_000)
        LiveResumeHeartbeat.writeCrashFile(
            dir.resolve(LiveResumeHeartbeat.FILE_NAME), null, LiveResumeHeartbeat.Record(-100L, 5L, 900_000L),
        )
        assertEquals(null, afterRestart()["resume_-100_5"])
    }

    /** The control for the test above: with no removal, the same crash file is folded in. */
    @Test
    fun `a crash file with no removal is folded in`() = runBlocking {
        settings.takeResume(emptyList())
        LiveResumeHeartbeat.writeCrashFile(
            dir.resolve(LiveResumeHeartbeat.FILE_NAME), null, LiveResumeHeartbeat.Record(-100L, 5L, 900_000L),
        )
        assertEquals(900_000L, afterRestart()["resume_-100_5"])
    }

    /** The next start on this folder's files, after a first write has folded the crash file. */
    private suspend fun afterRestart(): Map<String, Any> {
        val next = Files.createTempDirectory("tm-gone-next").toFile()
        for (file in dir.listFiles().orEmpty().filter { it.extension != "tmp" }) file.copyTo(next.resolve(file.name), overwrite = true)
        val started = SettingsStore(SettingsStore.openDataStore(next.resolve(SettingsStore.FILE_NAME)))
        started.flushResumeHeartbeat()
        started.saveResumePosition(-100L, 6L, 600_000L, length, line())
        return started.rawEntries()
    }

    private fun removalAt(entries: Map<String, Any>) = entries[SyncDocuments.RESUME_REMOVAL_PREFIX + "-100_5"] as Long

    @Test
    fun `a restored place is out from under its removal, and dated now`() = runBlocking {
        save(1_000_000)
        settings.clearResumePosition(-100L, 5L)
        val before = System.currentTimeMillis()
        settings.restoreEntries {
            mapOf("resume_-100_5" to 900_000L, "duration_-100_5" to length, "meta_-100_5" to line(before - 86_400_000L))
        }
        assertEquals(false, removalNoted(settings.rawEntries()))
        assertEquals(true, settings.continueWatching.first().single().updatedAt >= before)
        save(950_000)
        assertEquals(listOf(950_000L), places())
    }

    @Test
    fun `a removal from another device keeps the running viewing out, one begun after it is kept`() = runBlocking {
        save(1_000_000)
        val removed = System.currentTimeMillis()
        settings.dropSyncedResume("-100_5", removed)
        save(1_100_000)
        assertEquals(emptyList<Long>(), places())
        save(1_200_000, session = removed + 1)
        assertEquals(listOf(1_200_000L), places())
    }

    @Test
    fun `an older app's removal keeps the running viewing out`() = runBlocking {
        save(1_000_000)
        settings.dropSyncedResume(ResumeSyncDoc.Tomb(-100L, 5L, System.currentTimeMillis() + 1_000))
        save(1_100_000)
        assertEquals(emptyList<Long>(), places())
    }

    @Test
    fun `an older app's place from before a removal is not taken in`() = runBlocking {
        settings.noteResumeRemovals(listOf("-100_5"), now)
        fun entry(at: Long) = ResumeSyncDoc.Entry(-100L, 5L, 600_000, length, at, "Harbour E05")
        assertEquals(false, settings.importResume(entry(now - 1_000), 1))
        assertEquals(emptyList<Long>(), places())
        assertEquals(true, settings.importResume(entry(now + 1_000), 1))
        assertEquals(false, removalNoted(settings.rawEntries()))
    }

    @Test
    fun `a second note never pulls a removal back, and a clock far ahead is capped`() = runBlocking {
        val ahead = now + 2 * 3_600_000L
        settings.noteResumeRemovals(listOf("-100_5"), ahead)
        settings.noteResumeRemovals(listOf("-100_5"), now)
        assertEquals(ahead, removalAt(settings.rawEntries()))
        settings.noteResumeRemovals(listOf("-100_5"), now + 10 * SyncDocuments.MAX_SKEW_MS)
        settings.noteResumeRemovals(listOf("-100_5"), now)
        assertEquals(true, removalAt(settings.rawEntries()) <= System.currentTimeMillis() + SyncDocuments.MAX_SKEW_MS)
    }

    @Test
    fun `an imported place keeps its file name and caption`() = runBlocking {
        val record = place(now, 600_000)
        settings.importSyncedResume(record, 1, record.title, "Show", "harbour.e05.mkv", "Harbour")
        val kept = settings.continueWatching.first().single()
        assertEquals("harbour.e05.mkv" to "Harbour", kept.fileName to kept.caption)
    }

    private fun place(at: Long, position: Long = 2_376_000L) = ResumeRecord(
        chatId = -100L, messageId = 5L, fileId = 1, title = "Harbour E05", chatTitle = "Show",
        sizeBytes = 1, durationSec = 2_700, positionMs = position, durationMs = length, updatedAt = at,
    )

    @Test
    fun `one rule for a removal and a mark`() {
        val records = listOf(place(1_000))
        assertEquals(records, ContinueRules.open(records, emptyMap(), emptyMap()))
        assertEquals(records, ContinueRules.open(records, mapOf("-100_5" to 999L), mapOf("-100_5" to 999L)))
        assertEquals(emptyList<ResumeRecord>(), ContinueRules.open(records, mapOf("-100_5" to 1_000L), emptyMap()))
        assertEquals(emptyList<ResumeRecord>(), ContinueRules.open(records, emptyMap(), mapOf("-100_5" to 1_000L)))
    }

    @Test
    fun `a removal holds against a clock 2 h and 48 h ahead, both ways round and twice`() {
        for (hours in listOf(2L, 48L)) {
            val ahead = now + hours * 3_600_000L
            val theirs = SyncDocument(account = 1, resume = listOf(place(ahead)))
            val removedAt = minOf(ahead + 1, now + SyncDocuments.MAX_SKEW_MS)
            val mine = SyncDocument(account = 1, removed = listOf(SyncRemoval(SyncList.Resume, "-100_5", removedAt)))
            val once = SyncDocuments.merge(theirs, mine, now)
            val other = SyncDocuments.merge(mine, theirs, now)
            assertEquals("$hours h", emptyList<ResumeRecord>(), once.resume)
            assertEquals("$hours h", once, other)
            assertEquals("$hours h", emptyList<ResumeRecord>(), SyncDocuments.merge(once, theirs, now).resume)
        }
    }

    @Test
    fun `a place under a newer mark is not taken in, and leaves the device that holds it`() {
        val marked = SyncDocument(
            account = 1,
            watched = listOf(
                WatchedRecord(-100L, 5L, 1, "Harbour E05", "Show", 1, 2_700, now, manual = true),
            ),
        )
        val older = SyncDocument(account = 1, resume = listOf(place(now - 1_000)))
        val merged = SyncDocuments.merge(older, marked, now)
        assertEquals(merged, SyncDocuments.merge(marked, older, now))
        assertEquals(setOf("-100_5"), SyncDocuments.apply(older, merged).resumeOut.keys)
        assertEquals(emptyList<ResumeRecord>(), SyncDocuments.apply(marked, merged).resumeIn)
    }

    @Test
    fun `a viewing begins again only after the place it forgot is kept`() {
        var clock = 10L
        val here = FinishedHere { clock }
        clock = 20
        assertEquals(10L, here.sessionFor(forgets = false))
        assertEquals(10L, here.sessionFor(forgets = true))
        clock = 30
        assertEquals(30L, here.sessionFor(forgets = false))
        clock = 40
        here.clear()
        assertEquals(40L, here.sessionFor(forgets = false))
    }

    /** One tick of a finished viewing, as both players make it. */
    private suspend fun forgetTick(here: FinishedHere) {
        here.sessionFor(true)
        settings.clearResumePosition(-100L, 5L, repeatOf = here.forgetAgain())
    }

    @Test
    fun `later ticks of a finished viewing do not date the removal anew`() = runBlocking {
        val here = FinishedHere(System::currentTimeMillis)
        forgetTick(here)
        val first = removalAt(settings.rawEntries())
        Thread.sleep(5)
        // Begun again on another device after the finish, then the tick and the close here.
        val rewatched = System.currentTimeMillis()
        forgetTick(here)
        forgetTick(here)
        assertEquals(first, removalAt(settings.rawEntries()))
        assertEquals(true, first < rewatched)
    }

    @Test
    fun `a rewatch taken in from another device outlives the close of the finished viewing`() = runBlocking {
        val here = FinishedHere(System::currentTimeMillis)
        forgetTick(here)
        Thread.sleep(5)
        val record = place(System.currentTimeMillis(), 600_000)
        settings.importSyncedResume(record, 1, record.title, "Show")
        forgetTick(here)
        assertEquals(listOf(600_000L), places())
        assertEquals(false, removalNoted(settings.rawEntries()))
    }

    @Test
    fun `a place restored after a removal from another device is dated now`() = runBlocking {
        save(1_000_000)
        settings.dropSyncedResume("-100_5", System.currentTimeMillis())
        assertEquals(true, removalNoted(settings.rawEntries()))
        val before = System.currentTimeMillis()
        settings.restoreEntries {
            mapOf("resume_-100_5" to 900_000L, "duration_-100_5" to length, "meta_-100_5" to line(before - 86_400_000L))
        }
        assertEquals(false, removalNoted(settings.rawEntries()))
        assertEquals(true, settings.continueWatching.first().single().updatedAt >= before)
    }

    @Test
    fun `a finish after a kept place is a first finish again`() {
        val here = FinishedHere { 1L }
        assertEquals(null, here.forgetAgain())
        assertEquals(1L, here.forgetAgain())
        here.sessionFor(false)
        assertEquals(null, here.forgetAgain())
        here.clear()
        assertEquals(null, here.forgetAgain())
    }

    @Test
    fun `Undo gives the running viewing its place back`() = runBlocking {
        save(1_000_000)
        val taken = settings.takeResume(listOf("-100_5"))
        settings.forgetResumeRemovals(listOf("-100_5"))
        settings.putBackResume(taken)
        save(1_100_000)
        assertEquals(listOf(1_100_000L), places())
    }
}
