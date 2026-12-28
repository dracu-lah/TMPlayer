package com.tmplayer.desktop.ui

import com.tmplayer.ui.theme.Corner
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.tmplayer.ui.components.glideMark
import com.tmplayer.ui.components.glideSlot
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ToastKind
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AppLockSettings
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SettingsGroup
import com.tmplayer.data.SettingsMap
import com.tmplayer.data.SettingsNeed
import com.tmplayer.data.SettingsRow
import com.tmplayer.data.SettingsSearch
import com.tmplayer.ui.settings.LocalSettingsSeek
import com.tmplayer.ui.settings.SettingsSeek
import com.tmplayer.ui.settings.seekable
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.StorageRelocationPlan
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.ThemeChoice
import com.tmplayer.data.UpdateWords
import com.tmplayer.data.Updates
import com.tmplayer.data.release
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.player.SubtitlePosition
import com.tmplayer.player.SubtitleSize
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.ui.components.SubtitlePreview
import com.tmplayer.ui.components.SubtitleSliderRow
import com.tmplayer.ui.components.JumpTarget
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.TmCheckbox
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.lock.AppLockWords
import com.tmplayer.ui.lock.PinPad
import com.tmplayer.ui.lock.PinPurpose
import com.tmplayer.ui.onboarding.SetupStep
import com.tmplayer.ui.theme.SettingsHues
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings' pages, the shared [SettingsGroup]'s names in its order (WP-08, WP-77): Account first
 * (who is signed in, devices, profiles, sign out), then Playback, Subtitles and audio, Downloads
 * and data (with the backup), Appearance and language, Home and library, Privacy and lock,
 * Notifications, Help and About. [Troubleshooting] and [SetupChoices] are pages under Help, opened
 * from its rows and not listed. The mouse in the player is a heading of [Playback], and Home's rows
 * are on [Library]; a television's launcher rows are not on a computer.
 */
enum class SettingsCategory {
    Accounts, Playback, Subtitles, Storage, Appearance, Library, Privacy, Notifications, Help, Troubleshooting, SetupChoices, OwnKeys, About;

    /** The shared group this page is: the same name. */
    val group: SettingsGroup get() = SettingsGroup.of(name) ?: SettingsGroup.Help

    /** The page this one opens from (Help for Troubleshooting and Setup choices), or null for a listed page. */
    val parent: SettingsCategory? get() = group.parent?.let { of(it) }

    internal val icon: androidx.compose.ui.graphics.vector.ImageVector
        get() = when (this) {
            Accounts -> TmIcons.Account
            SetupChoices -> TmIcons.Checklist
            Appearance -> TmIcons.Palette
            Playback -> TmIcons.Play
            Subtitles -> TmIcons.Subtitles
            Library -> TmIcons.Home
            Notifications -> TmIcons.Bell
            Storage -> TmIcons.Download
            Privacy -> TmIcons.Lock
            Help -> TmIcons.Help
            Troubleshooting -> TmIcons.Logs
            OwnKeys -> TmIcons.Lock
            About -> TmIcons.Info
        }

    internal companion object {
        /**
         * The page a setup step's settings also live on, for Setup choices' "Also in": the shared
         * links (SettingsLink), which SettingsMapTest holds to rows the desktop has.
         */
        fun holding(step: SetupStep): SettingsCategory? =
            com.tmplayer.ui.settings.settingsLinkFor(step, DeviceForm.Desktop)?.let { of(it.group) }

        /** The page for [group]. */
        fun of(group: SettingsGroup): SettingsCategory? = entries.firstOrNull { it.name == group.name }

        /**
         * The page a name stored by an earlier version means (a name WP-08 retired maps to where it
         * went: the desktop's "Account" was Privacy and lock), or null for a name nobody used.
         */
        fun fromStored(name: String): SettingsCategory? = SettingsGroup.fromStored(name)?.let { of(it) }
    }
}

/**
 * The pages this build's Settings lists, in order: every one on the desktop. The browser build
 * sets its own shorter list at start (com.tmplayer.web.Main), for the pages it has.
 */
var settingsCategories: List<SettingsCategory> = SettingsCategory.entries.filter { it.group.listed }

/**
 * A page's line in the list in place of the desktop's, for a build whose page holds less: the
 * browser's Notifications has no downloads, storage or updates to speak of. Null keeps the line.
 */
var settingsSummaryOverride: (SettingsCategory) -> String? = { null }

/** A page's name, as its row in the list and its heading say it. */
@Composable
internal fun titleOf(category: SettingsCategory): String {
    val s = LocalStrings.current
    return when (category) {
        SettingsCategory.Accounts -> s.settingsGroupAccount
        SettingsCategory.SetupChoices -> s.settingsRedoSetupChoices
        SettingsCategory.Appearance -> s.settingsPageAppearance
        SettingsCategory.Playback -> s.settingsPlayback
        SettingsCategory.Subtitles -> s.settingsPageSubtitlesAudio
        SettingsCategory.Library -> s.settingsPageHomeLibrary
        SettingsCategory.Notifications -> s.settingsPageNotifications
        SettingsCategory.Storage -> s.settingsPageDownloadsData
        SettingsCategory.Privacy -> s.settingsPagePrivacyLock
        SettingsCategory.Help -> s.settingsHelp
        SettingsCategory.Troubleshooting -> s.settingsPageTroubleshooting
        SettingsCategory.OwnKeys -> s.settingsPageOwnKeys
        SettingsCategory.About -> s.settingsGroupAbout
    }
}

/**
 * Settings on the desktop, organised as the phone's: a list of pages (who is signed in over it),
 * each page its grouped cards of rows; Sign out is on Account and security. A window wide enough for both keeps the
 * list on the left and the open page beside it, as a desktop's preferences window does; a narrow
 * one shows the list, and a page in its place with a Back arrow, as the phone does. Esc goes back
 * there, the arrow keys walk the rows, and Tab reaches every control.
 *
 * [initialCategory] is the page to open on (the wide layout opens on Appearance without one).
 */
@Composable
fun SettingsPage(
    state: ShellState,
    version: String = "",
    /** The chat list as loaded, for the kids lock's picker. */
    chatList: List<com.tmplayer.data.ChatSummary> = emptyList(),
    /** The signed in account, shown over the list; null leaves the header out. */
    account: com.tmplayer.data.Account? = null,
    initialCategory: SettingsCategory? = null,
    /** Told once [initialCategory] has been opened, so a later visit opens on the list again. */
    onInitialTaken: () -> Unit = {},
    /** An About sub page to open on, for the render tests. */
    initialAbout: AboutView? = null,
    /** Whether the Playback Advanced fold starts open (default closed, opened by search or tests). */
    initialAdvancedOpen: Boolean = false,
) {
    // About TMPlayer (and its notices) open as a page under About and help, beside the list like
    // every other page, rather than in Settings' place.
    var aboutView by remember { mutableStateOf(initialAbout) }
    val settings = state.settings
    val supportCounters by settings.supportCounters.collectAsState(initial = SupportReminder.Counters())
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    // The app lock (CP57): a PIN being set, changed or removed takes the page's place.
    val appLock by settings.appLock.collectAsState(initial = AppLockSettings())
    var pinFlow by remember { mutableStateOf<DesktopPinFlow?>(null) }
    var pickingKidsChats by remember { mutableStateOf(false) }
    // Neither the pad nor the Devices page has a page header: the buttons show on their own.
    pinFlow?.let { flow ->
        CoverWindowControls()
        PinFlowPad(flow, state, appLock, scope, toast, onNext = { pinFlow = it }, onKidsChats = { pickingKidsChats = true })
        return
    }
    // The Devices page (CP83), in place of Settings while it is open, so it is behind the same PIN
    // and goes with Settings when the window moves elsewhere.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.tmplayer.ui.settings.DevicesScreenState.open = false } }
    if (com.tmplayer.ui.settings.DevicesScreenState.open) {
        CoverWindowControls()
        com.tmplayer.ui.settings.DevicesScreen(onClose = { com.tmplayer.ui.settings.DevicesScreenState.open = false })
        return
    }
    // Where the sync file and backups are kept (HX87): its page, in place of Settings, the same way.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.tmplayer.ui.settings.SyncChannelScreenState.open = false } }
    if (com.tmplayer.ui.settings.SyncChannelScreenState.open) {
        CoverWindowControls()
        com.tmplayer.ui.settings.SyncChannelScreen(settings, onClose = { com.tmplayer.ui.settings.SyncChannelScreenState.open = false })
        return
    }

    // The page open, by name so it survives a trip to another destination and back.
    var openName by rememberSaveable { mutableStateOf(initialCategory?.name) }
    // Asked for while Settings was already up (or kept): opened all the same.
    LaunchedEffect(initialCategory) {
        val asked = initialCategory ?: return@LaunchedEffect
        openName = asked.name
        onInitialTaken()
    }
    val open = openName?.let { name -> SettingsCategory.fromStored(name) }
    // The search box over the list (U20): its words, kept while a page found by it is open, and
    // the row it is taking the viewer to.
    var searchQuery by com.tmplayer.ui.components.rememberVisitQuery(keep = open != null)
    val seek = remember { SettingsSeek() }
    val searchFocus = remember { FocusRequester() }
    val strings = LocalStrings.current
    LaunchedEffect(open, seek.titles) {
        if (open == null) {
            seek.clear()
            return@LaunchedEffect
        }
        if (seek.titles.isEmpty()) return@LaunchedEffect
        seek.target.arrive()
        kotlinx.coroutines.delay(SEEK_GLOW_MS)
        seek.clear()
    }
    // Setup choices' "Also in": the row to bring the viewer to once its page is open, and the step
    // to come back to, since Back from that page returns to Setup choices.
    var jumpTo by remember { mutableStateOf<SetupStep?>(null) }
    var cameFromStep by remember { mutableStateOf<SetupStep?>(null) }
    // Own keys is linked from two pages: Back goes to the one it was opened from, Home and library otherwise.
    var keysFrom by remember { mutableStateOf<SettingsCategory?>(null) }
    val jumps = remember { SetupStep.entries.associateWith { JumpTarget() } }
    val keyboard = remember { KeyboardFocus() }
    val categoryFocus = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val backFocus = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<SettingsCategory?>(null) }
    val focusManager = LocalFocusManager.current
    // What Esc does: back to the list from a page in the narrow layout, nothing otherwise.
    val escape = remember { mutableStateOf<(() -> Unit)?>(null) }

    var playbackAdvancedOpen by rememberSaveable { mutableStateOf(initialAdvancedOpen) }

    // A search hit or a "Moved to" line: the page the row is on now, open on it.
    val goToRow: (SettingsRow) -> Unit = { row ->
        SettingsCategory.of(row.group)?.let { category ->
            aboutView = null
            cameFromStep = null
            jumpTo = null
            if (row.need == SettingsNeed.Advanced || row.id == "software_decoding" || row.id == "engine") {
                playbackAdvancedOpen = true
            }
            seek.aim(row, DeviceForm.Desktop, strings)
            keysFrom = null
            openName = category.name
        }
    }

    val pages = SettingsPages(
        state = state,
        version = version,
        chatList = chatList,
        jumps = jumps,
        cameFromStep = cameFromStep,
        playbackAdvancedOpen = playbackAdvancedOpen,
        onTogglePlaybackAdvanced = { playbackAdvancedOpen = !playbackAdvancedOpen },
        onJump = { step ->
            SettingsCategory.holding(step)?.let { target ->
                aboutView = null
                cameFromStep = step
                jumpTo = step
                openName = target.name
            }
        },
        onPin = { pinFlow = it },
        onKidsChats = { pickingKidsChats = true },
        onShowAbout = { aboutView = AboutView.Links },
        onOpenPage = { page ->
            aboutView = null
            cameFromStep = null
            jumpTo = null
            keysFrom = SettingsCategory.Subtitles.takeIf { page == SettingsCategory.OwnKeys && openName == SettingsCategory.Subtitles.name }
            openName = page.name
        },
        onMoved = goToRow,
    )

    LaunchedEffect(open, jumpTo) {
        val step = jumpTo ?: return@LaunchedEffect
        if (open == null || open == SettingsCategory.SetupChoices) return@LaunchedEffect
        jumps.getValue(step).arrive()
        jumpTo = null
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .tracksKeyboardFocus(keyboard)
            .onKeyEvent { event ->
                // Ctrl+F (Cmd+F) goes to the search box, as it does in a browser's settings.
                if (event.type == KeyEventType.KeyDown && (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.F) {
                    return@onKeyEvent runCatching { searchFocus.requestFocus() }.isSuccess
                }
                if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return@onKeyEvent false
                when (event.key) {
                    Key.Escape -> escape.value?.let { back ->
                        back()
                        true
                    } ?: false
                    // Up and Down walk the rows, as they walk a list anywhere else in the app; Left
                    // and Right are left to the segments and to crossing between the two panes.
                    Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                    Key.DirectionLeft -> focusManager.moveFocus(FocusDirection.Left)
                    Key.DirectionRight -> focusManager.moveFocus(FocusDirection.Right)
                    else -> false
                }
            },
    ) {
        val wide = maxWidth >= TWO_PANE_FROM
        // The About sub page open, when About and help is the page shown.
        val about = aboutView?.takeIf { (open ?: if (wide) settingsCategories.first() else null) == SettingsCategory.About }
        // Troubleshooting and Setup choices open under Help: Back and Esc go there, and the list keeps Help lit.
        val listed = open?.parent ?: open
        val aboutBack: () -> Unit = { aboutView = if (aboutView == AboutView.Notices) AboutView.Links else null }
        val aboutPage: @Composable (AboutView) -> Unit = { view ->
            AboutContent(
                view,
                version,
                supporter = supportCounters.supporter,
                onRead = { aboutView = AboutView.Notices },
                supporterSince = supportCounters.supporterSince,
            )
        }
        val closePage: () -> Unit = {
            val back = cameFromStep
            val up = if (open == SettingsCategory.OwnKeys) keysFrom ?: open?.parent else open?.parent
            if (back != null && open != SettingsCategory.SetupChoices) {
                openName = SettingsCategory.SetupChoices.name
            } else if (up != null) {
                cameFromStep = null
                returnTo = up
                openName = up.name
            } else {
                cameFromStep = null
                returnTo = open
                openName = null
            }
        }
        // Keyboard focus follows the page in the narrow layout, where the list and the page take
        // turns: onto the page's Back on the way in, back to the row that opened it on the way out.
        LaunchedEffect(open, wide) {
            if (wide || !keyboard.keyboard || jumpTo != null) return@LaunchedEffect
            withFrameNanos { }
            if (open != null) {
                val _ = runCatching { backFocus.requestFocus() }
            } else {
                returnTo?.let { val _ = runCatching { categoryFocus.getValue(it).requestFocus() } }
            }
        }
        CompositionLocalProvider(LocalKeyboardFocus provides keyboard, LocalSettingsSeek provides seek) {
            val list: @Composable () -> Unit = {
                CategoryList(
                    state = state,
                    version = version,
                    account = account,
                    selected = if (wide) listed ?: settingsCategories.first() else null,
                    focus = categoryFocus,
                    onOpen = { category ->
                        // About and help from the list is its own page again, not the sub page.
                        aboutView = null
                        cameFromStep = null
                        jumpTo = null
                        openName = category.name
                    },
                    query = searchQuery,
                    onQuery = { searchQuery = it },
                    searchFocus = searchFocus,
                    onHit = goToRow,
                )
            }
            if (wide) {
                val shown = open ?: settingsCategories.first()
                Column(Modifier.fillMaxSize()) {
                    PageHeader(s().settingsTitle, s().settingsSavesAsYouGo, leading = { com.tmplayer.ui.components.AppTile(36.dp) })
                    Row(
                        Modifier.fillMaxSize().padding(start = pageMargin()),
                        horizontalArrangement = Arrangement.spacedBy(PANE_GAP),
                    ) {
                        ScrollPane(Modifier.width(LIST_WIDTH).fillMaxHeight()) { list() }
                        key(shown, about) {
                            ScrollPane(Modifier.weight(1f).fillMaxHeight()) {
                                Column(Modifier.widthIn(max = PAGE_MAX)) {
                                    if (about != null) {
                                        SubPageTitle(about.title(), about.backLabel(), aboutBack)
                                        aboutPage(about)
                                    } else {
                                        val up = if (shown == SettingsCategory.OwnKeys) keysFrom ?: shown.parent else shown.parent
                                        if (up != null) {
                                            SubPageTitle(titleOf(shown), titleOf(up), closePage)
                                        } else {
                                            Text(
                                                titleOf(shown),
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = Tone.text,
                                                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
                                            )
                                        }
                                        pages.Content(shown)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                key(open, about) {
                    ScrollPane(Modifier.fillMaxSize(), inset = false) {
                        if (about != null) {
                            PageHeader(
                                title = about.title(),
                                leading = {
                                    val interactions = remember { MutableInteractionSource() }
                                    BarTooltip(about.backLabel(), "Esc", below = true) {
                                        PressIconButton(
                                            onClick = aboutBack,
                                            interactionSource = interactions,
                                            modifier = Modifier.focusRequester(backFocus).keyboardRing(interactions, CircleShape),
                                        ) { Icon(TmIcons.ArrowBack, contentDescription = about.backLabel()) }
                                    }
                                },
                            )
                            Column(Modifier.widthIn(max = PAGE_MAX).padding(horizontal = pageMargin())) { aboutPage(about) }
                        } else if (open == null) {
                            PageHeader(s().settingsTitle, s().settingsSavesAsYouGo, leading = { com.tmplayer.ui.components.AppTile(36.dp) })
                            Column(Modifier.widthIn(max = PAGE_MAX).padding(horizontal = pageMargin())) { list() }
                        } else {
                            PageHeader(
                                title = titleOf(open),
                                leading = {
                                    val interactions = remember { MutableInteractionSource() }
                                    BarTooltip(s().aboutBackToSettings, "Esc", below = true) {
                                        PressIconButton(
                                            onClick = closePage,
                                            interactionSource = interactions,
                                            modifier = Modifier.focusRequester(backFocus).keyboardRing(interactions, CircleShape),
                                        ) { Icon(TmIcons.ArrowBack, contentDescription = s().aboutBackToSettings) }
                                    }
                                },
                            )
                            Column(Modifier.widthIn(max = PAGE_MAX).padding(horizontal = pageMargin())) { pages.Content(open) }
                        }
                    }
                }
            }
        }
        // Esc on a page goes back to the list, as the phone's Back does; the wide layout has the
        // list beside the page already, so there it is left alone.
        // An About sub page goes back one step in either layout.
        androidx.compose.runtime.SideEffect {
            escape.value = when {
                about != null -> aboutBack
                !wide && open != null -> closePage
                // A page under Help goes back to Help in either layout.
                open?.parent != null -> closePage
                else -> null
            }
        }
    }

    if (pickingKidsChats) {
        KidsChatsDialog(chatList, appLock.kidsChats, settings, onClose = { pickingKidsChats = false })
    }
}

/** The strings, for the places a lambda cannot read [LocalStrings] through a local. */
@Composable
private fun s() = LocalStrings.current

/**
 * One scrolling column with its scroll bar, the content held clear of the bar and of the floating
 * bar at the foot of the window. [inset] keeps a gutter for the bar on a pane's right.
 */
@Composable
private fun ScrollPane(modifier: Modifier, inset: Boolean = true, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(end = if (inset) 16.dp else 0.dp),
        ) {
            content()
            Spacer(Modifier.height(24.dp + LocalBottomChrome.current))
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/**
 * The list of pages: who is signed in, "Recommended for this device" while it has something to
 * say, and one row per page with its most telling value under its name, in the phone's order. [selected] is the page open beside it in the wide layout, null in the narrow
 * one, where each row leads on to its page.
 */
@Composable
private fun CategoryList(
    state: ShellState,
    version: String,
    account: com.tmplayer.data.Account?,
    selected: SettingsCategory?,
    focus: Map<SettingsCategory, FocusRequester>,
    onOpen: (SettingsCategory) -> Unit,
    query: String = "",
    onQuery: (String) -> Unit = {},
    searchFocus: FocusRequester = remember { FocusRequester() },
    onHit: (SettingsRow) -> Unit = {},
) {
    val s = LocalStrings.current
    val settings = state.settings
    val toast = rememberToast()
    val theme by settings.themeChoice.collectAsState(initial = ThemeChoice.Default)
    val language by settings.language.collectAsState(initial = "")
    val subtitleStyle by settings.subtitleStyle.collectAsState(initial = SubtitleStyle())
    val appLock by settings.appLock.collectAsState(initial = AppLockSettings())
    val updateState by Updates.state.collectAsState()
    // The free space where downloads go, once measured, which is what somebody opening Storage
    // is usually after; reading it is a blocking call, so it is not made while drawing.
    val disk by produceState<DiskInfo?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { runCatching { DiskInfo.of(DesktopPaths.profileDownloadsDir) }.getOrNull() }
    }
    val offered = if (state.extras.updates != null) updateState.release else null

    if (account != null) AccountHeader(account)
    val searchRows = desktopSearchRows(state)
    val searching = SettingsSearch.offered(DeviceForm.Desktop, searchRows.size) && query.isNotBlank()
    if (SettingsSearch.offered(DeviceForm.Desktop, searchRows.size)) {
        SearchField(
            query = query,
            onQuery = { onQuery(it.take(MAX_QUERY)) },
            placeholder = s.settingsSearch,
            focus = searchFocus,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        )
    }
    if (searching) {
        val hits = SettingsSearch.match(query, searchRows, DeviceForm.Desktop) { key ->
            s.messages.format(key, mapOf("device" to "desktop", "form" to "desktop"))
        }
        if (hits.isEmpty()) {
            Text(
                s.settingsSearchNone(query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            // What the words found, each row with the page it lives on; a click opens the page on it.
            SettingsColumn(Modifier.padding(top = 4.dp)) {
                hits.forEach { hit ->
                    Setting(hit.title, hit.page, icon = TmIcons.Search, onClick = { onHit(hit.row) }) {
                        RowTail(null, RowEnd.Chevron)
                    }
                }
            }
        }
        return
    }
    com.tmplayer.ui.onboarding.DeviceFitSettingsCard(
        settings,
        onApplied = { toast(s.deviceApplied, ToastKind.Success) },
        modifier = Modifier.padding(vertical = 8.dp),
    )
    // Beside a page, the open category's fill glides to the one picked.
    val mark = remember { com.tmplayer.ui.components.GlideMark() }
    val openFill = Tone.accent.copy(alpha = 0.12f)
    val openMark = Modifier.glideMark(mark) { rect, alpha ->
        val gap = ROW_GAP.toPx()
        drawRoundRect(openFill, rect.topLeft + Offset(gap, gap), Size(rect.width - gap * 2, rect.height - gap * 2), CornerRadius(Corner.Medium.toPx()), alpha = alpha)
    }
    SettingsColumn(Modifier.padding(top = 4.dp), marks = openMark) {
        val grouped = listOf(
            null to listOf(SettingsCategory.Accounts),
            s.settingsPlayback to listOf(SettingsCategory.Playback, SettingsCategory.Subtitles),
            s.settingsGroupLibrary to listOf(SettingsCategory.Storage, SettingsCategory.Appearance, SettingsCategory.Library),
            s.settingsGroupApp to listOf(SettingsCategory.Privacy, SettingsCategory.Notifications, SettingsCategory.Help, SettingsCategory.About),
        )
        val available = settingsCategories.toSet()
        grouped.forEach { (heading, cats) ->
            val shown = cats.filter { it in available }
            if (shown.isEmpty()) return@forEach
            if (heading != null) Group(heading)
            shown.forEach { category ->
            val summary = when (category) {
                SettingsCategory.Accounts -> s.settingsGroupAccountSummary
                SettingsCategory.Help -> s.settingsGroupHelpSummary
                SettingsCategory.Troubleshooting -> s.settingsPageTroubleshootingSummary
                SettingsCategory.OwnKeys -> s.settingsPageOwnKeysSummary
                SettingsCategory.SetupChoices -> s.setupChoicesSummary
                // Plain facts, "Dark · English" (UX review, 2026-10-27).
                SettingsCategory.Appearance -> s.settingsPageAppearanceSummary(theme = theme.label, language = com.tmplayer.ui.i18n.languageShortName(language))
                SettingsCategory.Playback -> s.settingsGroupPlaybackSummaryDesktopMouse
                SettingsCategory.Subtitles -> {
                    val style = listOf(
                        subtitleStyle.size.label,
                        if (subtitleStyle.box) s.settingsSubtitleStyleBox else s.settingsSubtitleStyleNoBox,
                        subtitleStyle.position.label,
                    ).joinToString("  ·  ")
                    if (OnlineSubtitles.available) s.settingsGroupSubtitlesAudioSummaryOnline(style) else s.settingsGroupSubtitlesAudioSummary(style)
                }
                SettingsCategory.Library -> s.settingsPageHomeLibrarySummary
                SettingsCategory.Notifications -> settingsSummaryOverride(category) ?: s.settingsPageNotificationsSummaryShort
                SettingsCategory.Storage -> disk?.takeIf { it.totalBytes > 0 }?.let {
                    s.settingsStorageFree(StorageRelocationPlan.size(it.freeBytes), StorageRelocationPlan.size(it.totalBytes))
                } ?: s.settingsGroupStorageSummaryDesktop
                SettingsCategory.Privacy -> if (appLock.pinSet) AppLockWords.summary(appLock) else s.settingsGroupPrivacySummary
                // An update waiting is said here as well as inside, in the same colour, so it is
                // not hidden one level down.
                SettingsCategory.About -> offered?.let { UpdateWords.settingsRow(it) } ?: s.settingsGroupAboutPageSummary(version)
            }
            val caution = category == SettingsCategory.About && offered != null
            Setting(
                titleOf(category),
                summary,
                modifier = Modifier.focusRequester(focus.getValue(category)).glideSlot(mark, category == selected),
                marked = true,
                icon = category.icon,
                hue = SettingsHues.of(category.group),
                onClick = { onOpen(category) },
                selected = category == selected,
                detailMaxLines = 1,
            ) {
                // A waiting update is a dot at the end, not a tile colour: status colours are never tile fills (D15).
                if (caution) Box(Modifier.padding(end = 8.dp).size(8.dp).background(Tone.caution, CircleShape))
                if (selected == null) RowTail(null, RowEnd.Chevron)
            }
            }
        }
    }
    // The last thing of the list (user, 2026-11-25): the app's tile and "v1.28.7", centred, with "Update
    // available" beside it only when one waits; a click opens About, which has the build, the source and the copy for support.
    com.tmplayer.ui.components.VersionMark(
        info = rememberDesktopVersion(),
        modifier = Modifier.padding(top = 8.dp),
        onClick = { onOpen(SettingsCategory.About) },
        onClickLabel = s.settingsAbout,
        onUpdate = { state.updatePopup = true },
    )
}

/**
 * Every page's rows, with what the pages share: the shell, the jump targets Setup choices
 * sends the viewer to, and the ways out to the PIN pad, the kids lock's picker and About.
 */
internal class SettingsPages(
    val state: ShellState,
    val version: String,
    val chatList: List<com.tmplayer.data.ChatSummary>,
    val jumps: Map<SetupStep, JumpTarget>,
    val cameFromStep: SetupStep?,
    val playbackAdvancedOpen: Boolean = false,
    val onTogglePlaybackAdvanced: () -> Unit = {},
    val onJump: (SetupStep) -> Unit,
    val onPin: (DesktopPinFlow) -> Unit,
    val onKidsChats: () -> Unit,
    val onShowAbout: () -> Unit,
    /** Opens a page under Help (Troubleshooting, Setup choices) from one of Help's rows. */
    val onOpenPage: (SettingsCategory) -> Unit = {},
    /** Opens the page a row moved to, on that row: a "Moved to" line was pressed. */
    val onMoved: (SettingsRow) -> Unit = {},
) {
    @Composable
    fun Content(category: SettingsCategory) {
        when (category) {
            SettingsCategory.SetupChoices -> SetupChoicesContent(
                state,
                focusStep = cameFromStep,
                onJump = onJump,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            else -> androidx.compose.runtime.CompositionLocalProvider(LocalPageHue provides SettingsHues.of(category.group)) { SettingsColumn(Modifier.padding(vertical = 4.dp)) {
                // For one release, the rows that left this page say where they went (WP-08, WP-77).
                MovedToRows(state, category, onMoved)
                when (category) {
                    SettingsCategory.Appearance -> AppearanceRows(state)
                    SettingsCategory.Playback -> PlaybackRows(state, jumps, playbackAdvancedOpen, onTogglePlaybackAdvanced)
                    SettingsCategory.Subtitles -> SubtitlesRows(state) { onOpenPage(SettingsCategory.OwnKeys) }
                    SettingsCategory.OwnKeys -> OwnKeysRows()
                    SettingsCategory.Library -> {
                        // Home's rows, then the library's (Raju pass 2, 11.1: two pages became one).
                        HomeLayoutRows(state, chatList)
                        Group(LocalStrings.current.settingsLibrary)
                        LibraryRows(state, chatList, jumps) { onOpenPage(SettingsCategory.OwnKeys) }
                    }
                    SettingsCategory.Notifications -> NotificationRows(state)
                    SettingsCategory.Storage -> {
                        StorageGroup(state, jumps)
                        // To a file and back, with the downloads and data (WP-08).
                        BackupRows(state, version)
                    }
                    SettingsCategory.Accounts -> AccountRows(state)
                    SettingsCategory.Privacy -> PrivacyRows(state, onPin, onKidsChats)
                    SettingsCategory.Help -> HelpRows(state, onOpenPage)
                    SettingsCategory.Troubleshooting -> TroubleshootingRows(state)
                    SettingsCategory.About -> AboutRows(state, version, onShowAbout)
                    SettingsCategory.SetupChoices -> Unit
                }
            } }
        }
    }
}

/**
 * The rows the desktop's search looks through: the desktop's own, less those this build or this
 * account does not draw (U20).
 */
@Composable
private fun desktopSearchRows(state: ShellState): List<SettingsRow> {
    val updates = state.extras.updates != null
    return remember(updates) {
        SettingsMap.on(DeviceForm.Desktop).filter { row ->
            when (row.need) {
                null, SettingsNeed.Advanced, SettingsNeed.Gestures -> true
                SettingsNeed.Updates, SettingsNeed.UpdateFeed -> updates
                SettingsNeed.CrashReports -> com.tmplayer.desktop.DesktopCrashReports.available
                SettingsNeed.OnlineSubtitles -> OnlineSubtitles.current?.inBuild == true
                SettingsNeed.OnlineMetadata -> com.tmplayer.online.OnlineMetadata.current != null
                SettingsNeed.Support -> com.tmplayer.data.SupportReminder.asking
                // The phone's and the television's, and what the viewer has.
                else -> false
            }
        }
    }
}

/**
 * The "Moved to {page}" lines at the top of a page whose rows moved in WP-08 (Privacy and lock,
 * Library, About), from the shared map's aliases: one line for each page the rows went to, naming
 * them, and a press opens that page on the first. Shown once per old page (the hint registry, WP-68,
 * so never when the tour was skipped twice), for one release, and only for rows this build draws.
 */
@Composable
private fun MovedToRows(state: ShellState, old: SettingsCategory, onOpen: (SettingsRow) -> Unit) {
    val s = LocalStrings.current
    val drawn = desktopSearchRows(state).map { it.id }.toSet()
    val moved = SettingsMap.movedFrom(DeviceForm.Desktop, old.group).filter { it.id in drawn }
    if (moved.isEmpty()) return
    val lines = moved.groupBy { it.group }.entries.sortedBy { it.key.ordinal }
    com.tmplayer.ui.components.OneTimeHint(state.settings, com.tmplayer.data.HintIds.moved(old.name), label = "", maxShows = 1, draw = {
        for ((group, rows) in lines) {
            val titles = rows.map { s.messages.text(it.titleOn(DeviceForm.Desktop)) }
            val shown = titles.take(3).joinToString(", ") + if (titles.size > 3) "…" else ""
            val page = SettingsCategory.of(group) ?: return@OneTimeHint
            Action(shown, s.settingsAlsoInMoved(titleOf(page)), TmIcons.ChevronRight) { onOpen(rows.first()) }
        }
    })
}

/** A query longer than any title is somebody's paste, not a search. */
private const val MAX_QUERY = 80

/** How long the row a search found stays lit once its page has opened on it. */
private const val SEEK_GLOW_MS = 1_600L

/** The narrowest window that still has room for the list and a page side by side. */
private val TWO_PANE_FROM = 960.dp

/** The list's width beside a page. */
private val LIST_WIDTH = 340.dp

/** Between the list and the page. */
private val PANE_GAP = 24.dp

/** A page's rows stop growing here, as a line of text does. */
private val PAGE_MAX = 760.dp

/** A PIN being set, changed or removed from the App lock page. See the phone's `PinFlow`. */
internal enum class DesktopPinFlow { Set, SetForKids, ChangeCheck, ChangeChoose, Remove }

/**
 * The pad for [flow], in the page's place: Cancel and Esc go back to the page.
 *
 * [scope] and [toast] are the page's: a finished PIN takes the pad away at once, and work launched
 * on the pad's own scope was cancelled with it, halfway through saving the PIN.
 */
@Composable
private fun PinFlowPad(
    flow: DesktopPinFlow,
    state: ShellState,
    appLock: AppLockSettings,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: com.tmplayer.ui.components.Toaster,
    onNext: (DesktopPinFlow?) -> Unit,
    onKidsChats: () -> Unit,
) {
    val s = LocalStrings.current
    val settings = state.settings
    val checking = flow == DesktopPinFlow.ChangeCheck || flow == DesktopPinFlow.Remove
    PinPad(
        settings = settings,
        purpose = if (checking) PinPurpose.Check else PinPurpose.Choose,
        title = if (checking) s.lockEnterCurrent else s.lockNewPin,
        onDone = { pin ->
            when (flow) {
                DesktopPinFlow.ChangeCheck -> onNext(DesktopPinFlow.ChangeChoose)
                DesktopPinFlow.Remove -> {
                    onNext(null)
                    scope.launch {
                        settings.removePin()
                        toast(s.lockPinRemovedToast, ToastKind.Success)
                    }
                }
                DesktopPinFlow.Set, DesktopPinFlow.ChangeChoose, DesktopPinFlow.SetForKids -> {
                    onNext(null)
                    scope.launch {
                        settings.setPin(pin)
                        if (flow == DesktopPinFlow.SetForKids) {
                            settings.setKidsLock(true)
                            if (appLock.kidsChats.isEmpty()) onKidsChats()
                        }
                        toast(s.lockPinSetToast, ToastKind.Success)
                    }
                }
            }
        },
        onCancel = { onNext(null) },
        showForgot = false,
    )
}

/**
 * The kids lock's chats (CP57): every chat in the account with a box each, saved as it is ticked.
 * The live list is what the lock already filters, so the last sync's whole list is read beside it.
 */
@Composable
private fun KidsChatsDialog(
    chatList: List<com.tmplayer.data.ChatSummary>,
    chosen: Set<Long>,
    settings: SettingsStore,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val every by produceState(initialValue = chatList, chatList) {
        val remembered = runCatchingCancellable { settings.cachedChatSnapshot() }.getOrNull().orEmpty()
        value = (chatList + remembered).distinctBy { it.id }
    }
    TmAlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.lockAllowedChats) },
        text = {
            Column(Modifier.widthIn(max = 520.dp)) {
                Text(s.lockAllowedChatsNote, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                val scroll = rememberScrollState()
                val folderBook by com.tmplayer.data.FolderBooks.book.collectAsState()
                Column(Modifier.padding(top = 12.dp).heightIn(max = 420.dp).verticalScroll(scroll)) {
                    com.tmplayer.data.KidsLock.folderOffers(folderBook, chosen, every.mapTo(HashSet()) { it.id }).forEach { folder ->
                        val members = folder.members.orEmpty()
                        TextButton(onClick = { scope.launch { settings.editKidsChats(add = members.toSet()) } }) {
                            Text(folder.info.title + ": " + s.lockAllowFolder(members.size))
                        }
                        Text(s.lockAllowFolderNote, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
                    }
                    every.forEach { chat ->
                        val ticked = chat.id in chosen
                        Row(
                            // no-press: desktop row: hover and ripple are the recipe
                            Modifier.fillMaxWidth().clickable {
                                val one = setOf(chat.id)
                                scope.launch { if (ticked) settings.editKidsChats(remove = one) else settings.editKidsChats(add = one) }
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TmCheckbox(checked = ticked, onCheckedChange = null)
                            Text(chat.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(s.commonClose) } },
    )
}

/** The signed in account over the list as the compact row (64 dp picture, name, number, username; UR-13, D19). */
@Composable
private fun AccountHeader(account: com.tmplayer.data.Account) {
    com.tmplayer.ui.components.CompactAccountRow(
        account,
        Modifier.padding(start = SETTING_INSET, end = SETTING_INSET, top = 4.dp, bottom = 12.dp),
    )
}

/** Sign out at the end of Account and security: full width, in the danger colour. It still asks first. */
@Composable
internal fun SignOutButton(label: String, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    PressButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.seekable(label).fillMaxWidth().padding(top = 20.dp).height(48.dp).keyboardRing(interactions, CircleShape),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = Tone.danger,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
    ) {
        Icon(TmIcons.SignOut, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Settings, Subtitle style, on the desktop: the preview at the top, where each change shows the
 * moment it is made, and under it the size, colour, background box and how dark, edge, typeface,
 * weight and position, then Back to the default look. Each is saved as it changes; Close leaves.
 */
@Composable
internal fun SubtitleStyleDialog(settings: SettingsStore, subtitleStyle: SubtitleStyle, onClose: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    TmAlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.settingsSubtitleStyle) },
        text = {
            Column(Modifier.widthIn(max = 520.dp)) {
                SubtitlePreview(subtitleStyle, Modifier.padding(bottom = 8.dp), onPosition = { at -> scope.launch { settings.setSubtitleStyle(subtitleStyle.withPositionPercent(at)) } })
                SubtitleLookChoices(settings, subtitleStyle, scope)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(s.commonClose) } },
        dismissButton = {
            TextButton(
                onClick = { scope.launch { settings.setSubtitleStyle(SubtitleStyle()) } },
                enabled = !subtitleStyle.isDefault,
            ) { Text(s.subtitlesDefaultLook) }
        },
    )
}

/**
 * The look's choices under the preview, scrolling on their own so the preview stays in sight.
 * The edge is left out while there is a box: the box is the edge then, as in the player.
 */
@Composable
private fun SubtitleLookChoices(settings: SettingsStore, subtitleStyle: SubtitleStyle, scope: kotlinx.coroutines.CoroutineScope) {
    val s = LocalStrings.current
    fun look(next: SubtitleStyle) = scope.launch { settings.setSubtitleStyle(next) }
    val percent = com.tmplayer.i18n.Translator.messages.formatter
    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        Setting(s.subtitlesSize, s.settingsSubtitleSizeHint(if (subtitleStyle.sizePercent > 0) percent.scalePercent(subtitleStyle.fineSizePercent) else subtitleStyle.size.label)) {
            Segments(SubtitleSize.entries, subtitleStyle.size, { it.label }) { look(subtitleStyle.copy(size = it, sizePercent = 0)) }
        }
        // The size as a slider, 50 to 300 per cent (T15); the four sizes above are quick steps.
        SubtitleSliderRow(
            title = s.subtitlesSize,
            value = subtitleStyle.fineSizePercent,
            range = SubtitleStyle.SIZE_MIN..SubtitleStyle.SIZE_MAX_PERCENT,
            figure = percent.scalePercent(subtitleStyle.fineSizePercent),
            onChange = { look(subtitleStyle.withSizePercent(it)) },
            step = SubtitleStyle.SIZE_STEP,
        )
        Setting(s.subtitlesColour, subtitleStyle.colour.label) {
            Segments(com.tmplayer.player.SubtitleColour.entries, subtitleStyle.colour, { it.label }) { look(subtitleStyle.copy(colour = it, customColour = 0)) }
        }
        Setting(s.subtitlesBoxDarkness, s.subtitlesBoxDarknessHint) {
            Segments(com.tmplayer.player.SubtitleBox.entries, com.tmplayer.player.SubtitleBox.nearest(subtitleStyle.boxOpacity), { it.label }) { look(subtitleStyle.withBoxOpacity(it.percent)) }
        }
        SubtitleSliderRow(
            title = s.subtitlesBoxDarkness,
            value = subtitleStyle.boxOpacity,
            range = 0..100,
            figure = percent.scalePercent(subtitleStyle.boxOpacity),
            onChange = { look(subtitleStyle.withBoxOpacity(it)) },
            step = 5,
        )
        if (!subtitleStyle.box) {
            Setting(s.subtitlesEdge, subtitleStyle.edge.label) {
                Segments(com.tmplayer.player.SubtitleEdge.entries, subtitleStyle.edge, { it.label }) { look(subtitleStyle.copy(edge = it)) }
            }
            SubtitleSliderRow(
                title = s.subtitlesEdgeOpacity,
                value = subtitleStyle.edgeOpacity,
                range = 0..100,
                figure = percent.scalePercent(subtitleStyle.edgeOpacity),
                onChange = { look(subtitleStyle.withEdgeOpacity(it)) },
                step = 5,
                enabled = subtitleStyle.edge != com.tmplayer.player.SubtitleEdge.None,
                hint = s.subtitlesEdgeOpacityHint,
            )
        }
        Setting(s.subtitlesFace, subtitleStyle.face.label) {
            Segments(com.tmplayer.player.SubtitleFace.entries, subtitleStyle.face, { it.label }) { look(subtitleStyle.copy(face = it)) }
        }
        Toggle(s.subtitlesWeightBold, subtitleStyle.weightLabel, subtitleStyle.bold) { on -> look(subtitleStyle.copy(bold = on)) }
        Setting(s.subtitlesPosition, s.settingsSubtitlePositionHint) {
            Segments(SubtitlePosition.entries, subtitleStyle.position, { it.label }) { place -> look(subtitleStyle.copy(position = place, positionPercent = -1)) }
        }
        // The height as a slider, from the very bottom to the middle (T15); the sample above can be dragged too.
        SubtitleSliderRow(
            title = s.subtitlesPosition,
            value = subtitleStyle.positionNowPercent,
            range = 0..SubtitleStyle.POSITION_MAX,
            figure = percent.scalePercent(subtitleStyle.positionNowPercent),
            onChange = { look(subtitleStyle.withPositionPercent(it)) },
            step = SubtitleStyle.POSITION_STEP,
            hint = s.subtitlesPositionHint,
        )
        // What no setting reaches: the video's own black bars (T15).
        Text(s.subtitlesBarsNote, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(vertical = 8.dp))
    }
}
