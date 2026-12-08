package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.PreviewFrames
import com.tmplayer.data.PreviewStore
import com.tmplayer.data.Trickplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * A real frame of the video for the scrub card: [picture], the moment it shows ([atMs]), and
 * whether it is the picture of the moment asked for ([exact]) or only the nearest real one there
 * is, which the card dims and marks ([com.tmplayer.data.PreviewFace.Nearest]). Never a poster.
 */
class ScrubFrame(val picture: Bitmap, val atMs: Long, val exact: Boolean) {
    val held: PreviewFrames.Held get() = PreviewFrames.Held(atMs, exact)
}

/** Pictures for the scrub bar. See [Trickplay] for which positions get one. */
interface ScrubThumbnails {
    /**
     * Asks for the frame at [positionMs]. [onFrame] runs on the main thread, with the frame of the
     * moment, else the nearest real frame this source has, else null.
     */
    fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit)

    fun release()
}

/**
 * Frames read with Android's own `MediaMetadataRetriever`, from the file TDLib is writing, and our
 * own storyboard of them (TP1, 2026-12-08).
 *
 * Nothing here reaches the network. The retriever reads the local file, a finished one directly
 * and a partial one through [PartialFile], which answers every byte that is not on the disk with
 * zeros; [Trickplay.covered] makes sure no frame is asked for there, so the zeros are only what an
 * extractor sees while it sizes the file up. A container whose index sits at the end (an MP4
 * without "fast start") cannot be opened until that end is here, and simply gets no thumbnails.
 *
 * Every frame made, for a scrub or by [build] while the video plays (one about every ten seconds
 * of the downloaded part), is kept: the newest in memory, and all of them on the disk in
 * [PreviewStore] under the video's key, so a moment whose bytes are gone still has its picture,
 * and a moment with no picture of its own gets the nearest real one.
 *
 * One retriever, on one background thread, so a scrub never decodes two frames at once beside the
 * video that is already decoding, and only the newest request is worth finishing. Not on a
 * television, nor on a device short of memory (see `PlayerActivity.startTrickplay`).
 */
class TrickplayFrames(
    private val scope: CoroutineScope,
    private val path: () -> String?,
    private val spans: () -> List<Trickplay.Span>,
    private val complete: () -> Boolean,
    private val sizeBytes: () -> Long,
    private val durationMs: () -> Long,
    /** Opens a download kept in a picked folder (HX57), whose "path" is a `content://` string. */
    private val context: android.content.Context? = null,
    /** The video's name in [PreviewStore], null for one kept in memory only. Read on the main thread. */
    private val videoKey: () -> String? = { null },
    /** The profile the frames on the disk belong to: the one open when the player started. */
    private val stamp: AccountStamp = Accounts.stamp,
) : ScrubThumbnails {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.IO.limitedParallelism(1)

    private val cache = LruCache<Long, Bitmap>(CACHE_FRAMES)
    private var job: Job? = null
    private var building: Deferred<Boolean>? = null

    // Touched only on [worker].
    private var retriever: MediaMetadataRetriever? = null
    private var openedFor: Pair<String, Boolean>? = null
    private var failedFor: Pair<String, Boolean>? = null
    private var storedFor: String? = null
    private val stored = HashSet<Long>()

    /** The slots a frame was made or read for this video, readable from any thread (a hint, not the truth: [stored] and [cache] are). */
    private val made: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * When the file last failed to open, and how much of it was on the disk then. A file being
     * streamed often cannot be opened at first (an MKV's index, an MP4's moov at the end, is not
     * here yet), and used to be given up on for the rest of the session: no scrub pictures at all
     * while streaming. It is tried again once [RETRY_BYTES] more has arrived, or [RETRY_MS] on.
     */
    private var failedAt = 0L
    private var failedBytes = 0L

    override fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit) {
        val duration = durationMs()
        val at = PreviewFrames.clamp(positionMs, duration)
        val slot = Trickplay.bucketMs(at)
        val file = path()
        val done = complete()
        val key = videoKey()
        val readable = file != null && Trickplay.covered(at, duration, sizeBytes(), spans(), done)
        cache.get(slot)?.let {
            job?.cancel()
            onFrame(ScrubFrame(it, slot, exact = true))
            return
        }
        // The newest position is the only one still on screen when its frame lands.
        job?.cancel()
        job = scope.launch {
            // A decode of the exact place can take a while on a part still arriving: the nearest real
            // frame is on the card first (dimmed, with its time), the moment's own replaces it.
            if (readable) {
                val provisional = withContext(worker) { syncStored(key); nearest(key, at) }
                if (provisional != null && !provisional.exact) onFrame(provisional)
            }
            // Kept on the worker as soon as it is made: a decode cannot be stopped part way, and
            // one finished after the finger moved on used to be thrown away, so a drag that never
            // rested made frame after frame and kept none.
            val frame = withContext(worker) {
                syncStored(key)
                stored(key, slot)?.let { return@withContext ScrubFrame(it, slot, exact = true) }
                val made = if (readable && file != null) frameAt(file, done, slot)?.also { keep(key, slot, it) } else null
                made?.let { ScrubFrame(it, slot, exact = true) } ?: nearest(key, at)
            }
            onFrame(frame)
        }
    }

    /**
     * One more frame of our own storyboard, while the video plays at [playMs]: the next slot
     * [PreviewFrames.nextBuildSlot] names, whose bytes are here and which has no frame yet (all along
     * a file that is whole on this device, ten minutes either way of a part still arriving). True when
     * a frame was made, false when none could be (nothing left to make, the bytes not here, a file
     * that would not open), null when a scrub's frame or the last build is under way. Main thread.
     */
    suspend fun build(playMs: Long): Boolean? {
        if (job?.isActive == true || building?.isActive == true) return null
        val duration = durationMs()
        val file = path() ?: return false
        if (!PreviewFrames.buildableLength(duration)) return false
        val done = complete()
        val size = sizeBytes()
        val key = videoKey()
        val raw = spans()
        val run = scope.async(worker) {
            // Merged once, off the main thread, for the at most 121 slots looked at.
            val runs = Trickplay.merge(raw)
            syncStored(key)
            val have = HashSet<Long>(stored).apply { addAll(cache.snapshot().keys) }
            // A video kept in memory only fills its small cache once, so the frames of the played part are not made again and again.
            if (key == null && have.size >= MEMORY_ONLY_FRAMES) return@async false
            val slot = PreviewFrames.nextBuildSlot(playMs, duration, have, whole = done) { done || Trickplay.coveredIn(it, duration, size, runs) }
                ?: return@async false
            ensureActive()
            val frame = frameAt(file, done, slot) ?: return@async false
            keep(key, slot, frame)
            true
        }
        building = run
        return run.await()
    }

    /** Whether the slot of [positionMs] has no frame yet, for the player to read the picture on the screen only when it is wanted. */
    fun wantsScreenFrame(positionMs: Long): Boolean = Trickplay.bucketMs(positionMs) !in made

    /**
     * The picture on the screen at [positionMs] (read from the video surface, nothing decoded and
     * nothing downloaded for it): the frame of its slot where the slot has none. The first one is the
     * card's nearest frame from the first second of a video, whatever its container or how much of it
     * is on the disk. [picture] is the bitmap's to keep. Main thread.
     */
    fun keepScreenFrame(positionMs: Long, picture: Bitmap) {
        val slot = Trickplay.bucketMs(positionMs)
        val key = videoKey()
        scope.launch(worker) {
            syncStored(key)
            if (slot in stored || cache.get(slot) != null) {
                picture.recycle()
                return@launch
            }
            keep(key, slot, picture)
        }
    }

    /**
     * Lets go of the pictures made for the video before: a next episode played in the same player
     * must not be shown the last one's frames. The retriever opens the new file by itself.
     */
    fun forget() {
        job?.cancel()
        building?.cancel()
        cache.evictAll()
        made.clear()
    }

    override fun release() {
        job?.cancel()
        building?.cancel()
        scope.launch(worker) {
            val _ = runCatching { retriever?.release() }
            retriever = null
        }
        cache.evictAll()
    }

    /** The slots kept on the disk for [key], read once a video. Worker only. */
    private fun syncStored(key: String?) {
        if (key == storedFor) return
        storedFor = key
        stored.clear()
        made.clear()
        if (key != null) stored.addAll(runCatching { PreviewStore.slots(key, stamp) }.getOrDefault(emptySet()))
        made.addAll(stored)
    }

    /** The frame of [slot] from memory or the disk; a kept file that does not decode is dropped. Worker only. */
    private fun stored(key: String?, slot: Long): Bitmap? {
        cache.get(slot)?.let { return it }
        if (key == null || slot !in stored) return null
        val bytes = PreviewStore.read(key, slot, stamp)
        val picture = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        if (picture == null) {
            stored.remove(slot)
            PreviewStore.forget(key, slot, stamp)
            return null
        }
        cache.put(slot, picture)
        return picture
    }

    /** A frame just made: in memory, and on the disk where the video has a key. Worker only. */
    private fun keep(key: String?, slot: Long, picture: Bitmap) {
        cache.put(slot, picture)
        made.add(slot)
        if (key == null || slot in stored) return
        val bytes = runCatching {
            java.io.ByteArrayOutputStream().use { out ->
                picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        }.getOrNull() ?: return
        PreviewStore.keep(key, slot, bytes, stamp)
        stored.add(slot)
    }

    /** The real frame nearest [atMs] of those in memory and on the disk, for the card to dim; null for none. Worker only. */
    private fun nearest(key: String?, atMs: Long): ScrubFrame? {
        val held = HashSet<Long>(stored).apply { addAll(cache.snapshot().keys) }
        // A kept frame that turns out not to decode is dropped and the next nearest tried.
        repeat(NEAREST_TRIES) {
            val pick = PreviewFrames.pick(atMs, held) ?: return null
            stored(key, pick.atMs)?.let { return ScrubFrame(it, pick.atMs, pick.exact) }
            held.remove(pick.atMs)
        }
        return null
    }

    private fun onDisk(): Long = spans().sumOf { it.end - it.start }

    private fun frameAt(file: String, done: Boolean, slotMs: Long): Bitmap? {
        val key = file to done
        if (failedFor == key) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (onDisk() - failedBytes < RETRY_BYTES && now - failedAt < RETRY_MS) return null
            failedFor = null
        }
        val reader = if (openedFor == key) retriever else open(file, done, key)
        reader ?: return null
        val us = slotMs * 1_000
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                reader.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH_PX, HEIGHT_PX)
            } else {
                reader.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                    val scale = minOf(WIDTH_PX.toFloat() / full.width, HEIGHT_PX.toFloat() / full.height)
                    Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
                        .also { if (it !== full) full.recycle() }
                }
            }
        }.getOrNull()
    }

    private fun open(file: String, done: Boolean, key: Pair<String, Boolean>): MediaMetadataRetriever? {
        val _ = runCatching { retriever?.release() }
        retriever = null
        openedFor = null
        val reader = MediaMetadataRetriever()
        val opened = runCatching {
            when {
                context != null && com.tmplayer.data.StoredLocation.isDocument(file) ->
                    reader.setDataSource(context, android.net.Uri.parse(file))
                done -> reader.setDataSource(file)
                else -> reader.setDataSource(PartialFile(File(file), sizeBytes()))
            }
        }.isSuccess
        if (!opened) {
            val _ = runCatching { reader.release() }
            failedFor = key
            failedAt = android.os.SystemClock.elapsedRealtime()
            failedBytes = onDisk()
            return null
        }
        retriever = reader
        openedFor = key
        return reader
    }

    /**
     * A file still being written, presented at its full length. Bytes past what is on the disk
     * read as zeros rather than as the end of the file, which an extractor would take to mean the
     * video is shorter than it is.
     */
    private class PartialFile(file: File, private val fullSize: Long) : MediaDataSource() {
        private val access = RandomAccessFile(file, "r")

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= fullSize) return -1
            val wanted = minOf(size.toLong(), fullSize - position).toInt()
            val onDisk = access.length()
            var read = 0
            if (position < onDisk) {
                access.seek(position)
                read = access.read(buffer, offset, minOf(wanted.toLong(), onDisk - position).toInt()).coerceAtLeast(0)
            }
            if (read < wanted) buffer.fill(0, offset + read, offset + wanted)
            return wanted
        }

        override fun getSize(): Long = fullSize

        override fun close() {
            access.close()
        }
    }

    private companion object {
        /** About two minutes of bar at the 10 second step, a few megabytes at this size. */
        const val CACHE_FRAMES = 24

        /** Kept frames tried for the nearest before giving up on the disk. */
        const val NEAREST_TRIES = 4

        /** A video kept in memory only (protected or not checked yet) stops making frames of its own when the cache is this full. */
        const val MEMORY_ONLY_FRAMES = CACHE_FRAMES - 4

        /** Our own storyboard's frames on the disk: 320 by 180 at this quality is about 12 KB. */
        const val JPEG_QUALITY = 80

        /** A file that would not open is tried again after this much more of it, or this long. */
        const val RETRY_BYTES = 8L * 1024 * 1024
        const val RETRY_MS = 15_000L

        /** The picture's bounds; the retriever keeps the video's shape inside them. */
        const val WIDTH_PX = PreviewFrames.FRAME_WIDTH_PX
        const val HEIGHT_PX = PreviewFrames.FRAME_HEIGHT_PX
    }
}
