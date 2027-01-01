package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FeedLane
import com.tmplayer.data.FeedMerge
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaPage
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeRows
import com.tmplayer.data.hasContent
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NewEpisode
import com.tmplayer.data.NewEpisodes
import com.tmplayer.data.UpNext
import kotlinx.coroutines.sync.withLock
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.EpisodeNeighbours
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShowReached
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.WorkStatus
import com.tmplayer.data.Failures
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.asCoroutineDispatcher
import com.tmplayer.data.WatchLaterRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import com.tmplayer.data.batched
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Where Home's videos come from: Telegram in the app, a fixture in the promo build and the tests. */
interface HomeSource {
    /** A starred chat's newest videos, newest first. */
    suspend fun chatMedia(chatId: Long): List<MediaItem>

    /**
     * [chatMedia], and whether that reached the chat's oldest video. A source that cannot tell says
     * it did, so a row only offers "See all" for what it can show is there.
     */
    suspend fun chatMediaPage(chatId: Long): Pair<List<MediaItem>, Boolean> = chatMedia(chatId) to true

    /**
     * [chatMediaPage], with where its read stopped ([FeedLane]: the cursors and the oldest date
     * read), so a See all page can read on from there. A source that cannot tell leaves the lane
     * null, and the page starts that chat from its newest video again.
     */
    suspend fun chatMediaRead(chatId: Long): Pair<List<MediaItem>, FeedLane?> {
        val (items, ended) = chatMediaPage(chatId)
        return items to if (ended) FeedLane(chatId, oldest = items.minOfOrNull { it.date }, done = true) else null
    }

    /** One page of [chatId]'s videos from [cursors], newest first, for a See all page reading on. */
    suspend fun chatMediaFrom(chatId: Long, cursors: MediaCursors): MediaPage =
        MediaPage(emptyList(), cursors, endReached = true)

    /**
     * One page of [chatId]'s videos and documents that Telegram matches to [query], from [cursors],
     * for finding the rest of a video cut into pieces that Home's window of the chat cut short
     * ([SplitPieces.missingFrom]). Null where a source cannot search.
     */
    suspend fun searchPage(chatId: Long, topicId: Int, query: String, cursors: MediaCursors): MediaPage? = null

    /** The newest videos across every chat. */
    suspend fun recentMedia(): List<MediaItem>

    /**
     * [recentMedia] kept to what its two searches (videos, documents) were both read back past,
     * for Recently added over the chats the viewer chose: the two reach back very unevenly, and a
     * chat's old documents stood among the others' newest videos (issue 44). The same by default.
     */
    suspend fun recentMediaSettled(): List<MediaItem> = recentMedia()

    /** The one search across the account every folder row starts from ([com.tmplayer.data.FolderFeed.window]). */
    suspend fun folderWindow(): com.tmplayer.data.FolderFeed.Window = com.tmplayer.data.FolderFeed.Window(emptyList(), null)

    /** The video behind a Continue watching record, for its picture; null when Telegram has no answer. */
    suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem?

    /** Whether [item]'s file is whole on this device now, rather than when it was fetched. */
    suspend fun wholeOnDevice(item: MediaItem): Boolean = item.onDevice

    /** The chats whose videos changed while Home is open, a window at a time. None by default. */
    fun changedChats(): Flow<Set<Long>> = emptyFlow()

    /** Asks for [chatId]'s new posts as they happen until the handle is closed; null where nothing follows them. */
    suspend fun follow(chatId: Long): AutoCloseable? = null

    /**
     * A show's newest videos in [chatId], found by [query] and kept to the forum topic [messageId]
     * (an episode the viewer watched) was posted in, newest first: one small search, for New
     * episodes. None by default.
     */
    /** One page of a chat's videos, for the next episode a show's newest few did not hold; null where there is none to ask. */
    suspend fun showPage(chatId: Long, messageId: Long, query: String, cursors: MediaCursors): MediaPage? = null

    suspend fun showMedia(chatId: Long, messageId: Long, query: String): List<MediaItem> = emptyList()

    /**
     * [ids] as the chat list draws them, read one by one from what TDLib already knows (Saved
     * Messages' among them when asked for): Home's own way to its starred and found chats while
     * the chat list is still on its way. None by default.
     */
    suspend fun chatSummaries(ids: Collection<Long>): List<ChatSummary> = emptyList()
}

/** How Home reads one chat for its row: a page or a few, shared by Telegram's source and the synthetic account in the tests. */
object HomeReads {
    /**
     * Per search, three searches a chat. One large read rather than several small ones, as the web
     * app reads (2026-12-08, SP1): 20 a search took two to four rounds one after the other on a
     * chat Telegram answers short, each round a wait on the same flood bucket as the other rows.
     */
    const val CHAT_PAGE = 50

    /** The most pages Home reads of one chat for its rows. */
    const val HOME_PAGES = 2

    /**
     * What counts as a row's worth: room for a row of ten after the size limits and a show folding
     * several episodes into one tile. Reading stops once this many have come.
     */
    const val ROW_ENOUGH = 20

    /**
     * Telegram's first answer is often short of the page asked for (Saved Messages gave 8 of 20
     * with more to come), so a second page is read when a row's worth has not come and the chat has
     * more: a show a few uploads down was missing. [pages] and [enough] are the tests' to vary.
     */
    suspend fun read(
        chatId: Long,
        pages: Int = HOME_PAGES,
        enough: Int = ROW_ENOUGH,
        page: suspend (MediaCursors) -> MediaPage,
    ): Pair<List<MediaItem>, FeedLane> {
        val items = ArrayList<MediaItem>()
        var lane = FeedLane(chatId)
        repeat(pages) {
            val next = page(lane.cursors)
            pagesRead++
            items += next.items
            lane = FeedMerge.advance(listOf(lane), chatId, next).single()
            if (lane.done || items.size >= enough) return items to lane
        }
        return items to lane
    }

    /**
     * [lane] wound back to the oldest video of [window], the part of a read Home keeps
     * ([HomeViewModel.ROW_KEEP]), so a See all page reads on from there and skips nothing. Each
     * search that read past it, or ran out, is asked again from it, as [com.tmplayer.data.PageHorizon]
     * does for a page: what lies beyond was read and dropped. [lane] as it was for an empty window.
     */
    fun windBack(lane: FeedLane, window: List<MediaItem>): FeedLane {
        if (window.isEmpty()) return lane
        val line = window.minOf { it.messageId }
        fun back(next: Long, done: Boolean): Pair<Long, Boolean> =
            // 0 and not done: a search not asked yet, which starts from the newest anyway.
            if (next == 0L && !done) next to false else if (done || next < line) line to false else next to false
        val c = lane.cursors
        val (video, videoDone) = back(c.video, c.videoDone)
        val (document, documentDone) = back(c.document, c.documentDone)
        val (animation, animationDone) = back(c.animation, c.animationDone)
        val cursors = c.copy(
            video = video, document = document, animation = animation,
            videoDone = videoDone, documentDone = documentDone, animationDone = animationDone,
        )
        return lane.copy(cursors = cursors, oldest = window.minOf { it.date }, done = false)
    }

    /** Pages read by [read] in this process, for the tm-perf line of a Home load (two threads may miss one; it is a count to read, not to act on). */
    @Volatile
    var pagesRead: Int = 0
        private set
}

/** The signed in account, through TDLib. */
object TdHomeSource : HomeSource {
    private suspend fun repository() = ChatRepository(Td.awaitAuthorizedSession().client)

    override suspend fun chatMedia(chatId: Long): List<MediaItem> =
        repository().mediaPage(chatId, pageSize = HomeReads.CHAT_PAGE).items

    override suspend fun chatMediaPage(chatId: Long): Pair<List<MediaItem>, Boolean> =
        chatMediaRead(chatId).let { (items, lane) -> items to (lane?.done == true) }

    override suspend fun chatMediaRead(chatId: Long): Pair<List<MediaItem>, FeedLane?> {
        val repository = repository()
        return HomeReads.read(chatId) { cursors -> repository.mediaPage(chatId, cursors, pageSize = HomeReads.CHAT_PAGE) }
    }

    override suspend fun chatMediaFrom(chatId: Long, cursors: MediaCursors): MediaPage =
        repository().mediaPage(chatId, cursors, pageSize = MORE_PAGE)

    override suspend fun searchPage(chatId: Long, topicId: Int, query: String, cursors: MediaCursors): MediaPage =
        repository().mediaPage(chatId, cursors, query = query, topicId = topicId)

    override suspend fun recentMedia(): List<MediaItem> = repository().recentMedia()

    override suspend fun recentMediaSettled(): List<MediaItem> = repository().recentMedia(settled = true)

    override suspend fun folderWindow(): com.tmplayer.data.FolderFeed.Window = repository().folderWindow()

    override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? =
        repository().mediaItem(chatId, messageId)

    override suspend fun wholeOnDevice(item: MediaItem): Boolean = Td.wholeOnDevice(item)

    override suspend fun chatSummaries(ids: Collection<Long>): List<ChatSummary> {
        val repository = repository()
        // Saved Messages too: Home always reads it, chat list or not.
        val wanted = (ids + Td.myId()).filter { it != 0L }.distinct()
        return kotlinx.coroutines.coroutineScope {
            wanted.chunked(SUMMARY_CHUNK).flatMap { chunk ->
                chunk.map { id -> async { runCatchingCancellable { repository.summary(id) }.getOrNull() } }.awaitAll().filterNotNull()
            }
        }
    }

    override fun changedChats(): Flow<Set<Long>> =
        // Not for every message edited into text: a busy group edits all day, and each would be a
        // search of that chat. A row showing a video edited away catches up at the next refresh.
        Td.videoChanges.filterNot { it is com.tmplayer.data.VideoChange.Removed && it.byEdit }.batched(LIVE_WINDOW_MS).map { batches -> batches.mapTo(HashSet()) { it.chatId } }

    override suspend fun follow(chatId: Long): AutoCloseable? {
        Td.awaitAuthorizedSession()
        return Td.watchChat(chatId)
    }

    override suspend fun showPage(chatId: Long, messageId: Long, query: String, cursors: MediaCursors): MediaPage {
        val repository = repository()
        val topic = runCatchingCancellable { repository.topicOf(chatId, messageId) }.getOrDefault(0)
        return repository.mediaPage(chatId, cursors, query = query, topicId = topic)
    }

    override suspend fun showMedia(chatId: Long, messageId: Long, query: String): List<MediaItem> {
        val repository = repository()
        // In a group with topics the show is looked for in its own topic, as the player does, or
        // another section's "Lecture 12" would pass for the next one of this course.
        val topic = runCatchingCancellable { repository.topicOf(chatId, messageId) }.getOrDefault(0)
        return repository.mediaPage(chatId, query = query, pageSize = SHOW_PAGE, topicId = topic).items
    }

    /** Chats read from TDLib's memory at once for [chatSummaries]. */
    private const val SUMMARY_CHUNK = 16

    /** Per search, for a show in progress: what arrived since a visit is the newest handful. */
    private const val SHOW_PAGE = 10

    /** Longer than a grid's: a row fetched again is a search, and Home has several rows to keep. */
    private const val LIVE_WINDOW_MS = 3_000L

    /** Per search when a See all page reads on: a grid's page, as a chat's own grid reads. */
    private const val MORE_PAGE = 40
}

/**
 * Home's videos, fetched a row at a time as the rows come on screen.
 *
 * Nothing is asked for up front: a row asks with [request] when the lazy list first composes it,
 * so somebody with thirty starred chats pays for the three on screen, and a 1 GB television is
 * never holding thirty pages of thumbnails at once. At most [PARALLEL] fetches run together.
 *
 * What arrives is kept for the life of the screen, so scrolling back up does not ask again;
 * [refresh] starts over.
 */
class HomeViewModel(
    private val source: HomeSource = TdHomeSource,
    /** The size limits from Settings, applied as in a chat's grid; read per fetch so a change lands on refresh. */
    private val sizeLimits: suspend () -> Pair<Long, Long> = { SizeFilter.DEFAULT_MIN to SizeFilter.DEFAULT_MAX },
    /** Where the shows in progress and their new episodes are worked out: off the main thread. */
    private val work: kotlin.coroutines.CoroutineContext = Dispatchers.Default,
    /**
     * Whether Home is drawn from [HomeCache] and written back to it. Off in the tests and the
     * promo build, whose sources are fixtures.
     */
    private val cached: Boolean = false,
    /**
     * True while a video plays (the Android app's player): Home's own refetches, set off by a
     * post in one of its chats or by the line coming back, wait until it is false, so they never
     * compete with playback for the line and a weak CPU. Coming back from the player refreshes
     * Home anyway ([refreshIfStale]).
     */
    private val busy: () -> Boolean = { false },
    /** How many shows in progress may get an up next card: fewer on a low end device. */
    private val upNextShows: () -> Int = { NewEpisodes.UP_NEXT_LIMIT },
    /** The day, which turns the searches through the shows past the newest ([NewEpisodes.toAsk]). */
    private val today: () -> Long = { System.currentTimeMillis() / DAY_MS },
    /** Where the Cached badges are read off the disk again ([refreshLocalAvailability]): off the main thread. */
    private val disk: kotlin.coroutines.CoroutineContext = Dispatchers.IO,
    /** Whether Telegram is reachable: coming back asks again for the rows that failed. */
    private val connected: Flow<Boolean> = Td.connected,
    /** Milliseconds that only go forward, for the budgets' pauses; the tests pass their virtual clock. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /**
     * Whether Telegram has accepted the session. Home drawn from the disk before it (EarlyHome)
     * holds every fetch until it is true; a Home only ever drawn signed in keeps the default.
     */
    signedIn: () -> Boolean = { true },
) : ViewModel(com.tmplayer.platform.JobFailures.viewModelScope("Home")) {
    /** The channels My channels can show, as the rows were last built from them: what its editor lists. */
    var channels by androidx.compose.runtime.mutableStateOf(emptyList<ChatSummary>())

    /** The order My channels was first drawn in this visit: later news never moves a tile. */
    private var channelOrder = emptyList<Long>()

    /** [listed] in the order first drawn, a channel that turned up since at the end. */
    internal fun steady(listed: List<ChatSummary>): List<ChatSummary> {
        val kept = HomeRows.steadyChannels(listed, channelOrder)
        channelOrder = (channelOrder + kept.map { it.id }).distinct()
        return kept
    }

    /**
     * Every TDLib fetch Home makes, run to a budget ([HomeFetches]). Declared ahead of `init`,
     * whose collectors use it.
     */
    private val fetches = HomeFetches(viewModelScope, PARALLEL, clock, signedIn = signedIn)

    /**
     * True when Home has been waiting a few seconds with nothing coming back: Home shows what it
     * has (no placeholders for rows still out) and offers Refresh, and what failed is asked again.
     */
    val stalled: StateFlow<Boolean> = fetches.stalled

    /**
     * False while Home is not on screen: Home's own background work (a post in one of its chats,
     * the line coming back, the posters looked up ahead) waits until it is shown again.
     */
    @Volatile var shown: Boolean = true
        set(value) {
            field = value
            if (!value) takeReleases()
        }

    /**
     * New releases' cards as Home draws them ([rememberReleases]); null until the library answered
     * this run, while the row saved last time stands.
     */
    internal val releases = MutableStateFlow<List<ShelfEntry>?>(null)
    internal var releasesKey: List<Any?>? = null
    private var releasesPending: List<ShelfEntry>? = null
    private val releasesReadState = MutableStateFlow(false)

    /** True once the library has been asked for New releases ([HomeLayout.allOff] waits for it). */
    val releasesRead: StateFlow<Boolean> = releasesReadState.asStateFlow()

    internal fun noteReleasesRead() {
        releasesReadState.value = true
    }

    /** What the library answered: drawn now over a row nobody is looking at, else at the next visit ([takeReleases]). */
    internal fun offerReleases(cards: List<ShelfEntry>) {
        releasesPending = null
        // A row is never put into a Home being looked at, nor swapped under the remote or a finger.
        val up = lastRows.any { it is HomeRow.Releases }
        // With every other row off there is nothing for it to move.
        val bare = lastRows.all { it is HomeRow.Recent && !it.asRow }
        if (!shown || bare || (up && !HomeReleasesHold.held)) releases.value = cards else releasesPending = cards
        noteReleasesRead()
    }

    /** Home was left: what waited is drawn. */
    internal fun takeReleases() {
        releases.value = releasesPending ?: return
        releasesPending = null
    }

    /** Home's chats in their order on Home, as last handed to [fill]: the budgets go down it from the top. */
    private var order: List<Long> = emptyList()

    /**
     * Whether [fill] has been told Home's chats since the last [refresh]: from then on [order] is
     * the whole of what Home reads, even empty (every row off in Settings), and a refresh never
     * falls back to the rows the cache held.
     */
    @Volatile private var filled = false

    /**
     * False while Settings has Recently added and the carousel both off ([com.tmplayer.data.HomeLayout.needsRecent]):
     * the search across chats they are drawn from is not made, by a refresh or a post either.
     */
    @Volatile var recentWanted: Boolean = true

    /**
     * True while Recently added reads the chats the viewer added: the search across chats is then
     * kept to what both its searches reached ([HomeSource.recentMediaSettled]). Home picking its own
     * chats leaves it false, as it only needs to see which chats are busy.
     */
    @Volatile private var recentSettled: Boolean? = null

    /** Rows a refresh did not reach within its budget: asked again when they next come on screen. */
    private val stale = HashSet<Long>()

    private val _own = MutableStateFlow<List<ChatSummary>>(emptyList())

    /**
     * Home's own idea of its chats, for while the chat list is not there yet: the chats Home had
     * last time ([HomeCache]) and the starred and found ones read one by one ([learnChats]). Home
     * no longer waits for an account's whole chat list (HX8).
     */
    val ownChats: StateFlow<List<ChatSummary>> = _own.asStateFlow()

    private val chatsAsked = HashSet<Long>()

    /** True when this Home was drawn from last session's saved copy ([HomeCache]), for the tm-perf lines. */
    var restored: Boolean = false
        private set

    /** The rows [rememberHomeRows] built last (or restored from binary [HomeCache] on frame 1), drawn at once. */
    var lastRows: List<HomeRow> = emptyList()
        internal set

    private val _builtRows = MutableStateFlow<List<HomeRow>>(emptyList())
    internal val builtRows: StateFlow<List<HomeRow>> get() = _builtRows

    private val _savedHero = MutableStateFlow<List<String>?>(null)

    /**
     * The carousel's pages as last decided, by key ([HomeCache.Snapshot.heroKeys]): null is not
     * known, empty is nothing to feature.
     */
    val savedHero: StateFlow<List<String>?> = _savedHero.asStateFlow()

    private val _savedLayout = MutableStateFlow<HomeLayout?>(null)

    /** Home's layout as last drawn, for the frames before Settings is read; null when not known. */
    val savedLayout: StateFlow<HomeLayout?> = _savedLayout.asStateFlow()

    private val _savedLandscape = MutableStateFlow<Boolean?>(null)

    /** Card shape as Home was last drawn, for the frames before Settings is read; null when not known. */
    val savedLandscape: StateFlow<Boolean?> = _savedLandscape.asStateFlow()

    /** Settings was read: Home's cards are [landscape] ones, or portrait. */
    fun noteLandscape(landscape: Boolean) {
        _savedLandscape.value = landscape
    }

    /** Home's carousel decided on [keys]. */
    fun noteHero(keys: List<String>) {
        _savedHero.value = keys
    }

    /** Settings was read: [layout] is what Home draws. */
    fun noteLayout(layout: HomeLayout) {
        _savedLayout.value = layout.drawnOnly()
    }

    /** Current size bounds applied to Home items, kept in sync for frame-1 cached row filtering. */
    @Volatile internal var currentMinBytes: Long = SizeFilter.homeMin(SizeFilter.DEFAULT_MIN)
    @Volatile internal var currentMaxBytes: Long = SizeFilter.DEFAULT_MAX
    @Volatile internal var sizeLimitsRead: Boolean = false

    /** Monotonic [clock] timestamp when the current Hero-driving Recent row settled; -1 before any hero row. */
    @Volatile internal var heroSettledAtMs: Long = -1L
    @Volatile internal var heroInitialDwell: Boolean = true
    @Volatile internal var manualRefreshToken: Long = 0L

    internal fun nowClockMs(): Long = clock()

    internal fun heroDwellRemainingMs(nowMs: Long = clock()): Long {
        val settledAt = heroSettledAtMs
        if (settledAt < 0L || !shown) return 0L
        val window = if (heroInitialDwell) {
            com.tmplayer.ui.theme.Motion.HeroFirstAdvanceMs
        } else {
            com.tmplayer.ui.theme.Motion.HeroAdvanceMs
        }
        val elapsed = nowMs - settledAt
        return if (elapsed in 0 until window) window - elapsed else 0L
    }

    internal fun noteHeroSettled(initial: Boolean, nowMs: Long = clock()) {
        heroSettledAtMs = nowMs
        heroInitialDwell = initial
    }

    /** Draws the rows saved last time, filtered by the kids lock, added chats and size limits read now. */
    private fun seedCachedRows(saved: List<HomeRow>) {
        val rows = HomeLiveMerge.filterCachedRows(
            rows = saved,
            allowedChats = com.tmplayer.data.ChatGate.allowed.value,
            addedChats = com.tmplayer.data.AddedChats.ids.value,
            minBytes = currentMinBytes.takeIf { sizeLimitsRead },
            maxBytes = currentMaxBytes.takeIf { sizeLimitsRead },
        )
        if (rows.isEmpty()) return
        rows.forEach { row -> if (row is HomeRow.FolderVideos) folderFeed.seed(row.folderId, row.videos()) }
        lastRows = rows
        _builtRows.value = rows
        if (rows.any { it.hasContent() }) rowsSettled = true
        if (rows.any { it is HomeRow.Recent && it.loaded && it.entries.isNotEmpty() }) noteHeroSettled(initial = true)
    }

    internal fun noteBuiltRows(rows: List<HomeRow>) {
        lastRows = rows
        _builtRows.value = rows
    }

    /**
     * True once the rows have been built from an answer about the chats' videos: until then an
     * empty Home means "not built yet", not "nothing to show". Since the rows are built off the
     * main thread, Home opened empty for a moment on every cold start and showed the first run's
     * "Open Saved Messages" card to accounts full of videos.
     */
    var rowsSettled: Boolean by androidx.compose.runtime.mutableStateOf(false)
        internal set

    /** The last build was empty because Hide watched left everything out: the empty page says so. */
    var allWatched: Boolean by androidx.compose.runtime.mutableStateOf(false)
        internal set

    /**
     * What Home may draw for [shown], the rows the page has in hand (HX113). [rowsSettled] flips
     * in the frame the rows are built, but the shell hands them on a frame later
     * ([com.tmplayer.ShellHomeRows]), so for a frame or two "settled" met the old, empty rows and
     * the first run's card flashed over a full Home. [HomeLoad.Loading] holds the skeleton until
     * the rows the page holds are the ones that were built.
     */
    fun loadState(shown: List<HomeRow>): HomeLoad {
        val state = when {
            shown.isNotEmpty() -> HomeLoad.Rows
            !rowsSettled -> HomeLoad.Loading
            // Rows are built but not handed to the page yet. The skeleton belongs to the very first
            // load only: a page that already answered Empty keeps the card for the frame it takes
            // the rows, so a first video added later goes Empty to Rows with no skeleton between.
            lastRows.isNotEmpty() -> if (answeredEmpty) HomeLoad.Empty else HomeLoad.Loading
            else -> HomeLoad.Empty
        }
        answeredEmpty = state == HomeLoad.Empty
        return state
    }

    /** True when the last [loadState] answered [HomeLoad.Empty]: Loading is held back after that. */
    private var answeredEmpty = false

    private val _loaded = MutableStateFlow<Map<Long, List<MediaItem>>>(emptyMap())

    /** Each starred chat's videos, once fetched. A chat missing here has not answered yet. */
    val loaded: StateFlow<Map<Long, List<MediaItem>>> = _loaded.asStateFlow()

    private val _partial = MutableStateFlow<Set<Long>>(emptySet())

    /** The starred chats whose fetch stopped short of their oldest video: they have more than Home holds. */
    val partial: StateFlow<Set<Long>> = _partial.asStateFlow()

    private val _recent = MutableStateFlow<List<MediaItem>?>(null)

    /** The newest videos across every chat, or null until they arrive. */
    val recent: StateFlow<List<MediaItem>?> = _recent.asStateFlow()

    internal val folderFeed = HomeFolderFeed(
        scope = viewModelScope,
        clock = clock,
        window = { source.folderWindow() },
        page = { chatId -> source.chatMediaFrom(chatId, MediaCursors()) },
        held = { chatId -> reads[chatId]?.let { lane -> _loaded.value[chatId]?.let { it to lane } } },
        keep = { withinLimits(it) },
    )

    /** The members each added folder's row may show, as the rows were last built from them. */
    internal var folderChats: Map<Int, List<Long>> = emptyMap()
        set(value) {
            if (field == value) return
            val changed = value.filter { (id, members) -> field[id] != members && id in folderAsked }.keys
            field = value
            changed.forEach { requestFolder(it, fresh = true) }
        }

    /** Folder rows that came on screen: read, and read again by a refresh or a change of members. */
    private val folderAsked = HashSet<Int>()
    private val folderDwell = HashMap<Int, Job>()

    /** A folder's row came on screen: read once it has stayed [ROW_DWELL_MS], as a chat's row is. */
    fun folderShown(folderId: Int) {
        if (folderDwell[folderId]?.isActive == true) return
        folderDwell[folderId] = viewModelScope.launch {
            delay(ROW_DWELL_MS)
            folderDwell.remove(folderId)
            folderAsked += folderId
            requestFolder(folderId)
        }
    }

    fun folderGone(folderId: Int) {
        folderDwell.remove(folderId)?.cancel()
    }

    private fun requestFolder(folderId: Int, fresh: Boolean = false) = fetches.ask("$FOLDER_KEY$folderId", fresh = fresh) {
        val members = folderChats[folderId]
        // During a flood wait nothing is asked: the row keeps what it has until the next refresh.
        if (members.isNullOrEmpty() || Td.floodWaitRemainingSeconds() > 0) return@ask HomeFetches.Outcome.Done
        try {
            folderFeed.read(folderId, members)
            HomeFetches.Outcome.Done
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Td.noteFailure(failure.message)
            HomeFetches.Outcome.of(failure)
        }
    }

    private val _art = MutableStateFlow<Map<String, MediaItem>>(emptyMap())

    /** Continue watching and Watch later videos as Telegram describes them, by progress key, for their pictures. */
    val art: StateFlow<Map<String, MediaItem>> = _art.asStateFlow()

    /**
     * The See all pages opened, by row key, kept while Home lives so going back and in again keeps
     * their pages. One pushed out stops reading: left mid read, it kept asking Telegram for pages
     * no page shows.
     */
    private val feeds = com.tmplayer.platform.LruMap<String, RowFeed>(FEEDS_KEPT) { it.close() }

    /** The starred chats held open in TDLib for their new posts, as their rows were fetched. */
    private val following = LinkedHashMap<Long, AutoCloseable>()

    /** The shows in progress, and every video the viewer has watched or started, by progress key. */
    private class Tracked(
        val shows: List<ShowReached>,
        val touched: Set<String>,
        /** What [UpNext.cards] reads: the records the shows came from, and the up next cards the viewer removed. */
        val resume: List<ResumeRecord> = emptyList(),
        val watched: Collection<WatchedRecord> = emptyList(),
        val dismissed: Map<String, Long> = emptyMap(),
        /** The shows of [shows] whose chats are searched ([NewEpisodes.toAsk]). */
        val asked: List<ShowReached> = emptyList(),
    )

    /** Everything the New episodes row is drawn from, gathered for one pass of [NewEpisodes.collect]. */
    private class NewInputs(
        val tracked: Tracked,
        val found: Map<String, List<MediaItem>>,
        val loaded: Map<Long, List<MediaItem>>,
        val recent: List<MediaItem>?,
    ) {
        fun newEpisodes(pools: Map<String, List<MediaItem>> = pools()): List<NewEpisode> = NewEpisodes.collect(tracked.shows.take(NewEpisodes.SHOW_LIMIT), pools) { SettingsStore.progressKey(it.chatId, it.messageId) in tracked.touched }

        /** Each show's videos by [ShowReached.key]: its search, and the rows of its chat. */
        fun pools(): Map<String, List<MediaItem>> {
            return tracked.shows.associate { show ->
                val searched = found[show.key].orEmpty()
                // A search kept to a forum topic says which topic the show is in; the rows' videos
                // join only from that topic, or from a chat without topics when nothing says.
                val topic = searched.firstOrNull { it.topicId != 0 }?.topicId ?: 0
                val alongside = (loaded[show.chatId].orEmpty() + recent.orEmpty().filter { it.chatId == show.chatId })
                    .filter { it.topicId == topic }
                show.key to searched + alongside
            }
        }
    }

    private val tracked = MutableStateFlow(Tracked(emptyList(), emptySet()))

    /** What each show's search found, by [ShowReached.key], within the size limits. */
    private val found = MutableStateFlow<Map<String, List<MediaItem>>>(emptyMap())

    private val _newEpisodes = MutableStateFlow<List<NewEpisode>>(emptyList())

    private val _upNext = MutableStateFlow<List<ResumeRecord>>(emptyList())

    /**
     * Continue watching's up next cards: the episode after the one finished, for each show with no
     * resume record ([UpNext.cards]). Merged with the real records when Home's rows are built.
     */
    val upNext: StateFlow<List<ResumeRecord>> = _upNext.asStateFlow()

    /** The New episodes row's tiles, empty until a show in progress turns one up. */
    val newEpisodes: StateFlow<List<NewEpisode>> = _newEpisodes.asStateFlow()

    /** The Unwatched row's videos as last read, and what they were read for ([rememberUnwatched]). */
    internal val unwatched = MutableStateFlow<List<MediaItem>>(emptyList())
    internal var unwatchedKey: List<Any?>? = null

    private var showsJob: Job? = null

    /** The chats whose grid Home has prefetched this run, at most [PREFETCH_CHATS] of them. */
    private val prefetched = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
    @Volatile private var recentFailed = false

    private val _live = MutableStateFlow(false)

    /**
     * True once Telegram has answered for a row of this run: until then what Home shows is the last
     * run's rows from the disk ([HomeCache]), and a thin line says it is being brought up to date.
     */
    val live: StateFlow<Boolean> = _live.asStateFlow()

    private val _refreshing = MutableStateFlow(false)

    /** True while a refresh in place is fetching: the refresh control turns, the tiles stay up. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _status = MutableStateFlow<WorkStatus>(WorkStatus.Idle)

    /**
     * What Home's rows are doing, for the status line (WP-93): Syncing while a refresh fetches
     * (for [SYNC_BOX_MS] at most: a row still retrying after that is no longer called updating),
     * Partial when some rows could not be read after their retries ("2 chats could not be read for
     * now", Try again with [retryFailedRows]), Failed when every row Home asked for failed, with the
     * time the tiles on screen are from. Idle otherwise. "Up to date" is the asked refresh's to say.
     */
    val status: StateFlow<WorkStatus> = _status.asStateFlow()

    /** True once a refresh has said Syncing for [SYNC_BOX_MS]: it goes on quietly. */
    private val syncBoxed = MutableStateFlow(false)
    private var syncBox: Job? = null

    /** When the rows on screen were last fresh from Telegram, on the wall clock (or the cache's own time); 0 for never. */
    @Volatile private var freshWallAt = 0L

    /** When the rows were last brought up to date from Telegram, in elapsed real time; 0 for never. */
    @Volatile private var refreshedAt = 0L

    /**
     * Chats with new or changed videos not yet acted on; touched on the main thread only.
     * Declared ahead of `init`, whose collector fills it.
     */
    private val changedWhileBusy = HashSet<Long>()
    private var changedFlush: Job? = null

    @Volatile private var firstFresh = false

    private val upNextMemo = UpNext.Memo()

    /** The episodes already looked for this visit, by show and the episode before. */
    private val lookedFor = java.util.Collections.synchronizedSet(HashSet<String>())
    private val lookLock = kotlinx.coroutines.sync.Mutex()

    /**
     * The next episode of a show that the newest few did not hold, looked for as the player does:
     * one show at a time, at most [LOOK_PAGES] pages each, once a visit. What it finds joins the
     * show's videos, which draws the card.
     */
    private fun lookFor(shows: List<ShowReached>) {
        for (show in shows) {
            if (!lookedFor.add("${show.key}|${show.item.id}")) continue
            viewModelScope.launch {
                lookLock.withLock {
                    var pages = 0
                    val next = runCatchingCancellable {
                        EpisodeNeighbours.lookUp(show.item, show.searchFor) { query, cursors ->
                            if (pages++ >= LOOK_PAGES) null else runCatchingCancellable { source.showPage(show.chatId, show.item.messageId, query, cursors) }.getOrNull()
                        }.next
                    }.getOrNull() ?: return@withLock
                    found.update { it + (show.key to (it[show.key].orEmpty() + next)) }
                }
            }
        }
    }

    @OptIn(FlowPreview::class)
    private fun followNewEpisodes() {
        viewModelScope.launch {
            // The first answer and a dismissal go through at once; only the churn after is debounced.
            var first = true
            var lastDismissed: Map<String, Long>? = null
            combine(tracked, found, _loaded, _recent) { tracked, found, loaded, recent ->
                NewInputs(tracked, found, loaded, recent)
            }.debounce { inputs ->
                val dismissals = inputs.tracked.dismissed
                val now = first || (lastDismissed != null && dismissals != lastDismissed)
                first = false
                lastDismissed = dismissals
                if (now) 0L else UP_NEXT_DEBOUNCE_MS
            }.collectLatest { inputs ->
                if (inputs.tracked.shows.isEmpty()) {
                    _newEpisodes.value = emptyList()
                    _upNext.value = emptyList()
                    UpNext.shown = emptySet()
                    return@collectLatest
                }
                val (fresh, next) = withContext(work) {
                    // The pools are built once for both passes; each show checks for a cancel, so a
                    // newer answer stops this one between shows instead of queueing behind it.
                    val pools = inputs.pools()
                    val stop = currentCoroutineContext()
                    val missing = ArrayList<ShowReached>()
                    val cards = UpNext.cards(
                        inputs.tracked.shows, pools, inputs.tracked.resume, inputs.tracked.watched, inputs.tracked.dismissed,
                        upNextMemo, System.currentTimeMillis(), { missing += it },
                    ) { stop.ensureActive() }
                    // Only for the shows searched today: a look costs pages of its chat.
                    val asked = inputs.tracked.asked.mapTo(HashSet()) { it.key }
                    lookFor(missing.filter { it.key in asked })
                    inputs.newEpisodes(pools) to cards
                }
                _newEpisodes.value = fresh
                _upNext.value = next
                UpNext.shown = next.mapTo(HashSet()) { SettingsStore.progressKey(it.chatId, it.messageId) }
            }
        }
    }

    init {
        // Home as it was last time, drawn on the first frame (no placeholder strips), then
        // brought up to date in place once Telegram answers: see [restore].
        if (cached) restore()
        // A show's new episodes are worked out again whenever anything they are drawn from moves:
        // a search landing, a starred chat's row or the recent row arriving or refreshing (which
        // is how a post in a starred chat shows up here without a search of its own), or the
        // viewer watching something. Off the main thread, and only the latest answer counts.
        followNewEpisodes()
        // The line to Telegram back: the rows it cost are fetched again.
        viewModelScope.launch {
            connected.collect { connected ->
                if (!connected) return@collect
                // A conflated state: waiting here drops nothing that matters.
                untilIdle()
                retryFailed()
            }
        }
        // A post in a starred chat refreshes its row, and the recent row that draws from those
        // chats, in place: the old tiles stay up until the new ones arrive.
        viewModelScope.launch {
            source.changedChats().collect { chats ->
                // Gathered while a video plays and acted on once it stops, never suspending the
                // flow of Telegram's updates here (see [busy]).
                changedWhileBusy += chats
                if (changedFlush?.isActive == true) return@collect
                changedFlush = viewModelScope.launch {
                    untilIdle()
                    val batch = changedWhileBusy.toSet()
                    changedWhileBusy.clear()
                    chatsChanged(batch)
                }
            }
        }
        // The refresh control turns until every fetch a refresh asked for is back.
        viewModelScope.launch {
            fetches.busy.collect { busy -> if (!busy) _refreshing.value = false }
        }
        viewModelScope.launch {
            fetches.failed.collect(::giveUp)
        }
        // The status line's state, from the flows above; nothing runs while they stand still.
        viewModelScope.launch {
            combine(_refreshing, fetches.failed, syncBoxed) { refreshing, failed, boxed ->
                if (!refreshing) {
                    syncBox?.cancel()
                    syncBox = null
                }
                statusOf(
                    syncing = refreshing && !boxed,
                    failed = failed,
                    asked = fetches.count(CHAT_KEY) + fetches.count(RECENT_KEY),
                    keptAt = freshWallAt,
                )
            }.collect { _status.value = it }
        }
    }

    /**
     * A row or Recently added that failed for good ([HomeFetches.failed], after its retries) with
     * nothing to show: an empty stand-in, so Home stops waiting for it. Not at its first failure:
     * a fetch still being retried is Telegram being slow (a chat TDLib has not listed yet answers
     * "not found" for the first seconds), and an empty answer then put "Nothing to show from your
     * chosen chats" over an account full of videos until the retry came back (Mi TV, 2026-12-07).
     */
    private fun giveUp(failed: Set<String>) {
        val chats = failed.mapNotNull { key -> if (key.startsWith(CHAT_KEY)) key.removePrefix(CHAT_KEY).toLongOrNull() else null }
        if (chats.any { it !in _loaded.value }) _loaded.update { now -> now + chats.filter { it !in now }.associateWith { emptyList() } }
        if (RECENT_KEY in failed && _recent.value == null) _recent.value = emptyList()
        failed.forEach { key -> if (key.startsWith(FOLDER_KEY)) key.removePrefix(FOLDER_KEY).toIntOrNull()?.let(folderFeed::giveUp) }
    }

    /** Returns once no video is playing ([busy]) and Home is on screen ([shown]), checking every [BUSY_RECHECK_MS]. */
    internal suspend fun untilIdle() {
        while (busy() || !shown) kotlinx.coroutines.delay(BUSY_RECHECK_MS)
    }

    /**
     * Asks again for the rows of [chats], which had new or changed videos, and the shows in them:
     * each row at most once a [LIVE_GAP_MS], however busy the chat, and Recently added with them.
     * A channel posting every minute used to search itself and the whole account every few
     * seconds for as long as Home was open, which kept Telegram's flood waits going.
     */
    private fun chatsChanged(chats: Set<Long>) {
        // A post in the chat of a show in progress asks for that show again, past its cache.
        tracked.value.asked.filter { it.chatId in chats }.forEach { show ->
            showCache.remove(show.key)
            requestShow(show, fresh = true)
        }
        val rows = chats.filter { it in _loaded.value && (!filled || it in order) }
        if (rows.isEmpty()) return
        rows.forEach { chatId -> fetchRow(chatId, fresh = true, minGapMs = LIVE_GAP_MS) }
        if (_recent.value != null) fetchRecent(fresh = true, minGapMs = LIVE_GAP_MS)
    }

    /**
     * Fills the rows from [HomeCache], and asks Telegram for each of them again, in place: what
     * was drawn stays up until its fresh copy lands, so nothing blinks, moves or loses focus.
     * The cache is written back a moment after the rows settle ([persist]).
     */
    private fun restore() {
        // The profile this Home is built for (HX88): rows gathered after a switch are not written as its.
        val owner = com.tmplayer.data.Accounts.stamp
        val snapshot = HomeCache.load()
        if (snapshot != null && !snapshot.isEmpty) {
            _loaded.value = snapshot.loaded
            _recent.value = snapshot.recent
            _partial.value = snapshot.partial
            _art.value = snapshot.art
            _own.value = snapshot.chats
            _savedHero.value = snapshot.heroKeys
            _savedLayout.value = snapshot.layout
            _savedLandscape.value = snapshot.cardsLandscape
            freshWallAt = snapshot.savedAt
            snapshot.art.values.forEach(RecordItems::keep)
            restored = true
            if (snapshot.rows.isNotEmpty()) {
                // Built under the last run's kids lock and added chats: drawn only once both are read
                // in this one and the rows are filtered by them, so a cold start fails closed.
                if (com.tmplayer.data.ChatGate.readNow() && com.tmplayer.data.AddedChats.readNow()) {
                    seedCachedRows(snapshot.rows)
                } else {
                    viewModelScope.launch {
                        com.tmplayer.data.ChatGate.untilRead()
                        // Another profile opened meanwhile: these rows are not its own (HX88).
                        if (owner == com.tmplayer.data.Accounts.stamp && lastRows.isEmpty()) seedCachedRows(snapshot.rows)
                    }
                }
            }
            com.tmplayer.data.PerfLog.mark(
                "home rows from cache (${snapshot.loaded.size} chats, ${lastRows.size} built rows)",
                com.tmplayer.data.PerfLog.processStart,
            )
            // Written moments ago (the desktop builds Home again on every visit): good as it is.
            // Otherwise each row is asked again as Home asks for it ([fill]), within its budget.
            val age = System.currentTimeMillis() - snapshot.savedAt
            if (com.tmplayer.data.HomeCacheRules.isFresh(snapshot.savedAt, System.currentTimeMillis(), STALE_MS)) {
                refreshedAt = clock() - age
                // Good as it is: no "updating" line over it.
                _live.value = true
                snapshot.loaded.keys.forEach { fetches.answered("chat:$it") }
                if (snapshot.recent != null) fetches.answered("recent")
            }
            // The viewer's size limits as they are now, once Settings has been read: a limit changed
            // since the rows were written (Hide small clips) holds for the cached rows too, and a
            // fresh row that has landed meanwhile is already within it (UX2).
            viewModelScope.launch {
                val (min, max) = runCatching { sizeLimits() }.getOrDefault(SizeFilter.DEFAULT_MIN to SizeFilter.DEFAULT_MAX)
                val floor = SizeFilter.homeMin(min)
                currentMinBytes = floor
                currentMaxBytes = max
                sizeLimitsRead = true
                val keep = { item: MediaItem -> SizeFilter.passes(item, floor, max) }
                _loaded.update { com.tmplayer.data.HomeCacheRules.within(it, keep) }
                _recent.update { com.tmplayer.data.HomeCacheRules.within(it, keep) }
                if (!firstFresh && lastRows.isNotEmpty()) {
                    val allowedNow = com.tmplayer.data.ChatGate.allowed.value
                    val addedNow = if (com.tmplayer.data.AddedChats.loaded.value) com.tmplayer.data.AddedChats.ids.value else null
                    val filtered = HomeLiveMerge.filterCachedRows(
                        rows = lastRows,
                        allowedChats = allowedNow,
                        addedChats = addedNow,
                        minBytes = floor,
                        maxBytes = max,
                    )
                    if (filtered !== lastRows) noteBuiltRows(filtered)
                }
            }
        }
        viewModelScope.launch {
            combine(
                combine(_loaded, _recent, _partial) { l, r, p -> Triple(l, r, p) },
                _art,
                _own,
                _builtRows,
                combine(_savedHero, _savedLayout, _savedLandscape) { h, l, c -> Triple(h, l, c) },
            ) { (loaded, recent, partial), art, own, builtRows, (hero, layout, landscape) ->
                HomeCache.Snapshot(
                    loaded = loaded,
                    recent = recent,
                    partial = partial,
                    art = art,
                    savedAt = System.currentTimeMillis(),
                    chats = own,
                    stamp = owner,
                    rows = builtRows,
                    heroKeys = hero,
                    layout = layout,
                    cardsLandscape = landscape,
                )
            }.collectLatest { snapshot ->
                // Settled, not mid-refresh: a row at a time arriving should not write ten times.
                kotlinx.coroutines.delay(if (com.tmplayer.ui.theme.Motion.television) PERSIST_AFTER_TV_MS else PERSIST_AFTER_MS)
                if (snapshot.isEmpty) return@collectLatest
                withContext(disk) { HomeCache.save(snapshot) }
            }
        }
    }

    /**
     * Home's chats as picked, in their order ([HomeRows.homeChats]): the first [EAGER_CHATS] are
     * asked for now, the rest when their rows come on screen ([request]). Rows of chats no longer
     * on Home are dropped, so what Home holds, and writes to the disk, stays within its chats.
     */
    fun fill(chats: List<ChatSummary>, whole: Boolean = true) {
        val ids = chats.map { it.id }
        filled = true
        if (ids != order) {
            order = ids
            val keep = ids.toHashSet()
            val gone = if (whole) _loaded.value.keys.filterNot { it in keep } else emptyList()
            if (gone.isNotEmpty()) {
                gone.forEach { fetches.forget("chat:$it"); reads.remove(it); stale -= it }
                _loaded.update { it - gone.toSet() }
                _partial.update { it - gone.toSet() }
            }
            // Kept for while the chat list is not there: the next start draws these rows at once.
            if (whole && chats.isNotEmpty() && chats != _own.value) _own.value = chats
        }
        ids.take(EAGER_CHATS).forEach(::request)
        openExtrasIfRowsIn()
    }

    /**
     * Reads [ids] one by one from what TDLib already knows, for Home's rows while the chat list is
     * still on its way ([ownChats]): at most [OWN_CHATS] chats a run, each asked once.
     */
    fun learnChats(ids: Collection<Long>) {
        val known = _own.value.mapTo(HashSet()) { it.id }
        val room = OWN_CHATS - chatsAsked.size
        if (room <= 0) return
        val wanted = ids.filter { it !in known && it !in chatsAsked }.distinct().take(room)
        if (wanted.isEmpty()) return
        chatsAsked += wanted
        viewModelScope.launch {
            val found = runCatchingCancellable { source.chatSummaries(wanted) }.getOrElse { failure ->
                if (failure is CancellationException) throw failure
                wanted.forEach { chatsAsked -= it }
                emptyList()
            }
            if (found.isEmpty()) return@launch
            _own.update { now -> (now + found.filter { f -> now.none { it.id == f.id } }) }
        }
    }

    private val _folderOwn = MutableStateFlow<List<ChatSummary>>(emptyList())

    /** Members of the added folders that the chat list has not brought, read by [learnFolderMembers]. */
    internal val folderOwn: StateFlow<List<ChatSummary>> = _folderOwn.asStateFlow()

    private var folderWanted: List<Long> = emptyList()
    private val folderLearned = HashSet<Long>()
    private var folderLearn: Job? = null

    /**
     * Reads [ids], the folder members Home has no chat for, so their rows can show them: all of them, but
     * not at the start and [FOLDER_LEARN_STEP] at a time, while Home is on screen and nothing plays.
     */
    internal fun learnFolderMembers(ids: List<Long>) {
        folderWanted = ids
        if (folderLearn?.isActive == true || ids.all { it in folderLearned }) return
        folderLearn = viewModelScope.launch {
            delay(FOLDER_LEARN_AFTER_MS)
            while (true) {
                untilIdle()
                val wait = Td.floodWaitRemainingSeconds()
                if (wait > 0) {
                    delay(wait * 1_000L)
                    continue
                }
                val batch = folderWanted.asSequence().filterNot { it in folderLearned }.take(FOLDER_LEARN_STEP).toList()
                if (batch.isEmpty()) return@launch
                folderLearned += batch
                val found = runCatchingCancellable { source.chatSummaries(batch) }.getOrElse {
                    // Asked again when the list next changes.
                    folderLearned -= batch.toSet()
                    return@launch
                }
                _folderOwn.update { now -> now + found.filter { f -> f.id in batch && now.none { it.id == f.id } } }
                delay(FOLDER_LEARN_STEP_MS)
            }
        }
    }

    /**
     * Asks Telegram for Home's rows again, keeping the tiles up meanwhile: the pull to refresh,
     * the television's Refresh, coming back to the app, and [AUTO_REFRESH_MS] while Home is open.
     * The first [REFRESH_CHATS] rows are asked now; the rest are marked and asked when they next
     * come on screen ([request]), so a Home of two hundred starred chats does not search two
     * hundred chats every few minutes. Rows answer one by one and replace their own tiles only,
     * keyed as before, so the list does not jump and the remote stays on its tile.
     */
    fun refreshInPlace(background: Boolean = false, asked: Boolean = !background) {
        refreshedAt = clock()
        // Asked for: a carousel held off as "nothing to feature" may come now ([noHeroHeld]).
        if (asked) _savedHero.value = null
        if (!background) {
            manualRefreshToken++
            heroSettledAtMs = -1L
        }
        // Before Home's chats are known, the rows drawn from the cache; after, only Home's chats.
        val chats = if (filled) order else _loaded.value.keys.toList()
        stale += chats
        startSyncing()
        chats.take(REFRESH_CHATS).forEach { chatId ->
            stale -= chatId
            // The timed refresh leaves the chats Home follows: their posts ask for their rows
            // as they come ([chatsChanged]), so searching them on a timer as well is double work.
            if (background && chatId in following) return@forEach
            fetchRow(chatId, fresh = true)
        }
        fetchRecent(fresh = true)
        folderFeed.refresh()
        folderAsked.forEach { requestFolder(it, fresh = true) }
        fetches.retryFailed()
        if (!fetches.busy.value) _refreshing.value = false
    }

    /** [refreshInPlace] as the line to Telegram comes back: nobody asked, so a carousel held off stays off. */
    fun refreshOnReconnect() = refreshInPlace(asked = false)

    /**
     * [refreshInPlace] for a press of F5 or Refresh, unless Telegram has told us to wait: asking again
     * during a flood wait extends it, so nothing is asked and the seconds left are returned, for the
     * screen to say so (the chat list's [BrowseViewModel.refreshUnlessRateLimited], LS-19). The status
     * line says it too, with its countdown. 0 when the refresh started.
     */
    fun refreshInPlaceUnlessRateLimited(): Int {
        val waiting = Td.floodWaitRemainingSeconds()
        if (waiting > 0) {
            WorkStatus.rateLimited(waiting, System.currentTimeMillis())?.let { _status.value = it }
            return waiting
        }
        refreshInPlace()
        return 0
    }

    /** [refreshInPlace] when the rows are older than [STALE_MS]: for the app coming back to the front. */
    fun refreshIfStale() {
        val at = refreshedAt
        if (at == 0L || clock() - at > STALE_MS) refreshInPlace(asked = false)
    }

    /** Asks again for every row whose fetches failed, past their retries. */
    fun retryFailed() {
        fetches.retryFailed()
    }

    /**
     * Try again on the status line's "2 chats could not be read for now" (WP-93): the rows that
     * failed are asked again, and the line says Updating meanwhile rather than going blank.
     */
    fun retryFailedRows() {
        if (fetches.retryFailed().isEmpty()) return
        startSyncing()
        if (!fetches.busy.value) _refreshing.value = false
    }

    /** [refreshing] on, and the time box that ends its Syncing started afresh. */
    private fun startSyncing() {
        syncBox?.cancel()
        syncBoxed.value = false
        _refreshing.value = true
        syncBox = viewModelScope.launch {
            delay(SYNC_BOX_MS)
            syncBoxed.value = true
        }
    }

    override fun onCleared() {
        following.values.forEach { val _ = runCatching { it.close() } }
        following.clear()
    }

    /** Follows [chatId]'s new posts while Home is open, for as many rows as [FOLLOW_MAX] allows. */
    private fun follow(chatId: Long) {
        // Fewer on a television, whose weak cores read every post of every open chat as it comes.
        val most = if (com.tmplayer.ui.theme.Motion.television) FOLLOW_MAX_TV else FOLLOW_MAX
        if (chatId in following || following.size >= most) return
        viewModelScope.launch {
            val handle = runCatching { source.follow(chatId) }.getOrNull() ?: return@launch
            if (chatId in following || following.size >= most) handle.close() else following[chatId] = handle
        }
    }

    /**
     * A starred chat's row came on screen, or Home asked for it ([fill]): fetched once, and again
     * when a refresh passed it by ([stale]).
     */
    fun request(chatId: Long) {
        val fresh = stale.remove(chatId)
        fetchRow(chatId, fresh)
    }

    /** Rows that came on screen and are waiting out [ROW_DWELL_MS] before they are asked for. */
    private val dwelling = HashMap<Long, Job>()

    /**
     * A starred chat's row came on screen while scrolling (HX54). It is asked for once it has stayed
     * [ROW_DWELL_MS], not at once: a hard scroll flies past dozens of rows, and each asked at the
     * moment it appeared was three searches on Telegram's flood bucket, so a screenful of
     * unanswered rows queued behind chats nobody was looking at and "Telegram is slow to answer"
     * came up below the carousel. A row that leaves first is never asked ([rowGone]).
     */
    fun rowShown(chatId: Long) {
        if (dwelling[chatId]?.isActive == true) return
        dwelling[chatId] = viewModelScope.launch {
            delay(ROW_DWELL_MS)
            dwelling.remove(chatId)
            request(chatId)
        }
    }

    /**
     * The row left the screen: its wait is dropped, and a fetch still queued (not running, not
     * answered) is taken back, so the budget goes to the rows in view. Chats Home asks for up front
     * ([EAGER_CHATS], which feed the carousel) are kept.
     */
    fun rowGone(chatId: Long) {
        dwelling.remove(chatId)?.cancel()
        if (order.take(EAGER_CHATS).contains(chatId)) return
        fetches.withdraw("chat:$chatId")
    }

    private fun fetchRow(chatId: Long, fresh: Boolean, minGapMs: Long = 0) {
        fetches.ask("chat:$chatId", fresh = fresh, minGapMs = minGapMs, before = if (fresh) ::untilIdle else null) {
            fetchChat(chatId)
        }
    }

    /**
     * Whether the extras each landed row used to start at once (following the chat's new posts,
     * prefetching its grid) may run. Held until Home's first rows ([EAGER_CHATS]) have answered,
     * or [EXTRAS_WAIT_MS] after the first read began (SP1, 2026-12-08): they share Telegram's
     * search flood bucket and a TV stick's cores with the rows still on their way, and the web,
     * which reads only rows, drew its rows sooner. Once open, it stays open for this Home.
     */
    private var extrasOpen = false
    private var extrasWait: Job? = null

    /** Chats whose row read answered this run, for [openExtrasIfRowsIn]. */
    private val answeredRun = HashSet<Long>()

    /** The chats waiting to be followed and to have their grid prefetched, in the order their rows came. */
    private val heldFollows = LinkedHashSet<Long>()
    private val heldPrefetches = LinkedHashSet<Long>()

    /** When this Home's first row read began, on [clock], and [HomeReads.pagesRead] then: for the tm-perf line. */
    private var firstReadAt = -1L
    private var pagesAtFirstRead = 0

    /** Follows [chatId] now, or once [extrasOpen]. */
    private fun followWhenRowsIn(chatId: Long) {
        if (extrasOpen) follow(chatId) else heldFollows += chatId
    }

    /** Prefetches [chatId]'s grid now, or once [extrasOpen]. */
    private fun prefetchWhenRowsIn(chatId: Long) {
        if (extrasOpen) prefetch(chatId) else heldPrefetches += chatId
    }

    /**
     * A chat shown on Home is one likely opened next: the first few have their grid's first page
     * fetched behind, at low priority, so opening one draws it at once. Not while Home is stalled,
     * when Telegram is slow enough already.
     */
    private fun prefetch(chatId: Long) {
        if (stalled.value) return
        if (prefetched.size < (if (com.tmplayer.ui.theme.Motion.television) PREFETCH_CHATS_TV else PREFETCH_CHATS) && prefetched.add(chatId)) {
            com.tmplayer.data.PageQueries.prefetchChat(chatId)
        }
    }

    /** Starts the [EXTRAS_WAIT_MS] clock at this Home's first row read. */
    private fun noteReadStarted() {
        if (firstReadAt >= 0) return
        firstReadAt = clock()
        pagesAtFirstRead = HomeReads.pagesRead
        if (extrasOpen) return
        extrasWait = viewModelScope.launch {
            delay(EXTRAS_WAIT_MS)
            openExtras(waited = true)
        }
    }

    /** Opens the extras once each of Home's first rows has answered, this run or from a fresh cache. */
    private fun openExtrasIfRowsIn() {
        if (extrasOpen || !filled) return
        val eager = order.take(EAGER_CHATS)
        if (eager.isEmpty()) return
        if (eager.all { it in answeredRun || fetches.settled("chat:$it") }) openExtras(waited = false)
    }

    private fun openExtras(waited: Boolean) {
        if (extrasOpen) return
        extrasOpen = true
        extrasWait?.cancel()
        extrasWait = null
        val eager = order.take(EAGER_CHATS)
        // For a device pass (`adb logcat -s tm-perf`): when Home's first rows were all in, and what that took.
        com.tmplayer.data.PerfLog.note(
            "home eager rows ${if (waited) "not all in after ${EXTRAS_WAIT_MS / 1_000} s" else "all in"} " +
                "(${eager.count { it in answeredRun }} of ${eager.size} read, ${if (firstReadAt >= 0) clock() - firstReadAt else 0} ms after the first read, " +
                "${HomeReads.pagesRead - pagesAtFirstRead} pages; then ${heldFollows.size} follows, ${heldPrefetches.size} prefetches)",
        )
        heldFollows.toList().also { heldFollows.clear() }.forEach(::follow)
        heldPrefetches.toList().also { heldPrefetches.clear() }.forEach(::prefetch)
    }

    private suspend fun fetchChat(chatId: Long): HomeFetches.Outcome {
        noteReadStarted()
        followWhenRowsIn(chatId)
        val (items, lane) = try {
            kotlinx.coroutines.withTimeoutOrNull(ROW_TIMEOUT_MS) { source.chatMediaRead(chatId) }
                ?: throw java.io.IOException("Home row timed out")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Td.noteFailure(failure.message)
            // A failed refresh keeps the tiles it had. A row never answered stays unanswered while
            // it is asked again (HomeFetches); it shows as empty only once it failed for good ([giveUp]).
            return HomeFetches.Outcome.of(failure)
        }
        val within = withinLimits(items)
        val window = within.take(ROW_KEEP)
        // Where the read stopped, for a See all page to read on from: back at the oldest video kept
        // when a large read (HomeReads.CHAT_PAGE) brought more than the row keeps.
        val readTo = if (lane != null && window.size < within.size) HomeReads.windBack(lane, window) else lane
        val ended = readTo?.done == true
        if (readTo == null) reads.remove(chatId) else reads[chatId] = readTo
        val kept = carryReads(window.let { it + piecesBeyond(it) }, _loaded.value[chatId].orEmpty() + _recent.value.orEmpty())
        // More of the chat left unread: not what the size limits dropped, which holds nothing back.
        _partial.update { if (ended && window.size == within.size) it - chatId else it + chatId }
        // Unchanged rows are not written again, so nothing recomposes for an answer that is the same.
        _loaded.update { if (it[chatId] == kept) it else it + (chatId to kept) }
        // Adverts on the covers of this chat's row, found off the main thread for the tiles to read.
        kotlinx.coroutines.withContext(work) { runCatching { com.tmplayer.ui.components.PromoCoverBook.observe(kept) } }
        noteFresh()
        if (source === TdHomeSource && items.isNotEmpty() && chatId !in prefetched) prefetchWhenRowsIn(chatId)
        answeredRun += chatId
        openExtrasIfRowsIn()
        return HomeFetches.Outcome.Done
    }

    /**
     * [fresh] keeping what was read off the names of the videos Home already [held] (see
     * [MediaItem.carryReads]): a refreshed row, or Recently added, is not parsed again for one new post.
     */
    private fun carryReads(fresh: List<MediaItem>, held: List<MediaItem>): List<MediaItem> {
        if (held.isEmpty()) return fresh
        val byId = HashMap<String, MediaItem>(held.size * 2)
        held.forEach { byId.putIfAbsent(it.id, it) }
        return MediaItem.carryReads(fresh, byId::get)
    }

    private fun noteFresh() {
        freshWallAt = System.currentTimeMillis()
        if (firstFresh) return
        firstFresh = true
        _live.value = true
        com.tmplayer.data.PerfLog.mark("home first fresh row", com.tmplayer.data.PerfLog.processStart)
    }

    /** Fetches the newest videos across every chat, once, for "Recently added in starred chats" (see [HomeRows]). */
    fun requestRecent() = fetchRecent(fresh = false)

    /**
     * [recentSettled] as the viewer's choice of chats now says. Told once at the start (nothing is
     * read again for that: the first refresh asks the right way), and read again when a choice
     * made or cleared later changes it under a row already drawn.
     */
    fun setRecentSettled(settled: Boolean) {
        val before = recentSettled
        if (before == settled) return
        recentSettled = settled
        if (before != null && recentWanted && _recent.value != null) fetchRecent(fresh = true)
    }

    private fun fetchRecent(fresh: Boolean, minGapMs: Long = 0) {
        if (!recentWanted) return
        fetches.ask("recent", fresh = fresh, minGapMs = minGapMs, before = if (fresh) ::untilIdle else null) {
            recentFailed = false
            val items = try {
                kotlinx.coroutines.withTimeoutOrNull(ROW_TIMEOUT_MS) { if (recentSettled == true) source.recentMediaSettled() else source.recentMedia() }
                    ?: throw java.io.IOException("Recent row timed out")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Td.noteFailure(failure.message)
                recentFailed = true
                // Never answered: still unanswered while it is asked again ([giveUp]).
                return@ask HomeFetches.Outcome.of(failure)
            }
            val kept = carryReads(withinLimits(items).let { it + piecesBeyond(it) }, _recent.value.orEmpty() + _loaded.value.values.flatten())
            if (_recent.value != kept) _recent.value = kept
            noteFresh()
            HomeFetches.Outcome.Done
        }
    }

    /** Looks up a Continue watching tile's picture, once. A miss leaves the tile its neutral art. */
    fun requestArt(record: ResumeRecord) = requestArt(record.chatId, record.messageId)

    /** The same for a Watch later tile, whose record keeps no picture either. */
    fun requestArt(record: WatchLaterRecord) = requestArt(record.chatId, record.messageId)

    private fun requestArt(chatId: Long, messageId: Long) {
        val key = SettingsStore.progressKey(chatId, messageId)
        fetches.ask("art:$key") {
            val item = try {
                source.mediaItem(chatId, messageId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            } ?: return@ask HomeFetches.Outcome.Done
            RecordItems.keep(item)
            // The newest [ART_KEEP] pictures: Continue watching and Watch later show ten each.
            _art.update { now ->
                val next = now - key + (key to item)
                if (next.size <= ART_KEEP) next else next.entries.drop(next.size - ART_KEEP).associate { it.key to it.value }
            }
            HomeFetches.Outcome.Done
        }
    }

    /**
     * Works out which shows the viewer is part way through from [resume] and [watched], and asks
     * each one's chat what has arrived since (see [NewEpisodes]): at most [NewEpisodes.SHOW_LIMIT]
     * shows a pass ([NewEpisodes.toAsk]), one small search apiece, each answer kept for
     * [SHOW_TTL_MS] across visits to Home. The other shows use what is at hand.
     * Called again whenever the records change; a show already asked is not asked again.
     */
    fun followShows(resume: List<ResumeRecord>, watched: Collection<WatchedRecord>, upNextDismissed: Map<String, Long> = emptyMap()) {
        showsJob?.cancel()
        showsJob = viewModelScope.launch {
            val next = withContext(work) {
                val shows = NewEpisodes.inProgress(resume, watched, upNextShows())
                Tracked(shows, NewEpisodes.touchTimes(resume, watched).keys, resume, watched, upNextDismissed, NewEpisodes.toAsk(shows, today()))
            }
            val before = tracked.value
            tracked.value = next
            // A show past today's turn keeps the answer it had.
            val kept = next.shows.filterNot { it in next.asked }.mapNotNull { show -> showCache[show.key]?.let { show.key to withinLimits(it.second) } }
            if (kept.isNotEmpty()) found.update { kept.toMap() + it }
            // Only the up next cards the viewer removed changed (a dismissal): the same shows are not asked again.
            if (before.shows.map { it.key } == next.shows.map { it.key } && before.touched == next.touched) return@launch
            next.asked.forEach { requestShow(it) }
        }
    }

    private fun requestShow(show: ShowReached, fresh: Boolean = false) = fetches.ask("show:${show.key}", fresh = fresh, minGapMs = if (fresh) LIVE_GAP_MS else 0) {
        val now = System.currentTimeMillis()
        val items = showCache[show.key]?.takeIf { now - it.first < SHOW_TTL_MS }?.second
            ?: try {
                source.showMedia(show.chatId, show.item.messageId, show.searchFor)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                // Not cached: a show whose search failed is asked again after a pause, or on the next visit.
                return@ask HomeFetches.Outcome.of(failure)
            }.also {
                // Answers past their time are dropped as new ones come in: the map is for the
                // process, and the shows in progress change over a long session.
                showCache.entries.removeAll { (_, entry) -> now - entry.first >= SHOW_TTL_MS }
                showCache[show.key] = now to it
            }
        val kept = withinLimits(items)
        found.update { it + (show.key to kept) }
        HomeFetches.Outcome.Done
    }

    /**
     * Forgets everything fetched, the cached copy too, so every row on screen asks again: for a
     * sign out, when what Home held was another account's. A refresh the viewer asks for keeps
     * the tiles up: [refreshInPlace].
     */
    fun refresh() {
        fetches.clear()
        _loaded.value = emptyMap()
        _partial.value = emptySet()
        folderFeed.clear()
        folderChats = emptyMap()
        folderAsked.clear()
        _recent.value = null
        _art.value = emptyMap()
        _own.value = emptyList()
        chatsAsked.clear()
        folderLearn?.cancel()
        folderLearned.clear()
        folderWanted = emptyList()
        _folderOwn.value = emptyList()
        order = emptyList()
        filled = false
        stale.clear()
        reads.clear()
        feeds.values.forEach { it.close() }
        feeds.clear()
        _refreshing.value = false
        refreshedAt = 0L
        freshWallAt = 0L
        lastRows = emptyList()
        _builtRows.value = emptyList()
        unwatched.value = emptyList()
        unwatchedKey = null
        releases.value = null
        releasesPending = null
        releasesKey = null
        releasesReadState.value = false
        _savedHero.value = null
        _savedLayout.value = null
        _savedLandscape.value = null
        rowsSettled = false
        heroSettledAtMs = -1L
        heroInitialDwell = true
        if (cached) HomeCache.clear()
        // The shows are asked again past their cache. What they found stays up meanwhile, so the
        // New episodes row does not blink out and back.
        tracked.value.asked.forEach { show ->
            showCache.remove(show.key)
            requestShow(show)
        }
    }

    /**
     * Reads every tile's Cached badge off the disk again, without fetching anything.
     *
     * What arrives is kept for the life of the screen, badges included, and the watch cache holds
     * one video: playing another took the last one's copy away while its tile went on saying
     * Cached. Called when the screen comes back from the player and when the cache record changes.
     */
    fun refreshLocalAvailability() {
        availabilityJob?.cancel()
        availabilityJob = viewModelScope.launch {
            // By video, not by file id: a kept list's old number can be another video's now.
            val answers = HashMap<String, Boolean>()
            suspend fun recheckOne(item: MediaItem): MediaItem {
                val whole = answers.getOrPut(item.id) {
                    runCatchingCancellable { source.wholeOnDevice(item) }.getOrElse { failure ->
                        if (failure is CancellationException) throw failure
                        item.onDevice
                    }
                }
                return item.recheckedCache(whole)
            }
            suspend fun recheckAll(items: List<MediaItem>): List<MediaItem> {
                val updated = items.map { recheckOne(it) }
                return if (updated.indices.all { updated[it] === items[it] }) items else updated
            }

            val loadedBefore = _loaded.value
            val recentBefore = _recent.value
            val artBefore = _art.value
            // Off the main thread: every tile is a lookup of its file and a look at the disk, and
            // on a TV stick coming back from the player that burst held the remote up. The answers
            // are written back below, on the main thread, as before.
            val (loaded, recent, art) = withContext(disk) {
                Triple(
                    loadedBefore.mapValues { (_, items) -> recheckAll(items) },
                    recentBefore?.let { recheckAll(it) },
                    artBefore.mapValues { (_, item) -> recheckOne(item) },
                )
            }
            // Written only over what is still the list that was checked: a row fetched meanwhile
            // came after the change and is right as it stands.
            _loaded.update { now ->
                now.mapValues { (chatId, items) ->
                    if (items === loadedBefore[chatId]) (loaded[chatId] ?: items) else items
                }
            }
            _recent.update { now -> if (now != null && now === recentBefore) recent else now }
            _art.update { now ->
                now.mapValues { (key, item) -> if (item === artBefore[key]) (art[key] ?: item) else item }
            }
        }
    }

    private var availabilityJob: Job? = null

    /**
     * The videos behind [row]'s "See all" page, read on through its chats a page at a time past
     * what Home holds (see [RowFeed] and [FeedMerge]); null for a row that reads no chats. Kept
     * per row while Home lives, so leaving the page and opening it again finds it as it was.
     * Starts from what Home has: the page draws at once, with the row's own tiles first.
     */
    fun seeAll(row: HomeRow): RowFeed? {
        val chats = when (row) {
            is HomeRow.Recent -> row.chatIds
            is HomeRow.Chat -> listOf(row.chatId)
            is HomeRow.FolderVideos -> row.chatIds
            else -> return null
        }
        val key = row.key
        feeds[key]?.let { return it.also { feed -> feed.reshape(row) } }
        val held = _loaded.value.filterKeys { it in chats }
        val ids = chats.toHashSet()
        val seed = held.values.flatten() + _recent.value.orEmpty().filter { it.chatId in ids }
        val feed = RowFeed(
            scope = viewModelScope,
            lanes = FeedMerge.lanes(chats, reads, held),
            seed = seed,
            row = row,
            read = { chatId, cursors -> source.chatMediaFrom(chatId, cursors) },
            keep = { withinLimits(it) },
            work = work,
        )
        feeds[key] = feed
        return feed
    }

    /**
     * The pieces of a video cut into pieces that [items], a window of a chat's newest messages,
     * ends before reaching (a set of 18 whose first piece is older than the window): Home joins
     * pieces into one video ([SplitPieces.join]), and a set short of its first piece would play
     * as "Part 1 of 18 is not in this chat". Found by the video's title, at most
     * [PIECE_SETS] sets a read, and each set only once in [PIECES_TTL_MS] (a set really missing a
     * piece is not searched for on every refresh). Nothing found, or Telegram not answering,
     * leaves the window as it was.
     */
    private suspend fun piecesBeyond(items: List<MediaItem>): List<MediaItem> {
        val extra = try {
            SplitPieces.missingFrom(items, PIECE_SETS) { lead, known ->
                // The message too: versions cut to one name are each searched for.
                val key = "${lead.chatId}:${lead.splitPiece?.key}:${lead.messageId}"
                val now = System.currentTimeMillis()
                val earlier = pieceSearches[key]
                if (earlier != null && now - earlier.first < PIECES_TTL_MS) {
                    earlier.second
                } else {
                    var answered = false
                    SplitPieces.lookUp(lead, known = known, deep = false) { query, cursors ->
                        runCatchingCancellable { source.searchPage(lead.chatId, lead.topicId, query, cursors) }.getOrNull()?.also { answered = true }
                    }.orEmpty().also { found ->
                        // Only an answer from Telegram is remembered, never a missing connection.
                        if (answered) pieceSearches[key] = now to found
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            emptyList()
        }
        return if (extra.isEmpty()) extra else withinLimits(extra)
    }

    private suspend fun withinLimits(items: List<MediaItem>): List<MediaItem> {
        val (min, max) = runCatching { sizeLimits() }.getOrDefault(SizeFilter.DEFAULT_MIN to SizeFilter.DEFAULT_MAX)
        // Home follows the smallest video shown, as a chat's grid does (2026-12-06); 50 MB by default.
        val floor = SizeFilter.homeMin(min)
        currentMinBytes = floor
        currentMaxBytes = max
        sizeLimitsRead = true
        WholeSeries.floor = floor
        // A cut video is judged by its pieces together: its small last piece stays with it.
        return SizeFilter.keep(items, floor, max)
    }

    companion object {
        /** Rows fetched at once: enough to fill a screen quickly, few enough to stay polite to Telegram. */
        const val PARALLEL = 3

        /** The longest a refresh says Syncing (the 3.10 spec's time box); what still runs after it goes on quietly. */
        const val SYNC_BOX_MS = 60_000L

        private const val CHAT_KEY = "chat:"
        private const val RECENT_KEY = "recent"
        private const val FOLDER_KEY = "folder:"

        /**
         * Home's status from its parts, pure for the tests (WP-93). [failed] are the fetch keys
         * that failed for good, [asked] how many row keys (chats and Recently added) Home holds,
         * [keptAt] when the rows on screen were fresh (0 for never). Every row failing is Failed,
         * with the tiles kept from [keptAt]; some chats failing is Partial with their count; a
         * refresh running is Syncing.
         */
        fun statusOf(syncing: Boolean, failed: Set<String>, asked: Int, keptAt: Long): WorkStatus {
            val rows = failed.count { it.startsWith(CHAT_KEY) || it == RECENT_KEY }
            val chats = failed.count { it.startsWith(CHAT_KEY) }
            return when {
                rows > 0 && rows >= asked -> WorkStatus.Failed(com.tmplayer.i18n.L.stateFailed, keptAt = keptAt.takeIf { it > 0 })
                chats > 0 -> WorkStatus.Partial(
                    okCount = (asked - rows).coerceAtLeast(0),
                    failedCount = chats,
                    what = com.tmplayer.i18n.L.homeRowsFailed(count = chats),
                )
                syncing -> WorkStatus.Syncing()
                else -> WorkStatus.Idle
            }
        }

        /**
         * Home's chats asked for as soon as they are picked ([fill]): a screen and a half of rows.
         * The rest wait until their rows come on screen, however many chats are starred (HX8).
         */
        const val EAGER_CHATS = 8

        /** How long a row stays on screen before it is asked for: a row scrolled past in a flick is not (HX54). */
        const val ROW_DWELL_MS = 250L

        /** Rows a refresh asks again at once, from the top; the others when they next come on screen. */
        const val REFRESH_CHATS = 8

        /** The least time between two fetches of one row set off by posts in its chat. */
        const val LIVE_GAP_MS = 120_000L

        /** Sets of pieces looked for per read of a chat or of Recently added ([piecesBeyond]). */
        const val PIECE_SETS = 3

        /** How long a search for the rest of a set of pieces is remembered. */
        const val PIECES_TTL_MS = 10 * 60 * 1000L

        /**
         * The longest a landed row's extras (following its chat, prefetching its grid) wait for
         * Home's first rows, from the first read: a row stuck on a slow chat holds nothing back for
         * long.
         */
        const val EXTRAS_WAIT_MS = 10_000L

        /** Videos kept per row: a row shows ten, and See all reads on from Telegram. */
        const val ROW_KEEP = 60

        /** Continue watching and Watch later pictures kept. */
        const val ART_KEEP = 64

        /** Chats Home reads by itself while the chat list is not there ([learnChats]). */
        const val OWN_CHATS = 64

        /** [learnFolderMembers]: how long after it is first asked, how many chats a step, and the pause between. */
        const val FOLDER_LEARN_AFTER_MS = 10_000L
        const val FOLDER_LEARN_STEP = 16
        const val FOLDER_LEARN_STEP_MS = 2_000L

        /** See all pages whose read is kept at once: going back and in again finds the same pages. */
        const val FEEDS_KEPT = 4

        /** How many of Home's chats have their grid prefetched in a run: the first rows, not all of them. */
        const val PREFETCH_CHATS = 6

        /** The same on a television, where each prefetch competes with the posters on screen. */
        const val PREFETCH_CHATS_TV = 2

        /** How long the inputs stay still before Home's rows are built again ([rememberHomeRows]). */
        const val ROWS_SETTLE_MS = 300L

        /** How often work held back by a video playing ([busy]) looks again. */
        const val BUSY_RECHECK_MS = 5_000L

        /** How often Home brings itself up to date while it is open (user, 2026-10-21: "short auto refresh"). */
        const val AUTO_REFRESH_MS = 3 * 60 * 1000L

        /** Older than this when the app comes back to the front, and Home refreshes in place. */
        const val STALE_MS = 60 * 1000L

        /** How long the rows have to stay still before the cache is written. */
        const val PERSIST_AFTER_MS = 1_500L

        /** The same on a television, where each write is a large encode on a weak core. */
        const val PERSIST_AFTER_TV_MS = 8_000L

        /**
         * Past this a row's fetch counts as failed, its place in the budget goes to the next row,
         * and it is asked for again after a pause or when the line comes back ([retryFailed]).
         * Longer than TDLib waits out a flood wait by itself (a minute), so a slow answer is not
         * asked for a second time while the first is still on its way.
         */
        const val ROW_TIMEOUT_MS = 75_000L

        /**
         * Starred chats held open for their posts at once. An open channel is one TDLib keeps in
         * step with the server, which is not free on a 1 GB stick; the first rows are the ones seen.
         */
        const val FOLLOW_MAX = 12

        /** Chats followed at once on a television. */
        const val FOLLOW_MAX_TV = 4

        /**
         * How long a show's search answers for. Ten minutes, like the forum topic counts: coming
         * back to Home from the player is not worth a fresh round of searches, and a post that
         * arrives while the app is open asks again on its own.
         */
        const val SHOW_TTL_MS = 10 * 60 * 1000L

        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Inputs of the up next and new episodes pass settle this long before it runs. */
        const val UP_NEXT_DEBOUNCE_MS = 300L

        /** Pages read at most, per show, looking for its next episode. */
        const val LOOK_PAGES = 3

        /**
         * Where Home's read of each chat stopped, for a See all page to read on from ([seeAll]).
         * For the process, like [showCache]: the desktop builds Home again on every visit, and a
         * Home drawn from its cache does not read its chats again within [STALE_MS].
         */
        private val reads = java.util.concurrent.ConcurrentHashMap<Long, FeedLane>()

        /**
         * Each show's search, by [ShowReached.key], with when it was made. For the process, not
         * the screen: Home is built again on every visit and its searches should not be.
         */
        private val pieceSearches = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<MediaItem>>>()

        /** Forgets the sets searched for ([piecesBeyond]), for tests that read the same set twice. */
        internal fun forgetPieceSearches() = pieceSearches.clear()

        private val showCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<MediaItem>>>()
    }
}

/**
 * Where Home's rows are built: one thread, below the screen's priority. A build reads hundreds of
 * names and does not stop part way, so on [Dispatchers.Default] a build the next answer had
 * cancelled ran on beside the new one; on a 4-core TV a cold start's builds took every core and the
 * JIT while the main thread drew the top bar, past the ANR limit (Mi TV, 1.28.3, HX73). Here a build
 * waits for the one before, a cancelled one never starts, and the main thread and the player come
 * first (Java priority 4 is Android's background priority, nice 10).
 */
private val homeBuild = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
    Thread(task, "home-rows").apply {
        isDaemon = true
        priority = Thread.NORM_PRIORITY - 1
    }
}.asCoroutineDispatcher()

/**
 * Home's rows for what is on screen now, rebuilt only when one of the inputs changes.
 *
 * @param chats the chat list, which decides the starred rows' order.
 * @param watched the Watched list, which with [continueWatching] says which shows are in progress
 *   for New episodes.
 */
@Composable
fun rememberHomeRows(
    model: HomeViewModel,
    chats: List<ChatSummary>,
    favourites: Set<Long>,
    continueWatching: List<ResumeRecord>,
    watchLater: List<WatchLaterRecord> = emptyList(),
    watched: Collection<WatchedRecord> = emptyList(),
    /** The shows whose up next card the viewer removed, with when ([SettingsStore.upNextDismissed]). */
    upNextDismissed: Map<String, Long> = emptyMap(),
    /** See [HomeRows.build]: one on a phone, whose Recently added is the featured carousel. */
    recentMinStarred: Int = HomeRows.RECENT_MIN_STARRED,
    /**
     * Home fills itself from the chats with videos, favourites first ([HomeRows.homeChats]): they
     * feed Recently added, and each starred chat has a row of its own under it.
     * False draws the starred chats alone, as Home did before 2026-10-21.
     */
    autoFill: Boolean = true,
    /**
     * Which rows Settings has on ([HomeLayout]). Null while the
     * setting is still being read: nothing is built or asked of Telegram until it is, so a row
     * that is off is never fetched, not even for the first frame.
     */
    layout: HomeLayout? = HomeLayout(),
    /** The viewer's named lists, as the kids lock lets them be seen ([ListsStore.visible]): a row each on Home. */
    lists: List<com.tmplayer.data.VisibleList> = emptyList(),
    /** Where the rows are worked out: Home's own thread ([homeBuild]); a test passes one that holds each build. */
    buildOn: kotlin.coroutines.CoroutineContext = homeBuild,
    /** Asks for the folders' members, when an added folder's were never read. */
    onNeedFolders: () -> Unit = {},
): List<HomeRow> {
    // The chats the viewer added (HX27): with a choice made, Recently added reads them one by one
    // ([HomeLayout.chosenChats]) rather than Telegram's newest across the whole account, which a
    // viewer with twelve added chats of three thousand would see filtered down to nothing.
    val added by com.tmplayer.data.AddedChats.ids.collectAsState()
    val kidsAllowed by com.tmplayer.data.ChatGate.allowed.collectAsState()
    val loadedAll by model.loaded.collectAsState()
    val recentAll by model.recent.collectAsState()
    // A chat removed from its menu ("Remove from TMPlayer") takes what was read from it off Home at
    // once, without waiting for the next refresh. Continue watching and Watch later keep its
    // cards: they are the viewer's own record ([com.tmplayer.data.AddedChats]).
    // A starred chat keeps its row whether or not it was added (HX86): a star is the viewer's own act.
    val loaded = remember(loadedAll, added, favourites) { added?.let { ids -> loadedAll.filterKeys { it in ids || it in favourites } } ?: loadedAll }
    val recent = remember(recentAll, added) { recentAll?.let { all -> com.tmplayer.data.AddedChats.filter(all, added) { it.chatId } } }
    val partial by model.partial.collectAsState()
    val fresh by model.newEpisodes.collectAsState()
    val upNext by model.upNext.collectAsState()
    val unwatched = rememberUnwatched(model, layout?.isOn(com.tmplayer.data.HomeOrder.UNWATCHED) == true, continueWatching, watched)
    val releases = rememberReleases(model, layout?.isOn(com.tmplayer.data.HomeOrder.RELEASES) == true, continueWatching, watched)
    val stalled by model.stalled.collectAsState()
    LaunchedEffect(model, continueWatching, watched, upNextDismissed) { model.followShows(continueWatching, watched, upNextDismissed) }
    // Recently added's search across chats only while it or the carousel is on; turned back on,
    // it is asked for at once, so the row fills without a restart.
    val needsRecent = layout?.needsRecent
    // Over added chats the search across chats is read to its horizon; a choice made or cleared asks it again that way.
    val settledRecent = needsRecent == true && added != null
    LaunchedEffect(model, settledRecent) { model.setRecentSettled(settledRecent) }
    LaunchedEffect(model, needsRecent) {
        if (needsRecent == null) return@LaunchedEffect
        model.recentWanted = needsRecent
        if (needsRecent) model.requestRecent()
    }
    // Home does not wait for the chat list (HX8): until it is there, Home's chats are its own.
    val fromList = chats.isNotEmpty()
    // The added chats are read one by one too while the list is on its way, so Recently added
    // fills from them within the first seconds rather than after the whole list.
    val chosenIds = added?.takeIf { layout?.needsRecent == true }.orEmpty()
    val learn = remember(favourites, chosenIds) { if (chosenIds.isEmpty()) favourites else favourites + chosenIds.take(HomeLayout.CHOSEN_MAX) }
    val own = rememberOwnChats(model, learn)
    val chats = rememberHomeChatList(model, chats, learn, recent, own)
    // Home's chats are picked with the rows below, off the main thread: picked here they were
    // worked out again on every change to the chat list, which a busy account sends often.
    val homeMemo = remember { HomeChatsMemo() }
    // "Not the same video" pulls a copy out of its folded card at once, so the rows are built
    // again when a correction changes.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val wholeParts by com.tmplayer.data.PieceHeads.wholeParts.collectAsState()
    // Built off the main thread, and only once the chats' answers stop arriving for a moment: a
    // filled Home reads a dozen chats, each answer changed the inputs, and every build reads
    // hundreds of names. Built on the main thread, that held a TV stick past the ANR limit
    // (1.28.0, Bell Streamer). The last rows stay on screen meanwhile.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val firstBuild = remember { FirstBuild() }
    // Hide watched (users, 2026-12-17): the Watched list is an input of the rows only while the switch is on.
    val hideWatched = layout?.hideWatched == true
    val marks = if (hideWatched) watched else emptyList()
    // My channels, from the chats already listed: no request of its own, newest video known first.
    val marked = com.tmplayer.ui.components.SensitiveGate.showsChats
    val channels = remember(chats, added, kidsAllowed, recent, loaded, marked, favourites) {
        // Last time's channels, as saved: they hold the row's place and its order until the list is in.
        val saved = model.lastRows.filterIsInstance<HomeRow.MyChannels>().firstOrNull()?.channels.orEmpty()
            .filter { com.tmplayer.data.AddedChats.shows(added, it.id) && com.tmplayer.data.KidsLock.allows(kidsAllowed, it.id) }
        if (!fromList) {
            saved
        } else {
            val newest = HashMap<Long, Int>()
            recent?.forEach { if (it.date > (newest[it.chatId] ?: 0)) newest[it.chatId] = it.date }
            loaded.forEach { (id, items) -> items.firstOrNull()?.let { if (it.date > (newest[id] ?: 0)) newest[id] = it.date } }
            val listed = HomeRows.myChannels(chats, added, kidsAllowed, newest, showSensitive = marked, starred = favourites)
            val byId = listed.associateBy { it.id }
            val _ = model.steady(saved.mapNotNull { byId[it.id] })
            model.steady(listed)
        }
    }
    // The folders Telegram pushed, the ones Chats shows as chips: nothing is asked for them.
    val liveFolders by com.tmplayer.data.Td.folders.collectAsState()
    val foldersRead by com.tmplayer.data.Td.foldersRead.collectAsState()
    val hidden = layout?.hidden.orEmpty()
    val folders = remember(liveFolders, foldersRead, hidden) {
        // Until Telegram has said, last time's row holds its place.
        if (!foldersRead && liveFolders.isEmpty()) {
            model.lastRows.filterIsInstance<HomeRow.Folders>().firstOrNull()?.folders.orEmpty().filterNot { it.id in hidden }
        } else {
            chipFolders(liveFolders, hidden)
        }
    }
    // The added folders' members, through the same gate as every row: added to TMPlayer (or
    // starred), allowed by the kids lock, and not marked 18+ unless those show.
    val book by com.tmplayer.data.FolderBooks.book.collectAsState()
    val addedFolders = layout?.folders.orEmpty().filterNot { it in hidden }
    val folderOwn by model.folderOwn.collectAsState()
    val folderChats = remember(addedFolders, book, chats, folderOwn, added, kidsAllowed, marked, favourites) {
        if (addedFolders.isEmpty()) {
            emptyMap()
        } else {
            val byId = (folderOwn + chats).associateBy { it.id }
            addedFolders.associateWith { id ->
                book.members(id).orEmpty().filter { member ->
                    val chat = byId[member]
                    chat != null && homeFolderAllows(chat, added, favourites, kidsAllowed, marked)
                }
            }
        }
    }
    val wantMembers = addedFolders.any { it in folders.map { folder -> folder.id } && book.members(it) == null }
    LaunchedEffect(wantMembers) { if (wantMembers) onNeedFolders() }
    LaunchedEffect(model, addedFolders, book, added) {
        // Members further down than the chat list has come: read one by one, from what TDLib knows.
        val missing = addedFolders.flatMap { book.members(it).orEmpty() }.filter { added?.contains(it) == true }
        if (missing.isNotEmpty()) model.learnChats(missing.take(HomeLayout.CHOSEN_MAX))
    }
    // Every member the chat list has not brought, old chats too: read later, in small steps.
    LaunchedEffect(model, addedFolders, book, chats, added, kidsAllowed, favourites) {
        val members = addedFolders.flatMap { book.members(it).orEmpty() }
        if (members.isEmpty()) return@LaunchedEffect
        val listed = chats.mapTo(HashSet()) { it.id }
        model.learnFolderMembers(
            members.distinct().filter {
                it !in listed && (com.tmplayer.data.AddedChats.shows(added, it) || it in favourites) && com.tmplayer.data.KidsLock.allows(kidsAllowed, it)
            },
        )
    }
    val folderReads by model.folderFeed.reads.collectAsState()
    // What Edit Home calls empty: no chat to show, or chats read and found with no video.
    SideEffect {
        HomeEmptyFolders.ids = HomeEmptyFolders.of(addedFolders, chats.isNotEmpty(), book::members, { folderChats[it].orEmpty() }, folderReads::get)
    }
    // A television is weak: it reads fewer chats for its folder rows.
    val weak = !com.tmplayer.ui.components.isTouch()
    SideEffect {
        model.folderFeed.rowCap = if (weak) HomeFolderFeed.TV_ROW_CHATS else HomeFolderFeed.ROW_CHATS
        model.folderFeed.visitCap = if (weak) HomeFolderFeed.TV_VISIT_CHATS else HomeFolderFeed.VISIT_CHATS
    }
    SideEffect {
        model.folderChats = folderChats
        model.channels = channels
        HomeChannelOrder.ids = channels.map { it.id }
    }
    val rows by produceState(model.lastRows, folderChats, folderReads, channels, folders, continueWatching, watchLater, chats, own, favourites, loaded, recent, partial, fresh, upNext, corrections, recentMinStarred, autoFill, stalled, layout, added, kidsAllowed, lists, marks, unwatched, wholeParts, releases) {
        suspend fun buildOnce(first: Boolean) {
            // The setting not read yet: nothing is picked, built or fetched (see [layout]).
            val layout = layout ?: return
            // Home's chats picked for itself only feed Recently added and the carousel.
            val autoPick = autoFill && layout.needsRecent && added == null
            val chosen = layout.needsRecent && added != null
            val addedIds = added.orEmpty()
            val key = listOf(chats, own, favourites, recent, autoFill, layout, added)
            val picking = homeMemo.home.takeIf { homeMemo.same(homeMemo.key, key) }?.let { it to homeMemo.recentFrom } ?: withContext(buildOn) { atScreenPriority(first) {
                // A chat list that has not brought Home's own chats yet (the cold start's first chats,
                // TDLib's first page on a slow TV) is no reason to drop their rows (HomeRows.withOwn).
                val pool = if (fromList) HomeRows.withOwn(chats, own) else chats
                val rowChats = if (layout.starredRows || (layout.needsRecent && !chosen)) HomeRows.favouriteChats(pool, favourites) else emptyList()
                val chosenChats = if (chosen) HomeLayout.chosenChats(pool, addedIds) else emptyList()
                val picked = when {
                    autoPick -> HomeRows.homeChats(pool, favourites, recent)
                    // The added chats first: they are what Recently added waits on, and the first of
                    // Home's chats are the ones read at once ([HomeViewModel.fill]).
                    chosen -> (chosenChats + rowChats).distinctBy { it.id }
                    else -> rowChats
                }
                // The same chats as before keep the list rows were built from, so the check below holds.
                (homeMemo.home?.takeIf { it == picked } ?: picked) to (if (chosen) chosenChats.map { it.id } else null)
            } }
            val wholePicking = fromList && (recent != null || !autoPick)
            val home = picking.first.also { picked ->
                homeMemo.key = key
                if (picked !== homeMemo.home) {
                    homeMemo.home = picked
                    // Filling itself, Home has no row for a chat it picked to ask for its videos when
                    // drawn, so Recently added saw only the newest videos across every chat. The first
                    // of Home's chats are asked for their own now, the rest as their rows come on
                    // screen ([HomeViewModel.fill]).
                    // Rows of chats Home no longer picks are let go only once the picking is whole.
                    model.fill(picked, whole = wholePicking)
                }
                homeMemo.recentFrom = picking.second
            }
            val recentFrom = picking.second
            // Added chats, and none added, or none of them left in a whole chat list (left, deleted
            // or kept out by the kids lock): a line in the row's place says so.
            val noneChosen = chosen && (addedIds.isEmpty() || (fromList && recentFrom.isNullOrEmpty()))
            // A new chat list that leaves Home's chats as they were, with nothing else changed, is
            // not a new Home: the rows stand, as they did when the chats were picked in composition.
            // The last run's videos are in but the chat list is not: Home's chats are not known yet.
            val chatsPending = autoPick && chats.isEmpty() && !recent.isNullOrEmpty() && !stalled
            // Whether the list of where the videos are has really come back, before a stall stands an
            // empty one in for it: only an answer settles Home. Settled on the stand-in, a slow account
            // (All chats on) was told "Get your first video in, open Saved Messages" for a few seconds
            // until its videos arrived (user, 2026-11-23).
            val recentAnswered = recent != null
            // The same for chosen or starred chats: settled only once the chats Home reads first have
            // really answered. Settled on the first build, a slow TV showed "Nothing to show from your
            // chosen chats yet" for 4 to 5 s before its rows (Mi TV, 2026-12-06).
            val chatsKnown = fromList || home.isNotEmpty() || (if (chosen) addedIds.isEmpty() else favourites.isEmpty())
            val answered = noneChosen || HomeRows.answered(autoPick, recentAnswered, home.map { it.id }, loaded.keys, chatsKnown)
            // Stalled: what is there is shown, and the rows still out are left out rather than drawn
            // as placeholders for as long as Telegram takes (user, 2026-10-26). With nothing there yet
            // the placeholders stay (below): an empty Home built from stand-ins reads as "nothing to show".
            val standIns = if (stalled) loaded + home.filter { it.id !in loaded }.associate { it.id to emptyList() } else loaded
            val recentIn = if (stalled) recent ?: emptyList() else recent
            val inputs = listOf(continueWatching, watchLater, home, favourites, standIns, recentIn, partial, fresh, upNext, corrections, recentMinStarred, autoFill, chatsPending, layout, recentFrom, noneChosen, lists, answered, kidsAllowed, marks, channels, folderChats, folderReads, unwatched, wholeParts, releases)
            if (value.isNotEmpty() && homeMemo.same(homeMemo.built, inputs) && !homeMemo.heroDeferred) return
            if (value.isNotEmpty()) delay(HomeViewModel.ROWS_SETTLE_MS)
            // Whether the rows come from last session's saved Home rather than this run's answers:
            // the rebuild the built-rows snapshot (Q2) would save, measured before it is built.
            val fromSaved = model.restored && !model.live.value
            val asked = System.nanoTime()
            var began = asked
            // Read off the main thread: thousands of marks are thousands of names.
            var hidden = com.tmplayer.data.HideWatched.NONE
            var emptied = false
            val built = withContext(buildOn) { atScreenPriority(first) {
                // One set for the build and the merge, with what the videos read here add to it.
                fun read() = sequence {
                    loaded.values.forEach { yieldAll(it) }
                    yieldAll(recent.orEmpty())
                    folderReads.values.forEach { yieldAll(it.videos) }
                }
                if (hideWatched) hidden = com.tmplayer.data.HideWatched.of(marks, continueWatching).learning(read())
                began = System.nanoTime()
                HomeBuildLog.started(first, fromSaved, loaded, recent)
                fun buildWith(loaded: Map<Long, List<MediaItem>>, recent: List<MediaItem>?) = HomeRows.build(
                    continueWatching, home, loaded, recent, partial = partial, watchLater = watchLater, fresh = fresh,
                    recentMinStarred = recentMinStarred, starred = favourites, autoFill = autoFill,
                    chatsPending = chatsPending, layout = layout, recentFrom = recentFrom, noneChosen = noneChosen,
                    lists = lists, hidden = hidden, upNext = upNext, channels = channels, folders = folders,
                    folderVideos = HomeRows.folderRows(layout, folders, folderChats, folderReads, hidden),
                    unwatched = unwatched,
                    // The saved row's cards until the library has answered.
                    releases = releases ?: model.lastRows.filterIsInstance<HomeRow.Releases>().firstOrNull()?.entries.orEmpty(),
                    releasesShown = model.lastRows.any { it is HomeRow.Releases },
                )
                val rows = HomeRows.buildStalled(stalled, answered) { stand -> if (stand) buildWith(standIns, recentIn) else buildWith(loaded, recent) }
                emptied = rows.isEmpty() && read().any { hidden.hides(it) }
                rows
            } }
            model.allWatched = emptied
            HomeBuildLog.ended(first, fromSaved, built, asked, began)
            val preserveOrder = homeMemo.lastLayoutOrder == null || homeMemo.lastLayoutOrder == layout.order
            val correctionsChanged = homeMemo.lastCorrections != null && homeMemo.lastCorrections != corrections
            val manualRefresh = homeMemo.lastManualRefreshToken != model.manualRefreshToken
            val minBytes = if (model.sizeLimitsRead) model.currentMinBytes else null
            val maxBytes = if (model.sizeLimitsRead) model.currentMaxBytes else null
            fun itemFitsSize(item: MediaItem): Boolean =
                if (minBytes == null || maxBytes == null) true else SizeFilter.passes(item, minBytes, maxBytes)
            fun recentItemAllowed(item: MediaItem): Boolean =
                com.tmplayer.data.KidsLock.allows(kidsAllowed, item.chatId) &&
                    com.tmplayer.data.AddedChats.shows(added, item.chatId) &&
                    itemFitsSize(item)
            fun chatItemAllowed(item: MediaItem): Boolean =
                com.tmplayer.data.KidsLock.allows(kidsAllowed, item.chatId) &&
                    (com.tmplayer.data.AddedChats.shows(added, item.chatId) || item.chatId in favourites) &&
                    itemFitsSize(item)
            fun canKeepChat(chatId: Long): Boolean =
                layout.starredRows &&
                    com.tmplayer.data.KidsLock.allows(kidsAllowed, chatId) &&
                    (com.tmplayer.data.AddedChats.shows(added, chatId) || chatId in favourites) &&
                    (favourites.isEmpty() || chatId in favourites) &&
                    loaded[chatId]?.isEmpty() != true

            val nowClock = model.nowClockMs()
            val dwellLeft = if (layout.carousel && !manualRefresh && !correctionsChanged) model.heroDwellRemainingMs(nowClock) else 0L
            // Before Home's chats are all known the build cannot tell which saved cards are theirs.
            val holdReleases = releases == null && !answered && layout.isOn(com.tmplayer.data.HomeOrder.RELEASES)
            val mergeOutcome = HomeLiveMerge.merge(
                previous = value,
                next = built,
                preserveOrder = preserveOrder,
                holdUnansweredChats = !wholePicking,
                canKeepChatRow = ::canKeepChat,
                recentItemAllowed = ::recentItemAllowed,
                chatItemAllowed = ::chatItemAllowed,
                holdHeroDwell = dwellLeft > 0L,
                retainHeroPicks = layout.carousel && !manualRefresh && !correctionsChanged,
                hidden = hidden,
                holdReleases = holdReleases,
            )

            homeMemo.built = inputs
            homeMemo.lastLayoutOrder = layout.order
            homeMemo.lastCorrections = corrections
            homeMemo.lastManualRefreshToken = model.manualRefreshToken
            homeMemo.heroDeferred = mergeOutcome.heroDeferred

            val prevRecent = value.firstOrNull { it is HomeRow.Recent } as? HomeRow.Recent
            val nextRecent = mergeOutcome.rows.firstOrNull { it is HomeRow.Recent } as? HomeRow.Recent
            if (nextRecent != null && nextRecent.loaded && nextRecent.entries.isNotEmpty() && nextRecent !== prevRecent) {
                model.noteHeroSettled(initial = value.isEmpty(), nowMs = nowClock)
            }

            model.noteBuiltRows(mergeOutcome.rows)
            value = mergeOutcome.rows
            if (first && mergeOutcome.rows.isNotEmpty()) {
                // For a device pass (`adb logcat -s tm-perf`): how long the first rows took, and how often
                // Home's inputs changed while they were being built.
                com.tmplayer.data.PerfLog.mark(
                    "home first rows built (${mergeOutcome.rows.size} rows, ${mergeOutcome.rows.count { it.hasContent() }} with videos, ${firstBuild.changes} changes while empty)",
                    com.tmplayer.data.PerfLog.processStart,
                )
            }
            // Rows with something in them, or every answer Home waits on in: either way what Home
            // shows now is the answer. Placeholder rows alone are not one.
            if (mergeOutcome.rows.any { it.hasContent() } || answered) model.rowsSettled = true

            // If a live Recent update was deferred to avoid yanking the active Hero slide mid-dwell,
            // apply it once the dwell window finishes (zero ongoing timer once settled).
            if (mergeOutcome.heroDeferred && dwellLeft > 0L) {
                delay(dwellLeft)
                val settledOutcome = HomeLiveMerge.merge(
                    previous = value,
                    next = built,
                    preserveOrder = true,
                    holdUnansweredChats = !wholePicking,
                    canKeepChatRow = ::canKeepChat,
                    recentItemAllowed = ::recentItemAllowed,
                    chatItemAllowed = ::chatItemAllowed,
                    holdHeroDwell = false,
                    retainHeroPicks = layout.carousel,
                    hidden = hidden,
                    holdReleases = holdReleases,
                )
                homeMemo.heroDeferred = false
                if (settledOutcome.rows !== value) {
                    model.noteHeroSettled(initial = false)
                    model.noteBuiltRows(settledOutcome.rows)
                    value = settledOutcome.rows
                }
            }
        }
        // Nothing on screen yet: a build under way is drawn rather than thrown away when an input
        // changes, and the next one waits for it. Telegram's first seconds change the chat list over
        // and over (unread counts, a reorder, its next page); each change started the build again,
        // and on a TV stick, whose build thread runs below the screen's priority, none finished
        // until the list settled: the placeholders and "Still loading" from 2.6 s, with seven chats'
        // rows read off the disk, until 25 to 30 s (Mi TV, 2026-12-07).
        firstBuild.job?.join()
        if (value.isNotEmpty()) {
            buildOnce(first = false)
        } else {
            firstBuild.changes++
            val job = scope.launch { buildOnce(first = true) }
            firstBuild.job = job
            job.join()
        }
    }
    // Kept with the saved Home, for the next start's frames before Settings is read.
    LaunchedEffect(layout) { layout?.let(model::noteLayout) }
    PrefetchHomeArt(rows, model)
    val liveForWarmup by model.live.collectAsState()
    val warmDcsReady = model.rowsSettled && liveForWarmup && rows.isNotEmpty()
    LaunchedEffect(warmDcsReady, rows) {
        if (warmDcsReady) com.tmplayer.player.StreamWarmup.warmMediaDcs(rows)
    }
    // For a device pass: the first frame drawn with rows in it, once a process.
    val hasRows = rows.isNotEmpty()
    LaunchedEffect(hasRows) {
        if (!hasRows || HomeBuildLog.drawn) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        HomeBuildLog.drawn(rows, model.restored && !model.live.value)
    }
    return rows
}

/**
 * The tm-perf lines of Home's row builds (`adb logcat -s tm-perf`, the desktop's standard error):
 * when each build began and how long it took, the first of a process always and the next few, and
 * the first frame drawn with rows. "from saved Home" marks a build over last session's snapshot
 * rather than this run's answers: the rebuild a snapshot of built rows would save (owner, 2026-12-08:
 * only worth building if it takes over 500 ms on the Mi TV).
 */
private object HomeBuildLog {
    /** Builds logged after the first, so a long session does not fill the log. */
    private const val MORE_BUILDS = 6

    @Volatile private var logged = 0

    @Volatile var drawn = false
        private set

    private fun source(fromSaved: Boolean) = if (fromSaved) "from saved Home" else "from this run's answers"

    fun started(first: Boolean, fromSaved: Boolean, loaded: Map<Long, List<MediaItem>>, recent: List<MediaItem>?) {
        if (!first && logged > MORE_BUILDS) return
        val items = loaded.values.sumOf { it.size } + (recent?.size ?: 0)
        com.tmplayer.data.PerfLog.note("home rows build started (${if (first) "first" else "again"}, ${source(fromSaved)}, ${loaded.size} chats, $items videos)")
    }

    fun ended(first: Boolean, fromSaved: Boolean, built: List<HomeRow>, asked: Long, began: Long) {
        if (!first && logged > MORE_BUILDS) return
        logged++
        val now = System.nanoTime()
        com.tmplayer.data.PerfLog.note(
            "home rows build took ${(now - began) / 1_000_000} ms (${if (first) "first" else "again"}, ${source(fromSaved)}, " +
                "${built.size} rows, ${(began - asked) / 1_000_000} ms waiting for the build thread)",
        )
    }

    fun drawn(rows: List<HomeRow>, fromSaved: Boolean) {
        if (drawn) return
        drawn = true
        com.tmplayer.data.PerfLog.note("home rows first drawn (${rows.size} rows, ${rows.count { it.hasContent() }} with videos, ${source(fromSaved)})")
    }
}

/**
 * [chats], or while the chat list is still on its way Home's own ([HomeViewModel.ownChats]):
 * the chats it had last time and its starred and found ones, read one by one. An account with
 * thousands of chats waited for its whole list before Home showed anything (HX8). The gate (the
 * kids lock and the added chats) applies to these as to the list.
 */
@Composable
private fun rememberHomeChatList(model: HomeViewModel, chats: List<ChatSummary>, favourites: Set<Long>, recent: List<MediaItem>?, own: List<ChatSummary>): List<ChatSummary> {
    val listMissing = chats.isEmpty()
    LaunchedEffect(listMissing, favourites, recent) {
        if (!listMissing) return@LaunchedEffect
        val found = recent.orEmpty().asSequence().map { it.chatId }.distinct().take(HomeRows.AUTO_CHATS * 4).toList()
        model.learnChats(favourites + found)
    }
    return if (listMissing) own else chats
}

/** Home's own chats ([HomeViewModel.ownChats]) as the gate (the kids lock and the added chats) lets them be seen. */
@Composable
private fun rememberOwnChats(model: HomeViewModel, favourites: Set<Long>): List<ChatSummary> {
    val own by model.ownChats.collectAsState()
    val allowed by com.tmplayer.data.ChatGate.browsing.collectAsState()
    val kids by com.tmplayer.data.ChatGate.allowed.collectAsState()
    // The starred chats the viewer did not add stay (HX86), the kids lock still applies.
    return remember(own, allowed, kids, favourites) {
        if (allowed == kids) com.tmplayer.data.KidsLock.chats(own, allowed)
        else com.tmplayer.data.KidsLock.chats(own, kids).filter { com.tmplayer.data.AddedChats.shows(allowed, it.id) || it.id in favourites }
    }
}

/** Home's first build, while nothing is on screen: let finish rather than restarted ([rememberHomeRows]). */
private class FirstBuild {
    var job: Job? = null

    /** How often the inputs changed while Home had nothing on screen, for the tm-perf line. */
    var changes = 0
}

/**
 * [block] at the screen's priority when [first]: the first rows, with nothing on screen yet, are
 * what the viewer waits for. Later builds keep [homeBuild]'s lower one.
 */
private inline fun <T> atScreenPriority(first: Boolean, block: () -> T): T {
    val thread = Thread.currentThread()
    val before = thread.priority
    if (!first || before >= Thread.NORM_PRIORITY) return block()
    thread.priority = Thread.NORM_PRIORITY
    try {
        return block()
    } finally {
        thread.priority = before
    }
}

/** Home's chats as last picked and what the rows were built from, so a change that alters neither builds nothing. */
private class HomeChatsMemo {
    /** What [home] was picked from. */
    var key: List<Any?>? = null
    var home: List<ChatSummary>? = null

    /** The added chats Recently added reads, as picked with [home]; null for Home's own chats. */
    var recentFrom: List<Long>? = null

    /** What the rows on screen were built from. */
    var built: List<Any?>? = null

    /** Previous row-order configuration so live updates preserve row positions unless Settings order changed. */
    var lastLayoutOrder: List<String>? = null

    /** Last seen corrections map so manual "Fix this video" edits update immediately. */
    var lastCorrections: Any? = null

    /** Last processed manual refresh token from [HomeViewModel.manualRefreshToken]. */
    var lastManualRefreshToken: Long = 0L

    /** True while a live Recent row update is waiting out an active Hero carousel dwell window. */
    var heroDeferred: Boolean = false

    /**
     * Whether [then] and [now] are the same inputs, by identity (a flag, a number or the starred set by value):
     * comparing the chat lists item by item would put the main thread's work back.
     */
    fun same(then: List<Any?>?, now: List<Any?>): Boolean {
        then ?: return false
        return then.size == now.size && then.indices.all { i ->
            val a = then[i]
            val b = now[i]
            a === b || ((a is Boolean || a is Number || a is Set<*> || a is HomeLayout) && a == b)
        }
    }
}

/**
 * Quiet in-place merger for Home rows:
 * - Never downgrades an already-drawn `loaded = true` row back to a placeholder (`loaded = false`).
 * - Preserves established row order across live TDLib chat/message updates so the list never jumps
 *   under the viewer's scroll position or remote focus.
 * - Preserves `ShelfEntry` and `HomeRow` object references (`===`) whenever items are unchanged.
 * - Holds `HomeRow.Recent` steady during an active Hero carousel dwell window and retains active
 *   Hero-eligible picks across background updates so the active Hero slide is never yanked mid-dwell.
 */
internal object HomeLiveMerge {

    data class MergeOutcome(
        val rows: List<HomeRow>,
        val heroDeferred: Boolean,
    )

    /** [entries] without the files [itemAllowed] refuses or the tiles [hidden] hides: the same list when none is. */
    private fun keptEntries(
        entries: List<com.tmplayer.data.ShelfEntry>,
        itemAllowed: (MediaItem) -> Boolean,
        hidden: com.tmplayer.data.HideWatched,
    ): List<com.tmplayer.data.ShelfEntry> {
        val kept = entries.mapNotNull { filterEntry(it, itemAllowed) }.filterNot { hidden.hides(it) }
        return if (kept == entries) entries else kept
    }

    private fun filterEntry(
        entry: com.tmplayer.data.ShelfEntry,
        itemAllowed: (MediaItem) -> Boolean,
    ): com.tmplayer.data.ShelfEntry? = when (entry) {
        is com.tmplayer.data.ShelfEntry.File -> if (itemAllowed(entry.item)) entry else null
        is com.tmplayer.data.ShelfEntry.Show -> {
            val s = entry.series
            var changed = false
            val seasons = s.seasons.mapNotNull { season ->
                val eps = season.episodes.mapNotNull { ep ->
                    val copies = ep.copies.filter(itemAllowed)
                    val alsoIn = ep.alsoIn.filter(itemAllowed)
                    if (copies.isEmpty()) {
                        changed = true
                        null
                    } else if (copies.size == ep.copies.size && alsoIn.size == ep.alsoIn.size) {
                        ep
                    } else {
                        changed = true
                        ep.copy(item = if (ep.item in copies) ep.item else copies.first(), copies = copies, alsoIn = alsoIn)
                    }
                }
                if (eps.isEmpty()) {
                    changed = true
                    null
                } else if (eps == season.episodes) {
                    season
                } else {
                    changed = true
                    season.copy(episodes = eps)
                }
            }
            val packs = s.packs.filter { itemAllowed(it.item) }
            if (packs.size != s.packs.size) changed = true
            if (seasons.isEmpty()) null
            else if (!changed) entry
            else com.tmplayer.data.ShelfEntry.Show(s.copy(seasons = seasons, packs = packs))
        }
    }

    /** Re-applies safety gates (kids lock, added chats, size limits) to frame-1 cached [rows]. */
    fun filterCachedRows(
        rows: List<HomeRow>,
        allowedChats: Set<Long>?,
        addedChats: Set<Long>?,
        minBytes: Long?,
        maxBytes: Long?,
    ): List<HomeRow> = withLead(gatedRows(rows, allowedChats, addedChats, minBytes, maxBytes))

    /**
     * [HomeRow.Recent.lead] is not saved: it is New releases' own cards, so a Home drawn from the
     * cache takes it from that row and its first fill of the carousel reads as a live one does.
     */
    private fun withLead(rows: List<HomeRow>): List<HomeRow> {
        val lead = rows.firstNotNullOfOrNull { it as? HomeRow.Releases }?.entries.orEmpty()
        if (rows.none { it is HomeRow.Recent && !it.noneChosen && it.lead != lead }) return rows
        return rows.map { if (it is HomeRow.Recent && !it.noneChosen) it.copy(lead = lead) else it }
    }

    private fun gatedRows(
        rows: List<HomeRow>,
        allowedChats: Set<Long>?,
        addedChats: Set<Long>?,
        minBytes: Long?,
        maxBytes: Long?,
    ): List<HomeRow> {
        if (rows.isEmpty()) return rows
        if (allowedChats == null && addedChats == null && minBytes == null && maxBytes == null) return rows
        fun fitsSize(item: MediaItem): Boolean =
            if (minBytes == null || maxBytes == null) true else SizeFilter.passes(item, minBytes, maxBytes)
        fun kidsOk(chatId: Long): Boolean = com.tmplayer.data.KidsLock.allows(allowedChats, chatId)
        fun recentItemOk(item: MediaItem): Boolean =
            kidsOk(item.chatId) && com.tmplayer.data.AddedChats.shows(addedChats, item.chatId) && fitsSize(item)
        fun chatItemOk(item: MediaItem): Boolean =
            kidsOk(item.chatId) && com.tmplayer.data.AddedChats.shows(addedChats, item.chatId) && fitsSize(item)

        var anyChanged = false
        val filtered = rows.mapNotNull { row ->
            when (row) {
                is HomeRow.Continue -> {
                    val recs = row.records.filter { kidsOk(it.chatId) }
                    val more = row.more.filter { kidsOk(it.chatId) }
                    when {
                        recs.isEmpty() -> {
                            anyChanged = true
                            null
                        }
                        recs.size == row.records.size && more.size == row.more.size -> row
                        else -> {
                            anyChanged = true
                            row.copy(records = recs, more = more)
                        }
                    }
                }
                is HomeRow.Recent -> {
                    if (row.noneChosen) {
                        row
                    } else {
                        val entries = row.entries.mapNotNull { filterEntry(it, ::recentItemOk) }
                        val chatIds = row.chatIds.filter { kidsOk(it) && com.tmplayer.data.AddedChats.shows(addedChats, it) }
                        val beside = row.beside?.mapNotNull { filterEntry(it, ::recentItemOk) }?.ifEmpty { null }
                        when {
                            row.loaded && entries.isEmpty() -> {
                                anyChanged = true
                                null
                            }
                            entries == row.entries && chatIds == row.chatIds && beside == row.beside -> row
                            else -> {
                                anyChanged = true
                                row.copy(entries = entries, chatIds = chatIds, beside = beside)
                            }
                        }
                    }
                }
                is HomeRow.Releases -> {
                    val entries = if (com.tmplayer.data.PlayPolicy.storeBuild) {
                        emptyList()
                    } else {
                        row.entries.mapNotNull { filterEntry(it) { item -> !item.sensitive && recentItemOk(item) } }
                    }
                    val chatIds = row.chatIds.filter { kidsOk(it) && com.tmplayer.data.AddedChats.shows(addedChats, it) }
                    when {
                        entries.size < HomeRows.RELEASES_KEEP -> {
                            anyChanged = true
                            null
                        }
                        entries == row.entries && chatIds == row.chatIds -> row
                        else -> {
                            anyChanged = true
                            row.copy(entries = entries, chatIds = chatIds)
                        }
                    }
                }
                is HomeRow.Chat -> {
                    if (!kidsOk(row.chatId) || !com.tmplayer.data.AddedChats.shows(addedChats, row.chatId)) {
                        anyChanged = true
                        null
                    } else {
                        val entries = row.entries.mapNotNull { filterEntry(it, ::chatItemOk) }
                        val more = row.more.filter(::chatItemOk)
                        when {
                            row.loaded && entries.isEmpty() -> {
                                anyChanged = true
                                null
                            }
                            entries == row.entries && more == row.more -> row
                            else -> {
                                anyChanged = true
                                row.copy(entries = entries, more = more)
                            }
                        }
                    }
                }
                is HomeRow.WatchLater -> {
                    val recs = row.records.filter { kidsOk(it.chatId) }
                    val more = row.more.filter { kidsOk(it.chatId) }
                    when {
                        recs.isEmpty() -> {
                            anyChanged = true
                            null
                        }
                        recs.size == row.records.size && more.size == row.more.size -> row
                        else -> {
                            anyChanged = true
                            row.copy(records = recs, more = more)
                        }
                    }
                }
                is HomeRow.Listed -> {
                    val recs = row.records.filter { kidsOk(it.chatId) }
                    when {
                        recs.isEmpty() -> {
                            anyChanged = true
                            null
                        }
                        recs.size == row.records.size -> row
                        else -> {
                            anyChanged = true
                            row.copy(records = recs)
                        }
                    }
                }
                is HomeRow.MyChannels -> {
                    val kept = row.channels.filter { kidsOk(it.id) && com.tmplayer.data.AddedChats.shows(addedChats, it.id) }
                    when {
                        kept.size == row.channels.size -> row
                        else -> {
                            anyChanged = true
                            if (kept.isEmpty()) null else row.copy(channels = kept)
                        }
                    }
                }
                // Every folder has its chip on Chats whatever the lock allows; the lock holds inside it.
                is HomeRow.Folders -> row
                is HomeRow.FolderVideos -> {
                    val entries = row.entries.mapNotNull { filterEntry(it, ::chatItemOk) }
                    val more = row.more.filter(::chatItemOk)
                    val chatIds = row.chatIds.filter { kidsOk(it) && com.tmplayer.data.AddedChats.shows(addedChats, it) }
                    when {
                        chatIds.isEmpty() || (row.loaded && entries.isEmpty()) -> {
                            anyChanged = true
                            null
                        }
                        entries == row.entries && more == row.more && chatIds == row.chatIds -> row
                        else -> {
                            anyChanged = true
                            row.copy(entries = entries, more = more, chatIds = chatIds)
                        }
                    }
                }
                is HomeRow.Unwatched -> {
                    val entries = row.entries.filter { it !is com.tmplayer.data.ShelfEntry.File || (kidsOk(it.item.chatId) && com.tmplayer.data.AddedChats.shows(addedChats, it.item.chatId)) }
                    when {
                        entries.isEmpty() -> {
                            anyChanged = true
                            null
                        }
                        entries.size == row.entries.size -> row
                        else -> {
                            anyChanged = true
                            row.copy(entries = entries)
                        }
                    }
                }
                is HomeRow.NewEpisodes -> {
                    val eps = row.episodes.filter { chatItemOk(it.item) }
                    when {
                        eps.isEmpty() -> {
                            anyChanged = true
                            null
                        }
                        eps.size == row.episodes.size -> row
                        else -> {
                            anyChanged = true
                            row.copy(episodes = eps)
                        }
                    }
                }
            }
        }
        return if (!anyChanged && filtered.size == rows.size) rows else filtered
    }

    private fun stabilizeEntries(
        nextEntries: List<com.tmplayer.data.ShelfEntry>,
        prevEntries: List<com.tmplayer.data.ShelfEntry>,
    ): List<com.tmplayer.data.ShelfEntry> {
        if (prevEntries.isEmpty() || nextEntries.isEmpty()) return nextEntries
        val prevByKey = prevEntries.associateBy { it.key }
        val out = nextEntries.map { e ->
            val prev = prevByKey[e.key]
            if (prev != null && prev == e) prev else e
        }
        return if (out.size == prevEntries.size && out.indices.all { out[it] === prevEntries[it] }) prevEntries else out
    }

    private fun retainDisplacedHeroEntries(
        nextEntries: List<com.tmplayer.data.ShelfEntry>,
        prevEntries: List<com.tmplayer.data.ShelfEntry>,
    ): List<com.tmplayer.data.ShelfEntry> {
        if (prevEntries.isEmpty() || nextEntries.isEmpty()) return nextEntries
        val candidateCap = com.tmplayer.data.HomeFeatured.CANDIDATES - com.tmplayer.data.HomeFeatured.LIMIT
        val prevHero = com.tmplayer.data.HomeFeatured.pick(prevEntries, com.tmplayer.data.HomeFeatured.LIMIT)
            .filter { com.tmplayer.data.HomeFeatured.eligible(it) }
        if (prevHero.isEmpty()) return nextEntries
        val nextKeys = nextEntries.mapTo(HashSet()) { it.key }
        val nextFeaturedKeys = com.tmplayer.data.HomeFeatured.pick(nextEntries, candidateCap).mapTo(HashSet()) { it.key }
        // A video that folded into another card under another spelling is still there: never twice.
        val folded = HashSet<String>()
        for (entry in nextEntries) (entry as? com.tmplayer.data.ShelfEntry.File)?.item?.versions?.forEach { folded += it.id }
        val displaced = prevHero.filter { it.key !in nextKeys && it.key !in nextFeaturedKeys && !heldAsCopy(it.entry, folded) }
            .take(2).map { it.entry }
        if (displaced.isEmpty()) return nextEntries
        val room = (HomeRows.LIMIT - displaced.size).coerceAtLeast(1)
        return nextEntries.take(room) + displaced
    }

    private fun heldAsCopy(entry: com.tmplayer.data.ShelfEntry, folded: Set<String>): Boolean {
        val item = (entry as? com.tmplayer.data.ShelfEntry.File)?.item ?: return false
        return item.id in folded || item.versions.any { it.id in folded }
    }

    fun merge(
        previous: List<HomeRow>,
        next: List<HomeRow>,
        preserveOrder: Boolean = true,
        holdUnansweredChats: Boolean = false,
        canKeepChatRow: (Long) -> Boolean = { true },
        recentItemAllowed: (MediaItem) -> Boolean = { true },
        chatItemAllowed: (MediaItem) -> Boolean = { true },
        holdHeroDwell: Boolean = false,
        retainHeroPicks: Boolean = true,
        hidden: com.tmplayer.data.HideWatched = com.tmplayer.data.HideWatched.NONE,
        /** New releases stands as drawn, and Recently added beside it: the answer is not in yet. */
        holdReleases: Boolean = false,
    ): MergeOutcome {
        if (previous.isEmpty()) return MergeOutcome(next, heroDeferred = false)
        val prevByKey = previous.associateBy { it.key }
        val mergedByKey = LinkedHashMap<String, HomeRow>(maxOf(previous.size, next.size) * 2)
        var heroDeferred = false

        for (nextRow in next) {
            val prevRow = prevByKey[nextRow.key]
            val merged: HomeRow = when (nextRow) {
                is HomeRow.Chat -> {
                    if (prevRow is HomeRow.Chat) {
                        if (!nextRow.loaded && nextRow.entries.isEmpty() && prevRow.loaded) {
                            val validEntries = keptEntries(prevRow.entries, chatItemAllowed, hidden)
                            if (validEntries.isNotEmpty()) {
                                val updated = if (validEntries === prevRow.entries && prevRow.title == nextRow.title) {
                                    prevRow
                                } else {
                                    prevRow.copy(title = nextRow.title, entries = validEntries)
                                }
                                updated
                            } else {
                                nextRow
                            }
                        } else if (nextRow.loaded && prevRow.loaded) {
                            val entries = stabilizeEntries(nextRow.entries, prevRow.entries)
                            val candidate = if (entries === nextRow.entries) nextRow else nextRow.copy(entries = entries)
                            if (candidate == prevRow) prevRow else candidate
                        } else {
                            if (nextRow == prevRow) prevRow else nextRow
                        }
                    } else {
                        nextRow
                    }
                }
                is HomeRow.Recent -> {
                    if (prevRow is HomeRow.Recent && prevRow.loaded && prevRow.entries.isNotEmpty() && !nextRow.noneChosen) {
                        val validPrevEntries = keptEntries(prevRow.entries, recentItemAllowed, hidden)
                        // What the row draws beside New releases is the carousel's business no more
                        // than that row is: it follows the build even while the pages are held.
                        val heldBeside = prevRow.beside?.let { keptEntries(it, recentItemAllowed, hidden) }?.ifEmpty { null }
                        // New releases' cards are that row's: they follow the build as it does.
                        val lead = if (nextRow.loaded) nextRow.lead else keptEntries(prevRow.lead, recentItemAllowed, hidden)
                        val held = if (heldBeside === prevRow.beside && lead == prevRow.lead) {
                            prevRow
                        } else {
                            prevRow.copy(beside = heldBeside, lead = lead)
                        }
                        if (!nextRow.loaded && nextRow.entries.isEmpty() && validPrevEntries.isNotEmpty()) {
                            if (validPrevEntries === prevRow.entries && prevRow.asRow == nextRow.asRow) {
                                held
                            } else {
                                held.copy(entries = validPrevEntries, asRow = nextRow.asRow)
                            }
                        } else if (
                            nextRow.loaded &&
                            holdHeroDwell &&
                            validPrevEntries === prevRow.entries &&
                            prevRow.asRow == nextRow.asRow
                        ) {
                            val stabilized = stabilizeEntries(nextRow.entries, prevRow.entries)
                            val candidate = if (stabilized === nextRow.entries) nextRow else nextRow.copy(entries = stabilized)
                            val follow = if (nextRow.beside == prevRow.beside && nextRow.lead == prevRow.lead) {
                                prevRow
                            } else {
                                prevRow.copy(beside = nextRow.beside, lead = nextRow.lead)
                            }
                            if (candidate != follow) heroDeferred = true
                            follow
                        } else if (nextRow.loaded) {
                            val withHero = if (retainHeroPicks) {
                                retainDisplacedHeroEntries(nextRow.entries, validPrevEntries)
                            } else {
                                nextRow.entries
                            }
                            val entries = stabilizeEntries(withHero, prevRow.entries)
                            val candidate = if (entries === nextRow.entries) nextRow else nextRow.copy(entries = entries)
                            if (candidate == prevRow) prevRow else candidate
                        } else {
                            if (nextRow == prevRow) prevRow else nextRow
                        }
                    } else {
                        if (prevRow != null && nextRow == prevRow) prevRow else nextRow
                    }
                }
                else -> if (prevRow != null && nextRow == prevRow) prevRow else nextRow
            }
            mergedByKey[merged.key] = merged
        }

        val held = if (holdReleases) prevByKey[com.tmplayer.data.HomeOrder.RELEASES] as? HomeRow.Releases else null
        if (held != null) {
            val entries = keptEntries(held.entries, recentItemAllowed, hidden)
            if (entries.size >= HomeRows.RELEASES_KEEP) {
                mergedByKey[held.key] = if (entries === held.entries) held else held.copy(entries = entries)
                val before = prevByKey["recent"] as? HomeRow.Recent
                val now = mergedByKey["recent"] as? HomeRow.Recent
                if (before != null && now != null) {
                    val beside = before.beside?.let { keptEntries(it, recentItemAllowed, hidden) }?.ifEmpty { null }
                    if (beside != now.beside) mergedByKey[now.key] = now.copy(beside = beside)
                }
            }
        }

        if (holdUnansweredChats) {
            for (prevRow in previous) {
                if (prevRow is HomeRow.Chat && prevRow.key !in mergedByKey && prevRow.loaded && canKeepChatRow(prevRow.chatId)) {
                    val validEntries = keptEntries(prevRow.entries, chatItemAllowed, hidden)
                    if (validEntries.isNotEmpty()) {
                        mergedByKey[prevRow.key] = if (validEntries === prevRow.entries) {
                            prevRow
                        } else {
                            prevRow.copy(entries = validEntries)
                        }
                    }
                }
            }
        }

        val ordered: List<HomeRow> = if (!preserveOrder) {
            next.mapNotNull { mergedByKey[it.key] } + listOfNotNull(mergedByKey[com.tmplayer.data.HomeOrder.RELEASES].takeIf { next.none { row -> row is HomeRow.Releases } })
        } else {
            val result = ArrayList<HomeRow>(mergedByKey.size)
            val placed = HashSet<String>(mergedByKey.size * 2)
            for (prevRow in previous) {
                val kept = mergedByKey[prevRow.key] ?: continue
                result += kept
                placed += kept.key
            }
            if (placed.size < mergedByKey.size) {
                for (i in next.indices) {
                    val key = next[i].key
                    if (key in placed) continue
                    val addedRow = mergedByKey[key] ?: continue
                    // Place right after the nearest preceding row from `next` that is already placed,
                    // or before the nearest succeeding row from `next` when leading (e.g., Continue/Recent).
                    var insertAt = -1
                    for (before in i - 1 downTo 0) {
                        val anchorIdx = result.indexOfFirst { it.key == next[before].key }
                        if (anchorIdx >= 0) {
                            insertAt = anchorIdx + 1
                            break
                        }
                    }
                    if (insertAt < 0) {
                        for (after in i + 1 until next.size) {
                            val anchorIdx = result.indexOfFirst { it.key == next[after].key }
                            if (anchorIdx >= 0) {
                                insertAt = anchorIdx
                                break
                            }
                        }
                    }
                    if (insertAt in 0..result.size) result.add(insertAt, addedRow) else result.add(addedRow)
                    placed += key
                }
            }
            result
        }

        val finalRows = if (ordered.size == previous.size && ordered.indices.all { ordered[it] === previous[it] }) {
            previous
        } else {
            ordered
        }
        return MergeOutcome(finalRows, heroDeferred = heroDeferred)
    }
}

/**
 * Looks up the posters of the first tiles in each row, and fetches them, before the rows are
 * drawn: a row a screen down is sharp when it scrolls in rather than starting its lookups then.
 * A handful per row, two lookups at a time, only while lookups are on and no video plays
 * ([HomeViewModel.untilIdle]). Everything it finds
 * lands in [OnlineMetadata]'s memory and disk caches, which the tiles read on their first frame.
 */
@Composable
private fun PrefetchHomeArt(rows: List<HomeRow>, model: HomeViewModel) {
    val online = com.tmplayer.online.OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    if (!settings.enabled) return
    val items = remember(rows) {
        rows.flatMap { row ->
            val entries = when (row) {
                is HomeRow.Chat -> row.entries
                is HomeRow.Recent -> row.entries
                is HomeRow.Releases -> row.entries
                else -> emptyList()
            }
            // The carousel's pages want their title logos too.
            val logo = row is HomeRow.Recent
            entries.take(if (logo) com.tmplayer.data.HomeFeatured.LIMIT else PREFETCH_PER_ROW).map { entry ->
                when (entry) {
                    is com.tmplayer.data.ShelfEntry.File -> Ahead(entry.item, show = false, logo = logo)
                    is com.tmplayer.data.ShelfEntry.Show -> Ahead(entry.series.cover, show = true, logo = logo)
                }
            }
        }.distinctBy { it.item.id }
            // The carousel's first: it is the top of Home, and its logos are what a page turn shows.
            .sortedByDescending { it.logo }
    }
    LaunchedEffect(items) {
        val gate = Semaphore(PREFETCH_PARALLEL)
        kotlinx.coroutines.coroutineScope {
            items.forEach { (item, show, logo) ->
                launch(Dispatchers.IO) {
                    gate.withPermit {
                        // Not while a video plays: Home stays composed under the player, and a
                        // row that changed meanwhile set off lookups, downloads and decodes that
                        // took the line and a weak CPU from playback. They go on once it stops.
                        model.untilIdle()
                        val query = com.tmplayer.data.VideoCorrections.queryOf(item)
                            ?.let { if (show) it.showOnly() else it } ?: return@withPermit
                        val known = (online.peek(query) as? com.tmplayer.online.MetaResult.Found)?.info
                        if (known != null && !logo) return@withPermit
                        val info = known ?: (online.lookup(query) as? com.tmplayer.online.MetaResult.Found)?.info ?: return@withPermit
                        if (known == null) { val _ = info.posterUrl?.let { runCatching { online.image(it) } } }
                        // Decoded too, not only fetched: a page turned to has its logo on the first frame.
                        if (logo) com.tmplayer.ui.online.prefetchTitleLogo(info)
                    }
                }
            }
        }
    }
}

/** A tile looked up ahead: a show by its name alone, and the carousel's with its title logo. */
private data class Ahead(val item: com.tmplayer.data.MediaItem, val show: Boolean, val logo: Boolean)

/** Tiles per row whose posters are looked up ahead: a phone's screen width and a little more. */
private const val PREFETCH_PER_ROW = 4

/** Lookups ahead at once, under the tiles' own: TMDB's spacing is shared with them. */
private const val PREFETCH_PARALLEL = 2

/** Home's first load as the page sees it: the skeleton, rows, or really nothing to show (HX113). */
enum class HomeLoad {
    /** Not answered yet, or built but not handed to the page yet: the skeleton stays. */
    Loading,

    /** Answered with nothing: the first run's card may show. */
    Empty,

    /** There are rows to draw. */
    Rows,
    ;

    /** True once an empty page means "nothing to show" rather than "not here yet". */
    val ready: Boolean get() = this != Loading
}

/** Whether [chat] may give videos to a folder's row on Home: the gate every other row has. */
internal fun homeFolderAllows(
    chat: ChatSummary,
    added: Set<Long>?,
    favourites: Set<Long>,
    kidsAllowed: Set<Long>?,
    showSensitive: Boolean,
): Boolean = (com.tmplayer.data.AddedChats.shows(added, chat.id) || chat.id in favourites) &&
    com.tmplayer.data.KidsLock.allows(kidsAllowed, chat.id) &&
    chat.sensitiveKnown && (!chat.isSensitive || (showSensitive && kidsAllowed == null))

/** Every video a folder row holds, a show's episodes and copies one by one. */
private fun HomeRow.FolderVideos.videos(): List<MediaItem> = entries.flatMap { entry ->
    when (entry) {
        is com.tmplayer.data.ShelfEntry.File -> listOf(entry.item)
        is com.tmplayer.data.ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }
    }
} + more
