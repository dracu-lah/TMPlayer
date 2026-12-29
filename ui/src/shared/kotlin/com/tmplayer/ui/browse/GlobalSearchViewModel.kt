package com.tmplayer.ui.browse

import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChatsSearch
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.AllChatsSearch
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.runCatchingCancellable
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.TopicHit
import com.tmplayer.data.TopicSearch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.Failures
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.HidingFilter
import com.tmplayer.data.KidsLock
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.PageQueries
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.PerfLog
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.QueryCache
import com.tmplayer.data.QueryKey
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchIdentity
import com.tmplayer.data.SearchQuery
import com.tmplayer.data.SearchSort
import com.tmplayer.data.SearchSuggestions
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.Td
import com.tmplayer.data.TitleHit
import com.tmplayer.i18n.Strings
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.PosterChoices
import com.tmplayer.online.WhereToWatch
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A folder page's Search button leaves its folder here; the search page takes it as it opens. */
object FolderSearchAsk {
    private var pending: Int? = null

    fun ask(folderId: Int) {
        pending = folderId
    }

    /** The folder asked for, once; null for a search opened any other way. */
    fun take(): Int? = pending.also { pending = null }
}

/** Where the search across every chat gets its pages: Telegram in the app, a fixture in the promo build. */
fun interface VideoSearchSource {
    /**
     * One page for [query] from [cursor]. Throws [Offline] when there is no connection to ask
     * over, and anything else when Telegram refused, so the screen can say which.
     */
    suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage

    /**
     * [page] over every chat of the account rather than the added chats alone: the one-off
     * "Search my other chats" (HX62). The kids lock still applies. A source with no such
     * difference (the promo fixture) answers as [page] does.
     */
    suspend fun everyChatPage(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage =
        page(query, cursor, filters)

    /**
     * Whether [chatPage] answers for one chosen chat on its own, so the search of chosen chats is
     * streamed chat by chat ([AddedChatsSearch.stream]) instead of read a window at a time through
     * [page]. False for a source that only pages (the promo fixture).
     */
    val readsChatsOneByOne: Boolean get() = false

    /** Throws [Offline] when there is no connection to ask over; asked once before chats are streamed. */
    suspend fun ready() {}

    /**
     * One chosen chat's videos for [query] (see [com.tmplayer.data.ChatRepository.searchAddedChat]),
     * or null when the chat is gone or the filters leave it out. Throws when it was refused.
     * [from] is where the chat's next page starts ([AllChatsPage.next] of the one before).
     */
    suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors = MediaCursors()): AllChatsPage? = null

    /**
     * What Telegram says of [item]'s message now: found, gone for good (deleted, its chat left
     * since the search) or [MessageLookup.Unreachable] (a flood wait, a server error, a post held
     * back). Null when it cannot be asked (offline, the fixture).
     */
    suspend fun lookup(item: MediaItem): MessageLookup? = null

    /**
     * Whether [item] is still there to open. False only when its message is gone for good; null
     * when that cannot be told (offline, the fixture, an answer that did not come), which opens it
     * as found. An unreachable lookup is not a gone video: its card stays and the page opens.
     */
    suspend fun stillThere(item: MediaItem): Boolean? = when (lookup(item)) {
        is MessageLookup.Found -> true
        is MessageLookup.Gone -> false
        MessageLookup.Unreachable, null -> null
    }

    /** No connection to ask Telegram over. */
    class Offline : java.io.IOException()

    companion object {
        /** How long a tap on a result waits to learn it is still there before the page opens anyway. */
        const val CHECK_MS = 2_000L

        /**
         * The signed in account, through TDLib's `searchMessages`. Only once there is a
         * connection: TDLib holds a search until it can reach Telegram, and offline that left
         * "Searching" spinning with no end and no Retry.
         */
        val Telegram = object : VideoSearchSource {
            override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
                val session = Td.awaitConnectedSessionOrNull() ?: throw Offline()
                val repo = ChatRepository(session.client)
                // Search reads the added chats alone (HX27). Telegram cannot be asked for "these
                // chats only", so with a choice made each chat is searched on its own; with no
                // choice made it is one search over the account, as it has always been.
                val added = com.tmplayer.data.AddedChats.awaitReady()
                return if (added == null) {
                    repo.searchAllChats(query, cursor, filters = filters)
                } else {
                    repo.searchAddedChats(query, added, cursor, filters = filters)
                }
            }

            override suspend fun everyChatPage(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
                val session = Td.awaitConnectedSessionOrNull() ?: throw Offline()
                return ChatRepository(session.client).searchAllChats(query, cursor, filters = filters, everyChat = true)
            }

            override val readsChatsOneByOne: Boolean get() = true

            override suspend fun ready() {
                Td.awaitConnectedSessionOrNull() ?: throw Offline()
            }

            // A flood wait is thrown, not sat out here: the search pauses every chat for it at once.
            override suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors): AllChatsPage? {
                val session = Td.awaitConnectedSessionOrNull() ?: throw Offline()
                return ChatRepository(session.client).searchAddedChat(query, chatId, filters = filters, from = from)
            }

            /**
             * Asked of TDLib's own database first, within [VideoSearchSource.CHECK_MS]: a message
             * the search just listed answers at once, and no wait for a connection.
             */
            override suspend fun lookup(item: MediaItem): MessageLookup =
                Td.lookupMedia(item.chatId, item.messageId, CHECK_MS)
        }
    }
}

/**
 * Where any film or show is looked up by its name (HX41): TMDB through [OnlineMetadata] in the
 * app, a fake in the tests. A metadata question only: it names titles and services, and never
 * fetches, requests or searches for a video anywhere the viewer has not added themselves.
 */
interface TitleSource {
    /** The titles [query] could mean. Never throws: off, no key and offline are answers of their own. */
    suspend fun titles(query: MetaQuery): PosterChoices

    /** Where [title] can be streamed or rented in the viewer's region. Never throws. */
    suspend fun whereToWatch(title: PosterChoice): WhereToWatch

    companion object {
        val Online: TitleSource = OnlineTitles { OnlineMetadata.current }
    }
}

/** [TitleSource.Online]: TMDB through [metadata], and off in the Google Play build ([PlayPolicy]). */
class OnlineTitles(private val metadata: () -> OnlineMetadata?) : TitleSource {
    override suspend fun titles(query: MetaQuery): PosterChoices =
        if (PlayPolicy.storeBuild) PosterChoices.Off else metadata()?.candidates(query) ?: PosterChoices.Off

    override suspend fun whereToWatch(title: PosterChoice): WhereToWatch =
        if (PlayPolicy.storeBuild) WhereToWatch.Off else metadata()?.whereToWatch(title) ?: WhereToWatch.Off
}

/**
 * What a search that matched nothing says first. With no online titles (the default, lookups off,
 * the Play build) it says plainly that the words are not in the viewer's chats, or in the added ones
 * while those alone were searched. With [otherKinds] something did match, under another kind.
 */
fun GlobalSearchState.nothingFoundTitle(s: Strings, otherKinds: Boolean): String = when {
    otherKinds || !(onlyMyChats || titleLookup == TitleLookup.Off) -> s.searchNone(query.text)
    noneAddedNote -> s.searchNoneInAdded(query.text)
    else -> s.searchNoneInChats(query.text)
}

/** How the title lookup above the cards stands (HX41). */
enum class TitleLookup {
    /** Nothing to look up: no words, a quality alone, or no title source. */
    Idle,

    /** Waiting for the typing to settle, or for TMDB. */
    Looking,

    /** TMDB answered; [GlobalSearchState.titleHits] says what. */
    Found,

    /** Lookups are off or there is no key: the search reads the chats alone, and says nothing of it. */
    Off,

    /** Offline or throttled: a quiet line with Try again, the cards unaffected. */
    Unavailable,
}

/** Distinct search failure causes so the screen can tell signed out, timeout and busy apart (T3.53). */
enum class SearchErrorKind { SignedOut, Timeout, Busy, Other }

/** Classifies a search exception into a user-facing cause without leaking raw server text. */
fun classifySearchError(error: Throwable): SearchErrorKind {
    if (error is kotlinx.coroutines.TimeoutCancellationException || error is java.net.SocketTimeoutException || error is java.io.InterruptedIOException) {
        return SearchErrorKind.Timeout
    }
    val msg = error.message.orEmpty().lowercase()
    val code = ERROR_CODE.find(msg)?.groupValues?.get(1)
    return when {
        "auth_key" in msg || "unauthorized" in msg || "session_revoked" in msg || "signed out" in msg || "logged out" in msg || code == "401" -> SearchErrorKind.SignedOut
        "timeout" in msg || "timed out" in msg -> SearchErrorKind.Timeout
        Failures.floodWaitSeconds(error.message) != null || "flood_wait" in msg || "too_many_requests" in msg || code == "429" || "busy" in msg -> SearchErrorKind.Busy
        else -> SearchErrorKind.Other
    }
}

/**
 * An error's status code where a code stands: at the start ("401 UNAUTHORIZED", "429: ..."), in
 * brackets, or after "code", "error" or "http". Never three digits elsewhere in the text, such as
 * a file's size or name.
 */
private val ERROR_CODE = Regex("""(?:^|\[|\b(?:code|error|http)\W{0,3})(\d{3})(?!\d)(?![.,]\d)""")

/** How far the search over the chats has got: what a title with no videos may say of them. */
enum class TitleCheck {
    /** Some part of the search is still running, or waiting out a flood wait to run again. */
    Looking,
    /** It stopped short of every chat or page (scroll reads on, a failure, offline, a filter): "Not found yet". */
    Unfinished,
    /** Every added chat was read, and only those. */
    AddedChats,
    /** Every chat that could be searched was read: "Not in your chats". */
    AllChats,
}

/** The order the titles were first listed in, for one TMDB answer to one set of words. */
data class TitleOrder(val words: String, val titles: List<PosterChoice>, val keys: List<String>)

/** The search across every chat, as the screens draw it. */
data class GlobalSearchState(
    /** What was typed, read: see [GlobalSearch.parse]. */
    val query: SearchQuery = GlobalSearch.parse(""),
    /** Every card found, Telegram's and the local ones, in the order they are listed. */
    val groups: List<ResultGroup> = emptyList(),
    val filters: SearchFilters = SearchFilters(),
    val sort: SearchSort = SearchSort.BestMatch,
    /** The chats the results are in, for their avatars and names. */
    val chats: Map<Long, ChatBrief> = emptyMap(),
    /** Telegram has been asked and has not answered yet. */
    val searching: Boolean = false,
    /**
     * The typing has not settled yet ([GlobalSearchViewModel.type]): Telegram is asked once it
     * does. No spinner meanwhile, and no "Nothing found" either; what was listed stays up.
     */
    val settling: Boolean = false,
    /** The first answer is in but thin, and another page is on its way ("Still searching"). */
    val stillSearching: Boolean = false,
    /** The release spellings of the words are being asked, with the first answer already up (HX98). */
    val askingSpellings: Boolean = false,
    /** The titles' order as first listed, so a title whose videos turn up does not move ([titleHits]). */
    val titleOrder: TitleOrder? = null,
    val loadingMore: Boolean = false,
    /**
     * The next page failed: the list keeps what it has and ends in a Try again row
     * ([GlobalSearchViewModel.retryMore]). Nothing asks again by itself while it is set.
     */
    val moreFailed: Boolean = false,
    /** Telegram has nothing more for this query. */
    val endReached: Boolean = false,
    /**
     * Some of the chosen chats could not be searched (a refusal, a flood wait too long to wait
     * out): the others were, and what they found is listed. Said with a Try again, never as "Nothing found".
     */
    val partial: Boolean = false,
    /** No connection: what is listed is what this device already knew. Asked again on reconnect. */
    val offline: Boolean = false,
    /** Telegram asked to wait: the seconds left before the search asks again by itself. */
    val floodWait: Int = 0,
    /** The search failed, in words; null when it did not. */
    val error: String? = null,
    /** Distinct cause of [error] (signed out, timeout, busy, other), or null when no error. */
    val errorKind: SearchErrorKind? = null,
    /** True when the viewer typed a single non-CJK character: show "Keep typing" rather than an empty state (T3.53). */
    val tooShort: Boolean = false,
    /**
     * Topics of groups whose names answer the words (U14), best first ([TopicSearch.rank]): a
     * group of its own over the videos, "Chat > Topic", the kids lock already applied.
     */
    val topics: List<TopicHit> = emptyList(),
    /** Telegram is being asked for topics, or is about to be once the typing settles. */
    val topicsSearching: Boolean = false,
    /** Every group asked for topics refused, in words; null otherwise. With Try again and Send logs. */
    val topicsError: String? = null,
    /** More groups could have topics than one search asks ([TopicSearch.CHATS_PER_SEARCH]): the heading says so. */
    val topicsPartial: Boolean = false,
    /**
     * The search reads the chats the viewer added (HX62), which is what makes "Search my other
     * chats" worth offering. False when nothing was added yet: every chat is searched, and the
     * screen says so ([GlobalSearchState.everyChatNote]).
     */
    val addedOnly: Boolean = false,
    /**
     * "All chats" is on: every chat counts, so there is nothing to add and no screen offers to
     * (the "Add more chats" button and the note that points to it stay away).
     */
    val allChatsOn: Boolean = false,
    /** The one-off "Search my other chats" is on for these words: the whole account, not the added chats. */
    val everyChat: Boolean = false,
    /** The films and shows TMDB named for the words (HX41), in its ranked order; empty with none. */
    val titles: List<PosterChoice> = emptyList(),
    val titleLookup: TitleLookup = TitleLookup.Idle,
    /** The "Where to watch" sheet: the title it is for, and its answer (null while asking). Null when closed. */
    val watching: Pair<PosterChoice, WhereToWatch?>? = null,
    /**
     * Chosen chats are searched one by one, streamed (2026-12-06): how many have answered so far,
     * of [chatsTotal], for "Searching your chats: 12 of 40". 0 of 0 when the search is one call
     * over the account.
     */
    val chatsRead: Int = 0,
    val chatsTotal: Int = 0,
    /**
     * Chats that did not answer in time ([AddedChatsSearch.CHAT_TIMEOUT_MS]) and were let go: said
     * with Try again, which asks those chats alone. Never "Nothing found" beside it.
     */
    val slowChats: Int = 0,
    /**
     * Chosen chats that refused the search (left, banned, private), counted so the line says how
     * many are left after Try again rather than the same words for ever; 0 when not counted.
     */
    val failedChats: Int = 0,
    /**
     * Up to [SearchSuggestions.MAX] names the viewer already has that answer the
     * words typed (SRCH): recent searches and the titles of videos the app has loaded. Local and
     * instant, never asked of Telegram.
     */
    val suggestions: List<String> = emptyList(),
    /**
     * The cards found in what this device already knew (the local half: chat listings, Continue
     * watching, downloads) that Telegram has not listed yet, by video id.
     */
    val fromRecent: Set<String> = emptySet(),
    /**
     * Opened from the Chats page (T2.4): the Chats group leads the results (over Best match) and
     * the chat-type filter chip stands lit. Cleared when global search opens from elsewhere or
     * Clear filters is pressed.
     */
    val chatsFirst: Boolean = false,
    /** "Search only my chats" is on ([com.tmplayer.online.MetaSettings.searchOnlyMine]). */
    val onlyMyChats: Boolean = true,
    /** The search keeps to this folder's chats ([GlobalSearchViewModel.setFolder]); null searches as usual. */
    val folder: ChatFolderSummary? = null,
    /** The chats the answer is kept to ([GlobalSearchViewModel.setOnlyChats]); null: all of them. */
    val onlyChats: Set<Long>? = null,
    /** The Unread or Archived chip the search was opened from, which [onlyChats] follows; null for none. */
    val chip: ChatFilter? = null,
    /** The title ([PosterChoice.onlineKey]) searched for by name as its card was opened; null when none is. */
    val titleChecking: String? = null,
    /** What those searches found that [groups] does not hold: it counts for the title cards alone, the list stays. */
    val titleExtra: List<ResultGroup> = emptyList(),
    /** The folders the Folder chip offers: those with a chat the viewer may see. */
    val folders: List<ChatFolderSummary> = emptyList(),
    /**
     * One search over the account answered for the folder; "Search the rest" reads its chats one by
     * one ([GlobalSearchViewModel.searchFolderRest]).
     */
    val folderRest: Boolean = false,
) {
    /**
     * "Nothing found" may be said: the list is empty and every chat was read. Never while a chat
     * is still being asked, waited for, failed or let go as slow, nor offline: those say so instead.
     */
    val nothingFound: Boolean get() =
        shown.isEmpty() && !busy && !loadingMore && error == null && !partial && slowChats == 0 && floodWait == 0

    /** While Telegram is still being asked, every card listed came from what this device already knew. */
    val recentOnly: Boolean get() = busy && fromRecent.isNotEmpty() && shown.isNotEmpty() && shown.all { g -> g.copies.all { it.id in fromRecent } }

    /** "Searching your chats: [first] of [second]" while chosen chats are being streamed; null otherwise. */
    val progress: Pair<Int, Int>? get() =
        if (chatsTotal > 0 && (searching || stillSearching || loadingMore)) chatsRead.coerceIn(0, chatsTotal) to chatsTotal else null

    /**
     * The titles over the cards, each with the copies the viewer has (HX41): [GlobalSearch.titles]
     * over every card found, not only the ones the filters let through, so a filter never makes a
     * title "Not in your chats".
     */
    val titleHits: List<TitleHit> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (titles.isEmpty()) return@lazy emptyList()
        val listed = if (titleExtra.isEmpty()) emptySet() else groups.mapTo(HashSet()) { it.key }
        val hits = GlobalSearch.titles(titles, if (titleExtra.isEmpty()) groups else groups + titleExtra.filterNot { it.key in listed }, query)
        val order = titleOrder?.takeIf { it.words == query.server && it.titles == titles } ?: return@lazy hits
        // Listed titles keep their places, newcomers go after them: nothing swaps under a finger or a focused pill.
        val place = order.keys.withIndex().associate { it.value to it.index }
        hits.sortedBy { place[it.title.onlineKey] ?: Int.MAX_VALUE }
    }

    /** What a title with no videos may say ([TitleCheck]). */
    val titleCheck: TitleCheck get() = when {
        searching || settling || stillSearching || askingSpellings || loadingMore || floodWait > 0 -> TitleCheck.Looking
        !endReached || offline || error != null || partial || slowChats > 0 || moreFailed || folder != null || folderRest ||
            filters.chatType != SearchChatType.All || !filters.includeArchived -> TitleCheck.Unfinished
        addedOnly && !everyChat -> TitleCheck.AddedChats
        else -> TitleCheck.AllChats
    }

    /** [titleCheck] for one card: looking while its own title is searched for. */
    fun checkOf(hit: TitleHit): TitleCheck = if (titleChecking == hit.title.onlineKey) TitleCheck.Looking else titleCheck

    /** The dialog over [title], which has no videos listed, while the chats are still searched for it. */
    fun lookingFor(title: PosterChoice): Boolean =
        (titleCheck == TitleCheck.Looking || titleChecking == title.onlineKey) &&
            titleHits.firstOrNull { it.title == title }?.notInChats != false

    /**
     * "Not in your chats": TMDB named the title and nothing found carries it. Only once the
     * search has finished ([titleCheck]), so it never shows while the chats are still being read.
     */
    val notInChats: Boolean get() = (titleCheck == TitleCheck.AllChats || titleCheck == TitleCheck.AddedChats) && GlobalSearch.notInChats(titleHits)

    /** How many videos in how many chats the list holds, for the count line; null for an empty list. */
    val tally: GlobalSearch.Tally? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (shown.isEmpty()) null else GlobalSearch.tally(shown)
    }

    /** "Search my other chats" is on offer: the search is of the added chats and has not yet gone further. */
    val canSearchOthers: Boolean get() = addedOnly && !everyChat && !query.isEmpty && !offline

    /**
     * "Only the chats you added are searched ... or search your other chats this once": said under
     * Nothing found only while that is true, never after the other chats were searched too.
     */
    val noneAddedNote: Boolean get() = addedOnly && !everyChat

    /** The search covered every chat because none was added yet: said above the results, with the way to choose. */
    val everyChatNote: Boolean get() = folder == null && !addedOnly && !allChatsOn && !everyChat && !query.isEmpty && groups.isNotEmpty()

    /** "Add more chats" is worth offering: not while every chat already counts. */
    val canAddChats: Boolean get() = !allChatsOn

    /** What makes the listing another list, whose next pages get a fresh cap ([com.tmplayer.ui.components.IdleLoads]). */
    val idleList: Any get() = listOf(query.server, filters, folder?.id, onlyChats)

    /** What the list shows: [groups] through the filters, the kids lock already applied. */
    val shown: List<ResultGroup> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val found = GlobalSearch.filter(groups, filters, query)
        val only = onlyChats ?: return@lazy found
        found.mapNotNull { group ->
            val inside = group.copies.filter { it.chatId in only }
            when (inside.size) {
                0 -> null
                group.copies.size -> group
                else -> group.copy(copies = inside)
            }
        }
    }

    /** For an empty list: which filters hide what was found. */
    val hiddenBy: List<HidingFilter> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (shown.isNotEmpty() || searching || settling) emptyList() else GlobalSearch.hiddenBy(groups, filters, query)
    }

    val busy: Boolean get() = searching || stillSearching || settling
}

/**
 * The search across every chat (CP73), shared by the phone, the television and the desktop.
 *
 * Each change of the text matches at once what the app already knows ([GlobalSearch.localVideos]:
 * chat listings, Continue watching, downloads) and asks Telegram once the typing has settled for
 * [settleMs], or at once on the keyboard's search key ([submit]). Meanwhile what was listed and
 * still matches stays up ([GlobalSearchState.settling]), and the spinner shows only once Telegram
 * is actually asked. Pages arrive merged into the
 * same cards by message id, so a video found both ways is listed once. The first answer keeps
 * asking until it has [GlobalSearch.FIRST_GROUPS] cards or has asked [GlobalSearch.FIRST_PAGES]
 * times, and a query of several words that found nothing tries its underscored and dotted
 * spellings, then its longest word.
 *
 * Changing a filter that only screens the answer, or the sort, never asks Telegram again; the
 * chat type and the archive switch do.
 */
class GlobalSearchViewModel(
    private val source: VideoSearchSource = VideoSearchSource.Telegram,
    /** Told about a search worth remembering: see [remember]. */
    private val onSearched: (suspend (String) -> Unit)? = null,
    /** What the app already knows, for the local half: chat listings, Continue watching, downloads. */
    private val known: () -> List<MediaItem> = { KnownMedia.all() },
    private val settleMs: Long = SETTLE_MS,
    private val rememberMs: Long = REMEMBER_MS,
    /** What makes two results one card: see [SearchIdentity]. */
    private val identity: SearchIdentity = SearchIdentity.Default,
    /** Where topics are found by their names (U14); none for a fixture that does not offer it. */
    private val topicSource: TopicSource? = if (source === VideoSearchSource.Telegram) TopicSource.Telegram else null,
    /** The chats search may list: the kids lock and the added chats ([ChatGate.browsing]); a test's own. */
    private val gate: StateFlow<Set<Long>?> = ChatGate.browsing,
    /** The kids lock alone, for the one-off search of the viewer's other chats ([searchOtherChats]). */
    private val wholeGate: StateFlow<Set<Long>?> = ChatGate.allowed,
    /** The viewer's answer to the picker: whether search reads the added chats alone. */
    private val choice: StateFlow<com.tmplayer.data.AddedChoice> = com.tmplayer.data.AddedChats.choice,
    /**
     * Where Telegram's pages are kept by query ([PageQueries]), so searching the same words again
     * lists them at once and asks again only once they are [PageQueries.SEARCH_STALE_MS] old.
     * Telegram's own source only: a fixture's pages (the promo build, the tests) are not kept.
     */
    private val cache: QueryCache? = if (source === VideoSearchSource.Telegram) PageQueries.cache else null,
    /**
     * Where the local half, the merging and the ranking run: they read every known video's name,
     * and on the main thread each letter typed on a phone waited for them (2026-10-23).
     */
    private val work: CoroutineDispatcher = Dispatchers.Default,
    /** Where any film or show is looked up by name (HX41); none for a fixture that does not offer it. */
    private val titleSource: TitleSource? = if (source === VideoSearchSource.Telegram) TitleSource.Online else null,
    /** The folders and their chats, for the search inside one. */
    private val folderBook: StateFlow<FolderBook> = FolderBooks.book,
    /** Folders the viewer hid: never offered, never searched in. The one place they are left out. */
    private val hiddenFolders: () -> Set<Int> = { HiddenFolders.ids },
    /**
     * The videos kept from earlier runs ([LibraryIndex.search]): query, whether every chat is
     * searched, and the ids already found in [known]. None for a fixture.
     */
    private val kept: suspend (SearchQuery, Boolean, Set<String>) -> List<MediaItem> =
        if (source === VideoSearchSource.Telegram) LibraryIndex::search else { _, _, _ -> emptyList() },
    /** Told a kept video's message is gone, so it is not listed again. */
    private val forgetKept: (MediaItem) -> Unit = { LibraryIndex.remove(it.chatId, listOf(it.messageId)) },
) : ViewModel(com.tmplayer.platform.JobFailures.viewModelScope("GlobalSearch")) {

    /** Telegram's pages for one query, as the [cache] keeps them: before the kids lock and hidden chats. */
    private data class Answer(
        val serverQuery: String,
        val pages: List<AllChatsPage>,
        val cursor: AllChatsCursor,
        /** The chosen chats in the order they were streamed, which the cursor counts in; empty for the window search. */
        val order: List<Long> = emptyList(),
    )

    /** The local half of a search, its cost noted once for the TV round. */
    private suspend fun searchLocal(query: SearchQuery, allowed: Set<Long>?): List<MediaItem> {
        val videos = known() + alsoKnown
        val start = TimeSource.Monotonic.markNow()
        val found = GlobalSearch.localVideos(videos, query, allowed, ::onlineNames)
        val older = screenKept(
            quietly { kept(query, everyChat, videos.mapTo(HashSet()) { it.id }) }
                .orEmpty().filter { KidsLock.allows(allowed, it.chatId) },
        )
        PerfLog.note("search local ${videos.size} videos and ${older.size} kept, ${start.elapsedNow().inWholeMilliseconds} ms")
        return found + older
    }

    /**
     * The kept index knows nothing of a video's chat, so under a chat type, without the archive or
     * inside a folder only those of a chat on the loaded list ([chatList]) that fits are listed.
     */
    private fun screenKept(found: List<MediaItem>): List<MediaItem> {
        if (found.isEmpty()) return found
        val filters = serving(_state.value.filters)
        val folder = folderId?.let { folderChats().toHashSet() }
        val inFolder = if (folder == null) found else found.filter { it.chatId in folder }
        if (filters.chatType == SearchChatType.All && filters.includeArchived) return inFolder
        val chats = chatList.associateBy { it.id }
        return inFolder.filter { item ->
            val chat = chats[item.chatId] ?: return@filter false
            (filters.includeArchived || !chat.isArchived) && filters.chatType.takes(chat.kind)
        }
    }

    /** The kept file is read at the first letter typed, so it costs a start nothing. */
    private var warmed = false

    private fun warmKept() {
        if (warmed || source !== VideoSearchSource.Telegram) return
        warmed = true
        viewModelScope.launch { quietly { LibraryIndex.warmSearch() } }
    }

    private var resolveJob: Job? = null

    /**
     * The first cards known from the kept index alone have their messages looked up, so they get
     * their pictures and can be played and saved; a deleted one leaves the list. After the typing
     * [settle], and it stops once Telegram does not answer.
     */
    private fun resolveKept(settle: Long) {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            delay(settle)
            var silent = 0
            val stubs = _state.value.groups.asSequence().flatMap { it.copies }.filter { it.isStub }.take(RESOLVE_MAX).toList()
            for (stub in stubs) {
                if (resolve(stub)?.isStub != true) continue
                if (++silent == RESOLVE_GIVE_UP) return@launch
            }
        }
    }

    /**
     * [item] as Telegram has it now, put in its card's place; [item] itself when Telegram cannot
     * say, and null when its message is gone, which takes it off the list.
     */
    suspend fun resolve(item: MediaItem): MediaItem? {
        if (!item.isStub) return item
        val whose = com.tmplayer.data.Accounts.stamp
        return when (val answer = quietly { source.lookup(item) }) {
            is MessageLookup.Found -> answer.item.also { found ->
                if (whose != com.tmplayer.data.Accounts.stamp || !KidsLock.allows(activeGate(), found.chatId)) return item
                KnownMedia.note(listOf(found), whose)
                fun swap(list: List<MediaItem>) = list.map { if (it.id == item.id && it.isStub) found else it }
                localNow = swap(localNow)
                _state.update { s ->
                    fun swapped(cards: List<ResultGroup>) = cards.map { g ->
                        if (g.copies.none { it.id == item.id && it.isStub }) g else g.copy(copies = swap(g.copies))
                    }
                    s.copy(groups = swapped(s.groups), titleExtra = swapped(s.titleExtra))
                }
            }
            is MessageLookup.Gone -> {
                drop(item)
                null
            }
            else -> item
        }
    }

    /**
     * The videos of a card held for its menu, looked up: one past the first [RESOLVE_MAX] of the
     * list has no file yet, and its menu could neither draw nor save it.
     */
    fun resolveCard(group: ResultGroup) {
        val stubs = group.copies.filter { it.isStub }.take(RESOLVE_MAX)
        if (stubs.isEmpty()) return
        viewModelScope.launch {
            var silent = 0
            for (stub in stubs) {
                if (resolve(stub)?.isStub != true) continue
                if (++silent == RESOLVE_GIVE_UP) return@launch
            }
        }
    }

    /** A video known only from the kept index: no file to draw or play yet. */
    private val MediaItem.isStub: Boolean get() = fileId == 0 && !onDevice

    private fun keyOf(query: SearchQuery, filters: SearchFilters) =
        QueryKey.Search(query.server, "${filters.serverSide.first}:${filters.serverSide.second}${if (everyChat) ":every" else ""}${addedScope()}")

    /** The chosen chats, as part of a kept answer's key: another set of chats is another answer. */
    private fun addedScope(): String = pickedIds(choice.value)?.let { ":added=${it.sorted().hashCode()}" }.orEmpty() +
        folderId?.let { ":folder=$it" }.orEmpty()

    /** The chats searched under [answer], folders added whole included; null: every chat. */
    private fun pickedIds(answer: com.tmplayer.data.AddedChoice): Set<Long>? =
        if (answer.mode != com.tmplayer.data.AddedMode.Picked) null
        else com.tmplayer.data.AddedChats.withFolders(answer).mapTo(LinkedHashSet()) { it.id }

    /** The folder searched in, null for none, and whether its chats are now being read one by one. */
    @Volatile
    private var folderId: Int? = null

    @Volatile
    private var folderWalk = false

    private fun shownFolder(id: Int): BookFolder? = folderBook.value.folder(id)?.takeIf { it.id !in hiddenFolders() }

    /** The searched folder's chats the viewer may see: the folder, inside the kids lock and the added chats. */
    private fun folderChats(): List<Long> {
        val allowed = gate.value
        return folderId?.let { shownFolder(it)?.members }.orEmpty().filter { KidsLock.allows(allowed, it) }
    }

    private fun folderChoices(): List<ChatFolderSummary> {
        val allowed = gate.value
        return folderBook.value.folders
            .filter { folder -> shownFolder(folder.id) != null && folder.members.orEmpty().any { KidsLock.allows(allowed, it) } }
            .map { it.info }
    }

    private fun folderInfo(): ChatFolderSummary? = folderId?.let { shownFolder(it)?.info }

    /** A folder holds archived chats too. */
    private fun serving(filters: SearchFilters): SearchFilters =
        if (folderId == null) filters else filters.copy(includeArchived = true)

    /**
     * Keeps the search to folder [id]'s chats, or with null to the usual ones again, and searches the
     * words on screen anew.
     */
    fun setFolder(id: Int?) {
        val next = id?.takeIf { shownFolder(it) != null }
        if (next == folderId) return
        folderId = next
        folderWalk = false
        everyChat = false
        // Cards of the old scope must not stand under the new one, not even for a moment.
        _state.update { it.copy(folder = folderInfo(), folderRest = false, groups = emptyList(), topics = emptyList(), suggestions = emptyList()) }
        val text = _state.value.query.text
        if (_state.value.query.isEmpty) return
        startVideos(text, settle = 0, force = true)
        findTopics(GlobalSearch.clean(text), settle = 0, force = true)
    }

    /** The Unread or Archived chip's cross: every chat's videos again. */
    fun clearChip() {
        if (_state.value.chip == null) return
        if (archivedWasOff) {
            archivedWasOff = false
            applyFilters(_state.value.filters.copy(includeArchived = false))
        }
        _state.update { it.copy(chip = null, onlyChats = null) }
    }

    /** Screens the answer down to [ids]' videos, asking Telegram nothing; null lifts it. */
    fun setOnlyChats(ids: Set<Long>?) {
        _state.update { if (it.onlyChats == ids) it else it.copy(onlyChats = ids) }
    }

    /** "Search the rest of" the folder: its chats one by one, added to what the one search found. */
    fun searchFolderRest() {
        val now = _state.value
        if (folderId == null || !now.folderRest || now.busy || !source.readsChatsOneByOne) return
        folderWalk = true
        order = folderChats()
        cursor = AllChatsCursor()
        missedFailed = emptyList()
        missedSlow = emptyList()
        stalled.clear()
        job?.cancel()
        _state.update { it.copy(folderRest = false, stillSearching = true, endReached = false, chatsRead = 0, chatsTotal = order.size) }
        job = viewModelScope.launch {
            try {
                source.ready()
                val round = streamRound(now.query, serving(now.filters), order, untilEnough = true)
                cursor = cursorAfter(0, round.read)
                _state.update { it.copy(stillSearching = false, endReached = cursor.done) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: VideoSearchSource.Offline) {
                _state.update { it.copy(stillSearching = false, offline = true) }
            } catch (e: Exception) {
                _state.update { it.copy(stillSearching = false, error = Failures.humanise(e), errorKind = classifySearchError(e)) }
            }
        }
    }

    /** A first page, kept as the start of a fresh answer for [query]. */
    private fun keepFirst(query: SearchQuery, filters: SearchFilters, page: AllChatsPage) {
        // A page that missed chats is not kept: Try again must ask again, not list it back.
        // A folder's chats change under it, so its answers are not kept either.
        if (page.failedChats > 0 || folderId != null) return
        val cache = cache ?: return
        cache.put(keyOf(query, filters), Answer(serverQuery, listOf(page), page.cursor, order))
        // The last [KEPT_QUERIES] searches are kept, the least recently used going first.
        val searches = cache.keys().filterIsInstance<QueryKey.Search>()
        if (searches.size > KEPT_QUERIES) {
            val drop = searches.dropLast(KEPT_QUERIES).toHashSet()
            cache.remove { it in drop }
        }
    }

    /**
     * The cards of a kept answer for words the new ones start with ("res" for "resi", "harbour"
     * for "harbour lights"), in the same chats with the same filters, to narrow on this device
     * while Telegram answers the new words. Empty when nothing like it is kept.
     */
    private fun refinable(query: SearchQuery, filters: SearchFilters): List<MediaItem> {
        val cache = cache ?: return emptyList()
        val key = keyOf(query, filters)
        val base = cache.keys().asSequence().filterIsInstance<QueryKey.Search>()
            .filter { it.scope == key.scope && it.query.length in 2 until key.query.length && key.query.startsWith(it.query, ignoreCase = true) }
            .maxByOrNull { it.query.length } ?: return emptyList()
        return cache.data<Answer>(base)?.pages?.flatMap { it.items }.orEmpty()
    }

    /** A further page, appended to the answer kept for [query] while it is still there. */
    private fun keepNext(query: SearchQuery, filters: SearchFilters, page: AllChatsPage) {
        if (page.failedChats > 0 || folderId != null) return
        cache?.update<Answer>(keyOf(query, filters)) { it?.copy(pages = it.pages + page, cursor = page.cursor) }
    }

    /** A page of another spelling (HX98), kept with the answer for [query] while its cursor stays the words' own. */
    private fun keepBeside(query: SearchQuery, filters: SearchFilters, page: AllChatsPage) {
        cache?.update<Answer>(keyOf(query, filters)) { it?.copy(pages = it.pages + page) }
    }

    private val _state = MutableStateFlow(GlobalSearchState())
    val state: StateFlow<GlobalSearchState> = _state.asStateFlow()

    init {
        // The titles' places are those they were first listed in ([GlobalSearchState.titleHits]).
        viewModelScope.launch {
            _state.collect { s ->
                if (s.titles.isEmpty()) return@collect
                val order = TitleOrder(s.query.server, s.titles, s.titleHits.map { it.title.onlineKey })
                if (order != s.titleOrder) _state.compareAndSet(s, s.copy(titleOrder = order))
            }
        }
    }

    /**
     * Videos the screen holds that [known] does not: Continue watching, Watch later, downloads.
     * Set by the screen as those lists change; read on each keystroke.
     */
    @Volatile
    var alsoKnown: List<MediaItem> = emptyList()

    /**
     * The chat list as the screen holds it, in its order: which groups the topic search may ask
     * ([TopicSearch.candidates]). Set by the screen as the list changes; only loaded chats are
     * ever asked, so a very large account searches the topics of the chats it has loaded.
     */
    @Volatile
    var chatList: List<ChatSummary> = emptyList()

    /** The viewer's recent searches, for the suggestions as they type; empty under the kids lock. Set by the screen. */
    @Volatile
    var recentSearches: List<String> = emptyList()

    /**
     * Told the filters each time the viewer changes them ([setFilters]), so the screen keeps them
     * in this device's settings; not told when [restoreFilters] puts kept ones back or when
     * [setChatsFirst] applies a temporary Chats-page scope.
     */
    var onFiltersChanged: ((SearchFilters) -> Unit)? = null

    /**
     * The viewer's own [SearchFilters.chatType] before [setChatsFirst] temporarily scoped search
     * to a Chats-page chip; restored when leaving that scope unless the viewer explicitly changed
     * [SearchFilters.chatType] or cleared filters inside search.
     */
    private var priorChatType: SearchChatType? = null

    /** The viewer had archived chats left out before the Archived chip put them back in. */
    private var archivedWasOff = false

    /** The viewer's persisted filters, without any temporary [setChatsFirst] chat-type override. */
    val persistedFilters: SearchFilters
        get() {
            val now = _state.value.filters
            val own = priorChatType?.let { now.copy(chatType = it) } ?: now
            return if (archivedWasOff) own.copy(includeArchived = false) else own
        }

    private var suggestJob: Job? = null

    /** What [knownTitles] were worked out from: the list (by size and ends) and the kids lock then. */
    private data class TitlesKey(val size: Int, val first: String?, val last: String?, val gate: Set<Long>?)

    /** The titles of [known] and [alsoKnown] for the suggestions, worked out once per list and lock ([TitlesKey]). */
    @Volatile
    private var titleCache: Pair<TitlesKey, List<String>>? = null

    /**
     * The names the suggestions are drawn from, through the kids lock as it is now (the same check
     * the cards take): a locked chat's titles are never suggested, and a lock coming on or off
     * works them out again rather than serving the ones from before.
     */
    private fun knownTitles(): List<String> {
        val allowed = activeGate()
        val items = known() + alsoKnown
        val key = TitlesKey(items.size, items.firstOrNull()?.id, items.lastOrNull()?.id, allowed)
        titleCache?.let { (k, titles) -> if (k == key) return titles }
        val titles = items.asSequence()
            .filter { KidsLock.allows(allowed, it.chatId) }
            .map { item -> GlobalSearch.showOf(item) ?: SeriesShelf.tileTitle(item) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(SearchSuggestions.MAX_CANDIDATES)
            .toList()
        titleCache = key to titles
        return titles
    }

    /** The suggestions for [text], off the main thread; a newer letter cancels the older ask. */
    private fun suggest(text: String) {
        suggestJob?.cancel()
        if (!GlobalSearch.searchable(GlobalSearch.clean(text))) {
            if (_state.value.suggestions.isNotEmpty()) _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        val recent = recentSearches
        suggestJob = viewModelScope.launch {
            val found = try {
                withContext(work) { SearchSuggestions.suggest(text, knownTitles(), recent) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _state.update { it.copy(suggestions = found) }
        }
    }

    private var topicJob: Job? = null

    /** The words the topics on screen answer (or are being found for); blank for none. */
    private var topicWords = ""

    /** Whether each chat has topics, as [TopicSource.isForum] said this run, so a chat is looked at once. */
    private val forums = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

    /**
     * The viewer's preferred audio language as a two letter code, which leads the copies of a
     * video whose names carry it (EG-F5). Set by the screen from the track preferences.
     */
    @Volatile
    var audioLanguage: String? = null

    /** The cards' copy order: [identity], led by [audioLanguage] where there is one. */
    private val identityNow: SearchIdentity get() = SearchIdentity.preferring(identity, audioLanguage)

    /** "Search my other chats" is on, for the words in [everyChatWords] only (HX62: never the default). */
    @Volatile
    private var everyChat = false
    private var everyChatWords = ""

    /** The chats the cards may come from: the added chats under the kids lock, the lock alone for the one-off. */
    private fun activeGate(): Set<Long>? = when {
        folderId != null -> folderChats().toSet()
        everyChat -> wholeGate.value
        else -> gate.value
    }

    private suspend fun fetch(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
        if (folderId == null) return if (everyChat) source.everyChatPage(query, cursor, filters) else source.page(query, cursor, filters)
        // Telegram cannot search a folder: one search over the account, kept to the folder's chats.
        val page = source.everyChatPage(query, cursor, serving(filters))
        val members = activeGate()
        return page.copy(items = page.items.filter { KidsLock.allows(members, it.chatId) })
    }

    /** Search reads chosen chats one window of them at a time ([ChatRepository.searchAddedChats]): a page is some chats, not the account. */
    private fun windowed(): Boolean = folderId == null && !everyChat && addedOnlyNow()

    /**
     * One page of a window of chosen chats for [query]. A window that found nothing is asked the
     * other spellings too (the longest word alone, and for the first window the words joined by
     * dots and underscores): Telegram matches whole words, so "harbour notes" misses
     * "Harbour.Notes.S02E01" in whichever chat it is. What a spelling found is held to the whole
     * query, so the page never lists what the typed words do not name.
     */
    private suspend fun fetchWindow(query: SearchQuery, from: AllChatsCursor, filters: SearchFilters): AllChatsPage {
        val page = fetch(query.server, from, filters)
        if (page.items.isNotEmpty()) return page
        val spellings = (if (from.chatsSearched == 0) GlobalSearch.variants(query.server) else emptyList()) +
            listOfNotNull(com.tmplayer.data.AllChatsSearch.fallbackQuery(query.server))
        var failed = page.failedChats
        for (spelling in spellings) {
            val retry = fetch(spelling, from, filters)
            failed = maxOf(failed, retry.failedChats)
            val kept = withContext(work) { retry.items.filter { GlobalSearch.matchesLocally(it, query, onlineNames(it)) } }
            if (kept.isNotEmpty()) return retry.copy(items = kept, failedChats = failed)
        }
        return page.copy(failedChats = failed)
    }

    /** Notes that [page] missed chats, for the line that says so. */
    private fun noteFailed(page: AllChatsPage) {
        if (page.failedChats > 0) _state.update { it.copy(partial = true, failedChats = it.failedChats + page.failedChats) }
    }

    // ---- chosen chats, streamed (2026-12-06: "it does not appear, and after a few seconds it shows") ----
    //
    // The window search read eight chats three at a time, each three waiting for its slowest,
    // and listed nothing until all eight had answered; a window that found nothing asked every
    // other spelling one after another before the next window. With 400 ms a chat a video in the
    // 30th chat showed after 5 s, and one found by its longest word after 12 s (SearchSpeedTest).
    // Now [AddedChatsSearch.AT_ONCE] chats are asked at a time, a free place takes the next chat,
    // each chat's cards are listed the moment it answers, a chat's other spellings are asked side
    // by side, and a chat that does not answer in [AddedChatsSearch.CHAT_TIMEOUT_MS] is let go.

    /** Chosen chats are streamed one by one: the viewer picked chats and the source can read one alone. */
    private fun streaming(): Boolean = (windowed() || folderWalk) && source.readsChatsOneByOne

    /** The chosen chats of the search on screen, in the order they are read, which the cursor counts in. */
    private var order: List<Long> = emptyList()

    /** Chats of the search on screen that failed or were slow: what Try again asks ([retry]). */
    private var missedFailed: List<Long> = emptyList()
    private var missedSlow: List<Long> = emptyList()

    /** Where a chat that failed or was slow on a further page stood, for Try again. */
    private val stalled = HashMap<Long, MediaCursors>()

    /**
     * The chosen chats in the order they are read: the most recently active first (the chat
     * list's order, when the screen has it), then by name, under the kids lock.
     */
    private fun chosenOrder(): List<Long> {
        val allowed = activeGate()
        val rank = HashMap<Long, Int>()
        chatList.forEachIndexed { index, chat -> val _ = rank.putIfAbsent(chat.id, index) }
        return com.tmplayer.data.AddedChats.withFolders(choice.value).asSequence()
            .filter { KidsLock.allows(allowed, it.id) }
            .distinctBy { it.id }
            .sortedWith(compareBy<AddedChat>({ rank[it.id] ?: Int.MAX_VALUE }, { it.title.lowercase() }))
            .map { it.id }
            .toList()
    }

    /**
     * One chosen chat's answer for [query]. Words Telegram may not match as typed (several words:
     * it matches whole words, and "Harbour.Notes.S02E01" is one) are asked in their other
     * spellings beside the typed ones, not after them: the longest word alone, and for the first
     * chats read the words joined by dots and underscores, held to the whole query. The typed
     * words' answer wins when it has anything; a chat that found nothing costs no extra round trip.
     * The same calls as asking the spellings only after an empty answer, which is most chats.
     * A further page ([from]) is asked in the typed words alone: a chat answered by another
     * spelling is read on only where the typed words had more.
     */
    private suspend fun askChat(query: SearchQuery, chatId: Long, filters: SearchFilters, allSpellings: Boolean, from: MediaCursors?): AllChatsPage? {
        if (from != null) return source.chatPage(query.server, chatId, filters, from)
        val spellings = (if (allSpellings) GlobalSearch.variants(query.server) else emptyList()) +
            listOfNotNull(AllChatsSearch.fallbackQuery(query.server))
        if (spellings.isEmpty()) return source.chatPage(query.server, chatId, filters)
        return coroutineScope {
            val others = spellings.map { spelling -> async { quietly { source.chatPage(spelling, chatId, filters) } } }
            val page = source.chatPage(query.server, chatId, filters)
            if (page == null || page.items.isNotEmpty()) {
                others.forEach { it.cancel() }
                return@coroutineScope page
            }
            for (answer in others.awaitAll()) {
                if (answer == null) continue
                val kept = withContext(work) { answer.items.filter { GlobalSearch.matchesLocally(it, query, onlineNames(it)) } }
                if (kept.isNotEmpty()) return@coroutineScope answer.copy(items = kept, next = page.next)
            }
            page
        }
    }

    /** [block], or null for anything it throws but a cancellation. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** What one streamed round found, as one page for the kept answer, and how it ended. */
    private class Round(val page: AllChatsPage, val read: AddedChatsSearch.Streamed)

    /**
     * [chats] streamed into the cards for [query]: each chat's cards merged in as it answers
     * (appended after what is listed, never reordering it), [GlobalSearchState.chatsRead] counted
     * up. With [untilEnough] no new chat is taken once the round has [GlobalSearch.FIRST_GROUPS]
     * new cards, or has read [ROUND_CHATS] chats with something listed; scrolling on reads the
     * next ones ([loadMore]). Every chat failing (none slow, nothing listed) throws the first
     * refusal, so the screen says the search failed rather than "Nothing found".
     */
    private suspend fun streamRound(query: SearchQuery, filters: SearchFilters, chats: List<Long>, untilEnough: Boolean, first: Boolean = false): Round {
        val spellAll = order.take(AllChatsSearch.CHATS_PER_PAGE).toHashSet()
        val cardsBefore = _state.value.shown.size
        val readNow = java.util.concurrent.atomic.AtomicInteger()
        val found = java.util.Collections.synchronizedList(ArrayList<MediaItem>())
        val briefs = java.util.concurrent.ConcurrentHashMap<Long, ChatBrief>()
        val read = AddedChatsSearch.stream(
            chats,
            fatal = { it is VideoSearchSource.Offline },
            enough = {
                val cards = _state.value.shown.size
                untilEnough && (cards - cardsBefore >= GlobalSearch.FIRST_GROUPS || (cards > 0 && readNow.get() >= ROUND_CHATS))
            },
            onWait = { seconds -> _state.update { it.copy(floodWait = seconds) } },
            ask = { chatId -> askChat(query, chatId, filters, chatId in spellAll, cursor.open[chatId] ?: stalled[chatId]) },
            onDone = { chatId, page ->
                readNow.incrementAndGet()
                // A chat read before is not counted again. One with more goes to the back of the
                // turn; one that failed further on waits for Try again, not for the next scroll.
                val had = cursor.open[chatId]
                val counted = if (had == null && chatId !in stalled) 1 else 0
                val next = page?.next
                val rest = cursor.open - chatId
                cursor = cursor.copy(open = if (next == null) rest else rest + (chatId to next))
                if (page == null && had != null) stalled[chatId] = had else if (page != null) stalled.remove(chatId)
                // The kids lock again, as it is now: a chat locked while the search ran lists nothing.
                val allowedNow = activeGate()
                val items = page?.items?.filter { KidsLock.allows(allowedNow, it.chatId) }.orEmpty()
                if (page != null && items.isNotEmpty()) {
                    found += items
                    page.chats.forEach { briefs[it.id] = it }
                    absorb(page.copy(items = items), keepTo = query)
                }
                _state.update { s ->
                    val listed = s.shown.isNotEmpty()
                    // The first round turns "searching" (skeletons) into "still searching" (a thin
                    // bar over the cards) once anything is listed; a later round keeps its own flag.
                    if (first) {
                        s.copy(chatsRead = s.chatsRead + counted, searching = s.searching && !listed, stillSearching = s.stillSearching || listed)
                    } else {
                        s.copy(chatsRead = s.chatsRead + counted)
                    }
                }
            },
        )
        missedFailed = missedFailed + read.failed
        missedSlow = missedSlow + read.slow
        _state.update { it.copy(slowChats = missedSlow.distinct().size, partial = missedFailed.isNotEmpty(), failedChats = missedFailed.distinct().size, floodWait = 0) }
        val first = read.firstError
        if (read.answered == 0 && first != null && read.slow.isEmpty() && _state.value.shown.isEmpty()) throw first
        val page = AllChatsPage(
            items = found.toList(),
            cursor = AllChatsCursor(),
            chats = briefs.values.toList(),
            failedChats = read.failed.size + read.slow.size,
        )
        return Round(page, read)
    }

    /** The chats whose next page is read now, in turn; one locked since it was read is let go. */
    private fun nextTurn(): List<Long> {
        val allowed = activeGate()
        cursor = cursor.copy(open = cursor.open.filterKeys { KidsLock.allows(allowed, it) })
        return cursor.open.keys.take(ChatRepository.CHATS_AT_ONCE)
    }

    /** The cursor after [read] took chats from [from] on in [order]. */
    private fun cursorAfter(from: Int, read: AddedChatsSearch.Streamed): AllChatsCursor {
        val reached = (from + read.next).coerceAtMost(order.size)
        val done = reached >= order.size
        return cursor.copy(chatsSearched = reached, videoDone = done, documentDone = done)
    }

    /** Try again after some chats failed or were slow: those chats alone, appended to what is listed. */
    private fun retryMissed() {
        val chats = (missedFailed + missedSlow).distinct()
        val now = _state.value
        missedFailed = emptyList()
        missedSlow = emptyList()
        job?.cancel()
        // A page being read when Try again was pressed is let go with the job: its spinner goes
        // too, or "Searching your chats" stood over the list for good (2026-12-06).
        _state.update {
            it.copy(
                stillSearching = true, loadingMore = false, partial = false, slowChats = 0, failedChats = 0,
                chatsRead = (it.chatsRead - chats.count { chat -> chat !in stalled }).coerceAtLeast(0),
            )
        }
        job = viewModelScope.launch {
            try {
                source.ready()
                val round = streamRound(now.query, serving(now.filters), chats, untilEnough = false)
                keepNext(now.query, now.filters, round.page.copy(cursor = cursor))
                _state.update { it.copy(stillSearching = false, endReached = cursor.done) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: VideoSearchSource.Offline) {
                missedFailed = chats
                _state.update { it.copy(stillSearching = false, offline = true) }
            } catch (_: Exception) {
                missedFailed = chats
                _state.update { it.copy(stillSearching = false, partial = true, failedChats = chats.size) }
            }
        }
    }

    private var job: Job? = null
    private var localJob: Job? = null
    private var rememberJob: Job? = null
    private var cursor = AllChatsCursor()

    /** What Telegram is being asked: the query, or the spelling of it that found something. */
    private var serverQuery = ""

    /**
     * The words Telegram has been asked for and is answering, or has answered without a failure,
     * for the query on screen; empty when it has not been asked. What keeps the same words from
     * being asked twice: see [submit] and [start].
     */
    private var asked = ""

    /** What the app already knew that answers the query on screen: the local half of [start]. */
    private var localNow: List<MediaItem> = emptyList()

    /**
     * The chats and filters Telegram was last asked over ([keyOf]'s scope); null before the first
     * search. Cards are carried from one set of words to the next only within the same scope: a
     * new chat type or another set of chats starts from the local half.
     */
    private var lastScope: String? = null

    init {
        // A chat added or removed while words are searched: the chats read so far, the pages kept
        // and the cursor (a count of chats) are of the old set, so the words are searched again.
        viewModelScope.launch {
            var seen = pickedIds(choice.value)
            combine(choice, com.tmplayer.data.AddedChats.ids) { answer, _ -> pickedIds(answer) }.collect { now ->
                if (now == seen) return@collect
                seen = now
                val text = _state.value.query.text
                if (!_state.value.query.isEmpty) startVideos(text, settle = 0, force = true)
            }
        }
        // A folder renamed, emptied or deleted in Telegram, or hidden here, while it is searched.
        viewModelScope.launch {
            var seen = folderChats()
            combine(folderBook, snapshotFlow { hiddenFolders() }) { _, _ -> }.collect {
                val gone = folderId?.let { shownFolder(it) == null } == true
                if (gone) setFolder(null)
                _state.update { it.copy(folder = folderInfo(), folders = folderChoices()) }
                val now = folderChats()
                if (!gone && folderId != null && now != seen && !_state.value.query.isEmpty) startVideos(_state.value.query.text, settle = 0, force = true)
                seen = now
            }
        }
        // The kids lock coming on, or a chat removed in the picker, while results are listed
        // takes its chats out of them at once.
        viewModelScope.launch {
            gate.collect {
                val allowed = activeGate()
                _state.update { it.copy(folders = folderChoices()) }
                if (allowed != null) _state.update { s ->
                    s.copy(
                        groups = s.groups.filter { g -> g.copies.all { KidsLock.allows(allowed, it.chatId) } },
                        titleExtra = s.titleExtra.filter { g -> g.copies.all { KidsLock.allows(allowed, it.chatId) } },
                        topics = s.topics.filter { KidsLock.allows(allowed, it.chatId) },
                        // Worked out before the lock: dropped, the next letter asks again through it.
                        suggestions = emptyList(),
                    )
                }
            }
        }
    }

    /** The text changed: local matches now, Telegram after the settle. Blank clears it all. */
    fun type(text: String) {
        warmKept()
        start(text, settle = settleMs)
        suggest(text)
    }

    /**
     * The keyboard's search key, or a recent search picked: Telegram at once, and remembered.
     * Words already asked about and answered (or still being answered) are not asked again.
     */
    fun submit(text: String = _state.value.query.text) {
        val query = GlobalSearch.parse(text)
        val now = _state.value
        val answering = query == now.query && !query.isEmpty && asked == query.server && !now.settling &&
            now.error == null && !now.offline && now.floodWait == 0
        if (!answering) start(text, settle = 0, force = true)
        remember(text)
    }

    /** A result was opened, or a voice search heard: the query is worth keeping. */
    fun remember(text: String = _state.value.query.text) {
        val clean = GlobalSearch.clean(text)
        if (!GlobalSearch.searchable(clean)) return
        viewModelScope.launch { val _ = runCatching { onSearched?.invoke(clean) } }
    }

    fun setFilters(filters: SearchFilters) {
        // "Clear filters" lets the chip go too.
        if (filters == SearchFilters()) clearChip()
        val beforePersisted = persistedFilters
        val before = _state.value
        if (filters.includeArchived != before.filters.includeArchived) archivedWasOff = false
        if (filters.isDefault || filters.chatType != before.filters.chatType) {
            priorChatType = null
        }
        applyFilters(filters)
        val afterPersisted = persistedFilters
        if (afterPersisted != beforePersisted) {
            onFiltersChanged?.let { tell -> val _ = runCatching { tell(afterPersisted) } }
        }
    }

    /** The filters this device kept ([onFiltersChanged]), put back as the page opens; nothing is told back. */
    fun restoreFilters(filters: SearchFilters) {
        val now = _state.value
        if (now.chatsFirst && priorChatType != null) {
            priorChatType = filters.chatType
            applyFilters(filters.copy(chatType = now.filters.chatType))
        } else {
            applyFilters(filters)
        }
    }

    private fun applyFilters(filters: SearchFilters) {
        val before = _state.value
        val nextChatsFirst = if (filters.isDefault) false else before.chatsFirst
        if (filters == before.filters && nextChatsFirst == before.chatsFirst) return
        _state.update { it.copy(filters = filters, chatsFirst = nextChatsFirst) }
        if (filters.serverSide != before.filters.serverSide && !_state.value.query.isEmpty) start(_state.value.query.text, settle = 0, force = true)
    }

    /**
     * Scopes the search to chats ([chatsFirst] = true, with [chatType] when the Chats page was
     * already narrowed to Channels, Groups or People), or clears that scope ([chatsFirst] = false)
     * and restores the viewer's prior [SearchFilters.chatType] without writing the temporary scope
     * to disk.
     */
    fun setChatsFirst(chatsFirst: Boolean, chatType: SearchChatType? = null, chatFilter: ChatFilter? = null) {
        val before = _state.value
        val chip = chatFilter?.takeIf { chatsFirst && (it == ChatFilter.Unread || it == ChatFilter.Archived) }
        val scoped = if (chatsFirst) {
            if (priorChatType == null) priorChatType = before.filters.chatType
            if (chatType != null) before.filters.copy(chatType = chatType) else before.filters
        } else {
            val restored = priorChatType
            priorChatType = null
            if (restored != null) before.filters.copy(chatType = restored) else before.filters
        }
        // The Archived chip's chats are archived ones: a kept filter leaving them out would empty it.
        val wasOff = archivedWasOff
        archivedWasOff = chip == ChatFilter.Archived && (wasOff || !scoped.includeArchived)
        val nextFilters = when {
            archivedWasOff -> scoped.copy(includeArchived = true)
            wasOff -> scoped.copy(includeArchived = false)
            else -> scoped
        }
        if (before.chatsFirst == chatsFirst && nextFilters == before.filters && before.chip == chip) return
        _state.update { it.copy(chatsFirst = chatsFirst, filters = nextFilters, chip = chip, onlyChats = if (chip == null) null else it.onlyChats) }
        if (nextFilters.serverSide != before.filters.serverSide && !_state.value.query.isEmpty) {
            start(_state.value.query.text, settle = 0, force = true)
        }
    }

    fun setSort(sort: SearchSort) {
        _state.update { it.copy(sort = sort, groups = GlobalSearch.order(it.groups, it.query, sort)) }
    }

    /**
     * "Search my other chats" (HX62): the same words once more over every chat of the account,
     * not only the added ones, listed with what was found already. A one-off: the next words go
     * back to the added chats. Nothing to do when nothing was added (every chat is searched
     * already) or the search has no words.
     */
    fun searchOtherChats() {
        val now = _state.value
        if (!now.canSearchOthers) return
        everyChat = true
        everyChatWords = now.query.server
        startVideos(now.query.text, settle = 0, force = true)
    }

    /** Clears every filter, from the empty state's one tap. */
    fun clearFilters() = setFilters(SearchFilters())

    /** The next page, when the list nears its end. */
    fun loadMore() {
        val now = _state.value
        if (now.query.isEmpty || now.busy || now.loadingMore || now.endReached || now.error != null || now.offline) return
        if (now.moreFailed) return
        if (job?.isActive == true) return
        if (now.groups.size >= GlobalSearch.MAX_GROUPS) return
        _state.update { it.copy(loadingMore = true) }
        if (streaming() && order.isNotEmpty()) {
            // The next chosen chats, streamed as the first ones were; once all are read, the next
            // page of those that have more.
            job = viewModelScope.launch {
                val from = cursor.chatsSearched
                try {
                    source.ready()
                    val unread = from < order.size
                    val chats = if (unread) order.drop(from) else nextTurn()
                    val round = streamRound(now.query, serving(now.filters), chats, untilEnough = unread)
                    cursor = cursorAfter(from, round.read)
                    keepNext(now.query, now.filters, round.page.copy(cursor = cursor))
                    _state.update { it.copy(loadingMore = false, moreFailed = false, endReached = cursor.done) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { s -> s.copy(loadingMore = false, moreFailed = true) }
                }
            }
            return
        }
        job = viewModelScope.launch {
            runCatchingCancellable { if (windowed()) fetchWindow(now.query, cursor, now.filters) else fetch(serverQuery, cursor, now.filters) }
                .onSuccess { page ->
                    cursor = page.cursor
                    keepNext(now.query, now.filters, page)
                    absorb(page)
                    noteFailed(page)
                    _state.update { it.copy(loadingMore = false, moreFailed = false, endReached = page.cursor.done) }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    // A page that failed half way down keeps what is on screen and ends in a Try
                    // again row; scrolling alone does not ask again (it would loop on a dead line).
                    _state.update { s -> s.copy(loadingMore = false, moreFailed = true) }
                }
        }
    }

    /** The Try again row after a page failed: asks for that page once more. */
    fun retryMore() {
        if (!_state.value.moreFailed) return
        _state.update { it.copy(moreFailed = false) }
        loadMore()
    }

    /**
     * After a failure: the same query again, without the wait. When only some chosen chats failed
     * or were slow, and the rest answered, those chats alone are asked again and what they find
     * is added to the list.
     */
    fun retry() {
        val now = _state.value
        val text = now.query.text
        if (text.isBlank()) return
        if (streaming() && (missedFailed.isNotEmpty() || missedSlow.isNotEmpty()) && now.error == null && !now.offline && !now.busy) {
            retryMissed()
            return
        }
        start(text, settle = 0, force = true)
    }

    /** The topics' own Try again: only the topics are asked again, the videos stay. */
    fun retryTopics() {
        val text = _state.value.query.text
        if (text.isNotBlank()) findTopics(GlobalSearch.clean(text), settle = 0, force = true)
    }

    /** The connection came back: a search that could only list this device's videos asks Telegram. */
    fun reconnected() {
        if (_state.value.offline) retry()
    }

    /**
     * Whether [item] can still be opened: false when its message was deleted or its chat left
     * since the search, and then its card goes. Unreachable, no answer within
     * [VideoSearchSource.CHECK_MS], a copy on this device and a search that is offline all open
     * it: the page handles a video that turns out to be gone.
     */
    suspend fun check(item: MediaItem): Boolean {
        if (item.onDevice || _state.value.offline) return true
        val there = try {
            kotlinx.coroutines.withTimeoutOrNull(VideoSearchSource.CHECK_MS) { source.stillThere(item) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (there == false) drop(item)
        return there != false
    }

    /** Takes a video whose message is gone off the list and out of the kept index. */
    private fun drop(item: MediaItem) {
        forgetKept(item)
        localNow = localNow.filterNot { it.id == item.id }
        _state.update { s ->
            fun without(cards: List<ResultGroup>) = cards.mapNotNull { g ->
                val left = g.copies.filterNot { it.id == item.id }
                if (left.isEmpty()) null else g.copy(copies = left)
            }
            s.copy(groups = without(s.groups), titleExtra = without(s.titleExtra))
        }
    }

    private fun start(text: String, settle: Long, force: Boolean = false) {
        startVideos(text, settle, force)
        findTopics(GlobalSearch.clean(text), settle, force)
        findTitles(settle, force)
    }

    private var titleJob: Job? = null

    /**
     * "Search only my chats" (issue 44, [com.tmplayer.online.MetaSettings.searchOnlyMine]): no online
     * titles above the cards and no "Where to watch", and nothing is asked of TMDB. Set by the screen
     * from the setting as it changes; the videos found in the viewer's chats are the same either way.
     */
    @Volatile
    private var onlyMyChats: Boolean = true

    /** Applies the setting now: turning it on clears the titles on screen, turning it off asks for them again. */
    fun setOnlyMyChats(on: Boolean) {
        if (onlyMyChats == on) return
        onlyMyChats = on
        _state.update { it.copy(onlyMyChats = on, watching = if (on) null else it.watching) }
        findTitles(settle = 0, force = true)
    }

    /** The TMDB question the titles on screen answer (or are being found for); null for none. */
    private var titleAsked: MetaQuery? = null

    /**
     * Any film or show the words name (HX41), into [GlobalSearchState.titles]: TMDB once the typing
     * has settled for [settle], one question per settled set of words (the question itself is at
     * most four calls through [OnlineMetadata]'s own limiter, and kept in memory for the run). A
     * quality or a space changing asks nothing new. With lookups off or no key nothing is asked
     * and the cards are the whole answer; offline or throttled leaves a quiet Try again
     * ([retryTitles]). A new letter cancels what was asked.
     */
    private fun findTitles(settle: Long, force: Boolean) {
        val source = titleSource ?: return
        val query = _state.value.query
        val asking = if (onlyMyChats) null else GlobalSearch.titleQuery(query)
        if (asking == null) {
            titleJob?.cancel()
            titleAsked = null
            _state.update { it.copy(titles = emptyList(), titleLookup = TitleLookup.Idle, watching = null) }
            return
        }
        val same = asking.title.equals(titleAsked?.title, ignoreCase = true) && asking.year == titleAsked?.year
        if (same && !force && (titleJob?.isActive == true || _state.value.titleLookup == TitleLookup.Found)) return
        titleJob?.cancel()
        titleAsked = asking
        _state.update { it.copy(titleLookup = TitleLookup.Looking) }
        titleJob = viewModelScope.launch {
            if (settle > 0) delay(settle)
            val answer = try {
                source.titles(asking)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PosterChoices.Unavailable
            }
            _state.update { s ->
                when (answer) {
                    is PosterChoices.Found -> s.copy(titles = answer.choices, titleLookup = TitleLookup.Found)
                    PosterChoices.Off, PosterChoices.NoKey -> s.copy(titles = emptyList(), titleLookup = TitleLookup.Off)
                    PosterChoices.Unavailable -> s.copy(titles = emptyList(), titleLookup = TitleLookup.Unavailable)
                }
            }
        }
    }

    /** The titles' own Try again, after TMDB could not be reached: only the titles are asked again. */
    fun retryTitles() {
        if (_state.value.titleLookup != TitleLookup.Unavailable) return
        findTitles(settle = 0, force = true)
    }

    /**
     * Opens "Where to watch" for [title] (HX41): TMDB's legal streaming and rental list for the
     * viewer's region, one call, kept for the run. A second press while it is asking does nothing.
     */
    fun openWhereToWatch(title: PosterChoice) {
        val source = titleSource ?: return
        if (onlyMyChats) return
        val open = _state.value.watching
        if (open != null && open.first == title && open.second != WhereToWatch.Unavailable) return
        _state.update { it.copy(watching = title to null) }
        lookForTitle(title)
        viewModelScope.launch {
            val answer = try {
                source.whereToWatch(title)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                WhereToWatch.Unavailable
            }
            // Closed, or another title opened meanwhile: the answer is not shown over it.
            _state.update { s -> if (s.watching?.first == title) s.copy(watching = title to answer) else s }
        }
    }

    fun closeWhereToWatch() {
        stopLooking()
        _state.update { it.copy(watching = null) }
    }

    /** The titles already searched for by name in this answer: once each. */
    private val titlesLooked = mutableSetOf<String>()
    private var lookJob: Job? = null

    private fun stopLooking() {
        lookJob?.cancel()
        _state.update { if (it.titleChecking == null) it else it.copy(titleChecking = null) }
    }

    /**
     * One quiet search for exactly [title], as a card saying "Not found yet" is opened: the search
     * over the words stopped short, and this asks Telegram once for the name itself. One question
     * over the account (kept to the added chats here), never chat by chat, so it costs the same
     * with a thousand chats. Nothing is said when it fails, and a flood wait is not sat out.
     */
    private fun lookForTitle(title: PosterChoice) {
        stopLooking()
        val now = _state.value
        val key = title.onlineKey
        val words = GlobalSearch.clean(title.title)
        if (key in titlesLooked || !GlobalSearch.searchable(words) || now.titleCheck != TitleCheck.Unfinished) return
        if (now.offline || now.error != null || now.folder != null) return
        if (now.titleHits.firstOrNull { it.title == title }?.notInChats != true) return
        titlesLooked += key
        _state.update { it.copy(titleChecking = key) }
        lookJob = viewModelScope.launch {
            val found = try {
                val picked = if (everyChat) null else pickedIds(choice.value)
                val page = if (picked == null) {
                    fetch(words, AllChatsCursor(), SearchFilters())
                } else {
                    source.everyChatPage(words, AllChatsCursor(), SearchFilters())
                }
                val allowed = activeGate()
                val items = page.items.filter { KidsLock.allows(allowed, it.chatId) && (picked == null || it.chatId in picked) }
                val chats = page.chats.associateBy { it.id }
                _state.update { it.copy(chats = it.chats + chats) }
                withContext(work) { GlobalSearch.merge(emptyList(), items, now.query, now.sort, identityNow) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            _state.update { it.copy(titleChecking = null, titleExtra = it.titleExtra + found) }
        }
    }

    private fun startVideos(text: String, settle: Long, force: Boolean) {
        val query = GlobalSearch.parse(text)
        val tooShort = GlobalSearch.isTooShort(text)
        val now = _state.value
        if (!force && query == now.query) {
            if (now.tooShort != tooShort) _state.update { it.copy(tooShort = tooShort) }
            return
        }
        // The one-off search of every chat lasts for its own words only.
        if (everyChat && (query.isEmpty || query.server != everyChatWords)) everyChat = false
        // The kids lock and the added chats (HX27): search lists videos from the added chats alone.
        val allowed = activeGate()
        // Only the words around Telegram's part changed (a quality marker, a space): the answer
        // asked for, or about to be, stands, and the new words only screen and rank it.
        if (!force && !query.isEmpty && query.server == now.query.server && (asked == query.server || now.settling) &&
            now.error == null && !now.offline && now.floodWait == 0
        ) {
            _state.update { it.copy(query = query) }
            localJob?.cancel()
            localJob = viewModelScope.launch {
                val local = withContext(work) { searchLocal(query, allowed) }
                localNow = local
                regroup { s -> GlobalSearch.merge(GlobalSearch.order(s.groups, query, s.sort), local, query, s.sort, identityNow) }
                resolveKept(settle)
            }
            return
        }
        job?.cancel()
        localJob?.cancel()
        resolveJob?.cancel()
        rememberJob?.cancel()
        lookJob?.cancel()
        titlesLooked.clear()
        cursor = AllChatsCursor()
        asked = ""
        folderWalk = false
        if (query.isEmpty) {
            // Cleared, or down to one letter: whatever was waiting to be asked is dropped, and the
            // screen goes back to its recent searches.
            localNow = emptyList()
            _state.value = GlobalSearchState(
                query = query, filters = now.filters, sort = now.sort,
                topics = now.topics, topicsSearching = now.topicsSearching, topicsError = now.topicsError, topicsPartial = now.topicsPartial,
                addedOnly = addedOnlyNow(),
                allChatsOn = allChatsNow(),
                chatsFirst = now.chatsFirst,
                onlyMyChats = onlyMyChats,
                tooShort = tooShort,
                folder = folderInfo(),
                folders = folderChoices(),
                onlyChats = now.onlyChats,
                chip = now.chip,
            )
            return
        }
        localNow = emptyList()
        // The new words and what is going on at once; the cards stay as they were for the moment
        // the local half takes, so the list never flashes empty between one letter and the next.
        _state.value = GlobalSearchState(
            query = query,
            groups = now.groups,
            filters = now.filters,
            sort = now.sort,
            chats = now.chats,
            searching = settle <= 0,
            settling = settle > 0,
            topics = now.topics,
            topicsSearching = now.topicsSearching,
            topicsError = now.topicsError,
            topicsPartial = now.topicsPartial,
            addedOnly = folderId == null && addedOnlyNow(),
            allChatsOn = allChatsNow(),
            folder = folderInfo(),
            folders = folderChoices(),
            everyChat = everyChat,
            onlyMyChats = onlyMyChats,
            // The titles stay up until the new words' own answer replaces them ([findTitles]).
            titles = now.titles,
            titleLookup = now.titleLookup,
            // Kept until the new words' own suggestions replace them, so the row never blinks out between letters.
            suggestions = now.suggestions,
            watching = now.watching,
            chatsFirst = now.chatsFirst,
            onlyChats = now.onlyChats,
            chip = now.chip,
        )
        val key = keyOf(query, now.filters)
        val kept = if (folderId != null) null else cache?.peek<Answer>(key, PageQueries.SEARCH_STALE_MS)
        if (kept != null) {
            serverQuery = kept.data.serverQuery
            cursor = kept.data.cursor
            asked = query.server
            order = kept.data.order
            missedFailed = emptyList()
            missedSlow = emptyList()
            stalled.clear()
        }
        // Narrower words than a kept search ("res" then "resi"): its cards, narrowed here, at once.
        val refined = if (kept == null && folderId == null) refinable(query, now.filters) else emptyList()
        // "Search my other chats" asks the same words again: what the added chats gave stays listed.
        val widening = everyChat && now.groups.isNotEmpty() && !now.query.isEmpty && now.query.server == query.server
        // Another chat type, the archive, or another set of chats: nothing listed for the old scope is carried.
        val sameScope = lastScope == null || lastScope == key.scope
        job = viewModelScope.launch {
            // The local half, off the main thread: no connection needed and no wait. What was
            // listed and still answers the new words stays up until Telegram's answer takes its
            // place.
            val local = withContext(work) { searchLocal(query, allowed) }
            val narrowed = if (refined.isEmpty()) emptyList() else withContext(work) {
                refined.filter { KidsLock.allows(allowed, it.chatId) && GlobalSearch.matchesLocally(it, query, onlineNames(it)) }
            }
            localNow = local
            regroup { s ->
                val carried = GlobalSearch.order(
                    when {
                        widening -> s.groups
                        !sameScope -> emptyList()
                        else -> s.groups.filter { g -> g.copies.any { GlobalSearch.matchesLocally(it, query, onlineNames(it)) } }
                    },
                    query,
                    s.sort,
                )
                GlobalSearch.merge(GlobalSearch.merge(carried, narrowed, query, s.sort, identityNow), local, query, s.sort, identityNow)
            }
            // Marked "From your recent chats" until Telegram lists them too.
            val telegrams = narrowed.mapTo(HashSet()) { it.id }
            if (sameScope) now.groups.forEach { g -> g.copies.forEach { if (it.id !in now.fromRecent) telegrams += it.id } }
            _state.update { s -> s.copy(fromRecent = local.mapNotNullTo(HashSet()) { item -> item.id.takeIf { it !in telegrams } }) }
            resolveKept(settle)
            // The same words searched before: Telegram's pages from then, listed at once through
            // the kids lock and the added chats as they are now, and asked again only once stale.
            if (kept != null) {
                kept.data.pages.forEachIndexed { index, page ->
                    absorb(page.copy(items = page.items.filter { KidsLock.allows(allowed, it.chatId) }), keepTo = query, fresh = index == 0)
                }
                // A stale answer is still being asked about: no final word on it until that ends.
                _state.update { it.copy(searching = false, settling = false, stillSearching = kept.stale, endReached = kept.data.cursor.done) }
                if (!kept.stale) return@launch
            }
            if (settle > 0) {
                delay(settle)
                // Asked only now, so only now does the screen say it is searching.
                _state.update { it.copy(settling = false, searching = kept == null) }
            }
            firstAnswer(query, fresh = kept == null && !widening)
        }
    }

    /**
     * Topics whose names answer [words] (U14), into [GlobalSearchState.topics].
     *
     * What this device already holds first and at once: the topics of the groups whose tabs were
     * opened. Then, once the typing has settled for [settle], Telegram, within [TopicSearch]'s
     * budget: the chat list's groups in order, looked up in TDLib's memory until
     * [TopicSearch.CHATS_PER_SEARCH] with topics are found (at most
     * [TopicSearch.FORUM_CHECKS_PER_SEARCH] looked at), [TopicSearch.AT_ONCE] asked at a time.
     * A new letter cancels it all; a FLOOD_WAIT is waited out by the call that got it while the
     * others go on ([ChatRepository.searchForumTopics]). Only when every group asked refused, and
     * nothing was found, does the group say it failed.
     */
    private fun findTopics(words: String, settle: Long, force: Boolean) {
        val source = topicSource ?: return
        if (!force && words == topicWords) return
        topicJob?.cancel()
        topicWords = words
        val chats = chatList
        if (!GlobalSearch.searchable(words) || chats.isEmpty()) {
            _state.update { it.copy(topics = emptyList(), topicsSearching = false, topicsError = null, topicsPartial = false) }
            return
        }
        val allowed = activeGate()
        val includeArchived = serving(_state.value.filters).includeArchived
        topicJob = viewModelScope.launch {
            val order = withContext(work) { chats.withIndex().associate { it.value.id to it.index } }
            val candidates = withContext(work) {
                TopicSearch.candidates(chats, words, { KidsLock.allows(allowed, it) }, forums::get, includeArchived)
            }
            // The groups whose topics are kept from an earlier visit are matched from them, for free.
            val kept = candidates.mapNotNull { chat -> source.known(chat.id)?.let { chat to it } }
            val local = withContext(work) {
                kept.flatMap { (chat, topics) -> TopicSearch.hits(chat.id, chat.title, topics, words, fromTelegram = false) }
            }
            val keptIds = kept.mapTo(HashSet()) { it.first.id }
            _state.update { it.copy(topics = TopicSearch.rank(local, order), topicsSearching = true, topicsError = null, topicsPartial = false) }
            if (settle > 0) delay(settle)

            // The groups with topics, from TDLib's memory, within the budget.
            val asking = mutableListOf<ChatSummary>()
            var looked = 0
            var partial = false
            for (chat in candidates) {
                if (chat.id in keptIds) continue
                if (asking.size >= TopicSearch.CHATS_PER_SEARCH || looked >= TopicSearch.FORUM_CHECKS_PER_SEARCH) {
                    partial = true
                    break
                }
                val forum = forums[chat.id] ?: run {
                    looked++
                    runCatchingCancellable { source.isForum(chat.id) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                        ?.also { forums[chat.id] = it }
                }
                if (forum == true) asking += chat
            }

            val found = java.util.Collections.synchronizedList(ArrayList(local))
            val failures = java.util.concurrent.atomic.AtomicInteger()
            var failure: Throwable? = null
            val permits = Semaphore(TopicSearch.AT_ONCE)
            coroutineScope {
                asking.forEach { chat ->
                    launch {
                        permits.withPermit {
                            try {
                                val topics = source.search(chat.id, words, TopicSearch.TOPICS_PER_CHAT)
                                found += TopicSearch.hits(chat.id, chat.title, topics, words, fromTelegram = true)
                                val ranked = withContext(work) { TopicSearch.rank(found.toList(), order) }
                                _state.update { it.copy(topics = ranked) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failures.incrementAndGet()
                                failure = e
                            }
                        }
                    }
                }
            }
            val failed = failure?.takeIf { asking.isNotEmpty() && failures.get() == asking.size && found.isEmpty() }
            _state.update {
                it.copy(
                    topicsSearching = false,
                    topicsError = failed?.let { e -> Failures.humanise(e) },
                    topicsPartial = partial,
                )
            }
        }
    }

    /**
     * Telegram's first answer for [query]. A [fresh] one takes the place of whatever was carried
     * over from the words before ([start]); a revalidation of kept pages merges into them.
     */
    /**
     * The first page of each release spelling of [query] ([GlobalSearch.variants]), matched here
     * against the words (a spelling is looser than they are) and merged, kept beside the answer
     * without taking its cursor: Load more pages the words as typed. A spelling that fails is not
     * the search failing; the answer to the words stands.
     */
    private suspend fun alsoSpelled(query: SearchQuery, filters: SearchFilters) {
        for (spelling in GlobalSearch.variants(query.server)) {
            val spelled = try {
                fetch(spelling, AllChatsCursor(), filters)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            val answering = spelled.copy(items = withContext(work) { spelled.items.filter { GlobalSearch.matchesLocally(it, query, onlineNames(it)) } })
            if (answering.items.isEmpty()) continue
            keepBeside(query, filters, answering)
            absorb(answering, keepTo = query)
        }
    }

    private suspend fun firstAnswer(query: SearchQuery, fresh: Boolean = true, floodRetries: Int = 0) {
        val filters = _state.value.filters
        asked = query.server
        lastScope = keyOf(query, filters).scope
        try {
            var pages = 0
            serverQuery = query.server
            if (streaming()) {
                source.ready()
                order = chosenOrder()
                missedFailed = emptyList()
                missedSlow = emptyList()
                // A kept, stale answer's places are not where a fresh read starts.
                cursor = AllChatsCursor()
                stalled.clear()
                _state.update { it.copy(chatsRead = 0, chatsTotal = order.size, slowChats = 0, failedChats = 0, partial = false) }
                val round = streamRound(query, filters, order, untilEnough = true, first = true)
                cursor = cursorAfter(0, round.read)
                keepFirst(query, filters, round.page.copy(cursor = cursor))
                // Every chat read and nothing to list, yet some have more (pictures whose pages
                // held no video): read on, since an empty screen cannot be scrolled.
                var turns = 0
                while (_state.value.groups.isEmpty() && cursor.chatsSearched >= order.size && cursor.open.isNotEmpty() && turns++ < EMPTY_TURNS) {
                    val more = streamRound(query, filters, nextTurn(), untilEnough = false, first = true)
                    keepNext(query, filters, more.page.copy(cursor = cursor))
                }
                _state.update { it.copy(searching = false, stillSearching = false, endReached = cursor.done) }
                if (_state.value.groups.isNotEmpty()) {
                    rememberJob = viewModelScope.launch {
                        delay(rememberMs)
                        remember(query.text)
                    }
                }
                return
            }
            if (folderId != null) {
                val found = fetch(serverQuery, AllChatsCursor(), filters)
                absorb(found, keepTo = query, fresh = fresh)
                noteFailed(found)
                _state.update { it.copy(searching = false, stillSearching = false, endReached = true, folderRest = source.readsChatsOneByOne && folderChats().isNotEmpty()) }
                return
            }
            val windows = windowed()
            var page = if (windows) fetchWindow(query, AllChatsCursor(), filters) else fetch(serverQuery, AllChatsCursor(), filters)
            pages++
            val typedFound = page.items.isNotEmpty()
            if (!windows && page.items.isEmpty()) {
                // Telegram matches whole words, and to it "Harbour_Notes" is one: try the query
                // spelled as release names spell it, then its longest word alone, all at once
                // (one round trip more, not one per spelling), the first in that order that found something.
                val tries = GlobalSearch.variants(query.server) + listOfNotNull(com.tmplayer.data.AllChatsSearch.fallbackQuery(query.server))
                val answers = coroutineScope { tries.map { spelling -> async { quietly { fetch(spelling, AllChatsCursor(), filters) } } }.awaitAll() }
                pages += tries.size
                val hit = answers.indexOfFirst { it != null && it.items.isNotEmpty() }
                if (hit >= 0) {
                    serverQuery = tries[hit]
                    page = answers[hit] ?: page
                }
            }
            cursor = page.cursor
            keepFirst(query, filters, page)
            absorb(page, keepTo = query, fresh = fresh)
            noteFailed(page)
            // One update: no frame between "asked" and "still asking" that says "Nothing found".
            _state.update { s ->
                val n = s.copy(searching = false, endReached = page.cursor.done, askingSpellings = typedFound)
                n.copy(stillSearching = GlobalSearch.wantsMore(n.shown.size, pages, cursor.done))
            }
            // The release spellings' first pages, asked even when the words as typed found
            // something (HX98), once that answer is on screen: a caption that names the title in
            // plain words finds the small copies posted as videos, while the large files (a 4K
            // release, the pieces of a split one) are named "Harbour.Notes.2160p.mkv", one word to
            // Telegram, and were never seen.
            if (typedFound) {
                alsoSpelled(query, filters)
                _state.update { it.copy(askingSpellings = false) }
            }
            // An empty page is not the end: chosen chats are read a window at a time, so the
            // next chats may hold what these did not. Asks on until something is listed or the chats run out.
            while (GlobalSearch.wantsMore(_state.value.shown.size, pages, cursor.done)) {
                _state.update { it.copy(stillSearching = true) }
                val next = if (windows) fetchWindow(query, cursor, filters) else fetch(serverQuery, cursor, filters)
                pages++
                cursor = next.cursor
                keepNext(query, filters, next)
                absorb(next, keepTo = query)
                noteFailed(next)
                _state.update { it.copy(endReached = next.cursor.done) }
            }
            _state.update { it.copy(stillSearching = false) }
            if (_state.value.groups.isNotEmpty()) {
                rememberJob = viewModelScope.launch {
                    delay(rememberMs)
                    remember(query.text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: VideoSearchSource.Offline) {
            asked = ""
            _state.update { it.copy(searching = false, stillSearching = false, offline = true) }
        } catch (e: Exception) {
            val wait = Failures.floodWaitSeconds(e.message)
            // Waited out and asked again, a couple of times at most: a flood wait answered by
            // another one is said as a failure, with Retry, rather than counted down for good.
            if (wait != null && wait in 1..MAX_FLOOD_WAIT && floodRetries < MAX_FLOOD_RETRIES) {
                for (left in wait downTo 1) {
                    _state.update { it.copy(searching = false, stillSearching = false, floodWait = left) }
                    delay(1_000)
                }
                _state.update { it.copy(floodWait = 0, searching = true) }
                firstAnswer(query, fresh, floodRetries + 1)
                return
            }
            asked = ""
            _state.update {
                it.copy(searching = false, stillSearching = false, askingSpellings = false, error = Failures.humanise(e), errorKind = classifySearchError(e))
            }
        }
    }

    /**
     * A page into the cards, screened against the whole query when it was asked by a shorter
     * spelling. A [fresh] page is the first of a new answer: it starts again from the local half,
     * dropping the cards carried over from the words typed before.
     */
    private suspend fun absorb(page: AllChatsPage, keepTo: SearchQuery = _state.value.query, fresh: Boolean = false) {
        val fallback = serverQuery != keepTo.server
        val kept = if (!fallback) page.items else withContext(work) { page.items.filter { GlobalSearch.matchesLocally(it, keepTo, onlineNames(it)) } }
        val local = localNow
        regroup(chats = page.chats.associateBy { it.id }) { s ->
            val base = if (fresh) GlobalSearch.merge(emptyList(), local, s.query, s.sort, identityNow) else s.groups
            GlobalSearch.merge(base, kept, s.query, s.sort, identityNow)
        }
        // Telegram listed them too: no longer only "From your recent chats".
        if (_state.value.fromRecent.isNotEmpty() && kept.isNotEmpty()) {
            val listed = kept.mapTo(HashSet()) { it.id }
            _state.update { s -> s.copy(fromRecent = s.fromRecent - listed) }
        }
    }

    /**
     * The cards worked out again by [build] off the main thread, then set, unless the state moved
     * meanwhile (the kids lock, a hidden chat, a card gone), in which case they are worked out
     * again from the new state.
     */
    private suspend fun regroup(chats: Map<Long, ChatBrief> = emptyMap(), build: (GlobalSearchState) -> List<ResultGroup>) {
        while (true) {
            val s = _state.value
            val groups = withContext(work) { build(s) }
            if (_state.compareAndSet(s, s.copy(groups = groups, chats = if (chats.isEmpty()) s.chats else s.chats + chats))) return
        }
    }

    /** Whether search reads the added chats alone: the viewer picked chats (HX27), however few. */
    private fun addedOnlyNow(): Boolean = choice.value.mode == com.tmplayer.data.AddedMode.Picked

    private fun allChatsNow(): Boolean = choice.value.mode == com.tmplayer.data.AddedMode.All

    /** The online title of [item], when the providers have already been asked about it. */
    private fun onlineNames(item: MediaItem): List<String> {
        val online = OnlineMetadata.current ?: return emptyList()
        val query = com.tmplayer.data.VideoCorrections.queryOf(item) ?: return emptyList()
        val found = runCatching { online.peek(query) }.getOrNull() as? MetaResult.Found ?: return emptyList()
        return listOf(found.info.title)
    }

    companion object {
        /** Long enough that each letter typed on a phone is not a round trip to Telegram: see [com.tmplayer.data.SearchSettle]. */
        const val SETTLE_MS = com.tmplayer.data.SearchSettle.MS

        /** A query that has sat with results this long was read, and is kept as a recent search. */
        const val REMEMBER_MS = 2_000L

        /** Kept cards looked up after a search settles, and how many silences end it. */
        private const val RESOLVE_MAX = 30
        private const val RESOLVE_GIVE_UP = 3

        /** A longer wait than this is not counted down on screen: it is a failure to report. */
        const val MAX_FLOOD_WAIT = 120

        /** Further pages a search of chosen chats reads by itself while it has nothing to list. */
        const val EMPTY_TURNS = 20

        /** Flood waits a search waits out by itself before it says it failed. */
        const val MAX_FLOOD_RETRIES = 2

        /** Searches kept in memory for the run, each with what it found: the last twenty. */
        const val KEPT_QUERIES = 20

        /** Chosen chats one streamed round reads at least, while it lists anything, before it waits for a scroll. */
        const val ROUND_CHATS = AllChatsSearch.CHATS_PER_PAGE * GlobalSearch.FIRST_PAGES
    }
}
