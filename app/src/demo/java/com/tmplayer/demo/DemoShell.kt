package com.tmplayer.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRows
import com.tmplayer.data.MediaItem
import com.tmplayer.demo.shell.DemoChat
import com.tmplayer.demo.shell.DemoPhoneChatScreen
import com.tmplayer.demo.shell.DemoTvBar
import com.tmplayer.demo.shell.DemoTvChatScreen
import com.tmplayer.demo.shell.demoChats
import com.tmplayer.demo.shell.demoTvNav
import com.tmplayer.demo.shell.demoVideoSearch
import com.tmplayer.promo.PromoCatalog
import com.tmplayer.ui.browse.BrowseData
import com.tmplayer.ui.browse.BrowseScreen
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.DemoDetailDownloads
import com.tmplayer.ui.browse.LocalDemoDownloads
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.settings.AboutScreen
import com.tmplayer.ui.settings.DemoSettings
import com.tmplayer.ui.settings.SettingsScreen

/** What the demo's screens ask of their activity: the player, the download service, leaving. */
internal class DemoActions(
    val play: (DemoClip) -> Unit,
    /** Restart and Play from start: the clip from 0, not from the Resume point. */
    val playFromStart: (DemoClip) -> Unit = play,
    val download: (DemoClip) -> Unit,
    val leave: () -> Unit,
)

/** The demo's screens, by name, so the open one survives the activity being rebuilt. */
internal object DemoScreen {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val DOWNLOADS = "downloads"
    private const val CHAT = "chat:"

    fun chat(id: Long) = "$CHAT$id"

    fun chatOf(screen: String): Long? = screen.removePrefix(CHAT).takeIf { screen.startsWith(CHAT) }?.toLongOrNull()
}

/**
 * The reviewer demo's shell (CP35): the app's own Home, chats, a chat's grid, video pages, search,
 * Downloads and Settings, drawn over [library] with no view model and no Telegram. Home carries the
 * "Demo mode" banner; the three sample videos play and download through [actions], every other
 * video says it is browse only ([showBrowseOnlyNote]). Stars are kept in memory, and what the
 * shared screens write (watched, Watch later, settings) goes to the demo's in-memory copy
 * ([com.tmplayer.data.DataSandbox]). Back at the root, the banner's Sign in and Settings' Sign in
 * row all leave the demo. [openDownloads] going up opens Downloads (the notification's tap).
 */
@Composable
internal fun DemoShell(
    library: DemoLibrary,
    pictures: PromoCatalog.Pictures,
    actions: DemoActions,
    openDownloads: Int = 0,
    start: String = DemoScreen.HOME,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val tv = FormFactor.isTv(context)
    var screen by rememberSaveable { mutableStateOf(start) }
    var pickedName by rememberSaveable { mutableStateOf(BrowseSection.encode(BrowseSection.of(BrowseTab.Home))) }
    val picked = BrowseSection.decode(pickedName) ?: BrowseSection.of(BrowseTab.Home)
    val pick: (BrowseSection) -> Unit = { pickedName = BrowseSection.encode(it) }
    var favourites by remember { mutableStateOf(library.favourites) }
    LaunchedEffect(openDownloads) { if (openDownloads > 0) screen = DemoScreen.DOWNLOADS }

    val account = remember(s) { Account(s.demoAccount, "", null, 0) }
    val chatList = remember(s) {
        library.chats.map { chat -> if (chat.id == DemoClips.CHAT_ID) PromoCatalog.Chat(chat.id, s.demoChatSamples, chat.avatar, chat.kind) else chat }
    }
    val chats = demoChats(chatList, pictures)
    val titleOf: (Long) -> String = { id -> chatList.firstOrNull { it.id == id }?.title.orEmpty() }
    val watch = remember(library) { SeriesWatch(point = library::point, finished = library::isFinished) }
    // The page's Restart marks the clip, then its play follows: that one starts at 0.
    val restarted = remember { mutableSetOf<String>() }
    val playClip: (DemoClip) -> Unit = { clip -> if (restarted.remove(clip.slug)) actions.playFromStart(clip) else actions.play(clip) }
    val play: (MediaItem) -> Unit = { item -> library.clipFor(item)?.let(playClip) ?: showBrowseOnlyNote(context) }
    val playAt: (Long, Long) -> Unit = { chatId, messageId -> DemoClips.find(chatId, messageId)?.let(actions.play) ?: showBrowseOnlyNote(context) }
    val download: (MediaItem) -> Unit = { item -> library.clipFor(item)?.let(actions.download) ?: showBrowseOnlyNote(context) }
    val home = { screen = DemoScreen.HOME }

    val chatId = DemoScreen.chatOf(screen)
    // What each clip's page shows of its download: the ring, then Downloaded (the page is the app's own).
    val downloadStates by DemoDownloads.state.collectAsStateWithLifecycle()
    val downloadView = remember(downloadStates, library) {
        DemoDetailDownloads(
            state = { item ->
                when (val now = library.clipFor(item)?.let { downloadStates[it.slug] }) {
                    null, is DemoDownload.Failed -> null
                    DemoDownload.Waiting -> DemoDetailDownloads.State.Coming(0f)
                    is DemoDownload.Running -> DemoDetailDownloads.State.Coming(if (now.total > 0) (now.done.toFloat() / now.total).coerceIn(0f, 1f) else 0f)
                    is DemoDownload.Done -> DemoDetailDownloads.State.Saved
                }
            },
            cancel = { item -> library.clipFor(item)?.let { DemoDownloads.cancel(context, it.slug) } },
            startOver = { item -> library.clipFor(item)?.let { restarted += it.slug } },
        )
    }
    CompositionLocalProvider(LocalDemoDownloads provides downloadView) {
        when {
            chatId != null -> {
                BackHandler(onBack = home)
                val chat = DemoChat(
                    title = titleOf(chatId),
                    miniThumbnail = chatList.firstOrNull { it.id == chatId }?.avatar?.let(pictures::bytes),
                    items = library.byChat[chatId].orEmpty(),
                    watch = watch,
                    isFresh = { false },
                    chatTitleOf = titleOf,
                )
                if (tv) {
                    DemoTvChatScreen(chat, onBack = home, onPlay = play, onDownload = download)
                } else {
                    DemoPhoneChatScreen(chat, onBack = home, onPlay = play, onDownload = download)
                }
            }
            screen == DemoScreen.SETTINGS -> {
                // The caller's own Back, composed first as MainActivity's is: it leaves Settings.
                BackHandler(onBack = home)
                SettingsScreen(
                    chats = chats,
                    account = account,
                    onLoggedOut = {},
                    onBack = home,
                    onOpenAbout = { screen = DemoScreen.ABOUT },
                    accountFolders = emptyList(),
                    demo = remember(actions) { DemoSettings(onSignIn = actions.leave, credits = DemoClips.all.joinToString("\n") { DemoLibrary.creditOf(it) }) },
                )
            }
            screen == DemoScreen.ABOUT -> {
                BackHandler { screen = DemoScreen.SETTINGS }
                AboutScreen(onBack = { screen = DemoScreen.SETTINGS })
            }
            screen == DemoScreen.DOWNLOADS -> DemoTvBar(
                shown = tv,
                current = null,
                inProfile = true,
                account = account,
                favoriteCount = favourites.size,
                go = { name ->
                    screen = if (name == DemoScreen.SETTINGS) DemoScreen.SETTINGS else DemoScreen.HOME
                    if (name == "chats") pick(BrowseSection.of(BrowseTab.Chats))
                    if (name == "home") pick(BrowseSection.of(BrowseTab.Home))
                },
            ) {
                DemoDownloadsScreen(
                    onPlay = actions.play,
                    onBack = home,
                    onBrowse = {
                        pick(BrowseSection.of(BrowseTab.Chats))
                        home()
                    },
                )
            }
            else -> {
                // Composed before the browser's own, so it answers only a Back nothing there took: on
                // another tab it goes Home, on Home it leaves the demo (tv-keys.md, Back in the bar).
                BackHandler {
                    if (picked == BrowseSection.of(BrowseTab.Home)) actions.leave() else pick(BrowseSection.of(BrowseTab.Home))
                }
                val tvNav = if (tv) {
                    demoTvNav(
                        account = account,
                        favoriteCount = favourites.size,
                        onHome = { pick(BrowseSection.of(BrowseTab.Home)) },
                        onChats = { pick(BrowseSection.of(BrowseTab.Chats)) },
                        onSettings = { screen = DemoScreen.SETTINGS },
                        onDownloads = { screen = DemoScreen.DOWNLOADS },
                        onFavourites = { pick(BrowseSection.of(BrowseTab.Favorites)) },
                        onHistory = { pick(BrowseSection.of(BrowseTab.History)) },
                    )
                } else {
                    null
                }
                val recent = library.all
                val rows = remember(favourites, chats) {
                    // Home as the app builds it: filled from the chats with videos, starred first.
                    HomeRows.build(
                        library.continueWatching,
                        HomeRows.homeChats(chats, favourites, recent),
                        library.byChat,
                        recent,
                        watchLater = library.watchLater,
                        fresh = library.newEpisodes,
                        recentMinStarred = 1,
                        starred = favourites,
                        autoFill = true,
                    )
                }
                BrowseScreen(
                    tvNav = tvNav,
                    state = UiState.Content(BrowseData(chats, account)),
                    account = account,
                    favorites = favourites,
                    continueWatching = library.continueWatching,
                    watchLater = library.watchLater,
                    homeRows = rows,
                    homeArt = library.art,
                    homeWatch = watch,
                    onRetry = {},
                    onRefresh = {},
                    onOpenChat = { screen = DemoScreen.chat(it.id) },
                    onResumeMedia = { playAt(it.chatId, it.messageId) },
                    onRestartMedia = { rec -> DemoClips.find(rec.chatId, rec.messageId)?.let(actions.playFromStart) ?: showBrowseOnlyNote(context) },
                    onOpenWatchLater = { playAt(it.chatId, it.messageId) },
                    onOpenWatched = { playAt(it.chatId, it.messageId) },
                    onOpenSettings = { screen = DemoScreen.SETTINGS },
                    onOpenDownloads = { screen = DemoScreen.DOWNLOADS },
                    onToggleFavorite = { chat -> favourites = if (chat.id in favourites) favourites - chat.id else favourites + chat.id },
                    onClearFavorites = { favourites = emptySet() },
                    picked = picked,
                    onPickTab = pick,
                    onPlayMedia = { item, _ -> play(item) },
                    videoSearch = demoVideoSearch(recent, chatList, pictures),
                    homeNotice = { DemoBanner(onSignIn = actions.leave) },
                    onDownloadMedia = { item, _ -> download(item) },
                )
            }
        }
    }
}
