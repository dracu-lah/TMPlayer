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
        val next = Files.createTempDirectory("tm-gone-next").toFile()
        for (file in dir.listFiles().orEmpty()) file.copyTo(next.resolve(file.name), overwrite = true)
        val started = SettingsStore(SettingsStore.openDataStore(next.resolve(SettingsStore.FILE_NAME)))
        started.flushResumeHeartbeat()
        started.saveResumePosition(-100L, 6L, 600_000L, length, line())
        assertEquals(null, started.rawEntries()["resume_-100_5"])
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
}
