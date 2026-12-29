package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * The search inside one chat, the pure half: what to ask Telegram, what to match here, and how the
 * answers are put together. [ChatSearchRun] is one search through it.
 *
 * Why it is more than one `searchChatMessages`: Telegram matches the words of a file name as it
 * splits them, and a release name such as `Resident.Evil.Welcome.To.Raccoon.City.2021.1080p.mkv`
 * or `Harbour_Notes_2024.mkv` is not split where a viewer types spaces. The search across every
 * chat answered that long ago (spellings with dots and underscores, and a local half over the
 * videos the app has seen, [GlobalSearch]); the chat's own search box had neither, so it said
 * "nothing matches" for a video the search across chats found in that very chat. Now it has:
 * - a local first answer from what is loaded (the chat's grid, Home, Continue watching), matched
 *   here with every word as a prefix in any order, shown at once;
 * - Telegram asked with the query as typed, as words, and in the release name spellings;
 * - when Telegram cannot be asked (offline, a long flood wait, a failure) or finds nothing, the
 *   chat's history read backwards a bounded number of pages and matched here, with "Search deeper"
 *   to go on from where it stopped.
 */
object ChatSearch {

    /** Messages asked of Telegram per filter and page. */
    const val PAGE = 50

    /** Messages per `getChatHistory` call while reading the chat back; Telegram's own cap is 100. */
    const val SCAN_PAGE = 100

    /** History pages read per round: the newest 500 messages, then 500 more per Search deeper. */
    const val SCAN_PAGES = 5

    /** The longest FLOOD_WAIT a search sits out, once; past it the history is read instead. */
    const val MAX_FLOOD_WAIT_S = 30

    /** Pages read of a release name spelling, whose first one may stop short of older videos. */
    const val RELEASE_PAGES = 3

    /** Words shorter than this are not asked of Telegram alone: "the" and "s02" match half a chat. */
    const val MIN_WORD = 3

    /** Single words tried after the whole query, longest first. */
    const val MAX_WORDS = 3

    /** Longest text read as a link: a pasted post link is a few dozen characters, nothing longer is parsed. */
    const val MAX_LINK = 2_000

    /** `t.me/c/<number>` links name a channel by its number; Telegram's chat id for it is `-(this + number)`. */
    private const val CHANNEL_BASE = 1_000_000_000_000L

    /** The post link typed or pasted into the box, or null for anything else (words, an invite, garbage, text too long to be one). */
    fun linkIn(raw: String): TgLink.Post? =
        if (raw.length > MAX_LINK) null else TelegramLinks.parse(raw) as? TgLink.Post

    /**
     * The chat a post link names when it says so itself (`t.me/c/<number>/<post>`); null for a
     * public `t.me/<username>/<post>`, whose chat only Telegram can say, and for a number that is
     * no channel's.
     */
    fun chatOf(link: TgLink.Post): Long? =
        link.channelId?.takeIf { it in 1 until CHANNEL_BASE }?.let { -(CHANNEL_BASE + it) }

    /** Whether [item] is the message [link] points to: links count Telegram's own numbers, TDLib's are those shifted up 20 bits. */
    fun isPostOf(item: MediaItem, link: TgLink.Post): Boolean =
        item.messageId == link.messageId || (link.messageId in 1 until (1L shl 43) && item.messageId == link.messageId shl 20)

    /**
     * The video of [link] among [known], when the link names [chatId] itself: what the chat already
     * holds, shown without asking Telegram. A public link is never matched by its number alone,
     * since another chat has a post of that number too.
     */
    fun byLink(known: List<MediaItem>, chatId: Long, link: TgLink.Post, topicId: Int = 0): List<MediaItem> {
        if (chatOf(link) != chatId) return emptyList()
        val hit = known.firstOrNull { it.chatId == chatId && isPostOf(it, link) && (topicId == 0 || it.topicId == topicId) }
        return listOfNotNull(hit)
    }

    /** The query tidied as the search across chats tidies it: trimmed, single spaced, at most 80 characters. */
    fun clean(raw: String): String = GlobalSearch.clean(raw)

    /**
     * What to ask Telegram, in order: the query as typed, its words with the punctuation taken out,
     * joined by underscores and by dots (release names), then its longest words alone. Each once.
     */
    fun spellings(raw: String): List<String> {
        val typed = clean(raw)
        if (typed.isEmpty()) return emptyList()
        // The query goes as typed; its words never folded beyond their accents ([Fuzzy.serverWords]).
        val words = Fuzzy.serverWords(typed)
        // Telegram's search ignores case, so two spellings that differ only by it are one question.
        val out = LinkedHashMap<String, String>()
        fun ask(spelling: String) {
            val key = spelling.lowercase()
            if (spelling.isNotBlank() && key !in out) out[key] = spelling
        }
        ask(typed)
        ask(words.joinToString(" "))
        if (words.size >= 2) {
            ask(words.joinToString("_"))
            ask(words.joinToString("."))
            words.filter { it.length >= MIN_WORD }.distinct().sortedByDescending { it.length }.take(MAX_WORDS).forEach(::ask)
        }
        return out.values.toList()
    }

    /**
     * The release name spellings among [spellings]: the words joined by underscores and by dots.
     * Asked even after the words as typed found something (HX98), since a release-named file is
     * one word to Telegram and only these find it. Nothing for one word.
     */
    fun releaseSpellings(raw: String): List<String> = GlobalSearch.variants(clean(raw))

    /**
     * Whether [text] answers [raw] the strict way, for the matches found here: every word of the
     * query starts a word of the text, in any order. Case, accents, dots, underscores, dashes and
     * plus signs do not count ([Fuzzy.normalize]), nor do vowel signs left out or words written
     * together; a typo does.
     */
    fun matches(text: String, raw: String): Boolean = Fuzzy.starts(Fuzzy.fold(text), Fuzzy.Prepared(raw))

    /**
     * [matches] over everything a search inside a chat is matched against ([MediaItem.searchText]),
     * and the title the viewer gave the video.
     */
    fun matches(item: MediaItem, raw: String): Boolean = starts(item, Fuzzy.prepare(raw))

    private fun starts(item: MediaItem, prepared: Fuzzy.Prepared): Boolean =
        Fuzzy.starts(item.searchFolded, prepared) ||
            VideoCorrections.current[item.id]?.title?.let { Fuzzy.starts(Fuzzy.fold(it), prepared) } == true

    /**
     * The videos of [chatId] (and [topicId], 0 for all), and of [older], the group it was upgraded
     * from (0 for none), among [known] that answer [raw], best first,
     * each once by message id. What is already loaded, so it is shown before Telegram answers.
     */
    fun local(known: List<MediaItem>, chatId: Long, raw: String, topicId: Int = 0, older: Long = 0): List<MediaItem> {
        val prepared = Fuzzy.prepare(raw)
        if (prepared.plain.isEmpty()) return emptyList()
        val mine = known.asSequence()
            .filter { (it.chatId == chatId || (older != 0L && it.chatId == older)) && (topicId == 0 || it.topicId == topicId) }
            .distinctBy { it.id }
            .filter { starts(it, prepared) }
            .toList()
        return rank(mine, raw)
    }

    /** Telegram's answer ranked against what was typed, dropping what does not answer it at all. */
    fun rank(items: List<MediaItem>, raw: String): List<MediaItem> = Fuzzy.rankVideos(items, raw)

    /** What Telegram answered the words as typed: all of it, those that say the words in what is kept of them first. */
    fun answered(items: List<MediaItem>, raw: String): List<MediaItem> = merge(rank(items, raw), items)

    /**
     * Pages of several spellings as one answer: each message once, ranked against what was typed,
     * and among equally good matches the newest first, so which spelling found a file (the words or
     * a release name's dots) never decides where it is listed.
     */
    fun rankTogether(items: List<MediaItem>, raw: String): List<MediaItem> =
        rank(items.distinctBy { it.id }.sortedWith(ChatTimeline.NEWEST_FIRST), raw)

    /**
     * [page] added under [shown]: what is listed stays where it is (no card moves under the
     * viewer's finger), and what is new goes after it, in its own order, each once by message id.
     */
    fun merge(shown: List<MediaItem>, page: List<MediaItem>): List<MediaItem> {
        if (page.isEmpty()) return shown
        val seen = shown.mapTo(HashSet()) { it.id }
        val fresh = page.filter { seen.add(it.id) }
        return if (fresh.isEmpty()) shown else shown + fresh
    }
}

/** How a chat search found what it lists. */
enum class ChatSearchHow {
    /** Only what was loaded already: Telegram has not answered yet. */
    Local,

    /** Telegram's search, which can page on. */
    Server,

    /** The chat's history read back and matched here: Telegram's search found nothing or failed. */
    Scanned,

    /** No connection: what TDLib keeps on this device, read back and matched here. */
    Offline,
}

/** What a chat search lists now. */
data class ChatSearchAnswer(
    val items: List<MediaItem>,
    val how: ChatSearchHow,
    /** No more to ask for by scrolling: Telegram's pages ran out, or the history was read to the start. */
    val endReached: Boolean,
    /** Messages of the history read so far ([ChatSearchHow.Scanned] and [ChatSearchHow.Offline]). */
    val scanned: Int = 0,
    /** The history read stopped at its bound before the chat's start: Search deeper goes on. */
    val canGoDeeper: Boolean = false,
    /** The last thing asked failed outright (nothing at all could be read): Try again. */
    val failed: Throwable? = null,
    /** What a pasted post link came to when it listed nothing. */
    val link: ChatSearchLink = ChatSearchLink.None,
)

/** One page of a chat's history, read back from [ChatHistoryPage.next]. */
data class ChatHistoryPage(
    /** The videos among the messages read. */
    val items: List<MediaItem>,
    /** Messages read, videos or not. */
    val read: Int,
    /** Where the next page starts (the oldest message read), 0 once the chat's start is reached. */
    val next: Long,
    /** The photos of albums among the messages read, so an album split across two pages is still put together. */
    val photos: List<AlbumPhoto> = emptyList(),
)

/** What a chat search asks TDLib for. Each call throws when it fails. */
interface ChatSearchSource {
    /** `searchChatMessages` for [query] with the video, document and animation filters, from [cursors]. */
    suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage

    /** `getChatHistory` back from [fromMessageId] (0 for the newest), at most [limit] messages; only from disk when [onlyLocal]. */
    suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage

    /** [history] of [chatId], the group this chat was upgraded from; nothing where there is none to read. */
    suspend fun olderHistory(chatId: Long, fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage =
        ChatHistoryPage(emptyList(), 0, 0L)

    /** False when Telegram cannot be reached now. */
    suspend fun online(): Boolean

    /**
     * Where [link] leads, through Telegram's read-only link lookup (`getMessageLinkInfo`, nothing is
     * joined or written); null when this source cannot look links up. Throws when the lookup fails.
     */
    suspend fun post(link: TgLink.Post): ResolvedPost? = null
}

/** A post link resolved: the chat it is in (0 when Telegram would not say) and its video, if it holds one. */
data class ResolvedPost(val chatId: Long, val video: MediaItem?)

/** Why a pasted post link answered with no video in the chat that was searched. */
enum class ChatSearchLink {
    /** The text was no link, or the link's video is listed. */
    None,

    /** The link is to a post in another chat: the search across chats opens it. */
    OtherChat,

    /** The post is gone, holds no video, or the link is wrong. */
    NotFound,
}

/**
 * One search of one chat for [typed], through [source]. Not shared between threads: the view model
 * runs one at a time and drops it when the words change, so a stale answer never lands.
 *
 * TDLib calls are bounded: [first] makes at most [ChatSearch.spellings] searches (four to seven,
 * of three filters each, a release spelling up to [ChatSearch.RELEASE_PAGES] pages) and, beside
 * them, one round of history pages (500 messages, seven calls at most), [more] one page, [deeper]
 * one round. A flood wait is waited out once, by this search alone; another one, or a
 * longer one, reads the history instead, so retries stop by themselves.
 */
class ChatSearchRun(
    private val source: ChatSearchSource,
    typed: String,
    known: List<MediaItem>,
    private val chatId: Long,
    private val topicId: Int = 0,
    /** Waits out a flood wait; the tests pass virtual time. */
    private val wait: suspend (Long) -> Unit = { delay(it) },
    /** The group this chat was upgraded from, when its videos are listed under it; 0 for none. */
    private val older: Long = 0,
) {
    val query: String = ChatSearch.clean(typed)

    /** A post link in the box: it is looked up, never sent to Telegram's word search as text. */
    private val link: TgLink.Post? = ChatSearch.linkIn(typed)
    private var linkNote = ChatSearchLink.None
    private var linkFailure: Throwable? = null

    private var items: List<MediaItem> =
        if (link != null) ChatSearch.byLink(known, chatId, link, topicId) else ChatSearch.local(known, chatId, query, topicId, older)
    private var how = ChatSearchHow.Local
    private var spelling = ""
    private var cursors = MediaCursors()
    private var serverDone = false
    /** Where the words as typed stand when their first pages held nothing and more follow. */
    private var typedLeft: MediaCursors? = null
    private var scanFrom = 0L
    private var scanningOlder = false
    private var scanned = 0
    private var scanDone = false
    private var floodWaited = false
    /** Telegram asked for a wait, short or long: nothing extra is asked of it after that. */
    private var flooded = false

    /** The albums' photos met while reading the history, and the albumed videos still waiting for theirs. */
    private val albumPhotos = HashMap<Long, AlbumPhoto>()
    private var pendingAlbumVideos: List<MediaItem> = emptyList()

    /** Whether this search is reading the chat's history rather than paging Telegram's answer. */
    val readingHistory: Boolean get() = how == ChatSearchHow.Scanned || how == ChatSearchHow.Offline

    /** What is listed before anything is asked: the matches among what is loaded. */
    fun local(): ChatSearchAnswer = answer()

    /**
     * The first answer, added under the local one: Telegram's search and, beside it, the newest
     * part of the history read and matched here, which finds the release names Telegram's word
     * search cannot see. When Telegram finds nothing or fails, the history is the answer, and
     * Search deeper reads on; offline it is what TDLib keeps on this device.
     */
    suspend fun first(): ChatSearchAnswer {
        if (link != null) return openLink(link)
        if (query.isEmpty()) return answer().copy(endReached = true)
        if (!source.online()) {
            how = ChatSearchHow.Offline
            val (read, failure) = round(onlyLocal = true)
            items = ChatSearch.merge(items, read)
            return answer().copy(failed = failure)
        }
        return coroutineScope {
            val history = async { round(onlyLocal = false) }
            val told = askTelegram()
            val (read, failure) = history.await()
            if (!told.isNullOrEmpty()) {
                how = ChatSearchHow.Server
                items = ChatSearch.merge(ChatSearch.merge(items, told), read)
                answer()
            } else {
                how = ChatSearchHow.Scanned
                items = ChatSearch.merge(items, read)
                answer().copy(failed = failure)
            }
        }
    }

    /**
     * A pasted post link: its video when the chat already holds it, else one read-only lookup of
     * the link. A link to another chat, a post that is gone and a post with no video list nothing
     * and say which ([ChatSearchAnswer.link]).
     */
    private suspend fun openLink(link: TgLink.Post): ChatSearchAnswer {
        how = ChatSearchHow.Server
        serverDone = true
        if (items.isNotEmpty()) return answer()
        val own = ChatSearch.chatOf(link)
        if (own != null && own != chatId) {
            linkNote = ChatSearchLink.OtherChat
            return answer()
        }
        if (!source.online()) {
            how = ChatSearchHow.Offline
            linkFailure = com.tmplayer.platform.IOException(Failures.OFFLINE)
            return answer()
        }
        val resolved = try {
            source.post(link)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            linkFailure = e
            return answer()
        }
        val video = resolved?.video
        when {
            resolved == null || (resolved.chatId == 0L && video == null) -> linkNote = ChatSearchLink.NotFound
            resolved.chatId != chatId -> linkNote = ChatSearchLink.OtherChat
            video == null || (topicId != 0 && video.topicId != topicId) -> linkNote = ChatSearchLink.NotFound
            else -> items = listOf(video)
        }
        return answer()
    }

    /**
     * Each spelling in turn until one finds something that answers the query: those, ranked, with
     * the cursors kept for [more]. Empty when none did, null when Telegram could not be asked.
     */
    private suspend fun askTelegram(): List<MediaItem>? {
        val spellings = ChatSearch.spellings(query)
        for ((index, word) in spellings.withIndex()) {
            var page = ask(word, MediaCursors()) ?: return null
            var read = 1
            while (index == 0 && page.items.isEmpty() && !page.endReached && read++ < ChatSearch.RELEASE_PAGES) page = ask(word, page.cursors) ?: return null
            if (index == 0 && page.items.isEmpty() && !page.endReached) typedLeft = page.cursors
            val found = if (index == 0) ChatSearch.answered(page.items, query) else ChatSearch.rank(page.items, query)
            if (found.isEmpty()) continue
            spelling = word
            cursors = page.cursors
            serverDone = page.endReached
            // The release spellings still to come are asked once more (HX98): the words as typed
            // find the captioned small copies, and the large files named "Harbour.Notes.2160p.mkv"
            // answer only the dotted spelling. A failure of one leaves the answer standing.
            val release = ChatSearch.releaseSpellings(query).filter { it in spellings.drop(index + 1) }
            var more = page.items
            // Read on while there is more: a page lists only what all three searches have been read
            // back past ([PageHorizon]), and these cursors are not kept for [more], so an older
            // video cut from the first page would never be listed.
            for (other in release) {
                var from = MediaCursors()
                for (read in 1..ChatSearch.RELEASE_PAGES) {
                    if (flooded) break
                    val extra = ask(other, from) ?: break
                    more = ChatSearch.merge(more, extra.items)
                    if (extra.endReached) break
                    from = extra.cursors
                }
            }
            // Ranked together, not the spellings' finds after the words' (HX96 review): the large
            // release-named files answer only a spelling, and were always listed last.
            return if (more === page.items) found else ChatSearch.merge(ChatSearch.rankTogether(more, query), found)
        }
        return emptyList()
    }

    /** The next page, as the viewer scrolls: Telegram's next one. The history goes on only by [deeper]. */
    suspend fun more(): ChatSearchAnswer {
        if (typedLeft != null) {
            val failure = readTyped()
            return answer().copy(failed = failure)
        }
        if (how != ChatSearchHow.Server || serverDone) return answer()
        val page = ask(spelling, cursors) ?: return answer().copy(failed = lastFailure ?: IllegalStateException("search failed"))
        cursors = page.cursors
        serverDone = page.endReached
        items = ChatSearch.merge(items, if (spelling == query) ChatSearch.answered(page.items, query) else ChatSearch.rank(page.items, query))
        return answer()
    }

    /** Search deeper: another round of the history, from where the last one stopped. */
    suspend fun deeper(): ChatSearchAnswer {
        // Only a search that is reading the history has a deeper to go to.
        if (!readingHistory) return answer()
        var failure = if (typedLeft != null) readTyped() else null
        if (!scanDone) {
            val (read, unread) = round(onlyLocal = how == ChatSearchHow.Offline)
            items = ChatSearch.merge(items, read)
            failure = unread ?: failure
        }
        return answer().copy(failed = failure)
    }

    /** The next page of the words as typed, from where their empty first pages stopped; its failure. */
    private suspend fun readTyped(): Throwable? {
        val from = typedLeft ?: return null
        val page = ask(query, from) ?: return lastFailure ?: IllegalStateException("search failed")
        typedLeft = page.cursors.takeUnless { page.endReached }
        items = ChatSearch.merge(items, ChatSearch.answered(page.items, query))
        return null
    }

    private var lastFailure: Throwable? = null

    /** One search, a flood wait waited out once; null when it failed. */
    private suspend fun ask(word: String, from: MediaCursors): MediaPage? {
        while (true) {
            try {
                return source.search(word, from, ChatSearch.PAGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailure = e
                val seconds = Failures.floodWaitSeconds(e.message)
                if (seconds != null) flooded = true
                if (seconds != null && seconds in 1..ChatSearch.MAX_FLOOD_WAIT_S && !floodWaited) {
                    floodWaited = true
                    wait(seconds * 1_000L)
                    continue
                }
                return null
            }
        }
    }

    /**
     * A round of the history, newest first from where the last round stopped: the matches, and
     * the failure when not one page could be read (said with Try again).
     */
    private suspend fun round(onlyLocal: Boolean): Pair<List<MediaItem>, Throwable?> {
        var failure: Throwable? = null
        var pages = 0
        var read = 0
        var found: List<MediaItem> = emptyList()
        // Bounded by messages and by calls: TDLib's first page of a chat it has not opened is often
        // a single message, so a round counts what it read, with a couple of calls to spare.
        while (read < ChatSearch.SCAN_PAGES * ChatSearch.SCAN_PAGE && pages < ChatSearch.SCAN_PAGES + 2 && !scanDone) {
            val page = try {
                if (scanningOlder) source.olderHistory(older, scanFrom, ChatSearch.SCAN_PAGE, onlyLocal)
                else source.history(scanFrom, ChatSearch.SCAN_PAGE, onlyLocal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
                break
            }
            pages++
            read += page.read.coerceAtLeast(0)
            scanned += page.read.coerceAtLeast(0)
            // An album's photo may sit on the page before or after its videos: the videos of earlier
            // pages that waited for theirs are folded again with every page's photos.
            if (page.photos.isNotEmpty()) albumPhotos.putAll(AlbumPosts.pick(page.photos))
            val folded = AlbumPosts.fold(page.items + pendingAlbumVideos, albumPhotos)
            pendingAlbumVideos = folded.filter { it.albumId != 0L && it.albumPhotoFileId == 0 && !it.hasCover }
                .sortedByDescending { it.messageId }.take(PENDING_ALBUM_VIDEOS)
            found = ChatSearch.merge(found, ChatSearch.local(folded, chatId, query, topicId, older))
            // An empty page, or one that does not move back, is the chat's start: never asked again.
            if (page.read <= 0 || page.next <= 0L || (scanFrom != 0L && page.next >= scanFrom)) {
                // The old group is read on from its newest once the chat itself has been.
                if (!scanningOlder && older != 0L) {
                    scanningOlder = true
                    scanFrom = 0L
                } else {
                    scanDone = true
                }
            } else {
                scanFrom = page.next
            }
        }
        return found to (if (pages == 0) failure else null)
    }

    private companion object {
        /** Albumed videos kept to meet their photo on a page read later; the oldest are let go. */
        const val PENDING_ALBUM_VIDEOS = 200
    }

    private fun answer(): ChatSearchAnswer = if (link != null) {
        ChatSearchAnswer(items, how, endReached = true, failed = linkFailure, link = linkNote)
    } else when (how) {
        ChatSearchHow.Server -> ChatSearchAnswer(items, how, endReached = serverDone && typedLeft == null)
        ChatSearchHow.Local -> ChatSearchAnswer(items, how, endReached = false)
        else -> ChatSearchAnswer(items, how, endReached = typedLeft == null, scanned = scanned, canGoDeeper = !scanDone || typedLeft != null)
    }
}
