package com.tmplayer.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChats
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.Failures
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.FolderFeed
import com.tmplayer.data.KidsLock
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.isCurrent
import com.tmplayer.data.Td
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/** What a folder's page reads. [TdFolderSource] is the account's; the tests hand in their own. */
interface FolderSource {
    /** The folders as the app knows them, loaded from disk before the first value. */
    val book: Flow<FolderBook>

    /** The chats that may be browsed, null when nothing narrows them; no value until that is read. */
    val gate: Flow<Set<Long>?>

    /** The smallest and largest video shown, as a chat's own grid has them. */
    val sizes: Flow<Pair<Long, Long>>

    /**
     * What one search across the account saw, so most folders need few reads. The default knows
     * nothing, and the members are then read one by one.
     */
    suspend fun window(): FolderFeed.Window = FolderFeed.Window(emptyList(), Int.MAX_VALUE)

    /** One page of a chat's videos. */
    suspend fun page(chatId: Long, cursors: MediaCursors): MediaPage

    /** The names of [ids], for the tiles and the rows. A chat it cannot name is left out. */
    suspend fun names(ids: List<Long>): Map<Long, String>
}

/** The signed in account. */
class TdFolderSource(private val sizeLimits: Flow<Pair<Long, Long>>) : FolderSource {
    private suspend fun repository() = ChatRepository(Td.awaitAuthorizedSession().client)

    override val book: Flow<FolderBook>
        get() = kotlinx.coroutines.flow.flow {
            withContext(Dispatchers.IO) { val _ = FolderBooks.load() }
            FolderBooks.book.collect { emit(it) }
        }

    override val gate: Flow<Set<Long>?>
        get() = ChatGate.readings
            .filter { ChatGate.readNow() && AddedChats.readNow() }
            .map { ChatGate.browsingNow() }

    override val sizes: Flow<Pair<Long, Long>> get() = sizeLimits

    /** Throws when a search fails: the page then asks the chats themselves. */
    override suspend fun window(): FolderFeed.Window = repository().folderWindow()

    override suspend fun page(chatId: Long, cursors: MediaCursors): MediaPage =
        repository().mediaPage(chatId, cursors, pageSize = HomeReads.CHAT_PAGE)

    override suspend fun names(ids: List<Long>): Map<Long, String> {
        val repository = repository()
        return coroutineScope {
            ids.chunked(16).flatMap { chunk ->
                chunk.map { id -> async { runCatchingCancellable { repository.summary(id) }.getOrNull() } }.awaitAll()
            }.filterNotNull().associate { it.id to it.title }
        }
    }
}

/** How a folder's videos stand: all of them newest first, or a row for each chat. */
enum class FolderOrder { Newest, ByChat }

/**
 * A folder's page.
 *
 * @param chats the folder's members the viewer may see, in the folder's order.
 * @param videos newest first, each passed by the same gate as everywhere else.
 * @param found [videos] before copies were folded: what the page arranges into posters and shows.
 * @param loading true until the first tiles, or the news that there are none.
 * @param more whether [FolderViewModel.loadMore] would read anything.
 * @param full true at [FolderViewModel.MAX_VIDEOS]: older ones are in the chats.
 * @param missed a chat's read failed twice and was passed over: its videos are not all here.
 * @param gone the folder was deleted, or another profile opened: the page closes.
 * @param chatVideos a chat's own newest, read when its row is seen ([FolderOrder.ByChat]).
 * @param chatFound [chatVideos] before folding, as [found] is to [videos].
 */
data class FolderPage(
    val folder: ChatFolderSummary? = null,
    val chats: List<Long> = emptyList(),
    val names: Map<Long, String> = emptyMap(),
    val videos: List<MediaItem> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val failure: String? = null,
    val more: Boolean = false,
    val full: Boolean = false,
    val missed: Boolean = false,
    val gone: Boolean = false,
    val order: FolderOrder = FolderOrder.Newest,
    val unwatched: Boolean = false,
    val chatVideos: Map<Long, List<MediaItem>> = emptyMap(),
    val found: List<MediaItem> = videos,
    val chatFound: Map<Long, List<MediaItem>> = chatVideos,
) {
    /** [videos] as the Unwatched pill leaves them. */
    fun shown(finished: (MediaItem) -> Boolean): List<MediaItem> =
        if (unwatched) videos.filterNot(finished) else videos

    /** What Play newest plays: the newest not yet watched, else the newest. */
    fun playNewest(finished: (MediaItem) -> Boolean): MediaItem? = videos.firstOrNull { !finished(it) } ?: videos.firstOrNull()
}

/**
 * One folder's page, shared by the phone, the television and the desktop (folders plan, section 4).
 * It reads the members a few at a time, only while the list is not yet final ([FolderFeed]):
 * [FIRST_READS] pages to open it and as many again for each [loadMore].
 *
 * Reading the members of a folder never read before is the chat list's job ([FolderReads]); until
 * it has, the page is [FolderPage.loading].
 */
class FolderViewModel(
    val folderId: Int,
    private val source: FolderSource,
    private val work: CoroutineContext = Dispatchers.Default,
) : ViewModel() {

    private val stamp: AccountStamp = Accounts.stamp

    private val _state = MutableStateFlow(FolderPage())
    val state: StateFlow<FolderPage> = _state.asStateFlow()

    private var members: List<Long> = emptyList()
    private var sizes: Pair<Long, Long>? = null
    private var feed: FolderFeed.State? = null
    private var window: FolderFeed.Window? = null
    private var cap = FIRST_READS

    /** A chat's first page, kept for the life of the page: the gate changing costs nothing twice. */
    private val pages = HashMap<Long, MediaPage>()

    /** The chat whose read failed last: failing again, it is passed over rather than asked for ever. */
    private var failed: Long? = null

    /** A chat was passed over in this read of the folder. */
    private var missed = false
    private var read: Job? = null
    private var readAt = TimeSource.Monotonic.markNow()

    /** While a refresh reads again, the old list stays until the new one is whole. */
    private var holding = false
    private val wanted = HashSet<Long>()

    /** The videos behind the cards last put on screen: whatever is read next, they stay. */
    private var onScreen: List<MediaItem> = emptyList()

    init {
        viewModelScope.launch {
            combine(source.book, source.gate, source.sizes) { book, gate, limits -> Triple(book, gate, limits) }
                .distinctUntilChanged()
                .collect { (book, gate, limits) -> follow(book, gate, limits) }
        }
    }

    private suspend fun follow(book: FolderBook, gate: Set<Long>?, limits: Pair<Long, Long>) {
        val folder = book.folder(folderId)
        if (folder == null || !stamp.isCurrent) {
            read?.cancel()
            _state.value = FolderPage(gone = true, loading = false)
            return
        }
        val known = folder.members
        val visible = known.orEmpty().filter { KidsLock.allows(gate, it) }
        val changed = feed == null || visible.toSet() != members.toSet() || limits != sizes
        members = visible
        sizes = limits
        // A chat the gate now closes leaves the screen at once, before anything is read again.
        val allowed = visible.toHashSet()
        onScreen = onScreen.filter { it.chatId in allowed }
        _state.update { now ->
            now.copy(
                folder = folder.info,
                chats = visible,
                videos = now.videos.filter { it.chatId in allowed },
                chatVideos = now.chatVideos.filterKeys { it in allowed },
                found = now.found.filter { it.chatId in allowed },
                chatFound = now.chatFound.filterKeys { it in allowed },
                loading = known == null || (now.loading && visible.isNotEmpty()),
                gone = false,
            )
        }
        if (known == null) return
        if (changed) restart()
        val unnamed = visible.filterNot { it in _state.value.names }
        if (unnamed.isNotEmpty()) {
            viewModelScope.launch {
                val found = runCatchingCancellable { source.names(unnamed) }.getOrDefault(emptyMap())
                _state.update { it.copy(names = it.names + found) }
            }
        }
    }

    private suspend fun restart() {
        read?.cancel()
        feed = null
        missed = false
        if (members.isEmpty()) {
            _state.update { it.copy(videos = emptyList(), found = emptyList(), loading = false, loadingMore = false, more = false, failure = null) }
            return
        }
        launchRead()
    }

    /** Reads the next members, at the foot of the list; after a failure, the one that failed again. */
    fun loadMore() {
        val now = _state.value
        if (read?.isActive == true || now.gone || (!now.more && now.failure == null)) return
        if (now.failure == null) cap += FIRST_READS
        launchRead()
    }

    /** Everything asked again: a pull, or the line coming back. */
    fun refresh() {
        read?.cancel()
        pages.clear()
        window = null
        feed = null
        cap = FIRST_READS
        failed = null
        missed = false
        wanted.clear()
        holding = _state.value.videos.isNotEmpty()
        _state.update { it.copy(chatVideos = emptyMap(), chatFound = emptyMap()) }
        if (members.isNotEmpty()) launchRead()
    }

    /** The page opened again: read anew once what it holds is [STALE_AFTER] old. */
    fun reopened() {
        if (readAt.elapsedNow() >= STALE_AFTER && read?.isActive != true) refresh()
    }

    fun setOrder(order: FolderOrder) = _state.update { it.copy(order = order) }

    fun setUnwatched(on: Boolean) = _state.update { it.copy(unwatched = on) }

    /** A chat's row came on screen ([FolderOrder.ByChat]): its newest page, once. */
    fun wantChat(chatId: Long) {
        if (chatId !in members || chatId in _state.value.chatVideos || !wanted.add(chatId)) return
        viewModelScope.launch {
            val page = runCatchingCancellable { pageOf(chatId) }.getOrNull()
            if (page == null) {
                val _ = wanted.remove(chatId)
                return@launch
            }
            val (found, kept) = withContext(work) { sized(page.items).let { it to FolderFeed.cards(it) } }
            if (chatId in members && stamp.isCurrent) {
                _state.update { it.copy(chatVideos = it.chatVideos + (chatId to kept), chatFound = it.chatFound + (chatId to found)) }
            }
        }
    }

    private suspend fun pageOf(chatId: Long): MediaPage =
        pages[chatId] ?: askFor(chatId, MediaCursors()).also { pages[chatId] = it }

    private suspend fun askFor(chatId: Long, cursors: MediaCursors): MediaPage =
        withTimeoutOrNull(PAGE_TIMEOUT_MS) { source.page(chatId, cursors) }
            ?: throw java.io.IOException(com.tmplayer.ui.components.SlowAnswer.MESSAGE)

    private fun launchRead() {
        readAt = TimeSource.Monotonic.markNow()
        _state.update { it.copy(loadingMore = it.videos.isNotEmpty(), loading = it.videos.isEmpty(), failure = null) }
        read = viewModelScope.launch { readOn() }
    }

    private suspend fun readOn() {
        val searched = window ?: runCatchingCancellable { source.window() }
            .getOrDefault(FolderFeed.Window(emptyList(), Int.MAX_VALUE))
            .also { window = it }
        var state = feed ?: FolderFeed.start(members, emptyMap(), searched)
        feed = state
        while (true) {
            publish(state, reading = true)
            var batch = state
            val lanes = ArrayList<com.tmplayer.data.FeedLane>()
            // At most [AT_ONCE] chats asked together, each a different one.
            while (lanes.size < AT_ONCE) {
                val lane = FolderFeed.next(batch, MAX_VIDEOS, cap - lanes.size) ?: break
                lanes += lane
                batch = batch.copy(lanes = batch.lanes.filterNot { it.chatId == lane.chatId })
            }
            if (lanes.isEmpty()) break
            val answers = coroutineScope {
                lanes.map { lane ->
                    async {
                        val first = lane.cursors == MediaCursors()
                        lane to runCatchingCancellable { if (first) pageOf(lane.chatId) else askFor(lane.chatId, lane.cursors) }
                    }
                }.awaitAll()
            }
            var trouble: Throwable? = null
            for ((lane, answer) in answers) {
                val page = answer.getOrNull()
                if (page != null) {
                    state = FolderFeed.read(state, lane.chatId, page)
                    if (failed == lane.chatId) failed = null
                    continue
                }
                if (failed == lane.chatId) {
                    missed = true
                    state = state.copy(lanes = state.lanes.map { if (it.chatId == lane.chatId) it.copy(done = true) else it })
                } else {
                    failed = lane.chatId
                    trouble = answer.exceptionOrNull()
                }
            }
            feed = state
            if (trouble != null) {
                Td.noteFailure(trouble.message)
                publish(state, reading = false, failure = Failures.humanise(trouble))
                return
            }
        }
        publish(state, reading = false)
    }

    private suspend fun publish(state: FolderFeed.State, reading: Boolean, failure: String? = null) {
        if (!stamp.isCurrent || (holding && reading)) return
        // A refresh that reached its end replaces the old list; anything else only adds to what is shown.
        val before = if (holding && failure == null) emptyList() else onScreen
        holding = false
        // Once reading stops, whatever was found; while it runs, only what will not move.
        val at = if (reading) cap else state.reads
        // Held before the size limits, so a later publish sizes it again.
        var kept: List<MediaItem> = emptyList()
        val (found, videos, full) = withContext(work) {
            val shown = FolderFeed.keeping(before, FolderFeed.shown(state, MAX_VIDEOS, at), MAX_VIDEOS)
            val sized = sized(shown)
            kept = shown
            Triple(sized, FolderFeed.cards(sized), shown.size >= MAX_VIDEOS)
        }
        val allowed = members.toHashSet()
        onScreen = kept.filter { video -> video.chatId in allowed }
        _state.update {
            it.copy(
                videos = videos.filter { video -> video.chatId in allowed },
                found = found.filter { video -> video.chatId in allowed },
                loading = reading && videos.isEmpty(),
                loadingMore = reading && videos.isNotEmpty(),
                failure = failure,
                more = !reading && failure == null && !full && state.lanes.any { lane -> !lane.done },
                full = full,
                missed = missed,
            )
        }
    }

    private fun sized(items: List<MediaItem>): List<MediaItem> {
        val (min, max) = sizes ?: return items
        return SplitPieces.join(items).filter { SizeFilter.matches(it.sizeBytes, min, max) }
    }

    companion object {
        /** Pages read to open the page, and for each further ask (8 chats, 24 requests). */
        const val FIRST_READS = 8

        /** Chats asked at once. */
        const val AT_ONCE = 3

        const val MAX_VIDEOS = 2_000
        const val PAGE_TIMEOUT_MS = 25_000L
        val STALE_AFTER = 3.minutes
    }
}
