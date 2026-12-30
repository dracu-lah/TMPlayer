package com.tmplayer.desktop.player

import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import com.tmplayer.player.HoldRail
import com.tmplayer.player.TouchPrefs
import com.tmplayer.ui.browse.copyHeading
import com.tmplayer.ui.browse.copyDetail
import com.tmplayer.data.copyQuality
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.CopyHandoff
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.ui.graphics.TransformOrigin
import com.tmplayer.data.Effects
import com.tmplayer.ui.components.SwapIcon
import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import com.tmplayer.desktop.ui.WindowControls
import com.tmplayer.desktop.ui.windowDrag
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import com.tmplayer.desktop.os.OsInfo
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Strings
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.components.videoGlass
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.scrimDismiss
import com.tmplayer.ui.components.swallowClicks
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.Bookmark
import com.tmplayer.data.MediaItem
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipSegment
import com.tmplayer.online.SkipSource
import com.tmplayer.data.EpisodeNeighbours
import com.tmplayer.player.PlaybackSpeed
import com.tmplayer.player.Stereo3d
import com.tmplayer.player.SleepTimer
import com.tmplayer.player.SubtitlePosition
import com.tmplayer.player.SubtitleSize
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.VideoScale
import com.tmplayer.player.VolumeWarning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.tmplayer.ui.components.tipFadeIn
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressTextButton

/** A title line that ends in its year ([com.tmplayer.data.TitleLine]). */
private val ENDS_IN_YEAR = Regex("""\(\d{4}\)$""")

/** What a menu entry asks for, beyond the plain [PlayerAction]s. */
/**
 * The copies of the video playing ([copies], itself among them) and which is playing, for the
 * menu's Copies page. Handed down as a local: the menu is opened from five places in the overlay.
 */
internal data class PlayerCopies(
    val copies: List<MediaItem> = emptyList(),
    val playing: String = "",
    /** Telegram's lighter copies of the upload playing (CP80), and the one playing (0 the upload). */
    val qualities: List<com.tmplayer.data.TelegramQuality> = emptyList(),
    val playingQuality: Int = 0,
    /** Why a Telegram copy plays in place of the upload, or null. */
    val note: String? = null,
    /** The quality read off the decoded picture, so the labels are drawn again once it is known. */
    val picture: String? = null,
)

internal val LocalPlayerCopies = androidx.compose.runtime.staticCompositionLocalOf { PlayerCopies() }

/** The subtitle files found in this video's chat, for the Subtitles menu's In this chat page (EG-F48). */
internal val LocalChatSubtitles = androidx.compose.runtime.staticCompositionLocalOf { emptyList<com.tmplayer.player.ChatSubtitles.Hit>() }

internal sealed interface MenuAction {
    data class Do(val action: PlayerAction) : MenuAction

    /** Another copy of the video, played from the same moment. */
    data class SwitchCopy(val copy: MediaItem) : MenuAction

    /** Forgets the intro this video was marked with. */
    data object RemoveIntroMark : MenuAction

    /** Telegram's copy of that height in place of the upload, or the upload for 0 (CP80). */
    data class SwitchQuality(val height: Int) : MenuAction
    data class Track(val type: TrackType, val track: MediaTrack?) : MenuAction
    data class Speed(val speed: Float) : MenuAction
    data class Shape(val scale: VideoScale) : MenuAction

    /** Rotate picture's next quarter turn clockwise (#34); the menu stays open for the next. */
    data object RotatePicture : MenuAction
    data object ToggleDownmix : MenuAction

    /** Force software decoding from the player (WP-25): mpv's `hwdec` in place, remembered for this video only. */
    data object ToggleSoftwareDecoding : MenuAction


    /** Report stutter (WP-25): what the decoder saw goes into Send logs, and as a report with crash reporting on. */
    data object ReportStutter : MenuAction
    data object ToggleVolumeBoost : MenuAction
    data object ToggleNightMode : MenuAction

    /** Repeat this video on or off (EG-F52); the menu stays open. */
    data object ToggleRepeatVideo : MenuAction

    /** A new 3D video choice, applied with the page left open for the next. */
    data class Stereo(val stereo: Stereo3d) : MenuAction

    /** Minutes from now, [SleepTimer.END_OF_VIDEO], or null to turn the timer off. */
    data class Sleep(val minutes: Int?) : MenuAction

    /** The Chapters page's pick (WP-26): play from the start of the chapter at [startMs]. */
    data class Chapter(val startMs: Long) : MenuAction

    /** One step later (1) or earlier (-1), or 0 for back in step. The menu stays open for more. */
    data class SubtitleDelay(val direction: Int) : MenuAction
    data class AudioDelay(val direction: Int) : MenuAction

    /** A new subtitle look, previewed on the picture while the menu stays open. */
    data class SubtitleLook(val style: SubtitleStyle) : MenuAction

    /** "This video only" (WP-29): the look in force becomes this video's own, or this video follows every video again. */
    data class SubtitleThisVideo(val on: Boolean) : MenuAction
    data class SoundEverywhere(val on: Boolean) : MenuAction
    data object StartOver : MenuAction

    /** Locks the player against the mouse, the touchpad, the touch screen and the keyboard. */
    data object LockScreen : MenuAction
    data object ToggleIgnoreClicks : MenuAction
    data object CopyLink : MenuAction
    data object Download : MenuAction
    data object OpenElsewhere : MenuAction
    data object Details : MenuAction
    data object Shortcuts : MenuAction
    data object ToggleWatched : MenuAction

    /** "Add to a list" (HX43): the player opens the lists' picker over the picture. */
    data object AddToList : MenuAction

    /** The subtitle menu's "Search online", in a build with the OpenSubtitles key. */
    data object SearchOnline : MenuAction

    /** A file posted in the video's chat, from the In this chat page. */
    data class ChatSubtitle(val hit: com.tmplayer.player.ChatSubtitles.Hit) : MenuAction

    /** MSone's search, on a device where it was switched on by hand while MSone is being set up. */
    data object SearchMsone : MenuAction

    /** The viewer's own SubMaker: ready subtitles and AI translations. */
    data object SearchSubMaker : MenuAction

    /** A subtitle file from the disk, through the system's file dialog; dropping one does the same. */
    data object LoadSubtitleFile : MenuAction

    /** The moment playing as a bookmark; the player asks for its note. */
    data object AddBookmark : MenuAction
    data class JumpTo(val bookmark: Bookmark) : MenuAction
    data class EditBookmark(val bookmark: Bookmark) : MenuAction
    data class DeleteBookmark(val bookmark: Bookmark) : MenuAction
}

/**
 * The scrims behind the top bar and the bottom cluster, the Android player's
 * bg_controls_scrim_top and bg_controls_scrim_bottom: 160 dp from 70 per cent black at the top
 * edge, 260 dp to 80 per cent at the bottom. Five stops on an eased curve rather than a straight
 * ramp, so the fade has no line to see, and the band the text sits in (the title, the times) still
 * holds 60 per cent or more, where white text keeps AA contrast on a white frame.
 */
private val TopScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.70f),
    0.25f to Color.Black.copy(alpha = 0.64f),
    0.5f to Color.Black.copy(alpha = 0.45f),
    0.75f to Color.Black.copy(alpha = 0.18f),
    1f to Color.Transparent,
)
private val BottomScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.25f to Color.Black.copy(alpha = 0.28f),
    0.5f to Color.Black.copy(alpha = 0.60f),
    0.75f to Color.Black.copy(alpha = 0.74f),
    1f to Color.Black.copy(alpha = 0.80f),
)
private val TopScrimHeight = 160.dp
private val BottomScrimHeight = 260.dp

/** The times and the line under the title: white at 72 per cent, as text on art is everywhere. */
private val OnArtMuted = Color.White.copy(alpha = 0.72f)

/** How the controls arrive and leave: in a touch slower than out, the way Nuvio's do. */

/**
 * The player's tonal surface, the Android player's player_tonal: a near-black surface container let
 * partly through, under small text (chips, flashes). The buttons are glass ([videoGlass]).
 */
internal val PlayerTonal = Color(0xB3101014)
private val OnPlayerTonal = Color(0xF2FFFFFF)

/** The A-B repeat on the timebar: amber, apart from the played blue and the buffered grey. */
private val LoopColor = Color(0xFFFFC107)

/** A bookmark's tick on the timebar: near white, so it reads over the played run and the rest alike. */
private val BookmarkColor = Color(0xE6FFFFFF)

/**
 * The picture itself as a click target (B2.3): a single click plays or pauses 300 ms after the
 * button comes up, so a double click (fullscreen) does not flicker the picture first; holding the
 * left button down past [HoldRail.ARM_MOUSE_MS] plays fast until it is let go ([onHold], the
 * phone's "Hold to speed up"), and moving it up or down meanwhile steps the speed rail
 * ([onHoldSlide]); a hold is no click; right click opens the More options panel; the mouse's back button
 * goes back. While the picture is zoomed ([canPan]) a left drag past the touch slop moves it
 * ([onPan]) and is neither a click nor a hold; a press that stays put still clicks, holds and
 * double clicks as ever.
 */
@Composable
internal fun BoxScope.VideoGestures(
    onClick: () -> Unit,
    onDoubleClick: () -> Unit,
    onRightClick: (Offset) -> Unit,
    onMouseBack: () -> Unit,
    scope: CoroutineScope,
    /** True as a hold starts, false as it ends. */
    onHold: (Boolean) -> Unit = {},
    /** While a hold is down: how far the pointer is above where the hold began, in dp (the speed rail). */
    onHoldSlide: (Float) -> Unit = {},
    /** Whether a drag moves the picture now: only while it is zoomed. */
    canPan: () -> Boolean = { false },
    /** A drag's step on the zoomed picture, in pixels. */
    onPan: (Offset) -> Unit = {},
    /** The drag has gone past the slop, before its first step. */
    onPanStart: () -> Unit = {},
) {
    val click by rememberUpdatedState(onClick)
    val panNow by rememberUpdatedState(canPan)
    val pan by rememberUpdatedState(onPan)
    val panStart by rememberUpdatedState(onPanStart)
    val double by rememberUpdatedState(onDoubleClick)
    val right by rememberUpdatedState(onRightClick)
    val back by rememberUpdatedState(onMouseBack)
    val hold by rememberUpdatedState(onHold)
    val holdSlide by rememberUpdatedState(onHoldSlide)
    var pending by remember { mutableStateOf<Job?>(null) }
    Box(
        Modifier.matchParentSize().testTag("video").pointerInput(Unit) {
            awaitPointerEventScope {
                // The left press under way: its hold timer, whether the hold began, and whether it
                // was a double click's second press, which leaves nothing for its release to do.
                var holdTimer: Job? = null
                var holding = false
                var doubled = false
                var down = false
                // Where the left press went down and where the drag has reached; dragging once
                // it has gone past the slop on a zoomed picture.
                var pressedAt = Offset.Zero
                var lastAt = Offset.Zero
                var dragging = false
                // Where the pointer is now, and where it was when the hold began (the rail's zero).
                var pointerAt = Offset.Zero
                var holdFrom = Offset.Zero
                while (true) {
                    val event = awaitPointerEvent()
                    when (event.type) {
                        PointerEventType.Move -> {
                            val at = event.changes.firstOrNull()?.position ?: continue
                            pointerAt = at
                            if (down && holding && event.buttons.isPrimaryPressed) {
                                holdSlide((holdFrom.y - at.y) / density)
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (!down || holding || doubled || !event.buttons.isPrimaryPressed) continue
                            if (!dragging) {
                                if (!panNow() || (at - pressedAt).getDistance() < viewConfiguration.touchSlop) continue
                                dragging = true
                                holdTimer?.cancel()
                                holdTimer = null
                                lastAt = pressedAt
                                panStart()
                            }
                            pan(at - lastAt)
                            lastAt = at
                        }
                        PointerEventType.Press -> {
                            val at = event.changes.firstOrNull()?.position ?: Offset.Zero
                            when {
                                event.buttons.isSecondaryPressed -> right(at)
                                event.buttons.isBackPressed -> back()
                                event.buttons.isPrimaryPressed && !down -> {
                                    down = true
                                    pressedAt = at
                                    pointerAt = at
                                    dragging = false
                                    val waiting = pending
                                    if (waiting != null && waiting.isActive) {
                                        waiting.cancel()
                                        pending = null
                                        doubled = true
                                        double()
                                    } else {
                                        holdTimer = scope.launch {
                                            delay(HoldRail.ARM_MOUSE_MS)
                                            holding = true
                                            holdFrom = pointerAt
                                            hold(true)
                                        }
                                    }
                                }
                            }
                        }
                        PointerEventType.Release -> if (down && !event.buttons.isPrimaryPressed) {
                            down = false
                            holdTimer?.cancel()
                            holdTimer = null
                            when {
                                doubled -> doubled = false
                                // A drag that moved the picture is not a click as well.
                                dragging -> dragging = false
                                holding -> {
                                    holding = false
                                    hold(false)
                                }
                                else -> pending = scope.launch {
                                    delay(DOUBLE_CLICK_WAIT_MS)
                                    pending = null
                                    click()
                                }
                            }
                        }
                        else -> continue
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        },
    )
}

/**
 * The longest gap between two presses that is a double click (WP-47): the system's own
 * `awt.multiClickInterval` where it says one (Windows' double click time, a slow one set for a
 * tremor), never under 300 ms, and no more than a second so a single click is not held back long.
 * [read] is the desktop property, a parameter so a test can hand in its own.
 */
internal fun doubleClickMs(read: () -> Any? = { java.awt.Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") }): Long {
    val system = runCatching { (read() as? Number)?.toLong() }.getOrNull() ?: return DOUBLE_CLICK_MS
    return system.coerceIn(DOUBLE_CLICK_MS, 1_000L)
}

private const val DOUBLE_CLICK_MS = 300L
private val DOUBLE_CLICK_WAIT_MS: Long by lazy { doubleClickMs() }


@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BoxScope.PlayerOverlay(
    visible: Boolean,
    status: PlaybackStatus,
    /**
     * The live position and the buffer's end, read only by the time row and the bar, so the clock
     * recomposes those and not the overlay; [status]'s own pair is the fixtures' default.
     */
    positionMs: () -> Long = { status.positionMs },
    bufferedMs: () -> Long = { status.bufferedMs },
    title: String,
    subtitle: String,
    episodes: Episodes,
    tracks: List<MediaTrack>,
    downloaded: Float?,
    /** Whether [downloaded] counts a real download ("Downloaded") or the watch cache ("Caching"). */
    isDownload: Boolean = false,
    showRemaining: Boolean,
    fullscreen: Boolean,
    menu: MenuAt?,
    ignoreClicks: Boolean,
    miniPlayerAvailable: Boolean,
    alwaysOnTopAvailable: Boolean,
    fromTelegram: Boolean,
    /** Whether Save to Downloads and Open in another app are offered; see [PlayerMedia.savable]. */
    savable: Boolean = true,
    /** "Mark as watched" or "Mark as unwatched" for the menu, or null to leave the line out. */
    watchedLabel: String? = null,
    /** Whether the menu offers "Add to a list": a video from a message, with the lists' store at hand. */
    addToList: Boolean = false,
    /** "This video only" for the subtitle look (WP-29): null where the video has nowhere to keep one, else whether it is on. */
    subtitleThisVideo: Boolean? = null,
    /** Whether this video's sound delay is the one every video uses. */
    soundEverywhere: Boolean = false,
    /** A running sleep timer as the menu reads it ("25 minutes left"), or null for none. */
    sleepTimer: String? = null,
    /** The A-B repeat as marked so far, drawn on the timebar and named above it; null for none. */
    loop: AbLoop? = null,
    /** Whether Repeat this video is on, or null where the menu has no such line. */
    repeatVideo: Boolean? = null,
    /** The label of "Mark this as the intro" (an episode only), or null for no such line. */
    markIntro: String? = null,
    /** Whether "Remove my intro mark" is offered: this video has one. */
    removeIntro: Boolean = false,
    /** This video's bookmarks for the menu and the timebar; null where the video can have none. */
    bookmarks: List<Bookmark>? = null,
    onHoverControls: (Boolean) -> Unit,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onEpisode: (MediaItem) -> Unit,
    onToggleRemaining: () -> Unit,
    onVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onMiniPlayer: () -> Unit,
    onOpenMenu: (MenuAt) -> Unit,
    onCloseMenu: () -> Unit,
    onMenuAction: (MenuAction) -> Unit,
    /** Opens the episode list; null (a film, or before the chat has answered) leaves the button out. */
    onEpisodes: (() -> Unit)? = null,
    /** The Cast button and its device popover (CP73); null leaves it out. */
    castButton: (@Composable () -> Unit)? = null,
    /** The Subtitles button; false while a cast goes without subtitles ([com.tmplayer.cast.CAST_SUBTITLES]). */
    subtitlesButton: Boolean = true,
    /** The window is the mini player: only the controls that fit it ([MiniControls]). */
    mini: Boolean = false,
) {
    val s = LocalStrings.current
    // The More button, which the keyboard returns to as the panel it opened closes.
    val moreFocus = remember { FocusRequester() }
    val panelOpen = menu?.panel == true
    var openedFromMore by remember { mutableStateOf(false) }
    LaunchedEffect(panelOpen) {
        if (panelOpen) {
            openedFromMore = menu?.anchor == MenuAt.Anchor.Overflow
        } else if (openedFromMore) {
            openedFromMore = false
            // After the player's own refocus, which runs as the panel closes.
            androidx.compose.runtime.withFrameNanos { }
            if (visible) { val _ = runCatching { moreFocus.requestFocus() } }
        }
    }

    val motion = rememberMotion()
    val rise = with(LocalDensity.current) { PlayerMotion.ControlsRiseDp.dp.roundToPx() }
    val openMenu by rememberUpdatedState { onOpenMenu(MenuAt(MenuPage.Main, MenuAt.Anchor.Cursor)) }
    AnimatedVisibility(
        visible,
        Modifier.matchParentSize(),
        enter = PlayerMotion.fadeIn(Motion.Role.Part, motion),
        exit = PlayerMotion.fadeOut(Motion.Role.Part, motion),
    ) {
        Box(Modifier.fillMaxSize()) {
            // The 30 % tint over the whole picture, so white glyphs read on a bright frame.
            Box(Modifier.matchParentSize().background(Color(0x4D000000)))
            if (mini) {
                MiniControls(
                    status, positionMs, bufferedMs, episodes,
                    onExpand = onMiniPlayer, onClose = onBack, onTogglePlay, onEpisode, onSeekTo, onHoverControls,
                )
                return@Box
            }
            // The scrims, each a fixed reach from its edge whatever the bars hold.
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(TopScrimHeight).background(TopScrim))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(BottomScrimHeight).background(BottomScrim))

            // Top bar.
            // Windowed, the bar is the window's title bar too: its empty space moves the window, and
            // the window's own buttons end it (where the app draws them), fading out with the rest.
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .animateEnterExit(enter = PlayerMotion.barIn(motion, -rise), exit = PlayerMotion.barOut(motion, -rise))
                    .hoverReport(onHoverControls)
                    .menuOnRightClick { openMenu() }
                    .then(if (fullscreen) Modifier else Modifier.windowDrag())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Back alone in a glass circle, the other top actions in one glass card beside it, as
                // the phone's (design/player-glass). The title stands over the bar.
                OverlayButton(TmIcons.ArrowBack, s.playerBackHint, onBack, size = 44, tonal = true)
                Spacer(Modifier.width(12.dp))
                ControlsPill {
                    // One click opens the side panel at once; a second (or Esc) closes it.
                    OverlayButton(
                        TmIcons.MoreVert,
                        s.commonMore,
                        onClick = { if (panelOpen) onCloseMenu() else onOpenMenu(MenuAt(MenuPage.Main, MenuAt.Anchor.Overflow)) },
                        modifier = Modifier.focusRequester(moreFocus),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!fullscreen) WindowControls(onArt = true)
            }

            // The download chip, top right under the bar. Only for a download the viewer asked for: the
            // play cache's share read as buffering, and the seek bar shows it anyway.
            if (isDownload && downloaded != null && downloaded < 1f) {
                StatusText(
                    s.playerDownloadedChip(s.messages.formatter.percent(downloaded.toDouble())),
                    Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 16.dp),
                )
            }

            // Centre cluster: five fixed slots, Play and Pause always on the middle of the picture.
            val previous = episodes.previous
            val next = episodes.next
            PlayerTransport(
                status = status,
                previousHint = previous?.let { s.playerPreviousEpisodeHint(s.playerPreviousUp(episodes.labelFor(it))) },
                nextHint = next?.let { s.playerNextEpisodeHint(s.playerNextUp(episodes.labelFor(it))) },
                onPrevious = { previous?.let(onEpisode) },
                onNext = { next?.let(onEpisode) },
                onSkip = { deltaMs -> onMenuAction(MenuAction.Do(PlayerAction.SeekBy(deltaMs))) },
                onTogglePlay = onTogglePlay,
                modifier = Modifier.align(Alignment.Center).hoverReport(onHoverControls).menuOnRightClick { openMenu() },
            )

            // Bottom: times, bar, button row.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .animateEnterExit(enter = PlayerMotion.barIn(motion, rise), exit = PlayerMotion.barOut(motion, rise))
                    .hoverReport(onHoverControls)
                    .menuOnRightClick { openMenu() }
                    .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 16.dp),
            ) {
                // The name in two lines at the start over the bar, the second line (the chat, the
                // series) over the title, as the phone's (design/player-glass).
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = OnArtMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // A name too long for the line is cut in its middle when it ends in the year, which stays.
                Text(title, color = Color.White, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = if (ENDS_IN_YEAR.containsMatchIn(title)) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                TimesAndBar(positionMs, bufferedMs, status.durationMs, status.chapters, loop, bookmarks, showRemaining, onToggleRemaining, onSeekTo)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ControlsPill {
                        if (subtitlesButton) {
                            Box {
                                OverlayButton(TmIcons.Subtitles, s.playerSubtitlesHint, onClick = { onOpenMenu(MenuAt(MenuPage.Subtitles, MenuAt.Anchor.Subtitles)) })
                                if (menu?.anchor == MenuAt.Anchor.Subtitles) {
                                    PlayerMenu(menu, status, tracks, fullscreen, ignoreClicks, miniPlayerAvailable, alwaysOnTopAvailable, fromTelegram, savable, watchedLabel, sleepTimer, bookmarks, loop, onOpenMenu, onCloseMenu, onMenuAction, repeatVideo = repeatVideo, markIntro = markIntro, removeIntro = removeIntro, addToList = addToList, subtitleThisVideo = subtitleThisVideo, soundEverywhere = soundEverywhere)
                                }
                            }
                        }
                        Box {
                            OverlayButton(TmIcons.Audio, s.playerAudioHint, onClick = { onOpenMenu(MenuAt(MenuPage.Audio, MenuAt.Anchor.Audio)) })
                            if (menu?.anchor == MenuAt.Anchor.Audio) {
                                PlayerMenu(menu, status, tracks, fullscreen, ignoreClicks, miniPlayerAvailable, alwaysOnTopAvailable, fromTelegram, savable, watchedLabel, sleepTimer, bookmarks, loop, onOpenMenu, onCloseMenu, onMenuAction, repeatVideo = repeatVideo, markIntro = markIntro, removeIntro = removeIntro, addToList = addToList, subtitleThisVideo = subtitleThisVideo, soundEverywhere = soundEverywhere)
                            }
                        }
                        Box {
                            Tip(s.playerSpeedHint) {
                                val speedInteractions = remember { MutableInteractionSource() }
                                val speedHovered by speedInteractions.collectIsHoveredAsState()
                                val speedLabel = SeekMath.speedLabel(status.speed)
                                Box(
                                    Modifier.height(40.dp).widthIn(min = 48.dp).clip(CircleShape)
                                        .pressScale(speedInteractions, Micro.PillPressScale)
                                        .background(if (speedHovered) OverlayHover else Color.Transparent)
                                        .overlayFocusRing(speedInteractions, CircleShape)
                                        .hoverable(speedInteractions)
                                        .clickable(interactionSource = speedInteractions, indication = LocalIndication.current, role = Role.Button) {
                                            onOpenMenu(MenuAt(MenuPage.Speed, MenuAt.Anchor.Speed))
                                        }
                                        .semantics { contentDescription = "${s.playerSpeedHint}: $speedLabel" }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(speedLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                            }
                            if (menu?.anchor == MenuAt.Anchor.Speed) {
                                PlayerMenu(menu, status, tracks, fullscreen, ignoreClicks, miniPlayerAvailable, alwaysOnTopAvailable, fromTelegram, savable, watchedLabel, sleepTimer, bookmarks, loop, onOpenMenu, onCloseMenu, onMenuAction, repeatVideo = repeatVideo, markIntro = markIntro, removeIntro = removeIntro, addToList = addToList, subtitleThisVideo = subtitleThisVideo, soundEverywhere = soundEverywhere)
                            }
                        }
                        // A click steps the shape through all eight, as W does; the panel has its page of them.
                        ShapeButton(status.scale) { onMenuAction(MenuAction.Do(PlayerAction.CycleShape)) }
                    }
                    Spacer(Modifier.weight(1f))
                    ControlsPill {
                        VolumeControl(status.volume, status.muted, status.volumeBoost, onVolume, onToggleMute)
                        castButton?.invoke()
                        // Left out where there is no mini player to open (a browser without picture in picture).
                        if (miniPlayerAvailable) OverlayButton(TmIcons.PictureInPicture, s.playerMiniHint(commandKey(s)), onMiniPlayer)
                        OverlayButton(
                            if (fullscreen) TmIcons.FullscreenExit else TmIcons.Fullscreen,
                            if (fullscreen) s.playerExitFullscreenHint else s.playerFullscreenHint,
                            onToggleFullscreen,
                        )
                    }
                    // The bar's right end, where a streaming player keeps its episode list.
                    if (onEpisodes != null) EpisodesButton(onEpisodes)
                }
            }
        }
    }

    // The right click's and More's panel, over the controls and whether or not they are up.
    MenuPanel(menu?.takeIf { it.panel }, fullscreen, onCloseMenu) { open, firstFocus ->
        PlayerMenu(
            open, status, tracks, fullscreen, ignoreClicks, miniPlayerAvailable, alwaysOnTopAvailable, fromTelegram, savable,
            watchedLabel, sleepTimer, bookmarks, loop, onOpenMenu, onCloseMenu, onMenuAction,
            panel = true, subtitles = subtitlesButton, firstFocus = firstFocus, repeatVideo = repeatVideo, markIntro = markIntro, removeIntro = removeIntro, addToList = addToList, subtitleThisVideo = subtitleThisVideo, soundEverywhere = soundEverywhere,
        )
    }
}

/** The side panel's width: a phone's column, narrower in a mini player's small window. */
private val MenuPanelWidth = 340.dp

/**
 * The player's More options as a side panel inside the player's own window (HX16), docked to the
 * end edge (the left in a right to left language) at the player's full height, sliding in over
 * [Motion.Role.Part] (a fade where motion is reduced). A dropdown was a window of its own on a tiling
 * window manager, which showed it as a small window somewhere.
 *
 * A press anywhere outside closes it, as Esc does ([PlayerScreen]'s keys); the picture stays live
 * behind it, so a shape or 3D choice shows as it is made. The keyboard starts on its first line,
 * and Up and Down walk its lines.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BoxScope.MenuPanel(
    menu: MenuAt?,
    fullscreen: Boolean,
    onClose: () -> Unit,
    content: @Composable (MenuAt, FocusRequester) -> Unit,
) {
    // The last panel shown, so it still has its lines as it slides away.
    val shown = remember { arrayOfNulls<MenuAt>(1) }
    if (menu != null) shown[0] = menu
    val open = menu ?: shown[0]
    val close by rememberUpdatedState(onClose)
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val motion = rememberMotion()
    if (menu != null) {
        // Outside the panel: any press closes it and goes no further, so a click meant to close
        // does not also pause the video or open another menu.
        Box(
            Modifier.matchParentSize().testTag("menu-panel-outside").pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press) {
                            event.changes.forEach { it.consume() }
                            close()
                        }
                    }
                }
            },
        )
    }
    AnimatedVisibility(
        menu != null,
        Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        enter = PlayerMotion.panelIn(motion, rtl),
        exit = PlayerMotion.panelOut(motion, rtl),
    ) {
        if (open == null) return@AnimatedVisibility
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val first = remember { FocusRequester() }
        LaunchedEffect(open.page) {
            androidx.compose.runtime.withFrameNanos { }
            val _ = runCatching { first.requestFocus() }
        }
        Surface(
            color = FloatingTone.menu,
            border = floatingBorder(),
            modifier = Modifier.fillMaxHeight().widthIn(max = MenuPanelWidth).fillMaxWidth()
                .testTag("menu-panel")
                .inert(menu == null)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val direction = when (event.key) {
                        Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                        Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                        else -> return@onPreviewKeyEvent false
                    }
                    focus.moveFocus(direction)
                    true
                },
        ) {
            Column(Modifier.fillMaxSize()) {
                // Windowed, the panel covers the bar's end and the window's buttons with it: they
                // come back on the panel's top line, which moves the window as the bar does.
                if (!fullscreen && com.tmplayer.desktop.ui.LocalWindowChrome.current != null) {
                    Row(Modifier.fillMaxWidth().windowDrag().padding(top = 6.dp, end = 6.dp), horizontalArrangement = Arrangement.End) {
                        WindowControls(onArt = true)
                    }
                }
                content(open, first)
            }
        }
    }
}

/**
 * The bar's picture shape button: the glyph of the shape in force (the video inside the screen,
 * cropped, pulled to the edges), its name and key in the tooltip, and a small pop as the shape
 * changes, by click or by W, so the button answers before the shape's name flashes over the
 * picture. Reduce motion keeps the plain swap.
 */
@Composable
private fun ShapeButton(scale: VideoScale, onClick: () -> Unit) {
    val s = LocalStrings.current
    val motion = rememberMotion()
    val pop = remember { Animatable(1f) }
    var drawn by remember { mutableStateOf<VideoScale?>(null) }
    LaunchedEffect(scale) {
        val before = drawn
        drawn = scale
        if (before == null || before == scale || motion != Effects.Full) return@LaunchedEffect
        pop.snapTo(Motion.SmallFrom)
        pop.animateTo(1f, Motion.enter(Motion.Role.Small, motion))
    }
    val icon = shapeIcon(scale)
    Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
        OverlayButton(icon, s.playerPictureShapeHint(scale.label), onClick)
    }
}

/** One glass card holding a group of the bar's buttons ([videoGlass], design/player-glass). */
@Composable
private fun ControlsPill(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.height(44.dp).videoGlass(CircleShape)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.hoverReport(onHover: (Boolean) -> Unit): Modifier = this
    .onPointerEvent(PointerEventType.Enter) { onHover(true) }
    .onPointerEvent(PointerEventType.Exit) { onHover(false) }

/**
 * What to call [item] as a step from the episode playing: "S01E05  ·  The Lighthouse" as the
 * series view numbers it, else what its own name says, else its title.
 */
internal fun Episodes.labelFor(item: MediaItem): String = when (item.id) {
    next?.id -> nextTag?.label
    previous?.id -> previousTag?.label
    else -> null
} ?: EpisodeNeighbours.tagOf(item)?.label ?: item.title

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tip(text: String, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            Surface(modifier = Modifier.tipFadeIn(), shape = RoundedCornerShape(6.dp), color = Color(0xE6202022)) {
                Text(text, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        },
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, (-36).dp)),
    ) { content() }
}

@Composable
internal fun OverlayButton(icon: ImageVector, label: String, onClick: () -> Unit, size: Int = 40, tonal: Boolean = false, modifier: Modifier = Modifier) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    // A centre button (and back) is a glass disc whether or not the pointer is on it, so it does not
    // vanish over a light frame; the buttons inside a glass card light up on hover.
    Tip(label) {
        Box(
            modifier.size(size.dp).then(if (tonal) Modifier.videoGlass(CircleShape) else Modifier.clip(CircleShape))
                .pressScale(hover)
                .background(if (hovered) OverlayHover else Color.Transparent)
                .overlayFocusRing(hover, CircleShape)
                .hoverable(hover)
                .clickable(interactionSource = hover, indication = LocalIndication.current, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size((size * 0.6f).dp))
        }
    }
}

@Composable
internal fun Chip(text: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(PlayerTonal).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = OnPlayerTonal, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * A status line (downloaded, loop, buffering): text, not a button, so no card. Over a bar's scrim
 * or a bare frame it keeps the soft dark shadow the phone's status lines use (BareText.kt).
 */
@Composable
internal fun StatusText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        color = OnPlayerTonal,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        style = TextStyle(shadow = with(LocalDensity.current) { Shadow(Color(0xB0000000), Offset(0f, 1.dp.toPx()), 6.dp.toPx()) }),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VolumeControl(volume: Int, muted: Boolean, boost: Boolean, onVolume: (Int) -> Unit, onToggleMute: () -> Unit) {
    val s = LocalStrings.current
    var hovered by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Mute pressed: the slider stays out a few seconds, so the next move is a drag away (WP-47).
    var mutePresses by remember { mutableStateOf(0) }
    var pinned by remember { mutableStateOf(false) }
    LaunchedEffect(mutePresses) {
        if (mutePresses == 0) return@LaunchedEffect
        pinned = true
        delay(VOLUME_PIN_MS)
        pinned = false
    }
    val open = hovered || focused || pinned
    val motion = rememberMotion()
    val move = if (motion == Effects.Full) motion else Effects.Off
    val slideWidth by animateDpAsState(
        if (open) VOLUME_SLIDER_WIDTH else 0.dp,
        if (open) Motion.enter(Motion.Role.Small, move) else Motion.leave(Motion.Role.Small, move),
    )
    Row(
        Modifier.onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .onFocusChanged { focused = it.hasFocus },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Always in the tree, at its full size behind a clip that opens: a screen reader finds the
        // slider and Tab reaches it (it opens on focus), 48 dp high to press (WP-47).
        Box(Modifier.width(slideWidth).clipToBounds(), contentAlignment = Alignment.CenterStart) {
            // The state form of the slider, so the track can be drawn in two colours: the part of the bar that is
            // louder than 100 per cent is yellow (with the boost on, from 100 of 150 up), the rest as before.
            val sliderState = remember { SliderState(value = 0f, steps = 0, valueRange = 0f..1f) }
            SideEffect {
                sliderState.value = if (muted) 0f else volume / 100f
                sliderState.onValueChange = { onVolume((it * 100).roundToInt()) }
            }
            Slider(
                state = sliderState,
                modifier = Modifier.requiredWidth(VOLUME_SLIDER_WIDTH).heightIn(min = 48.dp).padding(end = 4.dp)
                    .semantics {
                        contentDescription = s.keysRowVolume
                        stateDescription = "${SeekMath.heardVolumePercent(volume, boost, muted)} %"
                    },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x55FFFFFF)),
                track = { state: SliderState ->
                    Box {
                        SliderDefaults.Track(state, colors = SliderDefaults.colors(activeTrackColor = Color.White, inactiveTrackColor = Color(0x55FFFFFF)))
                        if (boost && !muted) {
                            val from = 100f / BOOSTED_VOLUME_MAX
                            SliderDefaults.Track(
                                state,
                                modifier = Modifier.drawWithContent { clipRect(left = size.width * from) { this@drawWithContent.drawContent() } },
                                colors = SliderDefaults.colors(activeTrackColor = VolumeYellow, inactiveTrackColor = Color.Transparent),
                            )
                        }
                    }
                },
            )
        }
        val icon = when {
            muted || volume == 0 -> TmIcons.VolumeOff
            volume < 50 -> TmIcons.VolumeDown
            else -> TmIcons.VolumeUp
        }
        OverlayButton(
            icon,
            if (muted) s.playerUnmuteHint else s.playerMuteHint,
            { mutePresses++; onToggleMute() },
        )
    }
}

private val VOLUME_SLIDER_WIDTH = 110.dp

/** How long the volume slider stays out after a press on Mute. */
private const val VOLUME_PIN_MS = 3_000L

/**
 * The time, the chapter and the time left over the bar, and the bar: the only parts of the
 * controls that read the position, in a scope of their own so the clock recomposes just these.
 */
@Composable
private fun TimesAndBar(
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    durationMs: Long,
    chapters: List<Chapter>,
    loop: AbLoop?,
    bookmarks: List<Bookmark>?,
    showRemaining: Boolean,
    onToggleRemaining: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val s = LocalStrings.current
    val position = positionMs()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(SeekMath.clock(position), color = OnArtMuted, fontSize = 13.sp)
        // The chapter playing, as YouTube names it beside the time.
        val chapter = Chapters.at(chapters, position)
        if (chapter >= 0) {
            Text(
                "  ·  " + Chapters.label(chapters, chapter),
                color = OnArtMuted,
                fontSize = 13.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        if (loop != null) {
            StatusText(
                loop.endMs?.let { s.playerLoopChip(SeekMath.clock(loop.startMs), SeekMath.clock(it)) }
                    ?: s.playerLoopStartChip(SeekMath.clock(loop.startMs)),
            )
            Spacer(Modifier.weight(1f))
        }
        val toggleLabel = if (showRemaining) s.playerShowTotalLength else s.playerShowTimeRemaining
        val toggleInteractions = remember { MutableInteractionSource() }
        Tip(toggleLabel) {
            Text(
                if (showRemaining) SeekMath.remaining(position, durationMs) else SeekMath.clock(durationMs),
                color = OnArtMuted,
                fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(4.dp))
                    .overlayFocusRing(toggleInteractions, RoundedCornerShape(4.dp))
                    // no-press: the running time, text
                    .clickable(interactionSource = toggleInteractions, indication = LocalIndication.current, onClickLabel = toggleLabel, role = Role.Button, onClick = onToggleRemaining)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
    TimeBar(position, durationMs, bufferedMs(), onSeekTo, chapters, loop, bookmarks.orEmpty())
}

/**
 * The timebar: the played run, the buffered run ahead of it, and on hover the time under the
 * cursor (B2.3). A press or drag moves a preview; the seek happens on release, so dragging across
 * an hour does not send mpv sixty seeks.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TimeBar(
    position: Long,
    duration: Long,
    buffered: Long,
    onSeekTo: (Long) -> Unit,
    chapters: List<Chapter> = emptyList(),
    loop: AbLoop? = null,
    bookmarks: List<Bookmark> = emptyList(),
) {
    var width by remember { mutableFloatStateOf(0f) }
    var hoverX by remember { mutableStateOf<Float?>(null) }
    var dragX by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeekTo)
    val length by rememberUpdatedState(duration)
    val here by rememberUpdatedState(position)
    val s = LocalStrings.current
    val focusInteractions = remember { MutableInteractionSource() }
    // A slider for the keyboard and a screen reader (WP-47): Tab reaches it, Left and Right step 5 s,
    // Home and End go to the ends, and the reader hears "Seek bar, 1:02 of 1:30:00".
    val stateText = if (duration > 0) s.playerPositionOf(SeekMath.clock(position), SeekMath.clock(duration)) else SeekMath.clock(position)
    Box(
        Modifier.fillMaxWidth().height(28.dp).testTag("timebar")
            .semantics {
                // The range info makes it a slider to a screen reader (Compose has no Slider role).
                contentDescription = s.playerSeekBar
                stateDescription = stateText
                progressBarRangeInfo = ProgressBarRangeInfo(
                    position.coerceIn(0L, duration.coerceAtLeast(0L)).toFloat(),
                    0f..duration.coerceAtLeast(1L).toFloat(),
                )
                setProgress { target ->
                    seek(SeekMath.clampTarget(target.toLong(), length))
                    true
                }
            }
            .overlayFocusRing(focusInteractions, RoundedCornerShape(4.dp))
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val to = SeekMath.barKey(event.key, here, length) ?: return@onKeyEvent false
                seek(to)
                true
            }
            .focusable(interactionSource = focusInteractions)
            .onSizeChanged { width = it.width.toFloat() }
            .onPointerEvent(PointerEventType.Move) { hoverX = it.changes.firstOrNull()?.position?.x }
            .onPointerEvent(PointerEventType.Enter) { hoverX = it.changes.firstOrNull()?.position?.x }
            .onPointerEvent(PointerEventType.Exit) { hoverX = null }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // A right click is the menu's, not a seek.
                    if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                    dragX = down.position.x
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        dragX = change.position.x
                        change.consume()
                    }
                    dragX?.let { seek(SeekMath.timeAt(it, width, length)) }
                    dragX = null
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val shownX = dragX
        val played = if (shownX != null) (shownX / width).coerceIn(0f, 1f) else SeekMath.fraction(position, duration)
        val ahead = SeekMath.fraction(buffered, duration)
        val thick = hoverX != null || dragX != null
        val primary = MaterialTheme.colorScheme.primary
        val track = Tone.track
        // 4 dp at rest, 8 dp under the pointer or a drag.
        val motion = rememberMotion()
        val move = if (motion == Effects.Full) motion else Effects.Off
        val barHeight by animateDpAsState(
            if (thick) 8.dp else 4.dp,
            if (thick) Motion.enter(Motion.Role.Focus, move) else Motion.leave(Motion.Role.Focus, move),
        )
        Canvas(Modifier.fillMaxWidth().height(barHeight)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            if (ahead > played) drawRoundRect(primary.copy(alpha = 0.35f), size = Size(size.width * ahead, size.height), cornerRadius = r)
            drawRoundRect(primary, size = Size(size.width * played, size.height), cornerRadius = r)
            // Chapter marks as gaps in the bar, the way YouTube splits it.
            val gap = 2.dp.toPx()
            for (chapter in chapters) {
                if (chapter.startMs <= 0) continue
                val x = size.width * SeekMath.fraction(chapter.startMs, duration)
                drawRect(Color(0xCC000000), Offset(x - gap / 2, 0f), Size(gap, size.height))
            }
            // The A-B loop: the run between the marks in amber, each mark a taller tick.
            if (loop != null && duration > 0) {
                val a = size.width * SeekMath.fraction(loop.startMs, duration)
                val b = loop.endMs?.let { size.width * SeekMath.fraction(it, duration) }
                if (b != null) drawRect(LoopColor.copy(alpha = 0.6f), Offset(a, 0f), Size(b - a, size.height))
                val reach = 5.dp.toPx()
                for (x in listOfNotNull(a, b)) {
                    drawRect(LoopColor, Offset(x - gap / 2, -reach), Size(gap, size.height + reach * 2))
                }
            }
            // Bookmarks: a small light tick above the bar at each, out of the way of the loop's.
            if (duration > 0) {
                val tick = 3.dp.toPx()
                for (mark in bookmarks) {
                    val x = size.width * SeekMath.fraction(mark.positionMs, duration)
                    drawRect(BookmarkColor, Offset(x - gap / 2, -tick - 2.dp.toPx()), Size(gap, tick + 2.dp.toPx()))
                }
            }
            val thumb = if (thick) 8.dp.toPx() else 6.dp.toPx()
            drawCircle(primary, thumb, Offset(size.width * played, size.height / 2))
        }
        val labelX = dragX ?: hoverX
        if (labelX != null && duration > 0) {
            val at = SeekMath.timeAt(labelX, width, duration)
            // The card for the moment under the pointer (Telegram's storyboard, CP80, else the
            // video's own frame), with its time in a chip. Placed from the bar's left edge in a
            // right to left layout too: the bar and the pointer's x run left to right there.
            SeekPreview(SeekMath.clock(at), at, labelX, width, Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft))
        }
    }
}

/**
 * One menu for the right click, the overflow button and the bar's track and speed buttons, paged:
 * in the side panel ([panel], see [MenuPanel]) for the first two, a small menu under the button
 * for the others.
 */
@Composable
internal fun PlayerMenu(
    menu: MenuAt,
    status: PlaybackStatus,
    tracks: List<MediaTrack>,
    fullscreen: Boolean,
    ignoreClicks: Boolean,
    miniPlayerAvailable: Boolean,
    alwaysOnTopAvailable: Boolean,
    fromTelegram: Boolean,
    savable: Boolean,
    watchedLabel: String?,
    sleepTimer: String?,
    /** This video's bookmarks, or null where it can have none (and the menu has no line for them). */
    bookmarks: List<Bookmark>? = null,
    /** The A-B repeat as marked so far, which names the menu's repeat line; null for none. */
    loop: AbLoop? = null,
    onOpenMenu: (MenuAt) -> Unit,
    onClose: () -> Unit,
    onAction: (MenuAction) -> Unit,
    /** Drawn in the side panel, with its title and Back line, rather than as a dropdown. */
    panel: Boolean = false,
    /** Whether the subtitles can be changed now (not while a cast goes without them). */
    subtitles: Boolean = true,
    /** Given to the page's first line, where the panel puts the keyboard as a page opens. */
    firstFocus: FocusRequester? = null,
    /** Whether Repeat this video is on, or null where the menu has no such line. */
    repeatVideo: Boolean? = null,
    markIntro: String? = null,
    removeIntro: Boolean = false,
    /** Whether "Add to a list" is offered (a video from a message). */
    addToList: Boolean = false,
    /** "This video only" for the subtitle look (WP-29): null where the video has nowhere to keep one, else whether it is on. */
    subtitleThisVideo: Boolean? = null,
    /** Whether this video's sound delay is the one every video uses. */
    soundEverywhere: Boolean = false,
) {
    val s = LocalStrings.current
    val copies = LocalPlayerCopies.current
    // The first line drawn on this page takes [firstFocus].
    var focusGiven = false
    fun pick(action: MenuAction) {
        onClose()
        onAction(action)
    }
    fun page(to: MenuPage) = onOpenMenu(menu.copy(page = to))

    @Composable
    fun Entry(text: String, checked: Boolean = false, trailing: String? = null, icon: ImageVector? = null, detail: String? = null, service: com.tmplayer.ui.components.Service? = null, onClick: () -> Unit) {
        DropdownMenuItem(
            // Two lines rather than an ellipsis: Material caps a menu item at 280 dp, which a
            // Malayalam or German line outgrows, and shrinking the type would go under the floor.
            text = {
                if (detail == null) {
                    Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(detail, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            onClick = onClick,
            modifier = (
                if (firstFocus != null && !focusGiven) {
                    focusGiven = true
                    Modifier.focusRequester(firstFocus)
                } else {
                    Modifier
                }
                ).then(if (checked) Modifier.semantics { selected = true } else Modifier),
            leadingIcon = {
                Box(Modifier.size(if (service != null) 24.dp else 18.dp)) {
                    when {
                        checked -> Icon(TmIcons.Check, null, Modifier.size(18.dp))
                        service != null -> com.tmplayer.ui.components.ServiceBadge(service, size = com.tmplayer.ui.components.ServiceBadgeSize.Line)
                        icon != null -> Icon(icon, null, Modifier.size(18.dp))
                    }
                }
            },
            trailingIcon = trailing?.let { { Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp) } },
        )
    }

    /**
     * A figure with a pair of buttons either side of it, for the settings a viewer nudges and
     * watches the result of: the menu stays open, so the next press is one click away.
     */
    @Composable
    fun Nudge(text: String, value: String, less: String, more: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Lines up with the entries' text, past the space their tick takes.
            Spacer(Modifier.width(30.dp))
            Text(text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { onLess?.invoke() }, enabled = onLess != null) { Text(less) }
            Text(value, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp))
            TextButton(onClick = { onMore?.invoke() }, enabled = onMore != null) { Text(more) }
        }
    }

    val body: @Composable () -> Unit = {
        when (menu.page) {
            // The order of use (UX-E), the television's: what is picked most first, then the groups.
            MenuPage.Main -> {
                // First, under its own divider, with the lock the phone's and the television's
                // menus draw beside the same words (user, 2026-10-18).
                Entry(s.playerLockScreen, icon = TmIcons.Lock) { pick(MenuAction.LockScreen) }
                HorizontalDivider()
                // A video posted more than once: which copy is playing, and the way to another.
                if (copies.copies.size > 1 || copies.qualities.isNotEmpty()) {
                    val playing = copies.copies.firstOrNull { it.id == copies.playing }
                    val trailing = if (copies.playingQuality != 0) com.tmplayer.data.TelegramQualities.label(copies.playingQuality) else playing?.copyQuality()
                    Entry(s.playerCopies, trailing = trailing) { page(MenuPage.Copies) }
                }
                // The bar's speed, with what it is set to.
                if (panel) Entry(s.playerPlaybackSpeed, trailing = SeekMath.speedLabel(status.speed)) { page(MenuPage.Speed) }
                Entry(s.playerSleepTimer, trailing = sleepTimer ?: s.commonOff) { page(MenuPage.Sleep) }
                if (watchedLabel != null) Entry(watchedLabel) { pick(MenuAction.ToggleWatched) }
                // A list keeps a name, never a copy: a chat that restricts saving may be in one too.
                if (addToList) Entry(s.listsAddTo, detail = s.listsAddToDetail, icon = TmIcons.List) { pick(MenuAction.AddToList) }

                Group(s.playerMenuGroupPicture)
                if (alwaysOnTopAvailable) Entry(s.playerAlwaysOnTop, trailing = s.playerKeyCommandT(commandKey(s))) { pick(MenuAction.Do(PlayerAction.AlwaysOnTop)) }
                // On the first page, as the phone's pinch is one move away: W cycles it too.
                Entry(s.playerPictureShape, trailing = status.scale.label) { page(MenuPage.Shape) }

                Group(s.playerMenuGroupSound)
                if (panel) {
                    val audio = tracks.firstOrNull { it.type == TrackType.Audio && it.selected }
                    Entry(s.playerAudio, trailing = audio?.label) { page(MenuPage.Audio) }
                }
                Entry(s.playerDownmix, checked = status.downmix) { pick(MenuAction.ToggleDownmix) }
                Entry(s.playerVolumeBoost, checked = status.volumeBoost) { pick(MenuAction.ToggleVolumeBoost) }
                Entry(s.playerQuietLoudScenes, checked = status.nightMode) { pick(MenuAction.ToggleNightMode) }

                Group(s.playerMenuGroupPlayback)
                if (panel && subtitles) {
                    val on = tracks.firstOrNull { it.type == TrackType.Subtitle && it.selected }
                    Entry(s.playerSubtitles, trailing = on?.label ?: s.commonOff) { page(MenuPage.Subtitles) }
                }
                Entry(s.playerSubtitleStyleAndTiming) { page(MenuPage.SubtitleStyle) }
                Entry(s.playerStartOver) { pick(MenuAction.StartOver) }
                // A switch: the menu stays up with the new value, as the volume lines do.
                if (repeatVideo != null) Entry(s.playerRepeatVideo, checked = repeatVideo) { onAction(MenuAction.ToggleRepeatVideo) }
                Entry(s.playerGoToTime, trailing = s.playerKeyCommandG(commandKey(s))) { pick(MenuAction.Do(PlayerAction.GoToTime)) }
                // The chapters as a page (WP-26), from two marks; the steps stay beside it.
                if (Chapters.listable(status.chapters, status.durationMs)) {
                    Entry(s.playerChapters, trailing = Chapters.labelAt(status.chapters, status.positionMs)) { page(MenuPage.Chapters) }
                }
                // A chaptered file only; the menu stays open for the next step, as the frame steps do.
                if (status.chapters.isNotEmpty()) {
                    Entry(s.playerChapterNext) { onAction(MenuAction.Do(PlayerAction.ChapterStep(forward = true))) }
                    Entry(s.playerChapterPrevious) { onAction(MenuAction.Do(PlayerAction.ChapterStep(forward = false))) }
                }
                if (bookmarks != null) {
                    Entry(s.playerAddBookmark, trailing = "B") { pick(MenuAction.AddBookmark) }
                    Entry(s.playerBookmarks, trailing = bookmarks.size.takeIf { it > 0 }?.let { s.messages.formatter.number(it) }) { page(MenuPage.Bookmarks) }
                }
                // An episode only: two presses, the start and the end; the menu closes so the picture shows.
                if (markIntro != null) Entry(markIntro, trailing = "O") { pick(MenuAction.Do(PlayerAction.MarkIntro)) }
                if (removeIntro) Entry(s.playerMarkIntroRemove) { pick(MenuAction.RemoveIntroMark) }
                Entry(s.playerIgnoreClicks, checked = ignoreClicks) { pick(MenuAction.ToggleIgnoreClicks) }

                // A picture is refused where the chat restricts saving, so the line is left out there.
                if (savable || fromTelegram) Group(s.playerMenuGroupLibrary)
                if (savable) Entry(s.playerSaveFrame, trailing = "S") { pick(MenuAction.Do(PlayerAction.Screenshot(withSubtitles = true))) }
                if (fromTelegram) {
                    if (savable) {
                        Entry(s.downloadsSave) { pick(MenuAction.Download) }
                        Entry(s.commonOpenElsewhere) { pick(MenuAction.OpenElsewhere) }
                    }
                    Entry(s.commonCopyLink) { pick(MenuAction.CopyLink) }
                }

                // What few reach for is a page at the end (UX-E).
                HorizontalDivider()
                Entry(s.playerMorePictureSound) { page(MenuPage.More) }

                Group(s.playerMenuGroupHelp)
                // The decoder lines (WP-25): only for a picture decoded here, never a cast's.
                if (status.decodedHere) {
                    Entry(s.settingsSoftwareDecoding, checked = status.softwareDecoding) { onAction(MenuAction.ToggleSoftwareDecoding) }
                    Entry(s.playerReportStutter, detail = s.playerReportStutterDetailDesktop) { pick(MenuAction.ReportStutter) }
                }
                Entry(s.playerDetails, trailing = "I") { pick(MenuAction.Details) }
                Entry(s.playerHelp, trailing = "?") { pick(MenuAction.Shortcuts) }
            }
            MenuPage.More -> {
                // Each press turns a quarter more, the menu left up beside the turned picture.
                // Only for a picture drawn here: a cast's TV cannot turn it.
                if (status.decodedHere) {
                    Entry(
                        s.playerRotatePicture,
                        trailing = if (status.pictureRotation == 0) s.commonOff
                        else s.playerRotatePictureDegrees(s.messages.formatter.number(status.pictureRotation)),
                    ) { onAction(MenuAction.RotatePicture) }
                }
                Entry(s.playerStereo, trailing = stereoSummary(status.stereo)) { page(MenuPage.Stereo) }
                val repeat = when {
                    loop == null -> s.playerLoopSetStart
                    loop.endMs == null -> s.playerLoopSetEnd
                    else -> s.playerLoopClear
                }
                Entry(repeat, trailing = "R") { pick(MenuAction.Do(PlayerAction.AbRepeat)) }
                // Paused only, as on the phone; the menu stays open for the next step.
                if (!status.playing) {
                    Entry(s.playerFrameNext, trailing = ".") { onAction(MenuAction.Do(PlayerAction.FrameStep(forward = true))) }
                    Entry(s.playerFramePrevious, trailing = ",") { onAction(MenuAction.Do(PlayerAction.FrameStep(forward = false))) }
                }
            }
            MenuPage.Audio -> {
                val list = tracks.filter { it.type == TrackType.Audio }
                if (list.isEmpty()) Entry(noSoundLine(status.opened, s)) { onClose() }
                list.forEach { t -> Entry(t.label, checked = t.selected) { pick(MenuAction.Track(TrackType.Audio, t)) } }
                HorizontalDivider()
                Nudge(s.playerDelay, SyncDelays.label(status.audioDelayMs), s.playerEarlier, s.playerLater,
                    { onAction(MenuAction.AudioDelay(-1)) }, { onAction(MenuAction.AudioDelay(1)) })
                if (status.audioDelayMs != 0L) Entry(s.playerResetDelay) { onAction(MenuAction.AudioDelay(0)) }
                // A cast's sound is the television's: it takes no delay.
                if (status.audioDelayMs != 0L && status.decodedHere) {
                    Entry(s.playerSoundDelayEveryVideo, detail = s.playerSoundDelayEveryVideoDetail, checked = soundEverywhere) { onAction(MenuAction.SoundEverywhere(!soundEverywhere)) }
                }
            }
            MenuPage.Subtitles -> {
                val list = tracks.filter { it.type == TrackType.Subtitle }
                Entry(s.commonOff, checked = list.none { it.selected }) { pick(MenuAction.Track(TrackType.Subtitle, null)) }
                list.forEach { t -> Entry(t.label, checked = t.selected) { pick(MenuAction.Track(TrackType.Subtitle, t)) } }
                if (LocalChatSubtitles.current.isNotEmpty()) Entry(s.tracksInChat, detail = s.tracksInChatDetail, icon = TmIcons.Folder) { page(MenuPage.ChatSubtitles) }
                if (com.tmplayer.online.OnlineSubtitles.available) Entry(s.onlineSearchOnline, service = com.tmplayer.ui.components.Service.OpenSubtitles) { pick(MenuAction.SearchOnline) }
                if (com.tmplayer.online.OnlineSubtitles.current?.msoneShown == true) Entry(s.msoneSearch, service = com.tmplayer.ui.components.Service.MSone) { pick(MenuAction.SearchMsone) }
                if (com.tmplayer.online.OnlineSubtitles.current?.submakerOn == true) Entry(s.submakerSearch, service = com.tmplayer.ui.components.Service.SubMaker) { pick(MenuAction.SearchSubMaker) }
                Entry(s.playerLoadSubtitleFile) { pick(MenuAction.LoadSubtitleFile) }
                HorizontalDivider()
                Entry(s.playerSubtitleStyleAndTiming) { page(MenuPage.SubtitleStyle) }
            }
            MenuPage.ChatSubtitles -> {
                LocalChatSubtitles.current.forEach { hit ->
                    Entry(com.tmplayer.data.ChatSubtitleWords.title(hit), detail = com.tmplayer.data.ChatSubtitleWords.detail(hit)) { pick(MenuAction.ChatSubtitle(hit)) }
                }
            }
            MenuPage.SubtitleStyle -> {
                Nudge(s.playerDelay, SyncDelays.label(status.subtitleDelayMs), s.playerEarlier, s.playerLater,
                    { onAction(MenuAction.SubtitleDelay(-1)) }, { onAction(MenuAction.SubtitleDelay(1)) })
                if (status.subtitleDelayMs != 0L) Entry(s.playerResetDelay) { onAction(MenuAction.SubtitleDelay(0)) }
                HorizontalDivider()
                // The look, previewed on the picture as it changes; the ends of each scale stop.
                val style = status.subtitleStyle
                val sizes = SubtitleSize.entries
                val places = SubtitlePosition.entries
                fun look(to: SubtitleStyle) = onAction(MenuAction.SubtitleLook(to))
                subtitleThisVideo?.let { own ->
                    Entry(s.subtitlesThisVideoOnly, detail = s.subtitlesThisVideoOnlyDetail, checked = own) { onAction(MenuAction.SubtitleThisVideo(!own)) }
                }
                Nudge(s.subtitlesSize, style.size.label, s.subtitlesSmaller, s.subtitlesLarger,
                    sizes.getOrNull(style.size.ordinal - 1)?.let { size -> { look(style.copy(size = size, sizePercent = 0)) } },
                    sizes.getOrNull(style.size.ordinal + 1)?.let { size -> { look(style.copy(size = size, sizePercent = 0)) } })
                Nudge(s.subtitlesPosition, style.position.label, s.subtitlesLower, s.subtitlesHigher,
                    places.getOrNull(style.position.ordinal - 1)?.let { p -> { look(style.copy(position = p, positionPercent = -1)) } },
                    places.getOrNull(style.position.ordinal + 1)?.let { p -> { look(style.copy(position = p, positionPercent = -1)) } })
                // The rest step through their choices a click at a time, the menu staying open on
                // the picture so each click shows on the subtitles behind it.
                Entry(s.subtitlesColour, trailing = style.colour.label) { look(style.nextColour()) }
                Entry(s.subtitlesBox, trailing = style.boxLevel.label) { look(style.nextBox()) }
                if (!style.box) Entry(s.subtitlesEdge, trailing = style.edge.label) { look(style.nextEdge()) }
                Entry(s.subtitlesFace, trailing = style.face.label) { look(style.nextFace()) }
                Entry(s.subtitlesWeightBold, checked = style.bold) { look(style.copy(bold = !style.bold)) }
                if (!style.isDefault) Entry(s.subtitlesDefaultLook, icon = TmIcons.Refresh) { look(SubtitleStyle()) }
            }
            MenuPage.Sleep -> {
                // Only here, never on the picture: the countdown stays off the screen (1.16.0).
                if (sleepTimer != null) {
                    Entry(L.playerSleepTurnOff, trailing = sleepTimer) { pick(MenuAction.Sleep(null)) }
                    HorizontalDivider()
                }
                SleepTimer.CHOICES.forEach { minutes ->
                    Entry(SleepTimer.label(minutes)) { pick(MenuAction.Sleep(minutes)) }
                }
            }
            MenuPage.Chapters -> {
                // Sorted and de-duplicated by the page's own guard; the one playing is ticked and the
                // time is a figure, kept left to right in a right-to-left language.
                Chapters.rows(status.chapters, status.positionMs, status.durationMs).forEach { row ->
                    Entry(row.title, checked = row.current, detail = "\u2066" + s.messages.formatter.clock(row.startMs) + "\u2069") {
                        pick(MenuAction.Chapter(row.startMs))
                    }
                }
            }
            MenuPage.Speed -> PlaybackSpeed.CHOICES.forEach { speed ->
                Entry(PlaybackSpeed.label(speed), checked = kotlin.math.abs(speed - status.speed) < 0.001f) { pick(MenuAction.Speed(speed)) }
            }
            MenuPage.Copies -> {
                val spans = VideoCopies.spansChats(copies.copies)
                copies.note?.let { note -> Entry(note, trailing = s.detailUploadQuality) { pick(MenuAction.SwitchQuality(0)) } }
                copies.copies.forEach { copy ->
                    val chat = if (spans) CopyHandoff.chatTitleOf(copy) else null
                    val here = copy.id == copies.playing
                    val shown = if (here) com.tmplayer.data.TelegramQualities.upload(copy) else copy
                    val line = listOfNotNull(
                        copyHeading(shown),
                        s.detailUploadQuality.takeIf { here && copies.qualities.isNotEmpty() },
                        copyDetail(shown, s.messages, chat),
                    ).filter { it.isNotBlank() }.joinToString("  ·  ")
                    val ticked = here && copies.playingQuality == 0
                    Entry(line, checked = ticked) {
                        when {
                            ticked -> onClose()
                            here -> pick(MenuAction.SwitchQuality(0))
                            else -> pick(MenuAction.SwitchCopy(copy))
                        }
                    }
                    // Telegram's own lighter copies of this upload, under it.
                    if (here) copies.qualities.forEach { q ->
                        val on = q.height == copies.playingQuality
                        val name = listOfNotNull(
                            s.detailTelegramQuality(com.tmplayer.data.TelegramQualities.label(q.height)),
                            q.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) },
                        ).joinToString("  ·  ")
                        Entry(name, checked = on) { if (on) onClose() else pick(MenuAction.SwitchQuality(q.height)) }
                    }
                }
            }
            MenuPage.Stereo -> {
                // Every pick applies at once and the page stays open: the picture behind it is
                // the answer to whether the layout and the glasses are right.
                val now = status.stereo
                fun choose(next: Stereo3d) = onAction(MenuAction.Stereo(next))
                StereoHeading(s.playerStereoLayout)
                Entry(s.commonOff, checked = !now.on, detail = s.playerStereoOffDetail) { choose(now.copy(layout = Stereo3d.Layout.Off)) }
                Entry(s.playerStereoSideBySide, checked = now.layout == Stereo3d.Layout.SideBySide, detail = s.playerStereoSideBySideDetail) {
                    choose(now.copy(layout = Stereo3d.Layout.SideBySide))
                }
                Entry(s.playerStereoTopBottom, checked = now.layout == Stereo3d.Layout.TopBottom, detail = s.playerStereoTopBottomDetail) {
                    choose(now.copy(layout = Stereo3d.Layout.TopBottom))
                }
                Entry(s.playerStereoRows, checked = now.layout == Stereo3d.Layout.RowInterleaved, detail = s.playerStereoRowsDetail) {
                    choose(now.copy(layout = Stereo3d.Layout.RowInterleaved))
                }
                Entry(s.playerStereoColumns, checked = now.layout == Stereo3d.Layout.ColumnInterleaved, detail = s.playerStereoColumnsDetail) {
                    choose(now.copy(layout = Stereo3d.Layout.ColumnInterleaved))
                }
                HorizontalDivider()
                StereoHeading(s.playerStereoGlasses)
                Stereo3d.View.entries.forEach { view ->
                    Entry(
                        stereoGlassesLabel(view),
                        checked = now.view == view,
                        detail = when (view) {
                            Stereo3d.View.OneEye -> s.playerStereoOneEyeDetail
                            Stereo3d.View.Vr -> s.playerStereoVrDetail
                            else -> null
                        },
                    ) { choose(now.copy(view = view)) }
                }
                HorizontalDivider()
                Entry(s.playerStereoSwap, checked = now.swapEyes, detail = s.playerStereoSwapDetail) { choose(now.copy(swapEyes = !now.swapEyes)) }
            }
            // In the panel a pick keeps it open, as 3D's do: the picture behind is the answer.
            MenuPage.Shape -> VideoScale.entries.forEach { shape ->
                if (shape == VideoScale.Ratio16x9) HorizontalDivider()
                Entry(shape.label, checked = shape == status.scale, icon = shapeIcon(shape)) {
                    if (panel) onAction(MenuAction.Shape(shape)) else pick(MenuAction.Shape(shape))
                }
            }
            MenuPage.Bookmarks -> {
                Entry(s.playerAddBookmark, trailing = "B") { pick(MenuAction.AddBookmark) }
                HorizontalDivider()
                val list = bookmarks.orEmpty()
                if (list.isEmpty()) {
                    Text(
                        s.playerBookmarksEmpty,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 320.dp),
                    )
                }
                list.forEach { mark ->
                    BookmarkLine(
                        mark,
                        onJump = { pick(MenuAction.JumpTo(mark)) },
                        onEdit = { pick(MenuAction.EditBookmark(mark)) },
                        onDelete = { onAction(MenuAction.DeleteBookmark(mark)) },
                    )
                }
            }
        }
    }

    val parent = menu.parentPage()
    if (panel) {
        // The page's title on its own line, which is the Back line on a page below the first.
        val backInteractions = remember { MutableInteractionSource() }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .then(
                    if (parent != null) {
                        Modifier.overlayFocusRing(backInteractions, RoundedCornerShape(8.dp))
                            .pressScale(backInteractions)
                            .clickable(interactionSource = backInteractions, indication = LocalIndication.current, onClickLabel = s.commonBack, role = Role.Button) { page(parent) }
                    } else {
                        Modifier
                    },
                )
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (parent != null) {
                Icon(TmIcons.ArrowBack, s.commonBack, Modifier.size(22.dp), tint = Color.White)
                Spacer(Modifier.width(12.dp))
            } else {
                Spacer(Modifier.width(4.dp))
            }
            Text(
                menuPageTitle(menu.page, s),
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            com.tmplayer.ui.components.CloseButton(onClose)
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) { body() }
    } else {
        TmDropdownMenu(expanded = true, onDismissRequest = onClose, modifier = Modifier.widthIn(min = 240.dp, max = 420.dp)) {
            if (parent != null) {
                Entry(s.commonBack) { page(parent) }
                HorizontalDivider()
            }
            body()
        }
    }
}

/** A menu page's name, as the side panel heads it. */
/** What the sound menu says with no track listed: until the file is open the list is not read yet. */
internal fun noSoundLine(opened: Boolean, s: Strings): String = if (opened) s.playerNoAudioTracks else s.commonLoading

private fun menuPageTitle(page: MenuPage, s: Strings): String = when (page) {
    MenuPage.Main -> s.playerMoreOptions
    MenuPage.Shape -> s.playerPictureShape
    MenuPage.Stereo -> s.playerStereo
    MenuPage.More -> s.playerMorePictureSound
    MenuPage.Sleep -> s.playerSleepTimer
    MenuPage.SubtitleStyle -> s.playerSubtitleStyleAndTiming
    MenuPage.Bookmarks -> s.playerBookmarks
    MenuPage.Copies -> s.playerCopies
    MenuPage.Audio -> s.playerAudio
    MenuPage.Subtitles -> s.playerSubtitles
    MenuPage.ChatSubtitles -> s.tracksInChat
    MenuPage.Speed -> s.playerPlaybackSpeed
    MenuPage.Chapters -> s.playerChapters
}

/**
 * The glyph for a picture shape: the three of the bar's button, and for a fixed ratio the frame
 * drawn at that ratio ([ratioIcon]).
 */
internal fun shapeIcon(scale: VideoScale): ImageVector = when (scale) {
    VideoScale.Fit -> TmIcons.ShapeFit
    VideoScale.Crop -> TmIcons.ShapeCrop
    VideoScale.Stretch -> TmIcons.ShapeStretch
    else -> ratioIcon(scale.ratio ?: 1.0)
}

private val ratioIcons = java.util.concurrent.ConcurrentHashMap<Double, ImageVector>()

/**
 * A frame at [ratio] (width over height) inside the 24 unit box, in the stroke of TmIcons' line
 * glyphs: 16:9 a wide frame, 1:1 a square, 2.35:1 a thin band.
 */
private fun ratioIcon(ratio: Double): ImageVector = ratioIcons.getOrPut(ratio) {
    val w = minOf(20.0, 15.0 * ratio).toFloat()
    val h = (w / ratio).toFloat()
    val x = 12f - w / 2
    val y = 12f - h / 2
    val r = 2f
    val path = "M${x + r} ${y}H${x + w - r}Q${x + w} $y ${x + w} ${y + r}V${y + h - r}Q${x + w} ${y + h} ${x + w - r} ${y + h}" +
        "H${x + r}Q$x ${y + h} $x ${y + h - r}V${y + r}Q$x $y ${x + r} ${y}Z"
    ImageVector.Builder(name = "ShapeRatio$ratio", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(path).toNodes(),
            stroke = androidx.compose.ui.graphics.SolidColor(Color.Black),
            strokeLineWidth = 1.5f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
        .build()
}

/** The flashes of A4.1 and A4.2, the volume HUD, and the spinner for a stall with the controls down. */
@Composable
internal fun BoxScope.FeedbackLayer(
    flash: Flash?,
    spinner: Boolean,
    chip: String?,
    volumeWarn: VolumeWarnLine? = null,
    onVolumeWarnDone: () -> Unit = {},
    holdStep: Float? = null,
) {
    val s = LocalStrings.current
    if (holdStep != null) HoldRailColumn(holdStep)
    if (spinner) {
        CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White, strokeWidth = 3.dp)
    }
    if (chip != null) StatusText(chip, Modifier.align(Alignment.TopEnd).padding(16.dp))
    if (volumeWarn != null) VolumeWarningLine(volumeWarn, s.playerVolumeBoostWarning, onVolumeWarnDone)
    val f = flash ?: return
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    val motion = rememberMotion()
    LaunchedEffect(f.id) {
        alpha.snapTo(1f)
        scale.snapTo(if (motion == Effects.Full) Motion.SmallFrom else 1f)
        launch { scale.animateTo(1f, Motion.enter(Motion.Role.Small, motion)) }
        delay(FLASH_HOLD_MS)
        alpha.animateTo(0f, Motion.leave(Motion.Role.Small, motion))
    }
    val layer = Modifier.graphicsLayer {
        this.alpha = alpha.value
        scaleX = scale.value
        scaleY = scale.value
    }
    when (f.kind) {
        Flash.Kind.SeekBack, Flash.Kind.SeekForward -> {
            val back = f.kind == Flash.Kind.SeekBack
            Box(
                Modifier.align(if (back) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight().fillMaxWidth(0.3f)
                    .graphicsLayer { this.alpha = alpha.value }
                    .background(
                        Brush.horizontalGradient(
                            if (back) listOf(Color(0x33FFFFFF), Color.Transparent) else listOf(Color.Transparent, Color(0x33FFFFFF)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // On a tonal pill: the side wash is pale, so bare white over a bright frame was
                // white on white.
                Column(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(PlayerTonal).padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SeekChevrons(back)
                    Text(f.text, color = OnPlayerTonal, fontSize = 15.sp)
                }
            }
        }
        Flash.Kind.Volume -> Box(
            layer.align(Alignment.TopCenter).padding(top = 80.dp).clip(CircleShape).background(PlayerTonal)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // Yellow above 100 per cent (VolumeWarning.YELLOW_ARGB), crossfaded; at once with motion off.
            val ink by animateColorAsState(
                if (f.above) VolumeYellow else Color.White,
                Motion.enter(Motion.Role.Fade, motion),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (f.text == s.playerMuted || f.text == s.messages.formatter.percent(0.0)) TmIcons.VolumeOff else TmIcons.VolumeUp, null, tint = ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(f.text, color = ink, fontSize = 15.sp)
            }
        }
        Flash.Kind.Text -> Box(
            layer.align(Alignment.TopCenter).padding(top = 80.dp).clip(CircleShape).background(PlayerTonal)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text(f.text, color = Color.White, fontSize = 15.sp) }
    }
}

/**
 * The three chevrons of a seek flash, drawn as the phone draws them (SeekRipple in PlayerFeedback) and the web
 * does (`.pc-chevrons`): solid triangles that strengthen the way the jump went, in place of the characters
 * "<<<" and ">>>", which sat at the font's mercy. Back points left and forward right in every language, as the
 * timeline runs: the flash stands on the side the jump went to, and is not mirrored for a right to left one.
 */
@Composable
internal fun SeekChevrons(back: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 46.dp, height = 20.dp)) {
        val unit = 9.dp.toPx()
        val gap = unit * 1.6f
        val cy = size.height / 2f
        for (i in 0 until 3) {
            // The one nearest the way of travel is the brightest.
            val lit = if (back) 2 - i else i
            val x = size.width / 2f + (i - 1) * gap
            val tip = if (back) -unit / 2f else unit / 2f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(x - tip, cy - unit / 2f)
                lineTo(x + tip, cy)
                lineTo(x - tip, cy + unit / 2f)
                close()
            }
            drawPath(path, Color.White.copy(alpha = 0.4f + 0.3f * lit))
        }
    }
}

/** The one colour of the volume above 100 per cent, from [VolumeWarning.YELLOW_ARGB]. */
internal val VolumeYellow = Color(VolumeWarning.YELLOW_ARGB)

/**
 * "Above 100%: loud sound can distort and hurt your ears": a line under the volume figure, a warning
 * icon in the yellow, a polite live region for a screen reader. Never a dialog, never takes a click
 * or a key: the pointer passes through it. Gone after the rule's hold, a repeat restarts it by [line]'s id.
 */
@Composable
internal fun BoxScope.VolumeWarningLine(line: VolumeWarnLine, text: String, onDone: () -> Unit) {
    LaunchedEffect(line.id) {
        delay(line.holdMs)
        onDone()
    }
    Row(
        Modifier.align(Alignment.TopCenter).padding(top = 132.dp, start = 16.dp, end = 16.dp).widthIn(max = 420.dp)
            .clip(RoundedCornerShape(20.dp)).background(PlayerTonal).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TmIcons.Warning, null, tint = VolumeYellow, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** The right edge, centred, whichever way the text runs: the phone's and the web's rail are fixed right too. */
internal val RightCentre = Alignment { size, space, _ ->
    androidx.compose.ui.unit.IntOffset(space.width - size.width, (space.height - size.height) / 2)
}

/**
 * The hold's speed rail at the right of the picture (HX105), as on the phone: fastest at the top,
 * the step the hold plays at lit and the others dim. Moving the held pointer up or down steps it.
 * Right in a right-to-left language as well.
 */
@Composable
private fun BoxScope.HoldRailColumn(current: Float) {
    Column(
        Modifier.align(RightCentre).absolutePadding(right = 40.dp).clip(RoundedCornerShape(22.dp)).background(PlayerTonal)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HoldRail.SPEEDS.asReversed().forEach { step ->
            val lit = step == current
            Box(Modifier.size(width = 52.dp, height = 40.dp), contentAlignment = Alignment.Center) {
                Text(
                    TouchPrefs.holdLabel(step),
                    color = Color.White.copy(alpha = if (lit) 1f else 0.45f),
                    fontSize = 15.sp,
                    fontWeight = if (lit) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

private val BottomStartOrigin = TransformOrigin(0f, 1f)
private val BottomEndOrigin = TransformOrigin(1f, 1f)

/** A chip or card in a corner of the picture: it grows from [from] as it comes and goes back into it. */
@Composable
private fun Chipped(visible: Boolean, modifier: Modifier, from: TransformOrigin, content: @Composable () -> Unit) {
    val motion = rememberMotion()
    val state = remember { MutableTransitionState(false) }.apply { targetState = visible }
    AnimatedVisibility(
        state,
        modifier.inert(!visible),
        enter = PlayerMotion.chipIn(motion, from),
        exit = PlayerMotion.chipOut(motion, from),
    ) { content() }
}

/** How long a flash over the picture is read before it fades. */
private const val FLASH_HOLD_MS = 650L

/** "Resuming from 1:02:14" with Start over beside it (A4.8), for eight seconds. */
@Composable
internal fun BoxScope.ResumeNotice(from: Long, lifted: Boolean, onStartOver: () -> Unit, onTimeout: () -> Unit, visible: Boolean = true) {
    val s = LocalStrings.current
    LaunchedEffect(from) {
        delay(8_000)
        onTimeout()
    }
    Chipped(visible, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = if (lifted) 120.dp else 24.dp), BottomStartOrigin) {
        Row(
            Modifier.clip(CircleShape).background(Color(0xCC1C1C1E)).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.playerResumingFrom(SeekMath.clock(from)), color = Color.White, fontSize = 14.sp)
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onStartOver) { Text(s.playerStartOver) }
        }
    }
}

/**
 * A4.7: the next episode, offered in the last half minute. The only next-episode prompt while the
 * picture is still playing: the countdown in [StatusSheet] shows only when the video has ended
 * without this card having been up (a seek to the very end, or no known length), see the end
 * handler in PlayerScreen.
 */
@Composable
internal fun BoxScope.NextUpCard(label: String, secondsLeft: Int, lifted: Boolean, onPlayNow: () -> Unit, onHide: () -> Unit, visible: Boolean = true) {
    val s = LocalStrings.current
    Chipped(visible, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (lifted) 120.dp else 24.dp), BottomEndOrigin) {
        Surface(shape = RoundedCornerShape(12.dp), color = NextUpSurface, modifier = Modifier.width(300.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(s.playerNextUp(label), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.playerNextIn(secondsLeft), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row {
                    TextButton(onClick = onPlayNow) { Text(s.playerPlayNow) }
                    TextButton(onClick = onHide) { Text(s.commonHide) }
                }
            }
        }
    }
}

/** The next-up card's surface, which the skip pill shares so the two read as one family. */
private val NextUpSurface = Color(0xE61C1C1E)

/** The pill's words for [segment]: an intro the viewer marked says so, the rest by kind. */
internal fun skipLabel(segment: SkipSegment, s: com.tmplayer.i18n.Strings): String =
    if (segment.source == SkipSource.Mark || segment.source == SkipSource.Guess) s.playerSkipIntroMark else skipLabel(segment.kind, s)

/** The words on the pill for each kind of segment: "Skip intro", "Skip credits" and the rest. */
internal fun skipLabel(kind: SkipKind, s: com.tmplayer.i18n.Strings): String = when (kind) {
    SkipKind.Intro -> s.playerSkipIntro
    SkipKind.Recap -> s.playerSkipRecap
    SkipKind.Opening -> s.playerSkipOpening
    SkipKind.Ending -> s.playerSkipEnding
    SkipKind.Credits -> s.playerSkipCredits
    SkipKind.Preview -> s.playerSkipPreview
}

/**
 * "Skip intro", in the corner the next-up card uses, for as long as the playhead is inside the
 * segment. It is drawn outside the controls overlay, so it stays when they fade, and rises above
 * the bar ([lifted]) when they are up, as the card does. G does the same; the tooltip says so,
 * since the "?" sheet is a long way from the moment it is wanted.
 */
@Composable
internal fun BoxScope.SkipPill(
    segment: SkipSegment,
    lifted: Boolean,
    onSkip: () -> Unit,
    /** Seconds left on a countdown for a stretch set to skip by itself, with a Cancel beside the words. */
    secondsLeft: Int? = null,
    onCancel: () -> Unit = {},
    visible: Boolean = true,
) {
    val s = LocalStrings.current
    val label = if (secondsLeft == null) skipLabel(segment, s) else s.playerSkipIn(secondsLeft)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Chipped(visible, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (lifted) 120.dp else 24.dp), BottomEndOrigin) {
        Tip("$label (G)") {
            Row(
                Modifier.testTag("skip-pill").height(44.dp).clip(RoundedCornerShape(22.dp))
                    .pressScale(hover, Micro.PillPressScale)
                    .background(NextUpSurface)
                    .background(if (hovered) OverlayHover else Color.Transparent)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                    .overlayFocusRing(hover, RoundedCornerShape(22.dp))
                    .hoverable(hover)
                    .clickable(interactionSource = hover, indication = LocalIndication.current, role = Role.Button, onClick = onSkip)
                    .padding(start = 20.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (secondsLeft == null) {
                    Icon(TmIcons.SkipNext, null, tint = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    // Its own target: a click on Cancel does not also skip.
                    Text(
                        L.commonCancel,
                        color = Tone.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        // no-press: a text link on the skip chip
                        modifier = Modifier.testTag("skip-cancel").clip(RoundedCornerShape(12.dp)).clickable(onClick = onCancel)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * "Back to 12:34" after a long jump ([com.tmplayer.player.SeekUndo]): bottom left, where the
 * resume notice sits, since it answers the same question (where was I?). Grows from its corner,
 * sinks a little under the press, and takes the viewer back.
 * Shift+Backspace does the same; the tooltip says so.
 */
@Composable
internal fun BoxScope.UndoSeekChip(backToMs: Long, lifted: Boolean, onUndo: () -> Unit, visible: Boolean = true) {
    val s = LocalStrings.current
    val label = s.playerBackTo(SeekMath.clock(backToMs))
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Chipped(visible, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = if (lifted) 120.dp else 24.dp), BottomStartOrigin) {
        Tip("$label (${s.keysShiftBackspace})") {
            Row(
                Modifier.testTag("undo-seek")
                    .height(44.dp).clip(RoundedCornerShape(22.dp))
                    .pressScale(interaction, Micro.PillPressScale)
                    .background(NextUpSurface)
                    .background(if (hovered) OverlayHover else Color.Transparent)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                    .overlayFocusRing(interaction, RoundedCornerShape(22.dp))
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onUndo)
                    .padding(start = 14.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TmIcons.History, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** "Episodes" with its glyph, a pill on the bar: words, since a stack of frames alone says little. */
@Composable
private fun EpisodesButton(onClick: () -> Unit) {
    val s = LocalStrings.current
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.padding(start = 8.dp).height(44.dp).videoGlass(CircleShape)
            .pressScale(hover, Micro.PillPressScale)
            .background(if (hovered) OverlayHover else Color.Transparent)
            .overlayFocusRing(hover, CircleShape)
            .hoverable(hover)
            .clickable(interactionSource = hover, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(TmIcons.Episodes, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(s.episodesTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/**
 * The episode list over the dimmed picture: [com.tmplayer.ui.player.EpisodesPanel] in the player's
 * dialog surface. A click on the dim or Esc (the player's key handler) closes it; the arrow keys
 * walk it, as Tab does, with the episode playing focused first.
 */
@Composable
internal fun BoxScope.EpisodesSheet(
    state: com.tmplayer.ui.player.EpisodesState,
    watch: com.tmplayer.ui.browse.SeriesWatch,
    actions: com.tmplayer.ui.player.EpisodesActions,
    onClose: () -> Unit,
    /** False while the panel leaves: it goes back the way it came. */
    visible: Boolean = true,
) {
    val s = LocalStrings.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    // A panel at the end, about a third of the window (380 to 520 dp), full height, as the television's
    // and the tablet's is: a Part from the end edge over the dimming picture.
    val motion = rememberMotion()
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    AnimatedVisibility(
        visible,
        Modifier.matchParentSize(),
        enter = PlayerMotion.fadeIn(Motion.Role.Part, motion),
        exit = PlayerMotion.fadeOut(Motion.Role.Part, motion),
    ) {
    BoxWithConstraints(
        Modifier.fillMaxSize().inert(!visible).background(FloatingTone.scrim).scrimDismiss(onClose),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val width = (maxWidth * 0.32f).coerceIn(380.dp, 520.dp).coerceAtMost(maxWidth)
        Surface(
            shape = RoundedCornerShape(topStart = com.tmplayer.ui.theme.Corner.ExtraLarge, bottomStart = com.tmplayer.ui.theme.Corner.ExtraLarge),
            color = FloatingTone.dialog,
            border = floatingBorder(),
            modifier = Modifier
                .animateEnterExit(enter = PlayerMotion.panelIn(motion, rtl), exit = PlayerMotion.panelOut(motion, rtl))
                .width(width)
                .fillMaxHeight()
                .testTag(EPISODES_PANEL_TAG)
                // A click inside the panel is the panel's, not the dim's.
                .swallowClicks()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val direction = when (event.key) {
                        Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                        Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                        Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
                        Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
                        else -> return@onPreviewKeyEvent false
                    }
                    focus.moveFocus(direction)
                    true
                },
        ) {
            com.tmplayer.ui.player.EpisodesPanel(
                state = state,
                watch = watch,
                actions = actions,
                modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                focusCurrent = true,
                surface = FloatingTone.dialog,
                trailing = { com.tmplayer.ui.components.CloseButton(onClose) },
            )
        }
    }
    }
}

/** B3.4 item 4: what a tester's report needs, refreshed while open. */
@Composable
internal fun BoxScope.DetailsPanel(rows: () -> List<Pair<String, String>>, onClose: () -> Unit) {
    val s = LocalStrings.current
    var lines by remember { mutableStateOf(rows()) }
    val read by rememberUpdatedState(rows)
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            lines = read()
        }
    }
    Surface(
        Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 16.dp).width(400.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xE61C1C1E),
    ) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.playerDetails, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                com.tmplayer.ui.components.CloseButton(onClose)
            }
            Spacer(Modifier.height(8.dp))
            lines.forEach { (label, value) ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.width(150.dp))
                    Text(value, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * What "Copy details" puts on the clipboard for a failed video: the app and system, the sentence
 * the sheet says, and the failed format with the decoders mpv lists for it ([MpvFormats]). Not the
 * video's title or the chat's name (AGENTS.md privacy): a report needs the format, not the file.
 */
internal fun failureDetails(phase: Phase.Failed): String = buildString {
    appendLine("TMPlayer ${com.tmplayer.desktop.BuildInfo.VERSION}, ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})")
    appendLine(phase.message)
    if (phase.details.isNotBlank()) appendLine(phase.details)
}.trimEnd()

/** The loading, error, countdown, "Still watching?" and finished sheets over the picture. */
@Composable
internal fun BoxScope.StatusSheet(
    phase: Phase,
    title: String,
    subtitle: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onWatchAgain: () -> Unit,
    onPlayNext: (MediaItem) -> Unit,
    onCancelNext: () -> Unit,
    onKeepWatching: () -> Unit = {},
    /** For a video refused for room ([Phase.Failed.noRoom]): Downloads, with Free up space up. */
    onFreeUpSpace: (() -> Unit)? = null,
    /** What to call the episode a countdown or "Still watching?" offers: see [labelFor]. */
    nextLabel: (MediaItem) -> String = { Episodes().labelFor(it) },
    /** The screen after the last video (HX107): shown for [Phase.Finished] when given. */
    end: com.tmplayer.ui.player.PlayerEndState? = null,
    onPlayOther: (MediaItem) -> Unit = {},
) {
    val s = LocalStrings.current
    if (phase == Phase.Playing || phase is Phase.Loading) return
    if (phase == Phase.Finished && end != null) {
        Box(Modifier.matchParentSize().swallowClicks()) {
            com.tmplayer.ui.player.PlayerEndScreen(end, com.tmplayer.ui.player.PlayerEndActions(onWatchAgain, onBack, onPlayOther))
        }
        return
    }
    Box(Modifier.matchParentSize().background(Color(0xCC000000)).swallowClicks(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            when (phase) {
                // The pre-roll has a screen of its own: see LoaderSheet.
                is Phase.Loading -> Unit
                is Phase.Failed -> {
                    Text(phase.message, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                    // The failed format in one plain line (EG-F37), from mpv's track list: nothing
                    // for an error before any format was known.
                    if (phase.format.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(phase.format, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.testTag("failed-format"))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        // Short of room, trying again finds the same drive: the first button is
                        // the one that makes room, focused so Enter takes it.
                        if (phase.noRoom && onFreeUpSpace != null) {
                            val free = remember { FocusRequester() }
                            PressButton(onClick = onFreeUpSpace, modifier = Modifier.focusRequester(free)) { Text(s.downloadsFreeUpSpace) }
                            Spacer(Modifier.width(8.dp))
                            LaunchedEffect(phase) { val _ = runCatching { free.requestFocus() } }
                        }
                        // Otherwise Try again takes the keyboard, so Enter answers the sheet.
                        val retry = remember { FocusRequester() }
                        PressTextButton(onClick = onRetry, modifier = Modifier.focusRequester(retry)) { Text(s.commonTryAgain) }
                        PressTextButton(onClick = onBack) { Text(s.commonBack) }
                        if (!(phase.noRoom && onFreeUpSpace != null)) LaunchedEffect(phase) { val _ = runCatching { retry.requestFocus() } }
                    }
                    // The logs to send with a report of it: saved and shown, or straight to GitHub.
                    Spacer(Modifier.height(8.dp))
                    com.tmplayer.desktop.ui.SendLogsActions()
                    // What went wrong, in words a report or a forum post can carry.
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    var copied by remember(phase) { mutableStateOf(false) }
                    PressTextButton(onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(failureDetails(phase)))
                        copied = true
                    }, modifier = Modifier.testTag("copy-details")) { Text(if (copied) s.playerDetailsCopied else s.playerCopyDetails) }
                }
                is Phase.Countdown -> {
                    Text(s.playerNextUp(nextLabel(phase.next)), color = Color.White, fontSize = 17.sp)
                    Text(s.playerStartingIn(phase.seconds), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        val now = remember { FocusRequester() }
                        PressTextButton(onClick = { onPlayNext(phase.next) }, modifier = Modifier.focusRequester(now)) { Text(s.playerPlayNow) }
                        PressTextButton(onClick = onCancelNext) { Text(s.commonCancel) }
                        // Keyed on the episode, not the second, so the count does not steal focus each tick.
                        LaunchedEffect(phase.next) { val _ = runCatching { now.requestFocus() } }
                    }
                }
                Phase.Finished -> {
                    Text(s.playerTheEnd, color = Color.White, fontSize = 15.sp)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        val again = remember { FocusRequester() }
                        PressTextButton(onClick = onWatchAgain, modifier = Modifier.focusRequester(again)) { Text(s.playerWatchAgain) }
                        PressTextButton(onClick = onBack) { Text(s.commonBack) }
                        LaunchedEffect(Unit) { val _ = runCatching { again.requestFocus() } }
                    }
                }
                is Phase.StillWatching -> {
                    Text(s.playerStillWatching, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(phase.why, color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, textAlign = TextAlign.Center)
                    val code = phase.next?.let(nextLabel)
                    Text(
                        code?.let { s.playerNextUp(it) } ?: s.playerPausedEverything,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    val keep = remember { FocusRequester() }
                    Row {
                        PressButton(onClick = onKeepWatching, modifier = Modifier.focusRequester(keep)) { Text(s.playerKeepWatching) }
                        Spacer(Modifier.width(8.dp))
                        PressTextButton(onClick = onBack) { Text(s.commonBack) }
                    }
                    // Enter answers it from the keyboard, as the remote's OK does on TV.
                    LaunchedEffect(phase) { val _ = runCatching { keep.requestFocus() } }
                }
                Phase.Playing -> Unit
            }
        }
    }
}

/**
 * The "?" sheet. Two columns on a window wide enough for them, so the whole table fits a 720p
 * window without scrolling; one column, scrolling, on a narrow one.
 */
@Composable
internal fun BoxScope.ShortcutSheet(onClose: () -> Unit, mac: Boolean = false, wheelSeeks: Boolean = false) {
    val s = LocalStrings.current
    BoxWithConstraints(
        Modifier.matchParentSize().background(FloatingTone.scrim).scrimDismiss(onClose),
        contentAlignment = Alignment.Center,
    ) {
        val groups = PlayerKeys.sheetGroups(mac, wheelSeeks)
        val twoColumns = maxWidth >= 900.dp
        // A dialog like any other, so it has the edge and corner the television's key sheet has.
        Surface(
            shape = Floating.DialogShape,
            color = FloatingTone.dialog,
            border = floatingBorder(),
            modifier = Modifier.widthIn(max = if (twoColumns) 1040.dp else 560.dp).padding(16.dp),
        ) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.playerShortcuts, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    com.tmplayer.ui.components.CloseButton(onClose)
                }
                Spacer(Modifier.height(12.dp))
                @Composable
                fun Group(heading: String, part: List<Pair<String, String>>) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                        Text(heading, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                        part.forEach { (what, keys) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text(what, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                                Text(keys, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                            }
                        }
                    }
                }
                if (twoColumns) {
                    // The first two groups down the left, the window and the rarely used down the right.
                    Row {
                        Column(Modifier.weight(1f)) { groups.take(2).forEach { (name, part) -> Group(name, part) } }
                        Spacer(Modifier.width(32.dp))
                        Column(Modifier.weight(1f)) { groups.drop(2).forEach { (name, part) -> Group(name, part) } }
                    }
                } else {
                    groups.forEach { (name, part) -> Group(name, part) }
                }
            }
        }
    }
}

/** The command key as this OS spells it in a hint: Cmd on a Mac, where [PlayerKeys] reads Cmd, Ctrl elsewhere. */
private fun commandKey(s: Strings): String = if (OsInfo.isMac) s.keysCmd else s.keysCtrl

/**
 * The centre transport: [Previous episode] [Back 10] [Play or Pause] [Forward 10] [Next episode],
 * five slots of fixed size, so Play and Pause stand on the middle of the picture whatever is
 * missing: the first episode has no Previous, the last no Next, a single video neither, and each
 * keeps its slot (empty: nothing to focus, nothing for a screen reader) rather than letting the
 * row shrink and push Play off the middle. The skips take [PlayerKeys.SEEK_MEDIUM_MS], J and L.
 */
@Composable
internal fun PlayerTransport(
    status: PlaybackStatus,
    previousHint: String?,
    nextHint: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSkip: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val step = PlayerKeys.SEEK_MEDIUM_MS
    val seconds = (step / 1000).toInt()
    Row(
        modifier.testTag("transport"),
        horizontalArrangement = Arrangement.spacedBy(TRANSPORT_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportSlot(previousHint != null) {
            OverlayButton(TmIcons.SkipPrevious, previousHint.orEmpty(), onPrevious, size = TRANSPORT_SIDE, tonal = true, modifier = Modifier.testTag("previous-episode"))
        }
        SkipButton(forward = false, label = "${s.notifySeekBack(seconds)} (J)", seconds = seconds, modifier = Modifier.testTag("skip-back")) { onSkip(-step) }
        Spacer(Modifier.width(PLAY_GAP - TRANSPORT_GAP))
        PlayPauseButton(status, onTogglePlay)
        Spacer(Modifier.width(PLAY_GAP - TRANSPORT_GAP))
        SkipButton(forward = true, label = "${s.notifySeekForward(seconds)} (L)", seconds = seconds, modifier = Modifier.testTag("skip-forward")) { onSkip(step) }
        TransportSlot(nextHint != null) {
            OverlayButton(TmIcons.SkipNext, nextHint.orEmpty(), onNext, size = TRANSPORT_SIDE, tonal = true, modifier = Modifier.testTag("next-episode"))
        }
    }
}

/**
 * The mini player's controls, in a window as small as [com.tmplayer.desktop.os.MiniGeometry.MIN_SHORT]
 * a side: back to full size and close in the corners, Previous, Play and Next in the middle, and the
 * timebar alone along the bottom. No words: the picture is small, and the tooltips name each one.
 */
@Composable
private fun BoxScope.MiniControls(
    status: PlaybackStatus,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    episodes: Episodes,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onEpisode: (MediaItem) -> Unit,
    onSeekTo: (Long) -> Unit,
    onHoverControls: (Boolean) -> Unit,
) {
    val s = LocalStrings.current
    val previous = episodes.previous
    val next = episodes.next
    Box(Modifier.align(Alignment.TopStart).padding(8.dp).hoverReport(onHoverControls)) {
        OverlayButton(TmIcons.PictureInPicture, s.playerMiniExpand, onExpand, tonal = true, modifier = Modifier.testTag("mini-expand"))
    }
    Box(Modifier.align(Alignment.TopEnd).padding(8.dp).hoverReport(onHoverControls)) {
        OverlayButton(TmIcons.Close, s.playerMiniClose, onClose, tonal = true, modifier = Modifier.testTag("mini-close"))
    }
    Row(
        Modifier.align(Alignment.Center).hoverReport(onHoverControls),
        horizontalArrangement = Arrangement.spacedBy(TRANSPORT_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Fixed slots, as the full transport's, so Play stays in the middle.
        Box(Modifier.size(MINI_SIDE.dp)) {
            if (previous != null) {
                OverlayButton(TmIcons.SkipPrevious, s.playerPreviousEpisodeHint(s.playerPreviousUp(episodes.labelFor(previous))), { onEpisode(previous) }, tonal = true, modifier = Modifier.testTag("mini-previous"))
            }
        }
        PlayPauseButton(status, onTogglePlay, TRANSPORT_SIDE)
        Box(Modifier.size(MINI_SIDE.dp)) {
            if (next != null) {
                OverlayButton(TmIcons.SkipNext, s.playerNextEpisodeHint(s.playerNextUp(episodes.labelFor(next))), { onEpisode(next) }, tonal = true, modifier = Modifier.testTag("mini-next"))
            }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(MiniScrimHeight).background(BottomScrim))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().hoverReport(onHoverControls).padding(horizontal = 12.dp, vertical = 4.dp)) {
        TimeBar(positionMs(), status.durationMs, bufferedMs(), onSeekTo)
    }
}

/** [OverlayButton]'s own size, which the mini player's side buttons keep. */
private const val MINI_SIDE = 40
private val MiniScrimHeight = 56.dp

/** One side slot of the transport: [content] when there is one, else the same room left empty. */
@Composable
private fun TransportSlot(present: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.size(TRANSPORT_SIDE.dp), contentAlignment = Alignment.Center) {
        if (present) content()
    }
}

/**
 * A skip button: Hugeicons' ring and arrow (its "10 sec" glyph without the 10) with the step drawn
 * where the 10 stood, on a glass disc like its neighbours (design/player-glass). The ring is half
 * the disc wide, as the reference's.
 */
@Composable
private fun SkipButton(forward: Boolean, label: String, seconds: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Tip(label) {
        Box(
            modifier.size(TRANSPORT_SIDE.dp).videoGlass(CircleShape)
                .pressScale(hover)
                .background(if (hovered) OverlayHover else Color.Transparent)
                .overlayFocusRing(hover, CircleShape)
                .hoverable(hover)
                .clickable(interactionSource = hover, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            val glyph = (TRANSPORT_SIDE * SKIP_GLYPH_SHARE).dp
            Box(Modifier.size(glyph), contentAlignment = Alignment.Center) {
                Icon(if (forward) TmIcons.JumpForwardRing else TmIcons.JumpBackRing, null, tint = Color.White, modifier = Modifier.size(glyph))
                // Hugeicons centres its own figure a unit under the ring's centre, clear of the arrowhead.
                Text(
                    seconds.toString(),
                    color = Color.White,
                    fontSize = 11.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.offset(y = glyph / 24f),
                )
            }
        }
    }
}

/**
 * The transport's sizes (design/player-glass): the side buttons in dp, play 1.4 times them, the gap
 * between the five slots, and the wider one either side of play (the reference's jump-to-play air,
 * held to a desktop window). The skip glyph's box is this share of its disc.
 */
internal const val TRANSPORT_SIDE = 56
private const val PLAY_SIDE = 78
private val TRANSPORT_GAP = 16.dp
private val PLAY_GAP = 40.dp
private const val SKIP_GLYPH_SHARE = 0.6f

/**
 * The centre play and pause button. Its own change is the only answer to a pause or a resume:
 * the glyph turns over with a short scale and fade (at once with reduced motion), and a screen
 * reader hears "Paused" or "Playing" as it changes.
 */
@Composable
private fun PlayPauseButton(status: PlaybackStatus, onTogglePlay: () -> Unit, size: Int = PLAY_SIDE) {
    val s = LocalStrings.current
    Tip("${if (status.playing) s.playerPause else s.playerPlay} (${s.keysSpaceK})") {
        val interactions = remember { MutableInteractionSource() }
        Box(
            Modifier.size(size.dp).videoGlass(CircleShape)
                .pressScale(interactions)
                .overlayFocusRing(interactions, CircleShape)
                .clickable(interactionSource = interactions, indication = LocalIndication.current, role = Role.Button, onClick = onTogglePlay)
                .testTag("play-pause")
                .semantics {
                    stateDescription = if (status.playing) s.playerPlaying else s.playerPaused
                    liveRegion = LiveRegionMode.Polite
                },
            contentAlignment = Alignment.Center,
        ) {
            if (status.buffering) {
                CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
            } else {
                val label = if (status.playing) s.playerPause else s.playerPlay
                SwapIcon(
                    if (status.playing) TmIcons.PauseSolid else TmIcons.PlaySolid,
                    Color.White,
                    (size * 0.7f).dp,
                    Modifier.semantics { contentDescription = label },
                )
            }
        }
    }
}

/** A group's title over its rows in the menu, under a line. */
@Composable
private fun Group(text: String) {
    HorizontalDivider()
    StereoHeading(text)
}

/** A group's title inside the 3D video page and the menu. */
@Composable
private fun StereoHeading(text: String) {
    Text(
        text,
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** The glasses a [view] is for, as the 3D page and its flash name them. */
internal fun stereoGlassesLabel(view: Stereo3d.View): String = when (view) {
    Stereo3d.View.RedCyan -> L.playerStereoRedCyan
    Stereo3d.View.GreenMagenta -> L.playerStereoGreenMagenta
    Stereo3d.View.YellowBlue -> L.playerStereoYellowBlue
    Stereo3d.View.OneEye -> L.playerStereoOneEye
    Stereo3d.View.Vr -> L.playerStereoVr
}

/** The 3D line's detail on the menu's first page: Off, or the layout and the glasses. */
internal fun stereoSummary(stereo: Stereo3d): String = when (stereo.layout) {
    Stereo3d.Layout.Off -> L.commonOff
    Stereo3d.Layout.SideBySide -> L.playerStereoDetail(L.playerStereoSideBySide, stereoGlassesLabel(stereo.view))
    Stereo3d.Layout.TopBottom -> L.playerStereoDetail(L.playerStereoTopBottom, stereoGlassesLabel(stereo.view))
    Stereo3d.Layout.RowInterleaved -> L.playerStereoDetail(L.playerStereoRows, stereoGlassesLabel(stereo.view))
    Stereo3d.Layout.ColumnInterleaved -> L.playerStereoDetail(L.playerStereoColumns, stereoGlassesLabel(stereo.view))
}

/** The episode panel's test tag, for the layout tests. */
internal const val EPISODES_PANEL_TAG = "episodes-panel"
