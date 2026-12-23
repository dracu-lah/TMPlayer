package com.tmplayer

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tmplayer.demo.shell.DemoChat
import com.tmplayer.demo.shell.DemoHomeData
import com.tmplayer.demo.shell.DemoPhoneChatScreen
import com.tmplayer.demo.shell.DemoTvBar
import com.tmplayer.demo.shell.DemoTvChatScreen
import com.tmplayer.demo.shell.demoChats
import com.tmplayer.demo.shell.demoHome
import com.tmplayer.demo.shell.demoTvNav
import com.tmplayer.demo.shell.demoVideoSearch
import com.tmplayer.demo.shell.demoWatch
import com.tmplayer.i18n.L
import com.tmplayer.promo.PromoCatalog
import com.tmplayer.ui.browse.shelfGrid
import kotlinx.coroutines.runBlocking
import com.tmplayer.data.Account
import com.tmplayer.data.AuthState
import com.tmplayer.ui.auth.LoginScreen
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Translator
import com.tmplayer.data.ThemeChoice
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.HomeRows
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.browse.SeriesOpened
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.BrowseData
import com.tmplayer.ui.browse.BrowseScreen
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.Header
import com.tmplayer.ui.browse.MediaDetailOpened
import com.tmplayer.ui.browse.VideoSearchSource
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.Fuzzy
import kotlinx.coroutines.delay
import com.tmplayer.ui.browse.MediaCard
import com.tmplayer.ui.downloads.DownloadsScreen
import com.tmplayer.ui.browse.TouchMediaScaffold
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.StateScaffold
import com.tmplayer.ui.components.StateAction
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.MediaGridSkeleton
import com.tmplayer.ui.browse.noVideosWithin
import com.tmplayer.ui.browse.STILL_MORE_TO_SEARCH
import com.tmplayer.ui.browse.FIRST_LOAD_TIP
import com.tmplayer.data.SizeFilter
import androidx.compose.foundation.layout.padding
import com.tmplayer.ui.settings.AboutScreen
import com.tmplayer.ui.settings.SettingsPage
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.settings.CoffeeDialog
import com.tmplayer.ui.settings.SupportDialog
import com.tmplayer.ui.settings.LanguageDialog
import com.tmplayer.ui.settings.LanguageNoticeCard
import com.tmplayer.ui.settings.WhatsNewDialog
import com.tmplayer.ui.settings.FeedbackDialog
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tv

/**
 * A promo-build-only fixture used to capture honest UI without exposing a real Telegram account.
 *
 * Start it with `--es screen chats`, `media` or `settings`. The empty, error and loading states have
 * screens of their own: `chats-first` (the first chat list, with its tip, and after fifteen seconds
 * the slow-answer line), and `media` with `--es variant empty-hidden|empty-more|slow|recent`.
 * `--es variant menu` opens the first video's menu over the grid, with its "x GB free" line, and
 * `--es screen downloads` is the Downloads screen, `--es screen support` the support codes over
 * Settings, and `--ei support_rung 1` to `3` (or `--ez support_reminder true`) the support card over the chat list,
 * and `--ez support_thanks true` the thank you state in Settings and About. Add
 * `--ez tv true` to capture the television layout on a phone panel resized to 1920x1080, which is
 * how the TV shots on the site are taken now that the stick is not the only device this app has to look right on.
 *
 * Every picture in here is a demo drawable shipped with this build. Nothing on screen belongs to
 * anybody, which is the point: the shots on the README and the site can be published as they are.
 */
class PromoCaptureActivity : ComponentActivity() {
    private val barsHidden get() = intent.getBooleanExtra("tv", false) || intent.getBooleanExtra("nobars", false)

    /**
     * Hidden again once the window has focus: a phone ignores a hide asked for before the window
     * is attached, so onCreate alone left the bars up there.
     */
    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && barsHidden) hideBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val tv = intent.getBooleanExtra("tv", false)
        // Before setContent, because the whole tree branches on it during the first composition.
        FormFactor.override(tv)
        // The demo pictures are full size, not Telegram's 40 px previews: no blur over them.
        com.tmplayer.data.Thumbnails.softenMini = false
        // `--es fire tv|tablet` answers the Fire OS question as that device would, so the Fire
        // differences (no Watch Next switch, the keyboard's dictation hint) can be seen without one.
        promoFireOs(intent.getStringExtra("fire"))
        // `--ez watchnext true` stops two demo episodes the way the player does on the way out,
        // one part way through and one at the end, through the real rules and the real writer, so
        // the home screen's "Play next" row can be checked without a Telegram account.
        if (intent.getBooleanExtra("watchnext", false)) promoWatchNext()
        // `--ez meta true` turns posters and overviews on over a canned TMDB and AniList, and
        // `--es metakey none|refused|own` sets the TMDB key's state. See [PromoMeta].
        // `--ez poster_thumbs true` gives the films their posters as thumbnails, so Home's wide
        // tiles show letterboxed art over its blurred fill (the setup's Performance pictures).
        PromoMeta.posterThumbnails = intent.getBooleanExtra("poster_thumbs", false)
        // `--es size M|L`: the large made-up library for speed runs, see [com.tmplayer.promo.LargeLibrary].
        PromoMeta.size = com.tmplayer.promo.LargeLibrary.Size.of(intent.getStringExtra("size"))
        PromoMeta.install(applicationContext, intent.getBooleanExtra("meta", false), intent.getStringExtra("metakey"))
        // `--ez channels true` writes Home's rows over the demo library into TMPlayer's channels on
        // the Android TV home screen, through the real planner and writer, so the launcher's
        // "Recently added" row can be checked and captured without a Telegram account. Add
        // `--ez meta true` first for the films' and shows' posters.
        if (intent.getBooleanExtra("channels", false)) promoChannels()
        // `--es orient land` turns a phone sideways, for the landscape check every phone screen gets.
        requestedOrientation = if (tv || intent.getStringExtra("orient") == "land") {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        super.onCreate(savedInstanceState)
        // `--ez nobars true` does the same on a phone: the site's phone shots carry no status bar or
        // gesture pill, and the page fills the whole 1080x2400 rather than leaving a band where
        // the bars were. A swipe from the edge still brings them back for a moment.
        com.tmplayer.ui.browse.ScreenshotBarsOverride.hidden = barsHidden
        if (barsHidden) {
            // A television has no status bar and no gesture pill, and a shot of the TV layout with
            // a phone's clock and battery in the corner would be a picture of something that does
            // not exist.
            WindowCompat.setDecorFitsSystemWindows(window, false)
            hideBars()
        }
        // `--es theme light|dark` pins the appearance, so the site can carry a light picture for
        // its light theme and a dark one for its dark theme rather than showing a black phone on
        // a white page. Written to this build's own preferences, which are its own: the promo
        // application id is separate, so nothing here can touch a real install's setting.
        intent.getStringExtra("theme")?.let { wanted ->
            val choice = when (wanted.lowercase()) {
                "light" -> ThemeChoice.Light
                "dark" -> ThemeChoice.Dark
                "black" -> ThemeChoice.Dark
                else -> ThemeChoice.System
            }
            runBlocking {
                SettingsStore(applicationContext).run {
                    setThemeChoice(choice)
                    // "black" is Dark with the Pure black switch on; every other value turns it off.
                    setPureBlack(wanted.lowercase() == "black")
                }
            }
        }

        // `--es lang en-XA` (or any shipped tag) pins the UI language for the shot, the same way
        // the Settings choice would; "" goes back to following the system.
        promoLanguage(intent.getStringExtra("lang"))
        // `--es online <state>` gives Settings an online subtitles section in that state.
        PromoOnline.install(applicationContext, intent.getStringExtra("online"))

        // `--ez support_thanks true` marks this build's viewer as a supporter, so Settings and About
        // show the thank you state; `--ei support_rung N` is the card of the Nth ask.
        if (intent.getBooleanExtra("support_thanks", false)) {
            runBlocking { SettingsStore(applicationContext).markSupporter() }
        }

        // `--ez firsttip true` shows the chat list's first-run tip (forward a video to Saved
        // Messages); without it the tip stays away, so the usual chat list shots are unchanged.
        com.tmplayer.ui.browse.FirstVideoTipOverride.show = intent.getBooleanExtra("firsttip", false)
        // `--ez metanotice true` shows the grid's one-time note on online metadata; without it the
        // note stays away, so the usual grid shots are unchanged.
        com.tmplayer.ui.browse.MetaNoticeOverride.show = intent.getBooleanExtra("metanotice", false)
        // `--ez metainvite true` shows the one-time invite to turn online metadata on.
        com.tmplayer.ui.browse.MetaNoticeOverride.invite = intent.getBooleanExtra("metainvite", false)

        // `--ez groups_demo true` puts four of the demo chats in the two demo folders and stars
        // three, two of them in no folder.
        val groupsDemo = intent.getBooleanExtra("groups_demo", false)
        runBlocking {
            val store = SettingsStore(applicationContext)
            if (groupsDemo) {
                store.clearFavorites()
                listOf(102L, 103L, 104L).forEach { store.toggleFavorite(it) }
            }
        }
        PromoGroups.demo = groupsDemo

        // `--ez lowend true`: this device counts as short of memory and of storage (CP68), for the
        // setup's Device step, the Settings card and the hint. `--ez lowend false` clears it, and
        // `--ez light_reset true` turns the four recommended settings back to their defaults.
        if (intent.hasExtra("lowend")) {
            com.tmplayer.data.DeviceFitOverride.forced =
                if (intent.getBooleanExtra("lowend", false)) com.tmplayer.data.DeviceFit(true, true) else null
        }
        if (intent.getBooleanExtra("light_reset", false)) {
            runBlocking {
                val store = SettingsStore(applicationContext)
                store.setLowStorageMode(false)
                store.setTrickplay(true)
                store.setEffects(com.tmplayer.data.Effects.Full)
            }
        }
        // `--ez lighter true` is the setup's "Lighter" answer (CP69): "Animations and effects" at Off and, thumbnails while seeking off; `--ez lighter false` is "Full quality". Set here
        // and on the picture cache at once, so the first frame is already drawn the chosen way.
        if (intent.hasExtra("lighter")) {
            val lighter = intent.getBooleanExtra("lighter", false)
            runBlocking {
                val store = SettingsStore(applicationContext)
                store.setEffects(if (lighter) com.tmplayer.data.Effects.Off else com.tmplayer.data.Effects.Full)
                store.setTrickplay(!lighter)
            }
            com.tmplayer.data.Thumbnails.light = lighter
            com.tmplayer.ui.theme.Motion.reduced = lighter
        }
        // `--ez downloads_demo true` fills Downloads with a few demo videos, so the screen's list
        // can be captured with something in it. See [promoDownloads].
        if (intent.getBooleanExtra("downloads_demo", false)) promoDownloads()
        PromoShowOverride.key = intent.getStringExtra("show")?.lowercase() ?: "harbour lines"
        // The store pictures carry no "New" wording (design/play-store/README.md).
        PromoNewBadge.off = intent.getBooleanExtra("no_new", false)
        // `--es variant search` with `--es query "..."`: what the chat's search found for it.
        PromoSearch.query = intent.getStringExtra("query") ?: PromoSearch.query
        val start = intent.getStringExtra("screen") ?: "chats"
        if (start == "signin") {
            // The number field takes focus the moment it appears, which is right in the app and
            // wrong in a screenshot: half the picture would be somebody's keyboard, and the
            // autofill strip above it offers the number of whoever is holding the phone.
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        setContent {
            // The fixture navigates, so one recording can walk from the chat list into a chat and
            // back out the way a viewer would, rather than being three unrelated clips cut together.
            // `--es screen support` is Settings with the "Support TMPlayer" codes open over it, and
            // `--ez support_reminder true` puts the support card over the chat list.
            var screen by remember { mutableStateOf(if (start == "support") "settings" else start) }
            var supporting by remember { mutableStateOf(start == "support") }
            var supportRung by remember {
                mutableStateOf(intent.getIntExtra("support_rung", if (intent.getBooleanExtra("support_reminder", false)) 1 else 0))
            }
            val promoCounters = remember { com.tmplayer.data.SupportReminder.Counters(completedWatches = 7, watchTimeMs = 11L * 60 * 60 * 1000) }
            // `--ez confirm true` puts the sign out prompt over whatever screen is open, so the
            // confirm dialog can be captured beside the other modals.
            var confirming by remember { mutableStateOf(intent.getBooleanExtra("confirm", false)) }
            // `--es overlay language|whatsnew|feedback|tvhint` opens the language picker, the "What's new"
            // sheet or "Report a problem" over the screen, and `--ez language_notice true` puts
            // the "Now in ..." card over the chat list, in whatever language is active.
            var overlay by remember { mutableStateOf(intent.getStringExtra("overlay")) }
            var languageNotice by remember { mutableStateOf(intent.getBooleanExtra("language_notice", false)) }
            var updateDialog by remember { mutableStateOf(intent.getBooleanExtra("update_dialog", false)) }
            TMPlayerTheme {
                // The real app does this from MainActivity, which the fixture does not run
                // through. Without it a light shot carries a white clock on a white status bar,
                // which is a picture of a bug the app does not have.
                val dark = LocalDarkTheme.current
                LaunchedEffect(dark) {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                // The theme's own background, not the television's literal. Painting the dark
                // constant here put a black page behind a light-mode screen, so every light shot
                // taken from this fixture was of something the app never draws.
                // As the app's own shell does: a list keeps still while the focused item is in view.
                com.tmplayer.ui.components.StillWhenVisible(enabled = tv || !com.tmplayer.ui.components.isTouch()) {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    when (screen) {
                        "media" -> {
                            val variant = intent.getStringExtra("variant") ?: "grid"
                            if (tv) {
                                TvMediaScreen(variant)
                            } else {
                                // With the bars hidden the cutout's inset stays: the floating title
                                // clears it but the grid only clears the (gone) status bar, so the
                                // first row slid under the title. The app never hides the bars here;
                                // clearing the cutout draws the grid as a phone with its bar does.
                                val cutout = if (barsHidden) {
                                    Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                                } else {
                                    Modifier
                                }
                                Box(cutout) { PhoneMediaScreen(variant, onBack = { screen = "chats" }) }
                            }
                        }
                        "chats-first" -> PromoChatsScreen(
                            state = UiState.Loading(L.browseLoadingChats, tip = FIRST_LOAD_TIP),
                        )
                        // The number pane, not the QR one. A shipped picture of a real QR is a
                        // working key to an account, which is why the old shot had to be blurred;
                        // an empty number field says the same thing and hides nothing.
                        "signin" -> LoginScreen(
                            state = AuthState.Phone(),
                            onSubmitPassword = {},
                            submitError = null,
                        )
                        // `--es screen signin-qr`: the QR pane, over a link that is not a login.
                        // Its token is the words "TMPlayer demo, not a login" in base64, so the
                        // code on the site opens nothing for anybody who scans it.
                        "signin-qr" -> LoginScreen(
                            state = AuthState.Qr(PROMO_QR_LINK),
                            onSubmitPassword = {},
                            submitError = null,
                        )
                        // The quick tour (CP69), from `--es page videos|home|player|controls|downloads|
                        // tvhome|settings`. Finishing or Skip all goes to the chat list.
                        "tour" -> {
                            val form = com.tmplayer.ui.components.deviceForm()
                            val tour = remember(form) {
                                val pages = com.tmplayer.ui.onboarding.Tour.pages(form)
                                com.tmplayer.ui.onboarding.TourProgress(
                                    pages,
                                    start = pages.indexOfFirst { it.name.equals(intent.getStringExtra("page"), ignoreCase = true) }.coerceAtLeast(0),
                                )
                            }
                            com.tmplayer.ui.onboarding.TourScreen(tour, onDone = { screen = "chats" })
                        }
                        // A page of it from `--es page appearance|playback|subtitles|...`.
                        "settings" -> {
                            val page = SettingsPage.entries.firstOrNull {
                                it.name.equals(intent.getStringExtra("page"), ignoreCase = true)
                            }
                            // A screen of its own, opened from the account's menu: no top bar over it,
                            // as in the app.
                            SettingsScreen(
                                chats = promoChats(),
                                // The demo account at the top, as the signed in one is in the app.
                                account = Account("Demo", "demo", null, 0),
                                onLoggedOut = {},
                                onBack = { screen = "chats" },
                                onOpenAbout = { screen = "about" },
                                initialPage = page,
                                accountFolders = if (intent.getBooleanExtra("folders", false) || groupsDemo) PROMO_FOLDERS else emptyList(),
                            )
                        }
                        "about" -> AboutScreen(onBack = { screen = "settings" })
                        // The Downloads screen as it is, over this build's own empty index: the
                        // storage panel and the "Remove after watching" row.
                        "downloads" -> PromoTvBar(shown = tv, current = null, inProfile = true, go = { screen = it }) {
                            DownloadsScreen(onPlay = {}, onBack = { screen = "chats" })
                        }
                        // Home's rows over demo chats: Continue, two starred chats (one of them
                        // a show), and the newest videos from the rest. `--es variant loading`
                        // leaves the starred rows and Recent waiting, `--es variant empty` is an
                        // account with nothing starred, played or posted.
                        "home" -> PromoChatsScreen(
                            onOpenChat = { screen = "media" },
                            onOpenSettings = { screen = "settings" },
                            onOpenDownloads = { screen = "downloads" },
                            home = intent.getStringExtra("variant") ?: "rows",
                            section = intent.getStringExtra("section"),
                        )
                        else -> PromoChatsScreen(
                            onOpenChat = { screen = "media" },
                            onOpenSettings = { screen = "settings" },
                            onOpenDownloads = { screen = "downloads" },
                            updateVersion = intent.getStringExtra("update"),
                            // `--es section saved|favorites|history` opens on that sidebar entry.
                            section = intent.getStringExtra("section"),
                        )
                    }
                    if (supportRung > 0 && screen == "chats") {
                        CoffeeDialog(
                            counters = promoCounters,
                            asking = true,
                            onLater = { supportRung = 0 },
                            onNever = { supportRung = 0 },
                        )
                    }
                    if (supporting) SupportDialog(onClose = { supporting = false })
                    // `--ez update_dialog true` opens the update popup over the screen, offering
                    // whatever the site's live feed names (this build calls itself x.y.z-promo).
                    if (updateDialog) {
                        LaunchedEffect(Unit) { com.tmplayer.data.Updates.check() }
                        com.tmplayer.ui.update.UpdateDialog(onDismiss = { updateDialog = false })
                    }
                    if (languageNotice && screen == "chats") {
                        val active by Translator.active.collectAsState()
                        LanguageNoticeCard(
                            language = active.tag,
                            onKeep = { languageNotice = false },
                            onChange = { languageNotice = false; overlay = "language" },
                            modifier = Modifier
                                .align(if (tv) Alignment.BottomEnd else Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                                .padding(if (tv) 40.dp else 16.dp),
                        )
                    }
                    when (overlay) {
                        "language" -> LanguageDialog(SettingsStore(applicationContext), onClose = { overlay = null })
                        "whatsnew" -> WhatsNewDialog(onClose = { overlay = null }, onChangelog = { overlay = null })
                        "feedback" -> FeedbackDialog(onClose = { overlay = null })
                        // The CP41 sweep's prompts that the fixture cannot reach on its own: a
                        // Continue watching entry lives in MainActivity, and the online caches
                        // here are empty, which skips the question.
                        "forget" -> TvConfirm(
                            title = L.browseRemoveFromHistoryTitle,
                            message = L.browseRemoveFromHistoryMessage(title = "The Quiet Orbit"),
                            detail = L.browseRemoveSelectedDetail,
                            confirmLabel = L.commonRemove,
                            onConfirm = { overlay = null },
                            onDismiss = { overlay = null },
                        )
                        "online-cache" -> TvConfirm(
                            title = L.confirmOnlineCacheTitle,
                            message = L.confirmOnlineCacheMessage(size = "2.4 MB"),
                            confirmLabel = L.commonClear,
                            onConfirm = { overlay = null },
                            onDismiss = { overlay = null },
                        )
                        // The television's one-time browse hint, as it sits over the first chat list.
                        "tvhint" -> com.tmplayer.ui.browse.TvBrowseHintCard(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
                        )
                        // The one-time hint after a stutter (CP68): the phone's bar, the TV's dialog.
                        "devicehint" -> {
                            val store = remember { SettingsStore(applicationContext) }
                            val light by store.lightSettings.collectAsState(initial = null)
                            val now = light
                            if (now != null) {
                                val list = com.tmplayer.ui.onboarding.recommendationsAfterStruggle(
                                    com.tmplayer.ui.onboarding.rememberDeviceFit(),
                                    now,
                                    com.tmplayer.ui.onboarding.rememberSeekThumbnailsShown(),
                                )
                                if (tv) {
                                    TvConfirm(
                                        title = L.deviceHintTitle,
                                        message = L.deviceHintBody,
                                        confirmLabel = L.deviceApply,
                                        cancelLabel = L.deviceNotNow,
                                        destructive = false,
                                        focusConfirm = true,
                                        extra = { com.tmplayer.ui.onboarding.RecommendationList(list) },
                                        onConfirm = { overlay = null },
                                        onDismiss = { overlay = null },
                                    )
                                } else {
                                    com.tmplayer.ui.onboarding.DeviceHintBar(
                                        onApply = { overlay = null },
                                        onNotNow = { overlay = null },
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .windowInsetsPadding(WindowInsets.safeDrawing)
                                            .padding(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (confirming) {
                        val s = com.tmplayer.ui.i18n.LocalStrings.current
                        TvConfirm(
                            title = s.settingsSignOutTitle,
                            message = s.settingsSignOutMessage,
                            confirmLabel = s.settingsSignOutConfirm,
                            onConfirm = { confirming = false },
                            onDismiss = { confirming = false },
                        )
                    }
                }
                }
            }
        }
    }
}

private const val PROMO_QR_LINK = "tg://login?token=VE1QbGF5ZXIgZGVtbywgbm90IGEgbG9naW4"

/** The query `--es variant search` shows, and its results. */
private object PromoSearch {
    @Volatile
    var query = "harbor lines"

    /** Family Trips' videos matched as the chat's search would, every file on its own. */
    fun results(): List<MediaItem> = Fuzzy.rank(promoMedia(), query) { it.searchText }
}

private val PROMO_FOLDERS = listOf(ChatFolderSummary(1, "Shows"), ChatFolderSummary(2, "Family"))

/** `--ez groups_demo true`: the demo chats placed in the demo folders (see [promoChats]). */
private object PromoGroups {
    @Volatile
    var demo = false
}

@Composable
private fun promoChats(): List<ChatSummary> {
    // With the groups demo, Trips holds Family Trips and Glider Club and Family the two personal
    // groups; Study Hub and Nature Videos are in no folder, so starring them gives the "Only my
    // folders" prompt two favourites to count.
    val inFolder: (Long) -> List<Int> = { id ->
        val folder = when (id) {
            PromoCatalog.CINEMA, PromoCatalog.ANIME -> 1
            PromoCatalog.CLIPS, PromoCatalog.FAMILY -> 2
            else -> null
        }
        if (PromoGroups.demo && folder != null) listOf(folder) else emptyList()
    }
    return demoChats(PromoMeta.chats, PromoMeta.pictures, inFolder)
}

@Composable
private fun PromoChatsScreen(
    onOpenChat: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    state: UiState<BrowseData>? = null,
    updateVersion: String? = null,
    /** Null for the chat list; otherwise Home, in the named variant (see the "home" screen). */
    home: String? = null,
    /** A [BrowseTab] by name, any case, to open on instead of the default. */
    section: String? = null,
) {
    val chats = promoChats()
    // Picking a tab moves the highlight, so a walk down the sidebar shows its groups following.
    var picked by remember {
        val named = BrowseTab.entries.firstOrNull { it.name.equals(section, ignoreCase = true) }
        mutableStateOf<BrowseSection>(BrowseSection.of(named ?: if (home != null) BrowseTab.Home else BrowseTab.Chats))
    }
    val account = Account("Demo", "demo", null, 0)
    val homeData = promoHome(home)
    // The television's top bar, which BrowseScreen draws only when it is handed the bar's
    // places; without it the TV layout has nothing to draw.
    val tvNav = if (FormFactor.isTv(androidx.compose.ui.platform.LocalContext.current)) {
        promoTvNav(
            account = account,
            onHome = { picked = BrowseSection.of(BrowseTab.Home) },
            onChats = { picked = BrowseSection.of(BrowseTab.Chats) },
            onSettings = onOpenSettings,
            onDownloads = onOpenDownloads,
            onFavourites = { picked = BrowseSection.of(BrowseTab.Favorites) },
            onHistory = { picked = BrowseSection.of(BrowseTab.History) },
        )
    } else {
        null
    }
    BrowseScreen(
        tvNav = tvNav,
        state = state ?: UiState.Content(BrowseData(chats, account)),
        favorites = homeData?.favourites ?: PromoMeta.favourites,
        continueWatching = homeData?.continueWatching.orEmpty(),
        homeRows = homeData?.let {
            remember(it) {
                // Home as the app builds it: filled from the chats with videos, starred first.
                HomeRows.build(
                    it.continueWatching,
                    HomeRows.homeChats(chats, it.favourites, it.recent),
                    it.loaded,
                    it.recent,
                    watchLater = it.watchLater,
                    fresh = it.fresh,
                    recentMinStarred = 1,
                    starred = it.favourites,
                    autoFill = true,
                )
            }
        }.orEmpty(),
        homeArt = homeData?.art.orEmpty(),
        homeWatch = PROMO_WATCH,
        onRetry = {},
        onRefresh = {},
        onOpenChat = { onOpenChat() },
        onResumeMedia = {},
        onOpenSettings = onOpenSettings,
        onOpenDownloads = onOpenDownloads,
        onToggleFavorite = {},
        picked = picked,
        onPickTab = { picked = it },
        updateVersion = updateVersion,
        videoSearch = promoVideoSearch(),
    )
}

/**
 * Telegram's `searchMessages` across every chat, faked over the demo videos: the clips spread over
 * the demo chats, matched forgivingly against the file name, eight to a page after a short wait, so
 * "Searching every chat", the results and paging can all be captured.
 *
 * Two made-up reposts of Trip to the coast in other demo chats give the search a card with copies
 * across chats to show. The chat type filter is honoured, and each page names its chats, as
 * Telegram's does.
 */
@Composable
private fun promoVideoSearch(): VideoSearchSource {
    val pool = remember {
        PromoMeta.large?.let { return@remember it.all }
        val orbit = PromoMeta.library.quietOrbit
        val reposts = listOf(
            orbit.copy(chatId = PromoCatalog.FAMILY, messageId = 7_001, fileId = 7_001, fileName = "Trip to the coast, short cut.mp4", sizeBytes = orbit.sizeBytes / 3, date = orbit.date - 400, onDevice = false),
            orbit.copy(chatId = PromoCatalog.CLIPS, messageId = 7_002, fileId = 7_002, fileName = "Trip to the coast, phone copy.mp4", sizeBytes = orbit.sizeBytes / 6, date = orbit.date - 900, onDevice = false),
        ).map { it.copy(title = it.fileName) }
        PromoMeta.library.all + reposts
    }
    return demoVideoSearch(pool, PromoMeta.chats, PromoMeta.pictures)
}

/** Home over the demo library, in the variant `--es variant` names. */
private fun promoHome(variant: String?): DemoHomeData? {
    variant ?: return null
    val large = PromoMeta.large
    if (large != null && variant != "loading" && variant != "empty") {
        return DemoHomeData(large.favourites, large.continueWatching, large.byChat, large.all, large.art, large.watchLater)
    }
    return demoHome(PromoMeta.library, PromoCatalog.CINEMA, loading = variant == "loading", empty = variant == "empty")
}

/** The phone's chat listing over the demo's Family Trips chat, in the variant `--es variant` names. */
@Composable
private fun PhoneMediaScreen(variant: String, onBack: () -> Unit = {}) {
    val media = promoMedia()
    val series = promoSeries(variant)
    DemoPhoneChatScreen(
        chat = promoChat(series?.files ?: media),
        onBack = onBack,
        state = promoState(variant),
        initialHeld = detailVariant(variant, media),
        startSearching = variant == "recent",
        opened = { series?.Opened() },
    )
}

/** The Family Trips chat over [items], as the shared chat screens take it. */
private fun promoChat(items: List<MediaItem>) = DemoChat(
    title = PromoMeta.chatTitle(PromoCatalog.CINEMA),
    miniThumbnail = cinemaAvatar(),
    items = items,
    watch = PROMO_WATCH,
    isFresh = { show -> !PromoNewBadge.off && (PROMO_WATCH.newEpisodes(show) > 0 || show.key in PROMO_FRESH_SHOWS) },
    chatTitleOf = PromoMeta::chatTitle,
    recentSearches = PROMO_RECENT,
)

/** The variant's video for the panel: the first, stopped part way, or in a protected chat. */
private fun detailVariant(variant: String, media: List<MediaItem>): MediaItem? = when (variant) {
    "menu" -> media.first()
    // The film part way through, for its poster and overview with `--ez meta true`, or the line offering them without.
    "meta" -> PromoMeta.film
    "resume" -> PromoMeta.film
    "protected" -> media[1].copy(canBeSaved = false)
    else -> null
}

@Composable
private fun TvMediaScreen(variant: String) {
    val searching = variant == "search"
    val media = if (searching) remember { PromoSearch.results() } else promoMedia()
    val series = promoSeries(variant)
    DemoTvChatScreen(
        chat = promoChat(series?.files ?: media),
        state = promoState(variant),
        initialHeld = detailVariant(variant, media),
        query = if (searching) PromoSearch.query else "",
        alwaysShowRecent = variant == "recent",
        grouping = !searching,
        opened = { series?.Opened() },
    )
}

/** The Family Trips chat: the personal trip clips and Harbour Walks recordings. */
private fun promoMedia(): List<MediaItem> = PromoMeta.large?.opened ?: PromoMeta.library.cinema

/**
 * `--es variant series-open`: the chat with the demo shows in it, every file on its own as the real
 * grid lists them, and the first show's page open over it (a bottom sheet on the phone, a page on
 * the TV). `--es show "skybound academy"` opens that show's page instead of Harbour Lines'.
 */
private class PromoSeries(
    val files: List<MediaItem>,
    private val opened: Series?,
    private val close: () -> Unit,
) {
    @Composable
    fun Opened() {
        val show = opened ?: return
        SeriesOpened(series = show, watch = PROMO_WATCH, onPlay = {}, onDismiss = close, onDownload = null)
    }
}

@Composable
private fun promoSeries(variant: String): PromoSeries? {
    if (variant != "series-open") return null
    val media = promoSeriesMedia()
    val arranged = remember(media) { SeriesShelf.arrange(media) }
    var open by remember { mutableStateOf(true) }
    return PromoSeries(
        files = media,
        opened = arranged.firstNotNullOfOrNull { (it as? ShelfEntry.Show)?.series?.takeIf { s -> s.key == PromoShowOverride.key } }
            ?.takeIf { open },
        close = { open = false },
    )
}

/** The clip sets with unseen items, for the "New" badge (see [PromoCatalog.Library.newEpisodes]). */
private val PROMO_FRESH_SHOWS = setOf("harbour walk", "glider club")

/** `--ez no_new true`: no "New" badge on any tile, for the store pictures. */
private object PromoNewBadge {
    @Volatile
    var off = false
}

/**
 * The demo's clip sets together, with the personal trip clips after them.
 */
private fun promoSeriesMedia(): List<MediaItem> = PromoMeta.large?.opened ?: PromoMeta.library.let { it.anime + it.nature + it.cinema }

/** The clip set `--es variant series-open` opens, by its key; `--es show` sets it. */
private object PromoShowOverride {
    var key = "harbour walk"
}

/** Where the demo viewer is: see [PromoCatalog.Library]. */
private val PROMO_WATCH: SeriesWatch
    get() = PromoMeta.large?.let { SeriesWatch(point = it::point, finished = { false }) } ?: demoWatch(PromoMeta.library)

/** What the fixture's recent-search chips say: the kind of thing somebody types into a chat. */
private val PROMO_RECENT = listOf("coast", "harbour", "lesson 03", "glider")

/**
 * The media screen's states, as the view model would publish them, for `--es variant`. Null for
 * the variants that draw the grid itself.
 */
private fun promoState(variant: String): UiState<Unit>? = when (variant) {
    "empty-hidden" -> UiState.Empty(
        L.gridSmallHiddenAll(12),
        StateAction.ShowSmall,
        icon = com.tmplayer.ui.icons.TmIcons.FilterHorizontal,
    )
    "empty-more" -> UiState.Empty(STILL_MORE_TO_SEARCH, StateAction.KeepLooking)
    "slow" -> UiState.Loading(L.browseFindingVideos)
    else -> null
}

/** See `--ez watchnext true` above. Honours the setting, so it writes nothing while that is off. */
private fun ComponentActivity.promoWatchNext() {
    val context = applicationContext
    val supported = com.tmplayer.data.DeviceQuirks.remote(context).watchNextSupported
    fun episode(n: Int) = com.tmplayer.data.WatchNext.Video(
        chatId = 1, messageId = n.toLong(), fileId = n, title = "Coastal walk, part $n",
        chatTitle = "Outdoor Walks", sizeBytes = 140_000_000, durationSec = 2_634,
    )
    Thread {
        val enabled = runBlocking { SettingsStore(context).watchNextNow() }
        val now = System.currentTimeMillis()
        val changes = com.tmplayer.data.WatchNext.changesFor(episode(2), 2_600_000, 2_634_000, now - 60_000, episode(3), enabled, supported) +
            com.tmplayer.data.WatchNext.changesFor(episode(4), 1_265_000, 2_634_000, now, episode(5), enabled, supported)
        android.util.Log.i("TMPlayerPromo", "Watch Next changes: $changes")
        runBlocking { com.tmplayer.data.WatchNextPublisher.apply(context, changes) }
    }.start()
}

/**
 * See `--ez downloads_demo true` above: four demo videos recorded as downloads, each over a sparse
 * file of its full size in this build's own cache, so the rows read as whole downloads without the
 * gigabytes ever being written. Anything recorded before is dropped first.
 */
private fun ComponentActivity.promoDownloads() {
    val dir = java.io.File(cacheDir, "promo-downloads").apply { deleteRecursively(); mkdirs() }
    runBlocking {
        val store = SettingsStore(applicationContext)
        store.downloadsNow().forEach { store.forgetDownload(it.chatId, it.messageId) }
        (PromoMeta.large?.downloads ?: PROMO_DOWNLOADS.mapNotNull { part -> PromoMeta.library.all.firstOrNull { part in it.fileName } })
            .forEachIndexed { index, item ->
                val file = java.io.File(dir, item.fileName)
                java.io.RandomAccessFile(file, "rw").use { it.setLength(item.sizeBytes) }
                // A record needs a file id; the demo videos have none, never having been in TDLib.
                store.noteDownload(item.copy(fileId = PROMO_DOWNLOAD_IDS + index), PromoMeta.chatTitle(item.chatId), file.path)
            }
    }
}

/**
 * The demo videos [promoDownloads] keeps, by a part of each file name: two club clips and two
 * lessons, small enough together to sit inside the emulator's free space as the panel draws it.
 */
private val PROMO_DOWNLOADS = listOf("Sunset ridge", "Club workshop", "Lesson 04", "Lesson 03")
private const val PROMO_DOWNLOAD_IDS = 900_000

/** See `--ez channels true` above. Honours the setting, so it writes nothing while that is off. */
private fun ComponentActivity.promoChannels() {
    val context = applicationContext
    val library = PromoMeta.library
    // The demo videos' pictures are this build's drawables, not Telegram thumbnails: each card's
    // picture is written out from the video's own frame, found by its name. The videos the library
    // keeps without a picture (the in-app tiles show the generated cover there) wear a demo frame
    // that suits them, as a real upload's thumbnail would be what the launcher gets.
    val frames = java.io.File(context.cacheDir, "promo-channel-art").apply { mkdirs() }
    com.tmplayer.data.TvChannelsPublisher.fixtureArt = { art ->
        val item = library.all.firstOrNull { it.nameForParsing == art.name && it.caption == art.caption }
        val bytes = item?.miniThumbnail ?: item?.let { PromoMeta.pictures.bytes(promoChannelFrame(it)) }
        bytes?.let {
            java.io.File(frames, "${art.key.hashCode().toUInt()}.jpg").apply { if (!isFile) writeBytes(it) }
        }
    }
    Thread {
        if (!runBlocking { SettingsStore(context).tvChannelsNow() }) return@Thread
        val chats = PromoCatalog.chats.map { ChatSummary(it.id, it.title, null, 0, it.kind) }
        // As Home builds them: its own chats, starred or not.
        val rows = HomeRows.build(
            library.continueWatching,
            HomeRows.homeChats(chats, library.favourites, library.all),
            library.byChat,
            library.all,
            watchLater = library.watchLater,
            fresh = library.newEpisodes,
            recentMinStarred = 1,
            autoFill = true,
        )
        val plan = com.tmplayer.data.TvChannels.plan(
            rows = rows,
            allowed = null,
            chatTitle = PromoCatalog::chatTitle,
            progress = { chat, message -> library.all.firstOrNull { it.chatId == chat && it.messageId == message }?.let(library::point) },
            art = library.art,
        ).orEmpty()
        android.util.Log.i("TMPlayerPromo", "channel cards: ${plan.size}")
        runBlocking {
            com.tmplayer.data.TvChannelsPublisher.publish(context, plan) { channel ->
                when (channel) {
                    com.tmplayer.data.TvChannels.Channel.Recent -> L.homeChannelRecent
                    com.tmplayer.data.TvChannels.Channel.WatchLater -> L.homeRowWatchLater
                    com.tmplayer.data.TvChannels.Channel.NewEpisodes -> L.homeRowNewEpisodes
                }
            }
        }
    }.start()
}

/** A demo frame for a video the library keeps without a picture, for its home screen card. */
private fun promoChannelFrame(item: MediaItem): String = when {
    item.chatId == PromoCatalog.STUDY -> "demo_tutorial"
    "Harbour walk" in item.fileName -> "promo_harbour_lines_backdrop"
    "Street food" in item.fileName -> "demo_kitchen"
    "Mountain ride" in item.fileName -> "demo_forest"
    else -> "demo_workshop"
}

/** `tv` or `tablet` answers the Fire OS question as that device would; anything else leaves it. */
internal fun promoFireOs(asked: String?) {
    when (asked) {
        "tv" -> com.tmplayer.data.DeviceQuirks.override(com.tmplayer.data.FireOs.Kind.Tv)
        "tablet" -> com.tmplayer.data.DeviceQuirks.override(com.tmplayer.data.FireOs.Kind.Tablet)
    }
}

/** Saves [tag] as the UI language and switches to it now, ahead of the first composition. */
internal fun ComponentActivity.promoLanguage(asked: String?) {
    // Whatever language is asked for, English gets the promo wording: see [PromoWording].
    PromoWording.install(this)
    // `--es lang system` follows the system again: adb cannot pass an empty string.
    val tag = if (asked == "system") "" else asked ?: return
    runBlocking { SettingsStore(applicationContext).setLanguage(tag) }
    Translator.select(tag, com.tmplayer.data.AppLocales.system(applicationContext))
}

/** The Family Trips chat's picture, for the listing's header as the chat list shows it. */
private fun cinemaAvatar(): ByteArray? =
    PromoCatalog.chats.first { it.id == PromoCatalog.CINEMA }.avatar?.let(PromoMeta.pictures::bytes)

/** The top bar's places over the demo library, for the television layout. */
internal fun promoTvNav(
    account: Account = Account("Demo", "demo", null, 0),
    onHome: () -> Unit = {},
    onChats: () -> Unit = {},
    onSettings: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onFavourites: () -> Unit = {},
    onHistory: () -> Unit = {},
) = demoTvNav(account, PromoMeta.favourites.size, onHome, onChats, onSettings, onDownloads, onFavourites, onHistory)

/**
 * Downloads under the television's top bar, as MainActivity puts it; a tab picked on it, or a
 * row of the account's menu, goes to that fixture screen.
 */
@Composable
private fun PromoTvBar(
    shown: Boolean,
    current: com.tmplayer.ui.browse.TvBarTab?,
    inProfile: Boolean,
    go: (String) -> Unit,
    content: @Composable () -> Unit,
) = DemoTvBar(
    shown = shown,
    current = current,
    inProfile = inProfile,
    account = Account("Demo", "demo", null, 0),
    favoriteCount = PromoMeta.favourites.size,
    go = go,
    content = content,
)
