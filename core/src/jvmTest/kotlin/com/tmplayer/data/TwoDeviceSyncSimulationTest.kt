package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Two fake devices of one account, each with its real stores, and one shared fake Saved Messages
 * (HX96): the steps of [ResumeSync.run] without Telegram (find the file, read, ask when the two
 * disagree, merge, take in, write back), driven by random plays, removals and marks in random
 * order, with a run now and then lost to a dead line. After both have synced twice with nothing
 * new, both hold the same lists, the file stops changing, and every video stands at the newest
 * place any device saved for it, unless a later removal took it off.
 */
class TwoDeviceSyncSimulationTest {

    private class SavedMessages {
        var file: ByteArray? = null
        var writes = 0
    }

    private class Device(val name: String) {
        val dir = Files.createTempDirectory("tm-sim-$name").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        /** The copy [SyncAnswerBackup] keeps before a destructive answer. */
        var backup: SyncDocument? = null
    }

    private val chat = -100L
    private fun key(m: Long) = ProgressKeys.of(chat, m)

    private fun place(m: Long, at: Long, position: Long) = ResumeRecord(
        chatId = chat, messageId = m, fileId = 100 + m.toInt(), title = "Video $m", chatTitle = "", sizeBytes = 1_000,
        durationSec = 600, positionMs = position, durationMs = 600_000, updatedAt = at,
    )

    /**
     * One run of [ResumeSync.run] against [saved]; [choice] answers a question, null asks it.
     * [restore] is "Restore my lists from before" with the copy [backups] kept for the device.
     */
    private fun sync(
        device: Device,
        saved: SavedMessages,
        now: Long,
        choice: SyncChoice? = null,
        restore: SyncDocument? = null,
    ): ResumeSync.Outcome = runBlocking {
        val read = saved.file?.let { (SyncDocuments.decode(it, 1L) as? SyncRead.Ok)?.doc } ?: SyncDocument(account = 1L)
        val remote = restore?.let { SyncDocuments.merge(read, SyncConflicts.restored(it, now), now) } ?: read
        val base = device.settings.resumeSyncBaseNow()
        val local = SyncDocuments.collect(
            device.settings.rawEntries(), device.watched.rawEntries(), base, remote.favourites, 1L, now, "sim",
            remoteResume = remote.resume,
        )
        suspend fun takeIn(merged: SyncDocument): Set<String> {
            val apply = SyncDocuments.apply(local, merged)
            val imported = HashSet<String>()
            for (record in apply.resumeIn) {
                if (device.settings.importSyncedResume(record, record.fileId.coerceAtLeast(1), record.title, "")) imported += ProgressKeys.of(record.chatId, record.messageId)
            }
            for ((k, at) in apply.resumeOut) device.settings.dropSyncedResume(k, at)
            device.watched.applySync(apply)
            device.settings.applySyncedFavourites(apply.favouritesIn, apply.favouritesOut)
            return imported
        }
        if (choice == null && restore == null) SyncConflicts.check(local, remote, base)?.let {
            device.settings.setSyncConflict(it)
            // While it waits, what loses nothing comes in; nothing is written (HX96 review).
            val (l, r) = SyncConflicts.pullOnly(local, remote)
            takeIn(SyncDocuments.merge(r, l, now))
            return@runBlocking ResumeSync.Outcome.Choose
        }
        device.settings.setSyncConflict(null)
        if (choice == SyncChoice.KeepHere || choice == SyncChoice.TakeThere) device.backup = SyncConflicts.snapshot(local, remote, now)
        val (l, r) = SyncConflicts.resolve(choice ?: SyncChoice.Merge, local, remote, now)
        val (merged, _) = SyncDocuments.mergeCounting(r, l, now)
        val apply = SyncDocuments.apply(local, merged)
        val imported = takeIn(merged)
        val encoded = SyncDocuments.encode(merged.copy(updatedAt = now, device = device.name))
        if (saved.file == null || lists(read) != lists(encoded.doc)) {
            saved.file = encoded.bytes
            saved.writes++
        }
        device.settings.setResumeSyncBase(
            SyncBase(
                local.resume.mapTo(HashSet()) { ProgressKeys.of(it.chatId, it.messageId) } - apply.resumeOut.keys + imported,
                local.favourites.keys - apply.favouritesOut + apply.favouritesIn,
                now,
            ),
        )
        ResumeSync.Outcome.Done(apply.received, wrote = true, dropped = 0)
    }

    private fun lists(d: SyncDocument) = d.copy(account = 0, updatedAt = 0, appVersion = "", device = "")

    private fun places(device: Device) = runBlocking { Backups.resumeOf(device.settings.rawEntries()).associate { ProgressKeys.of(it.chatId, it.messageId) to it.positionMs } }
    private fun marks(device: Device) = runBlocking { device.watched.watched.first().keys }
    private fun favourites(device: Device) = runBlocking { device.settings.favorites.first() }

    @Test
    fun `two devices playing, removing and marking in random order end with the same lists and the newest places`() {
        repeat(6) { seed ->
            val r = Random(seed)
            val saved = SavedMessages()
            val devices = listOf(Device("phone$seed"), Device("tv$seed"))
            // The real clock: removals are dated by it, and the run stays within the sync's clock skew.
            var clock = System.currentTimeMillis()
            // Each video's newest place over both devices, every place saved, and the videos ever removed.
            val newest = HashMap<String, Pair<Long, Long>>()
            val positions = HashMap<String, MutableSet<Long>>()
            val removed = HashSet<String>()
            // Both start empty and sync once, so later runs are not the first sync.
            devices.forEach { sync(it, saved, clock++) }
            repeat(60) {
                clock += r.nextLong(1_000, 600_000)
                val device = devices[r.nextInt(2)]
                val m = r.nextLong(1, 12)
                runBlocking {
                    when (r.nextInt(10)) {
                        in 0..4 -> {
                            val position = r.nextLong(1_000, 500_000)
                            device.settings.importSyncedResume(place(m, clock, position), 100 + m.toInt(), "Video $m", "")
                            newest[key(m)] = clock to position
                            positions.getOrPut(key(m)) { HashSet() } += position
                        }
                        5, 6 -> if (device.settings.resumeRecord(chat, m) != null) {
                            device.settings.clearResumePosition(chat, m)
                            // Dated on the sim's clock, as the plays are.
                            device.settings.noteResumeRemovals(listOf(key(m)), clock)
                            removed += key(m)
                        }
                        7 -> {
                            device.watched.markWatched(
                                WatchedRecord(chatId = chat, messageId = m, fileId = 3, title = "Video $m", chatTitle = "", sizeBytes = 1, durationSec = 1, watchedAt = clock, manual = true),
                            )
                            // A mark ends the places saved before it, so it counts as a removal here.
                            removed += key(m)
                        }
                        8 -> device.settings.toggleFavorite(m)
                        else -> Unit
                    }
                }
                // A sync now and then; one in four is lost to a dead line (nothing read, nothing written).
                if (r.nextInt(3) == 0 && r.nextInt(4) != 0) {
                    val outcome = sync(device, saved, clock + 1)
                    if (outcome == ResumeSync.Outcome.Choose) sync(device, saved, clock + 2, SyncChoice.Merge)
                }
            }
            // Quiet: each syncs twice, the file settles.
            repeat(2) { devices.forEach { d -> clock += 1_000; if (sync(d, saved, clock) == ResumeSync.Outcome.Choose) sync(d, saved, clock, SyncChoice.Merge) } }
            val writes = saved.writes
            devices.forEach { d -> clock += 1_000; sync(d, saved, clock) }
            assertEquals(writes, saved.writes, "seed $seed: the file keeps changing with nothing new")
            val (phone, tv) = devices
            assertEquals(places(phone), places(tv), "seed $seed: places")
            assertEquals(marks(phone), marks(tv), "seed $seed: marks")
            assertEquals(favourites(phone), favourites(tv), "seed $seed: favourites")
            // A video never removed stands at the newest place any device saved: nothing lost, nothing
            // older winning. One removed somewhere is gone or at a place a device really saved.
            for ((k, at) in newest) {
                val shown = places(phone)[k]
                if (k !in removed) {
                    assertEquals(at.second, shown, "seed $seed: $k lost its newest place")
                } else if (shown != null) {
                    assertTrue(shown in positions.getValue(k), "seed $seed: $k at a place nobody saved")
                }
            }
        }
    }

    @Test
    fun `a device with its own history meets the file, is asked once, and each answer does what it says`() {
        for (answer in SyncChoice.entries) {
            val saved = SavedMessages()
            val tv = Device("tv-$answer")
            val phone = Device("phone-$answer")
            var clock = 1_780_000_000_000L
            runBlocking {
                tv.settings.importSyncedResume(place(1, clock, 10_000), 101, "Video 1", "")
                tv.settings.toggleFavorite(50L)
                phone.settings.importSyncedResume(place(2, clock, 20_000), 102, "Video 2", "")
                phone.settings.importSyncedResume(place(3, clock, 30_000), 103, "Video 3", "")
            }
            // The TV syncs first: no file, nothing to ask.
            assertTrue(sync(tv, saved, ++clock) is ResumeSync.Outcome.Done)
            // The phone has a history of its own: nothing is taken in, nothing written, it is asked.
            val writes = saved.writes
            assertEquals(ResumeSync.Outcome.Choose, sync(phone, saved, ++clock))
            assertEquals(writes, saved.writes)
            assertEquals(setOf(key(2), key(3)), places(phone).keys)
            val asked = assertNotNull(runBlocking { phone.settings.syncConflictNow() })
            assertEquals("tv-$answer", asked.device)
            assertEquals(SyncSide(2, 0, 0), asked.here)
            assertEquals(SyncSide(1, 0, 1), asked.there)
            // The answer.
            assertTrue(sync(phone, saved, ++clock, answer) is ResumeSync.Outcome.Done)
            assertNull(runBlocking { phone.settings.syncConflictNow() })
            sync(tv, saved, ++clock)
            val (expectedPlaces, expectedFavourites) = when (answer) {
                SyncChoice.Merge -> setOf(key(1), key(2), key(3)) to setOf(50L)
                SyncChoice.KeepHere -> setOf(key(2), key(3)) to emptySet()
                SyncChoice.TakeThere -> setOf(key(1)) to setOf(50L)
            }
            assertEquals(expectedPlaces, places(phone).keys, "$answer on the phone")
            assertEquals(expectedPlaces, places(tv).keys, "$answer on the TV")
            assertEquals(expectedFavourites, favourites(phone), "$answer favourites")
            assertEquals(expectedFavourites, favourites(tv), "$answer favourites on the TV")
            // Asked once: the next runs on either device go through.
            assertTrue(sync(phone, saved, ++clock) is ResumeSync.Outcome.Done, "$answer: asked again")
            assertTrue(sync(tv, saved, ++clock) is ResumeSync.Outcome.Done, "$answer: the TV is asked")
            // A destructive answer kept a copy of both sides first; restoring it puts back what went,
            // on both devices, and nothing is asked (HX96 review, finding 1).
            if (answer != SyncChoice.Merge) {
                val copy = assertNotNull(phone.backup, "$answer: no backup")
                assertTrue(sync(phone, saved, ++clock, restore = copy) is ResumeSync.Outcome.Done)
                sync(tv, saved, ++clock)
                assertEquals(setOf(key(1), key(2), key(3)), places(phone).keys, "$answer restored on the phone")
                assertEquals(setOf(key(1), key(2), key(3)), places(tv).keys, "$answer restored on the TV")
                assertEquals(setOf(50L), favourites(phone), "$answer favourites restored")
                assertEquals(setOf(50L), favourites(tv), "$answer favourites restored on the TV")
            } else {
                assertNull(phone.backup, "Merge takes nothing away and keeps no copy")
            }
        }
    }

    @Test
    fun `a third device keeps nothing an answer took away once the copy is put back`() {
        // A phone answers "Use this device"; the file's entries go from every device, a third one
        // too. "Restore my lists from before" on the phone brings them back on all three.
        val saved = SavedMessages()
        val tv = Device("tv-third")
        val laptop = Device("laptop-third")
        val phone = Device("phone-third")
        var clock = 1_780_000_000_000L
        runBlocking { tv.settings.importSyncedResume(place(1, clock, 10_000), 101, "Video 1", "") }
        sync(tv, saved, ++clock)
        sync(laptop, saved, ++clock)
        assertEquals(setOf(key(1)), places(laptop).keys)
        runBlocking { phone.settings.importSyncedResume(place(2, clock, 20_000), 102, "Video 2", "") }
        assertEquals(ResumeSync.Outcome.Choose, sync(phone, saved, ++clock))
        sync(phone, saved, ++clock, SyncChoice.KeepHere)
        sync(laptop, saved, ++clock)
        assertEquals(setOf(key(2)), places(laptop).keys, "the answer reaches the third device")
        sync(phone, saved, ++clock, restore = phone.backup)
        listOf(tv, laptop).forEach { sync(it, saved, ++clock) }
        for (d in listOf(phone, tv, laptop)) assertEquals(setOf(key(1), key(2)), places(d).keys, "${d.name} after the restore")
    }

    @Test
    fun `a removal made long after the last sync goes everywhere, not back (finding 2)`() {
        val saved = SavedMessages()
        val phone = Device("phone-away")
        val tv = Device("tv-away")
        var clock = 1_780_000_000_000L
        runBlocking { tv.settings.importSyncedResume(place(1, clock, 10_000), 101, "Video 1", "") }
        sync(tv, saved, ++clock)
        sync(phone, saved, ++clock)
        assertEquals(setOf(key(1)), places(phone).keys)
        // The phone is away for 120 days, then the viewer removes the place and it syncs.
        clock += 120L * 24 * 60 * 60 * 1000
        runBlocking { phone.settings.clearResumePosition(chat, 1) }
        clock += 60_000
        sync(phone, saved, ++clock)
        sync(tv, saved, ++clock)
        assertEquals(emptySet(), places(phone).keys, "came back on the phone")
        assertEquals(emptySet(), places(tv).keys, "the TV kept it")
    }

    @Test
    fun `while a question waits, what loses nothing comes in and nothing is written (finding 4)`() {
        val saved = SavedMessages()
        val tv = Device("tv-wait")
        val phone = Device("phone-wait")
        var clock = 1_780_000_000_000L
        runBlocking {
            tv.settings.importSyncedResume(place(1, clock, 10_000), 101, "Video 1", "")
            tv.settings.importSyncedResume(place(3, clock + 5, 90_000), 103, "Video 3", "")
            tv.watched.markWatched(WatchedRecord(chatId = chat, messageId = 7, fileId = 3, title = "Video 7", chatTitle = "", sizeBytes = 1, durationSec = 1, watchedAt = clock, manual = true))
            phone.settings.importSyncedResume(place(2, clock, 20_000), 102, "Video 2", "")
            phone.settings.importSyncedResume(place(3, clock, 30_000), 103, "Video 3", "")
        }
        sync(tv, saved, ++clock)
        val writes = saved.writes
        assertEquals(ResumeSync.Outcome.Choose, sync(phone, saved, ++clock))
        // Put off, and the next runs: the place both hold moved to the newer one, the mark came in,
        // nothing only one side held came or went, the file was never written.
        repeat(2) { assertEquals(ResumeSync.Outcome.Choose, sync(phone, saved, ++clock)) }
        assertEquals(writes, saved.writes)
        assertEquals(setOf(key(2), key(3)), places(phone).keys)
        assertEquals(90_000L, places(phone)[key(3)])
        assertTrue(ProgressKeys.of(chat, 7) in marks(phone))
        assertNotNull(runBlocking { phone.settings.syncConflictNow() })
    }
}
