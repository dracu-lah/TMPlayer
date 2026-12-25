package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class LiveResumeHeartbeatTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("live-resume-test").toFile()
    }

    @After
    fun tearDown() {
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private class CountingDataStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        val updates = AtomicInteger(0)
        override val data: Flow<Preferences> get() = delegate.data
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            updates.incrementAndGet()
            return delegate.updateData(transform)
        }
    }

    private class InMemorySandboxStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = mutex.withLock {
            transform(state.value).toPreferences().also { state.value = it }
        }
    }

    /** A store whose readers hear of no write: [data] gives what is there when asked, once. */
    private class DeafDataStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow {
            emit(delegate.data.first())
            awaitCancellation()
        }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = delegate.updateData(transform)
    }

    private fun sampleItem(chatId: Long = -100L, messageId: Long = 42L, title: String = "Episode 1") = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = 77,
        title = title,
        sizeBytes = 600_000_000L,
        durationSec = 1_800,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_700_000_000,
        fileName = "Show.S01E01.mp4",
    )

    private fun describe(item: MediaItem, updatedAt: Long = 10_000L): String = ResumeRecord.encode(
        fileId = item.fileId,
        title = item.title,
        chatTitle = "Shows",
        sizeBytes = item.sizeBytes,
        durationSec = item.durationSec,
        updatedAt = updatedAt,
        fileName = item.fileName,
    )

    @Test
    fun fixed24ByteCrashRecordRoundTripsAndRejectsCorruption() {
        val rec = LiveResumeHeartbeat.Record(chatId = -1_001_234_567_890L, messageId = 987_654_321L, positionMs = 456_789L)
        val encoded = LiveResumeHeartbeat.encodeRecord(rec)
        assertEquals(24, encoded.size)
        assertEquals(rec, LiveResumeHeartbeat.decodeRecord(encoded))

        // Any single bit flip invalidates the checksum.
        for (i in encoded.indices) {
            val flipped = encoded.copyOf()
            flipped[i] = (flipped[i].toInt() xor 0x01).toByte()
            assertNull("byte $i flip must fail checksum", LiveResumeHeartbeat.decodeRecord(flipped))
        }

        // Wrong lengths, all zeros, zero ids, or non-positive position are rejected.
        assertNull(LiveResumeHeartbeat.decodeRecord(ByteArray(0)))
        assertNull(LiveResumeHeartbeat.decodeRecord(encoded.copyOf(23)))
        assertNull(LiveResumeHeartbeat.decodeRecord(encoded + byteArrayOf(0)))
        assertNull(LiveResumeHeartbeat.decodeRecord(ByteArray(24)))
        assertNull(LiveResumeHeartbeat.decodeRecord(LiveResumeHeartbeat.encodeRecord(LiveResumeHeartbeat.Record(0L, 10L, 200_000L))))
        assertNull(LiveResumeHeartbeat.decodeRecord(LiveResumeHeartbeat.encodeRecord(LiveResumeHeartbeat.Record(10L, 0L, 200_000L))))
        assertNull(LiveResumeHeartbeat.decodeRecord(LiveResumeHeartbeat.encodeRecord(LiveResumeHeartbeat.Record(10L, 20L, 0L))))
    }

    @Test
    fun tenSecondHeartbeatsAvoidDataStoreWritesUntil60SecondsAndStayVisibleInMemory() = runBlocking {
        val pbFile = File(dir, SettingsStore.FILE_NAME)
        val crashFile = File(dir, LiveResumeHeartbeat.FILE_NAME)
        val raw = SettingsStore.openDataStore(pbFile)
        val counting = CountingDataStore(raw)
        LiveResumeHeartbeat.bindCrashFile(counting, crashFile)
        val store = SettingsStore(counting)
        val item = sampleItem()

        store.setResumeRewindMs(0L)
        val baselineUpdates = counting.updates.get()

        // Six 10 s ticks at t = 10 s, 20 s, 30 s, 40 s, 50 s, 60 s (elapsed 0..50 s < 60 s):
        // zero DataStore writes, immediate overlay visibility, 24-byte crash file on disk.
        for (step in 0..5) {
            val pos = 240_000L + step * 10_000L
            val now = 10_000L + step * 10_000L
            val flushed = store.heartbeatResumePosition(
                chatId = item.chatId,
                messageId = item.messageId,
                positionMs = pos,
                durationMs = 1_800_000L,
                description = describe(item, now),
                nowMs = now,
            )
            assertFalse("step $step should stay in memory + 24B crash file", flushed)
            assertEquals(baselineUpdates, counting.updates.get())
            assertEquals(pos, store.resumePosition(item.chatId, item.messageId))
            assertEquals(pos, store.resumeStartFor(item))
            assertEquals(pos, store.launchPrefs?.resumeStartFor(item))
            assertEquals(pos, store.continueWatching.first().single().positionMs)
            assertEquals(pos, store.watchProgress.first().getValue(SettingsStore.progressKey(item.chatId, item.messageId)).positionMs)
            assertTrue(crashFile.isFile)
            assertEquals(24L, crashFile.length())
        }

        // Seventh tick at t = 70 s (60 s elapsed since first dirty beat at t = 10 s): flushes to DataStore once!
        val flushedAt60 = store.heartbeatResumePosition(
            chatId = item.chatId,
            messageId = item.messageId,
            positionMs = 300_000L,
            durationMs = 1_800_000L,
            description = describe(item, 70_000L),
            nowMs = 70_000L,
        )
        assertTrue(flushedAt60)
        assertEquals(baselineUpdates + 1, counting.updates.get())
        assertFalse("crash file is cleared once flushed to DataStore", crashFile.exists())
        assertEquals(300_000L, store.rawEntries()["resume_${SettingsStore.progressKey(item.chatId, item.messageId)}"])
    }

    @Test
    fun pauseStopAndEpisodeSwitchFlushImmediatelyAndClearCrashFile() = runBlocking {
        val pbFile = File(dir, SettingsStore.FILE_NAME)
        val crashFile = File(dir, LiveResumeHeartbeat.FILE_NAME)
        val counting = CountingDataStore(SettingsStore.openDataStore(pbFile))
        LiveResumeHeartbeat.bindCrashFile(counting, crashFile)
        val store = SettingsStore(counting)
        store.setResumeRewindMs(0L)

        val ep1 = sampleItem(messageId = 101L, title = "Episode 1")
        val ep2 = sampleItem(messageId = 102L, title = "Episode 2").copy(fileName = "Show.S01E02.mp4")

        val baseUpdates = counting.updates.get()
        store.heartbeatResumePosition(ep1.chatId, ep1.messageId, 320_000L, 1_800_000L, describe(ep1, 1_000L), nowMs = 1_000L)
        assertEquals(baseUpdates, counting.updates.get())
        assertTrue(crashFile.isFile)

        // Pause / onStop calls saveResumePosition directly -> flushes immediately and clears crashFile.
        store.saveResumePosition(ep1.chatId, ep1.messageId, 325_000L, 1_800_000L, describe(ep1, 5_000L), nowMs = 5_000L)
        assertEquals(baseUpdates + 1, counting.updates.get())
        assertFalse(crashFile.exists())
        assertEquals(325_000L, store.rawEntries()["resume_${SettingsStore.progressKey(ep1.chatId, ep1.messageId)}"])

        // Heartbeat on ep1 followed by switching to ep2 flushes ep1 before writing ep2's crash file.
        store.heartbeatResumePosition(ep1.chatId, ep1.messageId, 410_000L, 1_800_000L, describe(ep1, 15_000L), nowMs = 15_000L)
        assertEquals(baseUpdates + 1, counting.updates.get())
        val switchedFlush = store.heartbeatResumePosition(ep2.chatId, ep2.messageId, 250_000L, 1_800_000L, describe(ep2, 20_000L), nowMs = 20_000L)
        assertTrue(switchedFlush)
        assertEquals(baseUpdates + 2, counting.updates.get())
        assertEquals(410_000L, store.rawEntries()["resume_${SettingsStore.progressKey(ep1.chatId, ep1.messageId)}"])
        assertEquals(250_000L, store.resumeStartFor(ep2))
        assertEquals(ep2.messageId, LiveResumeHeartbeat.decodeRecord(crashFile.readBytes())?.messageId)
    }

    @Test
    fun aLateHeartbeatAfterTheCloseSaveNeverBringsBackAnOlderPlace() = runBlocking {
        val crashFile = File(dir, LiveResumeHeartbeat.FILE_NAME)
        val prefs = SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME))
        LiveResumeHeartbeat.bindCrashFile(prefs, crashFile)
        val store = SettingsStore(prefs)
        store.setResumeRewindMs(0L)
        val ep = sampleItem(messageId = 301L)
        val key = "resume_${SettingsStore.progressKey(ep.chatId, ep.messageId)}"

        store.heartbeatResumePosition(ep.chatId, ep.messageId, 400_000L, 1_800_000L, describe(ep), nowMs = 10_000L)
        // The player closes at 25 s and its save lands first...
        store.saveResumePosition(ep.chatId, ep.messageId, 520_000L, 1_800_000L, describe(ep), nowMs = 25_000L)
        assertFalse(crashFile.exists())
        // ...then the tick taken at 20 s, still on its way, arrives.
        assertFalse(store.heartbeatResumePosition(ep.chatId, ep.messageId, 500_000L, 1_800_000L, describe(ep), nowMs = 20_000L))
        assertFalse("the late tick wrote the crash file again", crashFile.exists())
        assertNull(LiveResumeHeartbeat.forStore(prefs).overlayFor())
        assertEquals(520_000L, store.rawEntries()[key])
        assertEquals(520_000L, store.playerLaunchPrefs().resumePosition(ep.chatId, ep.messageId))

        // A tick taken after the save still counts.
        store.heartbeatResumePosition(ep.chatId, ep.messageId, 560_000L, 1_800_000L, describe(ep), nowMs = 35_000L)
        assertEquals(560_000L, LiveResumeHeartbeat.decodeRecord(crashFile.readBytes())?.positionMs)
    }

    @Test
    fun theFoldedPlaceIsReadEvenBeforeTheStoreHasToldItsReaders() = runBlocking {
        val crashFile = File(dir, LiveResumeHeartbeat.FILE_NAME)
        assertTrue(LiveResumeHeartbeat.writeCrashFile(crashFile, null, LiveResumeHeartbeat.Record(-500L, 88L, 540_000L)))
        val prefs = DeafDataStore(InMemorySandboxStore())
        val store = SettingsStore(prefs)
        LiveResumeHeartbeat.bindCrashFile(prefs, crashFile)
        assertEquals(540_000L, store.playerLaunchPrefs().resumePosition(-500L, 88L))
        assertEquals(540_000L, store.resumePosition(-500L, 88L))
    }

    @Test
    fun crashRecoveryFoldsLastPositionBinOnStartupAndDeletesIt() = runBlocking {
        val crashSessionDir = Files.createTempDirectory("crash-before").toFile()
        try {
            val item = sampleItem(chatId = -500L, messageId = 88L)
            run {
                val ds1 = SettingsStore.openDataStore(File(crashSessionDir, SettingsStore.FILE_NAME))
                val store1 = SettingsStore(ds1)
                store1.setResumeRewindMs(0L)
                // WatchCache records the video when playback opens.
                store1.rememberCachedVideo(item, "Cinema")
                store1.heartbeatResumePosition(
                    chatId = item.chatId,
                    messageId = item.messageId,
                    positionMs = 540_000L,
                    durationMs = 1_800_000L,
                    description = describe(item, 25_000L),
                    nowMs = 25_000L,
                )
            }

            // Simulate a fresh process opening over the same persisted files (copying pb + 24B crash file).
            val nextProcessDir = Files.createTempDirectory("crash-recovered").toFile()
            try {
                File(crashSessionDir, SettingsStore.FILE_NAME).copyTo(File(nextProcessDir, SettingsStore.FILE_NAME))
                val crashSrc = File(crashSessionDir, LiveResumeHeartbeat.FILE_NAME)
                assertTrue(crashSrc.isFile && crashSrc.length() == 24L)
                val crashDst = File(nextProcessDir, LiveResumeHeartbeat.FILE_NAME)
                crashSrc.copyTo(crashDst)

                val recoveredStore = SettingsStore(SettingsStore.openDataStore(File(nextProcessDir, SettingsStore.FILE_NAME)))
                assertEquals(540_000L, recoveredStore.resumePosition(item.chatId, item.messageId))
                assertEquals(540_000L, recoveredStore.resumeStartFor(item))
                assertEquals(0, recoveredStore.pruneBrokenHistory())
                val cards = recoveredStore.continueWatching.first()
                assertEquals(1, cards.size)
                assertEquals(540_000L, cards.single().positionMs)
                assertFalse("last-position.bin is removed once folded", crashDst.exists())
            } finally {
                nextProcessDir.deleteRecursively()
            }
        } finally {
            crashSessionDir.deleteRecursively()
        }
    }

    @Test
    fun multiAccountProfilesKeepStrictCrashFileAndOverlayIsolationWithZeroCrossProfileLeak() = runBlocking {
        val book = Accounts.open(dir)
        val adoptedId = book.active.id
        val secondProfile = Profile(id = "second", folder = "p4k2q9")
        book.update { it.copy(profiles = it.profiles + secondProfile) }

        val pbFile = File(dir, SettingsStore.FILE_NAME)
        val store = SettingsStore(SettingsStore.openDataStore(pbFile))
        store.setResumeRewindMs(0L)

        val item = sampleItem(chatId = -777L, messageId = 15L)
        val adoptedStamp = Accounts.stamp

        // Adopted profile records a live 10 s heartbeat -> writes `last-position.bin`.
        store.heartbeatResumePosition(item.chatId, item.messageId, 360_000L, 1_800_000L, describe(item, 10_000L), owner = adoptedStamp, nowMs = 10_000L)
        assertTrue(File(dir, "last-position.bin").isFile)
        assertFalse(File(dir, "last-position-p4k2q9.bin").exists())
        assertEquals(360_000L, store.resumeStartFor(item))

        // Switch to second profile (`@p4k2q9:`): zero leak into second profile, and adopted profile flushes cleanly.
        book.update { it.copy(activeId = secondProfile.id) }
        val secondStamp = Accounts.stamp
        assertEquals(0L, store.resumePosition(item.chatId, item.messageId))
        assertEquals(0L, store.resumeStartFor(item))
        assertTrue(store.continueWatching.first().isEmpty())
        assertTrue(store.watchProgress.first().isEmpty())

        // Stale coroutine carrying adoptedStamp after the switch is dropped with zero effect on second profile.
        withContext(AccountOwner(adoptedStamp)) {
            val flushed = store.heartbeatResumePosition(item.chatId, item.messageId, 999_000L, 1_800_000L, describe(item, 20_000L), owner = adoptedStamp, nowMs = 20_000L)
            assertFalse(flushed)
        }
        assertEquals(0L, store.resumePosition(item.chatId, item.messageId))
        assertFalse(File(dir, "last-position-p4k2q9.bin").exists())

        // Second profile writes its own 10 s heartbeat -> `last-position-p4k2q9.bin`.
        store.heartbeatResumePosition(item.chatId, item.messageId, 720_000L, 1_800_000L, describe(item, 30_000L), owner = secondStamp, nowMs = 30_000L)
        val secondCrashFile = File(dir, "last-position-p4k2q9.bin")
        assertTrue(secondCrashFile.isFile)
        assertEquals(24L, secondCrashFile.length())
        assertEquals(720_000L, store.resumeStartFor(item))

        // Switch back to adopted profile: sees its own 360_000 ms (flushed on switch), never 720_000 or 999_000!
        book.update { it.copy(activeId = adoptedId) }
        assertEquals(360_000L, store.resumePosition(item.chatId, item.messageId))
        assertEquals(360_000L, store.resumeStartFor(item))

        // Purging second profile deletes its crash file and `@p4k2q9:` keys.
        // Simulate a leftover crash file for p4k2q9 and verify purge wipes it.
        LiveResumeHeartbeat.writeCrashFile(File(dir, LiveResumeHeartbeat.FILE_NAME), "p4k2q9", LiveResumeHeartbeat.Record(item.chatId, item.messageId, 720_000L))
        assertTrue(secondCrashFile.exists())
        book.purgeKeys("p4k2q9")
        assertFalse("profile purge must delete scoped crash file", secondCrashFile.exists())
    }

    @Test
    fun unboundSandboxStoreKeepsOverlayInMemoryAndNeverTouchesDisk() = runBlocking {
        val sandbox = InMemorySandboxStore()
        val store = SettingsStore(sandbox)
        val item = sampleItem()
        store.setResumeRewindMs(0L)

        store.heartbeatResumePosition(item.chatId, item.messageId, 400_000L, 1_800_000L, describe(item, 5_000L), nowMs = 5_000L)
        assertEquals(400_000L, store.resumeStartFor(item))
        assertEquals(400_000L, store.continueWatching.first().single().positionMs)
        assertTrue("sandbox directory stays completely empty", dir.listFiles().isNullOrEmpty())
    }
}
