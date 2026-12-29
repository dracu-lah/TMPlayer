package com.tmplayer.data

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.tmplayer.online.AskDevice
import com.tmplayer.online.TurnGate
import com.tmplayer.online.Turns

/**
 * Telegram thumbnail data for media previews.
 *
 * Telegram ships a few-hundred-byte blurred JPEG inside every message, so a card can show
 * something the instant it scrolls into view, then swap in the real thumbnail once TDLib has
 * fetched it. No image library involved: these are tiny bitmaps and a 1 GB stick appreciates
 * the missing dependency.
 *
 * The cache and the fetching are shared; turning bytes into an [ImageBitmap] is each platform's
 * (`ThumbnailDecoding.kt`: `BitmapFactory` on Android, Skia on the desktop).
 */
object Thumbnails {

    /**
     * Sized from the device rather than fixed.
     *
     * A flat figure is a large share of the heap on a 1 GB stick, whose per-app limit is around
     * 96 MB, and a rounding error on a phone with 8 GB. An eighth of the heap is the figure image
     * libraries settle on for the same reason.
     */
    @Volatile
    private var cache = newCache(CACHE_BYTES)

    /**
     * Asked before a thumbnail is fetched over the network. Android installs its `NetworkMonitor`;
     * with nothing installed every fetch is allowed to try.
     */
    @Volatile
    var connectivity: Connectivity? = null

    private fun newCache(bytes: Int) = SizedLru<String, ImageBitmap>(bytes) { it.byteCount() }

    init {
        Turns.device = {
            when {
                com.tmplayer.ui.theme.Motion.television -> AskDevice.Television
                light -> AskDevice.Weak
                else -> AskDevice.Strong
            }
        }
        // A TDLib file id means a file in one account's database only: account A's chat picture
        // and account B's own photo can both be file 5. What the old profile decoded is let go on
        // a switch, and every key also carries the profile's stamp ([ThumbnailKeys]), so a decode
        // that was still running when the switch came lands under the old profile's keys.
        Accounts.onSwitch { cache.evictAll() }
    }

    /** Called once at start-up, before anything has been cached. */
    fun sizeFor(memoryClassMb: Int) {
        memoryClass = memoryClassMb
        cache = newCache(budget())
    }

    @Volatile
    private var memoryClass = 0

    /**
     * Whether [mini] blurs the inline preview. Always on, except in the promo build, whose demo
     * pictures are full size: blurred, the screenshots' chat photos read as a smudge, where a
     * real account's are sharp the moment their own file arrives.
     */
    @Volatile
    var softenMini: Boolean = true

    /**
     * Smaller pictures (Fast mode, or the older "Lighter pictures" choice): thumbnails, posters and stills decoded at [lighter] widths. Set from the stored choice; a
     * change empties the cache, since what is in it was decoded at the other size. Snapshot
     * state, so the lists already on screen take the new look-ahead and art at once.
     */
    var light: Boolean
        get() = lightState.value
        set(value) {
            if (lightState.value == value) return
            lightState.value = value
            cache = newCache(budget())
        }

    private val lightState = androidx.compose.runtime.mutableStateOf(false)

    // Half only where memory is short ([DeviceMemory.short]), not for [light]: a slow phone with 6 GB
    // would decode every picture again on each scroll back.
    internal fun budget(): Int {
        val half = DeviceMemory.short
        if (fixedBudget > 0) return if (half) fixedBudget / 2 else fixedBudget
        if (memoryClass <= 0) return if (half) CACHE_BYTES / 2 else CACHE_BYTES
        val fraction = if (half) CACHE_HEAP_FRACTION * 2 else CACHE_HEAP_FRACTION
        return (memoryClass * 1024 * 1024 / fraction).coerceIn(MIN_CACHE_BYTES, MAX_CACHE_BYTES)
    }

    /** A decode width under [light]: three fifths, and never below what a small tile needs. */
    // A television always: its posters are drawn about 250 px wide, and each picture decoded
    // larger was a bigger upload to a TV stick's GPU as a row moved (measured on a Mi TV, 1 GB).
    // [full] is for the one wide hero picture, which a television draws across the whole screen: it
    // skips the television cut (not the "Lighter pictures" setting).
    fun lighter(maxWidth: Int, full: Boolean = false): Int = if (light || (com.tmplayer.ui.theme.Motion.television && !full)) (maxWidth * 3 / 5).coerceAtLeast(LIGHT_MIN_WIDTH).coerceAtMost(maxWidth) else maxWidth

    /** A blurred copy kept under [key] ([com.tmplayer.ui.components.BlurredPicture]), in the same budget as the pictures. */
    fun peekBlurred(key: String): ImageBitmap? = cache.get(key)

    fun keepBlurred(key: String, picture: ImageBitmap) = cache.put(key, picture)

    /** Hands the pictures back: all of them, or half when the system is only asking politely. */
    fun trim(everything: Boolean) {
        if (everything) cache.evictAll() else cache.trimToSize(cache.size() / 2)
    }

    /**
     * The inline preview, softened: Telegram's preview is a few dozen pixels across, and drawn
     * stretched over a card it showed as a blocky, low resolution copy of the picture until the
     * real one came. Blurred ([MiniBlur]) it reads as the picture coming into focus, as streaming
     * apps and Telegram itself show it. Every placeholder on every platform comes from here.
     */
    fun mini(data: ByteArray?): ImageBitmap? {
        if (data == null || data.isEmpty()) return null
        val key = "mini:${data.size}:${data.contentHashCode()}"
        cache.get(key)?.let { return it }
        val raw = decodeImage(data) ?: return null
        // Not on a television: the preview stretched with low filtering is soft already.
        if (!softenMini || com.tmplayer.ui.theme.Motion.television) return raw.also { cache.put(key, it) }
        return (runCatching { MiniBlur.soften(raw) }.getOrNull() ?: raw).also { cache.put(key, it) }
    }

    /**
     * The thumbnail's own file, downloaded first when TDLib does not have it yet: for a caller that
     * wants the picture itself rather than a decoded bitmap (the TV home screen's rows, which hand
     * a copy to the launcher). Null when there is none, or it did not arrive in time.
     */
    suspend fun path(fileId: Int): String? {
        if (fileId <= 0) return null
        return withContext(Dispatchers.IO) { downloadThumbnail(fileId) }
    }

    /**
     * Downloads the real thumbnail if needed. Returns null when there isn't one.
     *
     * [stableKey] is Telegram's stable id of the same picture ([MediaItem.thumbnailKey]), or empty:
     * with one, a copy kept on the disk ([HomeThumbs]) is drawn without asking TDLib, even with no
     * file id yet (a cold start's Home from its cache), and [keep] (Home's tiles) keeps a copy of
     * what TDLib downloads for the next start.
     */
    suspend fun full(fileId: Int, stableKey: String = "", keep: Boolean = false): ImageBitmap? {
        val stable = HomeThumbs.validKey(stableKey)
        if (fileId <= 0 && !stable) return null
        // Taken before the wait: a decode that finishes after a switch is kept for its own profile.
        val stamp = Accounts.stamp
        if (fileId > 0) cache.get(fileKey(fileId, stamp = stamp))?.let { return it }
        if (stable) {
            cache.get(ThumbnailKeys.stable(stamp, stableKey))?.let { return it }
            fromDisk(stableKey, stamp)?.let { return it }
        }
        if (fileId <= 0) return null

        // The client the id is asked of, and the key under it: a picture downloaded across a
        // switch is kept for the client that answered, never for the one before (HX97).
        val session = Td.awaitAuthorizedSession()
        val key = fileKey(fileId, session.generation, stamp)
        cache.get(key)?.let { return it }
        val path = withContext(Dispatchers.IO) { downloadThumbnail(fileId, session) } ?: return null
        // Another tile with the same video (Home's rows and the carousel share many) may have
        // decoded it while this one waited for the file.
        cache.get(key)?.let { return it }
        val decoded = decodeTurns.withTurn {
            withContext(decoding) {
                runCatchingCancellable { decodeTdImage(fileId, path, lighter(MAX_THUMBNAIL_WIDTH), softwarePixelsNeeded = true) }.getOrNull()?.also { cache.put(key, it) }
            }
        } ?: return null
        noteSharp(fromDisk = false)
        withContext(Dispatchers.IO) { noteHash(java.io.File(path), key, if (stable) ThumbnailKeys.stable(stamp, stableKey) else null) }
        // Only a picture that decoded is kept, and only for the profile it was fetched for.
        if (stable) {
            cache.put(ThumbnailKeys.stable(stamp, stableKey), decoded)
            if (keep) withContext(Dispatchers.IO) { val _ = runCatching { HomeThumbs.keep(stableKey, java.io.File(path), stamp) } }
        }
        return decoded
    }

    /** The hash of each sharp thumbnail's file ([PromoCovers.keyOf]) by its cache key: for the advert check ([sharpHash]). */
    private val fileHashes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun noteHash(file: java.io.File, key: String, other: String?) {
        // A thumbnail is about 20 KB: a file beyond 1 MB is not a thumbnail of an advert, and not read.
        val hash = runCatching { if (file.length() in 1..MAX_HASHED_BYTES) PromoCovers.keyOf(file.readBytes()) else 0L }.getOrDefault(0L)
        if (hash == 0L || fileHashes.size > MAX_HASHES) return
        fileHashes[key] = hash
        if (other != null) fileHashes[other] = hash
    }

    /** The hash of the sharp thumbnail drawn for [fileId] or [stableKey] when this run has read its file, else 0. */
    fun sharpHash(fileId: Int, stableKey: String = ""): Long {
        if (fileId > 0) fileHashes[fileKey(fileId)]?.let { return it }
        return if (HomeThumbs.validKey(stableKey)) fileHashes[ThumbnailKeys.stable(Accounts.stamp, stableKey)] ?: 0L else 0L
    }

    /**
     * The hash of [stableKey]'s copy already on the disk ([HomeThumbs]), 0 when there is none or it is
     * no thumbnail. Never downloads; kept for the run like the hash of a fetched one. Off the main thread.
     */
    fun hashOnDisk(stableKey: String): Long {
        if (!HomeThumbs.validKey(stableKey)) return 0L
        val key = ThumbnailKeys.stable(Accounts.stamp, stableKey)
        fileHashes[key]?.let { return it }
        val file = runCatching { HomeThumbs.find(stableKey) }.getOrNull() ?: return 0L
        noteHash(file, key, null)
        return fileHashes[key] ?: 0L
    }

    private const val MAX_HASHED_BYTES = 1_000_000L
    private const val MAX_HASHES = 20_000

    /** [stableKey]'s copy on the disk ([HomeThumbs]), decoded; one that does not decode is dropped. */
    private suspend fun fromDisk(stableKey: String, stamp: AccountStamp): ImageBitmap? {
        val file = withContext(Dispatchers.IO) { runCatching { HomeThumbs.find(stableKey, stamp) }.getOrNull() } ?: return null
        val decoded = withContext(decoding) {
            runCatching { decodeImageFile(file.path, lighter(MAX_THUMBNAIL_WIDTH), softwarePixelsNeeded = true) }.getOrNull()
        }
        if (decoded == null) {
            withContext(Dispatchers.IO) { val _ = runCatching { HomeThumbs.forget(stableKey, stamp) } }
            return null
        }
        cache.put(ThumbnailKeys.stable(stamp, stableKey), decoded)
        noteSharp(fromDisk = true)
        withContext(Dispatchers.IO) { noteHash(file, ThumbnailKeys.stable(stamp, stableKey), null) }
        return decoded
    }

    @Volatile private var sharpFromDisk = false
    @Volatile private var sharpFromTdlib = false

    /** For a device pass (`adb logcat -s tm-perf`): the first sharp thumbnail of a process from each place. */
    private fun noteSharp(fromDisk: Boolean) {
        if (fromDisk) {
            if (sharpFromDisk) return
            sharpFromDisk = true
        } else {
            if (sharpFromTdlib) return
            sharpFromTdlib = true
        }
        PerfLog.note("first sharp thumbnail (${if (fromDisk) "disk" else "tdlib"})")
    }

    /**
     * The full thumbnail's file on the disk, fetched first when it is not there yet; null when the
     * video has none or it could not be fetched. For pictures handed to another app, which needs
     * the file rather than the decoded bitmap.
     */
    suspend fun file(fileId: Int): String? =
        if (fileId <= 0) null else withContext(Dispatchers.IO) { runCatchingCancellable { downloadThumbnail(fileId) }.getOrNull() }

    /**
     * TDLib's big profile photo [fileId] decoded [px] wide and no wider, for the Settings header: the
     * picture is drawn at the size it is decoded at, so it is sharp, and not shrunk by the Lighter
     * pictures setting (one photo of this size is a few hundred KiB). Kept under the profile and
     * client like every thumbnail; null when there is none or it did not arrive. A list's tile is
     * not [urgent]: it queues with the thumbnails, behind nothing the hero is waiting for.
     */
    suspend fun profileBig(fileId: Int, px: Int, urgent: Boolean = true): ImageBitmap? {
        if (fileId <= 0 || px <= 0) return null
        val stamp = Accounts.stamp
        cache.get(bigKey(fileId, px, stamp = stamp))?.let { return it }
        val session = Td.awaitAuthorizedSession()
        val key = bigKey(fileId, px, session.generation, stamp)
        cache.get(key)?.let { return it }
        val path = withContext(Dispatchers.IO) {
            runCatchingCancellable { downloadThumbnail(fileId, session, if (urgent) HERO_PRIORITY else THUMBNAIL_PRIORITY, if (urgent) heroGate else downloads) }.getOrNull()
        } ?: return null
        return withContext(decoding) {
            runCatching { decodeImageFile(path, px) }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    /** [profileBig]'s picture when it is already decoded, for the first frame. */
    fun peekProfileBig(fileId: Int, px: Int): ImageBitmap? =
        if (fileId > 0) cache.get(bigKey(fileId, px)) else null

    private fun bigKey(fileId: Int, px: Int, generation: Long = FileIdScope.generation, stamp: AccountStamp = Accounts.stamp): String =
        "${fileKey(fileId, generation, stamp)}:big:$px"

    /**
     * A thumbnail already decoded, for the first frame, so a tile scrolled back to does not fade in
     * again: by its file id, or by Telegram's stable id ([full]'s stableKey), so a tile drawn from
     * the disk keeps its picture when the live row brings the file id.
     */
    fun peekFull(fileId: Int, stableKey: String = ""): ImageBitmap? {
        if (fileId > 0) cache.get(fileKey(fileId))?.let { return it }
        return if (HomeThumbs.validKey(stableKey)) cache.get(ThumbnailKeys.stable(Accounts.stamp, stableKey)) else null
    }

    /**
     * A TDLib picture's key: its file id under the profile ([ThumbnailKeys]) and the client that
     * gave it (HX97). The same number on the next client (a restart, another profile after a
     * switch) names another file, and keyed by the number alone a chat's profile picture came back
     * for a video's card, and the other way round.
     */
    internal fun fileKey(fileId: Int, generation: Long = FileIdScope.generation, stamp: AccountStamp = Accounts.stamp): String =
        ThumbnailKeys.file(stamp, fileId, generation)

    /**
     * A soft colour field for behind a hero or a page: the full thumbnail (or, until there is
     * one, the inline preview in [mini]) shrunk to [BACKDROP_WIDTH] pixels across, to be drawn
     * stretched over the whole frame with bilinear filtering.
     *
     * That is the backdrop's blur, made by scaling down rather than by a shader: one tiny bitmap,
     * no `blur()`, nothing a television stick on Android 9 cannot draw. Kept under
     * `backdrop:<fileId>` once it comes from the full thumbnail; one made from the inline preview
     * is kept under the preview's own key, so the full one still replaces it when it arrives.
     */
    suspend fun backdrop(fileId: Int, mini: ByteArray?): ImageBitmap? {
        val key = ThumbnailKeys.backdrop(Accounts.stamp, fileId)
        if (fileId > 0) cache.get(key)?.let { return it }
        full(fileId)?.let { source ->
            return withContext(Dispatchers.Default) { soften(source) }.also { cache.put(key, it) }
        }
        if (mini == null || mini.isEmpty()) return null
        val miniKey = "backdrop:mini:${mini.size}:${mini.contentHashCode()}"
        cache.get(miniKey)?.let { return it }
        return withContext(Dispatchers.Default) { mini(mini)?.let { soften(it) } }
            ?.also { cache.put(miniKey, it) }
    }

    /** A poster already decoded, for the first frame. See [online]. */
    fun peekOnline(url: String, maxWidth: Int, full: Boolean = false): ImageBitmap? = cache.get(onlineKey(url, lighter(maxWidth, full)))

    /**
     * A poster from the online metadata providers: [fetch] puts it on the disk (or finds it there),
     * and it is decoded here at [maxWidth] and kept beside the thumbnails, under the same budget.
     */
    suspend fun online(url: String, wanted: Int, alpha: Boolean = false, full: Boolean = false, fetch: suspend () -> java.io.File?): ImageBitmap? {
        val maxWidth = lighter(wanted, full)
        val key = onlineKey(url, maxWidth)
        cache.get(key)?.let { return it }
        val file = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() } ?: return null
        cache.get(key)?.let { return it }
        return decodeTurns.withTurn {
            withContext(decoding) {
                runCatching { decodeImageFile(file.path, maxWidth, alpha, highQuality = full) }.getOrNull()?.also { cache.put(key, it) }
            }
        }
    }

    /** [file] decoded small in its turn among the pictures, and not kept here: the caller holds it. */
    internal suspend fun standIn(file: java.io.File, width: Int): ImageBitmap? = withContext(decoding) {
        runCatching { decodeImageFile(file.path, width, alpha = true) }.getOrNull()
    }

    /**
     * The best already decoded copy of the provider's picture [url] for drawing [pixels] wide: the
     * larger copy [sharp] would fetch, else the one named. For the first frame.
     */
    fun peekSharp(url: String, pixels: Int, maxWidth: Int, sharper: (String, Int) -> String = ::sharperUrl, full: Boolean = false): ImageBitmap? {
        val larger = sharper(url, lighter(pixels, full))
        val decodeWidth = lighter(if (decodesFullSize) maxOf(maxWidth, pixels) else maxWidth, full)
        return (if (larger != url) cache.get(onlineKey(larger, decodeWidth)) else null)
            // The copy [sharp] last decoded for [url], whatever width asked for it: a tile composed
            // again has not been measured yet, so [pixels] is its default and names a smaller copy
            // than the one its measured width fetched. Missing that, a poster scrolled back to
            // drew nothing on its first frame and faded in again although it was in memory.
            ?: sharpOf.get(url)?.let { (cachedUrl, cachedWidth) -> cache.get(onlineKey(cachedUrl, cachedWidth)) }
            ?: peekOnline(url, maxWidth, full)
    }

    /** Which larger copy [sharp] last decoded for a named picture: the named address to the fetched address and decode width. */
    private val sharpOf = SizedLru<String, Pair<String, Int>>(SHARP_INDEX_ENTRIES) { 1 }

    /**
     * [online], at the size the picture is drawn: where the platform decodes at full size (the
     * desktop), the provider's copy at least [pixels] wide ([sharperUrl]) is fetched in place of
     * the one [url] names, which is only fetched when there is no larger one or it cannot be had.
     * [maxWidth] is the decode width Android samples down to, as for [online]. [sharper] picks the
     * larger copy; a backdrop passes the provider's ladder on every platform. [full] keeps a
     * television's backdrop at the width asked for, in full colour ([lighter], [decodeImageFile]).
     */
    suspend fun sharp(
        url: String,
        pixels: Int,
        maxWidth: Int,
        sharper: (String, Int) -> String = ::sharperUrl,
        full: Boolean = false,
        fetch: suspend (String) -> java.io.File?,
    ): ImageBitmap? {
        val larger = sharper(url, lighter(pixels, full))
        if (larger != url) {
            val decodeWidth = if (decodesFullSize) maxOf(maxWidth, pixels) else maxWidth
            online(larger, decodeWidth, full = full) { fetch(larger) }?.let {
                sharpOf.put(url, larger to lighter(decodeWidth, full))
                return it
            }
        }
        return online(url, maxWidth, full = full) { fetch(url) }
    }

    /** Always keyed by [maxWidth] since every platform downsamples decoded files to the requested width. */
    private fun onlineKey(url: String, maxWidth: Int): String = "online:$maxWidth:$url"

    /** How a picture is sampled when drawn at another size than its own: see the platform's `artFilter`. */
    val drawFilter: FilterQuality get() = artFilter

    /**
     * Gives the picture cache [bytes] (half when memory is short), for a platform that sizes it from its
     * own heap rather than [sizeFor]'s memory class: the desktop, whose carousel holds pictures
     * the width of a 4K screen, and the browser, which decodes at full size too and without it
     * kept [CACHE_BYTES], a dozen posters, so a row scrolled away and back fetched them again.
     */
    fun budget(bytes: Int) {
        fixedBudget = bytes
        cache = newCache(budget())
    }

    @Volatile
    private var fixedBudget = 0

    /**
     * Where pictures are decoded: a few at a time, off the I/O pool. Decoding is work for the
     * processor, and a fast scroll used to start one for every tile at once on the I/O pool's
     * sixty-four threads, which on a four core stick left the frames waiting behind them. Queued
     * here, the decode of a tile already scrolled away is dropped before it starts, since
     * [withContext] checks for cancellation as it is dispatched.
     *
     * Two at a time on a television: a stick has four weak cores, and three decoders left the UI
     * and render threads one between them. Made on first use, after the app has said whether it
     * is a television ([Motion.television]).
     */
    private val decoding by lazy {
        Dispatchers.Default.limitedParallelism(
            if (com.tmplayer.ui.theme.Motion.television) DECODE_PARALLELISM_TV else DECODE_PARALLELISM,
        )
    }

    /**
     * Runs [block] holding one of [gate]'s places. [onCancelled] runs only if the caller is
     * cancelled once [block] has started, never while it still waits for a place: a card that
     * left the screen before its download was asked for has nothing to withdraw, and withdrawing
     * the file would stop another card's live download of the same picture.
     */
    internal suspend fun <T> inSlot(gate: TurnGate, onCancelled: () -> Unit, block: suspend () -> T): T {
        var started = false
        try {
            return gate.withTurn {
                started = true
                block()
            }
        } catch (cancellation: CancellationException) {
            if (started) onCancelled()
            throw cancellation
        }
    }

    private val downloads by lazy {
        TurnGate(if (com.tmplayer.ui.theme.Motion.television) DOWNLOADS_AT_ONCE_TV else DOWNLOADS_AT_ONCE) { Turns.ahead(3, 2, 1) }
    }

    /** Pictures decoded in turn, one of them for a card ahead: the disk goes on while a list races. */
    private val decodeTurns by lazy {
        TurnGate(if (com.tmplayer.ui.theme.Motion.television) DECODE_PARALLELISM_TV else DECODE_PARALLELISM, network = false) { 1 }
    }

    /** The shared thumbnail gate (HX54) and the header photo's own one: a profile photo never waits behind a scroll's thumbnails. */
    internal val thumbnailGate: TurnGate get() = downloads
    internal val heroGate: TurnGate by lazy { TurnGate(1, network = false) }

    private suspend fun downloadThumbnail(
        fileId: Int,
        session: TdSession? = null,
        priority: Int = THUMBNAIL_PRIORITY,
        gate: TurnGate = downloads,
    ): String? {
        val td = (session ?: Td.awaitAuthorizedSession()).client
        val file = td.getFile(fileId).valueOrNull ?: return null
        if (file.local.isDownloadingCompleted && !file.local.path.isNullOrEmpty()) {
            return file.local.path
        }
        val online = connectivity?.canTryInternet() ?: true
        if (!online && !Td.connected.value) return null

        // Cancelling the waiting coroutine does not stop TDLib fetching, which on a long scroll
        // leaves a queue of downloads for cards nobody can see competing with the video for the
        // same connection. So withdraw the request on the way out too.
        //
        // The updates are listened to before the download is asked for, and the file the request
        // answers with is looked at first: a small picture often lands, or was already there, in
        // the moment between the two, and an update missed there used to sit out the whole
        // [DOWNLOAD_TIMEOUT_MS] with the card blank.
        var failed = false
        val done = try {
            // A hard scroll puts hundreds of cards on screen for a moment: only a few downloads
            // are asked of TDLib at once (HX54), the rest wait here and are dropped, unasked,
            // when their card has gone, instead of queueing behind Home's own reads. The wait is
            // not part of the timeout below.
            inSlot(gate, onCancelled = { Td.cancelDownloadInBackground(fileId) }) {
            withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                coroutineScope {
                    val completion = async(start = CoroutineStart.UNDISPATCHED) {
                        td.fileUpdates
                            .filter { it.file.id == fileId && it.file.local.isDownloadingCompleted }
                            .firstOrNull()
                            ?.file
                    }
                    // Thumbnails are small and plentiful; low priority keeps them behind playback.
                    val started = td.downloadFile(
                        fileId = fileId,
                        priority = priority,
                        offset = 0,
                        limit = 0,
                        synchronous = false,
                    ).valueOrNull
                    when {
                        started == null -> {
                            failed = true
                            completion.cancel()
                            null
                        }
                        started.local.isDownloadingCompleted -> {
                            completion.cancel()
                            started
                        }
                        else -> completion.await()
                    }
                }
            }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        }
        if (failed) return null
        if (done == null) Td.cancelDownloadInBackground(fileId)
        val path = done?.local?.path?.takeIf { it.isNotEmpty() } ?: td.getFile(fileId).valueOrNull?.local?.path
        return path?.takeIf { it.isNotEmpty() }
    }

    /** How many named pictures [peekSharp] remembers the larger copy of: far more than the cache holds. */
    private const val SHARP_INDEX_ENTRIES = 2048

    private const val CACHE_BYTES = 12 * 1024 * 1024
    private const val CACHE_HEAP_FRACTION = 8
    private const val MIN_CACHE_BYTES = 4 * 1024 * 1024
    private const val MAX_CACHE_BYTES = 32 * 1024 * 1024

    /**
     * How wide [backdrop]'s field is. Narrow enough that stretched over a screen it is a wash of
     * the picture's colours with no detail left to look blocky; wide enough to keep where they are.
     */
    const val BACKDROP_WIDTH = 32

    /**
     * How wide the field is handed to the screen: [BACKDROP_WIDTH]'s wash grown back smoothly. A
     * 32 pixel field stretched sixty times across a television came out as a grid of blocks on
     * the Mi TV (2026-10-27), its GPU sampling it without smoothing; at this width it is
     * stretched seven or eight times, too little for blocks to show.
     */
    const val BACKDROP_DRAW_WIDTH = 256

    /** [source] as [backdrop]'s field: shrunk to a wash of its colours, then grown back smoothly. */
    private fun soften(source: ImageBitmap): ImageBitmap = grow(shrink(source, BACKDROP_WIDTH), BACKDROP_DRAW_WIDTH)

    /** Card art is never larger than ~400 px wide; decoding full size would waste heap. */
    private const val MAX_THUMBNAIL_WIDTH = 400

    /** The narrowest a picture is decoded at under [light]. */
    private const val LIGHT_MIN_WIDTH = 160
    private const val THUMBNAIL_PRIORITY = 4

    /** The header photo is one picture the viewer is looking at: above every thumbnail, below playback's streaming. */
    internal const val HERO_PRIORITY = 16
    internal const val THUMB_PRIORITY = THUMBNAIL_PRIORITY
    private const val DECODE_PARALLELISM = 3
    private const val DECODE_PARALLELISM_TV = 2
    private const val DOWNLOAD_TIMEOUT_MS = 20_000L

    /** Thumbnail downloads asked of TDLib at once; four on a television, whose stick has four weak cores. */
    private const val DOWNLOADS_AT_ONCE = 8
    private const val DOWNLOADS_AT_ONCE_TV = 4
}

/**
 * [source] scaled down to [width] pixels across, its shape kept, through Compose's own canvas so
 * both platforms share it. Halved in steps, each a bilinear draw, rather than in one jump: a
 * single bilinear draw from 400 pixels to 32 samples one pixel in twelve and keeps a speck
 * rather than the colour around it.
 */
internal fun shrink(source: ImageBitmap, width: Int): ImageBitmap {
    var current = source.asSoftware()
    while (current.width > width) {
        val nextWidth = maxOf(width, current.width / 2)
        val nextHeight = maxOf(1, (current.height.toLong() * nextWidth / current.width).toInt())
        val next = ImageBitmap(nextWidth, nextHeight)
        Canvas(next).drawImageRect(
            image = current,
            srcSize = IntSize(current.width, current.height),
            dstSize = IntSize(nextWidth, nextHeight),
            paint = Paint().apply { filterQuality = FilterQuality.Low },
        )
        current = next
    }
    return current
}

/**
 * A least recently used map bounded by the total of [sizeOf] over its values, as Android's
 * `LruCache` is, written out because that class is Android's alone.
 */
internal class SizedLru<K : Any, V : Any>(
    private val maxSize: Int,
    private val sizeOf: (V) -> Int,
) {
    // Insertion ordered, and a read moves the entry to the end: the order a LinkedHashMap in
    // access order keeps, which only the JVM's has.
    private val map = LinkedHashMap<K, V>()
    private var size = 0

    @Synchronized
    fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    @Synchronized
    fun put(key: K, value: V) {
        map.remove(key)?.let { size -= sizeOf(it) }
        map[key] = value
        size += sizeOf(value)
        trimToSize(maxSize)
    }

    @Synchronized
    fun size(): Int = size

    @Synchronized
    fun evictAll() = trimToSize(-1)

    @Synchronized
    fun trimToSize(target: Int) {
        val entries = map.entries.iterator()
        while (size > target && entries.hasNext()) {
            val eldest = entries.next()
            size -= sizeOf(eldest.value)
            entries.remove()
        }
    }
}

/**
 * [source] scaled up to [width] pixels across in doublings, each a bilinear draw, so the result
 * is a smooth gradient between its pixels whatever filtering the screen then draws it with.
 */
internal fun grow(source: ImageBitmap, width: Int): ImageBitmap {
    var current = source
    while (current.width < width) {
        val nextWidth = minOf(width, current.width * 2)
        val nextHeight = maxOf(1, (current.height.toLong() * nextWidth / current.width.coerceAtLeast(1)).toInt())
        val next = ImageBitmap(nextWidth, nextHeight)
        Canvas(next).drawImageRect(
            image = current,
            srcSize = IntSize(current.width, current.height),
            dstSize = IntSize(nextWidth, nextHeight),
            paint = Paint().apply { filterQuality = FilterQuality.Low },
        )
        current = next
    }
    return current
}

/**
 * The keys of [Thumbnails]' pictures that come from a TDLib file. A file id belongs to one
 * account's database (the profile chip's own photo and a channel's picture in another profile can
 * both be file 5), so each key carries the profile's [AccountStamp]: one profile's picture is never
 * handed to another, and the same number in two profiles is two pictures (a group report: the
 * account icon stayed on the old account and sometimes showed a channel's picture).
 */
internal object ThumbnailKeys {
    fun scope(stamp: AccountStamp): String = "${stamp.generation}${stamp.folder?.let { "@$it" }.orEmpty()}"

    /** [client]: the TDLib client the id came from ([FileIdScope.generation], HX97), as a restart hands out other numbers. */
    fun file(stamp: AccountStamp, fileId: Int, client: Long = FileIdScope.generation): String = "file:${scope(stamp)}:$client:$fileId"

    fun backdrop(stamp: AccountStamp, fileId: Int, client: Long = FileIdScope.generation): String = "backdrop:${scope(stamp)}:$client:$fileId"

    /** By Telegram's stable id of the picture ([MediaItem.thumbnailKey]): the same in every client, still kept per profile. */
    fun stable(stamp: AccountStamp, key: String): String = "stable:${scope(stamp)}:$key"
}
