package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.time.TimeSource

/**
 * The photo of a Telegram album, as far as its videos need it: the picture and the caption. A
 * channel that posts "a cover photo with the title under it, then the video" sends them as one
 * album, so to a viewer it is one post and the video should read as the title and wear the photo.
 */
class AlbumPhoto(
    val chatId: Long,
    val albumId: Long,
    /** The photo's own message, the lowest one of the album's photos that carries [caption] or a picture. */
    val messageId: Long,
    /** The photo's file at a card's size, or 0 when Telegram listed no size for it. */
    val fileId: Int,
    /** The photo's inline preview, or null. */
    val mini: ByteArray?,
    /** The caption of the album as the photo carries it, trimmed and cleaned like any caption, or empty. */
    val caption: String,
    /** Telegram's stable id of the photo's file at [fileId] ([MediaItem.thumbnailKey]), or empty. */
    val key: String = "",
)

/**
 * What one read of an album's neighbourhood found: its videos (the photo already folded in), its
 * photo, and the photos of every album the window holds ([AlbumPosts.pick]'s answer), so a listing
 * of a channel that posts poster and video albums back to back learns several albums from one read.
 */
class AlbumWindow(
    val items: List<MediaItem>,
    val photo: AlbumPhoto?,
    val photos: Map<Long, AlbumPhoto> = if (photo == null) emptyMap() else mapOf(photo.albumId to photo),
)

/** Reads the messages around one message and answers the album it belongs to. Throws when TDLib fails. */
fun interface AlbumReader {
    suspend fun read(chatId: Long, anchorMessageId: Long): AlbumWindow
}

/**
 * Albums read as one post (EchoGram B11, B16): the album's photo gives its videos a caption and a
 * picture, and a search that hits the photo leads to the album's videos.
 *
 * The picture ladder, one for every screen: the uploader's own cover (`MessageVideo.cover`) first,
 * then the album's photo, then the frame Telegram took of the video. All three are the item's
 * [MediaItem.thumbnailFileId], so every card, page and player cover draws them the same way. The
 * online poster (TMDB, TVmaze, AniList) stays above all of them where posters are on, as it is
 * for every video, because the poster card draws a provider's poster before any Telegram
 * picture; a title the providers do not know shows the album's photo.
 *
 * The caption ladder: the video's own caption (and so the existing name parsing) first, then the
 * caption of the earliest captioned member of its album, photo or video.
 *
 * Cost: one `getChatHistory` window per album, never per item, at most [ALBUMS_PER_PAGE] a page and
 * [READS_AT_ONCE] at a time. A search reads the albums of its hits ([enrich]); a listing reads only
 * an album whose video would show as nothing ([wantsAlbum]: no name, no caption, or no picture) and
 * keeps what it learned in an [AlbumMemo], so a refresh or Home's rows do not read it again ([complete]).
 */
object AlbumPosts {

    /** Telegram's albums hold ten messages. */
    const val MAX_MEMBERS = 10

    /** Albums read per page of search results: the rest are read on the next page or not at all. */
    const val ALBUMS_PER_PAGE = 6

    /** Reads in flight together. */
    const val READS_AT_ONCE = 3

    /** The longest FLOOD_WAIT a read sits out, once; past it the album stays as the hit showed it. */
    const val MAX_FLOOD_WAIT_S = 30

    /** Messages read around a hit: the whole of an album ten long, wherever the hit falls in it. */
    const val WINDOW = MAX_MEMBERS * 2 + 1

    /** Albums apart in a page's order for two reads side by side: a window holds about this many poster and video posts either side. */
    private const val SPREAD = MAX_MEMBERS / 2

    /** Albums a listing remembers ([AlbumMemo]): a few hundred bytes each but a long caption, so a TV with 1 GB keeps it small. */
    const val MEMO_ALBUMS = 200

    /**
     * Whether a listing reads [item]'s album for it: a video with no caption and no name of its own
     * (a 4 GB mp4 posted under a captioned poster lists as "Video"), or with no picture at all
     * ([hasPicture]: Telegram took no frame of it and the uploader set no cover). A video with a name
     * and a frame is shown as it is: reading every album of a listing would cost a read per post.
     */
    fun wantsAlbum(item: MediaItem, hasPicture: Boolean = item.thumbnailFileId != 0 || item.hasCover): Boolean {
        if (item.albumId == 0L || item.albumPhotoFileId != 0 || MediaText.isRound(item)) return false
        val nameless = item.caption.isBlank() && MediaText.isGenericName(item.fileName)
        return nameless || !hasPicture
    }

    /**
     * What [window] says of album [albumId] for its videos on any page: the photo's picture, and the
     * caption of the album's earliest captioned member, photo or video (a page may hold only the
     * album's captionless video). Null when the window holds nothing of the album to say.
     */
    fun said(window: AlbumWindow, chatId: Long, albumId: Long): AlbumPhoto? {
        if (albumId == 0L) return null
        val photo = (window.photos[albumId] ?: window.photo?.takeIf { it.albumId == albumId })?.takeIf { it.chatId == chatId }
        var captionId = Long.MAX_VALUE
        var caption = ""
        if (photo != null && photo.caption.isNotBlank()) {
            captionId = photo.messageId
            caption = photo.caption
        }
        for (m in window.items) {
            if (m.albumId == albumId && m.chatId == chatId && m.caption.isNotBlank() && m.messageId < captionId) {
                captionId = m.messageId
                caption = m.caption
            }
        }
        if (photo == null && caption.isEmpty()) return null
        return AlbumPhoto(
            chatId = chatId,
            albumId = albumId,
            messageId = if (caption.isNotEmpty()) captionId else photo?.messageId ?: 0L,
            fileId = photo?.fileId ?: 0,
            mini = photo?.mini,
            caption = caption,
            key = photo?.key.orEmpty(),
        )
    }

    /**
     * A page of a chat's listing (the grid, Home's rows) made to read as albums, without reading
     * every album: those [memo] knows are folded as they are, and an album whose video [wantsAlbum]
     * is read, newest first, one window per album, [ALBUMS_PER_PAGE] a page and [READS_AT_ONCE] at a
     * time. A window often holds the albums posted around it too: what it says of them settles them
     * without a read of their own, and is remembered only when it is whole (with its picture): an
     * album at the window's edge may have its photo just past it. What each read said of its own
     * album, nothing included, is kept in [memo] for [owner] (the client whose file ids these are).
     * A read that fails leaves its album as the page showed it, to be asked again on a later page; a
     * flood wait is waited out as [enrich] does. With [maxReads] 0 nothing is read: only what [memo]
     * knows is folded, for a list that must not cost a call (the player's next videos, a history scan).
     */
    suspend fun complete(
        items: List<MediaItem>,
        reader: AlbumReader,
        memo: AlbumMemo,
        owner: Any,
        maxReads: Int = ALBUMS_PER_PAGE,
        wait: suspend (Long) -> Unit = { delay(it) },
    ): List<MediaItem> {
        // The newest video of each album anchors its read: albums in the order the page shows them.
        val anchors = LinkedHashMap<Pair<Long, Long>, MediaItem>()
        for (item in items.sortedByDescending { it.messageId }) {
            if (item.albumId == 0L) continue
            val _ = anchors.getOrPut(item.chatId to item.albumId) { item }
        }
        if (anchors.isEmpty()) return items
        val settled = HashMap<Pair<Long, Long>, AlbumPhoto?>(memo.recall(owner, anchors.keys))
        // A caption one video of the album already has on the page names the others.
        val wanted = MediaText.shareAlbumCaptions(items).filter(::wantsAlbum).mapTo(HashSet()) { it.chatId to it.albumId }
        val order = anchors.keys.withIndex().associate { (i, key) -> key to i }
        var reads = 0
        while (reads < maxReads) {
            // Reads side by side are kept apart, so their windows do not cover the same posts; an
            // album passed over is read in the next round if no window settled it.
            val round = ArrayList<Map.Entry<Pair<Long, Long>, MediaItem>>()
            for (entry in anchors.entries) {
                if (round.size >= minOf(READS_AT_ONCE, maxReads - reads)) break
                if (entry.key !in wanted || entry.key in settled) continue
                val at = order[entry.key] ?: continue
                if (round.all { abs((order[it.key] ?: 0) - at) >= SPREAD }) round += entry
            }
            if (round.isEmpty()) break
            reads += round.size
            val windows = coroutineScope {
                round.map { (key, anchor) -> async { key to readOnce(reader, key.first, anchor.messageId, wait) } }.map { it.await() }
            }
            for ((key, window) in windows) {
                if (window == null) {
                    // Failed: not asked again on this page, and not remembered.
                    settled[key] = null
                    continue
                }
                val own = said(window, key.first, key.second)
                settled[key] = own
                memo.remember(owner, key, own)
                for (other in anchors.keys) {
                    if (other == key || other in settled) continue
                    val heard = said(window, other.first, other.second) ?: continue
                    settled[other] = heard
                    if (heard.fileId != 0) memo.remember(owner, other, heard)
                }
            }
        }
        val photos = HashMap<Long, AlbumPhoto>()
        for ((key, photo) in settled) if (photo != null) photos[key.second] = photo
        return fold(items, photos)
    }

    /**
     * One photo per album from the [photos] a page holds: the album's first picture with the album's
     * first caption. An album with no photo at all is not in the answer; one whose photo has no
     * picture size still carries its caption.
     */
    fun pick(photos: Iterable<AlbumPhoto>): Map<Long, AlbumPhoto> {
        val out = HashMap<Pair<Long, Long>, MutableList<AlbumPhoto>>()
        for (photo in photos) {
            if (photo.albumId == 0L) continue
            out.getOrPut(photo.chatId to photo.albumId) { ArrayList() } += photo
        }
        val picked = HashMap<Long, AlbumPhoto>(out.size)
        for ((key, members) in out) {
            val sorted = members.sortedBy { it.messageId }
            val captioned = sorted.firstOrNull { it.caption.isNotBlank() }
            val pictured = sorted.firstOrNull { it.fileId != 0 }
            if (captioned == null && pictured == null) continue
            picked[key.second] = AlbumPhoto(
                chatId = key.first,
                albumId = key.second,
                messageId = (captioned ?: pictured)!!.messageId,
                fileId = pictured?.fileId ?: 0,
                mini = pictured?.mini,
                caption = captioned?.caption.orEmpty(),
                key = pictured?.key.orEmpty(),
            )
        }
        return picked
    }

    /**
     * [items] with each album's photo folded into the videos that album holds. A video with a
     * caption of its own keeps it (and so its name's reading), one without takes the caption of
     * the album's earliest captioned member; a video with no cover of its own takes the photo as
     * its picture. [photos] is [pick]'s answer, by album id.
     *
     * An album whose videos are named for different shows (one post of two unrelated titles) is
     * left alone: its photo and its caption belong to one of them, and which is not known.
     * Nothing is read from the network, and a list with no album in it comes back as it is.
     */
    fun fold(items: List<MediaItem>, photos: Map<Long, AlbumPhoto>): List<MediaItem> {
        if (photos.isEmpty() || items.none { it.albumId != 0L && it.albumId in photos }) return items
        val byAlbum = items.filter { it.albumId != 0L && it.albumId in photos }.groupBy { it.albumId }
        val mixed = byAlbum.filterValues(::isMixed).keys
        // The earliest captioned member decides, a photo among them: Telegram shows one caption per album.
        val captions = HashMap<Long, String>()
        for ((album, members) in byAlbum) {
            if (album in mixed) continue
            val photo = photos[album] ?: continue
            var bestId = Long.MAX_VALUE
            var best = ""
            if (photo.caption.isNotBlank()) { bestId = photo.messageId; best = photo.caption }
            for (m in members) if (m.caption.isNotBlank() && m.messageId < bestId) { bestId = m.messageId; best = m.caption }
            if (best.isNotEmpty()) captions[album] = best
        }
        return items.map { item ->
            val album = item.albumId
            if (album == 0L || album !in photos || album in mixed) return@map item
            val photo = photos[album] ?: return@map item
            var next = item
            val shared = captions[album]
            if (shared != null && item.caption.isBlank()) {
                next = next.copy(caption = shared, title = MediaText.displayTitle(item.fileName, shared, item.title))
            }
            if (!item.hasCover && item.albumPhotoFileId == 0 && photo.fileId != 0 && !MediaText.isRound(item)) {
                next = next.copy(
                    thumbnailFileId = photo.fileId,
                    pictureKey = photo.key,
                    miniThumbnail = photo.mini ?: item.miniThumbnail,
                    albumPhotoFileId = photo.fileId,
                )
            }
            next
        }
    }

    /** Two videos of one album that name two different shows. A video named by a camera or by nothing names none. */
    internal fun isMixed(members: List<MediaItem>): Boolean {
        if (members.size < 2) return false
        val shows = HashSet<String>()
        for (m in members) {
            if (m.fileName.isBlank() || MediaText.isGenericName(m.fileName)) continue
            val title = Fuzzy.tokens(m.parsedNameAlone.title).joinToString(" ")
            if (title.isNotEmpty()) shows += title
        }
        return shows.size > 1
    }

    /**
     * The photos among [hits] that belong to an album, as a search hit: what a search with the photo
     * filter found. Albumless photos and ones the photo cannot lead anywhere from are dropped.
     */
    fun hitsOf(hits: List<AlbumPhoto>): List<AlbumPhoto> = hits.filter { it.albumId != 0L && it.messageId != 0L }

    /**
     * One page of search results made to read as albums: the page's videos folded with what their
     * albums' photos say, and, for a photo among [hits], the videos of its album added (each one
     * that took the photo's caption, so it answers the words the photo was found by).
     *
     * One [reader] call per album, never per item: the albums of the hits first, then those of the
     * page's videos that still lack a photo, [ALBUMS_PER_PAGE] in all and [READS_AT_ONCE] at a time.
     * A read that fails leaves its album as the hit showed it. A flood wait is waited out by that
     * read alone, once, and only up to [MAX_FLOOD_WAIT_S].
     */
    suspend fun enrich(
        items: List<MediaItem>,
        hits: List<AlbumPhoto>,
        reader: AlbumReader,
        wait: suspend (Long) -> Unit = { delay(it) },
    ): List<MediaItem> {
        val wanted = LinkedHashMap<Pair<Long, Long>, Pair<Long, AlbumPhoto?>>()
        for (hit in hitsOf(hits).sortedByDescending { it.messageId }) {
            val _ = wanted.getOrPut(hit.chatId to hit.albumId) { hit.messageId to hit }
        }
        for (item in items.sortedByDescending { it.messageId }) {
            if (item.albumId == 0L || item.albumPhotoFileId != 0) continue
            if (item.caption.isNotBlank() && item.hasCover) continue
            val _ = wanted.getOrPut(item.chatId to item.albumId) { item.messageId to null }
        }
        if (wanted.isEmpty()) return items
        val reads = wanted.entries.take(ALBUMS_PER_PAGE)
        val windows = ArrayList<Triple<Pair<Long, Long>, AlbumPhoto?, AlbumWindow>>()
        for (chunk in reads.chunked(READS_AT_ONCE)) {
            val answered = coroutineScope {
                chunk.map { (key, anchor) ->
                    async { readOnce(reader, key.first, anchor.first, wait)?.let { Triple(key, anchor.second, it) } }
                }.map { it.await() }
            }
            windows += answered.filterNotNull()
        }
        if (windows.isEmpty()) return items
        val photos = HashMap<Long, AlbumPhoto>()
        for ((_, _, window) in windows) window.photo?.let { photos[it.albumId] = it }
        val merged = fold(items, photos)
        val have = merged.mapTo(HashSet()) { it.chatId to it.messageId }
        val extra = ArrayList<MediaItem>()
        for ((key, hit, window) in windows) {
            if (hit == null) continue
            // The photo was found by its caption: its videos are the answer, those that took it.
            val answer = window.items.filter {
                it.albumId == key.second && it.chatId == key.first && (it.chatId to it.messageId) !in have &&
                    hit.caption.isNotBlank() && it.caption == hit.caption
            }.take(MAX_MEMBERS)
            for (member in answer) if (have.add(member.chatId to member.messageId)) extra += member
        }
        return if (extra.isEmpty()) merged else merged + extra
    }

    /** One read, its flood wait waited out once; null when it failed. */
    private suspend fun readOnce(reader: AlbumReader, chatId: Long, anchor: Long, wait: suspend (Long) -> Unit): AlbumWindow? {
        var waited = false
        while (true) {
            try {
                return reader.read(chatId, anchor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val seconds = Failures.floodWaitSeconds(e.message)
                if (seconds != null && seconds in 1..MAX_FLOOD_WAIT_S && !waited) {
                    waited = true
                    wait(seconds * 1_000L + 250L)
                    continue
                }
                return null
            }
        }
    }
}

/**
 * What listings learned of albums ([AlbumPosts.said]), by chat and album, so the next page, a refresh
 * and Home's rows fold an album without reading it again. Bounded to [capacity] albums, the least
 * recently used let go. An album known whole (its picture found) is kept; one that said nothing or
 * only a caption is kept for [partialMs], since its photo may still be on its way. The pictures are
 * file ids of one client: asked for another [owner] (a restart of TDLib, another profile), it starts
 * empty, and what a read for the client before says is dropped.
 */
class AlbumMemo(
    private val capacity: Int = AlbumPosts.MEMO_ALBUMS,
    private val partialMs: Long = PARTIAL_MS,
    private val now: () -> Long = run { val start = TimeSource.Monotonic.markNow(); { start.elapsedNow().inWholeMilliseconds } },
) {
    private class Entry(val said: AlbumPhoto?, val at: Long)

    private val lock = Mutex()
    private var owner: Any? = null
    private val known = LinkedHashMap<Pair<Long, Long>, Entry>()

    /** What is known of [keys], those never read or gone stale left out; each one asked for becomes the most recent. */
    suspend fun recall(owner: Any, keys: Collection<Pair<Long, Long>>): Map<Pair<Long, Long>, AlbumPhoto?> = lock.withLock {
        adopt(owner)
        val out = HashMap<Pair<Long, Long>, AlbumPhoto?>()
        val time = now()
        for (key in keys) {
            val entry = known.remove(key) ?: continue
            if ((entry.said == null || entry.said.fileId == 0) && time - entry.at >= partialMs) continue
            known[key] = entry
            out[key] = entry.said
        }
        out
    }

    /** Keeps what album [key] said ([said] null for nothing), letting the oldest go past [capacity]. Ignored for a client no longer current. */
    suspend fun remember(owner: Any, key: Pair<Long, Long>, said: AlbumPhoto?) {
        lock.withLock {
            if (owner != this.owner) return@withLock
            known.remove(key)
            known[key] = Entry(said, now())
            val oldest = known.keys.iterator()
            while (known.size > capacity && oldest.hasNext()) {
                val _ = oldest.next()
                oldest.remove()
            }
        }
    }

    private fun adopt(owner: Any) {
        if (owner == this.owner) return
        known.clear()
        this.owner = owner
    }

    companion object {
        /** How long an album that said nothing, or no picture, is taken at its word: a post still arriving fills in. */
        const val PARTIAL_MS = 10 * 60 * 1_000L
    }
}
