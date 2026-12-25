package com.tmplayer.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * What TMPlayer is holding, split three ways, worked out in one place for both screens that show it.
 *
 * One split, and it is by ownership, because that is the question somebody looking at these panels
 * is actually asking: how much of this did I ask for, how much of it merely happened, and how much
 * is neither. Every part is measured on the disk ([StorageLedger]), so each figure is what
 * clearing it gives back.
 */
data class StorageSplit(
    /** Videos the viewer ticked, which nothing removes but the viewer. */
    val downloadBytes: Long,
    /** Videos left behind by playing something, strays on the disk included. */
    val cachedBytes: Long,
    /** How many of those there are, so a row can say "4 videos" rather than name one of them. */
    val cachedCount: Int,
    /** TDLib's picture folders: what clearing its pictures deletes ([StorageLedger.pictureBytes]). */
    val otherBytes: Long,
    /** Every part added up. */
    val totalBytes: Long,
    /**
     * The video files on the disk that no record names, counted in [cachedBytes]: listed on their
     * own in the Cached tab, so space the device reports is never space nothing on screen owns.
     */
    val strays: List<WatchCacheRules.Stray> = emptyList(),
    /**
     * What the downloads that have not finished hold, paused, failed or still arriving: kept out
     * of [otherBytes], where it once sat as "pictures" nobody could find (user, 2026-10-18).
     */
    val unfinishedBytes: Long = 0,
    /** How many of those there are. */
    val unfinishedCount: Int = 0,
    /** The online posters and backdrops, beside TDLib's own pictures. Counted in [totalBytes]. */
    val posterBytes: Long = 0,
) {
    /** The unmatched files' share of [cachedBytes]. */
    val strayBytes: Long get() = strays.sumOf { it.bytes }

    /** Every picture: TDLib's thumbnails and previews with the online posters. */
    val pictureBytes: Long get() = otherBytes + posterBytes

    /** The chart's figures, against a disk of [disk]. */
    fun chart(disk: DiskInfo): StorageChart.Figures = StorageChart.Figures(
        downloads = downloadBytes,
        unfinished = unfinishedBytes,
        recent = (cachedBytes - strayBytes).coerceAtLeast(0),
        unmatched = strayBytes,
        pictures = pictureBytes,
        deviceTotal = disk.totalBytes,
        deviceFree = disk.freeBytes,
    )

    companion object {
        val EMPTY = StorageSplit(0, 0, 0, 0, 0)

        /**
         * Measures the disk. Slow enough to want a background thread: a TDLib round trip per
         * record, plus a walk of the files directory.
         */
        suspend fun measure(context: Context, settings: SettingsStore = SettingsStore(context)): StorageSplit = withContext(Dispatchers.IO) {
            val history = runCatchingCancellable { settings.downloadHistory.first() }.getOrNull()
            val indexedBytes = LocalDownloads.indexedBytes(settings)
            // Every record, not one per stored id: two can carry one number from different runs.
            val kept = history.orEmpty().filter { it.localPath == null }
            // Matched on the message as well as the file. TDLib does not promise the same file id
            // for the same video twice: watching it and then downloading it can produce two ids
            // for one file on disk, so matching only on the id counts the download a second time
            // as cache. Eviction matches on the message, so this must too.
            val keptMessages = history.orEmpty().map { it.chatId to it.messageId }.toSet()

            // A video can be both, if it was watched and then downloaded. It belongs to the viewer
            // then, and counting it in both halves would have the figures overrun the total.
            // The downloads that have not finished. Moving ones are whole and about to be in the
            // folder, so they are left to the next measurement.
            val unfinished = OfflineDownloads.active.value.values
                .filter { it.stage != OfflineDownloads.Stage.Moving && it.downloadedBytes > 0 }
            val unfinishedIds = unfinished.map { it.fileId }.toSet()
            val cachedRead = runCatchingCancellable { settings.cachedVideosNow() }.getOrNull()
            val cachedRecords = cachedRead.orEmpty()
                .filter { (it.chatId to it.messageId) !in keptMessages }

            // Every stored id proven in this session before anything is measured from it, and all
            // of them at once rather than one after another. Unproven is 0, which answers nothing.
            suspend fun proven(chatId: Long, messageId: Long, fileId: Int, sizeBytes: Long): Int =
                runCatchingCancellable { Td.provenFileId(chatId, messageId, fileId, sizeBytes) }.getOrNull() ?: 0
            val keptNow = kept
                .map { r -> async { r to proven(r.chatId, r.messageId, r.fileId, r.sizeBytes) } }
                .awaitAll()
                .distinctBy { it.second }
            val keptIds = keptNow.map { it.second }.toSet()
            val cachedNow = cachedRecords
                .map { r -> async { r to proven(r.chatId, r.messageId, r.fileId, r.sizeBytes) } }
                .awaitAll()
                .filter { it.second !in keptIds }
            // A paused row's part file has no record yet, so the stored queue is proven too.
            val queued = runCatchingCancellable { settings.downloadQueueNow() }.getOrNull()
            val queuedNow = queued.orEmpty()
                .map { r -> async { proven(r.chatId, r.messageId, r.fileId, r.sizeBytes) } }
                .awaitAll()
            // With one file unproven, or a list unread, any file on the disk may be one of them.
            val allProven = history != null && cachedRead != null && queued != null && 0 !in queuedNow &&
                keptNow.none { it.second == 0 } && cachedNow.none { it.second == 0 }

            val keptBytes = keptNow.map { (_, id) ->
                async { runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L) }
            }
            val cachedBytesEach = cachedNow.map { (_, id) ->
                async { runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L) }
            }
            val legacyDownloads = StorageLedger.oncePerFile(keptNow.map { it.second }.zip(keptBytes.awaitAll()), { it.first }, { it.second })
                .sumOf { it.second }
            val downloads = legacyDownloads + indexedBytes
            // One file once, however many records name it, by the id this session knows it by:
            // a stored id can be stale, so two records of one file can carry two ids. A recently
            // played video being saved to Downloads is counted there, once.
            val held = StorageLedger.oncePerFile(
                cachedNow.map { it.second }.zip(cachedBytesEach.awaitAll()).filter { (id, _) -> id !in unfinishedIds },
                fileId = { it.first },
                bytes = { it.second },
            )
            var cached = held.sumOf { it.second }
            var count = held.size

            // And the videos on the disk that no record names, or the panels quote a couple of
            // hundred megabytes on a device Android reports as weighing two gigabytes.
            //
            // Anything the queue is fetching this moment counts as accounted for: a download is
            // only written to the history once it finishes, so without this a half-arrived video
            // is filed under "cached videos" and Clear offers to free the download being waited on.
            val knownIds = (
                cachedNow.map { it.second } + keptNow.map { it.second } +
                    queuedNow + OfflineDownloads.active.value.keys
                ).distinct()
            val accounted = knownIds
                .map { id -> async { runCatchingCancellable { Td.localPathAnyway(id) }.getOrNull() } }
                .awaitAll()
                .filterNotNull()
            // An id TDLib will not resolve looks exactly like a video nobody owns. Skipping the
            // walk whenever one failed hid every stray, which is how a 2.5 GB video stayed on a
            // phone with nothing on the Cached tab. So the walk always runs, and while some known
            // file did not answer, a file the size of one of those videos is taken to be it and
            // left out, so the viewer's own download is never offered for clearing.
            val unanswered = if (accounted.size == knownIds.size) emptySet() else
                (cachedRecords + kept).map { it.sizeBytes }.filter { it > 0 }.toSet()
            val strays = runCatching { if (allProven) WatchCache.strays(context, accounted.toSet()) else emptyList() }
                .getOrDefault(emptyList())
                .filterNot { stray -> unanswered.any { size -> sameSize(stray.length, size) } }
            cached += strays.sumOf { it.bytes }
            count += strays.size

            val unfinishedBytes = unfinished.sumOf { it.downloadedBytes }
            // TDLib's picture folders, measured rather than taken as what is left of TDLib's quick
            // estimate once the videos are out: that remainder held stray videos and the estimate's
            // own drift, which clearing pictures never deletes (Q2).
            val tdPictures = StorageLedger.tdPictures()
            val posters = StorageLedger.ownPictures()

            StorageSplit(
                downloadBytes = downloads,
                cachedBytes = cached,
                cachedCount = count,
                otherBytes = tdPictures,
                totalBytes = downloads + cached + unfinishedBytes + tdPictures + posters,
                strays = strays,
                unfinishedBytes = unfinishedBytes,
                unfinishedCount = unfinished.size,
                posterBytes = posters,
            )
        }

        /** Within half a megabyte: a whole file on the disk against the size Telegram gives for it. */
        private fun sameSize(onDisk: Long, told: Long): Boolean = kotlin.math.abs(onDisk - told) <= 512 * 1024
    }
}
