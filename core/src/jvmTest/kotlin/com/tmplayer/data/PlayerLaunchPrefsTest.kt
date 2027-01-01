package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.tmplayer.player.SpeedMemory
import com.tmplayer.player.SubtitleSize
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class PlayerLaunchPrefsTest {

    @Before
    fun setUp() {
        // Another test can leak an Accounts.open book; start from none.
        Accounts.resetForTest(null)
    }

    @After
    fun tearDown() {
        Accounts.resetForTest(null)
    }

    private class CountingDataStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        val subscriptions = AtomicInteger(0)
        override val data: Flow<Preferences> = delegate.data.onStart { subscriptions.incrementAndGet() }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            delegate.updateData(transform)
    }

    private fun sampleItem(chatId: Long = 10L, messageId: Long = 20L) = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = 55,
        title = "Episode 1",
        sizeBytes = 100_000_000L,
        durationSec = 1_800,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = "Show.S01E01.mp4",
    )

    @Test
    fun warmSnapshotEliminatesSequentialDataStoreReadsAndUpdatesEagerlyOnEdit() = runBlocking {
        val dir = Files.createTempDirectory("launch-prefs").toFile()
        val counting = CountingDataStore(SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME)))
        val store = SettingsStore(counting)

        // Ensure initial warm snapshot is populated (at most 1 background subscription + 1 cold read if still loading).
        val initial = store.playerLaunchPrefs()
        assertTrue(initial.autoplayNext)
        assertFalse(initial.nightMode)
        val baselineSubscriptions = counting.subscriptions.get()
        assertTrue("at most warm collector + single cold read", baselineSubscriptions in 1..2)
        assertNotNull(store.launchPrefs)

        // All 21+ player openItem reads hit the warm @Volatile snapshot with ZERO new DataStore subscriptions.
        val scopes = SpeedMemory.Scopes(series = "show", chat = "10")
        val item = sampleItem()
        assertEquals(true, store.autoplayNextNow())
        assertEquals(false, store.keepRepeatNow())
        assertEquals(false, store.downloadBeforePlayingNow())
        assertEquals(false, store.lowStorageModeNow())
        assertEquals(MobileData.Ask, store.mobileDataNow())
        assertEquals(false, store.saveMobileDataNow())
        assertEquals(null, store.downmixChoiceNow())
        assertEquals(false, store.volumeBoostNow())
        assertEquals(true, store.volumeWarningNow())
        assertEquals(false, store.hintSeenNow(HintIds.VOLUME_WARNING))
        assertEquals(false, store.scanThenJumpNow())
        assertEquals(false, store.nightModeNow())
        assertEquals(SettingsDefaults.evenVolume, store.evenVolumeNow())
        assertEquals(100, store.playerVolumeNow())
        assertEquals(false, store.skipSilenceNow())
        assertEquals(VideoDecoder.Automatic, store.videoDecoderNow())
        assertEquals(true, store.audioPassthroughNow())
        assertEquals(false, store.playbackStatsNow())
        assertEquals(SubtitleStyle(), store.subtitleStyleNow())
        assertEquals(TrackChoice(), store.trackChoice("Show"))
        assertEquals(1f, store.openingSpeed(null, scopes), 0.001f)
        assertEquals(SyncDelays(), store.syncDelays(10L, 20L))
        assertNull(store.videoSubtitleStyle(10L, 20L))
        assertNull(store.resumeRecord(10L, 20L))
        assertEquals(0L, store.resumeStartFor(item))
        assertFalse(store.isKeptDownload(10L, 20L))
        assertNull(store.enginePickNow(10L, 20L))
        assertFalse(store.lagQuietNow(10L, 20L))
        assertEquals(baselineSubscriptions, counting.subscriptions.get())

        // Eager edit updates both this SettingsStore and a fresh SettingsStore over the same DataStore immediately.
        store.setNightMode(true)
        store.setVolumeBoost(true)
        store.setSubtitleStyle(SubtitleStyle(size = SubtitleSize.Large))
        store.setSyncDelays(10L, 20L, SyncDelays(subtitleMs = 400L, audioMs = -100L))

        assertTrue(store.launchPrefs?.nightMode == true)
        assertTrue(store.launchPrefs?.volumeBoost == true)
        assertEquals(SubtitleSize.Large, store.subtitleStyleNow().size)
        assertEquals(SyncDelays(subtitleMs = 400L, audioMs = -100L), store.syncDelays(10L, 20L))

        val secondWrapper = SettingsStore(counting)
        assertTrue(secondWrapper.launchPrefs?.nightMode == true)
        assertEquals(baselineSubscriptions, counting.subscriptions.get())
    }

    @Test
    fun profileSwitchInvalidatesAndRebindsAccountKeysWhileKeepingDeviceSettings() = runBlocking {
        val dir = Files.createTempDirectory("launch-prefs-accounts").toFile()
        val book = Accounts.open(dir)
        val adoptedId = book.active.id
        val ds = SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME))
        val store = SettingsStore(ds)
        val item = sampleItem(chatId = 50L, messageId = 60L)

        // Adopted profile writes account data + a shared device setting.
        store.setNightMode(true)
        store.setResumeRewindMs(0L)
        store.saveResumePosition(
            chatId = 50L,
            messageId = 60L,
            positionMs = 420_000L,
            durationMs = 1_800_000L,
            description = ResumeRecord.encode(
                fileId = 55,
                title = item.title,
                chatTitle = "Shows",
                sizeBytes = item.sizeBytes,
                durationSec = item.durationSec,
                updatedAt = 1_000L,
            ),
        )
        store.setSyncDelays(50L, 60L, SyncDelays(subtitleMs = 500L))
        store.noteDownload(item, "Shows", localPath = "/tmp/ep1.mp4")

        assertEquals(420_000L, store.resumeStartFor(item))
        // Past the end of a shorter copy: from the beginning (ResumeRewind.inside).
        assertEquals(0L, store.resumeStartFor(item.copy(durationSec = 300)))
        assertEquals(500L, store.syncDelays(50L, 60L).subtitleMs)
        assertTrue(store.isKeptDownload(50L, 60L))
        assertTrue(store.nightModeNow())

        // Add and activate a second profile (@folder: keys).
        val secondProfile = Profile(id = "second", folder = "p4k2q9")
        book.update { it.copy(profiles = it.profiles + secondProfile, activeId = secondProfile.id) }

        // Account keys must be clean for the second profile, while device settings stay shared.
        assertEquals(0L, store.resumeStartFor(item))
        assertNull(store.resumeRecord(50L, 60L))
        assertEquals(0L, store.syncDelays(50L, 60L).subtitleMs)
        assertFalse(store.isKeptDownload(50L, 60L))
        assertTrue(store.nightModeNow())
        assertNotNull(store.launchPrefs)

        // Write a different resume position on the second profile.
        store.saveResumePosition(
            chatId = 50L,
            messageId = 60L,
            positionMs = 900_000L,
            durationMs = 1_800_000L,
            description = ResumeRecord.encode(
                fileId = 55,
                title = item.title,
                chatTitle = "Shows",
                sizeBytes = item.sizeBytes,
                durationSec = item.durationSec,
                updatedAt = 3_000L,
            ),
        )
        assertEquals(900_000L, store.resumeStartFor(item))

        // Switch back to the adopted profile: its own 420_000 ms place and download return cleanly.
        book.update { it.copy(activeId = adoptedId) }
        assertEquals(420_000L, store.resumeStartFor(item))
        assertEquals(500L, store.syncDelays(50L, 60L).subtitleMs)
        assertTrue(store.isKeptDownload(50L, 60L))
    }

    @Test
    fun accountOwnerScopedEditUpdatesWarmSnapshotEagerlyWhileStaleOwnerDoesNotPoison() = runBlocking {
        val dir = Files.createTempDirectory("launch-prefs-owner").toFile()
        val book = Accounts.open(dir)
        val raw = SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME))
        // Emit only the initial snapshot on `data` and hold subsequent emissions so any update
        // seen in `launchPrefs` must come from `onDirectEdited` rather than async flow collection.
        val initialDelivered = CompletableDeferred<Unit>()
        val heldFlowStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                emit(raw.data.first())
                initialDelivered.complete(Unit)
                emptyFlow<Preferences>().collect {}
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                raw.updateData(transform)
        }
        val store = SettingsStore(heldFlowStore)
        // The collector's one emission must land before any edit, or a slow read on a busy machine
        // delivers that stale snapshot after the edit and overwrites it.
        initialDelivered.await()
        val item = sampleItem(chatId = 77L, messageId = 88L)
        store.setResumeRewindMs(0L)
        assertEquals(0L, store.playerLaunchPrefs().resumeStartFor(item))

        val activeStamp = Accounts.stamp
        withContext(AccountOwner(activeStamp)) {
            store.saveResumePosition(
                chatId = 77L,
                messageId = 88L,
                positionMs = 360_000L,
                durationMs = 1_800_000L,
                description = ResumeRecord.encode(
                    fileId = 55,
                    title = item.title,
                    chatTitle = "Shows",
                    sizeBytes = item.sizeBytes,
                    durationSec = item.durationSec,
                    updatedAt = 5_000L,
                ),
            )
        }
        // Updated eagerly on edit even without `data` flow re-emitting.
        assertEquals(360_000L, store.launchPrefs?.resumeStartFor(item))

        // Switch to a second profile, then attempt a late write under the old profile's AccountOwner.
        val secondProfile = Profile(id = "second", folder = "p9z8x7")
        book.update { it.copy(profiles = it.profiles + secondProfile, activeId = secondProfile.id) }
        assertEquals(0L, store.playerLaunchPrefs().resumeStartFor(item))

        withContext(AccountOwner(activeStamp)) {
            store.saveResumePosition(
                chatId = 77L,
                messageId = 88L,
                positionMs = 720_000L,
                durationMs = 1_800_000L,
                description = ResumeRecord.encode(
                    fileId = 55,
                    title = item.title,
                    chatTitle = "Shows",
                    sizeBytes = item.sizeBytes,
                    durationSec = item.durationSec,
                    updatedAt = 6_000L,
                ),
            )
        }
        // Stale owner's write is dropped and never poisons the active profile's warm snapshot.
        assertEquals(0L, store.launchPrefs?.resumeStartFor(item))
        assertNull(store.launchPrefs?.resumeRecord(77L, 88L))
    }
}
