package com.tmplayer.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The viewer's own downloads are measured only for a refusal, and when free space already fits the
 * video plus headroom, [RoomOnDisk.decide] returns immediately with zero TDLib calls.
 */
class RoomOnDiskTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun sampleItem(sizeBytes: Long, fileId: Int = 42) = MediaItem(
        chatId = 100L,
        messageId = 200L,
        fileId = fileId,
        title = "Sample",
        sizeBytes = sizeBytes,
        durationSec = 120,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = "sample.mp4",
    )

    @Test
    fun aPlayThatFitsNeverMeasuresTheDownloads() = runTest {
        var measured = 0
        val plan = RoomOnDisk.quoteKept(CacheShelf.Plan.Proceed) { measured++; 5L }
        assertEquals(CacheShelf.Plan.Proceed, plan)
        assertEquals(0, measured)
    }

    @Test
    fun anEvictionNeverMeasuresTheDownloads() = runTest {
        var measured = 0
        val evict = CacheShelf.Plan.Evict(listOf(1, 2), 300L)
        val plan = RoomOnDisk.quoteKept(evict) { measured++; 5L }
        assertEquals(evict, plan)
        assertEquals(0, measured)
    }

    @Test
    fun aRefusalQuotesWhatTheDownloadsHold() = runTest {
        var measured = 0
        val refusal = CacheShelf.Plan.NotEnoughSpace(shortfallBytes = 100L, reclaimBytes = 0L, fitsInLowStorage = true)
        val plan = RoomOnDisk.quoteKept(refusal) { measured++; 4_000L }
        assertEquals(refusal.copy(reclaimBytes = 4_000L), plan)
        assertEquals(1, measured)
    }

    @Test
    fun sufficientFreeSpaceFastPathsWithZeroTdlibOrSettingsCalls() = runTest {
        val videoBytes = 500L * 1024 * 1024
        var tdlibCalls = 0
        var settingsLoads = 0
        val decision = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = videoBytes),
            alreadyCached = false,
            partialBytes = 0L,
            readFreeBytes = { videoBytes + CacheShelf.HEADROOM_BYTES },
            loadSettings = {
                settingsLoads++
                error("SettingsStore should not be opened on the fast path")
            },
            resolveFileId = {
                tdlibCalls++
                it.fileId
            },
            downloadedBytes = {
                tdlibCalls++
                0L
            },
        )
        assertEquals(CacheShelf.Plan.Proceed, decision.plan)
        assertEquals(0, tdlibCalls)
        assertEquals(0, settingsLoads)
    }

    @Test
    fun alreadyCachedFastPathsWithoutReadingDiskOrTdlib() = runTest {
        var diskReads = 0
        var tdlibCalls = 0
        val decision = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = 2L * 1024 * 1024 * 1024),
            alreadyCached = true,
            partialBytes = 0L,
            readFreeBytes = { diskReads++; 0L },
            loadSettings = { error("unused") },
            resolveFileId = { tdlibCalls++; it.fileId },
            downloadedBytes = { tdlibCalls++; 0L },
        )
        assertEquals(CacheShelf.Plan.Proceed, decision.plan)
        assertEquals(0, diskReads)
        assertEquals(0, tdlibCalls)
    }

    @Test
    fun unknownOrOverflowingSizeNeverSkipsCacheInspection() = runTest {
        assertFalse(RoomOnDisk.hasRoomWithoutEviction(freeBytes = 10L * 1024 * 1024 * 1024, sizeBytes = 0L))
        assertFalse(RoomOnDisk.hasRoomWithoutEviction(freeBytes = 10L * 1024 * 1024 * 1024, sizeBytes = -50L))
        assertFalse(RoomOnDisk.hasRoomWithoutEviction(freeBytes = 10L * 1024 * 1024 * 1024, sizeBytes = Long.MAX_VALUE))
        assertFalse(RoomOnDisk.hasRoomWithoutEviction(freeBytes = CacheShelf.HEADROOM_BYTES - 1, sizeBytes = 1024L))
        assertTrue(
            RoomOnDisk.hasRoomWithoutEviction(
                freeBytes = 300L * 1024 * 1024 + CacheShelf.HEADROOM_BYTES,
                sizeBytes = 500L * 1024 * 1024,
                partialBytes = 200L * 1024 * 1024,
            ),
        )

        val storeFile = temp.newFile("room-unknown.preferences_pb")
        val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath { storeFile.absolutePath.toPath() })
        settings.rememberCachedVideo(sampleItem(sizeBytes = 700L * 1024 * 1024, fileId = 7), "Chat")
        var tdlibCalls = 0
        val decision = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = 0L, fileId = 99),
            alreadyCached = false,
            partialBytes = 0L,
            readFreeBytes = { 10L * 1024 * 1024 * 1024 },
            loadSettings = { settings },
            resolveFileId = { tdlibCalls++; it.fileId },
            downloadedBytes = { tdlibCalls++; 700L * 1024 * 1024 },
            measureKept = { 0L },
        )
        assertEquals(CacheShelf.Plan.Evict(listOf(7), 700L * 1024 * 1024), decision.plan)
        assertEquals(2, tdlibCalls)
    }

    @Test
    fun tightFreeSpaceQueriesTdlibAndEvictsPreviousCachedVideo() = runTest {
        val storeFile = temp.newFile("room-tight.preferences_pb")
        val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath { storeFile.absolutePath.toPath() })
        settings.rememberCachedVideo(sampleItem(sizeBytes = 800L * 1024 * 1024, fileId = 11), "Chat")
        var tdlibCalls = 0
        val decision = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = 600L * 1024 * 1024, fileId = 12),
            alreadyCached = false,
            partialBytes = 0L,
            readFreeBytes = { 500L * 1024 * 1024 },
            loadSettings = { settings },
            resolveFileId = { tdlibCalls++; it.fileId },
            downloadedBytes = { tdlibCalls++; 800L * 1024 * 1024 },
            measureKept = { 0L },
        )
        assertEquals(CacheShelf.Plan.Evict(listOf(11), 800L * 1024 * 1024), decision.plan)
        assertEquals(2, tdlibCalls)
    }

    /** A stream to another app: the watched video is given up whatever Low storage mode says. */
    @Test
    fun aStreamForAnotherAppGivesUpTheWatchedVideoFirst() = runTest {
        val gb = 1024L * 1024 * 1024
        val store = PreferenceDataStoreFactory.createWithPath(
            scope = backgroundScope,
            produceFile = { temp.newFolder().resolve("s.preferences_pb").absolutePath.toPath() },
        )
        val settings = SettingsStore(store)
        settings.rememberCachedVideo(sampleItem(sizeBytes = 3 * gb, fileId = 7).copy(messageId = 201L), "Chat")
        val decision = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = 2 * gb),
            alreadyCached = false,
            partialBytes = 0L,
            readFreeBytes = { gb + gb / 2 },
            loadSettings = { settings },
            resolveFileId = { it.fileId },
            downloadedBytes = { 3 * gb },
            measureKept = { 0L },
            lowStorageAllowed = false,
        )
        assertTrue(decision.plan is CacheShelf.Plan.Evict)
    }

    @Test
    fun aQueuedOrBusyVideoIsNeverGivenUpForRoom() = runTest {
        val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath { temp.newFile("room-queued.preferences_pb").absolutePath.toPath() })
        val gb = 1024L * 1024 * 1024
        settings.rememberCachedVideo(sampleItem(sizeBytes = gb, fileId = 7), "Chat")
        suspend fun plan() = RoomOnDisk.decide(
            item = sampleItem(sizeBytes = 0L, fileId = 99),
            alreadyCached = false,
            partialBytes = 0L,
            readFreeBytes = { 0L },
            loadSettings = { settings },
            resolveFileId = { it.fileId },
            downloadedBytes = { gb },
            measureKept = { 0L },
        ).plan
        assertEquals(CacheShelf.Plan.Evict(listOf(7), gb), plan())
        val cached = settings.cachedVideosNow().single()
        val request = DownloadRequest(
            fileId = 7, title = "v", sizeBytes = gb, chatId = cached.chatId, messageId = cached.messageId,
            chatTitle = "c", durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        // Queued by message, whatever id the row holds.
        settings.saveDownloadQueue(listOf(request.copy(fileId = 8)), database = "db")
        assertEquals(CacheShelf.Plan.Proceed, plan())
        settings.saveDownloadQueue(emptyList(), database = "db")
        OfflineDownloads.note(OfflineDownloads.Progress(request.copy(messageId = 1234), 0, gb, OfflineDownloads.Stage.Paused, order = 0))
        try {
            assertEquals(CacheShelf.Plan.Proceed, plan())
        } finally {
            OfflineDownloads.forget(7)
        }
    }

    private suspend fun planOver(settings: SettingsStore, gb: Long) = RoomOnDisk.decide(
        item = sampleItem(sizeBytes = 0L, fileId = 99),
        alreadyCached = false,
        partialBytes = 0L,
        readFreeBytes = { 0L },
        loadSettings = { settings },
        resolveFileId = { 7 },
        downloadedBytes = { gb },
        measureKept = { 0L },
        proveFile = { chat, _, _, _ -> if (chat == 500L) 7 else null },
    ).plan

    private fun queuedElsewhere(gb: Long) = DownloadRequest(
        fileId = 3, title = "Sample", sizeBytes = gb, chatId = 500, messageId = 9, chatTitle = "Other",
        durationSec = 120, mimeType = "video/mp4", fileName = "sample.mp4",
    )

    @Test
    fun theSameFileQueuedFromAnotherChatIsNeverRoom() = runTest {
        val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath { temp.newFile("room-other.preferences_pb").absolutePath.toPath() })
        val gb = 1024L * 1024 * 1024
        settings.rememberCachedVideo(sampleItem(sizeBytes = gb, fileId = 7), "Chat")
        assertTrue(planOver(settings, gb) is CacheShelf.Plan.Evict)
        // Queued from chat 500 before a restart: stored as file 3, the message answers 7 now.
        settings.saveDownloadQueue(listOf(queuedElsewhere(gb)), database = "db")
        assertFalse(planOver(settings, gb) is CacheShelf.Plan.Evict)
    }

    @Test
    fun aFinishedDownloadStillInTelegramsFolderIsNeverRoom() = runTest {
        val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath { temp.newFile("room-finished.preferences_pb").absolutePath.toPath() })
        val gb = 1024L * 1024 * 1024
        settings.rememberCachedVideo(sampleItem(sizeBytes = gb, fileId = 7), "Chat")
        settings.noteDownload(sampleItem(sizeBytes = gb, fileId = 3).copy(chatId = 500, messageId = 9), "Other")
        assertFalse(planOver(settings, gb) is CacheShelf.Plan.Evict)
    }
}
