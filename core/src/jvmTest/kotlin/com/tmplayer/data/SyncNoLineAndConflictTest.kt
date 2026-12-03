package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * HX96: a try with no line to Telegram is no failure, a stop ends after a day, the corner says
 * nothing about a status from before this app's start, and the question asked when this device
 * and the sync file disagree.
 */
class SyncNoLineAndConflictTest {

    private val day = SyncStreak.FORGET_AFTER_MS
    private val t0 = 1_780_000_000_000L

    private fun failedAt(at: Long, failures: Int) = SyncStatus(SyncStatus.Kind.Failed, at, detail = "x", failures = failures)

    // ---- no line is no failure -------------------------------------------------------------------

    @Test
    fun `a failure while the line was down is filed as waiting for it and never counts`() {
        val lost = ResumeSync.settle(ResumeSync.Outcome.Failed("Telegram didn't answer"), lineDown = true)
        assertEquals(ResumeSync.Outcome.Failed("Telegram didn't answer", transient = true), lost)
        val status = ResumeSync.statusOf(lost, now = t0)
        assertEquals(SyncStatus.Kind.NoConnection, status.kind)
        assertEquals("Telegram didn't answer", status.detail, "the words stay for the logs")
        // Three of them on a cold start before the network: the count stays where it was.
        var held: SyncStatus? = null
        repeat(5) { i ->
            val now = ResumeSync.statusOf(lost, now = t0 + i)
            held = now.copy(failures = SyncStreak.next(held, now))
        }
        assertEquals(0, held?.failures)
        assertFalse(SyncStreak.stopped(held, now = t0 + 10))
    }

    @Test
    fun `a failure with the line up still counts, and a line or a wait in the error is the line's`() {
        val counted = ResumeSync.settle(ResumeSync.Outcome.Failed("channel refuses"), lineDown = false)
        assertEquals(SyncStatus.Kind.Failed, ResumeSync.statusOf(counted, now = t0).kind)
        // Other outcomes are never touched.
        assertEquals(ResumeSync.Outcome.NoConnection, ResumeSync.settle(ResumeSync.Outcome.NoConnection, lineDown = true))
        assertEquals(ResumeSync.Outcome.Choose, ResumeSync.settle(ResumeSync.Outcome.Choose, lineDown = true))
        for (raw in listOf("Timeout", "Connection closed", "Network is unreachable", "FLOOD_WAIT_120", "Too Many Requests: retry after 90")) {
            assertTrue(ResumeSync.transientError(raw), raw)
        }
        for (raw in listOf(null, "", "CHAT_WRITE_FORBIDDEN", "MESSAGE_ID_INVALID", "Request aborted")) {
            assertFalse(ResumeSync.transientError(raw), raw.toString())
        }
    }

    // ---- a stop does not last for ever ---------------------------------------------------------

    @Test
    fun `a stop ends a day after the last failure, and the count starts again then`() {
        val stopped = failedAt(t0, failures = 3)
        assertTrue(SyncStreak.stopped(stopped, now = t0 + day - 1))
        assertFalse(SyncStreak.stopped(stopped, now = t0 + day))
        // A clock that went back: not a stop that can never end.
        assertFalse(SyncStreak.stopped(stopped, now = t0 - 1))
        // The next failure a day later is the first of a new count, not the fourth.
        val next = failedAt(t0 + day + 5, failures = 0)
        assertEquals(1, SyncStreak.next(stopped, next))
        // Within the day it goes on counting.
        assertEquals(4, SyncStreak.next(stopped, failedAt(t0 + 60_000, 0)))
        // A run that goes through still clears it at once.
        assertEquals(0, SyncStreak.next(stopped, SyncStatus(SyncStatus.Kind.Done, t0 + 1)))
        // The question about which lists to keep neither adds nor clears.
        assertEquals(3, SyncStreak.next(stopped, SyncStatus(SyncStatus.Kind.Choose, t0 + 1)))
    }

    // ---- the corner: nothing stale -------------------------------------------------------------

    @Test
    fun `the corner says nothing before a run of this start, nor while sync is off, except another account`() {
        val stopped = failedAt(t0, failures = 3)
        assertNull(SyncBanner.shown(stopped, on = true, triedHere = false), "a cold start before any try")
        assertEquals(stopped, SyncBanner.shown(stopped, on = true, triedHere = true))
        assertNull(SyncBanner.shown(stopped, on = false, triedHere = true), "sync is off")
        val other = SyncStatus(SyncStatus.Kind.OtherAccount, t0)
        assertEquals(other, SyncBanner.shown(other, on = false, triedHere = false), "that run turned it off itself")
        assertNull(SyncBanner.shown(null, on = true, triedHere = true))
    }

    // ---- what a sync notes as removed ----------------------------------------------------------

    private fun place(message: Long, at: Long, chat: Long = -100L) = ResumeRecord(
        chatId = chat, messageId = message, fileId = 9, title = "Video $message", chatTitle = "", sizeBytes = 1_000,
        durationSec = 600, positionMs = 60_000, durationMs = 600_000, updatedAt = at,
    )

    private fun rawPlaces(records: List<ResumeRecord>): Map<String, Any> = buildMap {
        for (r in records) {
            put("resume_${r.chatId}_${r.messageId}", r.positionMs)
            put("duration_${r.chatId}_${r.messageId}", r.durationMs)
            put(
                "meta_${r.chatId}_${r.messageId}",
                ResumeRecord.encode(fileId = r.fileId, title = r.title, chatTitle = "", sizeBytes = r.sizeBytes, durationSec = r.durationSec, updatedAt = r.updatedAt),
            )
        }
    }

    @Test
    fun `a place removed here is dated just after the last sync, so a newer place on another device stands`() {
        val base = SyncBase(resumeKeys = setOf(ProgressKeys.of(-100L, 1)), at = t0)
        val local = SyncDocuments.collect(emptyMap(), emptyMap(), base, emptyMap(), 1L, now = t0 + day, appVersion = "t")
        val removal = local.removed.single()
        assertEquals(t0 + 1, removal.at)
        // The TV played it after the phone's last sync: its place is newer than the removal and stays.
        val tv = SyncDocument(account = 1L, resume = listOf(place(1, t0 + 500)))
        assertEquals(listOf(ProgressKeys.of(-100L, 1)), SyncDocuments.merge(tv, local, t0 + day).resume.map { ProgressKeys.of(it.chatId, it.messageId) })
        // The place as the phone last pushed it goes.
        val old = SyncDocument(account = 1L, resume = listOf(place(1, t0 - 500)))
        assertTrue(SyncDocuments.merge(old, local, t0 + day).resume.isEmpty())
    }

    @Test
    fun `a place a full history let go by itself is not a removal`() {
        val now = t0 + day
        val held = (1..SettingsStore.MAX_HISTORY).map { place(1_000L + it, t0 + it * 10L) }
        val evictedKey = ProgressKeys.of(-100L, 1)
        val removedKey = ProgressKeys.of(-100L, 2)
        val base = SyncBase(resumeKeys = held.map { ProgressKeys.of(it.chatId, it.messageId) }.toSet() + evictedKey + removedKey, at = t0 + 5_000)
        val remote = listOf(place(1, t0 - 100), place(2, t0 + 3_000))
        val local = SyncDocuments.collect(rawPlaces(held), emptyMap(), base, emptyMap(), 1L, now, "t", remoteResume = remote)
        // Older than everything this device holds, with the history full: the cap, not the viewer.
        assertEquals(listOf(removedKey), local.removed.filter { it.list == SyncList.Resume }.map { it.key })
        // With room in the history, the same absence is the viewer's.
        val roomy = SyncDocuments.collect(rawPlaces(held.drop(1)), emptyMap(), base, emptyMap(), 1L, now, "t", remoteResume = remote)
        assertTrue(roomy.removed.any { it.key == evictedKey })
    }

    // ---- the question --------------------------------------------------------------------------

    private fun later(message: Long, at: Long) = WatchLaterRecord(
        chatId = -100L, messageId = message, fileId = 0, title = "Video $message", fileName = "", chatTitle = "",
        sizeBytes = 1_000, durationSec = 600, mimeType = "video/mp4", addedAt = at,
    )

    private fun doc(places: List<Long>, laters: List<Long> = emptyList(), favourites: List<Long> = emptyList(), at: Long = t0, device: String = "") = SyncDocument(
        account = 1L, updatedAt = at, device = device,
        resume = places.map { place(it, at) },
        watchLater = laters.map { later(it, at) },
        favourites = favourites.associateWith { at },
    )

    @Test
    fun `the first sync of a device with its own history asks, only when both sides hold something the other lacks`() {
        val first = SyncBase()
        val phone = doc(listOf(1, 2), favourites = listOf(5))
        val tv = doc(listOf(3, 4), laters = listOf(9), at = t0 + 10, device = "Mi TV")
        val asked = assertNotNull(SyncConflicts.check(phone, tv, first))
        assertTrue(asked.firstSync)
        assertEquals("Mi TV", asked.device)
        assertEquals(t0 + 10, asked.at)
        assertEquals(SyncSide(2, 0, 1), asked.here)
        assertEquals(SyncSide(2, 1, 0), asked.there)
        // This device holds all the file holds and more: a merge loses nothing and adds nothing here.
        assertNull(SyncConflicts.check(doc(listOf(1, 2, 3)), doc(listOf(1, 2)), first))
        // The file holds all this device holds: nothing here goes.
        assertNull(SyncConflicts.check(doc(listOf(1)), doc(listOf(1, 2)), first))
        // Nothing here, or no file yet: nothing to ask.
        assertNull(SyncConflicts.check(doc(emptyList()), tv, first))
        assertNull(SyncConflicts.check(phone, doc(emptyList()), first))
    }

    @Test
    fun `a later sync asks only for a big difference on both sides, and a removal the other side made is no difference`() {
        val synced = SyncBase(at = t0)
        val small = SyncConflicts.check(doc((1L..9L).toList()), doc((101L..109L).toList()), synced)
        assertNull(small, "nine each way is a normal week of two devices")
        val big = SyncConflicts.check(doc((1L..10L).toList()), doc((101L..110L).toList()), synced)
        assertNotNull(big)
        assertFalse(big.firstSync)
        // The file says this device's ten were removed: the merge knows what to do.
        val removed = doc((101L..110L).toList()).let { d ->
            d.copy(removed = (1L..10L).map { SyncRemoval(SyncList.Resume, ProgressKeys.of(-100L, it), t0 + 5) })
        }
        assertNull(SyncConflicts.check(doc((1L..10L).toList()), removed, synced))
    }

    @Test
    fun `use this device takes the file's own lines off everywhere, keeps this device's, and merges marks`() {
        val now = t0 + 1_000
        val mark = WatchedRecord(chatId = -100L, messageId = 50, fileId = 0, title = "Seen", chatTitle = "", sizeBytes = 1, durationSec = 1, watchedAt = t0, manual = false)
        val phone = doc(listOf(1, 2), favourites = listOf(5))
        val tv = doc(listOf(3), laters = listOf(9), favourites = listOf(6), at = t0 + 10).copy(watched = listOf(mark))
        val (l, r) = SyncConflicts.resolve(SyncChoice.KeepHere, phone, tv, now)
        val merged = SyncDocuments.merge(r, l, now)
        assertEquals(setOf(1L, 2L), merged.resume.map { it.messageId }.toSet())
        assertTrue(merged.watchLater.isEmpty())
        assertEquals(setOf(5L), merged.favourites.keys)
        assertEquals(listOf(mark.key), merged.watched.map { it.key }, "marks always merge")
        // Nothing comes in here, nothing goes.
        val here = SyncDocuments.apply(phone, merged)
        assertTrue(here.resumeIn.isEmpty() && here.resumeOut.isEmpty() && here.favouritesOut.isEmpty())
        // The TV, at its next sync, drops what only it had.
        val there = SyncDocuments.apply(tv, merged)
        assertEquals(setOf(ProgressKeys.of(-100L, 3)), there.resumeOut.keys)
        assertEquals(setOf(later(9, 0).id), there.laterOut.keys)
        assertEquals(setOf(6L), there.favouritesOut)
        // And is not asked about it: the removals are the file's word.
        assertNull(SyncConflicts.check(tv, merged, SyncBase(at = t0)))
    }

    @Test
    fun `use the other device drops what only this device had, here, and takes the file's in`() {
        val now = t0 + 1_000
        val phone = doc(listOf(1, 2), favourites = listOf(5))
        val tv = doc(listOf(3), laters = listOf(9), favourites = listOf(6), at = t0 + 10)
        val (l, r) = SyncConflicts.resolve(SyncChoice.TakeThere, phone, tv, now)
        val merged = SyncDocuments.merge(r, l, now)
        assertEquals(setOf(3L), merged.resume.map { it.messageId }.toSet())
        assertEquals(setOf(6L), merged.favourites.keys)
        val here = SyncDocuments.apply(phone, merged)
        assertEquals(setOf(ProgressKeys.of(-100L, 1), ProgressKeys.of(-100L, 2)), here.resumeOut.keys)
        assertEquals(setOf(5L), here.favouritesOut)
        assertEquals(setOf(3L), here.resumeIn.map { it.messageId }.toSet())
        assertEquals(setOf(6L), here.favouritesIn)
    }

    @Test
    fun `merge newest wins is the plain merge`() {
        val phone = doc(listOf(1, 2))
        val tv = doc(listOf(2, 3), at = t0 + 10)
        assertEquals(phone to tv, SyncConflicts.resolve(SyncChoice.Merge, phone, tv, t0))
        assertEquals(setOf(1L, 2L, 3L), SyncDocuments.merge(tv, phone, t0 + 20).resume.map { it.messageId }.toSet())
    }

    @Test
    fun `a removal a choice makes is never past the clock's slack, and an entry from a fast clock still goes`() {
        val now = t0
        val fast = doc(listOf(1), at = now + SyncDocuments.MAX_SKEW_MS * 2)
        val (l, r) = SyncConflicts.resolve(SyncChoice.KeepHere, doc(listOf(2)), fast, now)
        assertTrue(r.removed.all { it.at <= now + SyncDocuments.MAX_SKEW_MS })
        assertEquals(setOf(2L), SyncDocuments.merge(r, l, now).resume.map { it.messageId }.toSet())
    }

    @Test
    fun `the question reads back, and garbage is no question`() {
        val asked = SyncConflict("Mi TV", t0, SyncSide(3, 1, 2), SyncSide(4, 0, 0), firstSync = true)
        assertEquals(asked, SyncConflict.decode(asked.encode()))
        val long = asked.copy(device = "x".repeat(500))
        assertEquals(SyncConflicts.NAME_MAX, SyncConflict.decode(long.encode())?.device?.length)
        for (bad in listOf(null, "", "{", "[]", "{\"here\":1}", "{\"here\":{},\"there\":[]}", "[".repeat(5_000), "x".repeat(10_000))) {
            assertNull(SyncConflict.decode(bad), bad?.take(20))
        }
        val negative = SyncConflict.decode("{\"device\":7,\"at\":-5,\"here\":{\"resume\":-3,\"later\":\"x\"},\"there\":{\"resume\":1e30}}")
        assertEquals(SyncConflict("", 0, SyncSide(0, 0, 0), SyncSide(1_000_000, 0, 0), firstSync = false), negative)
    }

    @Test
    fun `the file carries the writer's name, and an older file without one reads as unknown`() {
        val written = SyncDocuments.encode(doc(listOf(1), device = "Mi TV\nline"))
        val back = (SyncDocuments.decode(written.bytes, 1L) as SyncRead.Ok).doc
        assertEquals("Mi TV line", back.device)
        val unnamed = (SyncDocuments.decode(SyncDocuments.encode(doc(listOf(1))).bytes, 1L) as SyncRead.Ok).doc
        assertEquals("", unnamed.device)
        // The newest writer's name is the merge's.
        val merged = SyncDocuments.merge(doc(listOf(1), at = t0, device = "Phone"), doc(listOf(2), at = t0 + 1, device = "TV"), t0 + 2)
        assertEquals("TV", merged.device)
    }
}
