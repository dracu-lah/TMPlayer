package com.tmplayer.player

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.fragment.app.FragmentActivity
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.R
import com.tmplayer.data.Bookmark
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.browse.ListPickerActions
import com.tmplayer.ui.components.LocalChoiceGround
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoicePage
import com.tmplayer.ui.components.ChoiceSection
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.LocalChoicePageHost
import com.tmplayer.ui.components.PageKeys
import com.tmplayer.ui.components.CloseButton
import com.tmplayer.ui.components.PhoneSheet
import com.tmplayer.ui.components.TvChoiceRow
import com.tmplayer.ui.components.cardPlaces
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.keepScrollInSheet
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.LocalOnFloating
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import com.tmplayer.ui.theme.focusRing

/**
 * What the More panel reads from the player and hands back to it. Every read is of state the
 * player already holds, so opening the panel asks nothing of TDLib, the disk or the network.
 */
interface PlayerMoreHost {
    /** A television: [tvEntries] are the lines, and the panel is always the side panel. */
    val tv: Boolean
    fun title(): String

    /** Whether the player has itself asked for the screen sideways (see sheetGoesSideways). */
    fun sideways(): Boolean
    fun phoneEntries(): List<PhoneMenuEntry>
    fun tvEntries(): List<PlayerMenuEntry>
    fun shape(): VideoScale

    /** The pinch zoom as its line shows it ("135%"), or null at 100 per cent. */
    fun zoomDetail(): String? = null
    fun speed(): Float
    fun skipSilence(): Boolean
    fun stereo(): Stereo3d
    fun stereoTagged(): Stereo3d.Layout?
    fun stereoDetail(): String?
    fun volumeBoost(): Boolean
    fun nightMode(): Boolean

    /** The sound plays as a Dolby or DTS bitstream, which Volume boost and Night mode cannot reach (WP-24). */
    fun soundBypassed(): Boolean = false

    /** Player volume (#33), [PlayerVolume.MIN] to [PlayerVolume.FULL] per cent. */
    fun playerVolume(): Int = PlayerVolume.FULL
    fun setPlayerVolume(percent: Int) = Unit

    /** Brightness (WP-27), in per cent, or [TouchPrefs.BRIGHTNESS_SYSTEM] while it follows the system's. */
    fun brightness(): Int = TouchPrefs.BRIGHTNESS_SYSTEM
    fun setBrightness(percent: Int) = Unit

    /** Rotate picture (#34), in clockwise degrees ([PictureRotation]). */
    fun pictureRotation(): Int = PictureRotation.NONE

    /** Answers with why the turn could not be made (or null) and the turn in force. */
    fun setPictureRotation(degrees: Int): Pair<String?, Int> = null to degrees
    fun evenVolume(): Boolean
    fun sleepDetail(): String?
    fun sleepChoice(): Int?
    fun loop(): AbLoop?

    /** Whether Repeat this video is on (EG-F52), the line's detail. */
    fun repeatVideo(): Boolean = false

    /** Between the two presses of Mark this as the intro: the line then asks for the end. */
    fun introMarking(): Boolean = false
    fun chapter(): String?

    /** The file's chapters and the moment playing (WP-26), for the Chapters page; none for a file without. */
    fun chapterList(): List<ChapterRow> = emptyList()

    /** The Chapters page's OK: play from the start of the chapter at [startMs]. */
    fun jumpToChapter(startMs: Long) = Unit
    fun watched(): Boolean

    /** The video's bookmarks and what to do with them, or null for a video with no message. */
    fun bookmarks(): BookmarkSheetActions?

    /**
     * What "Add to a list" works on (the video as it is now, the lists, the line a write says),
     * or null for a video with no message, which a list cannot point at.
     */
    fun addToList(): PlayerListTarget? = null

    /** The playback details' heading and lines, or null before there is a player. */
    fun playbackDetails(): Pair<String, List<String>>?
    /** The decoder line's value ("Auto HW", "SW"...) while the line is offered. */
    fun decoderDetail(): String? = null
    fun onPhoneEntry(entry: PhoneMenuEntry)
    fun onTvEntry(entry: PlayerMenuEntry)
    fun setShape(scale: VideoScale)
    fun setSpeed(speed: Float)
    fun setSkipSilence(on: Boolean)

    /** Answers with why 3D could not come on (or null) and the state in force. */
    fun setStereo(next: Stereo3d): Pair<String?, Stereo3d>
    fun setSleep(minutes: Int?)

    /** The panel has been asked to close: the controls let go, the remote goes back to ⋮. */
    fun closed()
}

/**
 * The player's More options (HX16), on the phone and the television alike: one press of ⋮ and
 * the whole list is up, each line with its value, and its pages (Picture shape, Speed, Sleep
 * timer, 3D, Bookmarks, the details, the remote's keys) open inside the same panel under a Back
 * line. It replaced a popup menu anchored to ⋮ whose lines opened a second window, and the
 * television's menu in the middle of the screen.
 *
 * Docked to the end edge (the left in a right-to-left language), full height, 360 dp across and
 * 400 dp on a television, sliding in in as [Motion.Role.Part] (a fade with less motion asked for). A
 * phone held upright has no room beside the picture, so there it is the phone's bottom sheet at
 * full width, the same pages inside. Turning the phone with it open moves it between the two and
 * keeps the page.
 *
 * Drawn in Compose over the views player in a [ComposeView] of its own, which composes nothing
 * and is gone from layout while the panel is shut, so a 1 GB stick runs nothing for it then. While
 * it is up the player sends it every key and touch (PlayerActivity), and the remote's focus stays
 * inside it.
 */
class PlayerMorePanel(
    activity: FragmentActivity,
    root: ViewGroup,
    private val host: PlayerMoreHost,
) {
    private sealed interface Page {
        data object Main : Page
        data object Shape : Page
        data object Speed : Page
        data object Stereo : Page
        data object Sleep : Page
        data object Keys : Page

        /** More picture and sound: the lines few reach for ([PlayerMenu.FOLDED]). */
        data object More : Page

        /** A keyboard's keys (WP-28): opened by "?", Back closes the panel. */
        data object KeyboardKeys : Page
        data object Rotation : Page
        data object Volume : Page

        /** Brightness (WP-27). */
        data object Brightness : Page
        data object Chapters : Page
        class Details(val title: String, val lines: List<String>) : Page
        class Bookmarks(val actions: BookmarkSheetActions) : Page

        /** "Add to a list" (HX43) for the video as it was when the page opened. */
        class Lists(val target: PlayerListTarget) : Page
        class BookmarkActions(val mark: Bookmark, val actions: BookmarkSheetActions) : Page

        /** A note for a new bookmark at [positionMs] ([editing] null), or for [editing]. */
        class Note(val positionMs: Long, val editing: Bookmark?, val actions: BookmarkSheetActions, val fromList: Boolean) : Page
    }

    /** The page shown, or null while the panel is shut and nothing is composed. */
    private var page by mutableStateOf<Page?>(null)

    /** In and out; a new one each opening, so every opening slides in. */
    private var shown by mutableStateOf(MutableTransitionState(false))

    /** Bumped after a line that leaves the panel up, so the lines read the player again. */
    private var version by mutableIntStateOf(0)

    /** The main page's line that opened the page shown, which the remote returns to on Back. */
    private var openedFrom: Kind? = null

    /** What the system Back does on the page shown (a page's own step back), set by the page. */
    private var pageBack: (() -> Unit)? = null

    private val view = ComposeView(activity).apply {
        // Not named Content: inside apply that resolves to ComposeView.Content, which draws
        // this same lambda again (the TV player died of a stack overflow that way once).
        setContent { TMPlayerTheme { PanelRoot() } }
        visibility = View.GONE
    }

    init {
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** True from the press of ⋮ until the panel is asked to close. */
    val isOpen: Boolean get() = page != null && shown.targetState

    /** Opens the panel on its main page. */
    fun open() {
        if (isOpen) return
        openedFrom = null
        page = Page.Main
        shown = MutableTransitionState(false).apply { targetState = true }
        view.visibility = View.VISIBLE
        view.bringToFront()
    }

    /**
     * Opens it on the keys: the remote's, or with [keyboard] the keyboard's ("?" on a tablet or a
     * Chromebook), whose Back closes the panel rather than showing the list.
     */
    fun openKeys(keyboard: Boolean) {
        open()
        if (keyboard) {
            page = Page.KeyboardKeys
        } else {
            openedFrom = Kind.RemoteKeys
            page = Page.Keys
        }
    }

    /** Opens it straight on the shapes' page, Back leading to the list (the render tests' view). */
    internal fun openOnShapes() {
        open()
        openedFrom = Kind.PictureShape
        page = Page.Shape
    }

    /** Opens it straight on More picture and sound, for the render tests. */
    internal fun openOnMore() {
        open()
        openedFrom = null
        page = Page.More
    }

    /** Opens it straight on Rotate picture's page, for the render tests. */
    internal fun openOnRotation() {
        open()
        openedFrom = Kind.RotatePicture
        page = Page.Rotation
    }

    /** Opens it straight on "Add to a list", Back leading to the list (the render tests' view). */
    internal fun openOnLists() {
        open()
        val target = host.addToList() ?: return
        openedFrom = Kind.AddToList
        page = Page.Lists(target)
    }

    /** Opens it straight on Player volume's page, for the render tests. */
    internal fun openOnVolume() {
        open()
        openedFrom = Kind.PlayerVolume
        page = Page.Volume
    }

    /** Closes it, sliding out; the player hears of it at once, not after the slide. */
    fun close() {
        if (!isOpen) return
        shown.targetState = false
        host.closed()
    }

    /** Closes it with no slide: picture in picture is coming, where there is room for nothing. */
    fun closeNow() {
        val wasOpen = isOpen
        finish()
        if (wasOpen) host.closed()
    }

    private fun finish() {
        page = null
        pageBack = null
        view.visibility = View.GONE
    }

    private fun refresh() {
        version++
    }

    private fun back() {
        val target = openedFrom
        // A page opened from More picture and sound goes back to it, and it to its own line.
        val toMore = page != Page.More && target != null && target.name in PlayerMenu.FOLDED
        openedFrom = if (page == Page.More) Kind.MorePictureSound else target
        page = if (toMore) Page.More else Page.Main
    }

    @Composable
    private fun PanelRoot() {
        val current = page ?: return
        val state = shown
        // Gone from layout once the slide out has ended.
        if (!state.targetState && state.isIdle && !state.currentState) {
            SideEffect { if (page != null && !shown.targetState) finish() }
        }
        BackHandler(enabled = state.targetState) {
            val step = pageBack
            if (current is Page.Main || step == null) close() else step()
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val side = host.tv || host.sideways() || maxWidth >= SIDE_FROM
            if (side) SidePanel(current, state, maxWidth) else BottomSheet(current, state)
        }
    }

    @Composable
    private fun SidePanel(current: Page, state: MutableTransitionState<Boolean>, room: androidx.compose.ui.unit.Dp) {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val width = min(if (host.tv) TV_WIDTH else PHONE_WIDTH, room * 0.9f)
        val level = rememberMotion()
        val still = level != Effects.Full
        val fade = Motion.enter<Float>(Motion.Role.Part, level)
        val fadeAway = Motion.leave<Float>(Motion.Role.Part, level)
        val slide = Motion.enter<androidx.compose.ui.unit.IntOffset>(Motion.Role.Part, level)
        val slideAway = Motion.leave<androidx.compose.ui.unit.IntOffset>(Motion.Role.Part, level)
        AnimatedVisibility(visibleState = state, enter = EnterTransition.None, exit = ExitTransition.None) {
            Box(Modifier.fillMaxSize()) {
                // Outside the panel: a light shade, so the video playing still reads, and a tap there closes.
                Box(
                    Modifier
                        .fillMaxSize()
                        .animateEnterExit(enter = fadeIn(fade), exit = fadeOut(fadeAway))
                        .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                        .pointerInput(Unit) { detectTapGestures { close() } },
                )
                val shape = RoundedCornerShape(topStart = Corner.ExtraLarge, bottomStart = Corner.ExtraLarge)
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .animateEnterExit(
                            enter = if (still) fadeIn(fade) else slideInHorizontally(slide) { if (rtl) -it else it },
                            exit = if (still) fadeOut(fadeAway) else slideOutHorizontally(slideAway) { if (rtl) -it else it },
                        )
                        .width(width)
                        .fillMaxHeight()
                        // Pushed off its edge by a finger; a television's panel stays.
                        .then(if (host.tv) Modifier else Modifier.pushAway(state.targetState, ::close))
                        .clip(shape)
                        .background(FloatingTone.sheet)
                        .border(floatingBorder(), shape)
                        // A tap on the panel's own blank space is not a tap outside it.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                        .imePadding()
                        .then(trapFocus()),
                ) {
                    // The lists' fade ends on the panel's own colour, not on a dialog's.
                    CompositionLocalProvider(LocalChoiceGround provides FloatingTone.sheet) { Pages(current) }
                }
            }
        }
    }

    /** The remote stays inside the panel while it is up; Left from a line does not reach the row. */
    @Composable
    private fun trapFocus(): Modifier =
        if (isTouch()) Modifier else Modifier.focusProperties { onExit = { if (shown.targetState) cancelFocusChange() } }.focusGroup()

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun BottomSheet(current: Page, state: MutableTransitionState<Boolean>) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        // Closed from the panel (a line chosen, ⋮ again): the sheet goes down before it goes.
        LaunchedEffect(state.targetState) {
            if (!state.targetState) {
                val _ = runCatching { sheetState.hide() }
                finish()
            }
        }
        PhoneSheet(onDismissRequest = { if (isOpen) close() else finish() }, sheetState = sheetState, closeButton = false) {
            // The sheet is a window of its own, so its Back reaches here rather than the panel's.
            BackHandler(enabled = current !is Page.Main) { pageBack?.invoke() ?: back() }
            Column(Modifier.fillMaxWidth().keepScrollInSheet().imePadding()) { Pages(current) }
        }
    }

    @Composable
    private fun ColumnScope.Pages(current: Page) {
        val level = rememberMotion()
        AnimatedContent(
            targetState = current,
            modifier = Modifier.weight(1f, fill = false),
            transitionSpec = {
                val fade = Motion.enter<Float>(Motion.Role.Fade, level)
                fadeIn(fade) togetherWith fadeOut(fade)
            },
            label = "morePage",
            contentKey = { it::class },
        ) { shownPage ->
            Column(Modifier.fillMaxWidth()) {
                if (shownPage is Page.Main) {
                    SideEffect { pageBack = null }
                    MainPage()
                } else {
                    CompositionLocalProvider(LocalChoicePageHost provides { choice -> PageFrame(choice) }) {
                        SubPage(shownPage)
                    }
                }
            }
        }
    }

    // ---- the main page ------------------------------------------------------------------------

    /** Every line the panel can carry: the phone's and the television's entries share these names. */
    private enum class Kind {
        LockScreen, PictureInPicture, AirPlay, PlaybackDetails, StartOver, PictureShape, ZoomOut, ZoomIn, ResetZoom, RotatePicture, Stereo, Speed,
        PlayerVolume, Brightness, VolumeBoost, NightMode, PassthroughOff, EvenVolume, SleepTimer, AbLoop, RepeatVideo, Chapters, NextChapter, PreviousChapter,
        NextFrame, PreviousFrame, SaveFrame, AddBookmark, Bookmarks, MarkIntro, RemoveIntroMark, OpenInAnotherApp,
        CopyLinkAtTime, LoadSubtitleFile, SaveToDownloads, MarkWatched, AddToList, ReportStutter, ReportWrongPicture, Decoder, RemoteKeys,
        MorePictureSound,
    }

    private class Line(val kind: Kind, val label: String, val icon: ImageVector, val detail: String?)

    private fun groupOf(kind: Kind): PlayerMenuGroup =
        if (host.tv) PlayerMenu.groupOf(PlayerMenuEntry.valueOf(kind.name)) else PlayerMenu.phoneGroupOf(PhoneMenuEntry.valueOf(kind.name))

    /** The list's lines and More picture and sound's, from what this device and video offer. */
    private fun folded(): Pair<List<Kind>, List<Kind>> {
        val names = if (host.tv) host.tvEntries().map { it.name } else host.phoneEntries().map { it.name }
        val help = names.filterTo(mutableSetOf()) { groupOf(Kind.valueOf(it)) == PlayerMenuGroup.Help }
        val (main, page) = PlayerMenu.fold(names, help, Kind.MorePictureSound.name)
        return main.map(Kind::valueOf) to page.map(Kind::valueOf)
    }

    /** More picture and sound: the folded lines, the one last opened under the remote on the way back. */
    @Composable
    private fun MorePage() {
        val s = LocalStrings.current
        @Suppress("UNUSED_VARIABLE") val seen = version
        val kinds = folded().second
        val requesters = remember { mutableMapOf<Kind, FocusRequester>() }
        val groups = kinds.map(::groupOf)
        val headings = groups.map { groupTitle(it, s) }
        val places = cardPlaces(groups.map { it.ordinal }) { headings[it] != null }
        ChoiceSheet(title = s.playerMorePictureSound, onDismiss = ::back, onClose = ::close) {
            ChoiceList(groups = groups.map { it.ordinal }) {
                kinds.forEachIndexed { index, kind ->
                    val line = line(kind, 0)
                    if (places[index].first) headings[index]?.let { ChoiceSection(it) }
                    ChoiceLine(
                        title = line.label,
                        detail = line.detail,
                        icon = line.icon,
                        modifier = Modifier.focusRequester(requesters.getOrPut(kind) { FocusRequester() }),
                        place = places[index],
                    ) { choose(kind) }
                }
            }
            val target = openedFrom?.let { requesters[it] } ?: kinds.firstOrNull()?.let { requesters[it] }
            if (target != null) FocusOnOpen(target, key = openedFrom)
        }
    }

    @Composable
    private fun ColumnScope.MainPage() {
        val s = LocalStrings.current
        val touch = isTouch()
        // Read so a line that leaves the panel up shows its new value.
        @Suppress("UNUSED_VARIABLE") val seen = version
        val kinds = folded().first
        val bookmarks = remember { host.bookmarks() }
        val count = bookmarks?.bookmarks?.collectAsState()?.value?.size ?: 0
        val lines = kinds.map { line(it, count) }
        val requesters = remember { mutableMapOf<Kind, FocusRequester>() }
        // The television's groups (WP-20): the group of each line, and the line the remote is on,
        // so Page Down and Page Up jump from group to group.
        // The door to More picture and sound has no group of its own: it stays with the line above.
        val groups = buildList {
            for (kind in kinds) {
                add(
                    when {
                        kind == Kind.MorePictureSound -> lastOrNull() ?: PlayerMenuGroup.Top
                        // T5: the phone's lines are headed the same way, so the long list reads as five short ones.
                        else -> groupOf(kind)
                    },
                )
            }
        }
        // The cards: a group each, and Lock the screen in one of its own at the head of the list.
        val cards = groups.mapIndexed { index, group -> if (kinds[index] == Kind.LockScreen) -1 else group.ordinal }
        val headings = cards.mapIndexed { index, card -> if (card < 0) null else groupTitle(groups[index], s) }
        val places = cardPlaces(cards) { headings[it] != null }
        var focusedLine by remember { mutableIntStateOf(-1) }
        val pageKeys = if (host.tv) {
            Modifier.onPreviewKeyEvent { event ->
                val step = PageKeys.step(event.key, tv = true)
                if (step == 0) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    val to = PlayerMenu.pageTarget(groups, focusedLine, forward = step > 0)
                    if (to != null) lines.getOrNull(to)?.let { requesters[it.kind]?.requestFocus() }
                }
                true
            }
        } else {
            Modifier
        }
        Header(title = s.playerMoreOptions, subtitle = host.title().ifBlank { null })
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = PAD).then(pageKeys)) {
            ChoiceList(groups = cards) {
                lines.forEachIndexed { index, line ->
                    val requester = requesters.getOrPut(line.kind) { FocusRequester() }
                    // A headed group starts with its heading: spoken as one, never a stop for the remote.
                    if (places[index].first) headings[index]?.let { ChoiceSection(it) }
                    // Player volume steps on its own line with Left and Right, held to repeat,
                    // so the remote need not open its page for a few per cent.
                    val keys = if (line.kind == Kind.PlayerVolume && !touch) {
                        Modifier.volumeStepKeys { up -> stepVolume(up) }
                    } else {
                        Modifier
                    }
                    ChoiceLine(
                        title = line.label,
                        detail = line.detail,
                        icon = line.icon,
                        modifier = keys.onFocusChanged { if (it.hasFocus) focusedLine = index }.focusRequester(requester),
                        place = places[index],
                    ) { choose(line.kind) }
                }
            }
        }
        // A television's way out, last in the remote's walk; a phone and a tablet have it in the header.
        if (!touch) {
            com.tmplayer.ui.components.CloseButton(::close, Modifier.align(Alignment.End).padding(horizontal = PAD, vertical = 8.dp))
        }
        val target = openedFrom?.let { requesters[it] } ?: lines.firstOrNull()?.let { requesters[it.kind] }
        if (target != null) FocusOnOpen(target, key = openedFrom)
    }

    /** The heading of a television group (WP-20); the top group, with the lock, has none. */
    private fun groupTitle(group: PlayerMenuGroup, s: com.tmplayer.i18n.Messages): String? = when (group) {
        PlayerMenuGroup.Top -> null
        PlayerMenuGroup.Picture -> s.playerMenuGroupPicture
        PlayerMenuGroup.Sound -> s.playerMenuGroupSound
        PlayerMenuGroup.Playback -> s.playerMenuGroupPlayback
        PlayerMenuGroup.Library -> s.playerMenuGroupLibrary
        PlayerMenuGroup.Help -> s.playerMenuGroupHelp
    }

    @Composable
    private fun line(kind: Kind, bookmarkCount: Int): Line {
        val s = LocalStrings.current
        val volume = ImageVector.vectorResource(R.drawable.ic_volume)
        return when (kind) {
            Kind.LockScreen -> Line(kind, s.playerLockScreen, TmIcons.Lock, if (host.tv) s.playerHoldOkToUnlock else null)
            Kind.PictureInPicture -> Line(kind, s.playerPictureInPicture, ImageVector.vectorResource(R.drawable.ic_pip), null)
            Kind.AirPlay -> Line(kind, s.playerAirplay, ImageVector.vectorResource(R.drawable.ic_airplay), null)
            Kind.PlaybackDetails -> Line(kind, s.playerPlaybackDetails, TmIcons.Info, null)
            Kind.Decoder -> Line(kind, s.playerEngineDecoder, TmIcons.Chip, host.decoderDetail())
            Kind.StartOver -> Line(kind, s.playerStartOver, TmIcons.Refresh, null)
            Kind.PictureShape -> Line(kind, s.playerPictureShape, TmIcons.AspectRatio, host.shape().label)
            Kind.ResetZoom -> Line(kind, s.playerResetZoom, TmIcons.FullscreenExit, host.zoomDetail())
            Kind.ZoomOut -> Line(kind, s.playerZoomOut, TmIcons.Remove, host.zoomDetail())
            Kind.ZoomIn -> Line(kind, s.playerZoomIn, TmIcons.Add, host.zoomDetail())
            Kind.Stereo -> Line(kind, s.playerStereo, ImageVector.vectorResource(R.drawable.ic_stereo_3d), host.stereoDetail() ?: s.commonOff)
            Kind.Speed -> Line(kind, s.playerSpeed, ImageVector.vectorResource(R.drawable.ic_speed), PlaybackSpeed.label(host.speed()))
            Kind.RotatePicture -> Line(kind, s.playerRotatePicture, ImageVector.vectorResource(R.drawable.ic_picture_rotate), rotationDetail(host.pictureRotation()))
            Kind.PlayerVolume -> {
                val percent = Translator.messages.formatter.scalePercent(host.playerVolume())
                Line(kind, s.playerVolumeLevel, TmIcons.VolumeUp, if (host.tv) s.playerVolumeLevelTvDetail(percent) else percent)
            }
            Kind.Brightness -> {
                val now = host.brightness()
                Line(kind, s.playerBrightness, ImageVector.vectorResource(R.drawable.ic_brightness), if (now < TouchPrefs.BRIGHTNESS_MIN) s.playerBrightnessSystem else Translator.messages.formatter.scalePercent(now))
            }
            Kind.VolumeBoost -> Line(kind, s.playerVolumeBoost, volume, soundDetail(host.volumeBoost(), s.playerVolumeBoostOnDetail, host.soundBypassed(), s.playerBoostNotApplied, s.commonOff))
            Kind.NightMode -> Line(kind, s.playerQuietLoudScenes, TmIcons.VolumeDown, soundDetail(host.nightMode(), s.playerQuietLoudScenesOnDetail, host.soundBypassed(), s.playerBoostNotApplied, s.commonOff))
            Kind.PassthroughOff -> Line(kind, s.playerPassthroughOffOnce, volume, null)
            Kind.EvenVolume -> Line(kind, s.playerEvenVolume, volume, if (host.evenVolume()) s.playerEvenVolumeOnDetail else s.commonOff)
            Kind.SleepTimer -> Line(kind, s.playerSleepTimer, TmIcons.Clock, host.sleepDetail() ?: s.commonOff)
            Kind.AbLoop -> {
                val loop = host.loop()
                val clock = Translator.messages.formatter::clock
                Line(
                    kind,
                    PlayerMenu.loopLabel(loop),
                    TmIcons.Repeat,
                    loop?.let { marked ->
                        marked.endMs?.let { s.playerRepeating(clock(marked.startMs), clock(it)) }
                            ?: s.playerLoopFromDetail(clock(marked.startMs))
                    },
                )
            }
            Kind.RepeatVideo -> Line(kind, s.playerRepeatVideo, TmIcons.Repeat, if (host.repeatVideo()) s.commonOn else s.commonOff)
            Kind.Chapters -> Line(kind, s.playerChapters, TmIcons.List, host.chapter())
            // The chapter playing under the step, so a step is a choice and not a guess.
            Kind.NextChapter -> Line(kind, s.playerChapterNext, TmIcons.SkipNext, host.chapter())
            Kind.PreviousChapter -> Line(kind, s.playerChapterPrevious, TmIcons.SkipPrevious, null)
            Kind.NextFrame -> Line(kind, s.playerFrameNext, TmIcons.ChevronRight, null)
            Kind.PreviousFrame -> Line(kind, s.playerFramePrevious, TmIcons.ChevronLeft, null)
            Kind.SaveFrame -> Line(kind, s.playerSaveFrame, TmIcons.Image, null)
            Kind.AddBookmark -> Line(kind, s.playerAddBookmark, TmIcons.Add, null)
            Kind.Bookmarks -> Line(kind, s.playerBookmarks, TmIcons.Bookmark, bookmarkCount.takeIf { it > 0 }?.let { s.playerBookmarksCount(it) })
            Kind.MarkIntro -> Line(kind, if (host.introMarking()) s.playerMarkIntroEnd else s.playerMarkIntro, TmIcons.SkipNext, null)
            Kind.RemoveIntroMark -> Line(kind, s.playerMarkIntroRemove, TmIcons.Close, null)
            Kind.OpenInAnotherApp -> Line(kind, s.playerOpenInAnotherApp, TmIcons.OpenExternal, null)
            Kind.CopyLinkAtTime -> Line(kind, s.playerCopyLinkAtTime, TmIcons.Copy, null)
            Kind.LoadSubtitleFile -> Line(kind, s.playerLoadSubtitleFile, TmIcons.Subtitles, null)
            Kind.SaveToDownloads -> Line(kind, s.playerSaveToDownloads, TmIcons.Download, s.playerSaveToDownloadsDetail)
            Kind.MarkWatched -> if (host.watched()) {
                Line(kind, s.playerMarkUnwatched, TmIcons.Close, s.playerMarkUnwatchedDetail)
            } else {
                Line(kind, s.playerMarkWatched, TmIcons.Check, s.playerMarkWatchedDetail)
            }
            Kind.AddToList -> Line(kind, s.listsAddTo, TmIcons.List, s.listsAddToDetail)
            Kind.ReportStutter -> Line(kind, s.playerReportStutter, TmIcons.Info, if (host.tv) s.playerReportStutterDetailTv else s.playerReportStutterDetail)
            Kind.ReportWrongPicture -> Line(kind, s.playerReportWrongPicture, TmIcons.Info, s.playerReportWrongPictureDetail)
            Kind.MorePictureSound -> Line(kind, s.playerMorePictureSound, TmIcons.AspectRatio, null)
            Kind.RemoteKeys -> Line(kind, s.playerRemoteKeys, TmIcons.Remote, s.playerRemoteKeysDetail)
        }
    }

    /**
     * A line chosen. A page opens in place; a switch or a frame step acts and leaves the panel up
     * with the new value; anything else closes the panel first, so what it opens (the lock, the
     * corner window, another app) is on top.
     */
    private fun choose(kind: Kind) {
        val pageFor: Page? = when (kind) {
            Kind.PictureShape -> Page.Shape
            Kind.Speed -> Page.Speed
            Kind.Stereo -> Page.Stereo
            Kind.SleepTimer -> Page.Sleep
            Kind.RemoteKeys -> Page.Keys
            Kind.MorePictureSound -> Page.More
            Kind.RotatePicture -> Page.Rotation
            Kind.PlayerVolume -> Page.Volume
            Kind.Brightness -> Page.Brightness
            Kind.Chapters -> Page.Chapters
            Kind.Bookmarks -> host.bookmarks()?.let { Page.Bookmarks(it) }
            Kind.AddToList -> host.addToList()?.let { Page.Lists(it) }
            Kind.PlaybackDetails -> host.playbackDetails()?.let { (title, lines) -> Page.Details(title, lines) }
            // The phone asks for a note first, at the moment the line was chosen; the television
            // saves at once, without the keyboard.
            Kind.AddBookmark -> if (host.tv) null else host.bookmarks()?.let { Page.Note(it.position(), null, it, fromList = false) }
            else -> null
        }
        if (pageFor != null) {
            // Its own door is where Back lands; the page starts on its first line.
            openedFrom = kind.takeIf { it != Kind.MorePictureSound }
            page = pageFor
            return
        }
        val staysOpen = kind in STAYS_OPEN
        if (!staysOpen) close()
        if (host.tv) {
            runCatching { PlayerMenuEntry.valueOf(kind.name) }.getOrNull()?.let(host::onTvEntry)
        } else {
            runCatching { PhoneMenuEntry.valueOf(kind.name) }.getOrNull()?.let(host::onPhoneEntry)
        }
        if (staysOpen) refresh()
    }

    /** One step of Player volume from the main page's line, which stays where it is. */
    private fun stepVolume(up: Boolean) {
        val now = host.playerVolume()
        if (!PlayerVolume.canStep(now, up)) return
        host.setPlayerVolume(PlayerVolume.step(now, up))
        refresh()
    }

    // ---- the pages ----------------------------------------------------------------------------

    @Composable
    private fun SubPage(current: Page) {
        @Suppress("UNUSED_VARIABLE") val seen = version
        when (current) {
            Page.Main -> Unit
            Page.More -> MorePage()
            // A shape or a 3D choice takes effect at once and the page stays, beside the picture
            // it changes; a speed or a sleep length is the end of the errand and closes.
            Page.Shape -> ShapeSheet(
                current = host.shape(),
                onPick = { host.setShape(it); refresh() },
                onDismiss = ::back,
                onClose = ::close,
            )
            Page.Speed -> {
                var speed by remember { mutableStateOf(host.speed()) }
                var skipping by remember { mutableStateOf(host.skipSilence()) }
                SpeedSheet(
                    current = speed,
                    onPick = { close(); host.setSpeed(it) },
                    onDismiss = ::back,
                    onClose = ::close,
                    skipSilence = skipping,
                    onSkipSilence = { on -> skipping = on; host.setSkipSilence(on) },
                    onFine = { next -> speed = next; host.setSpeed(next) },
                )
            }
            Page.Stereo -> {
                var stereo by remember { mutableStateOf(host.stereo()) }
                var refused by remember { mutableStateOf<String?>(null) }
                StereoSheet(
                    current = stereo,
                    tagged = host.stereoTagged(),
                    refused = refused,
                    onChange = {
                        val (why, now) = host.setStereo(it)
                        refused = why
                        stereo = now
                    },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            Page.Sleep -> SleepSheet(
                running = host.sleepDetail(),
                chosen = host.sleepChoice(),
                onPick = { close(); host.setSleep(it) },
                onDismiss = ::back,
                onClose = ::close,
            )
            Page.Keys -> RemoteKeysPage(onBack = ::back)
            Page.KeyboardKeys -> KeyboardKeysPage(onBack = ::close)
            // A turn and a volume step act at once and the page stays, beside what they change.
            Page.Rotation -> {
                var rotation by remember { mutableStateOf(host.pictureRotation()) }
                var refused by remember { mutableStateOf<String?>(null) }
                RotationSheet(
                    current = rotation,
                    refused = refused,
                    onPick = {
                        val (why, now) = host.setPictureRotation(it)
                        refused = why
                        rotation = now
                    },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            Page.Volume -> {
                var volume by remember { mutableStateOf(host.playerVolume()) }
                VolumeSheet(
                    current = volume,
                    onChange = { next ->
                        volume = next
                        host.setPlayerVolume(next)
                    },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            Page.Brightness -> {
                var level by remember { mutableStateOf(host.brightness()) }
                BrightnessSheet(
                    current = level,
                    onChange = { next ->
                        level = next
                        host.setBrightness(next)
                    },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            // A chapter chosen is the end of the errand: the jump is made and the panel closes.
            Page.Chapters -> {
                val rows = remember { host.chapterList() }
                ChaptersSheet(
                    rows = rows,
                    onPick = { row -> close(); host.jumpToChapter(row.startMs) },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            is Page.Details -> PlaybackDetailsSheet(current.title, current.lines, onClose = ::back)
            is Page.Lists -> {
                val target = current.target
                val s = LocalStrings.current
                val all by remember(target.lists) { target.lists.visible }.collectAsState(initial = null)
                val actions = remember(target, s) { ListPickerActions(target.lists, s, target.record, target.say) }
                PlayerListsSheet(
                    record = target.record,
                    lists = all,
                    onPick = { list, _ -> actions.toggle(list) },
                    onNew = { name -> actions.create(name, all?.size ?: 0) },
                    onBack = ::back,
                )
            }
            is Page.Bookmarks -> {
                val actions = current.actions
                val list by actions.bookmarks.collectAsState()
                BookmarksSheet(
                    bookmarks = list,
                    onAdd = {
                        val at = actions.position()
                        if (host.tv) actions.add(at, "") else page = Page.Note(at, null, actions, fromList = true)
                    },
                    onPick = { page = Page.BookmarkActions(it, actions) },
                    onDismiss = ::back,
                    onClose = ::close,
                )
            }
            is Page.BookmarkActions -> {
                val actions = current.actions
                val toList = { page = Page.Bookmarks(actions) }
                BookmarkActionsSheet(
                    mark = current.mark,
                    onPlay = { close(); actions.jump(current.mark) },
                    onNote = { page = Page.Note(current.mark.positionMs, current.mark, actions, fromList = true) },
                    onDelete = { actions.delete(current.mark); toList() },
                    onDismiss = toList,
                    onClose = ::close,
                )
            }
            is Page.Note -> {
                val actions = current.actions
                val done = { if (current.fromList) page = Page.Bookmarks(actions) else close() }
                val s = LocalStrings.current
                BookmarkNoteSheet(
                    title = s.playerBookmarkNoteTitle(Translator.messages.formatter.clock(current.positionMs)),
                    initial = current.editing?.note.orEmpty(),
                    saveLabel = if (current.editing != null) s.playerBookmarkSaveNote else s.playerBookmarkSave,
                    onSave = { note ->
                        val editing = current.editing
                        if (editing != null) actions.rename(editing, note) else actions.add(current.positionMs, note)
                        done()
                    },
                    onDismiss = { if (current.fromList) page = Page.Bookmarks(actions) else back() },
                    onClose = ::close,
                )
            }
        }
    }

    /** The panel's heading: what it is, the video under it, and on a touch screen Close. */
    @Composable
    private fun Header(title: String, subtitle: String?) {
        val s = LocalStrings.current
        val touch = isTouch()
        Row(
            Modifier.fillMaxWidth().padding(start = PAD, end = if (touch) 8.dp else PAD, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (touch) CloseButton(::close)
        }
    }

    /**
     * A picker drawn as a page of the panel: its heading is the Back line (the arrow and the
     * title, as a settings panel's sub-page has it), the note under that, the lines under that.
     * On a television the Back line is a tile the remote can stand on; the remote lands on the
     * picker's own choice, or on Back when the page has none.
     */
    @Composable
    private fun PageFrame(choice: ChoicePage) {
        val s = LocalStrings.current
        val touch = isTouch()
        val backFocus = remember { FocusRequester() }
        var focusInside by remember { mutableStateOf(false) }
        SideEffect { pageBack = choice.onBack }
        Column(
            Modifier
                .fillMaxWidth()
                .onFocusChanged { focusInside = it.hasFocus },
        ) {
            val backModifier = Modifier
                .focusRequester(backFocus)
                .then(if (choice.closeFocus != null) Modifier.focusRequester(choice.closeFocus) else Modifier)
            if (touch) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.tmplayer.ui.components.IconTip(s.commonBack, side = com.tmplayer.ui.components.TipSide.Below) {
                        PressIconButton(onClick = choice.onBack, modifier = backModifier) {
                            M3Icon(TmIcons.ArrowBack, contentDescription = s.commonBack, tint = Tone.text)
                        }
                    }
                    Text(
                        choice.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Tone.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    CloseButton(::close)
                }
            } else {
                Column(Modifier.padding(start = PAD, end = PAD, top = 16.dp)) {
                    TvChoiceRow(title = choice.title, icon = TmIcons.ArrowBack, modifier = backModifier, onClick = choice.onBack)
                }
            }
            if (choice.note != null) {
                Text(
                    choice.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Tone.muted,
                    modifier = Modifier.padding(horizontal = PAD).padding(top = 4.dp),
                )
            }
            Spacer(Modifier.size(8.dp))
            CompositionLocalProvider(LocalOnFloating provides true) {
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = PAD), content = choice.content)
            }
        }
        if (!touch) {
            // A page with nothing of its own to stand on (the details) puts the remote on Back.
            LaunchedEffect(choice.title) {
                withFrameNanos { }
                withFrameNanos { }
                if (!focusInside) { val _ = runCatching { backFocus.requestFocus() } }
            }
        }
    }

    private companion object {
        /** From this width a touch screen has room for the panel beside the picture. */
        val SIDE_FROM = 600.dp
        val PHONE_WIDTH = 360.dp
        val TV_WIDTH = 400.dp

        /** The pages' side padding, which a [ChoiceList] on a phone runs its rows through. */
        val PAD = 24.dp

        /**
         * Lighter than a dialog's dim: the panel sits beside a video that keeps playing, which
         * should still read. Material's own scrim for a modal side sheet.
         */
        const val SCRIM_ALPHA = 0.32f

        /** Lines that act and leave the panel up: the switches and the frame steps. */
        val STAYS_OPEN = setOf(Kind.ZoomOut, Kind.ZoomIn, Kind.VolumeBoost, Kind.NightMode, Kind.EvenVolume, Kind.RepeatVideo, Kind.NextFrame, Kind.PreviousFrame)
    }
}

/**
 * The remote's keys, a page of the panel. Each row takes focus without doing anything when
 * pressed, which is what lets the D-pad walk a table taller than the screen.
 */
@Composable
private fun RemoteKeysPage(onBack: () -> Unit) {
    val s = LocalStrings.current
    val first = remember { FocusRequester() }
    ChoiceSheet(title = s.playerRemoteKeys, note = s.playerRemoteKeysClose, onDismiss = onBack) {
        ChoiceList {
            RemoteKeys.ROWS.forEachIndexed { index, (key, does) ->
                KeyRow(key, does, if (index == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
        FocusOnOpen(first)
    }
}

/** The keyboard's keys, as [RemoteKeysPage] draws the remote's: the rows come from the shared table. */
@Composable
private fun KeyboardKeysPage(onBack: () -> Unit) {
    val s = LocalStrings.current
    val first = remember { FocusRequester() }
    val rows = remember { PlayerKeyMap.androidSheet() }
    ChoiceSheet(title = s.keysKeyboardTitle, note = s.playerRemoteKeysClose, onDismiss = onBack) {
        ChoiceList {
            rows.forEachIndexed { index, row ->
                KeyRow(row.keys, row.what, if (index == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
        FocusOnOpen(first)
    }
}

@Composable
private fun KeyRow(key: String, does: String, modifier: Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background by animateColorAsState(
        targetValue = if (focused) Tone.surfaceHigh else Color.Transparent,
        animationSpec = Motion.enter(Motion.Role.Fade, rememberMotion()),
        label = "keyRow",
    )
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.Medium))
            .background(background)
            .focusRing(focused, RoundedCornerShape(Corner.Medium), filled = false)
            .focusable(interactionSource = interactions)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(key, style = MaterialTheme.typography.titleMedium, color = Tone.text)
        Text(does, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
    }
}
