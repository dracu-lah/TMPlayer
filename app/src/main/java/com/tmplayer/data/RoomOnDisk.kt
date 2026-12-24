package com.tmplayer.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Whether the next video will fit, asked in one place so that every way of starting one gets the
 * same answer.
 *
 * [CacheShelf] does the arithmetic and knows nothing about a device; this gathers the facts to feed
 * it and carries out what it decides. It must not live in the screen a video is started from: the
 * in-player next-episode button and the autoplay countdown both go through `playEpisode`, which
 * starts the player directly, and a video reached that way has to be refused with the same clear
 * message as one pressed from the grid rather than stalling part way through.
 *
 * One decision, every caller, and no way to reach a video without passing through it.
 */
object RoomOnDisk {

    /**
     * What to do about a video, and what it costs to do it.
     *
     * [evict] is deliberately separate from the decision: the caller has to look at [plan] first,
     * because two of its three cases are answered on screen rather than on the disk.
     */
    class Decision internal constructor(
        val plan: CacheShelf.Plan,
        private val owners: Map<Int, ResumeRecord>,
    ) {
        /**
         * Deletes what the plan named and forgets the records that went with it.
         *
         * A record is dropped only once its bytes have actually gone. TDLib can refuse a delete,
         * and a record removed for a file still on the disk loses track of those bytes for good.
         *
         * The plan's ids are the ones [decide] measured, already resolved against this session,
         * so they are the ids the delete can trust.
         */
        suspend fun evict(context: Context) {
            val fileIds = (plan as? CacheShelf.Plan.Evict)?.fileIds ?: return
            val settings = SettingsStore(context)
            for (fileId in fileIds.toSet()) {
                val _ = runCatchingCancellable { Td.deleteFile(fileId, "room for the video being opened") }.logFailure("RoomOnDisk", "deleteFile")
                val record = owners[fileId] ?: continue
                val left = runCatchingCancellable { Td.localDownloadedBytes(fileId) }.getOrDefault(0L)
                if (left <= 0) { val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("RoomOnDisk", "settings.forgetCachedVideo") }
            }
        }
    }

    /**
     * True when [freeBytes] alone already fits [sizeBytes] plus [CacheShelf.HEADROOM_BYTES]
     * without touching TDLib or evicting the watch cache (which [WatchCache.claim] cleans up in the
     * background after open). An unknown or invalid [sizeBytes] (`<= 0`) never skips the cache
     * check.
     */
    internal fun hasRoomWithoutEviction(
        freeBytes: Long,
        sizeBytes: Long,
        partialBytes: Long = 0L,
        alreadyCached: Boolean = false,
    ): Boolean {
        if (alreadyCached) return true
        if (sizeBytes <= 0L || freeBytes < CacheShelf.HEADROOM_BYTES) return false
        val remaining = (sizeBytes - partialBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
        return freeBytes - CacheShelf.HEADROOM_BYTES >= remaining
    }

    /**
     * Measures the disk and asks [CacheShelf] what to do about [item].
     *
     * @param alreadyCached the whole video is already here, so nothing has to be fetched and
     *   nothing has to be given up for it.
     * @param partialBytes what an interrupted watch of this same video already left on the disk.
     *   Without it the shelf sees a full disk, frees some of it, and what it deletes is the half of
     *   the video the viewer came back to carry on from.
     */
    suspend fun decide(
        context: Context,
        item: MediaItem,
        alreadyCached: Boolean,
        partialBytes: Long,
        lowStorageAllowed: Boolean = true,
    ): Decision = withContext(Dispatchers.IO) {
        decide(
            item = item,
            alreadyCached = alreadyCached,
            partialBytes = partialBytes,
            readFreeBytes = { DiskSpace.read(context).freeBytes },
            loadSettings = { SettingsStore(context) },
            resolveFileId = { record ->
                Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
            },
            downloadedBytes = { fileId -> Td.localDownloadedBytes(fileId) },
            lowStorageAllowed = lowStorageAllowed,
        )
    }

    internal suspend fun decide(
        item: MediaItem,
        alreadyCached: Boolean,
        partialBytes: Long,
        readFreeBytes: () -> Long,
        loadSettings: () -> SettingsStore,
        /** The proven file of a record, or null: then it is neither offered for eviction nor forgotten. */
        resolveFileId: suspend (ResumeRecord) -> Int?,
        downloadedBytes: suspend (Int) -> Long,
        measureKept: (suspend (SettingsStore) -> Long)? = null,
        /** False for a stream to another app, which keeps what it reads whatever Low storage mode says. */
        lowStorageAllowed: Boolean = true,
        /** The proven file of a queued or downloaded video, for [notQueued]. */
        proveFile: suspend (Long, Long, Int, Long) -> Int? = ::provenFile,
    ): Decision = coroutineScope {
        if (alreadyCached) return@coroutineScope Decision(CacheShelf.Plan.Proceed, emptyMap())
        val free = readFreeBytes()
        if (hasRoomWithoutEviction(free, item.sizeBytes, partialBytes, alreadyCached = false)) {
            return@coroutineScope Decision(CacheShelf.Plan.Proceed, emptyMap())
        }
        val settings = loadSettings()

        // Every cached video, not just the most recent. A record whose file is no longer on the
        // disk holds nothing, so it is dropped rather than offered as room that never comes back.
        // Each is measured through the id the message answers with now, not the one saved with
        // the record: a saved id from an earlier session measures as zero, and the shelf would
        // plan against room that never comes back and refuse a video the disk has space for.
        val cachedRecords = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
        val owned = cachedRecords
            .map { record ->
                async {
                    val fileId = runCatching { resolveFileId(record) }.getOrNull() ?: return@async null
                    val bytes = runCatching { downloadedBytes(fileId) }.getOrDefault(0L)
                    if (bytes <= 0) null else CacheShelf.Held(fileId, bytes, record.updatedAt) to record
                }
            }
            .awaitAll()
            .filterNotNull()
        val offered = notQueued(settings, owned, proveFile)
        val held = offered.map { it.first }

        // A video the viewer downloaded on purpose is kept whole whatever the mode, so it needs
        // room for all of it; anything else is a stream, which Low storage mode lets start on room
        // for its rolling window alone, and which is offered the mode when that is all it lacks.
        val kept = runCatchingCancellable { settings.isKeptDownload(item.chatId, item.messageId) }.getOrDefault(false)
        val lowStorage = lowStorageAllowed && !kept && runCatchingCancellable { settings.lowStorageModeNow() }.getOrDefault(false)
        val plan = CacheShelf.plan(
            targetFileId = item.fileId,
            targetSizeBytes = item.sizeBytes,
            targetPartialBytes = partialBytes,
            alreadyCached = false,
            cached = held,
            freeBytes = free,
            lowStorage = lowStorage,
            streaming = !kept,
        )
        // The viewer's own downloads only ever feed the figure a refusal quotes, so they are
        // measured only when the answer is a refusal. Measuring them walks every download and can
        // ask Telegram about each message, which on a weak TV stick held up every press of Play.
        val answer = quoteKept(plan) { (measureKept ?: ::keptBytes)(settings) }
        Decision(answer, offered.associate { it.first.fileId to it.second })
    }

    /**
     * The cached videos that may be given up for room, as [WatchCacheRules.evictAllBut] has it:
     * never a downloaded, queued or busy one, by message or by file ([keptFiles]). None while a
     * list cannot be read.
     */
    internal suspend fun notQueued(
        settings: SettingsStore,
        owned: List<Pair<CacheShelf.Held, ResumeRecord>>,
        proveFile: suspend (Long, Long, Int, Long) -> Int? = ::provenFile,
    ): List<Pair<CacheShelf.Held, ResumeRecord>> {
        val kept = keptFiles(settings, proveFile) ?: return emptyList()
        val busy = OfflineDownloads.active.value.keys
        return owned.filterNot { (held, record) ->
            kept.holds(record, held.fileId) || held.fileId in busy || record.fileId in busy
        }
    }

    private suspend fun provenFile(chatId: Long, messageId: Long, fileId: Int, sizeBytes: Long): Int? =
        Td.provenFileId(chatId, messageId, fileId, sizeBytes)

    /** Fills in a refusal's [CacheShelf.Plan.NotEnoughSpace.reclaimBytes], calling [measure] only then. */
    internal suspend fun quoteKept(plan: CacheShelf.Plan, measure: suspend () -> Long): CacheShelf.Plan =
        if (plan is CacheShelf.Plan.NotEnoughSpace) plan.copy(reclaimBytes = measure()) else plan

    /**
     * What the viewer's own downloads take, which are never given up to make room. Measured only
     * so a refusal can say where the space went and point at the screen that manages them. Those
     * in the Downloads folder are measured there; the rest are still TDLib's to answer.
     */
    private suspend fun keptBytes(settings: SettingsStore): Long = coroutineScope {
        LocalDownloads.indexedBytes(settings) + runCatchingCancellable {
            settings.downloadHistory.first()
                .filter { it.localPath == null }
                .distinctBy { it.fileId }
                .map { record ->
                    async {
                        val fileId = runCatchingCancellable {
                            Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
                        }.getOrNull() ?: return@async 0L
                        Td.localDownloadedBytes(fileId).coerceAtLeast(0L)
                    }
                }
                .awaitAll()
                .sum()
        }.getOrDefault(0L)
    }
}
