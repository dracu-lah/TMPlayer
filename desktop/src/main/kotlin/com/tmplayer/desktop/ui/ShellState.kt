package com.tmplayer.desktop.ui

import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.ChatsWay
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.AddChatsState
import com.tmplayer.ui.browse.HistoryTab
import com.tmplayer.ui.browse.ChatSort
import com.tmplayer.ui.browse.ChatsDoor
import com.tmplayer.ui.browse.ChatFilter
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.CopyHandoff
import com.tmplayer.platform.Background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.BookmarkStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopServices
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.desktop.SelfUpdate
import com.tmplayer.desktop.os.OsInfo
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.NavGroup
import com.tmplayer.ui.browse.navGroupOf
import com.tmplayer.ui.browse.onChatsPage
import com.tmplayer.ui.nav.BackStack
import com.tmplayer.ui.nav.isBackKey

/** The desktop only services the pages reach through the shell. */
class DesktopExtras(
    val prefs: DesktopPrefs,
    val updates: UpdateScheduler?,
    val watchCache: DesktopWatchCache?,
    val selfUpdate: SelfUpdate? = null,
) {
    companion object {
        fun live() = DesktopExtras(DesktopServices.prefs, DesktopServices.updates, DesktopServices.watchCache, DesktopServices.selfUpdate)
    }
}

/** Poster widths for the grids, smallest first. */
val POSTER_STEPS = listOf(160.dp, 208.dp, 264.dp, 320.dp)

/** The places the sidebar (or the rail, in a narrow window) goes to. */
enum class Destination(private val labelText: () -> String) {
    Home({ L.browseTabHome }),
    /** Continue watching and Previously watched, as the two tabs of one page. */
    History({ L.browseTabHistory }),
    Favourites({ L.navFavourites }),
    Chats({ L.navChats }),
    Downloads({ L.navDownloads }),
    Settings({ L.navSettings }),
    ;

    /** Settings and Downloads open as a panel over the page they were reached from (ModalPageHost). */
    val isModal: Boolean get() = this == Downloads || this == Settings

    /** The sidebar label, in the UI language. */
    val label: String get() = labelText()
}

/**
 * A video the viewer asked to watch, as the player receives it.
 *
 * @param chatTitle the chat it came from, for the resume record and the player's title line; blank
 *   when the shell does not know it.
 */
data class PlayRequest(
    val item: MediaItem,
    val startFromBeginning: Boolean,
    val chatTitle: String,
    /** The profile open when it was asked for: the window's title names the video only for it (SEC2-08). */
    val owner: com.tmplayer.data.AccountStamp = com.tmplayer.data.Accounts.stamp,
)

/**
 * A video's detail pane, asked for by a right click, the context menu key or I on its poster.
 *
 * @param outsideChat opened from Home or the search across chats, where "Go to" the chat is a step.
 * @param selectThis starts a selection with this poster; null where the page has no selection.
 * @param onClosed hands focus back to the poster the pane was opened from.
 */
class DetailRequest(
    val item: MediaItem,
    val chatTitle: String,
    val outsideChat: Boolean = false,
    val selectThis: (() -> Unit)? = null,
    val onClosed: () -> Unit = {},
)

/**
 * Everything the desktop window's navigation knows: where it is, which chat is open, what is
 * playing, and the keys that move between them.
 *
 * One per window. Pages read it and call into it; nothing below it holds navigation of its own.
 */
@Stable
class ShellState(
    val settings: SettingsStore,
    val downloads: DownloadRunner,
    /** The Watched list: the ticks on the posters and the page of finished videos. */
    val watched: WatchedStore,
    services: () -> DesktopExtras = { DesktopExtras.live() },
    /** The bookmarks the detail pane lists; null (the UI tests) leaves the list out. */
    val bookmarks: BookmarkStore? = null,
) {
    /** The desktop's own settings, cache and update check; opened on first use, so tests that never touch them pay nothing. */
    val extras: DesktopExtras by lazy(services)

    var destination by mutableStateOf(Destination.Home)
        private set

    /** The page drawn under Settings or Downloads: where they were reached from, Home if nowhere. */
    var underlay by mutableStateOf(Destination.Home)
        private set

    /** Whether Settings or Downloads is showing as a panel (not in the big-screen mode, which keeps them as pages). */
    val modalOpen: Boolean get() = destination.isModal && !BigScreen.on

    /** The page that fills the window: [destination], or the one under the panel while one is open. */
    val pageDestination: Destination get() = if (modalOpen) underlay else destination

    /** Set by the shell while a page it holds itself (a show from the search, the setup, the tour) is over Home. */
    var shellPageUp by mutableStateOf(false)

    /** Whether anything is over Home: a panel, a sheet, the search, a full page or the player. */
    val covered: Boolean
        get() = modalOpen || detail != null || paletteOpen || playerUp || shellPageUp || AddChatsState.open

    /** Closes the panel, back to the page it was opened over. */
    fun closeModal() {
        if (!destination.isModal) return
        // Once the visit to Chats ended, closing goes Home rather than asking again and again.
        if (underlay == Destination.Chats && !chatsOpen()) enter(Destination.Home) else go(underlay)
    }

    /**
     * Which slice of the chat list the Chats page shows: Chats (with its chips), Saved Messages or
     * a Telegram folder. Kept here rather than on the page so the side bar can pick it.
     */
    var chatSection by mutableStateOf<BrowseSection>(BrowseSection.of(BrowseTab.Chats))
        private set

    /**
     * The chips over the Chats list and the open tab of History. The shell reads them back from
     * [SettingsStore] at start and writes each change there, as the phone and the TV do.
     */
    /**
     * Whether the app lock's PIN (CP57) has been given for this visit to Settings. Leaving for any
     * other page forgets it, so Settings asks again next time.
     */
    var settingsUnlocked by mutableStateOf(false)

    /**
     * The Chats tab setting as the shell last read it; null until then, when the Chats page is not
     * drawn ([ChatsTabPage]). The doors take an unread one as shown.
     */
    var chatsTabRead by mutableStateOf<ChatsTab?>(null)

    /**
     * The start after two crashes in a row, which is on Chats: a hidden tab counts as shown for
     * that run, since Home would crash again. A PIN is still asked, on the page itself.
     */
    var chatsCrashRun by mutableStateOf(false)
        private set

    /** The Chats tab as it works in this window. */
    val chatsTab: ChatsTab
        get() = (chatsTabRead ?: ChatsTab.Shown).let { if (chatsCrashRun && it == ChatsTab.Hidden) ChatsTab.Shown else it }

    val chatsInBar: Boolean get() = chatsTab != ChatsTab.Hidden

    private fun chatsOpen(): Boolean = ChatsTab.way(chatsTab, ChatsUnlock.unlocked.value) == ChatsWay.Open

    /** The way to the Chats page that waits for the PIN, over the page that is up. */
    private val chatsDoor = ChatsDoor()

    val chatsAsking: Boolean get() = chatsDoor.asking

    fun passChatsAsk() = chatsDoor.pass()

    fun dropChatsAsk() = chatsDoor.drop()

    /** The one way to the Chats page: [show] runs at once, after the PIN, or Home takes its place. */
    private fun toChats(show: () -> Unit) {
        chatsDoor.mode = chatsTab
        chatsDoor.open(away = { enter(Destination.Home) }, show = show)
    }

    /** The launch after a crash loop. */
    fun openAfterCrashLoop() {
        chatsCrashRun = true
        enter(Destination.Chats)
    }

    /**
     * A chat named from outside the Chats page (a notice, a show): over Chats while that page may
     * be open, else over Home, and never a pad. With no chat, the same page alone.
     */
    fun openChatFromAway(chat: ChatSummary?) {
        enter(if (chatsOpen()) Destination.Chats else Destination.Home)
        if (chat != null) openChat(chat)
    }

    /** The Chats page where it needs no PIN, else Home: for what moves the window by itself. */
    fun showChatsUnasked() {
        if (chatsOpen()) chatSection = BrowseSection.of(BrowseTab.Chats)
        enter(if (chatsOpen()) Destination.Chats else Destination.Home)
    }

    /** An empty page's "Go to Chats", which is "Choose chats" while the tab is hidden. */
    val goToChatsLabel: String get() = if (chatsInBar) L.browseGoToChats else L.pickerChooseChats

    fun goToChats() {
        if (chatsInBar) showChats(BrowseSection.of(BrowseTab.Chats)) else chooseChats()
    }

    /**
     * A Chats page that may no longer be open (the window was put away, the setting changed) gives
     * way to Home, under a chat or a panel too; what lies over it stays.
     */
    fun leaveClosedChats() {
        if (chatsTabRead == null) return
        val way = ChatsTab.way(chatsTab, ChatsUnlock.unlocked.value)
        // The crash loop's page asks for the PIN itself.
        if (way == ChatsWay.Open || chatsCrashRun && way == ChatsWay.Ask) return
        if (destination == Destination.Chats) destination = Destination.Home
        if (underlay == Destination.Chats) underlay = Destination.Home
    }

    /** A sign out runs (SEC-08): both sign out hosts, the menu's and Settings' page, ask nothing more until it ends. */
    var signingOut by mutableStateOf(false)

    /**
     * The Settings page to open on next, set by [openSettings] and taken by Settings once it is
     * shown (after its PIN, when the lock asks for one).
     */
    var settingsAsk by mutableStateOf<SettingsCategory?>(null)

    /** Settings, on [category]: Home's own way to its settings. */
    fun openSettings(category: SettingsCategory) {
        settingsAsk = category
        go(Destination.Settings)
    }

    // A new shell (a start, another profile) is a new visit: All chats and All.
    private val chatVisit = com.tmplayer.ui.browse.ChatPageVisit.app.also { it.reset() }

    var chatFilter: ChatFilter
        get() = chatVisit.choice.filter
        set(value) { chatVisit.choice = chatVisit.choice.copy(filter = value) }

    /** The Telegram folder chip chosen on the Chats page, or null for [chatFilter]; for this visit only. */
    var chatFolder: Int?
        get() = chatVisit.choice.folder
        set(value) { chatVisit.choice = chatVisit.choice.copy(folder = value) }

    var chatSort by mutableStateOf(ChatSort.Recent)
    var historyTab by mutableStateOf(HistoryTab.Continue)

    /** History's order, one for its three lists: most recent first, or by title. */
    var historySort by mutableStateOf(ChatSort.Recent)

    /** Set by the low storage notification (CP76): Downloads opens with Free up space up. */
    var downloadsOpenFreeUp by mutableStateOf(false)
    /**
     * Set by the player's "Not enough space": Downloads opens with Free up space already up, the
     * device counted as short so Low storage mode is offered. The page clears it once shown.
     */
    var downloadsFreeUp by mutableStateOf(false)

    /** The player refused a video for room: closed, and Downloads open on Free up space. */
    fun freeUpSpace() {
        closePlayer()
        downloadsFreeUp = true
        go(Destination.Downloads)
    }

    /** History, on [tab]. */
    fun showHistory(tab: HistoryTab) {
        historyTab = tab
        go(Destination.History)
    }

    /** The side bar group holding where the window is, which is always open; null on Settings. */
    val currentGroup: NavGroup?
        get() = when (destination) {
            Destination.Chats -> navGroupOf(chatSection)
            Destination.Settings -> null
            else -> NavGroup.Watch
        }

    /** Which slice the Chats page shows, without going there: for a section the side bar no longer offers. */
    fun pickChatSection(section: BrowseSection) {
        if (section == SAVED) openSavedMessages { chatSection = section } else chatSection = section
    }

    /** The chat list, showing [section]. Saved Messages opens as the chat itself. */
    fun showChats(section: BrowseSection) {
        val show = {
            toChats {
                chatSection = section
                enter(Destination.Chats)
            }
        }
        if (section == SAVED) openSavedMessages(show) else show()
    }

    /**
     * Saved Messages is one chat, so it opens over the page it was asked from, rather than as a
     * list holding it alone, which took a second click. [orList] is the old way, for when the
     * chat cannot be found yet.
     */
    private fun openSavedMessages(orList: () -> Unit) {
        knownChats.values.firstOrNull { it.kind == com.tmplayer.data.ChatKind.Saved && com.tmplayer.data.KidsLock.allows(com.tmplayer.data.ChatGate.allowed.value, it.id) }
            ?.let { openChat(it); return }
        Background.scope.launch {
            val saved = com.tmplayer.data.savedMessagesNow()
            withContext(Dispatchers.Main) { if (saved != null) openChat(saved) else orList() }
        }
    }

    /** The chat whose videos are on screen, over whichever destination opened it. */
    var openChat by mutableStateOf<ChatSummary?>(null)
        private set

    /** What the player is showing, or null while browsing. */
    var nowPlaying by mutableStateOf<PlayRequest?>(null)
        internal set

    /**
     * The full player is the thing on screen: a video is open. Back closes it (the resume point
     * is saved by the player) and the page that opened it is what is left; there is no bar that
     * keeps a video playing over a page.
     */
    val playerUp: Boolean get() = nowPlaying != null

    /**
     * Whether the window is fullscreen: the first rung of the Esc ladder, and the last in the
     * big-screen mode, where the whole app is full screen. The player and F11 set it.
     */
    var fullscreen by mutableStateOf(false)

    /** Whether the update popup is open: the side bar item, Settings or the once per version rule. */
    var updatePopup by mutableStateOf(false)

    /** The Buy Me a Coffee window is up, so the storage popup waits for it (SupportAskHost sets it). */
    var supportUp by mutableStateOf(false)

    /** The window's back dispatcher, fed by Esc, Backspace, Alt+Left, Cmd+[ and the mouse. */
    val backStack = BackStack()

    /**
     * Whether the search palette is over the window (Ctrl+K, Cmd+K on a Mac). Its query outlives
     * it, so Esc and Ctrl+K again bring back what was typed, selected.
     */
    var paletteOpen by mutableStateOf(false)

    /** The shell's keyboard sheet, opened by ? and F1 and by Settings' Keyboard shortcuts row (WP-51). */
    var shortcutsOpen by mutableStateOf(false)

    var paletteQuery by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))

    /** When the palette last closed, for [com.tmplayer.ui.browse.SearchLifetime]: null before its first opening. */
    var paletteClosedAtMs: Long? = null

    /** When the player now up was opened, so the time watched does not age the palette's search. */
    private var playerOpenedAtMs: Long? = null

    /**
     * Set with the palette's text when something other than typing opened it ([searchEverywhere]),
     * so the palette runs the search at once rather than waiting for a key.
     */
    var paletteSubmit by mutableStateOf(false)

    /** "Search all chats" from a listing that matched nothing: the palette, open on [text]. */
    fun searchEverywhere(text: String) {
        if (text.isBlank()) return
        paletteQuery = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
        paletteSubmit = true
        paletteOpen = true
    }

    /** Whichever search field the page on screen has; "/" and Ctrl+F focus it. */
    val searchFocus = FocusRequester()

    /** The width a poster asks for in the grids; the toolbar steps it through [POSTER_STEPS]. */
    var posterWidth by mutableStateOf(POSTER_STEPS[1])

    fun stepPoster(direction: Int) {
        val at = POSTER_STEPS.indexOf(posterWidth).coerceAtLeast(0)
        posterWidth = POSTER_STEPS[(at + direction).coerceIn(0, POSTER_STEPS.lastIndex)]
    }

    /** Kept here so leaving a chat comes back to the same place in the list. */
    val chatListState = LazyListState()

    /** The Chats page's scroll in a wide window, where its rows are a grid of cards. */
    val chatGridState = androidx.compose.foundation.lazy.grid.LazyGridState()

    /** Chat titles by id, so a video opened from anywhere can say where it came from. */
    private val chatTitles = mutableMapOf<Long, String>()

    /** The chats the list has shown, by id, so a pane opened from Home or search can go to one. */
    private val knownChats = mutableMapOf<Long, ChatSummary>()

    /**
     * "Open a video's page first" from Settings, mirrored here for every poster to read: a click
     * (or Enter) on a video opens its detail pane and a double click plays it; off, a click plays.
     */
    var detailFirst by mutableStateOf(true)

    /**
     * The detail panes open, the one showing on top: a video opened from a pane's "More like this"
     * lies over the pane it came from, so Esc or Back goes back to that one before closing.
     */
    private val details = com.tmplayer.ui.browse.DetailBackStack<DetailRequest>({ it.item })

    /**
     * The detail pane a video was started from (its Play, a bookmark, a comment's video), with the
     * panes under it, put away while the player is up and shown again when it closes, so leaving
     * the video, or a video that would not play, lands on the pane Play was pressed on rather than
     * on the page behind it. Kept out of the window while the player is up: the pane holds the
     * keyboard's focus and draws over a picture shown under the window. Going anywhere else lets
     * them go.
     */
    private var detailUnderPlayer by mutableStateOf(false)

    /** The detail pane beside or over the page, or null while none is open. */
    val detail: DetailRequest?
        get() = details.top?.page?.takeUnless { detailUnderPlayer }

    /** The poster the showing pane gives the focus back to, after Back from a video opened by it. */
    val detailReturn: com.tmplayer.ui.browse.DetailReturn?
        get() = details.top?.returnTo

    /** Opens a pane afresh, from a poster on a page: any panes open before are let go. */
    fun openDetail(request: DetailRequest) {
        // Home drawn from the disk before Telegram is ready (UX2): the press waits for it.
        if (com.tmplayer.ui.browse.HomeWarmup.waiting) {
            com.tmplayer.ui.browse.HomeWarmup.hold(request.item.title) { openDetail(request) }
            return
        }
        details.open(request)
        detailUnderPlayer = false
    }

    /** Opens another video's pane over the one showing, for "More like this". */
    fun pushDetail(request: DetailRequest) {
        details.push(request)
    }

    /** Turns the showing pane to another copy of the same film, in place. */
    fun turnDetail(request: DetailRequest) {
        details.turn(request)
    }

    /**
     * Back to the pane under this one, or, on the last, closes it and gives focus back to the
     * poster it came from.
     */
    fun closeDetail() {
        val open = detail ?: return
        if (!details.back()) open.onClosed()
    }

    /** Closes every pane at once (a click on the scrim), focus back to the first one's poster. */
    fun closeAllDetails() {
        if (detail == null) return
        val first = details.entries.firstOrNull()?.page
        details.clear()
        first?.onClosed?.invoke()
    }

    fun chatOf(chatId: Long): ChatSummary? = knownChats[chatId]

    /** The named lists' page (HX43), shown over Home, by the list it opens on ("" for the first); null while closed. */
    var openList by mutableStateOf<String?>(null)

    /** Home, at the lists' page on list [id]. */
    fun openLists(id: String = "") {
        go(Destination.Home)
        openList = id
    }

    /**
     * Ctrl+J (Cmd+J) and the bar's Downloads button: open Downloads, and the same again from there
     * closes it back to the page it was reached from, as Settings' key does not (it only opens).
     */
    fun toggleDownloads() {
        if (destination == Destination.Downloads) {
            if (modalOpen) closeModal() else go(Destination.Home)
        } else {
            go(Destination.Downloads)
        }
    }

    fun go(to: Destination) {
        if (to == Destination.Chats) toChats { enter(to) } else enter(to)
    }

    private fun enter(to: Destination) {
        chatsDoor.drop()
        openChat = null
        chatToRefocus = null
        folderPage = null
        details.clear()
        detailUnderPlayer = false
        if (to != Destination.Settings) settingsUnlocked = false
        // A panel opened from another panel (Settings to Downloads) keeps the page under both.
        if (to.isModal && !destination.isModal) underlay = destination
        destination = to
        // A chat and a panel over Chats belong to the visit; any other page ends it.
        if (to != Destination.Chats && !(to.isModal && underlay == Destination.Chats)) ChatsUnlock.lock()
    }

    /** The Telegram folder whose page lies over the destination it was opened from; a chat opened from it lies over it. */
    var folderPage by mutableStateOf<Int?>(null)
        private set

    fun showFolder(folderId: Int) {
        openChat = null
        details.clear()
        detailUnderPlayer = false
        folderPage = folderId
    }

    /** "Open on" was followed: once a start, not again when the app's lock comes and goes. */
    var openedOn = false

    fun closeFolder() {
        folderPage = null
    }

    /** The Chats page on a folder's chats. */
    fun showFolderChats(folderId: Int) {
        toChats {
            chatFilter = ChatFilter.All
            chatFolder = folderId
            chatSection = BrowseSection.of(BrowseTab.Chats)
            enter(Destination.Chats)
        }
    }

    fun openChat(chat: ChatSummary) {
        chatTitles[chat.id] = chat.title
        knownChats[chat.id] = chat
        details.clear()
        detailUnderPlayer = false
        openChat = chat
    }

    fun closeChat() {
        chatToRefocus = openChat?.id
        openChat = null
    }

    /** The chat just closed, whose row takes the keyboard focus back on the list it came from. */
    private var chatToRefocus: Long? = null

    /** [chatToRefocus], once: the list that asks first gets it. */
    fun takeChatToRefocus(): Long? = chatToRefocus.also { chatToRefocus = null }

    fun noteChatTitles(chats: List<ChatSummary>) {
        chats.forEach {
            chatTitles[it.id] = it.title
            knownChats[it.id] = it
        }
    }

    fun noteChatTitle(chatId: Long, title: String) {
        if (title.isNotBlank()) chatTitles[chatId] = title
    }

    fun chatTitleOf(chatId: Long): String = chatTitles[chatId].orEmpty()

    /**
     * The one way anything in the window starts a video. The browse pages stay composed under
     * the player, so closing it returns to the same page and scroll position, and a detail pane
     * open at the press comes back with it ([detailUnderPlayer]).
     *
     * @param startFromBeginning true for "Play from start"; false resumes where the viewer left
     *   off, if anywhere.
     * @param here "Play in TMPlayer": this once, whatever the default player is.
     */
    fun openPlayer(item: MediaItem, startFromBeginning: Boolean, here: Boolean = false) {
        // Home drawn from the disk before Telegram is ready (UX2): the press waits for it.
        if (com.tmplayer.ui.browse.HomeWarmup.waiting) {
            com.tmplayer.ui.browse.HomeWarmup.hold(item.title) { openPlayer(item, startFromBeginning, here) }
            return
        }
        // Known gone from Telegram this session (HX21): said in the window, and its kept entries
        // go ([com.tmplayer.data.GoneVideos.follow]), unless a download of it still plays.
        val gone = com.tmplayer.data.GoneVideos.reasonFor(item.chatId, item.messageId)
        if (gone != null && item.versions.size <= 1) {
            Background.scope.launch {
                val downloaded = runCatching { com.tmplayer.desktop.DownloadIndex.fileFor(settings, item.chatId, item.messageId) }.getOrNull() != null
                withContext(Dispatchers.Main) {
                    if (downloaded) openPlayerNow(item, startFromBeginning, here) else notices.tryEmit(com.tmplayer.data.GoneVideos.openMessage(gone))
                }
            }
            return
        }
        openPlayerNow(item, startFromBeginning, here)
    }

    /** "Open in another player" and the Default player setting ([com.tmplayer.desktop.external.ExternalPlayback]). */
    val external: com.tmplayer.desktop.external.ExternalPlayback by lazy {
        com.tmplayer.desktop.external.ExternalSystem.playback(
            scope = kotlinx.coroutines.MainScope(),
            prefs = { extras.prefs },
            resumeAt = { settings.resumeStartFor(com.tmplayer.data.TelegramQualities.upload(it)) },
            notice = { notices.tryEmit(it) },
            closePlayer = { if (nowPlaying != null) closePlayer() },
            playHere = { press ->
                val at = press.atMs ?: 0L
                if (at > 0) com.tmplayer.data.BookmarkJump.request(press.item.chatId, press.item.messageId, at)
                openPlayer(press.item, press.fromStart, here = true)
            },
        )
    }

    /**
     * Lines for the window to show (a snackbar), raised by something with no screen of its own to
     * say them on: opening a video that is gone (HX21).
     */
    val notices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun openPlayerNow(asked: MediaItem, startFromBeginning: Boolean, here: Boolean) {
        val item = com.tmplayer.data.SplitPieces.asPlayed(asked)
        if (item.versions.size <= 1) {
            if (!here && external.takes(item, chatTitleOf(item.chatId), startFromBeginning)) return
            external.playingHere(item)
            if (detail != null) detailUnderPlayer = true
            warmStream(item, fromStart = startFromBeginning)
            if (nowPlaying == null) playerOpenedAtMs = System.currentTimeMillis()
            nowPlaying = PlayRequest(item, startFromBeginning, chatTitleOf(item.chatId))
            return
        }
        // A film posted more than once plays the copy chosen for the viewer (VideoCopies.pick),
        // and the player is handed the others for its Copies menu. Resolve that copy before
        // warming so the actual file Play will open is warmed.
        CopyHandoff.offer(item.versions, item.versions.associate { it.chatId to chatTitleOf(it.chatId) }.filterValues { it.isNotBlank() })
        Background.scope.launch {
            val picked = com.tmplayer.data.SplitPieces.asPlayed(runCatchingCancellable { settings.copyToPlay(item) }.getOrDefault(item))
            if (here || !external.external) warmResolvedStream(picked, fromStart = startFromBeginning)
            withContext(Dispatchers.Main) {
                if (!here && external.takes(picked, chatTitleOf(picked.chatId), startFromBeginning)) return@withContext
                external.playingHere(picked)
                if (detail != null) detailUnderPlayer = true
                if (nowPlaying == null) playerOpenedAtMs = System.currentTimeMillis()
                nowPlaying = PlayRequest(picked, startFromBeginning, chatTitleOf(picked.chatId))
            }
        }
    }

    /**
     * Starts the head and the index of [item]'s stream coming the moment it is asked for
     * ([com.tmplayer.player.StreamWarmup]), unless it plays from the Downloads folder. Also the
     * call for a card under the pointer for a moment, or the details pane's open and Play. A
     * multi-copy film resolves `copyToPlay` first so the actual copy Play will open is warmed.
     */
    fun warmStream(item: MediaItem, fromStart: Boolean = false) {
        com.tmplayer.player.StreamWarmup.noteItemProtection(item)
        if (!item.isJoined && item.parts.size <= 1 && item.fileId <= 0) return
        Background.scope.launch {
            val picked = if (item.versions.size > 1) runCatchingCancellable { settings.copyToPlay(item) }.getOrDefault(item) else item
            warmResolvedStream(picked, fromStart)
        }
    }

    private suspend fun warmResolvedStream(item: MediaItem, fromStart: Boolean) {
        com.tmplayer.player.StreamWarmup.noteItemProtection(item)
        if (item.isJoined) {
            val playable = com.tmplayer.data.SplitPieces.playablePieces(item.pieces)
            if (playable.isEmpty()) return
            val remotePieces = playable.filter { piece ->
                com.tmplayer.desktop.DownloadIndex.fileFor(settings, piece.chatId, piece.messageId) == null
            }
            if (remotePieces.isEmpty()) return
            com.tmplayer.player.StreamWarmup.warmPieces(
                first = playable.first().takeIf { it in remotePieces },
                last = playable.last().takeIf { it.fileId != playable.first().fileId && it in remotePieces },
                archive = com.tmplayer.data.Archives.opensAsContainer(item.fileName) ||
                    com.tmplayer.data.Archives.opensAsContainer(playable.first().fileName),
                canBeSaved = item.canBeSaved,
            )
            return
        }
        val first = if (item.parts.size > 1) item.parts.first() else item
        if (first.fileId <= 0) return
        if (com.tmplayer.desktop.DownloadIndex.fileFor(settings, first.chatId, first.messageId) == null) {
            com.tmplayer.player.StreamWarmup.warm(
                item,
                if (fromStart || item.parts.size > 1) null else ({ settings.resumeStartFor(item) }),
            )
        }
    }

    fun closePlayer() {
        paletteClosedAtMs = com.tmplayer.ui.browse.SearchLifetime.closedAfterWatching(paletteClosedAtMs, playerOpenedAtMs, System.currentTimeMillis())
        playerOpenedAtMs = null
        nowPlaying = null
        // The big-screen mode is full screen for the whole app, not for the video alone.
        if (!BigScreen.on) fullscreen = false
        detailUnderPlayer = false
    }

    // ---- the big-screen mode (plan 8.7) --------------------------------------------------------

    /** The TV bar's items, while the big-screen mode draws it. */
    val tvBar = TvBarFocus()

    /**
     * The page under the bar, as one focus group that remembers the item the remote was last on
     * there ([NavFrame]): Down from the bar and the end of a video go back to it.
     */
    val pageFocus = FocusRequester()

    /** The window's focus, for the arrows nothing on the page took; set by [DesktopShell]. */
    var focusManager: androidx.compose.ui.focus.FocusManager? = null

    /** The remote onto the bar's item for the page on screen (the picture for the pages behind it). */
    fun focusBar(): Boolean {
        if (!tvBar.shown) return false
        return runCatching { tvBar.requesterFor(navPlaceOf(this)).requestFocus(FocusDirection.Enter) }.getOrDefault(false)
    }

    /** The remote back onto the page, on the item it was last on there, else the page's first. */
    fun focusPage(): Boolean = runCatching { pageFocus.requestFocus(FocusDirection.Enter) }.getOrDefault(false)

    /**
     * Back from a page other than Home, the TV's order (focus.ts): from the Chats page's items up
     * to its place on the bar first, then Home, with the remote on Home's place. A page behind
     * the picture goes straight to Home. On the desktop, Home at once.
     */
    fun backFromPage() {
        if (modalOpen) {
            closeModal()
            return
        }
        if (BigScreen.on && destination == Destination.Chats && tvBar.shown && !tvBar.focused) {
            focusBar()
            return
        }
        go(Destination.Home)
        if (BigScreen.on) { val _ = runCatching { tvBar.home.requestFocus() } }
    }

    /**
     * The end of the big-screen mode's Back: with nothing left to close and Home on screen, the
     * remote goes up to the bar, then the window leaves full screen, which is the remote's only
     * way out of it (F11 is the keyboard's).
     */
    private fun lastBack(): Boolean {
        if (tvBar.shown && !tvBar.focused && focusBar()) return true
        if (fullscreen) {
            fullscreen = false
            return true
        }
        return false
    }

    /**
     * An arrow nothing on the page took: Compose's own search for the nearest item that way, so
     * the remote reaches every control, a toolbar's and a dialog's included. Nothing that way:
     * Up goes to the bar, and with nothing focused at all, the page's first item.
     */
    private fun arrow(direction: FocusDirection, key: Key): Boolean {
        // The picture's menu keeps the remote: Up and Down walk it, Left and Right go nowhere.
        if (profileOpen && (key == Key.DirectionLeft || key == Key.DirectionRight)) return true
        val moved = focusManager?.moveFocus(direction) ?: false
        if (moved) return true
        if (direction == FocusDirection.Up && !tvBar.focused && focusBar()) return true
        if (!tvBar.focused) focusPage()
        return true
    }

    /** Puts the cursor in the page's search field. Quietly nothing when the page has none. */
    fun focusSearch() {
        // A chat keeps its search folded into the bar at its foot; opening it is the page's own.
        searchOpener?.let {
            it()
            return
        }
        // A page with no field on screen (Home, Downloads, Settings): Ctrl+F opens the search across
        // every chat rather than doing nothing (WP-51).
        if (!runCatching { searchFocus.requestFocus() }.getOrDefault(false)) paletteOpen = true
    }

    /** Set by a page whose search field is not on screen until asked for (a chat's bar). */
    var searchOpener: (() -> Unit)? = null

    /**
     * The page's own refresh, for F5 and Ctrl+R (Cmd+R): the phone pulls a list down to refresh it,
     * which a mouse and a keyboard have no word for. Each page that can refresh sets it while it
     * is on screen ([RegisterRefresh]); null where there is nothing to refresh.
     */
    var refreshAction: (() -> Unit)? = null

    /** Whether the profile popover over the floating bar is open. */
    /**
     * Where Home's rows were scrolled to when the viewer left Home (first visible item, then its
     * offset), so coming back from Downloads, Chats or Settings finds the rows where they were
     * rather than at the top, laid out as before. Plain fields: nothing reads them while drawing.
     */
    var homeScrollIndex: Int = 0
    var homeScrollOffset: Int = 0

    var profileOpen by mutableStateOf(false)

    /**
     * Whether the Choose chats button and its key may act: signed in, and neither the setup nor the
     * mandatory chat choice (which is the chooser itself) is up. Set by the shell.
     */
    var chooseChatsAllowed by mutableStateOf(false)

    /** Opens Choose chats (the screen Settings' row opens) unless it is up already or not allowed. */
    fun chooseChats(): Boolean {
        if (!chooseChatsAllowed || com.tmplayer.ui.browse.AddChatsState.open) return false
        com.tmplayer.ui.browse.AddChatsRequest.ask()
        return true
    }

    /**
     * Ends the app, set by the window. Ctrl+Q (Cmd+Q) reaches it from any page: a tiling window
     * manager such as sway draws no title bar, so there is no close button to find, and the player
     * already answered Ctrl+Q while the rest of the app did not.
     */
    var quit: (() -> Unit)? = null

    /** Minimises the window, set by the window where there is somewhere to minimise to (Cmd+M on a Mac). */
    var minimize: (() -> Unit)? = null

    /**
     * Whether this shell is what the window shows (HX88, review P3): false while Who's watching?
     * or the open profile's PIN is drawn in its place. The window's shortcuts then leave the shell
     * alone: only the window's own keys (quit, minimise, full screen) still work.
     */
    @Volatile
    var shellShown: Boolean = true

    /**
     * Shortcuts that work wherever focus is, even inside a text field: Ctrl+F (Cmd+F) to search
     * the page, Ctrl+K (Cmd+K) to open or close the search across every chat, Ctrl+, (Cmd+,) for
     * Settings, Ctrl+J (Cmd+J) for Downloads, Ctrl+Shift+A (Cmd+Shift+A) for Choose chats, Ctrl+Q (Cmd+Q) to quit. The command key is the OS's own, as
     * the player reads it: Ctrl on a Mac is a text field's caret key, and Super+Q on Linux belongs
     * to the window manager.
     */
    fun onPreviewKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown || playerUp) return false
        val command = (if (OsInfo.isMac) event.isMetaPressed else event.isCtrlPressed) && !event.isAltPressed
        if (!shellShown) return windowKey(event, command)
        return when {
            command && event.key == Key.Q && quit != null -> {
                quit?.invoke()
                true
            }
            // A Mac's own window keys: Cmd+W closes the window, which is the app's only one, and
            // Cmd+M minimises it. Elsewhere the window manager has its own (Alt+F4, Super+H).
            OsInfo.isMac && command && event.key == Key.W && quit != null -> {
                quit?.invoke()
                true
            }
            OsInfo.isMac && command && event.key == Key.M && minimize != null -> {
                minimize?.invoke()
                true
            }
            // The interface size, as a browser's zoom keys have it (WP-50): Ctrl+= and Ctrl+- step, Ctrl+0 resets.
            command && sizeStep(event.key, event.isShiftPressed) != null -> {
                val direction = sizeStep(event.key, event.isShiftPressed) ?: 0
                Background.scope.launch { val _ = runCatching { InterfaceSize.step(settings, extras.prefs, direction) } }
                true
            }
            command && event.key == Key.K -> {
                paletteOpen = !paletteOpen
                true
            }
            command && event.key == Key.F -> {
                focusSearch()
                true
            }
            // Downloads, the bar's own button's key (R2); again closes it.
            command && event.key == Key.J && !event.isShiftPressed -> {
                toggleDownloads()
                true
            }
            // Choose chats, the person-with-a-plus button's key (Ctrl+A is the picker's own Select all).
            command && event.isShiftPressed && event.key == Key.A -> chooseChats()
            command && event.key == Key.Comma -> {
                go(Destination.Settings)
                true
            }
            // The floating bar's first two places, by the number of their place on it.
            command && event.key == Key.One -> {
                go(Destination.Home)
                true
            }
            command && event.key == Key.Two -> {
                if (chatsInBar && (destination != Destination.Chats || openChat != null || folderPage != null)) {
                    showChats(if (chatSection.onChatsPage) chatSection else BrowseSection.of(BrowseTab.Chats))
                }
                true
            }
            // Full screen from any page, as the player has it: F11, and Ctrl+Cmd+F on a Mac. The
            // big-screen mode's way back into it after Back has left it.
            (event.key == Key.F11 && !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed) ||
                (OsInfo.isMac && event.isCtrlPressed && event.isMetaPressed && event.key == Key.F) -> {
                fullscreen = !fullscreen
                true
            }
            (command && event.key == Key.R) || (event.key == Key.F5 && !event.isAltPressed) -> {
                refreshAction?.invoke()
                refreshAction != null
            }
            else -> false
        }
    }

    /** 1 for Ctrl+= (and Ctrl++, the same key with Shift), -1 for Ctrl+-, 0 for Ctrl+0, else null. */
    private fun sizeStep(key: Key, shift: Boolean): Int? = when (key) {
        Key.Equals, Key.Plus, Key.NumPadAdd -> 1
        Key.Minus, Key.NumPadSubtract -> if (shift) null else -1
        Key.Zero, Key.NumPad0 -> if (shift) null else 0
        else -> null
    }

    /** The window's own keys, the only ones heard while the shell is hidden behind the gate. */
    private fun windowKey(event: KeyEvent, command: Boolean): Boolean = when {
        command && event.key == Key.Q && quit != null -> {
            quit?.invoke()
            true
        }
        OsInfo.isMac && command && event.key == Key.W && quit != null -> {
            quit?.invoke()
            true
        }
        OsInfo.isMac && command && event.key == Key.M && minimize != null -> {
            minimize?.invoke()
            true
        }
        (event.key == Key.F11 && !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed) ||
            (OsInfo.isMac && event.isCtrlPressed && event.isMetaPressed && event.key == Key.F) -> {
            fullscreen = !fullscreen
            true
        }
        else -> false
    }

    /**
     * Whether something sits over the page that Esc should close before it does anything to the
     * window: the profile menu, the search palette, a detail pane or a modal page (Settings).
     * Dialogs are their own layer and take the key before it gets here.
     */
    val transientLayerOpen: Boolean
        get() = profileOpen || paletteOpen || detail != null || modalOpen

    /** No paste opens a link: the app lock's pad is up, or nobody is signed in (Shell sets it). */
    var linkPasteHeld = false

    /** What the clipboard holds as text, or null. Read only on the viewer's own paste; a test sets its own. */
    var clipboardText: () -> String? = {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
    }

    /**
     * Ctrl+V (Cmd+V) with no text field focused: a copied Telegram post or invite opens the search
     * with it, exactly as a drop does. Anything else is left alone without a word.
     */
    private fun pasteLink(): Boolean {
        if (playerUp || linkPasteHeld || transientLayerOpen || shortcutsOpen) return false
        // Another program may hold the clipboard, or hold something that is no text.
        val text = runCatching(clipboardText).getOrNull() ?: return false
        val link = WindowDrop.classify(text, emptyList()) as? WindowDropKind.Link ?: return false
        searchEverywhere(link.text)
        return true
    }

    /**
     * Keys nothing focused wanted: "/" to search (a text field keeps its own slash), and the back
     * keys, which unwind the [backStack] one rung at a time.
     */
    fun onKey(event: KeyEvent): Boolean {
        val remote = remoteKeyOf(event)
        if (isBackKey(event) || remote == RemoteKey.Back) {
            // On a television full screen is the last rung rather than the first: Back unwinds
            // the pages, and only then leaves it.
            if (BigScreen.on) return backStack.handleBack() || lastBack()
            // Esc is spent on the layer over the page (a menu, a pane, Settings) before the window.
            if (fullscreen && !transientLayerOpen) {
                fullscreen = false
                return true
            }
            return backStack.handleBack()
        }
        // Behind the gate (HX88, review P3): Back above is the gate's own (its panels hold the back
        // stack's top while the shell's pages are not drawn); nothing else of the hidden shell moves.
        if (!shellShown) return false
        // Here and not among the preview keys: a text field that is being typed into takes its own paste first.
        val paste = event.key == Key.V && !event.isShiftPressed && !event.isAltPressed &&
            (if (OsInfo.isMac) event.isMetaPressed else event.isCtrlPressed)
        if (paste && event.type == KeyEventType.KeyDown) return pasteLink()
        if (BigScreen.on && !playerUp && event.type == KeyEventType.KeyDown) {
            val plain = !event.isCtrlPressed && !event.isMetaPressed && !event.isAltPressed && !event.isShiftPressed
            val direction = when (event.key) {
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionLeft -> FocusDirection.Left
                Key.DirectionRight -> FocusDirection.Right
                else -> null
            }
            if (direction != null && plain) return arrow(direction, event.key)
            if (remote == RemoteKey.Home) {
                go(Destination.Home)
                val _ = runCatching { tvBar.home.requestFocus() }
                return true
            }
        }
        if (event.type == KeyEventType.KeyDown && !playerUp && !event.isCtrlPressed && !event.isMetaPressed && !event.isAltPressed) {
            // By the character the key types, not by its place: "?" is Shift+/ on a US keyboard and
            // its own key elsewhere, and "/" is Shift+7 on a German one (WP-51).
            val typed = event.utf16CodePoint
            when {
                typed == '?'.code -> {
                    shortcutsOpen = !shortcutsOpen
                    return true
                }
                typed == '/'.code || (event.key == Key.Slash && !event.isShiftPressed) -> {
                    focusSearch()
                    return true
                }
                event.key == Key.F1 && !event.isShiftPressed -> {
                    shortcutsOpen = !shortcutsOpen
                    return true
                }
            }
        }
        return false
    }
}

private val SAVED = BrowseSection.of(com.tmplayer.ui.browse.BrowseTab.Saved)
