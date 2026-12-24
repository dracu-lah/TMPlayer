package com.tmplayer.desktop.player

import com.tmplayer.data.CacheShelf
import com.tmplayer.data.KeptFiles
import com.tmplayer.data.ResumeRecord
import com.tmplayer.desktop.NotEnoughRoom
import com.tmplayer.data.DiskInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerMediaTest {

    private val mb = 1024L * 1024
    private val gb = 1024L * mb

    private fun cachedRecord(id: Int, updatedAt: Long) = ResumeRecord(
        chatId = 10L,
        messageId = id.toLong(),
        fileId = id,
        title = "Video $id",
        chatTitle = "Chat",
        positionMs = 0L,
        durationMs = 60_000L,
        sizeBytes = 1 * gb,
        durationSec = 60,
        updatedAt = updatedAt,
    )

    @Test
    fun ensureRoomFastPathsWithZeroTdlibCallsWhenFreeSpaceSuffices() = runTest {
        val tdlibCalls = AtomicInteger(0)
        val settingsCalls = AtomicInteger(0)
        val videoBytes = 700 * mb
        TelegramPlayerMedia.ensureRoomFor(
            sizeBytes = videoBytes,
            readDisk = { DiskInfo(freeBytes = videoBytes + CacheShelf.HEADROOM_BYTES, totalBytes = 100 * gb) },
            resolveTargetFileId = { tdlibCalls.incrementAndGet(); 99 },
            isComplete = { tdlibCalls.incrementAndGet(); false },
            targetDownloadedBytes = { tdlibCalls.incrementAndGet(); 0L },
            cachedRecords = { settingsCalls.incrementAndGet(); listOf(cachedRecord(1, 100L)) },
            resolveCachedFileId = { tdlibCalls.incrementAndGet(); it.fileId },
            cachedDownloadedBytes = { tdlibCalls.incrementAndGet(); 1 * gb },
            isKeptDownload = { settingsCalls.incrementAndGet(); false },
            isLowStorageMode = { settingsCalls.incrementAndGet(); false },
            enableLowStorageMode = {},
            askLowStorage = { false },
            sparedIds = { setOf(it) },
            kept = { KeptFiles(emptySet(), emptySet(), emptySet()) },
            deleteFile = { tdlibCalls.incrementAndGet() },
            forgetCached = { settingsCalls.incrementAndGet() },
            filesDir = File("/tmp/tmplayer-test"),
            fallbackFileId = 99,
        )
        assertEquals(0, tdlibCalls.get())
        assertEquals(0, settingsCalls.get())
    }

    @Test
    fun hasRoomWithoutEvictionHandlesUnknownAndOverflowingSizesSafely() {
        assertFalse(TelegramPlayerMedia.hasRoomWithoutEviction(freeBytes = 50 * gb, sizeBytes = 0L))
        assertFalse(TelegramPlayerMedia.hasRoomWithoutEviction(freeBytes = 50 * gb, sizeBytes = -1L))
        assertFalse(TelegramPlayerMedia.hasRoomWithoutEviction(freeBytes = 50 * gb, sizeBytes = Long.MAX_VALUE))
        assertFalse(TelegramPlayerMedia.hasRoomWithoutEviction(freeBytes = CacheShelf.HEADROOM_BYTES - 1, sizeBytes = 1L))
        assertTrue(TelegramPlayerMedia.hasRoomWithoutEviction(freeBytes = 1 * gb + CacheShelf.HEADROOM_BYTES, sizeBytes = 1 * gb))
    }

    @Test
    fun ensureRoomParallelizesTdlibQueriesAndEvictsOldestWhenTight() = runTest {
        val records = (1..5).map { i -> cachedRecord(id = i, updatedAt = i * 1_000L) }
        val deleted = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val forgotten = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val startVirtual = currentTime

        TelegramPlayerMedia.ensureRoomFor(
            sizeBytes = 2 * gb,
            readDisk = { DiskInfo(freeBytes = 1 * gb, totalBytes = 100 * gb) },
            resolveTargetFileId = { delay(100); 99 },
            isComplete = { false },
            targetDownloadedBytes = { 0L },
            cachedRecords = { delay(100); records },
            resolveCachedFileId = { delay(100); it.fileId },
            cachedDownloadedBytes = { delay(100); 1 * gb },
            isKeptDownload = { delay(100); false },
            isLowStorageMode = { delay(100); false },
            enableLowStorageMode = {},
            askLowStorage = { false },
            sparedIds = { setOf(it) },
            kept = { KeptFiles(emptySet(), emptySet(), emptySet()) },
            deleteFile = { id -> delay(50); deleted += id },
            forgetCached = { r -> forgotten += r.messageId },
            filesDir = File("/tmp/tmplayer-test"),
            fallbackFileId = 99,
        )

        val elapsedVirtual = currentTime - startVirtual
        // Sequential resolution of 5 cached records (200 ms each) + target + settings + 2 deletes would exceed 1,400 ms;
        // parallelized execution finishes in 350 ms virtual time.
        assertTrue("expected parallelized queries (< 500 ms virtual), got $elapsedVirtual ms", elapsedVirtual < 500L)
        assertEquals(setOf(1, 2), deleted.toSet())
        assertEquals(setOf(1L, 2L), forgotten.toSet())
    }

    @Test(expected = NotEnoughRoom::class)
    fun ensureRoomThrowsNotEnoughRoomWhenCacheCannotCoverShortfall() = runTest {
        TelegramPlayerMedia.ensureRoomFor(
            sizeBytes = 10 * gb,
            readDisk = { DiskInfo(freeBytes = 500 * mb, totalBytes = 100 * gb) },
            resolveTargetFileId = { 99 },
            isComplete = { false },
            targetDownloadedBytes = { 0L },
            cachedRecords = { listOf(cachedRecord(1, 100L)) },
            resolveCachedFileId = { it.fileId },
            cachedDownloadedBytes = { 1 * gb },
            isKeptDownload = { false },
            isLowStorageMode = { false },
            enableLowStorageMode = {},
            askLowStorage = { false },
            sparedIds = { setOf(it) },
            kept = { KeptFiles(emptySet(), emptySet(), emptySet()) },
            deleteFile = {},
            forgetCached = {},
            filesDir = File("/tmp/tmplayer-test"),
            fallbackFileId = 99,
        )
    }

    @Test
    fun mpvCachePauseWaitTiersAndAsyncPulledResumeGuards() {
        assertEquals(0.1, MpvPlaybackEngine.cachePauseWaitFor(local = true), 0.0001)
        assertEquals(0.25, MpvPlaybackEngine.cachePauseWaitFor(local = false), 0.0001)
        assertEquals(1.0, MpvPlaybackEngine.CACHE_PAUSE_WAIT_STEADY_SEC, 0.0001)

        // Fresher remote resume far from local applies while user hasn't scrubbed or progressed past slack.
        assertTrue(
            shouldApplyPulledResume(
                localSavedMs = 60_000L,
                openedAtMs = 60_000L,
                pulledMs = 300_000L,
                currentPositionMs = 62_000L,
                userSeeked = false,
                opened = true,
                playingPhase = true,
            ),
        )
        // Blocked once user scrubbed.
        assertFalse(
            shouldApplyPulledResume(
                localSavedMs = 60_000L,
                openedAtMs = 60_000L,
                pulledMs = 300_000L,
                currentPositionMs = 62_000L,
                userSeeked = true,
                opened = true,
                playingPhase = true,
            ),
        )
        // Blocked once playback progressed past RESUME_SYNC_SLACK_MS.
        assertFalse(
            shouldApplyPulledResume(
                localSavedMs = 60_000L,
                openedAtMs = 60_000L,
                pulledMs = 300_000L,
                currentPositionMs = 60_000L + RESUME_SYNC_SLACK_MS + 1L,
                userSeeked = false,
                opened = true,
                playingPhase = true,
            ),
        )
        // Ignored when remote agrees within slack.
        assertFalse(
            shouldApplyPulledResume(
                localSavedMs = 60_000L,
                openedAtMs = 60_000L,
                pulledMs = 65_000L,
                currentPositionMs = 61_000L,
                userSeeked = false,
                opened = true,
                playingPhase = true,
            ),
        )
    }

    private fun deletedForRoom(kept: KeptFiles?): List<Int> = kotlinx.coroutines.runBlocking {
        val deleted = java.util.Collections.synchronizedList(mutableListOf<Int>())
        try {
            TelegramPlayerMedia.ensureRoomFor(
                sizeBytes = 1 * gb,
                readDisk = { DiskInfo(freeBytes = 500 * mb, totalBytes = 100 * gb) },
                resolveTargetFileId = { 99 },
                isComplete = { false },
                targetDownloadedBytes = { 0L },
                cachedRecords = { listOf(cachedRecord(1, 100L)) },
                // The queued row still holds file 1; the record resolves to 20 after a restart.
                resolveCachedFileId = { 20 },
                cachedDownloadedBytes = { 2 * gb },
                isKeptDownload = { false },
                isLowStorageMode = { false },
                enableLowStorageMode = {},
                askLowStorage = { false },
                sparedIds = { setOf(it, 1) },
                kept = { kept },
                deleteFile = { deleted += it },
                forgetCached = {},
                filesDir = File("/tmp/tmplayer-test"),
                fallbackFileId = 99,
            )
        } catch (_: NotEnoughRoom) {
        }
        deleted.toList()
    }

    @Test
    fun aQueuedOrDownloadedVideoIsNeverRoomWhateverItsFileIdIsNow() {
        val record = cachedRecord(1, 100L)
        val message = setOf(record.chatId to record.messageId)
        val none = emptySet<Pair<Long, Long>>()
        assertEquals(listOf(20), deletedForRoom(KeptFiles(emptySet(), none, none)))
        assertEquals(emptyList<Int>(), deletedForRoom(KeptFiles(emptySet(), none, message)))
        assertEquals(emptyList<Int>(), deletedForRoom(KeptFiles(emptySet(), message, none)))
        assertEquals(emptyList<Int>(), deletedForRoom(KeptFiles(setOf(20), none, none)))
        assertEquals(emptyList<Int>(), deletedForRoom(null))
    }
}
