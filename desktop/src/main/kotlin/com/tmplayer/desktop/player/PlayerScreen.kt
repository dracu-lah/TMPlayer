package com.tmplayer.desktop.player

import com.tmplayer.data.PostStart
import com.tmplayer.data.QualityWish
import com.tmplayer.data.TelegramQualities
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.desktop.os.MediaKeyEcho
import com.tmplayer.desktop.os.MiniPlayerWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed as pointerCtrl
import androidx.compose.ui.input.pointer.isMetaPressed as pointerMeta
import androidx.compose.ui.input.pointer.isShiftPressed as pointerShift
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalWindowInfo
import com.tmplayer.data.MediaItem
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.SubtitleTarget
import com.tmplayer.data.MediaName
import com.tmplayer.data.EpisodeNeighbours
import com.tmplayer.data.SeriesShelf
import com.tmplayer.online.EpisodeNames
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipSegment
import com.tmplayer.online.SkipController
import com.tmplayer.online.SkipOffer
import com.tmplayer.online.SkipSegments
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ResumeRules
import com.tmplayer.data.ResumeState
import com.tmplayer.data.SettingsStore
import com.tmplayer.player.VolumeWarning
import com.tmplayer.desktop.os.UserDirs
import com.tmplayer.data.TrackChoice
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.Bookmark
import com.tmplayer.data.BookmarkJump
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.CopyHandoff
import com.tmplayer.data.BookmarkStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.WatchedWords
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.player.PictureZoom
import com.tmplayer.player.PlaybackSpeed
import com.tmplayer.player.Stereo3d
import com.tmplayer.player.SeekUndo
import com.tmplayer.player.SleepTimer
import com.tmplayer.player.SpeedMemory
import com.tmplayer.player.PauseControls
import com.tmplayer.player.StillWatching
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.HoldRail
import com.tmplayer.player.TouchPrefs
import com.tmplayer.player.TrackPreferences
import com.tmplayer.player.TrackRules
import com.tmplayer.player.SeriesShape
import com.tmplayer.player.VideoScale
import com.tmplayer.platform.Logger
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.tmplayer.player.SubtitlePlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.openani.mediamp.mpv.compose.MpvMediampPlayerSurface
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

/** Outlives the screen, so the resume write on the way out survives the Back that caused it. */
private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("PlayerScreen"))

/** What fills the screen besides the video. */
internal sealed interface Phase {
    data class Loading(val message: String) : Phase
    data object Playing : Phase
    /** [noRoom]: refused for space on the drive, which Free up space answers better than Try again. */
    data class Failed(val message: String, val noRoom: Boolean = false, val format: String = "", val details: String = "") : Phase
    data class Countdown(val next: MediaItem, val seconds: Int) : Phase
    data object Finished : Phase

    /**
     * "Still watching?", with playback stopped and the downloads held. [next] is the episode
     * autoplay was about to start, which Keep watching starts instead; [ended] is a video that had
     * already played to the end, where there is nothing to carry on with but the finished sheet.
     */
    data class StillWatching(val why: String, val next: MediaItem?, val ended: Boolean) : Phase
}

/** One flash of feedback over the picture; [id] restarts the animation for a repeat. */
internal data class Flash(val kind: Kind, val text: String, val id: Long, val above: Boolean = false) {
    // No play or pause glyph: a pause brings the controls up, and their centre button's own
    // change is the answer to it (see PauseControls).
    enum class Kind { SeekBack, SeekForward, Text, Volume }
}

/** The volume warning line up over the picture ("Above 100%: ..."), gone after [holdMs]; [id] restarts it for a repeat. */
internal data class VolumeWarnLine(val id: Long, val holdMs: Long)

internal enum class MenuPage { Main, Audio, Subtitles, Speed, Shape, Sleep, SubtitleStyle, Bookmarks, Copies, Stereo, More, ChatSubtitles, Chapters }

/** Where an open menu hangs: at the cursor for a right click, or under a button. */
internal data class MenuAt(val page: MenuPage, val anchor: Anchor, val at: Offset = Offset.Zero) {
    enum class Anchor { Cursor, Overflow, Subtitles, Audio, Speed }

    /**
     * The right click and the More button open the side panel docked to the window's end edge
     * (HX16), drawn in the player's own window; the bar's subtitle, audio and speed buttons keep
     * their small menus.
     */
    val panel: Boolean get() = anchor == Anchor.Cursor || anchor == Anchor.Overflow

    /**
     * The page Back returns to, or null on the page a button's own menu opens at: that menu has no
     * Back line, a click outside closes it.
     */
    fun parentPage(): MenuPage? = when (page) {
        MenuPage.Main -> null
        MenuPage.Audio -> if (anchor == Anchor.Audio) null else MenuPage.Main
        MenuPage.Subtitles -> if (anchor == Anchor.Subtitles) null else MenuPage.Main
        MenuPage.Speed -> if (anchor == Anchor.Speed) null else MenuPage.Main
        MenuPage.Sleep, MenuPage.Chapters, MenuPage.Shape, MenuPage.Bookmarks, MenuPage.Copies, MenuPage.More -> MenuPage.Main
        MenuPage.Stereo -> MenuPage.More
        MenuPage.SubtitleStyle -> if (anchor == Anchor.Subtitles) MenuPage.Subtitles else MenuPage.Main
        MenuPage.ChatSubtitles -> MenuPage.Subtitles
    }
}

private val blankCursor: PointerIcon by lazy {
    // A toolkit without a display (a headless test run, a session without X) cannot draw a custom
    // cursor: the pointer then simply stays as it is instead of taking the player down.
    runCatching {
        PointerIcon(
            Toolkit.getDefaultToolkit().createCustomCursor(
                BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank",
            ),
        )
    }.getOrDefault(PointerIcon.Default)
}

/**
 * The desktop player: the video, the overlay of B2.4, the keyboard of B2.2 and the mouse of B2.3,
 * over any [PlayerMedia] (Telegram in the app, a file on disk in the dev harness).
 *
 * Fullscreen belongs to the window, so the shell passes its state in and flips it through
 * [onToggleFullscreen]; the same goes for always on top, the mini player and quitting, each of
 * which is offered only when the shell passes a callback for it.
 *
 * @param startFromBeginning ignore the saved position for this first video (Start over from the
 *   browse screen). Episodes played after it resume as usual.
 * @param settings the process's one [SettingsStore]; resume points, speed, picture shape and the
 *   per series track choice are read from and written to it exactly as on Android.
 * @param watched the Watched list: a video played to the end goes on it, and the menu marks or
 *   unmarks the one playing. Null (the UI tests) leaves both out.
 * @param bookmarks the viewer's bookmarks: B and the menu add one, the menu lists them and the
 *   timebar marks them. Null (the UI tests) leaves all three out.
 * @param prefs the desktop's own settings: volume, mute and downmix are kept there across
 *   launches, and the wheel and decoder choices are read from it.
 * @param onPlayingItemChanged called with each item once it has opened, including episodes the
 *   player moved on to by itself.
 * @param onEngine hands the engine out once it exists, for the dev harness's scripted runs.
 * @param onEpisodeControls whether there is an episode either side, and how to move there, for the
 *   OS media controls; sent again when the answer changes.
 * @param detailsOpen start with the Playback details panel up (the harness's `--details`).
 * @param menuOpen start with the menu open at that page, by its name in [MenuPage] (the harness's `--menu`).
 * @param downloads the download queue, held while "Still watching?" is up. Null leaves it be.
 * @param idleLimitMs playback without input before "Still watching?" asks; the harness shortens it.
 * @param shortcutsOpen start with the "?" sheet up (the harness's `--shortcuts`).
 * @param screenshotDir where S puts its pictures: Pictures/TMPlayer, or a temp folder in the tests.
 * @param engineFactory the engine; libmpv in the app, a fake in the UI tests that drive the mouse.
 * @param onlineOpen start with the online subtitle panel up; [onlinePreset] fills it without a
 *   search, for the render test.
 * @param backdrop what is painted behind the overlay; the promo fixture leaves it clear so the
 *   still it draws underneath shows where libmpv's picture would.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
    media: PlayerMedia,
    startFromBeginning: Boolean,
    onBack: () -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    settings: SettingsStore,
    prefs: DesktopPrefs,
    watched: WatchedStore? = null,
    bookmarks: BookmarkStore? = null,
    modifier: Modifier = Modifier,
    onMiniPlayer: (() -> Unit)? = null,
    onToggleAlwaysOnTop: (() -> Unit)? = null,
    onQuit: (() -> Unit)? = null,
    onPlayingItemChanged: (MediaItem) -> Unit = {},
    onEngine: (PlaybackEngine) -> Unit = {},
    detailsOpen: Boolean = false,
    menuOpen: String? = null,
    downloads: DownloadRunner? = null,
    idleLimitMs: Long = StillWatching.IDLE_LIMIT_MS,
    shortcutsOpen: Boolean = false,
    screenshotDir: () -> java.io.File = { java.io.File(UserDirs.pictures(), "TMPlayer") },
    engineFactory: () -> PlaybackEngine = { MpvNatives.acquire(OpenPrefs.hwdecFor(prefs.now.softwareDecoding)) },
    backdrop: Color = Color.Black,
    /** The loader's picture where there is no online metadata; for the fixtures, which have no TDLib. */
    loaderThumbnail: androidx.compose.ui.graphics.ImageBitmap? = null,
    onlineOpen: Boolean = false,
    onlinePreset: com.tmplayer.online.SearchResult? = null,
    /** Start with the episode list up, once the chat has answered: the render test's and the promo's. */
    episodesOpen: Boolean = false,
    /** The screen was locked or unlocked, for the OS media controls to hold off ([PlayerHost]). */
    onLockedChanged: (Boolean) -> Unit = {},
    onEpisodeControls: (EpisodeControls) -> Unit = {},
    /** Start locked, with the Unlock button up: the render test's. */
    lockedAtStart: Boolean = false,
    /** "Not enough space": close the player for Downloads with Free up space up. Null hides it. */
    onFreeUpSpace: (() -> Unit)? = null,
    /** The menu's "Open in another app" (the video and where it is); null (the dev harness, tests) does nothing. */
    onOpenElsewhere: ((MediaItem, Long) -> Unit)? = null,
) {
    // Split so that no method grows past what the release build's ProGuard can write stack map
    // frames for (HX1, as SeriesPanel and AddChatsScreen were): one method of about 2,400 lines
    // and well over a hundred locals failed verifyReleaseClasses. PlayerUi is what the screen
    // remembers, MediaUi, VideoUi and MessageUi what it remembers per media, per video and per
    // message, PlayerSession its actions and what one composition reads (what the body's local
    // functions captured), and the stages below, called in the order the body ran them, its
    // effects and what it draws. Every stage is non-restartable, so a state read in any of them
    // recomposes this screen as before.
    val s = LocalStrings.current
    val ui = remember { PlayerUi(s.playerOpeningVideo, menuOpen, detailsOpen, onlineOpen, shortcutsOpen, episodesOpen, lockedAtStart) }
    val held = remember(media) { MediaUi(media, startFromBeginning) }
    val video = remember(held.current) { VideoUi(held.current, ui.keepRepeat, ui.skipSay) }
    val message = rememberForMessage(held.current.item) { MessageUi() }
    val session = PlayerSession(
        ui, held, video, message, s, androidx.compose.ui.platform.LocalFocusManager.current,
        settings, prefs, watched, bookmarks, onBack, fullscreen, onToggleFullscreen, onMiniPlayer, onToggleAlwaysOnTop,
        onQuit, onPlayingItemChanged, onEngine, downloads, idleLimitMs, screenshotDir, engineFactory, backdrop,
        loaderThumbnail, onlinePreset, onLockedChanged, onFreeUpSpace, onOpenElsewhere,
        onEpisodeControls,
        undoToast = com.tmplayer.ui.components.rememberActionToast(),
    )
    session.Gather()
    session.Opening()
    session.Ending()
    session.Controls()
    session.Body(modifier)
    session.Refocus()
}

/** What [PlayerScreen] remembers for as long as it is open. */
private class PlayerUi(
    opening: String,
    menuOpen: String?,
    detailsOpen: Boolean,
    onlineOpen: Boolean,
    shortcutsOpen: Boolean,
    episodesOpen: Boolean,
    lockedAtStart: Boolean,
) {
    // The profile this player was opened for (HX88): its resume saves are never another profile's.
    val accountOwner = com.tmplayer.data.Accounts.stamp
    // What the TV is told the video is called, read when a cast loads it.
    val castTitle = arrayOf(com.tmplayer.desktop.cast.CastTitle(""))
    // When libmpv cannot load (Windows blocked it), the reason the stand-in's status sheet shows (HX36).
    val engineBlocked = arrayOfNulls<String>(1)

    // The free zoom over the picture shape (PictureZoom), and the size of the area the picture is
    // drawn in, which its pointer positions and its clamp are measured against.
    var zoom by mutableStateOf(PictureZoom.NONE)

    /** Each video's zoom for as long as this player lives (T15): the next episode and back finds it as left. */
    val zoomMemory = com.tmplayer.player.ZoomMemory()
    var zoomKey: String? = null
    var videoBox by mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)

    var attempt by mutableIntStateOf(0)
    var phase by mutableStateOf<Phase>(Phase.Loading(opening))
    // The opening's start point and [StreamReads] when it began, for the loader's staged line.
    var openingStartMs by mutableStateOf(0L)
    val openingBytesAt = longArrayOf(0L)
    // True once the viewer has scrubbed or jumped during this open, preventing a late remote sync pull from moving the playhead.
    val userSeeked = booleanArrayOf(false)
    // The Telegram stream opened last, for Try again while a read of it waits (HX111).
    val openedStream = arrayOfNulls<TdMediaData>(1)
    var episodes by mutableStateOf(Episodes(unread = true))
    // The first read behind [episodes] has ended: an unread answer may be asked again.
    var episodesRead by mutableStateOf(false)
    // The media handed on to a Telegram copy before it ever opened, whose leaving saves nothing.
    val neverOpened = arrayOfNulls<PlayerMedia>(1)
    var resumedFrom by mutableStateOf<Long?>(null)
    var autoplayNext by mutableStateOf(true)
    var nextUpDismissed by mutableStateOf(false)
    var nextUpShown by mutableStateOf(false)
    var trackChoice by mutableStateOf(TrackChoice())
    var showRemaining by mutableStateOf(false)
    var ignoreClicks by mutableStateOf(false)
    // Lock the screen ([PlayerLock]): whether it is on, when the Unlock button was last asked
    // for (it fades [PlayerLock.SHOW_MS] after), and the hold of Enter toward an unlock.
    var screenLocked by mutableStateOf(lockedAtStart)
    var unlockWanted by mutableLongStateOf(if (lockedAtStart) System.nanoTime() else 0L)
    var showUnlock by mutableStateOf(lockedAtStart)
    var unlockHold by mutableStateOf<Job?>(null)
    var tdlibVersion by mutableStateOf<String?>(null)

    var controlsUp by mutableStateOf(true)
    var activity by mutableLongStateOf(0L)
    /** Where the pointer last moved to over the player; not state, nothing draws from it. */
    var lastPointer: Offset? = null
    var overControls by mutableStateOf(false)
    var menu by mutableStateOf(MenuPage.entries.firstOrNull { it.name.equals(menuOpen, ignoreCase = true) }?.let { MenuAt(it, MenuAt.Anchor.Cursor, Offset(240f, 120f)) })
    var showDetails by mutableStateOf(detailsOpen)
    var showOnline by mutableStateOf(onlineOpen)
    // Which search the online panel runs: OpenSubtitles and SubDL, or MSone.
    var onlineMsone by mutableStateOf(false)
    var onlineSubMaker by mutableStateOf(false)
    // The video SubMaker translations were started for, so they end with it (leaving the player or another video).
    var translatingVideo by mutableStateOf<String?>(null)
    var showShortcuts by mutableStateOf(shortcutsOpen)
    var showEpisodes by mutableStateOf(episodesOpen)
    var flash by mutableStateOf<Flash?>(null)

    var volumeWarn by mutableStateOf<VolumeWarnLine?>(null)
    var seekRun by mutableStateOf(0L to 0L) // (accumulated ms, last at)
    // Videos marked watched from this player. Their position is forgotten on the way out rather
    // than saved, or leaving would put them straight back into Continue watching (as on Android).
    val markedHere = mutableSetOf<String>()
    // Videos already put on the Watched list for being left past 90 %, so leaving the same one
    // twice (switching away, then closing) marks it once.
    val watchedHere = mutableSetOf<String>()
    val finishedHere = HashMap<String, com.tmplayer.data.FinishedHere>()
    var movingTo: MediaItem? = null
    // Chapters, the online lists and the viewer's marks merged, with the per kind choice and the
    // countdown: what the controller says goes over the picture.
    val skipSay = arrayOf<(String) -> Unit>({})
    // Repeat this video (EG-F52): lasts for the video it was switched on for; "Keep repeat on"
    // carries it to the next ([com.tmplayer.data.RepeatVideo.repeats]). Excludes the A-B repeat.
    var keepRepeat by mutableStateOf(false)

    // "Still watching?" and the sleep timer (CP07). The counts live for the whole player session,
    // so they carry across the episodes autoplay moves on to, and any input starts them again.
    var autoplayedInARow by mutableIntStateOf(0)
    var idleMs by mutableLongStateOf(0L)
    var sleepAt by mutableLongStateOf(0L)
    var sleepAtTheEnd by mutableStateOf(false)
    var heldDownloads by mutableStateOf(emptyList<Int>())
    // Where Keep watching opens the video again, past the saved resume point and its rules.
    var reopenAt by mutableStateOf<Long?>(null)

    // A change of renderer, the video as it stood then, and how many restarts are left.
    var renderer = com.tmplayer.desktop.os.RendererChanges.count
    var carried: Carried? = null
    val restarts = RestartBudget()

    val focus = FocusRequester()
    // Whether the keys are on the player itself rather than on one of its controls: in the
    // big-screen mode a remote walks into the controls with Up and Down (plan 8.7).
    var keysOnPlayer by mutableStateOf(true)
    // Tab has walked focus into the controls: Space, Enter and the arrows are then the focused
    // control's, not the player's (WP-47). A click or a refocus ends it, so a control the mouse
    // pressed never takes the seek keys from the picture.
    var navByKeyboard by mutableStateOf(false)
    // The note dialog: for a new bookmark at a position, or for one already made.
    var notePrompt by mutableStateOf<NotePrompt?>(null)
    // The "Go to a time" dialog ({cmd}+G).
    var timePrompt by mutableStateOf(false)
    // "Add to a list" (HX43): the video as it was when the line was chosen, so the picker keeps
    // naming the one it was opened for even if the next episode starts under it.
    var listPicking by mutableStateOf<com.tmplayer.data.WatchLaterRecord?>(null)
    // The speed to go back to when a hold ends; null while no hold has changed it.
    var speedBeforeHold by mutableStateOf<Float?>(null)
    // The rail step a hold plays at, shown at the right of the picture while the button is down (HX105).
    var holdStep by mutableStateOf<Float?>(null)
    // The resume after a pause lets the controls go sooner when they were down before it (PauseControls).
    var quickHide by mutableStateOf(false)
    // Whether Compose's focus is on the picture or inside it, where [PlayerSession.playerKey] hears the keys itself.
    var focusInside by mutableStateOf(false)
    val wheelStepper = WheelStepper()
}

/** What [PlayerScreen] remembers for the media it was handed, which the player moves on from. */
private class MediaUi(media: PlayerMedia, startFromBeginning: Boolean) {
    var current by mutableStateOf(media)
    var ignoreSavedPosition by mutableStateOf(startFromBeginning)
}

/** What [PlayerScreen] remembers for the video playing: a new video starts with none of it. */
private class VideoUi(current: PlayerMedia, keepRepeat: Boolean, skipSay: Array<(String) -> Unit>) {
    // Where this video's intro, recap and credits are, from the online lookups, and the ones
    // already skipped (by start), which do not offer themselves again in this playback. Both
    // belong to the video playing: an episode switch starts with none until its own answer.
    var skips by mutableStateOf(emptyList<SkipSegment>())
    var skipped by mutableStateOf(emptySet<Long>())
    // Chapters, the online lists and the viewer's marks merged, with the per kind choice and the
    // countdown; and what the pill shows now, which the loop in Ending keeps current.
    val skipCtl = SkipController { skipSay[0](it) }.also { it.start(current.item) }
    var skipOffer by mutableStateOf<SkipOffer?>(null)
    var introMarking by mutableStateOf(false)
    // A-B repeat, for the video playing only: a new video starts with none.
    var abLoop by mutableStateOf<AbLoop?>(null)
    var repeatVideo by mutableStateOf(com.tmplayer.data.RepeatVideo.repeats(current.item, keepRepeat))
    // "Back to 12:34" after a long jump, for the video playing only. See [SeekUndo].
    val seekUndo = SeekUndo()
    var undoOffer by mutableStateOf<SeekUndo.Offer?>(null)
}

/** What [PlayerScreen] remembers per message, kept through [rememberForMessage]. */
private class MessageUi {
    // The message as Telegram has it now (CP80): its lighter copies, start time and storyboard.
    // The grid's item already carries them; one rebuilt from a record is read again.
    var post by mutableStateOf<MediaItem?>(null)
    // Telegram's copy was chosen by the player for a slow line, not by the viewer: the Copies menu says so.
    var lighterForLine by mutableStateOf(false)
    // The quality read off the decoded picture, so the labels are drawn again once it is known.
    var decodedLabel by mutableStateOf<String?>(null)
    // The subtitle files posted in this video's chat (EG-F48), looked for once when the Subtitles menu
    // first opens: one search, kept for the video, and nothing when offline or the kids lock leaves
    // the chat out. The menu shows "In this chat" only when there are some.
    var chatHits by mutableStateOf(emptyList<com.tmplayer.player.ChatSubtitles.Hit>())
    var chatAsked by mutableStateOf(false)
    // "This video only" for the subtitle look (WP-29): this video keeps a look of its own.
    var styleThisVideo by mutableStateOf(false)
    // The offsets as stored for this video, apart from what the engine plays: an inherited sound delay
    // (the device's) must never be written down as the video's own.
    var fileDelays by mutableStateOf(SyncDelays())
    var deviceAudioMs by mutableStateOf(0L)
}

/**
 * One composition of [PlayerScreen]: the screen's parameters, its remembered states under the names
 * the body gave them, the values that composition read, and every action of the screen. A new one
 * each composition, as the body's local functions were, so an action sees what its composition saw;
 * the stages fill in what they compute as they run, before anything calls on it.
 */
private class PlayerSession(
    val ui: PlayerUi,
    val held: MediaUi,
    val video: VideoUi,
    val message: MessageUi,
    val s: com.tmplayer.i18n.Messages,
    val focusManager: androidx.compose.ui.focus.FocusManager,
    val settings: SettingsStore,
    val prefs: DesktopPrefs,
    val watched: WatchedStore?,
    val bookmarks: BookmarkStore?,
    val onBack: () -> Unit,
    val fullscreen: Boolean,
    val onToggleFullscreen: () -> Unit,
    val onMiniPlayer: (() -> Unit)?,
    val onToggleAlwaysOnTop: (() -> Unit)?,
    val onQuit: (() -> Unit)?,
    val onPlayingItemChanged: (MediaItem) -> Unit,
    val onEngine: (PlaybackEngine) -> Unit,
    val downloads: DownloadRunner?,
    val idleLimitMs: Long,
    val screenshotDir: () -> java.io.File,
    val engineFactory: () -> PlaybackEngine,
    val backdrop: Color,
    val loaderThumbnail: androidx.compose.ui.graphics.ImageBitmap?,
    val onlinePreset: com.tmplayer.online.SearchResult?,
    val onLockedChanged: (Boolean) -> Unit,
    val onFreeUpSpace: (() -> Unit)?,
    val onOpenElsewhere: ((MediaItem, Long) -> Unit)?,
    val onEpisodeControls: (EpisodeControls) -> Unit,
    val undoToast: com.tmplayer.ui.components.ActionToaster,
) {
    // ---- remembered for the whole screen (PlayerUi) ----------------------------------------------
    val accountOwner = ui.accountOwner
    val castTitle = ui.castTitle
    val engineBlocked = ui.engineBlocked
    var zoom by ui::zoom
    val zoomMemory get() = ui.zoomMemory
    var zoomKey by ui::zoomKey
    var videoBox by ui::videoBox
    var attempt by ui::attempt
    var phase by ui::phase
    var openingStartMs by ui::openingStartMs
    val openingBytesAt = ui.openingBytesAt
    val userSeeked = ui.userSeeked
    val openedStream = ui.openedStream
    var episodes by ui::episodes
    var episodesRead by ui::episodesRead
    val neverOpened = ui.neverOpened
    var resumedFrom by ui::resumedFrom
    var autoplayNext by ui::autoplayNext
    var nextUpDismissed by ui::nextUpDismissed
    var nextUpShown by ui::nextUpShown
    var trackChoice by ui::trackChoice
    var showRemaining by ui::showRemaining
    var ignoreClicks by ui::ignoreClicks
    var screenLocked by ui::screenLocked
    var unlockWanted by ui::unlockWanted
    var showUnlock by ui::showUnlock
    var unlockHold by ui::unlockHold
    var tdlibVersion by ui::tdlibVersion
    var controlsUp by ui::controlsUp
    var activity by ui::activity
    var lastPointer by ui::lastPointer
    var overControls by ui::overControls
    var menu by ui::menu
    var showDetails by ui::showDetails
    var showOnline by ui::showOnline
    var onlineMsone by ui::onlineMsone
    var onlineSubMaker by ui::onlineSubMaker
    var translatingVideo by ui::translatingVideo
    var showShortcuts by ui::showShortcuts
    var showEpisodes by ui::showEpisodes
    var flash by ui::flash

    // The volume above 100 per cent ([VolumeWarning]): with the boost on, full volume is 150 per cent of the file's own.
    private val volumeRule = com.tmplayer.player.VolumeWarningRule()
    var volumeWarn by ui::volumeWarn
    private var volumeWarningOn = true
    private var volumeWarningSeen = true

    init {
        playerScope.launch {
            volumeWarningOn = runCatchingCancellable { settings.volumeWarningNow() }.getOrDefault(true)
            volumeWarningSeen = runCatchingCancellable { settings.hintSeenNow(com.tmplayer.data.HintIds.VOLUME_WARNING) }.getOrDefault(true)
        }
    }

    /**
     * The heard level ([SeekMath.heardVolumePercent]) of the engine as it stands now, not of the status the screen
     * last drew, so a press right after another sees what the last one did.
     */
    private fun heardNow(volume: Int? = null, boost: Boolean? = null, muted: Boolean? = null): Int {
        val now = activeEngine.state.value
        return SeekMath.heardVolumePercent(volume ?: now.volume, boost ?: now.volumeBoost, muted ?: now.muted)
    }

    /** The HUD's flash for a heard level: its figure, yellow from 101. */
    private fun showHeardVolume(heard: Int) {
        showFlash(Flash.Kind.Volume, L.messages.formatter.percent(heard / 100.0), above = VolumeWarning.isAbove(heard))
    }

    /** Say the warning when a volume change took the heard level from [before] to [after] over 100 per cent. */
    private fun noteVolumeLevel(before: Int, after: Int) {
        volumeRule.sync(before.toFloat())
        val decision = volumeRule.observe(after.toFloat(), System.nanoTime() / 1_000_000L, enabled = volumeWarningOn, firstTime = !volumeWarningSeen)
        if (!decision.show) return
        volumeWarn = VolumeWarnLine(System.nanoTime(), decision.holdMs)
        if (!volumeWarningSeen) {
            volumeWarningSeen = true
            playerScope.launch { val _ = runCatchingCancellable { settings.markHintSeen(com.tmplayer.data.HintIds.VOLUME_WARNING) }.logFailure("PlayerScreen", "settings.markHintSeen") }
        }
    }
    var seekRun by ui::seekRun
    val markedHere = ui.markedHere
    val watchedHere = ui.watchedHere
    val finishedHere = ui.finishedHere
    var movingTo by ui::movingTo
    val skipSay = ui.skipSay
    var keepRepeat by ui::keepRepeat
    var autoplayedInARow by ui::autoplayedInARow
    var idleMs by ui::idleMs
    var sleepAt by ui::sleepAt
    var sleepAtTheEnd by ui::sleepAtTheEnd
    var heldDownloads by ui::heldDownloads
    var reopenAt by ui::reopenAt
    val focus = ui.focus
    var keysOnPlayer by ui::keysOnPlayer
    var navByKeyboard by ui::navByKeyboard
    var notePrompt by ui::notePrompt
    var timePrompt by ui::timePrompt
    var listPicking by ui::listPicking
    var speedBeforeHold by ui::speedBeforeHold
    var holdStep by ui::holdStep
    private var holdRail: HoldRail.Tracker? = null
    var quickHide by ui::quickHide
    var focusInside by ui::focusInside
    val wheelStepper = ui.wheelStepper

    // ---- remembered per media, per video and per message ------------------------------------------
    var current by held::current
    var ignoreSavedPosition by held::ignoreSavedPosition
    var skips by video::skips
    var skipped by video::skipped
    val skipCtl = video.skipCtl
    var skipOffer by video::skipOffer
    var introMarking by video::introMarking
    var abLoop by video::abLoop
    var repeatVideo by video::repeatVideo
    val seekUndo = video.seekUndo
    var undoOffer by video::undoOffer
    var post by message::post
    var chatHits by message::chatHits
    var chatAsked by message::chatAsked
    var styleThisVideo by message::styleThisVideo
    var fileDelays by message::fileDelays
    var deviceAudioMs by message::deviceAudioMs

    // ---- read once per composition, as the body's own vals were ---------------------------------
    val item = current.item
    // This video's bookmarks, for the menu's list and the ticks on the timebar. A file with no
    // message behind it (the dev harness) has nothing to key them by, so it has none.
    val marksOn = bookmarks != null && hasMessage(item)
    val next = episodes.next
    // The segment the pill offers to skip. Credits that run to the end are the next-up card's
    // when there is a next episode, so they get no pill of their own; without one, the pill
    // skips to the end like any other. Never while the card is up, which has the same corner.
    // Derived from the live position (the loop in Ending), so the body hears of it as a pill
    // comes and goes only.
    val activeSkip = skipOffer?.segment
    val mac = com.tmplayer.desktop.os.OsInfo.isMac

    // ---- filled in by the stages, in the order they run -----------------------------------------
    // One search for the Cast button per player session (FQ8), not one per reveal of the controls.
    lateinit var castPresence: CastBarPresence
    lateinit var engine: com.tmplayer.desktop.cast.SwitchingEngine
    lateinit var desktopState: androidx.compose.runtime.State<com.tmplayer.desktop.DesktopSettings>
    val desktop get() = desktopState.value
    lateinit var scope: CoroutineScope
    lateinit var activeEngineState: androidx.compose.runtime.State<PlaybackEngine>
    val activeEngine get() = activeEngineState.value
    // Every update of the engine, the clock's four a second among them (see Gather).
    lateinit var liveStatus: androidx.compose.runtime.State<PlaybackStatus>
    lateinit var statusState: androidx.compose.runtime.State<PlaybackStatus>
    val status get() = statusState.value
    lateinit var tracksState: androidx.compose.runtime.State<List<MediaTrack>>
    val tracks get() = tracksState.value
    lateinit var castStateState: androidx.compose.runtime.State<com.tmplayer.desktop.cast.DesktopCast.State>

    /** Whether Telegram lets this video go to a TV (LG5): false until it has said yes; no Cast button and no cast otherwise. */
    var handOffAllowed by androidx.compose.runtime.mutableStateOf(false)
    val castState get() = castStateState.value
    lateinit var copies: List<MediaItem>

    /** [copies], or none before they are read. */
    fun copiesNow(): List<MediaItem> = if (::copies.isInitialized) copies else emptyList()
    lateinit var qualities: List<com.tmplayer.data.TelegramQuality>
    var storyboard: DesktopStoryboard? = null
    var frameSource: FrameSource? = null
    lateinit var downloadedState: androidx.compose.runtime.State<Float?>
    val downloaded get() = downloadedState.value
    lateinit var savableState: androidx.compose.runtime.State<Boolean>
    val savable get() = savableState.value
    lateinit var watchedKeysState: androidx.compose.runtime.State<Map<String, WatchedRecord>>
    val watchedKeys get() = watchedKeysState.value
    lateinit var seriesKey: String
    lateinit var speedScopes: SpeedMemory.Scopes
    lateinit var progressMapState: androidx.compose.runtime.State<Map<String, com.tmplayer.data.WatchPoint>>
    val progressMap get() = progressMapState.value
    lateinit var marksState: androidx.compose.runtime.State<List<Bookmark>>
    val marks get() = marksState.value
    var nextUpVisible = false
    lateinit var nextUpSecondsState: androidx.compose.runtime.State<Int>
    val nextUpSeconds get() = nextUpSecondsState.value
    lateinit var holdSpeedState: androidx.compose.runtime.State<Float>
    val holdSpeed get() = holdSpeedState.value
    var showControls = false
    lateinit var dispatchNowState: androidx.compose.runtime.State<(PlayerAction) -> Unit>
    lateinit var skipNowState: androidx.compose.runtime.State<(PlayerAction) -> Unit>
    val dispatchNow get() = dispatchNowState.value
    lateinit var wheelSeeksNowState: androidx.compose.runtime.State<Boolean>
    val wheelSeeksNow get() = wheelSeeksNowState.value
    lateinit var playerKeyNowState: androidx.compose.runtime.State<(androidx.compose.ui.input.key.KeyEvent) -> Boolean>
    val playerKeyNow get() = playerKeyNowState.value

    // ---- actions, as the body declared them -----------------------------------------------------
    fun showFlash(kind: Flash.Kind, text: String = "", above: Boolean = false) {
        flash = Flash(kind, text, System.nanoTime(), above)
    }

    // ---- free zoom ---------------------------------------------------------------------------
    // Ctrl+wheel around the pointer (a Windows touchpad's pinch arrives as exactly that), Alt+=
    // and Alt+-, and a drag to move the enlarged picture, all through mpv's own video-zoom and
    // video-pan. macOS and Linux deliver no pinch to a Java window, so there it is the wheel and
    // the keys. A new video, a new shape, 3D and leaving the player all start it again.

    /** The area the picture is in and the picture's size there at 100 per cent, for the shape in force. */
    fun zoomFrame(): PictureZoom.Frame? {
        val box = videoBox
        val now = status
        val aspect = if (now.videoWidth > 0 && now.videoHeight > 0) now.videoWidth.toDouble() / now.videoHeight else 0.0
        val (width, height) = now.scale.pictureSize(box.width, box.height, aspect)
        return PictureZoom.Frame(box.width.toFloat(), box.height.toFloat(), width.toFloat(), height.toFloat()).takeIf { it.valid }
    }

    /** Only over this computer's own picture while it plays: not a cast, not 3D, not locked. */
    fun zoomAllowed(): Boolean =
        phase == Phase.Playing && !screenLocked && activeEngine === engine.local && !status.stereo.on && status.videoWidth > 0

    /** [next], held inside the picture, to mpv; [say] puts the figure up ("Zoom 135%"). */
    fun applyZoom(next: PictureZoom, say: Boolean) {
        val frame = zoomFrame()
        val held = if (frame == null || !next.changed) PictureZoom.NONE else next.clampedTo(frame)
        if (held != zoom) {
            zoom = held
            val (x, y) = frame?.let(held::mpvPan) ?: (0.0 to 0.0)
            engine.setZoom(held.mpvZoom, x, y)
        }
        if (say) showFlash(Flash.Kind.Text, L.playerZoomPercent(L.messages.formatter.scalePercent(held.percent)))
    }

    /** [steps] of the zoom (negative is out) around [at], or the middle of the picture. */
    fun zoomStep(steps: Float, at: Offset? = null) {
        if (!zoomAllowed()) return
        val frame = zoomFrame() ?: return
        val focus = at ?: Offset(frame.viewWidth / 2f, frame.viewHeight / 2f)
        applyZoom(zoom.stepped(steps, focus.x, focus.y, frame), say = true)
    }

    fun resetZoom(say: Boolean) {
        if (!zoom.changed && !say) return
        applyZoom(PictureZoom.NONE, say)
    }

    fun refocus() {
        navByKeyboard = false
        val _ = runCatching { focus.requestFocus() }
    }

    /**
     * Every seek the viewer asks for goes through here and [jumpBy], so [SeekUndo] hears of it:
     * the keys, the bar, chapters, bookmarks, the skip pill and Start over. "Watch again" from
     * the end sheet does not, since the place it leaves is the end.
     */
    fun jumpTo(target: Long) {
        userSeeked[0] = true
        val to = SeekMath.clampTarget(target, status.durationMs)
        undoOffer = seekUndo.seeked(liveStatus.value.positionMs, to, System.currentTimeMillis())
        // The resume notice holds the same corner and answers the same question; the newer wins.
        if (undoOffer != null) resumedFrom = null
        // The clamped place: a chapter mark past the end of a malformed file would end the video (PB-02).
        engine.seekTo(to)
    }

    fun jumpBy(delta: Long) {
        userSeeked[0] = true
        val to = SeekMath.clampSeek(liveStatus.value.positionMs, delta, status.durationMs)
        undoOffer = seekUndo.seeked(liveStatus.value.positionMs, to, System.currentTimeMillis())
        if (undoOffer != null) resumedFrom = null
        engine.seekBy(delta)
    }

    /** The chip, or Shift+Backspace: back to where the viewer was before the jump. */
    fun undoSeek() {
        val back = seekUndo.take(System.currentTimeMillis()) ?: return
        userSeeked[0] = true
        undoOffer = null
        engine.seekToExact(back)
        showFlash(Flash.Kind.Text, SeekMath.clock(back))
    }

    /**
     * HX25: the online subtitle picked for this video before comes back by itself, and "Off" does
     * too. The kept file first, a download again only when it is gone and nothing forbids it (the
     * kids lock, a missing key, a spent allowance say so in one line instead).
     */
    fun restoreRememberedSubtitle(opened: MediaItem, plan: SubtitlePlan) {
        if (!hasMessage(opened)) return
        val online = OnlineSubtitles.current?.takeIf { it.picks != null }
        scope.launch {
            try {
                val keys = com.tmplayer.online.SubtitlePicks.keysOf(opened)
                if (online == null) return@launch restoreChatSubtitle(opened, keys, plan)
                var found = online.restorePick(keys, null, allowDownload = false)
                if (found is OnlineSubtitles.Restored.Missing && online.inBuild && com.tmplayer.data.ChatGate.allowed.value == null) {
                    val target = SubtitleTarget(
                        fileName = opened.fileName.ifBlank { opened.title },
                        sizeBytes = opened.sizeBytes,
                        caption = opened.caption.ifBlank { null },
                        languages = OnlineSubtitles.languagesFor(null, settingsSubtitleLanguages()),
                    )
                    found = online.restorePick(keys, target, allowDownload = true)
                }
                when (found) {
                    OnlineSubtitles.Restored.None -> restoreChatSubtitle(opened, keys, plan)
                    OnlineSubtitles.Restored.Off -> engine.selectTrack(TrackType.Subtitle, null)
                    is OnlineSubtitles.Restored.Ready ->
                        if (engine.addSubtitle(found.file.absolutePath)) showFlash(Flash.Kind.Text, L.tracksFileLoaded(found.label))
                    is OnlineSubtitles.Restored.Missing -> found.notice?.let { showFlash(Flash.Kind.Text, com.tmplayer.online.OnlineWords.notice(it)) }
                }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.tmplayer.platform.JobFailures.handle("restoreSubtitle", e)
            }
        }
    }

    /** The subtitle picked from the chat for this video before, when no online pick or Off says otherwise. */
    private suspend fun restoreChatSubtitle(opened: MediaItem, keys: List<String>, plan: SubtitlePlan) {
        val memory = ChatSubtitleMemory.current ?: return
        val restored = memory.restore(keys, opened.fileName.ifBlank { opened.title }, opened.caption) ?: return
        // A fetch can outlast the video: the next one must not get this one's subtitle.
        if (current.item.id != opened.id) return
        if (restored.auto) {
            // The list is read a poll after the file opens.
            val listed = withTimeoutOrNull(TRACKS_WAIT_MS) { engine.tracks.first { it.isNotEmpty() } }.orEmpty()
            val audio = listed.firstOrNull { it.type == TrackType.Audio && it.selected }?.language
            val texts = listed.filter { it.type == TrackType.Subtitle }.map { it.language }
            if (!com.tmplayer.data.DownloadSubtitles.applies(plan, audio, texts, restored.name) || current.item.id != opened.id) return
        }
        if (engine.addSubtitle(restored.file.absolutePath)) showFlash(Flash.Kind.Text, L.tracksFileLoaded(restored.label))
    }

    /** The viewer chose another subtitle or Off: the one remembered from the chat does not come back. */
    fun forgetChatSubtitle(video: MediaItem) {
        ChatSubtitleMemory.current?.forget(com.tmplayer.online.SubtitlePicks.keysOf(video))
    }

    /** Play here: the video comes back to this computer where the TV left it. */
    fun playHere() {
        val casting = engine.cast ?: return
        val at = casting.positionMs.takeIf { casting.state.value.opened || it > 0 }
        engine.switchTo(engine.local, tellReceiver = castState is com.tmplayer.desktop.cast.DesktopCast.State.Connected)
        com.tmplayer.desktop.cast.DesktopCast.forget()
        if (at != null) reopenAt = at
        attempt++
    }

    /**
     * Puts [m] on the Watched list because playback reached the end, or [manual]ly from the menu.
     * On [playerScope], since the end is often followed by Back straight away. A file with no
     * message behind it (the dev harness) has nothing to key the list by and is left out.
     */
    fun recordWatched(m: PlayerMedia, durationMs: Long, manual: Boolean, then: suspend () -> Unit = {}) {
        val store = watched ?: return
        val it = m.item
        if (!hasMessage(it)) return
        // The end of what is here is not the end of a video missing a piece.
        if (!manual && m.incomplete) return
        if (!manual) {
            val here = finishedHere.getOrPut(SettingsStore.progressKey(it.chatId, it.messageId)) { com.tmplayer.data.FinishedHere(System::currentTimeMillis) }
            here.note(engine.state.value.positionMs)
            here.spend()
        }
        val known = it.durationSec.takeIf { d -> d > 0 } ?: (durationMs / 1000).toInt().coerceAtLeast(0)
        val record = WatchedRecord.of(it.copy(durationSec = known), m.chatTitle, System.currentTimeMillis(), manual)
        val versions = if (::copies.isInitialized) copies else emptyList()
        playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) {
            val _ = runCatchingCancellable {
                // The episode as a whole: its other versions show watched too.
                store.markWatched(record, copies = versions)
                then()
            }.logFailure("PlayerScreen", "store.markWatched")
        }
    }

    /**
     * Writes [m]'s position with its tracks and speed. Past 90 % the position is forgotten on
     * every write (see [ResumeRules]), but the video goes on the Watched list only when [leaving]
     * it: a mark is what "Remove after watching" deletes a download on, and the last tenth of a
     * film is still being watched.
     */
    fun saveResume(m: PlayerMedia, s: PlaybackStatus, leaving: Boolean = false, heartbeat: Boolean = false) {
        if (!s.opened) return
        val it = m.item
        val position = s.positionMs
        val duration = s.durationMs
        val watched = ResumeRules.watched(position, duration) && !m.incomplete
        val key = SettingsStore.progressKey(it.chatId, it.messageId)
        // On the way out the credits, the next episode and the message's own length count too.
        val done = leaving && !m.incomplete && run {
            val length = duration.takeIf { d -> d > 0 } ?: (it.durationSec * 1_000L)
            val credits = SkipSegments.creditsStart(skipCtl.segments(length), length)
            val movingOn = movingTo != null && movingTo?.id == next?.id
            ResumeRules.finished(position, length, credits, s.ended, movingOn)
        }
        if (done && watchedHere.add(key)) recordWatched(m, duration, manual = false)
        val here = finishedHere.getOrPut(key) { com.tmplayer.data.FinishedHere(System::currentTimeMillis) }
        if (done) here.note(position)
        val forget = here.holds(position) || watched || key in markedHere
        // The upload's file and size, whichever of Telegram's copies plays (CP80).
        val upload = TelegramQualities.upload(it)
        val description = ResumeRecord.encode(
            fileId = upload.fileId,
            title = it.title,
            chatTitle = m.chatTitle,
            sizeBytes = upload.sizeBytes,
            durationSec = it.durationSec.takeIf { d -> d > 0 } ?: (duration / 1000).toInt(),
            updatedAt = System.currentTimeMillis(),
            state = resumeState(engine.tracks.value, s.speed),
            // So the record can be told from other videos' and matched to this one's copies.
            fileName = it.fileName,
            caption = it.caption,
        )
        // Taken in the order the saves were asked for, so a late tick never undoes a close's save.
        val at = System.currentTimeMillis()
        val session = here.sessionFor(forget)
        // Forgotten once already: a repeat must not date the removal anew over a rewatch elsewhere.
        val repeatOf = if (forget) here.forgetAgain() else null
        playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) {
            val flushed = runCatchingCancellable {
                when {
                    forget -> {
                        settings.clearResumePosition(it.chatId, it.messageId, it, owner = accountOwner, copies = copiesNow(), repeatOf = repeatOf)
                        true
                    }
                    heartbeat && !leaving ->
                        settings.heartbeatResumePosition(it.chatId, it.messageId, position, duration, description, owner = accountOwner, nowMs = at, sessionAt = session)
                    else -> {
                        settings.saveResumePosition(it.chatId, it.messageId, position, duration, description, owner = accountOwner, nowMs = at, sessionAt = session)
                        true
                    }
                }
            }.getOrDefault(false)
            // Out to the other devices once the saves stop (a pause, the player closed): the
            // push waits for them to settle, so the heartbeat never edits the message (ResumeSync).
            if (leaving) com.tmplayer.data.ResumeSync.leavingPlayer(settings)
            else if (flushed) com.tmplayer.data.ResumeSync.pushSoon(settings)
        }
    }

    fun switchTo(next: MediaItem) {
        movingTo = next
        saveResume(current, engine.state.value, leaving = true)
        movingTo = null
        // A new viewing: finished before or not, its place is kept again.
        if (next.id != current.item.id) finishedHere.remove(SettingsStore.progressKey(next.chatId, next.messageId))
        current = current.episode(next)
    }

    /**
     * Plays another copy of the video in place of this one, from the same moment
     * ([VideoCopies.carryOver]), and remembers it for the video and the next episode.
     */
    fun switchCopy(copy: MediaItem) {
        if (copy.id == current.item.id) return
        val s = engine.state.value
        val from = s.durationMs.takeIf { it > 0 } ?: current.item.durationSec * 1000L
        VideoCopies.carryFor(copy, s.positionMs, from, copy.durationSec * 1000L)?.takeIf { it > 0 }?.let {
            BookmarkJump.request(copy.chatId, copy.messageId, it)
        }
        playerScope.launch { val _ = runCatchingCancellable { settings.setCopyPick(copy) }.logFailure("PlayerScreen", "settings.setCopyPick") }
        CopyHandoff.offer(copies)
        switchTo(copy)
    }

    /**
     * Plays Telegram's copy of [height] (0 for the upload) in place of what plays, from the same
     * moment (CP80). The same message, so the place, the Watched mark and the bookmarks stay.
     */
    fun switchQuality(height: Int) {
        val here = current.item
        if (height == here.playingQuality) return
        val source = post ?: here
        val upload = TelegramQualities.upload(here).copy(qualities = source.qualities, storyboard = source.storyboard, startSec = source.startSec)
        val next = if (height == 0) upload else upload.qualities.firstOrNull { it.height == height }?.let { TelegramQualities.withQuality(upload, it) } ?: return
        val at = engine.state.value.positionMs
        if (at > 0) BookmarkJump.request(here.chatId, here.messageId, at)
        // Chosen by the viewer: the player does not pick another by itself for this video.
        QualityWish.request(here.chatId, here.messageId, height)
        message.lighterForLine = false
        showFlash(Flash.Kind.Text, s.playerQualitySwitched(if (height == 0) s.detailUploadQuality else s.detailTelegramQuality(TelegramQualities.label(height))))
        switchTo(next)
    }


    /** [switchTo] for an episode nobody asked for, counted towards "Still watching?". */
    fun autoplay(next: MediaItem) {
        autoplayedInARow++
        switchTo(next)
    }

    /**
     * Any key, click, wheel turn or movement over the player, or a menu pick: somebody is there,
     * and both of "Still watching?"'s counts start again.
     */
    fun noteInput() {
        idleMs = 0L
        autoplayedInARow = 0
    }

    /**
     * "Still watching?": the whole picture, with playback stopped and every download held.
     *
     * The engine is stopped rather than paused, which lets go of the stream: a paused mpv keeps
     * reading ahead, and TDLib keeps fetching for it. Keep watching opens it again where it was.
     */
    fun askStillWatching(why: String, next: MediaItem?, ended: Boolean) {
        // Its buttons have to be reachable, and playback is stopping anyway: an hour without a
        // key or a click, or a sleep timer, is nobody there for the lock to keep out.
        screenLocked = false
        val s = engine.state.value
        if (!ended && s.opened) {
            reopenAt = s.positionMs
            saveResume(current, s)
        }
        menu = null
        nextUpDismissed = true
        engine.stop()
        heldDownloads = downloads?.let { runner ->
            OfflineDownloads.active.value.values.filter { it.busy && it.stage != OfflineDownloads.Stage.Moving }
                .sortedBy { it.order }.map { it.fileId }
                .also { if (it.isNotEmpty()) OfflineDownloads.pauseAll(runner) }
        }.orEmpty()
        phase = Phase.StillWatching(why, next, ended)
    }

    /** The sentence for hours without a press. */
    fun idleWhy(): String =
        if (idleLimitMs == StillWatching.IDLE_LIMIT_MS) s.playerStillIdleTwoHours else s.playerStillIdle

    /** Why the next episode asks first: a run of them, or else hours without a press. */
    fun beforeAutoplayWhy(): String =
        if (autoplayedInARow >= StillWatching.AUTOPLAY_LIMIT) {
            s.playerStillAutoplayLimit(StillWatching.AUTOPLAY_LIMIT)
        } else {
            idleWhy()
        }

    fun keepWatching(asked: Phase.StillWatching) {
        noteInput()
        downloads?.let { runner -> heldDownloads.forEach { OfflineDownloads.resume(runner, it) } }
        heldDownloads = emptyList()
        when {
            asked.next != null -> switchTo(asked.next)
            asked.ended -> phase = Phase.Finished
            else -> {
                nextUpDismissed = false
                attempt++
            }
        }
        refocus()
    }

    /** What the menu says about a running sleep timer, or null when there is none. */
    fun sleepTimerDetail(): String? = when {
        sleepAtTheEnd -> SleepTimer.label(SleepTimer.END_OF_VIDEO)
        sleepAt > 0 -> SleepTimer.remaining(sleepAt - System.currentTimeMillis())
        else -> null
    }

    /** Minutes from now, [SleepTimer.END_OF_VIDEO], or null to turn the timer off. */
    fun setSleepTimer(minutes: Int?) {
        sleepAtTheEnd = minutes == SleepTimer.END_OF_VIDEO
        sleepAt = if (minutes != null && minutes != SleepTimer.END_OF_VIDEO) {
            System.currentTimeMillis() + minutes * 60_000L
        } else {
            0L
        }
        showFlash(
            Flash.Kind.Text,
            when (minutes) {
                null -> L.playerSleepOff
                SleepTimer.END_OF_VIDEO -> L.playerSleepEndOfVideo
                else -> L.playerSleepIn(SleepTimer.label(minutes))
            },
        )
    }

    /** The menu's Rotate picture (#34): a quarter turn more, said over the picture; this file only. */
    fun rotatePicture() {
        val next = com.tmplayer.player.PictureRotation.next(status.pictureRotation)
        engine.setPictureRotation(next)
        // Said only when the picture did turn: an engine that cannot, or refused, leaves the state.
        if (engine.state.value.pictureRotation != next) return
        showFlash(
            Flash.Kind.Text,
            if (next == 0) L.playerRotatePictureOff else L.playerRotatePictureNow(L.messages.formatter.number(next)),
        )
    }

    /** The menu's Volume boost: switched on the sound already playing, and kept for every video. */
    fun toggleVolumeBoost() {
        val on = !activeEngine.state.value.volumeBoost
        val before = heardNow()
        engine.setVolumeBoost(on)
        showFlash(Flash.Kind.Text, if (on) L.playerVolumeBoostOn else L.playerVolumeBoostOff)
        // Turning the boost on lifts a loud volume over 100 per cent: the same warning as a slider dragged past it.
        noteVolumeLevel(before, heardNow(boost = on))
        playerScope.launch { val _ = runCatchingCancellable { settings.setVolumeBoost(on) }.logFailure("PlayerScreen", "settings.setVolumeBoost") }
    }

    /**
     * The menu's 3D video page: the layout, the glasses and the eyes, each applied as it is
     * picked with the page left open. A colour picked while 3D is off only waits as the choice.
     */
    fun setStereo(next: Stereo3d) {
        val before = status.stereo
        // 3D draws for the whole picture: the zoom goes before it comes on.
        if (next.on) resetZoom(say = false)
        engine.setStereo3d(next)
        when {
            next.on && (!before.on || next.view != before.view) -> showFlash(Flash.Kind.Text, L.playerStereoOnNow(stereoGlassesLabel(next.view)))
            !next.on && before.on -> showFlash(Flash.Kind.Text, L.playerStereoOffNow)
        }
    }

    /** The menu's Night mode: switched on the sound already playing, and kept for every video. */
    fun toggleNightMode() {
        val on = !status.nightMode
        engine.setNightMode(on)
        showFlash(Flash.Kind.Text, if (on) L.playerQuietLoudScenesOn else L.playerQuietLoudScenesOff)
        playerScope.launch { val _ = runCatchingCancellable { settings.setNightMode(on) }.logFailure("PlayerScreen", "settings.setNightMode") }
    }

    /** The pill, or G: past the segment, which is then left alone for the rest of this playback. */
    fun skipSegment() {
        val segment = activeSkip ?: return
        skipped = skipped + segment.startMs
        skipOffer = null
        jumpTo(segment.target(status.durationMs))
    }

    /** Cancel on the countdown: this stretch stays a plain button. */
    fun cancelAutoSkip() {
        skipOffer?.segment?.let { skipCtl.cancel(it) }
    }

    /** "Mark this as the intro", O: the first press is the start, the second the end and saves. */
    fun markIntro() {
        if (!skipCtl.canMark) return
        skipCtl.markTap(liveStatus.value.positionMs, status.durationMs)
        introMarking = skipCtl.introMarking
    }

    fun poke() {
        if (screenLocked) {
            unlockWanted = System.nanoTime()
            return
        }
        controlsUp = true
        // The viewer is back at the controls: the usual time again, not the resume's quick one.
        quickHide = false
        activity = System.nanoTime()
    }

    // ---- actions -----------------------------------------------------------------------------

    fun rememberTracks(type: TrackType, chosen: MediaTrack?) {
        val updated = when (type) {
            TrackType.Audio -> trackChoice.copy(audioLanguage = chosen?.language ?: trackChoice.audioLanguage)
            TrackType.Subtitle -> trackChoice.copy(
                textLanguage = chosen?.language ?: trackChoice.textLanguage,
                subtitlesOn = chosen != null,
            )
            TrackType.Video -> trackChoice
        }
        if (updated == trackChoice) return
        trackChoice = updated
        playerScope.launch { val _ = runCatchingCancellable { settings.setTrackChoice(seriesKey, updated) }.logFailure("PlayerScreen", "settings.setTrackChoice") }
    }

    fun selectTrack(type: TrackType, track: MediaTrack?) {
        engine.selectTrack(type, track?.id)
        rememberTracks(type, track)
        // HX25: Off is remembered for the video; a track chosen again ends an Off.
        if (type == TrackType.Subtitle) forgetChatSubtitle(current.item)
        if (type == TrackType.Subtitle) OnlineSubtitles.current?.let { online ->
            val keys = com.tmplayer.online.SubtitlePicks.keysOf(current.item)
            if (track == null) online.rememberOff(keys) else online.forgetPick(keys)
        }
        val audio = type == TrackType.Audio
        showFlash(
            Flash.Kind.Text,
            when {
                track == null -> if (audio) L.playerAudioOff else L.playerSubtitlesOff
                audio -> L.playerAudioTrack(track.label)
                else -> L.playerSubtitlesTrack(track.label)
            },
        )
    }

    fun cycleTrack(type: TrackType, forward: Boolean) {
        if (tracks.none { it.type == type }) {
            showFlash(Flash.Kind.Text, if (type == TrackType.Audio) L.playerNoOtherAudio else L.playerNoSubtitles)
            return
        }
        selectTrack(type, tracks.cycle(type, forward))
    }

    fun setSpeed(value: Float) {
        engine.setSpeed(value)
        showFlash(Flash.Kind.Text, SeekMath.speedLabel(value))
        // For the series, the course, the chat or the topic, not only this file: 1x forgets it.
        val scopes = speedScopes
        playerScope.launch { val _ = runCatchingCancellable { settings.rememberSpeed(scopes, value) }.logFailure("PlayerScreen", "settings.rememberSpeed") }
    }

    fun setScale(scale: VideoScale) {
        // A shape is a fresh start for the zoom, and its own name is the answer on screen.
        resetZoom(say = false)
        engine.setScale(scale)
        showFlash(Flash.Kind.Text, scale.label)
        // Held for every episode of this series folder, in memory only (HX102).
        SeriesShape.process.picked(seriesKey, scale)
    }

    private var lastVolumeStepAt = 0L

    /** A volume key or wheel notch: the volume, or on past 100 the Volume boost ([SeekMath.volumeMove]). */
    fun volumeBy(delta: Int) {
        val now = System.nanoTime() / 1_000_000L
        val quiet = now - lastVolumeStepAt
        lastVolumeStepAt = now
        val move = SeekMath.volumeMove(status.volume, delta, status.volumeBoost, quiet)
        val to = move.boostTo
        if (to != null) toggleVolumeBoost() else setVolume(move.volume)
    }

    fun setVolume(value: Int) {
        val before = heardNow()
        engine.setVolume(value)
        prefs.update { it.copy(volume = value, muted = if (value > 0) false else it.muted) }
        // The figure is what is heard: with the boost on, 100 on the slider is 150, and at once, not with the status.
        val heard = heardNow(volume = value, muted = if (value > 0) false else null)
        showHeardVolume(heard)
        noteVolumeLevel(before, heard)
    }

    fun toggleMute() {
        val muted = !activeEngine.state.value.muted
        engine.setMuted(muted)
        prefs.update { it.copy(muted = muted) }
        if (muted) showFlash(Flash.Kind.Volume, L.playerMuted, above = false) else showHeardVolume(heardNow(muted = false))
    }

    /**
     * Writes this file's offsets as they now stand. Started undispatched, so the writes reach the
     * settings in the order the keys were pressed, and a quick run of Z presses cannot land an
     * older figure last.
     */
    fun saveDelays() {
        if (!hasMessage(item)) return
        val chat = item.chatId
        val message = item.messageId
        val delays = fileDelays
        playerScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val _ = runCatchingCancellable { settings.setSyncDelays(chat, message, delays) }.logFailure("PlayerScreen", "settings.setSyncDelays")
        }
    }

    /**
     * From the subtitle menu: shown on the picture at once, and kept as the setting for every video,
     * or for this video alone while "This video only" is on (WP-29).
     */
    fun setSubtitleStyle(style: SubtitleStyle) {
        engine.setSubtitleStyle(style)
        val own = styleThisVideo && hasMessage(item)
        val (chat, message) = item.chatId to item.messageId
        playerScope.launch {
            val _ = runCatchingCancellable { if (own) settings.setVideoSubtitleStyle(chat, message, style) else settings.setSubtitleStyle(style) }.logFailure("PlayerScreen", if (own) "settings.setVideoSubtitleStyle" else "settings.setSubtitleStyle")
        }
    }

    /** "This video only" on: the look in force becomes this video's; off: it is forgotten and the shared look returns. */
    fun setSubtitleThisVideo(on: Boolean) {
        if (!hasMessage(item) || on == styleThisVideo) return
        styleThisVideo = on
        val (chat, message) = item.chatId to item.messageId
        val own = engine.state.value.subtitleStyle
        playerScope.launch {
            if (on) {
                val _ = runCatchingCancellable { settings.setVideoSubtitleStyle(chat, message, own) }.logFailure("PlayerScreen", "settings.setVideoSubtitleStyle")
            } else {
                val _ = runCatchingCancellable { settings.setVideoSubtitleStyle(chat, message, null) }.logFailure("PlayerScreen", "settings.setVideoSubtitleStyle")
                val shared = runCatchingCancellable { settings.subtitleStyleNow() }.getOrNull() ?: return@launch
                if (!styleThisVideo) engine.setSubtitleStyle(shared)
            }
        }
    }

    /** One step later ([direction] 1) or earlier (-1); 0 puts the subtitles back in step. */
    /**
     * Subtitles a size bigger or smaller from the keyboard: the one subtitle look every video
     * shares, so it is written to the setting, which the video playing takes up at once.
     */
    fun stepSubtitleSize(direction: Int) {
        val sizes = com.tmplayer.player.SubtitleSize.entries
        val now = engine.state.value.subtitleStyle
        val next = sizes[(now.size.ordinal + direction).coerceIn(0, sizes.size - 1)]
        showFlash(Flash.Kind.Text, L.commonWithDetail(L.settingsSubtitleSize, next.label))
        if (next == now.size) return
        val style = now.copy(size = next, sizePercent = 0)
        setSubtitleStyle(style)
    }

    fun stepSubtitleDelay(direction: Int) {
        val ms = if (direction == 0) 0L else SyncDelays.step(engine.state.value.subtitleDelayMs, direction)
        engine.setSubtitleDelay(ms)
        fileDelays = fileDelays.copy(subtitleMs = ms)
        showFlash(Flash.Kind.Text, L.playerSubtitleDelay(SyncDelays.label(ms)))
        saveDelays()
    }

    fun stepAudioDelay(direction: Int) {
        val ms = if (direction == 0) 0L else SyncDelays.step(engine.state.value.audioDelayMs, direction)
        engine.setAudioDelay(ms)
        fileDelays = fileDelays.withAudio(ms)
        showFlash(Flash.Kind.Text, L.playerAudioDelay(SyncDelays.label(ms)))
        saveDelays()
    }

    /** "Use for every video on this device" under the sound delay. The sound playing does not move. */
    fun setSoundEverywhere(on: Boolean) {
        if (on) {
            deviceAudioMs = engine.state.value.audioDelayMs
        } else {
            fileDelays = fileDelays.keepingAudio(deviceAudioMs)
            deviceAudioMs = 0
            saveDelays()
        }
        val delay = deviceAudioMs
        playerScope.launch { val _ = runCatchingCancellable { settings.setDeviceAudioDelay(delay) }.logFailure("PlayerScreen", "settings.setDeviceAudioDelay") }
    }

    fun seekFlash(delta: Long) {
        val now = System.currentTimeMillis()
        val (run, at) = seekRun
        val same = now - at < SEEK_RUN_MS && run != 0L && (run > 0) == (delta > 0)
        val total = if (same) run + delta else delta
        seekRun = total to now
        val seconds = kotlin.math.abs(total) / 1000
        val text = if (seconds >= 60 && seconds % 60 == 0L) L.formatMinutesShort(seconds / 60) else L.formatSecondsShort(seconds)
        showFlash(if (delta < 0) Flash.Kind.SeekBack else Flash.Kind.SeekForward, text)
    }

    fun togglePlay() {
        if (phase != Phase.Playing) return
        engine.togglePlay()
    }

    /** The menu's "Mark as watched" and "Mark as unwatched", for the video playing. */
    fun toggleWatched() {
        val store = watched ?: return
        if (!hasMessage(item)) return
        val key = SettingsStore.progressKey(item.chatId, item.messageId)
        if (key in watchedKeys) {
            markedHere.remove(key)
            finishedHere.remove(key)
            val chat = item.chatId
            val message = item.messageId
            val versions = if (::copies.isInitialized) copies else emptyList()
            playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) { val _ = runCatchingCancellable { store.markUnwatched(chat, message, copies = versions) }.logFailure("PlayerScreen", "store.markUnwatched") }
            showFlash(Flash.Kind.Text, L.playerMarkedUnwatched)
        } else {
            markedHere.add(key)
            // Noted by this mark, so the ticks after it are repeats.
            finishedHere.getOrPut(key) { com.tmplayer.data.FinishedHere(System::currentTimeMillis) }.forgetAgain()
            val chat = item.chatId
            val message = item.messageId
            recordWatched(current, status.durationMs, manual = true) { settings.clearResumePosition(chat, message, owner = accountOwner, copies = copiesNow()) }
            showFlash(Flash.Kind.Text, L.playerMarkedWatched)
        }
    }

    /** The episode list's mark, for any episode: the one playing goes through [toggleWatched]. */
    fun toggleWatchedOf(target: MediaItem) {
        if (target.id == item.id) {
            toggleWatched()
            return
        }
        val store = watched ?: return
        if (!hasMessage(target)) return
        val key = SettingsStore.progressKey(target.chatId, target.messageId)
        val chatTitle = current.chatTitle
        val versions = CopyHandoff.copiesOf(target)
        playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) {
            val _ = runCatchingCancellable {
                if (key in watchedKeys) {
                    store.markUnwatched(target.chatId, target.messageId, copies = versions)
                } else {
                    store.markWatched(WatchedRecord.of(target, chatTitle, System.currentTimeMillis(), manual = true), copies = versions)
                    settings.clearResumePosition(target.chatId, target.messageId, owner = accountOwner, copies = versions)
                }
            }.logFailure("PlayerScreen", "store.markUnwatched")
        }
    }

    fun startOver() {
        jumpTo(0)
        engine.play()
        resumedFrom = null
        // A short watch from here leaves a saved place alone, so starting over forgets it.
        playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) { val _ = runCatchingCancellable { settings.clearResumePosition(current.item.chatId, current.item.messageId, owner = accountOwner) }.logFailure("PlayerScreen", "settings.clearResumePosition") }
        finishedHere[SettingsStore.progressKey(current.item.chatId, current.item.messageId)]?.spend()
        showFlash(Flash.Kind.Text, L.playerFromStart)
    }

    /**
     * The frame on screen to Pictures/TMPlayer. Refused for a chat that restricts saving, as
     * Telegram's own apps refuse a screenshot there; written off the UI thread, since a 4K PNG
     * takes a moment.
     */
    fun takeScreenshot(withSubtitles: Boolean) {
        if (!current.savable.value) {
            showFlash(Flash.Kind.Text, com.tmplayer.data.ContentProtection.NOT_SAVABLE)
            return
        }
        val at = liveStatus.value.positionMs
        // The name the title bar shows ("Night Train S01E02"), not the release name with its dots.
        val parsed = MediaName.parse(item.nameForParsing, item.caption)
        val name = listOfNotNull(parsed.title.ifBlank { null }, parsed.episodeCode).joinToString(" ").ifBlank { item.title }
        scope.launch {
            val file = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val dir = screenshotDir().apply { mkdirs() }
                    ScreenshotFiles.fileFor(dir, name, at).takeIf { engine.screenshot(it, withSubtitles) }
                }.getOrNull()
            }
            showFlash(Flash.Kind.Text, if (file != null) L.playerScreenshotSaved(file.name) else L.playerScreenshotFailed)
        }
    }

    /** Repeat this video on or off; turning it on clears the A-B repeat, which it excludes. */
    fun toggleRepeatVideo() {
        val on = !repeatVideo
        com.tmplayer.data.RepeatVideo.set(on, current.item)
        repeatVideo = on
        if (on && abLoop != null) {
            abLoop = null
            engine.setAbLoop(null)
        }
        if (on) nextUpShown = false
        showFlash(Flash.Kind.Text, if (on) L.playerRepeatVideoOn else L.playerRepeatOff)
    }

    /** R: the loop's start, then its end (and the loop runs), then off. */
    fun pressAbRepeat() {
        // The two repeats exclude each other: marking a stretch turns Repeat this video off.
        if (repeatVideo) {
            com.tmplayer.data.RepeatVideo.set(false)
            repeatVideo = false
        }
        val at = liveStatus.value.positionMs
        val before = abLoop
        val after = AbLoop.press(before, at)
        abLoop = after
        when {
            after == null -> {
                engine.setAbLoop(null)
                showFlash(Flash.Kind.Text, L.playerRepeatOff)
            }
            after == before -> showFlash(Flash.Kind.Text, L.playerLoopTooShort)
            after.complete -> {
                engine.setAbLoop(after)
                showFlash(Flash.Kind.Text, L.playerRepeating(SeekMath.clock(after.startMs), SeekMath.clock(after.endMs ?: 0)))
            }
            else -> showFlash(Flash.Kind.Text, L.playerLoopFrom(SeekMath.clock(after.startMs)))
        }
    }

    /** Ctrl+Left and Ctrl+Right: the next chapter, or the start of this one, as [Chapters] has it. */
    fun stepChapter(forward: Boolean) {
        // Sorted, and only the marks inside the video: mpv gives its own order, and a mark past the end would end it.
        val chapters = Chapters.inside(status.chapters, status.durationMs)
        if (status.chapters.isEmpty()) {
            // The minute those keys seeked before they meant chapters, for a file that has none.
            val delta = if (forward) PlayerKeys.SEEK_LONG_MS else -PlayerKeys.SEEK_LONG_MS
            jumpBy(delta)
            seekFlash(delta)
            return
        }
        val at = liveStatus.value.positionMs
        val target = if (forward) Chapters.next(chapters, at) else Chapters.previous(chapters, at)
        if (target == null) {
            showFlash(Flash.Kind.Text, if (forward) L.playerLastChapter else L.playerBeforeFirstChapter)
            return
        }
        jumpTo(chapters[target].startMs)
        showFlash(Flash.Kind.Text, Chapters.label(chapters, target))
    }

    /** B and the menu's Add bookmark: the moment playing, with a note asked for in a dialog. */
    fun addBookmark() {
        if (!marksOn) return
        notePrompt = NotePrompt(item.chatId, item.messageId, positionMs = liveStatus.value.positionMs)
    }

    fun saveNote(prompt: NotePrompt, note: String) {
        val store = bookmarks ?: return
        val editing = prompt.editing
        val chat = editing?.chatId ?: prompt.chatId
        val message = editing?.messageId ?: prompt.messageId
        playerScope.launch(com.tmplayer.data.AccountOwner(accountOwner)) {
            val _ = runCatchingCancellable {
                if (editing != null) store.rename(chat, message, editing.id, note)
                else store.add(chat, message, prompt.positionMs, note)
            }.logFailure("PlayerScreen", "store.add")
        }
        if (editing == null) showFlash(Flash.Kind.Text, L.playerBookmarkSaved(SeekMath.clock(prompt.positionMs)))
    }

    fun deleteBookmark(mark: Bookmark) {
        val store = bookmarks ?: return
        val scope = playerScope + com.tmplayer.data.AccountOwner(accountOwner)
        val _ = deleteBookmarkWithUndo(scope, store, mark, undoToast, L.playerBookmarkDeleted, s.searchUndo)
    }

    fun dispatch(action: PlayerAction) {
        when (action) {
            PlayerAction.TogglePlay -> togglePlay()
            PlayerAction.Play -> engine.play()
            PlayerAction.Pause -> engine.pause()
            is PlayerAction.SeekBy -> {
                jumpBy(action.deltaMs)
                seekFlash(action.deltaMs)
            }
            is PlayerAction.JumpToTenth -> SeekMath.tenth(status.durationMs, action.tenth)?.let {
                jumpTo(it)
                showFlash(Flash.Kind.Text, L.messages.formatter.percent(action.tenth / 10.0))
            }
            PlayerAction.JumpToEnd -> if (status.durationMs > 0) jumpTo(status.durationMs)
            is PlayerAction.FrameStep -> if (!status.playing) engine.frameStep(action.forward)
            is PlayerAction.VolumeBy -> volumeBy(action.delta)
            PlayerAction.ToggleMute -> toggleMute()
            PlayerAction.ToggleFullscreen -> onToggleFullscreen()
            PlayerAction.ExitFullscreen -> if (fullscreen) onToggleFullscreen()
            PlayerAction.SubtitleNext -> cycleTrack(TrackType.Subtitle, true)
            PlayerAction.SubtitlePrevious -> cycleTrack(TrackType.Subtitle, false)
            PlayerAction.SubtitleToggle -> {
                val subs = tracks.filter { it.type == TrackType.Subtitle }
                if (subs.isEmpty()) {
                    showFlash(Flash.Kind.Text, L.playerNoSubtitles)
                } else if (subs.any { it.selected }) {
                    selectTrack(TrackType.Subtitle, null)
                } else {
                    selectTrack(TrackType.Subtitle, subs.firstOrNull { it.language == trackChoice.textLanguage } ?: subs.first())
                }
            }
            PlayerAction.AudioNext -> cycleTrack(TrackType.Audio, true)
            PlayerAction.AudioPrevious -> cycleTrack(TrackType.Audio, false)
            is PlayerAction.SubtitleDelay -> stepSubtitleDelay(action.direction)
            is PlayerAction.SubtitleSize -> stepSubtitleSize(action.direction)
            is PlayerAction.AudioDelay -> stepAudioDelay(action.direction)
            PlayerAction.SpeedUp -> setSpeed(SeekMath.fineSpeed(status.speed, up = true))
            PlayerAction.SpeedDown -> setSpeed(SeekMath.fineSpeed(status.speed, up = false))
            PlayerAction.SpeedReset -> setSpeed(1f)
            PlayerAction.NextEpisode -> episodes.next?.let(::switchTo) ?: if (episodes.unread) Unit else showFlash(Flash.Kind.Text, L.playerNoNextEpisode)
            PlayerAction.SkipSegment -> skipSegment()
            PlayerAction.MarkIntro -> markIntro()
            PlayerAction.PreviousEpisode -> episodes.previous?.let(::switchTo)
                ?: if (episodes.unread) Unit else showFlash(Flash.Kind.Text, L.playerNoPreviousEpisode)
            PlayerAction.AlwaysOnTop -> onToggleAlwaysOnTop?.invoke()
                ?: showFlash(Flash.Kind.Text, L.playerNoAlwaysOnTop)
            PlayerAction.MiniPlayer -> onMiniPlayer?.invoke()
                ?: showFlash(Flash.Kind.Text, L.playerNoMiniPlayer)
            PlayerAction.Stats -> showDetails = !showDetails
            PlayerAction.Back -> onBack()
            PlayerAction.Quit -> onQuit?.invoke()
            PlayerAction.ShortcutSheet -> showShortcuts = !showShortcuts
            is PlayerAction.Screenshot -> takeScreenshot(action.withSubtitles)
            PlayerAction.AbRepeat -> pressAbRepeat()
            PlayerAction.CycleShape -> setScale(status.scale.next())
            is PlayerAction.ZoomStep -> zoomStep(action.direction.toFloat())
            PlayerAction.ZoomReset -> if (zoomAllowed()) resetZoom(say = true)
            is PlayerAction.ChapterStep -> stepChapter(action.forward)
            PlayerAction.AddBookmark -> addBookmark()
            PlayerAction.UndoSeek -> undoSeek()
            PlayerAction.GoToTime -> if (status.opened) {
                menu = null
                timePrompt = true
            }
            PlayerAction.Stay -> Unit
        }
    }

    fun loadSubtitle(path: String) {
        if (phase != Phase.Playing) return
        val name = java.io.File(path).name
        OnlineSubtitles.current?.forgetPick(com.tmplayer.online.SubtitlePicks.keysOf(current.item))
        forgetChatSubtitle(current.item)
        if (engine.addSubtitle(path)) showFlash(Flash.Kind.Text, L.playerSubtitlesTrack(name)) else showFlash(Flash.Kind.Text, L.playerSubtitleLoadFailed(name))
    }

    fun copyLink() {
        scope.launch {
            val link = current.messageLink()
            if (link == null) {
                showFlash(Flash.Kind.Text, L.commonNoLinks)
            } else {
                val _ = runCatching {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(link), null)
                }
                showFlash(Flash.Kind.Text, L.commonLinkCopied)
            }
        }
    }
    /** The window asks which player and takes over ([com.tmplayer.desktop.external.ExternalPlayback]). */
    fun openElsewhere() {
        if (!current.savable.value) {
            showFlash(Flash.Kind.Text, com.tmplayer.data.ContentProtection.NOT_SAVABLE)
            return
        }
        onOpenElsewhere?.invoke(current.item, engine.state.value.positionMs)
    }

    // ---- lock the screen ---------------------------------------------------------------------

    fun lockScreen() {
        // Nothing left open that holds the keyboard or a button: a menu, a sheet, a note.
        menu = null
        showEpisodes = false
        showShortcuts = false
        showDetails = false
        showOnline = false
        notePrompt = null
        speedBeforeHold?.let { engine.setSpeed(it) }
        speedBeforeHold = null
        holdRail = null
        holdStep = null
        controlsUp = false
        screenLocked = true
        unlockWanted = System.nanoTime()
        refocus()
    }

    fun unlockScreen() {
        unlockHold?.cancel()
        unlockHold = null
        screenLocked = false
        poke()
        refocus()
    }

    /** Next or Previous from the media controls, under the same rules as the key ([playerKey]). */
    fun skipEpisode(action: PlayerAction) {
        if (screenLocked || phase != Phase.Playing) return
        noteInput()
        dispatch(action)
    }

    /** A key while locked: Enter held for [PlayerLock.HOLD_MS] unlocks, any other press shows how. */
    fun lockedKey(event: androidx.compose.ui.input.key.KeyEvent) {
        val unlockKey = PlayerLock.isUnlockKey(event.key)
        when {
            unlockKey && event.type == KeyEventType.KeyDown -> if (unlockHold == null) {
                unlockHold = scope.launch {
                    delay(PlayerLock.HOLD_MS)
                    unlockHold = null
                    unlockScreen()
                }
            }
            unlockKey && event.type == KeyEventType.KeyUp -> {
                unlockHold?.cancel()
                unlockHold = null
            }
        }
        if (event.type == KeyEventType.KeyDown || unlockKey) {
            noteInput()
            unlockWanted = System.nanoTime()
        }
    }

    /**
     * The player's keys, whichever way they come: through the picture's own focus, or from the
     * window when Compose's focus is somewhere else (see [PlayerKeyRoute]).
     */
    fun playerKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        // Locked: every key is the lock's, the downs and the ups, so not even the
        // window's Esc and Backspace hear one. Enter held unlocks; any key shows how.
        if (screenLocked) {
            lockedKey(event)
            return true
        }
        if (event.type != KeyEventType.KeyDown) return false
        noteInput()
        // The episode list has the keyboard while it is up: Esc closes it, and every
        // other key (the arrows, Enter) is its own, not a seek or a fullscreen. The
        // other back keys close it too, or the window would take Backspace as a way
        // out of the whole player.
        if (showEpisodes) {
            if (com.tmplayer.ui.nav.isBackKey(event)) {
                showEpisodes = false
                refocus()
                return true
            }
            return false
        }
        // The side panel has the keyboard while it is up: Esc closes it, Backspace goes back a
        // page, and the rest (the arrows, Enter, Space) are its lines', never a seek or W.
        menu?.takeIf { it.panel }?.let { open ->
            if (!com.tmplayer.ui.nav.isBackKey(event)) return false
            val parent = open.parentPage()
            if (event.key == androidx.compose.ui.input.key.Key.Backspace && parent != null) {
                menu = open.copy(page = parent)
            } else {
                menu = null
                refocus()
            }
            return true
        }
        // Sheets peel off before Esc means anything else.
        if (event.key == androidx.compose.ui.input.key.Key.Escape && (showShortcuts || showDetails || showOnline)) {
            showShortcuts = false
            showDetails = false
            showOnline = false
            refocus()
            return true
        }
        // The keyboard's context menu key is its right click.
        if (event.key == androidx.compose.ui.input.key.Key.Menu && phase == Phase.Playing) {
            menu = MenuAt(MenuPage.Main, MenuAt.Anchor.Cursor)
            return true
        }
        val tv = com.tmplayer.desktop.ui.BigScreen.on
        val remote = com.tmplayer.desktop.ui.remoteKeyOf(event)
        val plain = !event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        // Tab starts the control walk (the default traversal does the moving).
        if (event.key == Key.Tab) navByKeyboard = true
        // Focus is on a control Tab walked to: Space and Enter press it and the arrows go on from
        // it (the time bar steps itself), where they were the player's play and seek (WP-47). The
        // big-screen mode has its own walk below.
        if (!tv && navByKeyboard && !keysOnPlayer && PlayerKeys.focusedControlOwns(event.key, plain)) return false
        if (tv && !keysOnPlayer && menu == null && !showShortcuts && !showDetails && !showOnline) {
            // A remote on the controls: the arrows walk them, OK presses the one it is
            // on, and Back leaves them for the picture, the controls staying up meanwhile.
            poke()
            val direction = PlayerRemote.direction(event.key)
            when {
                com.tmplayer.ui.nav.isBackKey(event) || remote == com.tmplayer.desktop.ui.RemoteKey.Back -> {
                    refocus()
                    return true
                }
                plain && direction != null -> {
                    focusManager.moveFocus(direction)
                    return true
                }
                plain && event.key in PlayerRemote.OK -> return false
            }
        } else if (tv && plain && phase == Phase.Playing && (event.key == Key.DirectionUp || event.key == Key.DirectionDown)) {
            // Up and Down on the picture bring the controls up and the remote into them;
            // the sound is the television's own volume keys.
            poke()
            scope.launch {
                androidx.compose.runtime.withFrameNanos { }
                focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)
            }
            return true
        }
        // A remote's key the JDK has no name for (Back, the media keys), from its raw code.
        PlayerRemote.actionFor(remote)?.let { action ->
            if (phase != Phase.Playing && action !in OUTSIDE_PLAYBACK) return false
            val playKey = action == PlayerAction.TogglePlay || action == PlayerAction.Play || action == PlayerAction.Pause
            if (playKey && !MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard)) return true
            // A remote's own Next and Previous are media keys too.
            val skip = echoPressOf(action)
            if (skip != null && !MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard, skip)) return true
            dispatchNow(action)
            return true
        }
        val press = KeyPress(
            key = event.key,
            shift = event.isShiftPressed,
            ctrl = event.isCtrlPressed,
            alt = event.isAltPressed,
            meta = event.isMetaPressed,
        )
        val context = KeyContext(fullscreen = fullscreen, speedIsNormal = status.speed == 1f, mac = mac, tv = tv, escLeaves = desktop.escLeavesVideo)
        val action = PlayerKeys.actionFor(press, context) ?: return false
        // Over the loading and error sheets only the way out works.
        if (phase != Phase.Playing && action !in OUTSIDE_PLAYBACK) return false
        // The same key may already have reached the player through the media session.
        val playKey = event.key == Key.MediaPlayPause || event.key == Key.MediaPlay || event.key == Key.MediaPause
        if (playKey && !MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard)) return true
        // Page Down and N are never the media session's, so they are never an echo of it.
        val mediaSkip = event.key == Key.MediaNext || event.key == Key.MediaPrevious
        val skip = if (mediaSkip) echoPressOf(action) else null
        if (skip != null && !MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard, skip)) return true
        dispatchNow(action)
        return true
    }

    // Going in or out of fullscreen remaps the window, and some window systems hand it back
    // without focus inside it: take the keyboard again once the change has settled.
    // Not while a sheet or a menu is up: those hold the keyboard themselves, some for typing.
    fun keysBack() {
        if (!showEpisodes && !showShortcuts && !showDetails && !showOnline && notePrompt == null && !timePrompt && listPicking == null && menu == null) refocus()
    }

    /** A line picked in the menu or the side panel (the overlay's onMenuAction). */
    fun menuAction(action: MenuAction) {
        noteInput()
        when (action) {
            is MenuAction.Do -> dispatch(action.action)
            is MenuAction.Track -> selectTrack(action.type, action.track)
            is MenuAction.Speed -> setSpeed(action.speed)
            is MenuAction.Shape -> setScale(action.scale)
            MenuAction.RotatePicture -> rotatePicture()
            MenuAction.ToggleDownmix -> {
                val on = !status.downmix
                engine.setDownmix(on)
                prefs.update { it.copy(downmix = on) }
                showFlash(Flash.Kind.Text, if (on) s.playerDownmixOn else s.playerDownmixOff)
            }
            MenuAction.ToggleSoftwareDecoding -> {
                // This video only: mpv's hwdec in place, the pick remembered for it on this computer;
                // the device's default stays Settings'.
                val on = !status.softwareDecoding
                engine.setSoftwareDecoding(on)
                // Kept and said only when the engine took it (PB2-20).
                if (engine.state.value.softwareDecoding == on) {
                    val video = item
                    if (hasMessage(video)) {
                        val pick = DesktopEngine.pickFor(on, prefs.now.softwareDecoding)
                        playerScope.launch { val _ = runCatchingCancellable { settings.setVideoEnginePick(video.chatId, video.messageId, pick) }.logFailure("PlayerScreen", "settings.setVideoEnginePick") }
                    }
                    showFlash(Flash.Kind.Text, if (on) s.playerDecoderSoftwareNow else s.playerDecoderHardwareNow)
                } else {
                    showFlash(Flash.Kind.Text, s.playerDecoderSwitchFailed)
                }
            }
            MenuAction.ReportStutter -> {
                val facts = engine.stutterFacts(com.tmplayer.desktop.BuildInfo.VERSION)
                showFlash(Flash.Kind.Text, s.playerStutterMarkedDesktop)
                if (facts != null) {
                    playerScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val _ = runCatching {
                            com.tmplayer.platform.Logger.i("Player", DesktopStutter.line(facts))
                            com.tmplayer.desktop.DesktopCrashReports.reportStutter(facts)
                        }
                    }
                }
            }
            MenuAction.ToggleVolumeBoost -> toggleVolumeBoost()
            MenuAction.ToggleNightMode -> toggleNightMode()
            MenuAction.ToggleRepeatVideo -> toggleRepeatVideo()
            is MenuAction.Stereo -> setStereo(action.stereo)
            is MenuAction.Sleep -> setSleepTimer(action.minutes)
            is MenuAction.Chapter -> {
                jumpTo(action.startMs)
                // Named from the sorted marks: mpv's own order could name another chapter (PB-08).
                val marks = Chapters.inside(status.chapters, status.durationMs)
                val index = Chapters.at(marks, action.startMs)
                if (index >= 0) showFlash(Flash.Kind.Text, Chapters.label(marks, index))
            }
            is MenuAction.SubtitleDelay -> stepSubtitleDelay(action.direction)
            is MenuAction.AudioDelay -> stepAudioDelay(action.direction)
            is MenuAction.SubtitleLook -> setSubtitleStyle(action.style)
            is MenuAction.SubtitleThisVideo -> setSubtitleThisVideo(action.on)
            is MenuAction.SoundEverywhere -> setSoundEverywhere(action.on)
            MenuAction.StartOver -> startOver()
            MenuAction.RemoveIntroMark -> {
                skipCtl.removeMark(status.durationMs)
                introMarking = false
            }
            MenuAction.LockScreen -> lockScreen()
            MenuAction.ToggleIgnoreClicks -> {
                ignoreClicks = !ignoreClicks
                showFlash(Flash.Kind.Text, if (ignoreClicks) s.playerClicksIgnored else s.playerClicksWork)
            }
            MenuAction.CopyLink -> copyLink()
            is MenuAction.SwitchCopy -> switchCopy(action.copy)
            is MenuAction.SwitchQuality -> switchQuality(action.height)
            MenuAction.Download -> showFlash(Flash.Kind.Text, current.download())
            MenuAction.OpenElsewhere -> openElsewhere()
            MenuAction.Details -> showDetails = true
            MenuAction.Shortcuts -> showShortcuts = true
            MenuAction.ToggleWatched -> toggleWatched()
            MenuAction.AddToList -> if (hasMessage(item)) {
                listPicking = com.tmplayer.data.WatchLaterRecord.of(item, current.chatTitle, System.currentTimeMillis())
            }
            MenuAction.SearchOnline -> {
                onlineMsone = false
                onlineSubMaker = false
                showOnline = true
            }
            MenuAction.SearchMsone -> {
                onlineMsone = true
                onlineSubMaker = false
                showOnline = true
            }
            MenuAction.SearchSubMaker -> {
                onlineMsone = false
                onlineSubMaker = true
                showOnline = true
            }
            is MenuAction.ChatSubtitle -> scope.launch {
                val here = current.item
                val memory = ChatSubtitleMemory.current
                val mark = memory?.mark()
                showFlash(Flash.Kind.Text, L.onlineDownloading)
                val loaded = try {
                    com.tmplayer.data.ChatSubtitleLoad.load(
                        com.tmplayer.data.LiveChatSubtitleCalls, here.chatId, action.hit, here.fileName.ifBlank { here.title },
                        here.caption, java.util.Locale.getDefault().language,
                    )
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.tmplayer.platform.JobFailures.handle("chatSubtitles", e)
                    com.tmplayer.data.ChatSubtitleLoaded.Refused(L.onlineNoticeUnreadable)
                }
                when (loaded) {
                    is com.tmplayer.data.ChatSubtitleLoaded.Refused -> {
                        showFlash(Flash.Kind.Text, loaded.reason)
                        if (loaded.reason == L.tracksInChatGone) {
                            chatHits = chatHits - action.hit
                            com.tmplayer.data.ChatSubtitleFinder.shared.forget(here.chatId, here.messageId)
                        }
                    }
                    is com.tmplayer.data.ChatSubtitleLoaded.Ready -> {
                        // mpv reads all five formats itself, a MicroDVD sub included.
                        val file = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            if (memory != null && mark != null) {
                                memory.write(mark, here.chatId, action.hit, loaded)
                            } else {
                                com.tmplayer.data.ChatSubtitleLoad.write(java.io.File(com.tmplayer.desktop.DesktopPaths.cacheDir, "chat-subtitles"), here.chatId, action.hit, loaded)
                            }
                        }
                        if (file != null) OnlineSubtitles.current?.forgetPick(com.tmplayer.online.SubtitlePicks.keysOf(here))
                        if (file != null && engine.addSubtitle(file.absolutePath)) {
                            showFlash(Flash.Kind.Text, L.tracksFileLoaded(loaded.label))
                            if (memory != null && mark != null) {
                                memory.remember(
                                    com.tmplayer.online.SubtitlePicks.keysOf(here), here.chatId, action.hit, file,
                                    keepCopy = current.savable.value && action.hit.doc.canBeSaved, mark = mark,
                                )
                            }
                        } else {
                            showFlash(Flash.Kind.Text, L.playerSubtitleLoadFailed(loaded.label))
                        }
                    }
                }
            }
            MenuAction.LoadSubtitleFile -> scope.launch {
                com.tmplayer.desktop.os.FilePicker.open(s.playerLoadSubtitleFile, *SubtitleDrop.EXTENSIONS.toTypedArray())
                    ?.let { loadSubtitle(it.path) }
                refocus()
            }
            MenuAction.AddBookmark -> addBookmark()
            is MenuAction.JumpTo -> {
                jumpTo(action.bookmark.positionMs)
                showFlash(Flash.Kind.Text, SeekMath.clock(action.bookmark.positionMs))
            }
            is MenuAction.EditBookmark -> notePrompt = NotePrompt(action.bookmark.chatId, action.bookmark.messageId, action.bookmark.positionMs, action.bookmark)
            is MenuAction.DeleteBookmark -> deleteBookmark(action.bookmark)
        }
    }

    // ---- the callbacks the drawing hands its parts, as the body wrote them inline ---------------

    fun closeEpisodes() {
        showEpisodes = false
        refocus()
    }

    fun closeMenu() {
        menu = null
        refocus()
    }

    fun openEpisodes() {
        menu = null
        showEpisodes = true
    }

    fun toggleRemaining() {
        showRemaining = !showRemaining
        val value = showRemaining
        playerScope.launch { val _ = runCatchingCancellable { settings.updateTouchPrefs { it.copy(showRemaining = value) } }.logFailure("PlayerScreen", "settings.updateTouchPrefs") }
    }

    /**
     * A hold on the picture: the phone's "Hold to speed up", and the speed before it back on letting
     * go. While the button is down, moving the mouse up or down steps the phone's rail ([HoldRail]).
     */
    fun hold(on: Boolean) {
        if (on && !ignoreClicks && holdSpeed > 0f && status.playing && speedBeforeHold == null) {
            // Not remembered as the series' speed, as a pick in the speed menu is.
            speedBeforeHold = status.speed
            val rail = HoldRail.Tracker(HoldRail.startIndex(holdSpeed))
            holdRail = rail
            holdStep = rail.speed
            engine.setSpeed(rail.speed)
            showFlash(Flash.Kind.Text, "${TouchPrefs.holdLabel(rail.speed)}  \u25B6\u25B6")
        } else if (!on) {
            speedBeforeHold?.let { engine.setSpeed(it) }
            speedBeforeHold = null
            holdRail = null
            holdStep = null
        }
    }

    /** The held button's pointer is [travelUpDp] above where the hold began: the rail's step for that. */
    fun holdSlide(travelUpDp: Float) {
        val rail = holdRail ?: return
        if (!rail.move(travelUpDp)) return
        holdStep = rail.speed
        engine.setSpeed(rail.speed)
        showFlash(Flash.Kind.Text, "${TouchPrefs.holdLabel(rail.speed)}  \u25B6\u25B6")
    }

    /** The Subtitle languages from Settings, in order, for the online and chat subtitle searches. */
    suspend fun settingsSubtitleLanguages(): List<String> =
        runCatchingCancellable { settings.trackPreferencesNow().subtitleLanguages }.getOrDefault(emptyList())

    suspend fun onlineTarget(): SubtitleTarget {
        // The details' ids let MSone be searched exactly; a slow lookup only leaves the title.
        val ids = kotlinx.coroutines.withTimeoutOrNull(3_000) {
            kotlinx.coroutines.withContext(Dispatchers.IO) { OnlineMetadata.current?.idsFor(item) }
        } ?: com.tmplayer.online.VideoIds()
        return SubtitleTarget(
            fileName = item.fileName.ifBlank { item.title },
            sizeBytes = item.sizeBytes,
            hash = current.onlineHash(),
            caption = item.caption.ifBlank { null },
            languages = OnlineSubtitles.languagesFor(null, settingsSubtitleLanguages()),
            imdb = ids.imdb,
            tmdb = ids.tmdb,
            show = ids.show,
            durationMs = engine.state.value.durationMs.takeIf { it > 0 },
        )
    }

    fun translateOnline(hit: com.tmplayer.online.SubtitleHit, wanted: SubtitleTarget): Boolean {
        val online = OnlineSubtitles.current
        translatingVideo = wanted.videoKey
        val started = online?.translate(wanted.videoKey, hit, wanted.durationMs) { file, final ->
            scope.launch {
                // The same file reloads the one track in place; the finished file is another name.
                if (engine.replaceSubtitle(file.absolutePath) && final) {
                    OnlineSubtitles.current?.rememberPick(com.tmplayer.online.SubtitlePicks.keysOf(item), hit, file)
                    forgetChatSubtitle(item)
                    showFlash(Flash.Kind.Text, L.submakerDone(hit.translateTo))
                }
            }
        } == true
        if (started) showFlash(Flash.Kind.Text, L.submakerStarted(hit.translateTo))
        return started
    }

    fun loadOnline(file: java.io.File, label: String) {
        if (engine.addSubtitle(file.absolutePath)) showFlash(Flash.Kind.Text, L.tracksFileLoaded(label))
        else showFlash(Flash.Kind.Text, L.playerSubtitleLoadFailed(label))
    }

    fun pickSubtitleFile() {
        showOnline = false
        scope.launch {
            com.tmplayer.desktop.os.FilePicker.open(s.playerLoadSubtitleFile, *SubtitleDrop.EXTENSIONS.toTypedArray())
                ?.let { loadSubtitle(it.path) }
            refocus()
        }
    }

    fun detailRows(datacenter: Int?): List<Pair<String, String>> = buildList {
        addAll(engine.details())
        add(s.playerSpeed to SeekMath.speedLabel(engine.state.value.speed))
        if (item.sizeBytes > 0) add(s.playerDetailsLabelFile to com.tmplayer.player.StreamStats.formatBytes(item.sizeBytes))
        datacenter?.let { add(s.playerDetailsLabelDatacenter to "DC $it") }
        downloaded?.let {
            val label = if (current.isDownload) s.playerDetailsLabelDownloaded else s.playerDetailsLabelCached
            add(label to s.messages.formatter.percent(it.toDouble()))
        }
        add("TDLib" to (tdlibVersion ?: if (item.chatId != 0L) s.playerDetailsUnknown else s.playerDetailsNotUsed))
    }

    /**
     * The nudge at [com.tmplayer.data.OpeningStall.NUDGE_MS]: the connections reopened and this
     * file's stalled download dropped, so the stream's next wait asks TDLib afresh (the phone's
     * since 2026-11-07; the desktop passed no file, and a dead "active" download held it for good).
     */
    fun nudgeStream() = com.tmplayer.data.Td.nudgeForStream(current.playingFileId)

    /**
     * The connections reopened and the stalled download dropped, and only then [then]: opened
     * first, the stream would take the dead download for a running one and never ask for the bytes.
     */
    private fun reopenThen(then: () -> Unit) {
        val fileId = current.playingFileId
        scope.launch {
            val _ = runCatchingCancellable { com.tmplayer.data.Td.retryConnecting() }
            val _ = runCatchingCancellable { com.tmplayer.data.Td.dropStalledDownload(fileId) }
            then()
        }
    }

    /** libmpv's engine, or when it cannot load a stand-in whose reason the status sheet shows (HX36). */
    fun newEngine(): PlaybackEngine = try {
        engineFactory()
    } catch (e: VideoEngineUnavailable) {
        ui.engineBlocked[0] = e.message ?: VideoEngineFailure.describe(e)
        NoEngine(ui.engineBlocked[0].orEmpty())
    }

    /**
     * The window has another renderer, after a lost graphics device above all. mpv stays with the
     * one it started on, so a new engine takes over. A video that was playing or opening goes on at
     * its place, paused if it was; a cast carries on untouched. A countdown to the next episode
     * ends on the last frame's sheet instead, as the new engine has no end to count from.
     */
    fun restartOnNewRenderer() {
        if (ui.engineBlocked[0] != null) return
        val s = engine.local.state.value
        if (phase is Phase.Countdown || (phase == Phase.Playing && s.ended)) phase = Phase.Finished
        val goesOn = engine.cast == null && (phase == Phase.Playing || phase is Phase.Loading)
        if (goesOn && !s.opened) {
            // Lost again before the video was back: it still goes to where it stood.
            ui.carried?.takeIf { it.itemId == current.item.id }?.let { reopenAt = it.status.positionMs }
        }
        if (goesOn && s.opened) {
            saveResume(current, s)
            val stood = s.copy(playing = s.playing || s.brokeWhilePlaying)
            val external = engine.tracks.value.any { it.type == TrackType.Subtitle && it.selected && it.external }
            ui.carried = Carried(current.item.id, stood, resumeState(engine.tracks.value, s.speed), engine.addedSubtitle.takeIf { external })
            reopenAt = s.positionMs
        }
        engine.replaceLocal(newEngine())
        if (!goesOn) return
        if (ui.restarts.allow()) {
            attempt++
        } else {
            phase = Phase.Failed(this.s.playerMpvVideoFailed)
        }
    }

    fun retryOpening() {
        // A read of the video waiting on Telegram is kept, and TDLib asked afresh for the bytes
        // there: opening the video again cancelled the very reads the retry was for and started the
        // opening over from nothing (HX111). With no read waiting, the connections are reopened and
        // the stalled download dropped before the video is opened again (reopenThen).
        val stream = openedStream[0]?.takeIf { it.waitingAt() != null }
        if (stream != null) {
            scope.launch {
                val _ = runCatchingCancellable { com.tmplayer.data.Td.retryConnecting() }
                val asked = runCatchingCancellable { stream.askAgainWhereWaiting() }
                    .onFailure { Logger.w("PlayerScreen", "Asking again for a waiting read failed", it) }
                    .getOrDefault(false)
                if (!asked) reopenThen { attempt++ }
            }
        } else {
            reopenThen { attempt++ }
        }
        refocus()
    }

    fun downloadFirst() {
        current.download()
        onBack()
    }

    fun openingSignals(): com.tmplayer.player.OpeningProgress.Signals {
        val st = engine.state.value
        val it = current.item
        return com.tmplayer.player.OpeningProgress.Signals(
            readBytes = StreamReads.delivered.get() - openingBytesAt[0],
            onDisk = (downloaded ?: 0f) >= 1f || !current.fromTelegram,
            opened = st.opened,
            bufferedMs = if (st.opened) (st.bufferedMs - st.positionMs).coerceAtLeast(0) else -1L,
            bufferTargetMs = MPV_START_BUFFER_MS,
            bytesPerSec = if (it.durationSec > 0) it.sizeBytes / it.durationSec else 0L,
        )
    }

    fun retryStall() {
        // The connections reopened, the stalled download dropped, and the stream asked for again
        // from where it stands.
        val at = liveStatus.value.positionMs
        reopenThen { engine.seekToExact(at) }
        refocus()
    }

    fun retry() {
        attempt++
        refocus()
    }

    fun watchAgain() {
        if (engine.state.value.opened) {
            userSeeked[0] = true
            phase = Phase.Playing
            engine.seekTo(0)
            engine.play()
        } else {
            // "Still watching?" stopped the engine at the end (the sleep timer), and
            // a stopped engine has no file left to seek in: open it again from the start.
            reopenAt = 0L
            attempt++
        }
        refocus()
    }

    fun cancelNext() {
        phase = Phase.Finished
        refocus()
    }

    fun setAutoplay(on: Boolean) {
        autoplayNext = on
        playerScope.launch { val _ = runCatchingCancellable { settings.setAutoplayNext(on) }.logFailure("PlayerScreen", "settings.setAutoplayNext") }
    }

    // ---- what the body drew, in its order -------------------------------------------------------
    // Each part reads this composition's values, and hands its own parts callbacks that go through
    // [latest], the newest session: a callback that captured nothing but remembered states before
    // the split is again one object from one composition to the next, so a part whose values have
    // not changed is skipped as it was (a mouse move recomposes the screen, not the whole overlay).

    /** The picture, or the casting panel, and the clicks, holds and drags on it. */
    @Composable
    @NonRestartableComposable
    fun BoxScope.PictureLayer(latest: androidx.compose.runtime.State<PlayerSession>) {
        val p by latest
        // A resized window, another picture size or shape: the zoom stays, its move held inside.
        LaunchedEffect(videoBox, status.videoWidth, status.videoHeight, status.scale) {
            if (zoom.changed) applyZoom(zoom, say = false)
        }
        LaunchedEffect(status.videoWidth, status.videoHeight) { MiniPlayerWindow.shape(status.videoWidth, status.videoHeight) }
        val casting = activeEngine as? com.tmplayer.desktop.cast.CastPlaybackEngine
        if (casting == null) {
            (engine.local as? MpvPlaybackEngine)?.let { mpv ->
                // Counted after the surface has drawn the frame; a redraw of the same one adds nothing.
                // Windows without Direct3D copies every frame: no larger than the video fills (SurfaceSize).
                // Asked by reflection, so only on Windows and only until it has an answer.
                val windows = com.tmplayer.desktop.os.OsInfo.osTag == "windows"
                val held = remember(mpv.player, com.tmplayer.desktop.os.RenderCheck.api) { arrayOfNulls<String>(1) }
                val surface = held[0] ?: if (windows) RenderInfo.surface(mpv.player).also { held[0] = it } else null
                val share = SurfaceSize.share(
                    videoBox.width,
                    videoBox.height,
                    status.source,
                    SurfaceSize.copies(windows, surface),
                    status.scale,
                    status.pictureRotation,
                    status.stereo.on,
                )
                // For the log: what carries the frames and at what size, once it has settled.
                val drawn by androidx.compose.runtime.rememberUpdatedState(share)
                LaunchedEffect(mpv.player, status.source) {
                    delay(3_000)
                    val video = status.source ?: return@LaunchedEffect
                    SurfaceSize.note(RenderInfo.surface(mpv.player), video, videoBox.width, videoBox.height, drawn)?.let { com.tmplayer.platform.Logger.i("Video", it) }
                }
                MpvMediampPlayerSurface(
                    mpv.player,
                    Modifier.fillMaxSize().copiedAt(share).drawWithContent {
                        drawContent()
                        mpv.frameDrawn()
                    },
                )
            }
        } else {
            CastingPanel(casting, status, onPlayHere = { p.playHere() })
        }

        VideoGestures(
            onClick = {
                if (!p.ignoreClicks) p.togglePlay()
                p.refocus()
            },
            // In the mini player a double click goes back to full size.
            onDoubleClick = {
                if (!p.ignoreClicks) {
                    if (MiniPlayerWindow.shown) p.dispatch(PlayerAction.MiniPlayer) else p.onToggleFullscreen()
                }
            },
            onRightClick = { at -> p.menu = if (p.menu?.panel == true) null else MenuAt(MenuPage.Main, MenuAt.Anchor.Cursor, at) },
            onMouseBack = onBack,
            scope = scope,
            // In the mini player a drag on the picture moves the window instead.
            canPan = { MiniPlayerWindow.shown || p.zoom.zoomed && p.zoomAllowed() },
            onPanStart = { if (MiniPlayerWindow.shown) MiniPlayerWindow.dragStart() },
            onPan = { delta ->
                if (MiniPlayerWindow.shown) {
                    MiniPlayerWindow.drag()
                } else {
                    p.zoomFrame()?.let { frame -> p.applyZoom(p.zoom.panBy(delta.x, delta.y, frame), say = false) }
                }
            },
            onHold = { on -> p.hold(on) },
            onHoldSlide = { travel -> p.holdSlide(travel) },
        )
    }

    /** The controls: the bar, the title, the buttons and their menus. */
    @Composable
    @NonRestartableComposable
    fun BoxScope.OverlayLayer(latest: androidx.compose.runtime.State<PlayerSession>, title: String, subtitle: String) {
        val p by latest
        val liveStatus = liveStatus
        val castPresence = castPresence
        CompositionLocalProvider(
            LocalPlayerCopies provides PlayerCopies(
                copies, current.item.id, qualities, current.item.playingQuality,
                note = current.item.playingQuality.takeIf { it != 0 && message.lighterForLine }
                    ?.let { s.playerLighterPickedSlow(TelegramQualities.label(it)) },
                picture = message.decodedLabel,
            ),
            LocalChatSubtitles provides chatHits,
            LocalStoryboard provides storyboard,
            LocalFrameSource provides frameSource,
        ) { PlayerOverlay(
            visible = showControls,
            status = status,
            positionMs = { liveStatus.value.positionMs },
            bufferedMs = { liveStatus.value.bufferedMs },
            title = title,
            subtitle = subtitle,
            episodes = episodes,
            tracks = tracks,
            downloaded = downloaded,
            isDownload = current.isDownload,
            showRemaining = showRemaining,
            fullscreen = fullscreen,
            menu = menu,
            ignoreClicks = ignoreClicks,
            miniPlayerAvailable = onMiniPlayer != null,
            alwaysOnTopAvailable = onToggleAlwaysOnTop != null,
            fromTelegram = current.fromTelegram,
            savable = savable,
            addToList = watched != null && current.fromTelegram && hasMessage(item),
            subtitleThisVideo = if (hasMessage(item)) styleThisVideo else null,
            soundEverywhere = fileDelays.usedEverywhere(deviceAudioMs),
            watchedLabel = if (watched != null && current.fromTelegram && hasMessage(item)) {
                WatchedWords.markLabel(SettingsStore.progressKey(item.chatId, item.messageId) in watchedKeys)
            } else {
                null
            },
            onHoverControls = { p.overControls = it },
            onBack = onBack,
            onTogglePlay = { p.togglePlay() },
            onSeekBy = { p.dispatch(PlayerAction.SeekBy(it)) },
            onSeekTo = { p.jumpTo(it) },
            onEpisode = { p.switchTo(it) },
            onToggleRemaining = { p.toggleRemaining() },
            onVolume = { p.setVolume(it) },
            onToggleMute = { p.toggleMute() },
            onToggleFullscreen = onToggleFullscreen,
            onMiniPlayer = { p.dispatch(PlayerAction.MiniPlayer) },
            onOpenMenu = { p.menu = it },
            onCloseMenu = { p.closeMenu() },
            sleepTimer = sleepTimerDetail(),
            loop = abLoop,
            repeatVideo = repeatVideo,
            markIntro = if (skipCtl.canMark) (if (introMarking) s.playerMarkIntroEnd else s.playerMarkIntro) else null,
            removeIntro = skipCtl.canMark && skipCtl.hasOwnMark,
            bookmarks = if (marksOn) marks else null,
            onMenuAction = { action -> p.menuAction(action) },
            onEpisodes = if (episodes.series != null) {
                { p.openEpisodes() }
            } else {
                null
            },
            castButton = { if (handOffAllowed) CastButton(castPresence) },
            subtitlesButton = com.tmplayer.cast.CAST_SUBTITLES || activeEngine !is com.tmplayer.desktop.cast.CastPlaybackEngine,
            mini = MiniPlayerWindow.shown,
        ) }
    }

    /** The flash, and the notices, pills, chips and cards that come and go over the picture. */
    @Composable
    @NonRestartableComposable
    fun BoxScope.CardsLayer(latest: androidx.compose.runtime.State<PlayerSession>) {
        val p by latest
        val next = next
        FeedbackLayer(
            flash = flash,
            volumeWarn = volumeWarn,
            onVolumeWarnDone = { volumeWarn = null },
            spinner = phase == Phase.Playing && status.buffering && !showControls,
            chip = if (phase == Phase.Playing && status.buffering && !showControls) s.playerBuffering else null,
            holdStep = holdStep,
        )

        // A button that goes away as it is clicked takes the keyboard with it, so each of
        // these hands the keys back to the player, as the skip pill does.
        // Each is kept a moment after it goes, so it leaves the way it came.
        rememberLast(resumedFrom)?.let { from ->
            ResumeNotice(
                from = from,
                lifted = showControls,
                onStartOver = {
                    p.startOver()
                    p.refocus()
                },
                onTimeout = { p.resumedFrom = null },
                visible = resumedFrom != null,
            )
        }

        rememberLast(activeSkip)?.let { segment ->
            val counting = skipOffer as? SkipOffer.Counting
            SkipPill(
                segment = segment,
                lifted = showControls,
                secondsLeft = counting?.secondsLeft,
                onCancel = {
                    p.cancelAutoSkip()
                    p.refocus()
                },
                onSkip = {
                    p.skipSegment()
                    p.refocus()
                },
                visible = activeSkip != null,
            )
        }

        // Not while the screen is locked: nothing under the shield takes a click.
        val undo = undoOffer?.takeIf { phase == Phase.Playing && !screenLocked }
        rememberLast(undo)?.let { offer ->
            key(offer.backToMs) {
                UndoSeekChip(backToMs = offer.backToMs, lifted = showControls, visible = undo != null, onUndo = {
                    p.undoSeek()
                    p.refocus()
                })
            }
        }

        val upNext = next.takeIf { nextUpVisible }
        rememberLast(upNext)?.let { item ->
            NextUpCard(
                label = episodes.labelFor(item),
                secondsLeft = nextUpSeconds,
                lifted = showControls,
                onPlayNow = {
                    p.switchTo(item)
                    p.refocus()
                },
                onHide = {
                    p.nextUpDismissed = true
                    p.refocus()
                },
                visible = upNext != null,
            )
        }
    }

    /** The online subtitles, Playback details, the loader, the stall and the status sheet. */
    @Composable
    @NonRestartableComposable
    fun BoxScope.SheetsLayer(latest: androidx.compose.runtime.State<PlayerSession>, title: String, subtitle: String) {
        val p by latest
        val liveStatus = liveStatus
        val ui = ui
        /** "Play Telegram's 480p" on the sheet that says nothing is arriving: the next copy down. */
        val lighter: com.tmplayer.data.TelegramQuality? = run {
            val here = current.item
            val source = post ?: here
            if (qualities.isEmpty()) null else TelegramQualities.lighter(here.copy(qualities = source.qualities))
        }

        val lighterAction: Pair<String, () -> Unit>? = lighter?.let { q ->
            s.playerLighter(TelegramQualities.label(q.height)) to { p.switchQuality(q.height) }
        }

        if (showOnline) {
            OnlineSubtitlesPanel(
                target = { p.onlineTarget() },
                onTranslate = { hit, wanted -> p.translateOnline(hit, wanted) },
                onLoaded = { file, label -> p.loadOnline(file, label) },
                onClose = {
                    p.showOnline = false
                    p.refocus()
                },
                onPicked = { hit, file ->
                    OnlineSubtitles.current?.rememberPick(com.tmplayer.online.SubtitlePicks.keysOf(p.item), hit, file)
                    p.forgetChatSubtitle(p.item)
                },
                onPickFile = { p.pickSubtitleFile() },
                msone = onlineMsone,
                submaker = onlineSubMaker,
                preset = onlinePreset,
            )
        }

        // The Telegram datacenter the file is kept in (EG-F61): read from its remote id when the
        // details are opened, a local call; nothing for a local file or an id that does not say.
        var datacenter by remember(item.fileId) { mutableStateOf<Int?>(null) }
        LaunchedEffect(showDetails, item.fileId) {
            if (showDetails && item.fileId > 0 && item.chatId != 0L && datacenter == null) {
                datacenter = runCatchingCancellable { com.tmplayer.data.Td.remoteDatacenter(item.fileId) }.getOrNull()
            }
        }
        if (showDetails) {
            DetailsPanel(
                rows = { p.detailRows(datacenter) },
                onClose = {
                    p.showDetails = false
                    p.refocus()
                },
            )
        }

        LoaderSheet(
            phase = phase,
            item = current.item,
            downloaded = downloaded,
            bufferedMs = { liveStatus.value.let { (it.bufferedMs - it.positionMs).coerceAtLeast(0) } },
            isDownload = current.isDownload,
            onBack = onBack,
            thumbnailOverride = loaderThumbnail,
            // Nothing arriving: the connections reopened and the file opened again.
            onRetry = { p.retryOpening() },
            // Kept in the queue, which carries on once the player lets go of the file.
            onDownloadFirst = if (savable && !current.isDownload) {
                { p.downloadFirst() }
            } else {
                null
            },
            lighter = lighterAction,
            startMs = openingStartMs,
            // What the opening measures: mpv's reads, whether it has opened, its cache ahead.
            signals = { p.openingSignals() },
            onNudge = { p.nudgeStream() },
        )

        // A stall while playing that runs on says why, with the opening's three ways on.
        PlaybackStall(
            buffering = phase == Phase.Playing && status.buffering && !status.seekPending,
            seeking = status.seekPending,
            bufferedMs = { liveStatus.value.bufferedMs },
            downloaded = downloaded,
            onRetry = { p.retryStall() },
            onDownloadFirst = if (savable && !current.isDownload) {
                { p.downloadFirst() }
            } else {
                null
            },
            onBack = onBack,
            lighter = lighterAction,
            onNudge = { p.nudgeStream() },
        )

        // The screen after the last video (HX107): what to watch next, chosen from what the app holds.
        val endRows by androidx.compose.runtime.produceState(com.tmplayer.data.EndScreenRows.Rows(), phase == Phase.Finished, item.id) {
            value = com.tmplayer.data.EndScreenRows.Rows()
            if (phase != Phase.Finished) return@produceState
            val kids = com.tmplayer.data.ChatGate.awaitReady()
            val min = runCatchingCancellable { settings.minSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MIN)
            val max = runCatchingCancellable { settings.maxSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MAX)
            value = com.tmplayer.data.EndScreenData.rows(item, watchedKeys.keys, kids, min, max)
        }
        val endState = if (phase == Phase.Finished) {
            val (endTitle, endShow) = com.tmplayer.ui.player.playerEndTitle(item, s)
            com.tmplayer.ui.player.PlayerEndState(endTitle, endShow, episode = endShow != null || episodes.current != null, rows = endRows,
                next = episodes.next, nextLabel = episodes.next?.let { episodes.labelFor(it) })
        } else {
            null
        }

        StatusSheet(
            phase = phase,
            title = title,
            subtitle = subtitle,
            onRetry = { p.retry() },
            onBack = onBack,
            onFreeUpSpace = onFreeUpSpace,
            onWatchAgain = { p.watchAgain() },
            onPlayNext = {
                p.switchTo(it)
                p.refocus()
            },
            onCancelNext = { p.cancelNext() },
            onKeepWatching = { (p.phase as? Phase.StillWatching)?.let { p.keepWatching(it) } },
            nextLabel = { ui.episodes.labelFor(it) },
            end = endState,
            onPlayOther = {
                p.switchTo(it)
                p.refocus()
            },
        )
    }

    /** The episode list, the dialogs, the "?" sheet and, over everything, the lock's shield. */
    @Composable
    @NonRestartableComposable
    fun BoxScope.DialogsLayer(latest: androidx.compose.runtime.State<PlayerSession>) {
        val p by latest
        val series = episodes.series
        if (series != null) {
            val watch = remember(progressMap, watchedKeys) {
                com.tmplayer.ui.browse.SeriesWatch(
                    point = { progressMap[SettingsStore.progressKey(it.chatId, it.messageId)] },
                    finished = { SettingsStore.progressKey(it.chatId, it.messageId) in watchedKeys },
                )
            }
            EpisodesSheet(
                state = com.tmplayer.ui.player.EpisodesState(
                    series = series,
                    playing = item,
                    previous = episodes.previous,
                    previousLabel = episodes.previous?.let { s.playerPreviousUp(episodes.labelFor(it)) },
                    next = episodes.next,
                    nextLabel = episodes.next?.let { s.playerNextUp(episodes.labelFor(it)) },
                    previousCode = episodes.previousTag?.code,
                    nextCode = episodes.nextTag?.code,
                    autoplay = autoplayNext,
                ),
                watch = watch,
                actions = com.tmplayer.ui.player.EpisodesActions(
                    onPlay = { target ->
                        p.closeEpisodes()
                        if (target.id != p.item.id) p.switchTo(target)
                    },
                    onToggleWatched = { p.toggleWatchedOf(it) },
                    onAutoplay = { on -> p.setAutoplay(on) },
                ),
                onClose = { p.closeEpisodes() },
                visible = showEpisodes,
            )
        }

        notePrompt?.let { prompt ->
            BookmarkNoteDialog(
                prompt = prompt,
                onSave = { note ->
                    p.notePrompt = null
                    p.saveNote(prompt, note)
                    p.refocus()
                },
                onDismiss = {
                    p.notePrompt = null
                    p.refocus()
                },
            )
        }

        listPicking?.let { record ->
            // Nothing to write to without the store: the line is not offered then, so this stays shut.
            watched?.let { store ->
                com.tmplayer.ui.browse.ListPickerDialog(
                    record = record,
                    lists = store.lists,
                    onMessage = { line -> p.showFlash(Flash.Kind.Text, line) },
                    onDismiss = {
                        p.listPicking = null
                        p.refocus()
                    },
                )
            }
        }

        if (timePrompt) {
            GoToTimeDialog(
                durationMs = status.durationMs,
                positionMs = liveStatus.value.positionMs,
                onGo = { target ->
                    p.timePrompt = false
                    p.jumpTo(target)
                    p.showFlash(Flash.Kind.Text, SeekMath.clock(target))
                    p.refocus()
                },
                onDismiss = {
                    p.timePrompt = false
                    p.refocus()
                },
            )
        }

        if (showShortcuts) {
            ShortcutSheet(
                onClose = {
                    p.showShortcuts = false
                    p.refocus()
                },
                mac = mac,
                wheelSeeks = desktop.wheelSeeks,
            )
        }

        // Over everything, the controls and the skip and next-up cards included.
        if (screenLocked) {
            LockShield(
                showUnlock = showUnlock,
                holding = unlockHold != null,
                onWake = {
                    p.noteInput()
                    p.unlockWanted = System.nanoTime()
                },
                onUnlock = { p.unlockScreen() },
            )
        }
    }
}

/** The screen's first states and effects, in the order the body always ran them (HX1 split). */
@Composable
@NonRestartableComposable
private fun PlayerSession.Gather() {
    // One search for the Cast button per player session (FQ8), not one per reveal of the controls.
    castPresence = rememberCastBarPresence()
    // mpv on this computer, or the TV while a cast is on (CP73): a video opened with a session up
    // goes to the TV from the start.
    // When libmpv cannot load (Windows blocked it), a stand-in whose reason the status sheet shows (HX36).
    engine = remember {
        com.tmplayer.desktop.cast.SwitchingEngine(newEngine()).also { e ->
            (com.tmplayer.desktop.cast.DesktopCast.state.value as? com.tmplayer.desktop.cast.DesktopCast.State.Connected)?.let { c ->
                e.switchTo(com.tmplayer.desktop.cast.CastPlaybackEngine(c.receiver) { castTitle[0] })
            }
        }
    }
    desktopState = prefs.state.collectAsState()
    DisposableEffect(engine) { onDispose { engine.close() } }
    LaunchedEffect(engine) { onEngine(engine) }

    val renderer = com.tmplayer.desktop.os.RendererChanges.count
    LaunchedEffect(renderer) {
        if (renderer == ui.renderer) return@LaunchedEffect
        ui.renderer = renderer
        restartOnNewRenderer()
    }

    scope = rememberCoroutineScope()
    activeEngineState = engine.activeFlow.collectAsState()
    // Every update of the engine, the clock's four a second among them. Read in handlers, in the
    // derived values below and by the small parts that draw the time, never in this body, so a
    // tick of the clock recomposes the time label and the bar rather than the whole screen.
    liveStatus = activeEngine.state.collectAsState()
    // The same status with the position and the buffer's end left as they were, which is what the
    // body reads: it changes when something other than the clock does (SteadyStatus).
    statusState = remember(liveStatus) { derivedStateOf(SteadyStatus) { liveStatus.value } }

    tracksState = activeEngine.tracks.collectAsState()
    castStateState = com.tmplayer.desktop.cast.DesktopCast.state.collectAsState()

    // Whether this video is being watched, for the downloads that step aside while one plays from
    // the network (DownloadYield). A cast counts, as its engine reports playing too.
    val watching = status.playing && !status.ended
    LaunchedEffect(watching, current) {
        val ids = listOf(current.item.fileId) + current.item.pieces.map { it.fileId }
        com.tmplayer.data.StreamingPlays.setPlaying(ids, watching)
    }
    // A failure once the video is playing (mpv lost the stream, a decoder gave up) ends in the error
    // sheet too, with Try again, instead of a still picture and nothing said (HX10). The open's own
    // failure is read where it opens.
    LaunchedEffect(engine) {
        engine.updates.collect { now ->
            val error = now.error
            if (error != null && phase == Phase.Playing && engine.cast == null) {
                delay(RENDERER_SETTLE_MS)
                val still = engine.state.value
                if (still.error == error && phase == Phase.Playing) {
                    phase = Phase.Failed(error, format = still.failedFormat, details = still.failedDetails)
                }
            }
        }
    }
    // Every copy of the video playing that the player knows of: what the opening page handed over
    // (CopyHandoff, possibly across chats) and, for an episode, its copies once the show is found.
    var searched by remember(current.item.id) { mutableStateOf(emptyList<MediaItem>()) }
    copies = remember(current.item.id, episodes, searched) {
        val here = current.item
        val episode = episodes.series?.episodes?.firstOrNull { ep -> ep.copies.any { it.id == here.id } }
        // The same file posted twice is one copy to switch to, not two.
        com.tmplayer.data.VideoCopies.oneOfEachFile((CopyHandoff.copiesOf(here) + episode?.copies.orEmpty() + here + searched).distinctBy { it.id }, here.id)
    }
    // A film's other copies in its chat, cut ones joined, looked for once its picture is up.
    LaunchedEffect(current.item.id, phase == Phase.Playing) {
        val here = current.item
        if (phase != Phase.Playing || searched.isNotEmpty() || !hasMessage(here) || !current.fromTelegram) return@LaunchedEffect
        val name = com.tmplayer.data.SeriesShelf.episodeOf(here)
        if (name.episode != null || name.title.isBlank()) return@LaunchedEffect
        if (com.tmplayer.data.VideoCopies.keyOf(com.tmplayer.data.VideoCopies.whole(here)) == null) return@LaunchedEffect
        val session = runCatchingCancellable { com.tmplayer.data.Td.sessionFor(accountOwner) }.getOrNull() ?: return@LaunchedEffect
        val repository = com.tmplayer.data.ChatRepository(session.client)
        searched = com.tmplayer.data.VideoCopies.searchVersions(here) { cursors ->
            runCatchingCancellable { repository.mediaPage(here.chatId, cursors, query = name.title) }.getOrNull()
        }
    }
    // The picture really decoded names the upload's quality from here on; never a Telegram copy's.
    LaunchedEffect(current.item.id, current.item.playingQuality, phase == Phase.Playing) {
        val here = current.item
        if (phase != Phase.Playing || here.playingQuality != 0 || !hasMessage(here)) return@LaunchedEffect
        engine.state
            .map { if (it.opened && !it.stereo.on && engine.cast == null) com.tmplayer.data.QualityRead.ofDecoded(it.videoWidth, it.videoHeight) else null }
            .distinctUntilChanged()
            .collect { label ->
                if (label == null) return@collect
                com.tmplayer.data.QualityRead.noteDecoded(here.id, label)
                message.decodedLabel = label
            }
    }
    LaunchedEffect(current.item.id) {
        val here = current.item
        val _ = runCatchingCancellable { settings.notePlayedQuality(copies.firstOrNull { it.id == here.id } ?: here) }.logFailure("PlayerScreen", "settings.notePlayedQuality")
    }
    LaunchedEffect(current.item.chatId, current.item.messageId) {
        val here = current.item
        if (!hasMessage(here) || !current.fromTelegram) return@LaunchedEffect
        if (here.qualities.isNotEmpty() || here.storyboard != null) {
            post = here
            return@LaunchedEffect
        }
        post = runCatchingCancellable {
            com.tmplayer.data.Td.awaitAuthorizedSession()
            com.tmplayer.data.Td.refreshMedia(here.chatId, here.messageId)
        }.getOrNull()
    }
    qualities = if (current.isDownload || current.item.isJoined) emptyList() else (post?.qualities ?: current.item.qualities)
    // Telegram's storyboard (CP80): the timebar's hover pictures, where scrub pictures are on.
    val scrubSetting by remember(settings) { settings.trickplay }.collectAsState(initial = true)
    val scrubPictures = scrubSetting && com.tmplayer.data.Trickplay.PICTURES_SHOWN
    val boardFiles = (post ?: current.item).storyboard
    storyboard = remember(boardFiles, scrubPictures) {
        boardFiles?.takeIf { scrubPictures }?.let { files -> DesktopStoryboard(files, durationMs = { engine.state.value.durationMs.takeIf { it > 0 } ?: current.item.durationSec * 1000L }) }
    }
    // Fetched as the video opens, in the player's lifetime rather than the hover's, so the sprite
    // is in by the time the pointer reaches the bar (a fetch from inside the hover was cancelled,
    // and TDLib's download withdrawn, each time the pointer moved on).
    LaunchedEffect(storyboard) { runCatching { storyboard?.warm() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }
    // The video's own frames for the hover where the storyboard has none: a second decoder over
    // what is on the disk (see [PlaybackEngine.previewFrame]).
    // Whether Telegram says this video may be saved: until it has, and for a protected chat or
    // message, our own storyboard keeps its frames in memory only (TP1).
    val maySave by androidx.compose.runtime.produceState<Boolean?>(null, current.item.chatId, current.item.messageId) {
        value = if (!current.item.canBeSaved || !hasMessage(current.item) || !current.fromTelegram) {
            false
        } else {
            try {
                com.tmplayer.data.Td.maySave(current.item.chatId, current.item.messageId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
        // Protected since its frames were kept (a chat can turn it on later): they go.
        if (value == false && hasMessage(current.item)) {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val _ = runCatching { com.tmplayer.data.PreviewStore.forgetMessages(current.item.chatId, listOf(current.item.messageId)) }
            }
        }
    }
    val maySaveNow by rememberUpdatedState(maySave)
    // Fails closed (LG5): a video from Telegram goes to a TV only when its chat lets it be saved; a
    // cast already running ends and the video plays here.
    LaunchedEffect(current.item.id, current.item.chatId, current.item.messageId) {
        handOffAllowed = false
        val allowed = if (!current.fromTelegram) {
            true
        } else {
            current.item.canBeSaved && try {
                com.tmplayer.data.Td.maySave(current.item.chatId, current.item.messageId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
        handOffAllowed = allowed
        if (!allowed && engine.cast != null) playHere()
    }
    frameSource = remember(current.item.id, scrubPictures) {
        if (!scrubPictures) {
            null
        } else {
            FrameSource(
                durationMs = { engine.state.value.durationMs.takeIf { it > 0 } ?: current.item.durationSec * 1000L },
                // Our own storyboard on the disk, per video (TP1): not for a video joined from pieces.
                videoKey = { com.tmplayer.data.PreviewStore.keyIfSavable(maySaveNow, current.item.isJoined, current.item.chatId, current.item.messageId, current.item.sizeBytes) },
            ) { at ->
                engine.previewFrame(at, FRAME_WIDTH_PX, FRAME_HEIGHT_PX)
            }
        }
    }
    // Our own storyboard (TP1, owner 2026-12-08): the first frame once the video is open and showing,
    // then one every few seconds from what the demuxer already holds (about one every ten seconds of it,
    // a whole file on this device from end to end), and one where each seek lands, so the hover card
    // always has a nearest real frame once the video has started. Never a byte fetched for it.
    LaunchedEffect(frameSource) {
        val frames = frameSource ?: return@LaunchedEffect
        val clock = com.tmplayer.data.PreviewBuildClock()
        var lastPosition = -1L
        while (true) {
            delay(com.tmplayer.data.PreviewFrames.BUILD_TICK_MS)
            val now = engine.state.value
            val nowMs = System.currentTimeMillis()
            // A jump of the position, or a seek that has just ended, is a seek that landed.
            val jumped = lastPosition >= 0 && kotlin.math.abs(now.positionMs - lastPosition) > SEEK_JUMP_MS
            lastPosition = now.positionMs
            if (jumped) clock.seeked(nowMs)
            if (!now.opened || now.buffering || now.seekPending || now.durationMs <= 0 || !clock.due(nowMs)) continue
            // A paused video is looked at for its first frame and where a seek landed, not over and over.
            if (!now.playing && clock.hasAny && !clock.seekPending) continue
            try {
                val made = frames.build(now.positionMs, now.bufferedMs, whole = !current.fromTelegram || (current.downloaded.value ?: 0f) >= 1f) ?: continue
                clock.tried(nowMs, made)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.tmplayer.platform.Logger.w("SeekFrames", "Own storyboard frame not made: ${e.message}")
            }
        }
    }
    // The files are looked for the first time the menu opens on Subtitles or the main page that leads there.
    val subtitleMenuOpen = menu?.page == MenuPage.Subtitles || menu?.page == MenuPage.Main
    LaunchedEffect(subtitleMenuOpen, current.item.chatId, current.item.messageId) {
        val here = current.item
        if (!subtitleMenuOpen || chatAsked || !hasMessage(here) || !current.fromTelegram) return@LaunchedEffect
        chatAsked = true
        chatHits = try {
            (com.tmplayer.data.ChatSubtitleFinder.shared.find(
                here.chatId, here.messageId, here.fileName.ifBlank { here.title }, here.caption,
                OnlineSubtitles.languagesFor(null, settingsSubtitleLanguages()),
            ) as? com.tmplayer.data.ChatSubtitleFound.Hits)?.hits.orEmpty()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.tmplayer.platform.JobFailures.handle("chatSubtitles", e)
            emptyList()
        }
    }
    downloadedState = current.downloaded.collectAsState()
    savableState = current.savable.collectAsState()
    // The Watched list as it stands, for which way the menu's mark line reads.
    watchedKeysState = remember(watched) { watched?.watched ?: flowOf(emptyMap()) }
        .collectAsState(initial = emptyMap())
    DisposableEffect(item.fileId) {
        onDispose {
            translatingVideo?.let { video -> OnlineSubtitles.current?.let { it.translations.cancelVideo(it.translationPrefix(video)) } }
            translatingVideo = null
        }
    }
    seriesKey = remember(item) { seriesKeyOf(item) }
    // Where a speed picked for this video is remembered, and read back from. See [SpeedMemory].
    speedScopes = remember(item, seriesKey) { SpeedMemory.scopesOf(item, seriesKey) }
    progressMapState = remember(settings) { settings.watchProgress }.collectAsState(initial = emptyMap())
    // This video's bookmarks, for the menu's list and the ticks on the timebar. A file with no
    // message behind it (the dev harness) has nothing to key them by, so it has none.
    marksState = remember(bookmarks, item.chatId, item.messageId) {
        if (bookmarks != null && hasMessage(item)) bookmarks.bookmarks(item.chatId, item.messageId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    LaunchedEffect(undoOffer) {
        val offer = undoOffer ?: return@LaunchedEffect
        delay((offer.untilMs - System.currentTimeMillis()).coerceAtLeast(0))
        undoOffer = seekUndo.current(System.currentTimeMillis())
    }
    skipSay[0] = { showFlash(Flash.Kind.Text, it) }
}

/** The skip times, the opening, casting and the resume writes (HX1 split, same order). */
@Composable
@NonRestartableComposable
private fun PlayerSession.Opening() {
    // ---- open, resume, episodes --------------------------------------------------------------

    // The skip times, asked once per video and not again on a retry. With lookups off this
    // returns at once with nothing, and no request leaves the machine.
    LaunchedEffect(current) {
        skips = try {
            current.skipTimes()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("PlayerScreen", "Skip times lookup failed", e)
            emptyList()
        }
        skipCtl.online(skips)
    }
    // The file's own chapters are the first and best source: free, exact, and offline.
    LaunchedEffect(skipCtl, status.chapters) { skipCtl.chapters(status.chapters) }

    LaunchedEffect(current, attempt) {
        // No video engine: nothing to open, and Try again says the same until the app restarts.
        engineBlocked[0]?.let {
            phase = Phase.Failed(it)
            return@LaunchedEffect
        }
        // Sleep or a lock from here until it is open leaves it paused ([SwitchingEngine.heardAway]).
        engine.openStarted()
        phase = Phase.Loading(if (item.chatId != 0L) s.playerConnectingTelegram else s.playerOpeningVideo)
        openingBytesAt[0] = StreamReads.delivered.get()
        openingStartMs = 0L
        userSeeked[0] = false
        // Telegram's own lighter copy (CP80), chosen before anything is opened: the one asked for
        // on the detail page or the copies menu, else one the line measured on this run carries
        // when it is too slow for the upload. Never for a download or an upload already here.
        if (attempt == 0 && reopenAt == null && current.fromTelegram && hasMessage(item) && item.playingQuality == 0 && !item.isJoined) {
            val wish = QualityWish.take(item.chatId, item.messageId)
            if (wish != 0) {
                val fresh = kotlinx.coroutines.withTimeoutOrNull(POST_READ_MS) {
                    post ?: runCatchingCancellable { com.tmplayer.data.Td.awaitAuthorizedSession(); com.tmplayer.data.Td.refreshMedia(item.chatId, item.messageId) }.getOrNull()?.also { post = it }
                }
                val choice = when {
                    fresh == null || fresh.qualities.isEmpty() -> null
                    wish != null -> fresh.qualities.firstOrNull { it.height == wish }?.let { TelegramQualities.Choice(it, TelegramQualities.Why.SlowLine) to false }
                    com.tmplayer.desktop.DownloadIndex.fileFor(settings, item.chatId, item.messageId) != null -> null
                    runCatchingCancellable { com.tmplayer.data.Td.localDownloadedBytes(item.fileId) }.getOrDefault(0L) > 0 -> null
                    else -> TelegramQualities.choose(fresh.copy(fileId = item.fileId, sizeBytes = item.sizeBytes.takeIf { it > 0 } ?: fresh.sizeBytes), saveData = false, lineBytesPerSec = com.tmplayer.player.LineSpeed.recent())?.let { it to true }
                }
                if (choice != null && fresh != null) {
                    val (picked, automatic) = choice
                    val upload = item.copy(qualities = fresh.qualities, storyboard = fresh.storyboard, startSec = fresh.startSec)
                    message.lighterForLine = automatic
                    if (automatic) showFlash(Flash.Kind.Text, s.playerLighterPickedSlow(TelegramQualities.label(picked.quality.height)))
                    neverOpened[0] = current
                    current = current.episode(TelegramQualities.withQuality(upload, picked.quality))
                    return@LaunchedEffect
                }
            }
        }
        nextUpDismissed = false
        nextUpShown = false
        resumedFrom = null
        // The head and the index on their way while the settings below are read, for a stream
        // reached any way (the next episode, a reopen) ([com.tmplayer.player.StreamWarmup]).
        val openStartedAt = System.currentTimeMillis()
        if (current.fromTelegram && !item.isJoined && item.fileId > 0) {
            launch {
                if (com.tmplayer.desktop.DownloadIndex.fileFor(settings, item.chatId, item.messageId) == null) {
                    // From the saved place too, as the opening below reads it, unless Start over.
                    com.tmplayer.player.StreamWarmup.warm(
                        item,
                        if (ignoreSavedPosition) null else ({ settings.resumeStartFor(TelegramQualities.upload(item)) }),
                    )
                }
            }
        }
        launch {
            // What the file says of itself straight away, for the title; the chat's answer, then
            // the providers' episode names where lookups are on.
            episodes = Episodes(current = EpisodeNeighbours.tagOf(item), unread = true)
            episodesRead = false
            val found = runCatching { current.episodes() }.getOrDefault(episodes)
            episodes = found
            episodesRead = true
            val named = runCatchingCancellable {
                kotlinx.coroutines.withContext(Dispatchers.IO) { EpisodeNames.named(found, item, OnlineMetadata.current) }
            }.getOrDefault(found)
            if (named != found) episodes = named
        }
        launch { tdlibVersion = current.tdlibVersion() }
        // A Play all or Shuffle run goes on whatever Autoplay says (WP-32); the menu's switch still stops it.
        autoplayNext = current.playsAll || runCatchingCancellable { settings.autoplayNextNow() }.getOrDefault(true)
        keepRepeat = runCatchingCancellable { settings.keepRepeatNow() }.getOrDefault(false)
        repeatVideo = com.tmplayer.data.RepeatVideo.repeats(current.item, keepRepeat)
        showRemaining = runCatchingCancellable { settings.touchPrefsNow().showRemaining }.getOrDefault(false)
        // A saved position opens a few seconds early, as Settings has it ([ResumeRewind]); Keep
        // watching reopens exactly where the file stopped, and a bookmark chosen on the detail
        // page opens the video at its moment, once. Remote sync runs off the critical startup path
        // once playback opens, seeking only when a fresher remote place lands before the viewer
        // scrubs or moves on.
        val explicitReopen = reopenAt
        val bookmarkJump = if (explicitReopen == null) BookmarkJump.take(item.chatId, item.messageId) else null
        val startOverOpen = explicitReopen == null && bookmarkJump == null && ignoreSavedPosition
        var localSaved = 0L
        val start = explicitReopen ?: bookmarkJump ?: if (startOverOpen) {
            // Start over forgets the old place: a short watch from here leaves a saved one alone.
            val _ = runCatchingCancellable { settings.clearResumePosition(item.chatId, item.messageId, item, owner = accountOwner) }.logFailure("PlayerScreen", "settings.clearResumePosition")
            0L
        } else runCatchingCancellable {
            // Whichever copy of the video was played last: a switch of quality carries on.
            localSaved = settings.resumeStartFor(TelegramQualities.upload(item))
            localSaved
                // Never watched here: the moment the poster chose to start at (CP80), if any.
                .takeIf { it > 0 }
                ?: PostStart.startMs(linkSec = 0, savedMs = 0, postSec = (post ?: item).startSec, durationSec = item.durationSec)
        }.getOrDefault(0L)
        val shouldPullRemoteResume = explicitReopen == null && bookmarkJump == null && !startOverOpen && hasMessage(item)
        val reopening = explicitReopen != null
        val carried = ui.carried?.takeIf { reopening && it.itemId == item.id }
        reopenAt = null
        openingStartMs = start
        trackChoice = runCatchingCancellable { settings.trackChoice(seriesKey) }.getOrDefault(TrackChoice())
        // A resumed video goes back to the tracks and speed it was playing with. See [ResumeState].
        val resumed = carried?.tracks ?: if (start > 0 && hasMessage(item)) {
            runCatchingCancellable { settings.resumeRecord(item.chatId, item.messageId)?.state }.getOrNull()
        } else {
            null
        }
        // Offsets are remembered per message; a file on disk (the dev harness) starts in step.
        val delays = if (hasMessage(item)) {
            runCatchingCancellable { settings.syncDelays(item.chatId, item.messageId) }.getOrDefault(SyncDelays())
        } else {
            SyncDelays()
        }
        fileDelays = delays
        deviceAudioMs = runCatchingCancellable { settings.deviceAudioDelayNow() }.getOrDefault(0L)
        // The file's saved tracks, then the series, then Settings, then the file's own defaults.
        val trackPlan = TrackRules.plan(
            resumed,
            trackChoice,
            runCatchingCancellable { settings.trackPreferencesNow() }.getOrDefault(TrackPreferences()),
            Translator.messages.tag,
        )
        val ownLook = if (hasMessage(item)) runCatchingCancellable { settings.videoSubtitleStyle(item.chatId, item.messageId) }.getOrNull() else null
        styleThisVideo = ownLook != null
        val asSaved = OpenPrefs(
            audioLanguage = trackPlan.audioLanguage,
            audioMore = trackPlan.audioMore,
            subtitles = trackPlan.subtitles,
            // Its own speed, else the series' or course's, else the chat's or topic's: [SpeedMemory].
            speed = runCatchingCancellable { settings.openingSpeed(resumed?.speed, speedScopes) }
                .getOrDefault(resumed?.speed ?: PlaybackSpeed.DEFAULT)
                .coerceIn(SeekMath.MIN_SPEED, SeekMath.MAX_SPEED),
            // Original, unless the viewer picked a shape in this series folder: it holds for each of
            // its episodes, another series opens on Original again (HX102).
            scale = SeriesShape.process.opening(seriesKey),
            downmix = prefs.now.downmix,
            volume = prefs.now.volume,
            muted = prefs.now.muted,
            volumeBoost = runCatchingCancellable { settings.volumeBoostNow() }.getOrDefault(false),
            nightMode = runCatchingCancellable { settings.nightModeNow() }.getOrDefault(false),
            // A pick stored for this video (T9) over the device's setting.
            hwdec = OpenPrefs.hwdecFor(
                DesktopEngine.softwareFor(
                    if (hasMessage(item)) runCatchingCancellable { settings.enginePickNow(item.chatId, item.messageId) }.getOrNull() else null,
                    prefs.now.softwareDecoding,
                ),
            ),
            subtitleStyle = ownLook ?: runCatchingCancellable { settings.subtitleStyleNow() }.getOrDefault(SubtitleStyle()),
            delays = delays.copy(audioMs = delays.heardAudioMs(deviceAudioMs)),
            resume = resumed,
            toneMapping = runCatchingCancellable { settings.pictureToneMappingNow() }.getOrDefault(com.tmplayer.player.ToneMapChoice.Auto),
            videoRange = runCatchingCancellable { settings.pictureRangeNow() }.getOrDefault(com.tmplayer.player.RangeChoice.Auto),
        )
        val prefs = carried?.applyTo(asSaved) ?: asSaved
        // A slow open (the whole video downloading first) says what it is waiting on; Back on the
        // loading screen cancels it.
        val preparing = launch { current.preparing.collect { text -> if (text != null) phase = Phase.Loading(text) } }
        val data = try {
            current.open()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("PlayerScreen", "Could not open ${item.title}", e)
            phase = Phase.Failed(e.message ?: s.playerOpenFailed, noRoom = e is com.tmplayer.desktop.NotEnoughRoom)
            return@LaunchedEffect
        } finally {
            preparing.cancel()
        }
        openedStream[0] = data as? TdMediaData
        phase = Phase.Loading(if (start > 0) s.playerResumingFrom(SeekMath.clock(start)) else s.playerOpeningVideo)
        Logger.i("PlayerStart", "open to media ready ${System.currentTimeMillis() - openStartedAt} ms (file ${item.fileId}, resume $start ms)")
        launch {
            // The first moment mpv is playing rather than buffering: the desktop's "first frame".
            val playing = kotlinx.coroutines.withTimeoutOrNull(120_000) {
                engine.state.first { it.opened && !it.buffering && it.error == null }
            }
            if (playing != null) Logger.i("PlayerStart", "open to playing ${System.currentTimeMillis() - openStartedAt} ms (file ${item.fileId})")
        }
        // Every file opens whole; the engine puts mpv's own zoom back as it opens. The video being left keeps
        // its zoom, and a video that had one gets it back once its picture has a size (T15).
        zoomMemory.remember(zoomKey, zoom)
        zoomKey = com.tmplayer.player.ZoomMemory.keyOf(item.chatId, item.messageId, item.fileId)
        zoom = PictureZoom.NONE
        val kept = zoomMemory.recall(zoomKey)
        if (kept != null) {
            launch {
                kotlinx.coroutines.withTimeoutOrNull(30_000) { engine.state.first { it.opened && it.videoWidth > 0 } }
                kotlinx.coroutines.delay(300)
                if (activeEngine === engine.local && !screenLocked) applyZoom(kept, say = false)
            }
        }
        // What the file declares goes to the badges on its details page once mpv lists its tracks.
        // Not for Telegram's lighter copy, whose picture is not the upload the page is about.
        if (item.playingQuality == 0) engine.probeFor(item.id)
        engine.open(data, start, prefs)
        // A lost device can fail the open before Skiko has said its renderer changed. The restart
        // that follows cancels this.
        if (engine.state.value.error != null) delay(RENDERER_SETTLE_MS)
        val error = engine.state.value.error
        // On a TV the casting panel says what went wrong, with Play here beside it.
        if (error != null && engine.cast == null) {
            // A read that gave up on Telegram reaches mpv as the end of the file, and mpv names a
            // format it could not read: the bytes never came, and that is what the viewer is told,
            // with mpv's words kept for the details (HX111).
            val starved = (data as? TdMediaData)?.gaveUpOnTelegram() == true
            phase = Phase.Failed(
                if (starved) s.playerStalledGaveUp else error,
                format = engine.state.value.failedFormat,
                details = if (starved) listOf(error, engine.state.value.failedDetails).filter { it.isNotBlank() }.joinToString("\n") else engine.state.value.failedDetails,
            )
            return@LaunchedEffect
        }
        ignoreSavedPosition = false
        // Keep watching opens the file again, and a fresh open has no loop in mpv.
        abLoop?.takeIf { it.complete }?.let(engine::setAbLoop)
        phase = Phase.Playing
        ui.carried = null
        if (carried != null) {
            if (carried.status.stereo.on) engine.setStereo3d(carried.status.stereo)
            if (carried.status.pictureRotation != 0) engine.setPictureRotation(carried.status.pictureRotation)
        }
        if (carried?.subtitle != null) engine.addSubtitle(carried.subtitle) else restoreRememberedSubtitle(item, prefs.subtitles)
        // A video whose pieces stop at a gap says so as it starts.
        current.notice?.let { showFlash(Flash.Kind.Text, it) }
        // A file named as 3D says how to watch it, once, unless 3D is on already: never turned
        // on by itself, since without glasses the picture is two pictures or tinted.
        if (current.notice == null && !engine.state.value.stereo.on &&
            Stereo3d.detect(listOf(item.title, item.fileName, item.caption).joinToString(" ")) != null
        ) {
            showFlash(Flash.Kind.Text, s.playerStereoFound)
        }
        if (start > 0 && !reopening) resumedFrom = start
        if (shouldPullRemoteResume) {
            launch(com.tmplayer.data.AccountOwner(accountOwner)) {
                val _ = runCatchingCancellable { com.tmplayer.data.ResumeSync.pullFor(settings) }
                if (!com.tmplayer.data.OwnedSessions.mayAct(accountOwner)) return@launch
                val synced = runCatchingCancellable { settings.resumeStartFor(TelegramQualities.upload(item)) }.getOrDefault(0L)
                if (!com.tmplayer.data.OwnedSessions.mayAct(accountOwner)) return@launch
                val st = engine.state.value
                if (shouldApplyPulledResume(
                        localSavedMs = localSaved,
                        openedAtMs = start,
                        pulledMs = synced,
                        currentPositionMs = st.positionMs,
                        userSeeked = userSeeked[0],
                        opened = st.opened,
                        playingPhase = phase == Phase.Playing,
                    )
                ) {
                    openingStartMs = synced
                    engine.seekTo(synced)
                    if (undoOffer == null) resumedFrom = synced
                }
            }
        }
        onPlayingItemChanged(item)
        refocus()
    }

    // Casting (CP73): a session coming up moves the video to the TV at the place it had reached,
    // and the session ending (Stop casting, or Play here after the TV was lost) brings it back.
    LaunchedEffect(castState) {
        val cs = castState
        val casting = engine.cast
        when {
            cs is com.tmplayer.desktop.cast.DesktopCast.State.Connected && casting?.receiver !== cs.receiver -> {
                val at = engine.state.value.takeIf { it.opened }?.positionMs
                engine.switchTo(com.tmplayer.desktop.cast.CastPlaybackEngine(cs.receiver) { castTitle[0] }, tellReceiver = false)
                if (at != null) reopenAt = at
                attempt++
            }
            (cs is com.tmplayer.desktop.cast.DesktopCast.State.Idle) && casting != null -> {
                val at = casting.positionMs.takeIf { casting.state.value.opened || it > 0 }
                engine.switchTo(engine.local, tellReceiver = false)
                if (at != null) reopenAt = at
                attempt++
            }
        }
    }

    // Declared after the engine's own, so it is disposed first, while the engine still knows
    // where the old video was.
    DisposableEffect(current) {
        val leaving = current
        onDispose {
            // One handed straight on to a copy of Telegram's before it opened never played, and
            // the engine's place is still the video before it.
            if (leaving !== neverOpened[0]) saveResume(leaving, engine.state.value, leaving = true)
            leaving.release()
        }
    }

    LaunchedEffect(current) {
        while (true) {
            delay(RESUME_TICK_MS)
            if (engine.state.value.playing && phase == Phase.Playing) saveResume(current, engine.state.value, heartbeat = true)
        }
    }

    // A pause is a natural place to stop for the night: written now, since the heartbeat above
    // only beats while playing. Not the pause that comes with the end, which the end handles.
    LaunchedEffect(current, status.playing) {
        val s = engine.state.value
        if (!s.playing && !s.ended && s.opened && phase == Phase.Playing) saveResume(current, s)
    }
}

/** The end, "Still watching?", the next-up card and the skip pill (HX1 split, same order). */
@Composable
@NonRestartableComposable
private fun PlayerSession.Ending() {
    LaunchedEffect(status.noPicture) {
        if (status.noPicture) showFlash(Flash.Kind.Text, L.playerRemedyNoPicture)
    }

    // The end: the next episode after a countdown, or the last frame with a way to watch again.
    LaunchedEffect(status.ended) {
        if (!status.ended || phase != Phase.Playing) return@LaunchedEffect
        // Not the end: a read gave up on Telegram and mpv took it for the end of the file. Never
        // marked watched, its place never cleared, nothing played next: the viewer is told the
        // bytes stopped, and Try again opens the video where it stopped (HX111).
        val at = liveStatus.value.positionMs
        if (StarvedEnd.isStarved(openedStream[0]?.gaveUpOnTelegram() == true, at, status.durationMs)) {
            Logger.i("PlayerScreen", "Ended at $at of ${status.durationMs} ms after Telegram stopped sending; not the end")
            reopenAt = at
            phase = Phase.Failed(s.playerStalledGaveUp)
            return@LaunchedEffect
        }
        // Repeat this video: again from the start, not watched,
        // no next-up and no count towards "Still watching?". A sleep timer for the end wins.
        if (com.tmplayer.data.RepeatVideo.replaysAtEnd(current.item, keepRepeat, sleepAtTheEnd)) {
            engine.seekToExact(0)
            engine.play()
            return@LaunchedEffect
        }
        if (sleepAtTheEnd && repeatVideo) {
            com.tmplayer.data.RepeatVideo.set(false)
            repeatVideo = false
        }
        if (current.incomplete) {
            // Only up to a missing piece: said again, nothing marked, nothing played next.
            current.notice?.let { showFlash(Flash.Kind.Text, it) }
            phase = Phase.Finished
            return@LaunchedEffect
        }
        recordWatched(current, status.durationMs, manual = false)
        val _ = runCatchingCancellable { settings.clearResumePosition(item.chatId, item.messageId, item, owner = accountOwner, copies = copiesNow()) }.logFailure("PlayerScreen", "settings.clearResumePosition")
        val next = episodes.next
        val autoplays = next != null && autoplayNext && !nextUpDismissed
        if (sleepAtTheEnd) {
            sleepAtTheEnd = false
            askStillWatching(s.playerStillSleepEnded, next.takeIf { autoplays }, ended = true)
            return@LaunchedEffect
        }
        if (next == null || !autoplays) {
            phase = Phase.Finished
            return@LaunchedEffect
        }
        if (StillWatching.askBeforeAutoplay(autoplayedInARow, idleMs, idleLimitMs)) {
            askStillWatching(beforeAutoplayWhy(), next, ended = true)
            return@LaunchedEffect
        }
        // The card already counted the last half minute down; a second countdown would be a wait for nothing.
        if (nextUpShown) {
            autoplay(next)
            return@LaunchedEffect
        }
        for (second in AUTOPLAY_COUNTDOWN_SEC downTo 1) {
            phase = Phase.Countdown(next, second)
            delay(1_000)
            // Cancel and Play now on the sheet end the countdown: the end has not changed, so
            // nothing else stops this loop from bringing it back and moving on regardless.
            if (phase != Phase.Countdown(next, second)) return@LaunchedEffect
        }
        autoplay(next)
    }

    // A read that failed left no next video: asked once more near the end and once at the end. Nothing
    // waits for it, and an answer after the end only adds the button. Play all and Repeat are left alone.
    val askPoint by remember(liveStatus) {
        derivedStateOf { liveStatus.value.let { it.durationMs > 0 && it.durationMs - it.positionMs <= ASK_AGAIN_LEAD_MS } }
    }
    LaunchedEffect(current.item.id, episodesRead, askPoint, status.ended) {
        if (!episodesRead || !(askPoint || status.ended)) return@LaunchedEffect
        if (current.playsAll || repeatVideo || episodes.next != null || !episodes.unread) return@LaunchedEffect
        val again = runCatchingCancellable { current.episodes() }.getOrNull() ?: return@LaunchedEffect
        val merged = episodes.askedAgain(again)
        episodes = merged
        val named = runCatchingCancellable {
            kotlinx.coroutines.withContext(Dispatchers.IO) { EpisodeNames.named(merged, current.item, OnlineMetadata.current) }
        }.getOrDefault(merged)
        if (named != merged) episodes = named
    }

    // The sleep timer running out, and two hours of playback without a press. Idle time is
    // counted while playing only, so a video left paused overnight does not ask in the morning.
    LaunchedEffect(Unit) {
        while (true) {
            delay(STILL_WATCHING_TICK_MS)
            if (phase is Phase.StillWatching) continue
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                sleepAt = 0L
                askStillWatching(s.playerStillSleepPaused, next = null, ended = phase == Phase.Finished)
                continue
            }
            if (phase == Phase.Playing && engine.state.value.playing) {
                idleMs += STILL_WATCHING_TICK_MS
                val now = engine.state.value
                // Put off to the end while one is in sight: the count stays, for the end to read.
                if (StillWatching.askAfterIdle(
                        idleMs,
                        leftMs = StillWatching.leftMs(now.durationMs, now.positionMs),
                        repeats = repeatVideo || abLoop?.complete == true,
                        limitMs = idleLimitMs,
                    )
                ) {
                    idleMs = 0L
                    askStillWatching(idleWhy(), next = null, ended = false)
                }
            }
        }
    }

    // The card comes up in the last half minute, or where the closing credits begin when the skip
    // times know that and it is earlier: once the credits roll, the next episode is the offer.
    val creditsAt = SkipSegments.creditsStart(skips, status.durationMs)
    val nextUpLead = maxOf(NEXT_UP_LEAD_MS, creditsAt?.let { status.durationMs - it } ?: 0L)
    // What the clock decides, each derived from the live position so the body hears of it only
    // when the answer changes, not on every tick.
    val nearEnd by remember(liveStatus, nextUpLead) {
        derivedStateOf { liveStatus.value.let { it.durationMs - it.positionMs } in 1..nextUpLead }
    }
    val pastLead by remember(liveStatus, nextUpLead) {
        derivedStateOf { liveStatus.value.let { it.durationMs - it.positionMs } > nextUpLead }
    }
    nextUpVisible = phase == Phase.Playing && next != null && autoplayNext && !nextUpDismissed && !repeatVideo &&
        status.durationMs > 0 && nearEnd
    LaunchedEffect(nextUpVisible) { if (nextUpVisible) nextUpShown = true }
    LaunchedEffect(pastLead) { if (pastLead) nextUpShown = false }
    // Credits timed to start well before the last half minute: the card counts [CREDITS_COUNTDOWN_MS]
    // down from where they begin and then moves on, rather than counting through every name.
    val earlyCredits = creditsAt != null && status.durationMs - creditsAt > NEXT_UP_LEAD_MS
    // The countdown in whole seconds, the unit the card shows, so it changes once a second.
    nextUpSecondsState = remember(liveStatus, earlyCredits, creditsAt) {
        derivedStateOf {
            val now = liveStatus.value
            val inMs = if (earlyCredits) creditsAt!! + CREDITS_COUNTDOWN_MS - now.positionMs else now.durationMs - now.positionMs
            if (inMs <= 0) 0 else ((inMs + 999) / 1000).toInt()
        }
    }
    LaunchedEffect(earlyCredits && nextUpVisible && nextUpSeconds <= 0) {
        if (!(earlyCredits && nextUpVisible && nextUpSeconds <= 0) || next == null) return@LaunchedEffect
        recordWatched(current, status.durationMs, manual = false)
        val _ = runCatchingCancellable { settings.clearResumePosition(item.chatId, item.messageId, item, owner = accountOwner, copies = copiesNow()) }.logFailure("PlayerScreen", "settings.clearResumePosition")
        if (StillWatching.askBeforeAutoplay(autoplayedInARow, idleMs, idleLimitMs)) {
            askStillWatching(beforeAutoplayWhy(), next, ended = true)
        } else {
            autoplay(next)
        }
    }

    // A few times a second, from the live position: what the pill offers (a button, or the count of a
    // stretch set to skip by itself), and the jump when the count runs out. Only the answer reaches
    // the body, so a position tick that changes nothing redraws nothing.
    val skipSuppressed by rememberUpdatedState(phase != Phase.Playing || nextUpVisible)
    val skipCardCovers by rememberUpdatedState(next != null)
    val skipNow by rememberUpdatedState(this::skipSegment)
    LaunchedEffect(skipCtl) {
        while (true) {
            delay(SKIP_TICK_MS)
            val live = liveStatus.value
            val offer = if (skipSuppressed || live.durationMs <= 0) {
                null
            } else {
                skipCtl.offer(live.positionMs, live.durationMs, live.playing, System.nanoTime() / 1_000_000L, skipped, skipCardCovers)
            }
            if (offer is SkipOffer.Fire) {
                skipOffer = offer
                skipNow()
            } else if (offer != skipOffer) {
                skipOffer = offer
            }
        }
    }

    // The subtitle look is one setting for every video: a change in Settings (or in the subtitle
    // menu, which writes the same setting) reaches the video playing now.
    LaunchedEffect(engine, settings) {
        settings.subtitleStyle.collect { style ->
            // A video with a look of its own (WP-29 "This video only") does not follow the shared one.
            if (!styleThisVideo && style != engine.state.value.subtitleStyle) engine.setSubtitleStyle(style)
        }
    }
}

/** The controls coming and going, the lock's button and the keyboard's route (HX1 split, same order). */
@Composable
@NonRestartableComposable
private fun PlayerSession.Controls() {
    // ---- controls and cursor -----------------------------------------------------------------

    val menusOpen = menu != null || showShortcuts
    // "Hide the controls after" is the phone's setting, shared: zero keeps them up while playing.
    // The big screen gets the television's own default until the viewer chooses (WP-47).
    val bigScreenNow = com.tmplayer.desktop.ui.BigScreen.on
    val hideAfterMs by remember(settings, bigScreenNow) { settings.touchPrefs.map { it.timeoutFor(bigScreenNow) } }
        .collectAsState(initial = TouchPrefs().timeoutFor(bigScreenNow))
    // The phone's "Hold to speed up", shared with it: 0 is off.
    holdSpeedState = remember(settings) { settings.touchPrefs.map { it.holdSpeed } }
        .collectAsState(initial = TouchPrefs.HOLD_DEFAULT)
    // A pause, from anywhere (a click, a key, a media key or the system's media controls), puts
    // the controls up for as long as it lasts; the resume keeps them up for the button to turn back
    // into pause, then lets them go, sooner when they were down before the pause (PauseControls).
    var wasPlaying by remember { mutableStateOf(status.playing) }
    var downBeforePause by remember { mutableStateOf(false) }
    LaunchedEffect(status.playing) {
        if (status.playing == wasPlaying) return@LaunchedEffect
        wasPlaying = status.playing
        if (!status.playing) {
            downBeforePause = !controlsUp
            quickHide = false
        } else {
            quickHide = downBeforePause
            downBeforePause = false
        }
        controlsUp = true
        activity = System.nanoTime()
    }
    LaunchedEffect(activity, status.playing, menusOpen, overControls, phase, hideAfterMs) {
        if (!status.playing || menusOpen || overControls || phase != Phase.Playing) return@LaunchedEffect
        val after = PauseControls.hideAfterResumeMs(hideAfterMs, quickHide)
        if (after <= 0L) return@LaunchedEffect
        delay(after)
        controlsUp = false
    }
    showControls = phase == Phase.Playing && !screenLocked && (controlsUp || !status.playing || menusOpen)

    // The controls going away under a remote that was on one of them: the keys go back to the
    // picture, or they would reach nothing until a click.
    LaunchedEffect(showControls) {
        if (!showControls && !keysOnPlayer && com.tmplayer.desktop.ui.BigScreen.on) refocus()
    }

    dispatchNowState = rememberUpdatedState(this::dispatch)
    skipNowState = rememberUpdatedState(this::skipEpisode)
    val hasPrevious = episodes.previous != null
    val hasNext = episodes.next != null
    LaunchedEffect(hasPrevious, hasNext) {
        onEpisodeControls(EpisodeControls(hasPrevious, hasNext) { skipNowState.value(it) })
    }
    wheelSeeksNowState = rememberUpdatedState(desktop.wheelSeeks)

    // The Unlock button: up on each move, click or key, and gone a moment after the last, but
    // never while Enter is held toward an unlock.
    LaunchedEffect(screenLocked, unlockWanted, unlockHold) {
        showUnlock = screenLocked
        if (!screenLocked || unlockHold != null) return@LaunchedEffect
        delay(PlayerLock.SHOW_MS)
        showUnlock = false
    }
    LaunchedEffect(screenLocked) { onLockedChanged(screenLocked) }
    playerKeyNowState = rememberUpdatedState(this::playerKey)
    // A sheet or a menu that takes typing or holds the keyboard itself: the window leaves its keys alone.
    val typingUp = notePrompt != null || timePrompt || showOnline || menu != null || listPicking != null
    val typingUpNow by rememberUpdatedState(typingUp)
    val sheetUpNow by rememberUpdatedState(showEpisodes || showShortcuts || showDetails)
    LaunchedEffect(Unit) { refocus() }
    DisposableEffect(Unit) {
        val route = PlayerKeyRoute.Route(
            handle = { playerKeyNow(it) },
            focusInside = { focusInside },
            typing = { typingUpNow },
            refocus = { if (!sheetUpNow) refocus() },
        )
        PlayerKeyRoute.open(route)
        onDispose { PlayerKeyRoute.close(route) }
    }
}

/** What the player draws: the picture, the controls and every card, sheet and dialog over them (HX1 split). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
@NonRestartableComposable
private fun PlayerSession.Body(modifier: Modifier) {
    // ---- layout ------------------------------------------------------------------------------

    // The newest session, for the callbacks the parts are handed (see PictureLayer and the rest).
    val latest = rememberUpdatedState(this)
    PlayerTheme {
        Box(
            modifier
                .fillMaxSize()
                .background(backdrop)
                .onPreviewKeyEvent { playerKeyNow(it) }
                .onFocusChanged {
                    keysOnPlayer = it.isFocused || !it.hasFocus
                    focusInside = it.hasFocus
                }
                .focusRequester(focus)
                .focusable()
                .onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { event ->
                    // Only a move the viewer made: Compose also sends a move, at the same place,
                    // when what lies under a resting pointer changes, and taking that for the
                    // viewer kept the controls up for good (and, on Compose 1.13, never idle).
                    val at = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                    if (at == lastPointer) return@onPointerEvent
                    lastPointer = at
                    poke()
                }
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) {
                    navByKeyboard = false
                    noteInput()
                }
                .onPointerEvent(PointerEventType.Enter, PointerEventPass.Initial) { poke() }
                .onPointerEvent(PointerEventType.Exit, PointerEventPass.Initial) {
                    if (status.playing && menu == null) controlsUp = false
                }
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    noteInput()
                    if (phase != Phase.Playing || screenLocked) return@onPointerEvent
                    // A wheel over a sheet, or one a list inside has scrolled with, is the sheet's,
                    // not the volume's under it as well.
                    if (showEpisodes || showShortcuts || showOnline || menu?.panel == true || event.changes.any { it.isConsumed }) return@onPointerEvent
                    val delta = event.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                    // Ctrl (or Cmd on a Mac) with the wheel zooms around the pointer, as a browser
                    // and VLC do; a touchpad's pinch on Windows comes as the same event.
                    val mods = event.keyboardModifiers
                    if (mods.pointerCtrl || (mac && mods.pointerMeta)) {
                        zoomStep(-delta.y, event.changes.firstOrNull()?.position)
                        return@onPointerEvent
                    }
                    // Counted into whole steps (WP-48): a trackpad swipe is dozens of small deltas.
                    val at = event.changes.firstOrNull()?.uptimeMillis ?: System.currentTimeMillis()
                    SeekMath.wheelActions(wheelStepper, delta.x, delta.y, event.keyboardModifiers.pointerShift, wheelSeeksNow, at)
                        .forEach(dispatchNow)
                }
                // Hidden with the controls only while a video plays: the loading, end and error
                // sheets have no controls to bring it back with, and the sheets are for the mouse.
                .pointerHoverIcon(
                    if (phase == Phase.Playing && !showControls && menu == null && !showEpisodes && !showOnline && !(screenLocked && showUnlock)) {
                        blankCursor
                    } else {
                        PointerIcon.Default
                    },
                )
                .subtitleDropTarget(onDrop = this::loadSubtitle, onRefused = { showFlash(Flash.Kind.Text, it) })
                .onSizeChanged { videoBox = it },
        ) {
            PictureLayer(latest)

            // The show's name, with the episode under it ("S01E04  ·  The Lighthouse") and the chat.
            val parsed = remember(item) { SeriesShelf.episodeOf(item) }
            val episode = episodes.current
            val title = (episode?.show ?: parsed.title).ifBlank { parsed.title }.ifBlank { item.title }
            val subtitle = listOfNotNull(
                episode?.label,
                current.chatTitle.takeIf { it.isNotBlank() },
            ).joinToString("  ·  ")
            castTitle[0] = com.tmplayer.desktop.cast.CastTitle(title, subtitle)
            val titleLine = rememberPlayerTitle(item, episode)

            // The first run's one line about the keys (WP-47), through the hint registry: shown with
            // the controls, once, and never again (a first run only, as the registry allows a hint
            // during playback). The big screen has a remote, not a keyboard.
            if (!com.tmplayer.desktop.ui.BigScreen.on) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 112.dp)) {
                    com.tmplayer.ui.components.OneTimeHint(
                        settings,
                        com.tmplayer.data.HintIds.PLAYER_KEYS,
                        label = s.playerFirstKeysHint,
                        visible = showControls,
                        inPlayback = true,
                        style = com.tmplayer.ui.components.HintStyle.Bubble,
                    )
                }
            }

            OverlayLayer(latest, titleLine.text, subtitle)
            CardsLayer(latest)
            SheetsLayer(latest, title, subtitle)
            DialogsLayer(latest)
        }
    }
}

/** The keyboard back on the picture after a fullscreen change or a return to the window (HX1 split). */
@Composable
@NonRestartableComposable
private fun PlayerSession.Refocus() {
    LaunchedEffect(Unit) { refocus() }
    // Going in or out of fullscreen, or back in the window: see keysBack.
    LaunchedEffect(fullscreen) {
        delay(FULLSCREEN_SETTLE_MS)
        keysBack()
    }
    // Back in the window (alt tab, a click on the title bar): the keys are the player's again.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (windowFocused) keysBack()
    }
}

/** How long a fullscreen change is given to land before the player takes the keyboard back. */
private const val FULLSCREEN_SETTLE_MS = 300L

/** Whether [item] came from a message, which is what the Watched list is keyed by. */
internal fun hasMessage(item: MediaItem): Boolean = item.chatId != 0L && item.messageId != 0L

/**
 * remember(item.chatId, item.messageId) in a frame of its own. PlayerScreen had well over a hundred
 * local slots before it was split into stages, and ProGuard, which computes the release build's stack map frames again, tracks
 * liveness for the first 64 only: three such remembers in a row put their longs in slots 71 to 75,
 * the compiler reused 72 for the next pair, and ProGuard still wrote 71 as a long, so the release
 * PlayerScreenKt failed the verifier and the player could not open (verifyReleaseClasses, as HX1
 * was for SeriesKt). Not inline on purpose.
 */
@Composable
private fun <T> rememberForMessage(item: MediaItem, calculation: () -> T): T =
    remember(item.chatId, item.messageId) { calculation() }

/**
 * The tracks and speed as they stand, counted the way a [ResumeState] counts them: each track's
 * place among mpv's tracks of its kind. Subtitles none of which is selected are stored as off.
 */
internal fun resumeState(tracks: List<MediaTrack>, speed: Float): ResumeState {
    val audio = tracks.filter { it.type == TrackType.Audio }
    val subs = tracks.filter { it.type == TrackType.Subtitle }
    val a = audio.indexOfFirst { it.selected }
    val s = subs.indexOfFirst { it.selected }
    return ResumeState(
        audioTrack = a.takeIf { it >= 0 },
        audioLanguage = audio.getOrNull(a)?.language,
        subtitleTrack = when {
            s >= 0 -> s
            subs.isNotEmpty() -> ResumeState.SUBTITLES_OFF
            else -> null
        },
        subtitleLanguage = subs.getOrNull(s)?.language,
        speed = speed,
    )
}

/** What is filed under one series for the track choice: the parsed name, or the video's own. */
internal fun seriesKeyOf(item: MediaItem): String {
    val name = item.fileName.ifBlank { item.title }
    return MediaName.parse(name).title.ifBlank { name }
}

/** The episodes either side of the video, and [skip], which takes Next or Previous episode. */
class EpisodeControls(val previous: Boolean = false, val next: Boolean = false, val skip: (PlayerAction) -> Unit = {})

/** The kind of press [MediaKeyEcho] files a Next or Previous episode under; null for anything else. */
private fun echoPressOf(action: PlayerAction): MediaKeyEcho.Press? = when (action) {
    PlayerAction.NextEpisode -> MediaKeyEcho.Press.Next
    PlayerAction.PreviousEpisode -> MediaKeyEcho.Press.Previous
    else -> null
}

/** Actions that still mean something while the loading or error sheet is up. */
private val OUTSIDE_PLAYBACK = setOf(
    PlayerAction.Back,
    PlayerAction.Quit,
    PlayerAction.ToggleFullscreen,
    PlayerAction.ExitFullscreen,
    PlayerAction.ShortcutSheet,
)

/**
 * The player's theme: the app's own dark scheme whatever the window is in, because a picture is
 * watched in the dark. The same palette as the phone's and the television's player menus, rather
 * than the grey and the stock blue the desktop player used to carry on its own.
 */
@Composable
internal fun PlayerTheme(content: @Composable () -> Unit) = TmMaterialTheme(dark = true, content = content)

private const val RESUME_TICK_MS = 10_000L

/** How long a subtitle a download brought waits for the track list before it goes by an empty one. */
private const val TRACKS_WAIT_MS = 5_000L

/** How long the opening waits for the message to be read again before it picks a copy (CP80). */
private const val POST_READ_MS = 2_500L

/** What mpv waits for in its cache before it plays (its initial `cache-pause-wait`), as the loader's buffer. */
private const val MPV_START_BUFFER_MS = 250L

/** Minimum difference and maximum playhead drift for an async remote resume pull to seek after open. */
internal const val RESUME_SYNC_SLACK_MS = 10_000L

internal fun shouldApplyPulledResume(
    localSavedMs: Long,
    openedAtMs: Long,
    pulledMs: Long,
    currentPositionMs: Long,
    userSeeked: Boolean,
    opened: Boolean,
    playingPhase: Boolean,
): Boolean {
    if (!opened || !playingPhase || userSeeked || pulledMs <= 0L) return false
    if (kotlin.math.abs(pulledMs - localSavedMs) <= RESUME_SYNC_SLACK_MS) return false
    return kotlin.math.abs(currentPositionMs - openedAtMs) <= RESUME_SYNC_SLACK_MS
}

/** The hover frame asked of the preview decoder: the 240 dp card at 2x. */
/** A position that moves by more than this between two looks (half a second apart) is a seek that landed. */
private const val SEEK_JUMP_MS = 5_000L

private const val FRAME_WIDTH_PX = 480
private const val FRAME_HEIGHT_PX = 270
private const val NEXT_UP_LEAD_MS = 30_000L

/** How long before the end an unread episode answer is asked again. */
private const val ASK_AGAIN_LEAD_MS = 60_000L

/** How long the card counts down from the start of timed credits before the next episode. */
private const val CREDITS_COUNTDOWN_MS = 15_000L

/** Credits or an ending that roll until the file ends: what [SkipSegments.creditsStart] reads. */
private fun isClosing(segment: SkipSegment, durationMs: Long): Boolean =
    (segment.kind == SkipKind.Credits || segment.kind == SkipKind.Ending) && segment.runsToEnd(durationMs)
private const val AUTOPLAY_COUNTDOWN_SEC = 8

/** How long a failure waits for the window to say its renderer changed, which explains it. */
private const val RENDERER_SETTLE_MS = 500L
private const val SEEK_RUN_MS = 1_000L
private const val STILL_WATCHING_TICK_MS = 5_000L

/** How often the skip pill looks at the playhead: a countdown of whole seconds needs no more. */
private const val SKIP_TICK_MS = 250L

/**
 * Two statuses are the same to the player screen's body when only the clock moved: the position
 * and the buffer's end are read live, by the time label, the bar and the values derived from them.
 */
private object SteadyStatus : androidx.compose.runtime.SnapshotMutationPolicy<PlaybackStatus> {
    override fun equivalent(a: PlaybackStatus, b: PlaybackStatus): Boolean =
        a.copy(positionMs = 0, bufferedMs = 0) == b.copy(positionMs = 0, bufferedMs = 0)
}
