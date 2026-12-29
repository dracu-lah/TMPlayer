package com.tmplayer.player

import androidx.compose.ui.platform.testTag
import com.tmplayer.ui.components.tvField
import com.tmplayer.ui.components.glideSegmentColors
import com.tmplayer.ui.components.glideSegments
import com.tmplayer.ui.components.glideSlot
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.StepList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Text as M3Text
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.R
import com.tmplayer.data.FormatFacts
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.online.DownloadResult
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.OnlineWords
import com.tmplayer.online.SearchResult
import com.tmplayer.online.SubtitleHit
import com.tmplayer.online.TranslationState
import com.tmplayer.online.SubtitleNotice
import com.tmplayer.online.SubtitleTarget
import com.tmplayer.player.browse.SubtitleBrowserSheet
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.SubtitlePreview
import com.tmplayer.ui.components.SubtitleSliderRow
import com.tmplayer.ui.components.TmSwitch
import com.tmplayer.ui.components.ChoiceColumns
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSection
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.LocalChoiceWide
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * The audio and subtitle chooser, and the subtitles' "Search online" results, drawn as the
 * language picker's modal ([ChoiceSheet]) over the dimmed video on a phone and a television alike.
 *
 * Choosing a track acts on the one tap or press and closes. Below the tracks sit the timing lines
 * (earlier, later, reset) and, for subtitles, their look. Those act in place and leave the picker
 * open where it was scrolled to, so a line can be nudged a tenth at a time while it plays behind
 * the dimmed list, and the look changes on the subtitles as they are chosen.
 *
 * For subtitles, "Search online" sits under the tracks and turns the panel into what OpenSubtitles
 * (and SubDL, with the viewer's key) has for the video. Downloads work without signing in; what
 * stands in the way (the day's downloads spent, with or without an account, the service
 * unavailable) is said above the results, and the results it blocks are greyed out. Back returns
 * from the results to the tracks; Close at the bottom closes the picker from either page.
 *
 * A fragment on the activity's back stack, so the player knows the picker is up ([isOpen]) and
 * holds its controls while it is. The panel itself is a window of its own (a dialog), which takes
 * the remote's keys away from the player while it is up: nothing behind it seeks or pauses.
 */
@UnstableApi
class TrackPickerFragment : Fragment() {

    private val trackType: Int get() = requireArguments().getInt(ARG_TRACK_TYPE)
    private val host: TrackPickerHost? get() = activity as? TrackPickerHost

    /** A track to choose, its name and, under it, what tells it apart from a namesake. */
    private class Option(
        val group: Tracks.Group?,
        val trackIndex: Int,
        val label: String,
        val detail: String? = null,
        /** What a sound track declares (Atmos, DTS, 5.1 and so on), drawn as pills under the name; empty for the rest. */
        val tags: List<FormatFacts.Tag> = emptyList(),
        /** The service the line is about, drawn as its badge in the icon's place (HX93). */
        val service: com.tmplayer.ui.components.Service? = null,
    )

    private enum class Page { Tracks, Online, Msone, SubMaker, Chat, Files }

    /** The groups a page's lines fall into, in order, with the heading each one carries. */
    private enum class Group(val heading: () -> String?) {
        Tracks({ null }),
        Online({ null }),
        Timing({ L.tracksSectionTiming }),
        Look({ L.tracksSectionLook }),
    }

    /** One line of either page, drawn as the phone's or the television's row. */
    private class Line(
        val key: Any,
        val title: String,
        val detail: String? = null,
        val selected: Boolean? = null,
        val icon: ImageVector? = null,
        val enabled: Boolean = true,
        val group: Group = Group.Tracks,
        val tags: List<FormatFacts.Tag> = emptyList(),
        /** The service the line is about, drawn as its badge in the icon's place (HX93). */
        val service: com.tmplayer.ui.components.Service? = null,
        val onClick: () -> Unit,
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // Not named Content: inside apply that resolves to ComposeView.Content, which draws
            // this same lambda again, and the player died of a stack overflow on every TV.
            setContent { TMPlayerTheme { PickerPanel() } }
        }

    /** Closes the picker from any page. */
    private fun close() {
        val fm = parentFragmentManager
        if (isAdded && !fm.isStateSaved) fm.popBackStack(BACK_STACK, FragmentManager.POP_BACK_STACK_INCLUSIVE)
    }

    @Composable
    private fun PickerPanel() {
        val startOnline = requireArguments().getBoolean(ARG_ONLINE)
        val startOnFiles = requireArguments().getBoolean(ARG_FILES)
        var page by remember { mutableStateOf(if (startOnFiles) Page.Files else if (startOnline) Page.Online else Page.Tracks) }
        val touch = isTouch()
        val closeFocus = remember { FocusRequester() }
        val firstFocus = remember { FocusRequester() }

        // From the results, Back is a step back to the tracks; from the tracks it closes. The
        // panel is a dialog window of its own, so Back reaches it as the dialog's dismissal
        // (onDismiss below), never this fragment; a BackHandler here was never asked.
        val back: () -> Unit = { if (startOnline) close() else page = Page.Tracks }

        // The files posted in the chat are looked for once, as the subtitles open: the entry appears
        // when there are some, and never moves the focus. Sound has none.
        if (trackType == C.TRACK_TYPE_TEXT) {
            LaunchedEffect(Unit) {
                chatHits = try {
                    host?.chatSubtitles().orEmpty()
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.tmplayer.platform.JobFailures.handle("chatSubtitles", e)
                    emptyList()
                }
            }
        }

        when (page) {
            Page.Tracks -> {
                // Bumped by every in-place line, so the timing and look figures under them redraw.
                var tick by remember { mutableIntStateOf(0) }
                val title = if (trackType == C.TRACK_TYPE_AUDIO) L.tracksAudioLanguage else L.tracksSubtitles
                ChoiceSheet(title = title, onDismiss = ::close, onClose = ::close, closeFocus = closeFocus, ignoreRelease = !touch, fullScreen = true) {
                    @Suppress("UNUSED_EXPRESSION") tick
                    val lookIcon = ImageVector.vectorResource(R.drawable.ic_subtitles)
                    // Worked out once per change, not on every recomposition: building the lines reads
                    // every track's format, names and tags it, and a file with fifty subtitle tracks did
                    // all of that again each time the sheet recomposed (a TV stick's main thread, 1.28.3).
                    // What it reads that is not state (the player's tracks, the sync figures) only moves
                    // with [tick], which every in-place line bumps, and the chat's files with [chatHits].
                    val lines = remember(tick, chatHits) {
                        trackLines(
                            onChat = { page = Page.Chat },
                            onOnline = { page = Page.Online },
                            onMsone = { page = Page.Msone },
                            onSubmaker = { page = Page.SubMaker },
                            onFiles = { page = Page.Files },
                            onInPlace = { tick++ },
                            lookIcon = lookIcon,
                        )
                    }
                    Lines(
                        lines,
                        firstFocus,
                        focusKey = lines.firstOrNull { it.selected == true }?.key ?: lines.firstOrNull()?.key,
                        onInPlace = { tick++ },
                        version = tick,
                    )
                    // Inside the dialog's own composition: asked from outside, the request came
                    // before the lines existed, and the window's own focus fell on the first line
                    // (Off) instead of the track playing.
                    FocusOnOpen(firstFocus)
                }
            }
            Page.Online -> OnlinePage(closeFocus, firstFocus, back, msone = false, onFiles = { page = Page.Files })
            Page.Msone -> OnlinePage(closeFocus, firstFocus, { page = Page.Tracks }, msone = true, onFiles = { page = Page.Files })
            Page.SubMaker -> OnlinePage(closeFocus, firstFocus, { page = Page.Tracks }, msone = false, submaker = true, onFiles = { page = Page.Files })
            Page.Files -> {
                val browse = host?.subtitleBrowse
                if (browse == null) {
                    LaunchedEffect(Unit) { page = Page.Tracks }
                } else {
                    SubtitleBrowserSheet(
                        browse = browse,
                        systemPicker = host?.pickSubtitleFile?.let { pick -> { close(); pick() } },
                        onLeave = { if (startOnFiles) close() else page = Page.Tracks },
                        onClose = ::close,
                        onPick = { file ->
                            host?.loadSubtitlePath(file)
                            close()
                        },
                    )
                }
            }
            Page.Chat -> ChatPage(closeFocus, firstFocus) { if (chatHits.isEmpty() || startOnline) close() else page = Page.Tracks }
        }
    }

    // ---- the tracks ---------------------------------------------------------------------------

    private fun trackLines(onChat: () -> Unit, onOnline: () -> Unit, onMsone: () -> Unit, onSubmaker: () -> Unit, onFiles: () -> Unit, onInPlace: () -> Unit, lookIcon: ImageVector): List<Line> {
        val host = host ?: return emptyList()
        val player = host.trackPlayer ?: return emptyList()
        // Tracks the player cannot decode on this device: listed dimmed below, so a file with only
        // those is not told it has none (and sent to search online for what it already carries).
        val unsupported = mutableListOf<Option>()
        val options = buildList {
            // Subtitles need an explicit "off"; audio always has at least one track playing.
            if (trackType == C.TRACK_TYPE_TEXT) add(Option(null, -1, L.commonOff))
            var number = 0
            for (group in player.currentTracks.groups) {
                if (group.type != trackType) continue
                for (index in 0 until group.length) {
                    val format = group.getTrackFormat(index)
                    val detail = tags(format).ifEmpty { null }?.joinToString(DOT_SEPARATOR)
                    val badges = soundTags(format)
                    if (!group.isTrackSupported(index)) {
                        unsupported += Option(group, index, describe(group, index, number + unsupported.size), detail, badges)
                        continue
                    }
                    number++
                    add(Option(group, index, describe(group, index, number - 1), detail, badges))
                }
            }
        }.let(::numberNamesakes)
        return buildList {
            AudioButtonAnswer.unknown(player.currentTracks)?.let {
                add(Line("none", it) { close() })
                return@buildList
            }
            val none = options.isEmpty() || (trackType == C.TRACK_TYPE_TEXT && options.size == 1)
            if (none && unsupported.isNotEmpty()) {
                // Only tracks this device cannot play: they are named, not hidden, and online
                // search is still offered since nothing here will show.
                unsupportedLines(unsupported).forEach(::add)
                if (trackType == C.TRACK_TYPE_TEXT) {
                    chatLine(onChat)?.let(::add)
                    onlineLine(onOnline)?.let(::add)
                    msoneLine(onMsone)?.let(::add)
                    submakerLine(onSubmaker)?.let(::add)
                    fileLines(onFiles).forEach(::add)
                }
                if (trackType == C.TRACK_TYPE_AUDIO && options.isNotEmpty()) addAll(timingLines(host, onInPlace))
                return@buildList
            }
            if (none) {
                // Audio: one track says so in plain words (AudioButtonAnswer), so the press never looks unanswered.
                add(Line("none", if (trackType == C.TRACK_TYPE_AUDIO) AudioButtonAnswer.line(options.size) ?: L.tracksNoOtherAudio else L.tracksNoSubtitles) { close() })
                // Sound can still be out of step with only the one track to choose from.
                if (trackType == C.TRACK_TYPE_AUDIO && options.isNotEmpty()) addAll(timingLines(host, onInPlace))
                // No subtitles in the file is exactly when looking online is worth it.
                if (trackType == C.TRACK_TYPE_TEXT) {
                    chatLine(onChat)?.let(::add)
                    onlineLine(onOnline)?.let(::add)
                    msoneLine(onMsone)?.let(::add)
                    submakerLine(onSubmaker)?.let(::add)
                    fileLines(onFiles).forEach(::add)
                }
                return@buildList
            }
            // One sound track: no choice to make, and the press says so rather than showing a list of one (Raju 6.3).
            if (trackType == C.TRACK_TYPE_AUDIO && options.size == 1) {
                AudioButtonAnswer.line(1)?.let { add(Line("single", it) { close() }) }
            }
            options.forEachIndexed { index, option ->
                val selected = isSelected(player.currentTracks, option)
                add(
                    Line(
                        key = "track$index",
                        title = option.label,
                        detail = listOfNotNull(if (selected) L.tracksPlayingNow else null, option.detail)
                            .ifEmpty { null }?.joinToString(DOT_SEPARATOR),
                        selected = selected,
                        tags = option.tags,
                    ) { choose(option) },
                )
            }
            unsupportedLines(unsupported).forEach(::add)
            if (trackType == C.TRACK_TYPE_TEXT) {
                chatLine(onChat)?.let(::add)
                onlineLine(onOnline)?.let(::add)
                msoneLine(onMsone)?.let(::add)
                submakerLine(onSubmaker)?.let(::add)
                fileLines(onFiles).forEach(::add)
            }
            addAll(timingLines(host, onInPlace))
            if (trackType == C.TRACK_TYPE_TEXT) addAll(styleLines(host, onInPlace, lookIcon))
        }
    }

    /** The tracks the player cannot decode here: dimmed, still focusable, saying why and doing nothing. */
    private fun unsupportedLines(tracks: List<Option>): List<Line> =
        numberNamesakes(tracks).mapIndexed { index, option ->
            Line(
                key = "unsupported$index",
                title = option.label,
                detail = listOfNotNull(L.tracksNotSupported, option.detail).joinToString(DOT_SEPARATOR),
                selected = false,
                enabled = false,
                tags = option.tags,
            ) {}
        }

    /** The subtitle files posted in this chat, found as the picker opened; empty until then and when there are none. */
    private var chatHits by mutableStateOf<List<ChatSubtitles.Hit>>(emptyList())

    /** "In this chat", once files posted next to the video have been found. */
    private fun chatLine(onChat: () -> Unit): Line? {
        if (trackType != C.TRACK_TYPE_TEXT || chatHits.isEmpty()) return null
        return Line("chat", L.tracksInChat, L.tracksInChatDetail, icon = TmIcons.Folder, group = Group.Online, onClick = onChat)
    }

    /** "Search online", in a build that carries the OpenSubtitles key. */
    private fun onlineLine(onOnline: () -> Unit): Line? {
        // The demo makes no request but to its own video host (CP35).
        if (!OnlineSubtitles.available || com.tmplayer.data.DataSandbox.active) return null
        return Line("online", L.onlineSearchOnline, L.onlineSearchOnlineDetail, icon = TmIcons.Search, service = com.tmplayer.ui.components.Service.OpenSubtitles, group = Group.Online, onClick = onOnline)
    }

    /**
     * MSone's search, in a build with the gateway key and unless hidden on this device (`msone`
     * as the SubDL key). It needs no OpenSubtitles key.
     */
    private fun msoneLine(onMsone: () -> Unit): Line? {
        if (OnlineSubtitles.current?.msoneShown != true || com.tmplayer.data.DataSandbox.active) return null
        return Line("msone", L.msoneSearch, L.msoneSearchDetail, icon = TmIcons.Search, service = com.tmplayer.ui.components.Service.MSone, group = Group.Online, onClick = onMsone)
    }

    /** SubMaker's list, once the viewer has set the address of their own under Settings, Online subtitles. */
    private fun submakerLine(onSubmaker: () -> Unit): Line? {
        if (OnlineSubtitles.current?.submakerOn != true || com.tmplayer.data.DataSandbox.active) return null
        return Line("submaker", L.submakerSearch, L.submakerSearchDetail, icon = TmIcons.Search, service = com.tmplayer.ui.components.Service.SubMaker, group = Group.Online, onClick = onSubmaker)
    }

    /** A subtitle file from the device: the lines [subtitleFileKeys] names. */
    private fun fileLines(onFiles: () -> Unit): List<Line> {
        val picker = host?.pickSubtitleFile
        return subtitleFileKeys(trackType == C.TRACK_TYPE_TEXT, host?.subtitleBrowse != null, picker != null).map { key ->
            if (key == SUBTITLE_BROWSE) {
                Line(key, L.tracksBrowseFiles, L.tracksBrowseFilesDetail, icon = TmIcons.FolderOpen, group = Group.Online, onClick = onFiles)
            } else {
                Line(key, L.playerLoadSubtitleFile, icon = TmIcons.Folder, group = Group.Online) {
                    close()
                    picker?.invoke()
                }
            }
        }
    }

    /** The offset now in force, under each timing line, so a press shows where it got to. */
    private fun timingLines(host: TrackPickerHost, onInPlace: () -> Unit): List<Line> {
        val subtitles = trackType == C.TRACK_TYPE_TEXT
        val delays = host.syncDelaysNow()
        val ms = if (subtitles) delays.subtitleMs else delays.audioMs
        val step = L.tracksDelayStep(SyncDelays.label(ms))
        fun nudge(direction: Int) {
            host.stepDelay(trackType, direction)
            onInPlace()
        }
        return listOfNotNull(
            Line("earlier", if (subtitles) L.tracksSubtitlesEarlier else L.tracksSoundEarlier, step, icon = TmIcons.ChevronLeft, group = Group.Timing) { nudge(-1) },
            Line("later", if (subtitles) L.tracksSubtitlesLater else L.tracksSoundLater, step, icon = TmIcons.ChevronRight, group = Group.Timing) { nudge(1) },
            // Greys itself out at zero, but keeps the remote: the row stays focusable.
            Line(
                key = "reset",
                title = L.tracksResetTiming,
                detail = if (ms == 0L) L.tracksDelayNone else L.tracksDelayNow(SyncDelays.label(ms)),
                icon = TmIcons.Refresh,
                enabled = ms != 0L,
                group = Group.Timing,
            ) { nudge(0) },
            host.soundEverywhere?.takeUnless { subtitles }?.let { on ->
                Line(
                    key = "everywhere",
                    title = L.playerSoundDelayEveryVideo,
                    detail = L.commonWithDetail(if (on) L.commonOn else L.commonOff, L.playerSoundDelayEveryVideoDetail),
                    icon = TmIcons.Audio,
                    group = Group.Timing,
                ) {
                    host.setSoundEverywhere(!on)
                    onInPlace()
                }
            },
        )
    }

    private fun styleLines(host: TrackPickerHost, onInPlace: () -> Unit, icon: ImageVector): List<Line> {
        val style = host.subtitleStyleNow()
        fun change(next: SubtitleStyle) {
            host.changeSubtitleStyle(next)
            onInPlace()
        }
        // Each line steps through its choices with one press, the way a remote drives them; the
        // subtitles behind the dimmed list are the preview.
        return listOfNotNull(
            // "This video only" (WP-29): only where the video has somewhere to keep a look of its own.
            host.subtitleThisVideo?.let { own ->
                Line("this_video", L.subtitlesThisVideoOnly, if (own) L.commonOn else L.commonOff, icon = icon, group = Group.Look) {
                    host.setSubtitleThisVideo(!own)
                    onInPlace()
                }
            },
            Line("size", L.tracksSubtitleSize, if (style.sizePercent > 0) percent(style.fineSizePercent) else style.size.label, icon = icon, group = Group.Look) { change(host.subtitleStyleNow().nextSize()) },
            // The size in tens, 50 to 300 per cent (T15): the remote has no slider, so a line steps it each way.
            Line("size_less", L.subtitlesSmaller, percent(style.fineSizePercent), icon = icon, enabled = style.fineSizePercent > SubtitleStyle.SIZE_MIN, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withSizePercent(it.fineSizePercent - SubtitleStyle.SIZE_STEP)) }
            },
            Line("size_more", L.subtitlesLarger, percent(style.fineSizePercent), icon = icon, enabled = style.fineSizePercent < SubtitleStyle.SIZE_MAX_PERCENT, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withSizePercent(it.fineSizePercent + SubtitleStyle.SIZE_STEP)) }
            },
            Line("colour", L.subtitlesColour, style.colour.label, icon = icon, group = Group.Look) { change(host.subtitleStyleNow().nextColour()) },
            Line("edge", L.subtitlesEdge, style.edge.label, icon = icon, enabled = !style.box, group = Group.Look) { change(host.subtitleStyleNow().nextEdge()) },
            Line("edge_less", L.commonWithDetail(L.subtitlesEdgeOpacity, L.subtitlesLessOpaque), percent(style.edgeOpacity), icon = icon, enabled = !style.box && style.edge != SubtitleEdge.None && style.edgeOpacity > 0, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withEdgeOpacity(it.edgeOpacity - OPACITY_STEP)) }
            },
            Line("edge_more", L.commonWithDetail(L.subtitlesEdgeOpacity, L.subtitlesMoreOpaque), percent(style.edgeOpacity), icon = icon, enabled = !style.box && style.edge != SubtitleEdge.None && style.edgeOpacity < 100, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withEdgeOpacity(it.edgeOpacity + OPACITY_STEP)) }
            },
            Line("box", L.tracksBackgroundBox, percent(style.boxOpacity), icon = icon, group = Group.Look) { change(host.subtitleStyleNow().nextBox()) },
            Line("box_less", L.commonWithDetail(L.tracksBackgroundBox, L.subtitlesLessOpaque), percent(style.boxOpacity), icon = icon, enabled = style.boxOpacity > 0, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withBoxOpacity(it.boxOpacity - OPACITY_STEP)) }
            },
            Line("box_more", L.commonWithDetail(L.tracksBackgroundBox, L.subtitlesMoreOpaque), percent(style.boxOpacity), icon = icon, enabled = style.boxOpacity < 100, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withBoxOpacity(it.boxOpacity + OPACITY_STEP)) }
            },
            Line("face", L.subtitlesFace, style.face.label, icon = icon, group = Group.Look) { change(host.subtitleStyleNow().nextFace()) },
            Line("weight", L.subtitlesWeight, style.weightLabel, icon = icon, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.copy(bold = !it.bold)) }
            },
            Line("position", L.tracksSubtitlePosition, if (style.positionPercent >= 0) percent(style.positionNowPercent) else style.position.label, icon = icon, group = Group.Look) { change(host.subtitleStyleNow().nextPosition()) },
            Line("position_lower", L.subtitlesLower, percent(style.positionNowPercent), icon = icon, enabled = style.positionNowPercent > 0, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withPositionPercent(it.positionNowPercent - SubtitleStyle.POSITION_STEP)) }
            },
            Line("position_higher", L.subtitlesHigher, percent(style.positionNowPercent), icon = icon, enabled = style.positionNowPercent < SubtitleStyle.POSITION_MAX, group = Group.Look) {
                host.subtitleStyleNow().let { change(it.withPositionPercent(it.positionNowPercent + SubtitleStyle.POSITION_STEP)) }
            },
            // Greys itself out on the default look, but keeps the remote: the row stays focusable.
            Line(
                key = "look_reset",
                title = L.subtitlesDefaultLook,
                detail = L.subtitlesDefaultLookDetail,
                icon = TmIcons.Refresh,
                enabled = !style.isDefault,
                group = Group.Look,
            ) { change(SubtitleStyle()) },
        )
    }

    private fun choose(option: Option) {
        val player = host?.trackPlayer
        if (player != null) {
            val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(trackType)
            if (option.group == null) {
                builder.setTrackTypeDisabled(trackType, true)
            } else {
                builder
                    .setTrackTypeDisabled(trackType, false)
                    .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
            }
            player.trackSelectionParameters = builder.build()
            if (trackType == C.TRACK_TYPE_TEXT) {
                val format = option.group?.getTrackFormat(option.trackIndex)
                host?.subtitleChoiceMade(option.group == null, external = format?.id?.contains("external-") == true)
            }
        }
        close()
    }

    // ---- online -------------------------------------------------------------------------------

    /**
     * The results of "Search online", or with [msone] of MSone's search. MSone's state at the
     * gateway (not set up, paused or stopped at its request) shows where the results would be,
     * with the gateway's own words under it, Check again, and a subtitle file of the viewer's own.
     */
    @Composable
    private fun OnlinePage(closeFocus: FocusRequester, firstFocus: FocusRequester, onBack: () -> Unit, msone: Boolean, submaker: Boolean = false, onFiles: () -> Unit = {}) {
        val online = OnlineSubtitles.current ?: return close()
        // SubMaker's translations run outside this page: it only shows them, and starts or ends them.
        val jobs by online.translations.states.collectAsState()
        var asking by remember { mutableStateOf<SubtitleHit?>(null) }
        val scope = rememberCoroutineScope()
        var attempt by remember { mutableIntStateOf(0) }
        // Check again asks the gateway even inside the six hours between checks.
        var force by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<SearchResult?>(null) }
        var override by remember { mutableStateOf<SubtitleNotice?>(null) }
        var target by remember { mutableStateOf<SubtitleTarget?>(null) }
        var busy by remember { mutableStateOf<SubtitleHit?>(null) }
        val customSearch = !msone && !submaker
        var query by remember { mutableStateOf("") }
        var defaultQuery by remember { mutableStateOf("") }
        var pickedLang by remember { mutableStateOf<String?>(null) }
        var recentLangs by remember { mutableStateOf<List<String>>(emptyList()) }
        var showMoreLangs by remember { mutableStateOf(false) }
        var langFilter by remember { mutableStateOf("") }

        LaunchedEffect(attempt, pickedLang) {
            result = null
            override = null
            val base = target ?: host?.onlineTarget()?.also {
                target = it
                val dq = OnlineSubtitles.defaultQuery(it)
                defaultQuery = dq
                if (query.isEmpty()) query = dq
            }
            val edited = query.trim()
            val langs = if (base != null && customSearch) {
                OnlineSubtitles.languagesFor(
                    preferred = pickedLang,
                    settings = base.languages,
                    picked = pickedLang,
                )
            } else {
                base?.languages ?: emptyList()
            }
            val wanted = if (base != null && customSearch) {
                base.copy(
                    fileName = edited.ifEmpty { base.fileName },
                    caption = if (edited.isEmpty() || edited == defaultQuery) base.caption else null,
                    hash = if (edited.isEmpty() || edited == defaultQuery) base.hash else null,
                    searchById = edited.isEmpty() || edited == defaultQuery,
                    languages = langs,
                )
            } else {
                base
            }
            if (msone && force) online.msoneStatus(force = true)
            force = false
            result = when {
                wanted == null -> SearchResult(emptyList())
                msone -> online.searchMsone(wanted)
                submaker -> online.searchSubMaker(wanted)
                else -> online.search(wanted)
            }
        }

        ChoiceSheet(
            title = if (msone) L.msoneTitle else if (submaker) L.submakerTitle else L.onlineResultsTitle,
            note = if (msone) L.msoneCredit else if (submaker) L.submakerSearchDetail else L.onlineSearchOnlineDetail,
            onDismiss = onBack,
            onClose = ::close,
            closeFocus = closeFocus,
            fullScreen = true,
        ) {
            // Whose list this is: the service's logo and name, drawn only, never a focus stop.
            com.tmplayer.ui.components.ServiceBadge(
                if (msone) com.tmplayer.ui.components.Service.MSone
                else if (submaker) com.tmplayer.ui.components.Service.SubMaker
                else com.tmplayer.ui.components.Service.OpenSubtitles,
                modifier = Modifier.padding(bottom = 8.dp),
                size = com.tmplayer.ui.components.ServiceBadgeSize.Credit,
                showName = true,
            )
            val queryTyping = com.tmplayer.ui.components.rememberTvFieldState()
            val filterTyping = com.tmplayer.ui.components.rememberTvFieldState()
            val moreChip = remember { FocusRequester() }
            val firstLanguage = remember { FocusRequester() }
            if (customSearch) {
                // Editable prefilled query + saved-language chips + "More languages" searchable picker (T3.47).
                val savedChips = remember(target, recentLangs, pickedLang) {
                    (listOfNotNull(pickedLang) + recentLangs + (target?.languages ?: emptyList()) + listOf("en"))
                        .mapNotNull { OnlineSubtitles.iso1(it) }
                        .distinct()
                        .take(5)
                }
                com.tmplayer.ui.components.SubtitleQueryField(
                    query = query,
                    onQueryChange = { query = it },
                    hint = L.onlineSearchQueryHint,
                    searchLabel = L.commonSearch,
                    onSearch = { attempt++ },
                    state = queryTyping,
                )
                StepList { stepState ->
                    androidx.compose.foundation.lazy.LazyRow(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        state = stepState,
                    ) {
                        items(savedChips.size) { idx ->
                            val code = savedChips[idx]
                            val selected = pickedLang == code
                            com.tmplayer.ui.components.TmFilterChip(
                                selected = selected,
                                onClick = {
                                    pickedLang = if (selected) null else code
                                    showMoreLangs = false
                                },
                                label = { Text(OnlineSubtitles.languageName(code), maxLines = 1) },
                            )
                        }
                        item {
                            androidx.compose.material3.AssistChip(
                                modifier = Modifier.focusRequester(moreChip),
                                onClick = { showMoreLangs = !showMoreLangs },
                                label = { Text(L.onlineMoreLanguages, maxLines = 1) },
                            )
                        }
                    }
                }
                if (showMoreLangs) {
                    val pinned = (recentLangs + (target?.languages ?: emptyList())).mapNotNull { OnlineSubtitles.iso1(it) }.distinct()
                    val allCodes = (pinned + OnlineSubtitles.COMMON_LANGUAGES).distinct()
                    val filter = langFilter.trim().lowercase()
                    val matching = allCodes.filter { code ->
                        filter.isEmpty() || code.contains(filter) || OnlineSubtitles.languageName(code).lowercase().contains(filter)
                    }.take(12)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(Corner.Medium))
                            .background(Tone.surfaceHigh)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val filterKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                        val touch = com.tmplayer.ui.components.isTouch()
                        fun filtered() {
                            filterKeyboard?.hide()
                            filterTyping.close()
                            if (!touch) {
                                val _ = runCatching { firstLanguage.requestFocus() }
                            }
                        }
                        androidx.compose.material3.OutlinedTextField(
                            value = langFilter,
                            onValueChange = { langFilter = it },
                            singleLine = true,
                            readOnly = !filterTyping.typing,
                            placeholder = { Text(L.onlineMoreLanguages, maxLines = 1) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { filtered() }),
                            modifier = Modifier.fillMaxWidth().testTag(LANGUAGE_FILTER_TAG).tvField(filterTyping, onDone = ::filtered),
                        )
                        StepList { stepState ->
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), state = stepState) {
                                items(matching.size) { idx ->
                                    val code = matching[idx]
                                    com.tmplayer.ui.components.TmFilterChip(
                                        modifier = if (idx == 0) Modifier.focusRequester(firstLanguage) else Modifier,
                                        selected = pickedLang == code,
                                        onClick = {
                                            // This box goes with the pick: the remote goes back to
                                            // "More languages", not to the query field.
                                            val _ = runCatching { moreChip.requestFocus() }
                                            pickedLang = code
                                            recentLangs = (listOf(code) + recentLangs).distinct().take(5)
                                            showMoreLangs = false
                                            langFilter = ""
                                        },
                                        label = { Text(OnlineSubtitles.languageName(code), maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val shown = result
            if (shown == null) {
                val searching = if (msone) L.msoneSearching else if (submaker) L.submakerSearching else L.onlineSearching
                Text(searching, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                com.tmplayer.ui.components.RowSkeletons(3, Modifier.padding(top = 12.dp), label = searching)
                // A search that runs long says so, with Retry, rather than spinning in silence.
                com.tmplayer.ui.components.SlowAnswerNotice(key = attempt, onRetry = { attempt++ }, modifier = Modifier.padding(top = 12.dp))
                // Nothing to choose yet, so the remote waits on Close.
                FocusUnlessTyping(closeFocus, Unit, queryTyping, filterTyping)
                return@ChoiceSheet
            }
            val notice = override ?: shown.notice
            if (notice != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Medium))
                        .background(Tone.surfaceHigh)
                        .padding(12.dp),
                ) {
                    Text(OnlineWords.notice(notice), style = MaterialTheme.typography.bodyMedium, color = Tone.text)
                    // The gateway's own words, as it gave them (MSone's, quoted by the operator).
                    OnlineWords.message(notice)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            } else if (shown.hits.isEmpty()) {
                Text(if (msone) L.msoneNoResults else L.onlineNoResults, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            }
            // The first time a language is translated the viewer is told it spends their own AI quota.
            val question = asking
            if (question != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Medium))
                        .background(Tone.surfaceHigh)
                        .padding(12.dp),
                ) {
                    Text(L.submakerAskTitle(question.translateTo), style = MaterialTheme.typography.titleSmall, color = Tone.text)
                    Text(L.submakerAskMessage, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
            /** Starts the job; the page then shows its progress line. */
            fun begin(hit: SubtitleHit) {
                val t = target ?: return
                online.translations.clear(online.translationKey(t.videoKey, hit))
                host?.startTranslation(hit, t)
            }
            val lines = buildList {
                if (question != null) {
                    add(Line("ask_yes", L.submakerAskConfirm, icon = TmIcons.Check, group = Group.Online) {
                        online.markSubMakerAsked(question.translateTo)
                        asking = null
                        begin(question)
                    })
                    add(Line("ask_no", L.commonCancel, icon = TmIcons.Close, group = Group.Online) { asking = null })
                    return@buildList
                }
                val orderedHits = if (customSearch) {
                    val order = listOfNotNull(pickedLang) + (target?.languages ?: emptyList())
                    OnlineSubtitles.groupByLanguage(shown.hits, order).flatMap { it.second }
                } else {
                    shown.hits
                }
                orderedHits.forEach { hit ->
                    val jobKey = target?.let { online.translationKey(it.videoKey, hit) }
                    val job = if (hit.translateTo.isNotEmpty() && jobKey != null) jobs[jobKey] else null
                    if (job != null) {
                        // The progress line is also the control: it cancels a running job and retries a stopped one.
                        add(
                            Line(
                                key = "job:${hit.id}",
                                title = OnlineWords.translation(hit.translateTo, job),
                                detail = when {
                                    job.active -> L.submakerCancel
                                    job is TranslationState.Failed -> L.commonTryAgain
                                    else -> null
                                },
                                icon = if (job.active) TmIcons.Close else TmIcons.Refresh,
                                group = Group.Online,
                            ) {
                                when {
                                    job.active -> online.translations.cancel(jobKey!!)
                                    job is TranslationState.Failed -> begin(hit)
                                    else -> online.translations.clear(jobKey!!)
                                }
                            },
                        )
                        return@forEach
                    }
                    add(
                        Line(
                            key = "hit:${hit.provider}:${hit.id}",
                            title = OnlineWords.hitTitle(hit),
                            detail = if (busy == hit) L.onlineDownloading else OnlineWords.hitDetail(hit),
                            enabled = online.blockedFor(hit) == null,
                        ) {
                            if (busy != null) return@Line
                            if (hit.translateTo.isNotEmpty()) {
                                if (online.submakerAsked(hit.translateTo)) begin(hit) else asking = hit
                                return@Line
                            }
                            busy = hit
                            scope.launch {
                                when (val done = online.download(hit, target)) {
                                    is DownloadResult.Done -> {
                                        host?.attachOnlineSubtitle(done.file, done.label)
                                        host?.onlineSubtitlePicked(hit, done.file)
                                        close()
                                    }
                                    is DownloadResult.Failed -> override = done.notice
                                }
                                busy = null
                            }
                        },
                    )
                }
                if (notice is SubtitleNotice.MsoneOff) {
                    add(Line("retry", L.msoneCheckAgain, icon = TmIcons.Refresh, group = Group.Online) { force = true; attempt++ })
                } else if (notice == SubtitleNotice.Offline || notice == SubtitleNotice.Busy || notice == SubtitleNotice.MsoneBusy || notice == SubtitleNotice.SubMakerBusy) {
                    add(Line("retry", L.commonTryAgain, icon = TmIcons.Refresh, group = Group.Online) { attempt++ })
                }
                // Nothing found online: a file of the viewer's own is the way on, where there is a
                // picker. For MSone also whenever it cannot search, paused or stopped included.
                val pick = host?.pickSubtitleFile
                if (shown.hits.isEmpty() && (notice == null || msone) && pick != null) {
                    add(Line("file", if (msone) L.msonePickFile else L.playerLoadSubtitleFile, icon = TmIcons.Folder, group = Group.Online) {
                        close()
                        pick()
                    })
                }
                // On a television, with or without the system picker, the browser is the way to a file.
                if (shown.hits.isEmpty() && (notice == null || msone) && host?.subtitleBrowse != null) {
                    add(Line("files", L.tracksBrowseFiles, icon = TmIcons.FolderOpen, group = Group.Online, onClick = onFiles))
                }
            }
            val focusKey = lines.firstOrNull { it.enabled }?.key
            Lines(lines, firstFocus, focusKey)
            // The remote goes to the first result that can be fetched, or to Close when there is
            // none, so it never sits on nothing.
            FocusUnlessTyping(if (focusKey != null) firstFocus else closeFocus, shown to focusKey, queryTyping, filterTyping)
        }
    }

    /** [FocusOnOpen], but never taking the remote from a box that is being typed into. */
    @Composable
    private fun FocusUnlessTyping(
        requester: FocusRequester,
        key: Any,
        query: com.tmplayer.ui.components.TvFieldState,
        filter: com.tmplayer.ui.components.TvFieldState,
    ) {
        if (com.tmplayer.ui.components.isTouch()) return
        LaunchedEffect(key) {
            withFrameNanos { }
            if (!query.typing && !filter.typing) {
                val _ = runCatching { requester.requestFocus() }
            }
        }
    }

    // ---- in this chat -------------------------------------------------------------------------

    /**
     * The files found in the chat, best first. Choosing one downloads it and lays it over the video
     * (the same way a picked or online subtitle is); what goes wrong (a deleted message, no
     * connection, a file too big, VobSub pictures, bytes that are no subtitle) is said above the
     * list and the list stays, with the file that is gone taken out of it.
     */
    @Composable
    private fun ChatPage(closeFocus: FocusRequester, firstFocus: FocusRequester, onBack: () -> Unit) {
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf<ChatSubtitles.Hit?>(null) }
        var notice by remember { mutableStateOf<String?>(null) }
        ChoiceSheet(
            title = L.tracksInChat,
            note = L.tracksInChatDetail,
            onDismiss = onBack,
            onClose = ::close,
            closeFocus = closeFocus,
            fullScreen = true,
        ) {
            notice?.let {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Medium))
                        .background(Tone.surfaceHigh)
                        .padding(12.dp),
                ) {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
                }
            }
            val lines = chatHits.map { hit ->
                Line(
                    key = "chat:${hit.doc.messageId}",
                    title = ChatSubtitleLoader.title(hit),
                    detail = if (busy == hit) L.onlineDownloading else ChatSubtitleLoader.detail(hit),
                ) {
                    if (busy != null) return@Line
                    busy = hit
                    notice = null
                    scope.launch {
                        val reason = try {
                            host?.attachChatSubtitle(hit)
                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            com.tmplayer.platform.JobFailures.handle("chatSubtitles", e)
                            L.onlineNoticeUnreadable
                        }
                        busy = null
                        if (reason == null) {
                            close()
                        } else {
                            notice = reason
                            if (reason == L.tracksInChatGone) chatHits = chatHits - hit
                            if (chatHits.isEmpty()) onBack()
                        }
                    }
                }
            }
            val focusKey = lines.firstOrNull()?.key
            Lines(lines, firstFocus, focusKey)
            FocusOnOpen(if (focusKey != null) firstFocus else closeFocus, key = focusKey)
        }
    }

    // ---- drawing ------------------------------------------------------------------------------

    /**
     * [lines] in a column that scrolls inside the panel ([ChoiceList]); the one keyed [focusKey]
     * carries [firstFocus]. A Column rather than a lazy list, so a refresh after an in-place line
     * keeps the scroll where the viewer left it and the focused line is always composed.
     *
     * Each group after the first opens with its heading (Timing, Look), or, for the one line
     * that needs no heading (Search online, Try again), with the same room and no words.
     */
    @Composable
    private fun androidx.compose.foundation.layout.ColumnScope.Lines(
        lines: List<Line>,
        firstFocus: FocusRequester,
        focusKey: Any?,
        onInPlace: (() -> Unit)? = null,
        /** Bumped by every in-place change, so the touch controls redraw what they read from the host. */
        version: Int = 0,
    ) {
        val (choose, adjust) = lines.partition { it.group == Group.Tracks || it.group == Group.Online }
        // On a touch screen the timing and the look are controls rather than lines: one stepper
        // for Earlier and Later, the size and position as segments, the box as a switch. Six
        // look-alike lines that each nudged or cycled something read as a puzzle under a finger.
        val touchAdjust: (@Composable () -> Unit)? = if (isTouch() && onInPlace != null && adjust.isNotEmpty()) {
            { TouchAdjust(timing = adjust.any { it.group == Group.Timing }, look = adjust.any { it.group == Group.Look }, version, onInPlace) }
        } else {
            null
        }
        // A landscape phone sets the tracks (and Search online) beside the timing and the look,
        // each half scrolling on its own, rather than one long list three lines of it at a time.
        if (LocalChoiceWide.current && choose.isNotEmpty() && adjust.isNotEmpty()) {
            ChoiceColumns(
                start = { LineRows(choose, firstFocus, focusKey) },
                end = { if (touchAdjust != null) touchAdjust() else LineRows(adjust, firstFocus, focusKey) },
            )
        } else if (touchAdjust != null) {
            ChoiceList {
                LineRows(choose, firstFocus, focusKey)
                touchAdjust()
            }
        } else {
            ChoiceList { LineRows(lines, firstFocus, focusKey) }
        }
    }

    /**
     * The timing and, for subtitles, the look, as a touch screen draws them. Each change acts at
     * once on the video behind and redraws the figures here through [onInPlace].
     */
    @Composable
    private fun TouchAdjust(timing: Boolean, look: Boolean, version: Int, onInPlace: () -> Unit) {
        val host = host ?: return
        // What the host holds is not Compose state: reading [version] is what redraws the figure
        // and the ticked segment after a press, rather than only when the picker opens again.
        @Suppress("UNUSED_EXPRESSION") version
        val subtitles = trackType == C.TRACK_TYPE_TEXT
        if (timing) {
            ChoiceSection(L.tracksSectionTiming)
            val delays = host.syncDelaysNow()
            val ms = if (subtitles) delays.subtitleMs else delays.audioMs
            fun nudge(direction: Int) {
                host.stepDelay(trackType, direction)
                onInPlace()
            }
            // Earlier and Later either side of where the timing stands now, so a press shows its
            // answer between the two buttons; Reset sits under the figure once there is one.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ADJUST_PAD).padding(top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // At least 48 dp rather than exactly, and the word a step smaller when it has to be:
                // at a large font it was cut in half (R8).
                val earlier = rememberHoldSource { nudge(-PlayerActivity.LONG_DELAY_STEPS) }
                PressOutlinedButton(onClick = { if (!earlier.consumeHold()) nudge(-1) }, interactionSource = earlier.source, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = STEP_PADDING) {
                    M3Icon(TmIcons.ChevronLeft, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    FitText(L.tracksEarlier, M3Theme.typography.labelLarge)
                }
                Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FitText(SyncDelays.label(ms), M3Theme.typography.titleLarge, color = Tone.text)
                    if (ms != 0L) {
                        TextButton(onClick = { nudge(0) }, modifier = Modifier.heightIn(min = 32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            FitText(L.tracksResetTiming, M3Theme.typography.labelLarge)
                        }
                    } else {
                        FitText(L.tracksDelayNone, M3Theme.typography.bodySmall, lines = 2, color = Tone.muted)
                    }
                }
                val later = rememberHoldSource { nudge(PlayerActivity.LONG_DELAY_STEPS) }
                PressOutlinedButton(onClick = { if (!later.consumeHold()) nudge(1) }, interactionSource = later.source, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = STEP_PADDING) {
                    FitText(L.tracksLater, M3Theme.typography.labelLarge)
                    Spacer(Modifier.width(4.dp))
                    M3Icon(TmIcons.ChevronRight, contentDescription = null)
                }
            }
            host.soundEverywhere?.takeUnless { subtitles }?.let { on ->
                val tick = com.tmplayer.ui.components.rememberToggleTick()
                val soundPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .tvPressScale(soundPress)
                        .toggleable(interactionSource = soundPress, indication = androidx.compose.foundation.LocalIndication.current, value = on, role = Role.Switch) { next -> tick(next); host.setSoundEverywhere(next); onInPlace() }
                        .padding(horizontal = ADJUST_PAD),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        M3Text(L.playerSoundDelayEveryVideo, style = M3Theme.typography.bodyLarge, color = Tone.text)
                        M3Text(L.playerSoundDelayEveryVideoDetail, style = M3Theme.typography.bodySmall, color = Tone.muted)
                    }
                    TmSwitch(checked = on, onCheckedChange = null)
                }
            }
        }
        if (look) {
            val style = host.subtitleStyleNow()
            fun change(next: SubtitleStyle) {
                host.changeSubtitleStyle(next)
                onInPlace()
            }
            ChoiceSection(L.tracksSectionLook)
            host.subtitleThisVideo?.let { own ->
                val scopeTick = com.tmplayer.ui.components.rememberToggleTick()
                val subtitlePress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .tvPressScale(subtitlePress)
                        .toggleable(interactionSource = subtitlePress, indication = androidx.compose.foundation.LocalIndication.current, value = own, role = Role.Switch) { on -> scopeTick(on); host.setSubtitleThisVideo(on); onInPlace() }
                        .padding(horizontal = ADJUST_PAD),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        M3Text(L.subtitlesThisVideoOnly, style = M3Theme.typography.bodyLarge, color = Tone.text)
                        M3Text(L.subtitlesThisVideoOnlyDetail, style = M3Theme.typography.bodySmall, color = Tone.muted)
                    }
                    TmSwitch(checked = own, onCheckedChange = null)
                }
            }
            // The sample line (T15): the look as it is now, here in the sheet, and the line can be dragged up and down.
            Box(Modifier.fillMaxWidth().padding(horizontal = ADJUST_PAD).padding(top = 4.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                SubtitlePreview(
                    style,
                    Modifier.widthIn(max = 260.dp),
                    onPosition = { change(host.subtitleStyleNow().withPositionPercent(it)) },
                )
            }
            M3Text(L.subtitlesPositionHint, style = M3Theme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(horizontal = ADJUST_PAD))
            SegmentsLabel(L.tracksSubtitleSize)
            Segments(SubtitleSize.entries.map { it.shortLabel }, if (style.sizePercent == 0) SubtitleSize.entries.indexOf(style.size) else -1) {
                change(host.subtitleStyleNow().copy(size = SubtitleSize.entries[it], sizePercent = 0))
            }
            SubtitleSliderRow(
                title = L.subtitlesSize,
                value = style.fineSizePercent,
                range = SubtitleStyle.SIZE_MIN..SubtitleStyle.SIZE_MAX_PERCENT,
                figure = percent(style.fineSizePercent),
                onChange = { change(host.subtitleStyleNow().withSizePercent(it)) },
                step = SubtitleStyle.SIZE_STEP,
                modifier = Modifier.padding(horizontal = ADJUST_PAD),
            )
            SegmentsLabel(L.tracksSubtitlePosition)
            Segments(SubtitlePosition.entries.map { it.label }, if (style.positionPercent < 0) SubtitlePosition.entries.indexOf(style.position) else -1) {
                change(host.subtitleStyleNow().copy(position = SubtitlePosition.entries[it], positionPercent = -1))
            }
            SubtitleSliderRow(
                title = L.subtitlesPosition,
                value = style.positionNowPercent,
                range = 0..SubtitleStyle.POSITION_MAX,
                figure = percent(style.positionNowPercent),
                onChange = { change(host.subtitleStyleNow().withPositionPercent(it)) },
                step = SubtitleStyle.POSITION_STEP,
                modifier = Modifier.padding(horizontal = ADJUST_PAD),
            )
            val boldTick = com.tmplayer.ui.components.rememberToggleTick()
            SegmentsLabel(L.subtitlesColour)
            ColourSwatches(style.colour) { change(host.subtitleStyleNow().copy(colour = it, customColour = 0)) }
            SegmentsLabel(L.tracksBackgroundBox)
            Segments(SubtitleBox.entries.map { it.label }, SubtitleBox.entries.indexOfFirst { it.percent == style.boxOpacity }) {
                change(host.subtitleStyleNow().withBoxOpacity(SubtitleBox.entries[it].percent))
            }
            SubtitleSliderRow(
                title = L.subtitlesBoxDarkness,
                value = style.boxOpacity,
                range = 0..100,
                figure = percent(style.boxOpacity),
                onChange = { change(host.subtitleStyleNow().withBoxOpacity(it)) },
                step = OPACITY_STEP,
                modifier = Modifier.padding(horizontal = ADJUST_PAD),
            )
            // The edge is for text without a box; with one it has nothing to do, and says so.
            if (!style.box) {
                SegmentsLabel(L.subtitlesEdge)
                Segments(SubtitleEdge.entries.map { it.label }, SubtitleEdge.entries.indexOf(style.edge)) {
                    change(host.subtitleStyleNow().copy(edge = SubtitleEdge.entries[it]))
                }
                SubtitleSliderRow(
                    title = L.subtitlesEdgeOpacity,
                    value = style.edgeOpacity,
                    range = 0..100,
                    figure = percent(style.edgeOpacity),
                    onChange = { change(host.subtitleStyleNow().withEdgeOpacity(it)) },
                    step = OPACITY_STEP,
                    enabled = style.edge != SubtitleEdge.None,
                    hint = L.subtitlesEdgeOpacityHint,
                    modifier = Modifier.padding(horizontal = ADJUST_PAD),
                )
            }
            // What no slider reaches: the video's own black bars (T15).
            M3Text(L.subtitlesBarsNote, style = M3Theme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(horizontal = ADJUST_PAD, vertical = 8.dp))
            SegmentsLabel(L.subtitlesFace)
            Segments(SubtitleFace.entries.map { it.label }, SubtitleFace.entries.indexOf(style.face)) {
                change(host.subtitleStyleNow().copy(face = SubtitleFace.entries[it]))
            }
            val boldPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .tvPressScale(boldPress)
                    .toggleable(interactionSource = boldPress, indication = androidx.compose.foundation.LocalIndication.current, value = style.bold, role = Role.Switch) { on -> boldTick(on); change(host.subtitleStyleNow().copy(bold = on)) }
                    .padding(horizontal = ADJUST_PAD),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                M3Text(L.subtitlesWeightBold, style = M3Theme.typography.bodyLarge, color = Tone.text, modifier = Modifier.weight(1f))
                TmSwitch(checked = style.bold, onCheckedChange = null)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = ADJUST_PAD).padding(bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { change(SubtitleStyle()) }, enabled = !style.isDefault) {
                    M3Icon(TmIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    FitText(L.subtitlesDefaultLook, M3Theme.typography.labelLarge)
                }
            }
        }
    }

    /**
     * The five colours as round swatches, each named for a screen reader and ringed when chosen:
     * a colour is quicker to pick by sight than by its name.
     */
    @Composable
    private fun ColourSwatches(selected: SubtitleColour, onPick: (SubtitleColour) -> Unit) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ADJUST_PAD).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SubtitleColour.entries.forEach { colour ->
                val chosen = colour == selected
                val swatchPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .then(
                            if (chosen) {
                                Modifier.border(3.dp, Tone.accent, CircleShape)
                            } else {
                                Modifier.border(1.dp, Tone.muted.copy(alpha = 0.5f), CircleShape)
                            },
                        )
                        .padding(5.dp)
                        .pressScale(swatchPress)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color(colour.argb))
                        .selectable(interactionSource = swatchPress, indication = androidx.compose.foundation.LocalIndication.current, selected = chosen, role = Role.RadioButton) { onPick(colour) }
                        .semantics { contentDescription = colour.label },
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) M3Icon(TmIcons.Check, contentDescription = null, tint = androidx.compose.ui.graphics.Color.Black, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    /** The name over a row of [Segments]. */
    @Composable
    private fun SegmentsLabel(title: String) {
        M3Text(
            title,
            style = M3Theme.typography.bodyMedium,
            color = Tone.muted,
            modifier = Modifier.padding(horizontal = ADJUST_PAD).padding(top = 8.dp, bottom = 8.dp),
        )
    }

    /** One of a few, as Material's segmented buttons: every choice in sight, one tap each. */
    @Composable
    private fun Segments(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val segmentTick = com.tmplayer.ui.components.rememberStepTick()
        // Equal height (T5): one label that wrapped made its own box taller than its neighbours'.
        val mark = remember { com.tmplayer.ui.components.GlideMark() }
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(horizontal = ADJUST_PAD).padding(bottom = 12.dp)
                .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                .glideSegments(mark),
        ) {
            labels.forEachIndexed { index, label ->
                SegmentedButton(
                    modifier = Modifier.fillMaxHeight().glideSlot(mark, index == selected),
                    colors = glideSegmentColors(),
                    selected = index == selected,
                    onClick = { if (index != selected) segmentTick(); onPick(index) },
                    shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                    label = { FitText(label, M3Theme.typography.labelLarge, lines = 2) },
                )
            }
        }
    }

    /** [lines] one under another, each group after the first opened by its heading or a gap. */
    @Composable
    private fun LineRows(lines: List<Line>, firstFocus: FocusRequester, focusKey: Any?) {
        // The first frame draws what fits on a screen, and the line the focus goes to, and the
        // rest a frame later. The picker is composed as its fragment starts, inside the player's
        // fragment transaction, and a file with fifty subtitle tracks laid out every name, tag and
        // timing line in that one go on a TV stick's main thread (HX82, Sentry 161970443).
        val count = lines.size
        val whole = remember { mutableStateOf(count <= FIRST_FRAME_LINES) }
        if (!whole.value) {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                whole.value = true
            }
        }
        val shown = if (whole.value) count else firstFrameLines(count, indexOfKey(lines, focusKey))
        lines.forEachIndexed { index, line ->
            if (index >= shown) return@forEachIndexed
            val heading = line.group.heading()
            // A column that starts on Timing (the right half of a landscape phone) still names it.
            if (index == 0 && heading != null) {
                ChoiceSection(heading)
            } else if (index > 0 && lines[index - 1].group != line.group) {
                if (heading != null) ChoiceSection(heading) else Spacer(Modifier.height(GROUP_GAP))
            }
            ChoiceLine(
                title = line.title,
                detail = line.detail,
                selected = line.selected,
                icon = line.icon,
                enabled = line.enabled,
                tags = line.tags,
                service = line.service,
                modifier = if (line.key == focusKey) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = line.onClick,
            )
        }
    }

    // ---- naming the tracks --------------------------------------------------------------------

    private fun isSelected(tracks: Tracks, option: Option): Boolean {
        if (option.group == null) {
            return tracks.groups.none { it.type == trackType && it.isSelected }
        }
        return option.group.isTrackSelected(option.trackIndex)
    }

    /** Language first, then sound format and channel layout: what tells dual audio apart. */
    private fun describe(group: Tracks.Group, index: Int, position: Int): String {
        val format = group.getTrackFormat(index)
        val language = format.language
            ?.takeIf { it.isNotBlank() && it != "und" }
            ?.let { Translator.messages.formatter.trackLanguage(it) ?: it }
        val label = format.label?.takeIf { it.isNotBlank() }

        val name = when {
            label != null && language != null && !label.contains(language, ignoreCase = true) ->
                "$language ($label)"
            label != null -> label
            language != null -> language
            else -> L.tracksTrackNumber((position + 1).toString())
        }

        // A kind or a layout that has a pill under the name is not said twice: what is left in
        // words is a plain Dolby track and a channel count with no common name (mono, three, seven).
        val pills = soundTags(format)
        val details = buildList {
            if (pills.none { it.kind == FormatFacts.Kind.Audio }) soundFormat(format)?.let { add(it) }
            if (format.channelCount > 0 && pills.none { it.kind == FormatFacts.Kind.Channels }) add(channels(format.channelCount))
        }

        return if (details.isEmpty()) name else "$name  ·  ${details.joinToString(" ")}"
    }

    /**
     * What tells a subtitle track apart from another in the same language: the script or region
     * its tag names (Simplified, Traditional, Brazil), Forced, SDH or CC, and the kind of file
     * (PGS pictures, SRT, ASS). A file with three Chinese tracks by one encoder otherwise listed
     * three identical rows. Empty for sound, whose name already carries its format and channels.
     */
    private fun tags(format: Format): List<String> {
        if (trackType != C.TRACK_TYPE_TEXT) {
            return listOfNotNull(Translator.messages.formatter.trackLanguageVariant(format.language))
        }
        return buildList {
            Translator.messages.formatter.trackLanguageVariant(format.language)?.let(::add)
            if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) add(L.tracksForced)
            // A file loaded from this device (or remembered from one): a small marker, so it is told from an online or embedded track.
            if (format.id?.contains("external-") == true && host?.isSubtitleFromDevice(format.label) == true) add(L.tracksFromFile)
            when {
                format.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0 -> add("SDH")
                format.roleFlags and C.ROLE_FLAG_CAPTION != 0 -> add("CC")
            }
            subtitleFormat(format)?.let(::add)
        }
    }

    /** The subtitle file's kind, from its own MIME type or, once Media3 has parsed it, its codecs. */
    private fun subtitleFormat(format: Format): String? {
        val id = "${format.sampleMimeType.orEmpty()} ${format.codecs.orEmpty()}".lowercase(Locale.ROOT)
        return SUBTITLE_FORMATS.firstOrNull { (mime, _) -> id.contains(mime) }?.second
    }

    /**
     * Tracks that still read the same, name and tags alike, are told apart by their number
     * among the tracks of their kind, as a last resort.
     */
    private fun numberNamesakes(options: List<Option>): List<Option> {
        val seen = options.groupingBy { Triple(it.label, it.detail, it.tags) }.eachCount()
        var number = 0
        return options.map { option ->
            if (option.group == null) return@map option
            number++
            if ((seen[Triple(option.label, option.detail, option.tags)] ?: 0) < 2) return@map option
            val tag = L.tracksTrackNumber(number.toString())
            Option(option.group, option.trackIndex, option.label, listOfNotNull(option.detail, tag).joinToString(DOT_SEPARATOR), option.tags)
        }
    }

    /**
     * The two sound-format names a viewer might recognise, and nothing else. Anything outside the
     * list is left out: the channel layout beside it already identifies the track.
     */
    private fun soundFormat(format: Format): String? {
        val id = "${format.codecs.orEmpty()} ${format.sampleMimeType.orEmpty()}".lowercase(Locale.ROOT)
        return when {
            DOLBY.any { id.contains(it) } -> "Dolby"
            DTS.any { id.contains(it) } -> "DTS"
            else -> null
        }
    }

    /** The pills a sound track wears in the picker (FormatFacts); none for subtitles. */
    private fun soundTags(format: Format): List<FormatFacts.Tag> =
        if (trackType == C.TRACK_TYPE_AUDIO) FormatFacts.audioTags(Media3Probe.audioOf(format)) else emptyList()

    private fun channels(count: Int) = when (count) {
        1 -> L.tracksMono
        2 -> L.tracksStereo
        6 -> "5.1"
        8 -> "7.1"
        else -> L.tracksChannels(count.toString())
    }

    companion object {
        private const val ARG_TRACK_TYPE = "track_type"

        /** The lines the picker's first frame draws: more than a television or a phone shows at once. */
        internal const val FIRST_FRAME_LINES = 12

        /** How many of [count] lines the first frame draws: [FIRST_FRAME_LINES], or down to the focused one at [focusAt]. */
        internal fun firstFrameLines(count: Int, focusAt: Int): Int = maxOf(FIRST_FRAME_LINES, focusAt + 1).coerceIn(0, maxOf(count, 0))

        private fun indexOfKey(lines: List<Line>, key: Any?): Int {
            for (i in lines.indices) if (lines[i].key == key) return i
            return -1
        }

        /** The room that opens a group without a heading: about what a heading's top takes. */
        private val GROUP_GAP = 8.dp

        /** The touch controls' inset, the same 24 dp the lines carry, so they line up with the radios. */
        private val ADJUST_PAD = 24.dp

        /** Earlier and Later: room for the word beside its arrow in half a phone's width. */
        private val STEP_PADDING = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        private const val ARG_ONLINE = "online"
        private const val ARG_FILES = "files"
        private const val TAG = "track_picker"
        private const val BACK_STACK = "track_picker"

        // Spelled several ways depending on whether the id came from the MP4 sample entry or
        // from the MIME type, so both are matched.
        private val DOLBY = listOf("ac-3", "ac3", "ec-3", "eac3")
        private val DTS = listOf("dts", "dca")

        /** Subtitle MIME types (or codecs) and the name a viewer knows each by, most specific first. */
        private val SUBTITLE_FORMATS = listOf(
            "application/pgs" to "PGS",
            "application/vobsub" to "VobSub",
            "application/dvbsubs" to "DVB",
            "application/x-subrip" to "SRT",
            "text/x-ssa" to "ASS",
            "text/vtt" to "WebVTT",
            "application/ttml+xml" to "TTML",
            "application/cea-608" to "CEA-608",
            "application/cea-708" to "CEA-708",
            "application/x-quicktime-tx3g" to "TX3G",
        )

        /** Whether the picker is up, on either page. */
        fun isOpen(fm: FragmentManager): Boolean = fm.findFragmentByTag(TAG) != null

        /**
         * Opens the picker for [trackType] over [container]; with [online] straight on the
         * subtitles' "Search online" results, which Back then closes, or with [files] straight on
         * the television's file browser, which Back leaves from its volumes.
         */
        fun show(fm: FragmentManager, container: Int, trackType: Int, online: Boolean = false, files: Boolean = false) {
            if (isOpen(fm) || fm.isStateSaved) return
            val picker = TrackPickerFragment().apply {
                arguments = Bundle().apply {
                    putInt(ARG_TRACK_TYPE, trackType)
                    putBoolean(ARG_ONLINE, online)
                    putBoolean(ARG_FILES, files)
                }
            }
            fm.beginTransaction().add(container, picker, TAG).addToBackStack(BACK_STACK).commit()
        }
    }
}


/**
 * A press that, held past the long press time, repeats [onHold] a few times a second until it lets go
 * (WP-29: Earlier and Later step a second on a long press), and whose release then is not a click.
 */
internal class HoldSource(val source: androidx.compose.foundation.interaction.MutableInteractionSource) {
    var held = false

    /** True once for the click that ends a hold, which the hold already answered. */
    fun consumeHold(): Boolean = held.also { held = false }
}

@Composable
internal fun rememberHoldSource(onHold: () -> Unit): HoldSource {
    val holder = remember { HoldSource(androidx.compose.foundation.interaction.MutableInteractionSource()) }
    val latest = androidx.compose.runtime.rememberUpdatedState(onHold)
    LaunchedEffect(holder) {
        var job: kotlinx.coroutines.Job? = null
        holder.source.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.PressInteraction.Press -> {
                    holder.held = false
                    job = launch {
                        kotlinx.coroutines.delay(HOLD_START_MS)
                        while (true) {
                            holder.held = true
                            latest.value()
                            kotlinx.coroutines.delay(HOLD_REPEAT_MS)
                        }
                    }
                }
                is androidx.compose.foundation.interaction.PressInteraction.Release,
                is androidx.compose.foundation.interaction.PressInteraction.Cancel,
                -> job?.cancel()
                else -> Unit
            }
        }
    }
    return holder
}

/** One press of a television line, or a remote key on an opacity slider (T15). */
private const val OPACITY_STEP = 10

/** A whole per cent as the language writes it. */
private fun percent(value: Int): String = L.messages.formatter.scalePercent(value)

private const val HOLD_START_MS = 500L
private const val HOLD_REPEAT_MS = 250L

/** The "More languages" filter box's tag, for the tests. */
internal const val LANGUAGE_FILTER_TAG = "language-filter"

internal const val SUBTITLE_BROWSE = "files"
internal const val SUBTITLE_PICK = "file"

/**
 * The lines the Subtitles panel offers for a file from the device: "Browse files" where the host has
 * a browser (a television), and "Load a subtitle file" where the system picker exists, which is all
 * a phone has.
 */
internal fun subtitleFileKeys(subtitles: Boolean, browser: Boolean, picker: Boolean): List<String> =
    if (!subtitles) emptyList() else listOfNotNull(SUBTITLE_BROWSE.takeIf { browser }, SUBTITLE_PICK.takeIf { picker })
