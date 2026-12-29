package com.tmplayer.ui.browse

import kotlin.math.roundToInt
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInParent
import com.tmplayer.ui.components.glideSlot
import com.tmplayer.ui.components.glideMark
import com.tmplayer.ui.components.GlideMark
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.onScreen
import com.tmplayer.ui.components.rememberJumpAheadListState
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.overhang
import com.tmplayer.ui.components.rememberGlideRoom
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.theme.focusEdge
import com.tmplayer.ui.components.EdgeStep
import com.tmplayer.ui.components.FastScroller
import androidx.compose.foundation.layout.asPaddingValues
import com.tmplayer.ui.components.dropStaleRepeats
import com.tmplayer.ui.components.keepTopInSight
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import com.tmplayer.ui.theme.trackedFor
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import com.tmplayer.ui.components.toastFloor
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.CoverArt
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.detailTrailing
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.TrailerIcon
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.rememberMotionAllowed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CourseProgress
import com.tmplayer.data.EpisodeCopies
import com.tmplayer.data.EpisodeVersions
import com.tmplayer.data.EpisodeGuide
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.NewEpisodes
import com.tmplayer.data.SeasonDownload
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesProgress
import com.tmplayer.data.SeriesSeason
import com.tmplayer.data.EpisodeLabel
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Messages
import com.tmplayer.i18n.L
import com.tmplayer.data.copyQuality
import com.tmplayer.data.Watching
import com.tmplayer.player.StreamStats
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.online.MetaCastRow
import com.tmplayer.ui.online.MetaCredit
import com.tmplayer.ui.online.MetaFactsLines
import com.tmplayer.ui.online.MoreLikeThisRow
import com.tmplayer.ui.online.TrailerHost
import com.tmplayer.ui.online.TrailerQr
import com.tmplayer.ui.online.rememberMetaExtras
import com.tmplayer.ui.online.rememberTrailerLauncher
import com.tmplayer.ui.online.MetaPicture
import com.tmplayer.ui.online.rememberMeta
import com.tmplayer.ui.online.rememberSeasonEpisodes
import com.tmplayer.online.EpisodeNames
import com.tmplayer.ui.components.WatchedBadge
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay

/*
 * The series view (R5), shared by the phone, the television and the desktop: a show's picture for
 * its tile, and the panel with the season picker and the episode list. Each platform puts its own chrome round these: a bottom sheet on the phone, a full
 * screen page on the television, and a page with a season dropdown on the desktop.
 */

/**
 * The version each episode plays and how a new one is remembered (issue #43): [picks] is
 * [com.tmplayer.data.SettingsStore.copyPicks] (video key to [MediaItem.id], on this device only),
 * [onPick] stores the version the viewer chose from an episode's versions chip. Null on a page
 * means no chip: a screen that cannot remember a choice does not offer one.
 */
class EpisodeVersionChoice(
    val picks: Map<String, String>,
    val onPick: (MediaItem) -> Unit,
)

/**
 * What the panels need to know about watching, read from the platform's stores.
 *
 * [finished] is handed the Watched list; a video also counts as watched once its saved position is
 * past the watched mark (see [Watching.counts]), so a show's count and a course's agree.
 */
class SeriesWatch(
    val point: (MediaItem) -> WatchPoint?,
    finished: (MediaItem) -> Boolean,
    /**
     * When the viewer last watched a video, in milliseconds, or null when nothing says (see
     * [NewEpisodes.touchTimes]). Only the "New" badge reads it; without it no show is new.
     */
    val touchedAt: (MediaItem) -> Long? = { null },
    /** [com.tmplayer.data.ProgressKeys.of] of every video started or watched, for the Search page's Unwatched. */
    val seen: Set<String> = emptySet(),
) {
    private val onList = finished
    val finished: (MediaItem) -> Boolean = { item -> Watching.counts(onList(item), point(item)) }

    /** How far through the course [items] make up, or null when they are not one: see [CourseProgress.of]. */
    fun course(items: List<MediaItem>): CourseProgress? = CourseProgress.of(items, onList, point)

    fun progress(series: Series): SeriesProgress =
        SeriesShelf.progress(series, finished) { point(it)?.fraction ?: 0f }

    /** How many of [series]' episodes arrived since the viewer last watched it: see [NewEpisodes.inSeries]. */
    fun newEpisodes(series: Series): Int =
        NewEpisodes.inSeries(series, { finished(it) || (point(it)?.fraction ?: 0f) > 0f }, touchedAt)

    /** Watched when any copy of the episode is, or a file of several episodes that holds it. */
    fun finishedEpisode(episode: SeriesEpisode): Boolean = episode.watched(finished)

    /**
     * How many seconds are left of the film or episode [pick] stands for, from where the viewer
     * stopped (for a show's page, the episode its Play resumes); null for a video not started or one
     * whose length is not known. Shown on the Home carousel's page for a video being watched.
     */
    fun leftSec(pick: FeaturedPick): Long? {
        val series = pick.series
        val stopped = if (series != null) {
            val episode = progress(series).next ?: series.episodes.firstOrNull()
            episode?.let { pointOf(it) }
        } else {
            point(pick.item)
        }
        val at = stopped ?: return null
        if (at.positionMs <= 0 || at.durationMs <= 0) return null
        return ((at.durationMs - at.positionMs) / 1000).takeIf { it > 0 }
    }

    /** Where the viewer stopped in whichever copy of the episode got furthest. */
    fun pointOf(episode: SeriesEpisode): WatchPoint? =
        episode.copies.mapNotNull(point).maxByOrNull { it.fraction }

    /** The copy of [episode] to play: see [SeriesShelf.pick]. */
    fun pick(episode: SeriesEpisode, progress: SeriesProgress): MediaItem =
        SeriesShelf.pick(episode, finished, { point(it)?.fraction ?: 0f }, progress.like)

    /** "Download season" or "Download unwatched" for [season]: see [SeasonDownload.copies]. */
    fun download(series: Series, season: SeriesSeason, which: SeasonDownload.Which) = SeasonDownloadRequest { held ->
        SeasonDownload.copies(series, season, which, finished, { point(it)?.fraction ?: 0f }, held)
    }

    /** "Download this episode": the copy [chosen] plays, as [SeasonDownload.episodeCopy] picks it. */
    fun downloadEpisode(episode: SeriesEpisode, chosen: MediaItem) = SeasonDownloadRequest { held ->
        listOfNotNull(SeasonDownload.episodeCopy(episode, chosen, held))
    }

    /** Where that button stands now, chosen as [download] chooses: see [SeasonDownload.state]. */
    fun downloadState(
        series: Series,
        season: SeriesSeason,
        which: SeasonDownload.Which,
        downloaded: (MediaItem) -> Boolean,
        queued: (MediaItem) -> Boolean,
    ): SeasonDownload.State =
        SeasonDownload.state(series, season, which, finished, { point(it)?.fraction ?: 0f }, downloaded, queued)

    companion object {
        val None = SeriesWatch({ null }, { false })
    }
}

/**
 * A press of "Download season" or "Download unwatched", answered with the copies to queue once the
 * platform has said which are downloaded already or on the queue: that answer is the platform's
 * to read, and on a phone it is a walk of the download records off the drawing thread.
 */
fun interface SeasonDownloadRequest {
    fun copies(held: (MediaItem) -> Boolean): List<MediaItem>
}

/**
 * Smart downloads' switch on a show's page (WP-84): [on] keeps the next unwatched episodes on the
 * device, on Wi-Fi only; [onChange] flips it. The platform passes one only where its runner runs
 * (a phone or a tablet today); null leaves the button out.
 */
class KeepNextSwitch(val on: Boolean, val onChange: (Boolean) -> Unit)

/**
 * Whether [series] has an unwatched episode after the furthest one watched, which the switch
 * keeps: none, and the switch is drawn off and cannot be turned on (WP-84). Linear.
 */
fun keepNextHasNext(series: Series, finished: (MediaItem) -> Boolean): Boolean {
    val episodes = series.episodes
    val last = episodes.indexOfLast { it.watched(finished) }
    return (last + 1 until episodes.size).any { !episodes[it].watched(finished) }
}

/** "2 seasons · 18 eps", the tile's second line. */
@Composable
fun seriesSummary(series: Series): String =
    LocalStrings.current.seriesSummary(series.seasons.size, series.episodeCount)

/** What a show's card counts: [pill] on its art, [line] under its name. */
data class SeriesCardCounts(val pill: String, val line: String)

/**
 * A card in a chat's grid counts the whole show where its chat was read for it before
 * ([WholeSeries]), else what the grid holds: exact once the grid reached the chat's start
 * ([allRead]), a floor ("37+ episodes") until then, on both lines, since the seasons are a floor too.
 * Every other screen passes [allRead] true and counts what it holds.
 */
fun seriesCardCounts(s: Messages, series: Series, allRead: Boolean): SeriesCardCounts {
    val whole = if (allRead) null else WholeSeries.peek(series)?.takeIf { it.complete }?.series
    if (whole == null && !allRead) {
        val floor = s.seriesEpisodesSoFar(series.episodeCount)
        return SeriesCardCounts(floor, floor)
    }
    val of = whole ?: series
    return SeriesCardCounts(s.seriesEpisodesCount(of.episodeCount), s.seriesSummary(of.seasons.size, of.episodeCount))
}

@Composable
fun rememberSeriesCardCounts(series: Series, allRead: Boolean): SeriesCardCounts {
    val s = LocalStrings.current
    val reads = if (allRead) 0 else WholeSeries.readWhole
    return remember(s, series, allRead, reads) { seriesCardCounts(s, series, allRead) }
}

/**
 * The show page's header count: the seasons and episodes of the tabs it draws ([guide], the whole
 * list the metadata knows), so the header and the tabs agree; the chat's own count with no guide.
 */
@Composable
fun seriesSummary(series: Series, guide: List<EpisodeGuide.Season>?): String {
    val counts = SeriesGuideRows.counts(guide) ?: return seriesSummary(series)
    return LocalStrings.current.seriesSummary(counts.first, counts.second)
}

/** "3 of 18 watched", "All watched", or nothing for a show not yet started. */
@Composable
fun seriesProgressLine(progress: SeriesProgress): String? {
    val s = LocalStrings.current
    return when {
        progress.finished -> s.seriesAllWatched
        progress.watched > 0 -> s.seriesProgress(progress.watched, progress.total)
        else -> null
    }
}

/**
 * The seasons as a row of tabs. On a television the season under the remote is the one shown, so
 * walking Left and Right along the row pages through the seasons and Down enters the episodes.
 */
@Composable
fun SeasonTabs(
    seasons: List<SeriesSeason>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val stops = remember(seasons) { seasons.map { EpisodeGuide.Season(it.number, it.episodes.size, null, EpisodeGuide.State.InChat) } }
    SeasonStopTabs(stops, selected, onSelect, modifier, focusRequester, guide = false)
}

/**
 * How long the remote rests on a season tab (or a Settings rail item) before what it stands for is
 * shown: a tab only passed over loads nothing.
 */
const val REMOTE_REST_MS = 150L

private const val SEASON_ENTER_FRAMES = 30

const val SERIES_SEASON_MORE_TAG = "series-season-more"
const val SERIES_FILTER_UNWATCHED_TAG = "series-filter-unwatched"
const val SERIES_FILTER_DOWNLOADED_TAG = "series-filter-downloaded"
const val EPISODE_MORE_TAG = "episode-more-menu"

/**
 * Slim horizontal underline Season tab bar for the series page's list of seasons
 * ([EpisodeGuide.Season]), with an optional trailing `⋮` overflow menu button.
 */
@Composable
fun SeasonStopTabs(
    stops: List<EpisodeGuide.Season>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    guide: Boolean = true,
    onMore: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val chosenFocus = focusRequester ?: remember { FocusRequester() }
    val baselineColor = Tone.outline.copy(alpha = 0.45f)
    // The season under the television's remote, which may not be the one shown yet ([REMOTE_REST_MS]).
    val underRemote = remember { IntArray(1) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val pick by rememberUpdatedState(onSelect)
    // The open season is brought into the row (season 8 of 10 stood off its end). Not while the row has
    // the remote or the keyboard: stepping along it scrolls by itself.
    val scroll = rememberScrollState()
    var chosenAt by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var rowFocused by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val margin = with(LocalDensity.current) { 48.dp.roundToPx() }
    LaunchedEffect(selected, chosenAt, scroll.viewportSize, scroll.maxValue) {
        val (x, width) = chosenAt ?: return@LaunchedEffect
        val view = scroll.viewportSize
        if (rowFocused || view <= 0 || scroll.maxValue == Int.MAX_VALUE) return@LaunchedEffect
        val start = if (rtl) scroll.maxValue + view - x - width else x
        if (start < scroll.value) {
            scroll.scrollTo((start - margin).coerceAtLeast(0))
        } else if (start + width > scroll.value + view) {
            scroll.scrollTo((start + width + margin - view).coerceIn(0, scroll.maxValue))
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged { rowFocused = it.hasFocus }
            // Down takes the season under the remote at once, so it never enters the list of the one left.
            .onPreviewKeyEvent { event ->
                val waiting = underRemote[0]
                if (!tv || !rowFocused || event.key != Key.DirectionDown || event.type != KeyEventType.KeyDown ||
                    waiting == selected || stops.none { it.number == waiting }
                ) {
                    return@onPreviewKeyEvent false
                }
                pick(waiting)
                scope.launch {
                    // The new season's list is composed and placed before the remote moves into it.
                    repeat(2) { withFrameNanos {} }
                    // A long season takes more frames than that: asked again until the remote moves.
                    var frames = 0
                    while (!focusManager.moveFocus(FocusDirection.Down) && frames++ < SEASON_ENTER_FRAMES) withFrameNanos {}
                }
                true
            }
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                drawRect(
                    color = baselineColor,
                    topLeft = Offset(0f, size.height - stroke),
                    size = Size(size.width, stroke),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            val room = rememberGlideRoom()
            val mark = remember { GlideMark() }
            val underlineColor = Tone.primaryAction
            EdgeStep(start = 24.dp + room, end = 24.dp + room, enabled = tv) {
                Row(
                    Modifier
                        .then(if (tv) Modifier.focusProperties { onEnter = { chosenFocus.requestFocus() } } else Modifier)
                        .glideJumps(horizontal = true).overhang(room)
                        .horizontalScroll(scroll).padding(horizontal = room)
                        // The chosen season's underline, gliding to the season picked.
                        .glideMark(mark, over = true) { rect, alpha ->
                            val barH = 2.5.dp.toPx()
                            val barW = (rect.width - 20.dp.toPx()).coerceAtLeast(12.dp.toPx())
                            drawRoundRect(
                                color = underlineColor,
                                topLeft = Offset(rect.left + (rect.width - barW) / 2f, rect.bottom - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(barH / 2f, barH / 2f),
                                alpha = alpha,
                            )
                        },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    stops.forEach { season ->
                        val interactions = remember { MutableInteractionSource() }
                        val focused by interactions.collectIsFocusVisibleAsState()
                        val hovered by interactions.collectIsHoveredAsState()
                        val chosen = season.number == selected
                        val held = season.state == EpisodeGuide.State.InChat
                        LaunchedEffect(focused) {
                            if (!focused || !tv) return@LaunchedEffect
                            delay(REMOTE_REST_MS)
                            pick(season.number)
                        }
                        val shape = RoundedCornerShape(Corner.Small)
                        val fill = when {
                            focused -> Tone.focusFill
                            hovered && !tv -> Tone.hoverOverlay
                            else -> Color.Transparent
                        }
                        Row(
                            Modifier
                                .then(
                                    if (chosen) {
                                        Modifier.onPlaced { chosenAt = it.positionInParent().x.roundToInt() to it.size.width }
                                    } else {
                                        Modifier
                                    },
                                )
                                .pressScale(interactions, Micro.PillPressScale)
                                .onFocusChanged { if (it.isFocused) underRemote[0] = season.number }
                                .then(if (chosen) Modifier.focusRequester(chosenFocus) else Modifier)
                                .alpha(if (held || focused || chosen) 1f else QUIET_SEASON)
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .background(fill)
                                .focusRing(focused, shape)
                                // A focused tab has its own fill; the underline stands under the chosen one.
                                .glideSlot(mark, chosen && !focused)
                                .semantics {
                                    role = Role.Tab
                                    this.selected = chosen
                                }
                                .clickable(
                                    interactionSource = interactions,
                                    indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                                ) { onSelect(season.number) }
                                .padding(horizontal = if (tv) 18.dp else 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (guide && held) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (focused) Tone.onFocusFill else Tone.accent)
                                        .clearAndSetSemantics { contentDescription = s.seriesInYourChats },
                                )
                            }
                            Text(
                                seasonName(season.number, s),
                                style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                                color = when {
                                    focused -> Tone.onFocusFill
                                    chosen -> Tone.text
                                    else -> Tone.muted
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (onMore != null && !tv) {
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusVisibleAsState()
            val hovered by interactions.collectIsHoveredAsState()
            Box(
                Modifier
                    .testTag(SERIES_SEASON_MORE_TAG)
                    .size(48.dp)
                    .pressScale(interactions)
                    .clip(CircleShape)
                    .background(
                        when {
                            focused -> Tone.focusFill
                            hovered -> Tone.hoverOverlay
                            else -> Color.Transparent
                        },
                    )
                    .focusRing(focused, CircleShape)
                    .clickable(
                        interactionSource = interactions,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        role = Role.Button,
                        onClick = onMore,
                    )
                    .semantics { contentDescription = s.commonMore },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    TmIcons.MoreVert,
                    contentDescription = null,
                    tint = if (focused) Tone.onFocusFill else Tone.muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * One episode as a card: its Telegram thumbnail with the progress line and the tick on it, the
 * "S1 E3" label, "Episode 3", the file's own name, and the running time, size and where the
 * viewer stopped.
 *
 * The thumbnail is the one TDLib already has for the message (the inline preview first, then the
 * small thumbnail file), loaded as the row scrolls into a lazy list; nothing of the video itself is
 * fetched for it. An episode posted with no thumbnail gets its generated cover, with its number set
 * large, so a long season of bare files still reads as a numbered set.
 *
 * An episode the chat holds in several copies (350 MB, 600 MB, 1.8 GB) is still one card, which
 * plays [chosen] and names its quality in the line of facts. Which copy is the show's choice, made
 * once for every episode with [QualityPicker] on the show's page and by the player's copy button
 * while watching, not a row of chips under every card.
 */
@Composable
fun EpisodeRow(
    episode: SeriesEpisode,
    point: WatchPoint?,
    finished: Boolean,
    upNext: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    chosen: MediaItem = episode.item,
    /** The episode playing, in the player's episode list: tinted and badged as such. */
    current: Boolean = false,
    /**
     * On a television, holding OK is [onLongClick]: the player's episode list marks an episode
     * watched that way. Off elsewhere, where OK only plays.
     */
    holdOk: Boolean = false,
    /** Hung on the row itself, for focus to land on. */
    lineModifier: Modifier = Modifier,
    /**
     * The episode's name from TMDB or TVmaze ([com.tmplayer.online.EpisodeNames.listName]), or
     * null for the plain "Episode 5". The S1 E5 line above it stays either way.
     */
    name: String? = null,
    /**
     * The episode as the provider lists it ([com.tmplayer.online.EpisodeNames.listed]): its still
     * is drawn over the video's own frame once it arrives, so the provider's picture comes first
     * and the frame only stands where it has none.
     */
    guide: com.tmplayer.online.MetaEpisode? = null,
    /** The provider's few lines about the episode under its facts, on the show's own page. */
    showOverview: Boolean = false,
    /** A large window's show page: a larger picture and type, as the page around it has. */
    large: Boolean = false,
    /**
     * The overview's two lines kept from the first frame, while the season's listing is on its way,
     * so the cards do not grow (and the list under them move) when the words arrive.
     */
    holdOverview: Boolean = false,
    /**
     * The player's episode list: the picture, the title and the running time, the provider's few
     * lines only on the card playing, no air date and no file size (those are the video's page's).
     */
    compact: Boolean = false,
    /** The picture's width where the list is narrower than the window (the player's side panel); null follows the window. */
    artWidth: Dp? = null,
    /**
     * How many quality versions of the episode this row stands for ([EpisodeVersions.count]). With
     * [onVersions], more than one puts a versions chip at the row's end that opens the picker.
     */
    versions: Int = 1,
    onVersions: (() -> Unit)? = null,
    /** Put on the versions chip, so the focus goes back to it when its picker closes. */
    versionsFocus: FocusRequester? = null,
    /** Ticked or not while episodes are being selected; null otherwise. */
    selected: Boolean? = null,
) {
    val shape = RoundedCornerShape(Corner.Medium)
    val flatRow = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(if (current) Tone.selectedFill.copy(alpha = 0.12f) else Color.Transparent)
    EpisodeLine(
        episode, chosen, point, finished, upNext, onClick, flatRow, onLongClick, current, holdOk, name,
        lineModifier = lineModifier,
        still = guide?.stillUrl,
        overview = guide?.overview?.trim()?.takeIf { compact && current && it.isNotEmpty() },
        large = large,
        holdOverview = false,
        compact = compact,
        artWidth = artWidth,
        credit = guide?.source?.takeIf { it.isNotBlank() }?.let { com.tmplayer.online.MetaWords.creditFrom(it) },
        airDate = guide?.airDate?.takeIf { showOverview && !compact },
        runtimeMin = guide?.runtimeMin?.takeIf { showOverview },
        versions = versions,
        onVersions = onVersions,
        versionsName = name,
        versionsFocus = versionsFocus,
        selected = selected,
    )
}

/**
 * A choice of one among a few short labels, as a round chip: a show's quality ("1080p"), with
 * [description] read out for it. Selected chip uses [Tone.selectedFill] / [Tone.onSelected], and
 * [Tone.surfaceHighest] on a television.
 */
@Composable
fun CopyChip(
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = label,
    enabled: Boolean = true,
    minTarget: Boolean = isTouch(),
) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = CircleShape
    // A television's focus is the light fill, so the chosen chip there takes the top tonal step instead.
    val restFill = when {
        !chosen -> Tone.surfaceHigh
        tv -> Tone.surfaceHighest
        else -> Tone.selectedFill
    }
    val fill = when {
        focused -> Tone.focusFill
        hovered && !tv && enabled -> Tone.hoverOverlay.compositeOver(restFill)
        else -> restFill
    }
    Text(
        label,
        style = if (tv) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
        color = when {
            focused -> Tone.onFocusFill
            chosen && !tv -> Tone.onSelected
            else -> Tone.text
        },
        maxLines = 1,
        modifier = modifier
            .pressScale(interactions, Micro.PillPressScale)
            .then(if (enabled) Modifier else Modifier.alpha(0.4f))
            .semantics {
                contentDescription = description
                selected = chosen
            }
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.Button, enabled = enabled, onClick = onClick)
            .then(if (minTarget) Modifier.minimumInteractiveComponentSize() else Modifier)
            .clip(shape)
            .background(fill)
            .focusRing(focused, shape, rest = restFill)
            .border(1.dp, if (chosen || focused) Color.Transparent else Tone.buttonEdge, shape)
            .padding(horizontal = 14.dp, vertical = if (tv) 8.dp else 6.dp),
    )
}

/**
 * A show posted in more than one quality: "Quality" and a chip for each ("1080p", "720p"), the one
 * the episodes play marked. One choice for the whole show, since whoever picks the 720p of one
 * episode wants the 720p of the next; nothing at all for a show posted in one quality.
 */
@Composable
fun QualityPicker(heights: List<Int>, selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (heights.size < 2) return
    val s = LocalStrings.current
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.seriesQuality, style = MaterialTheme.typography.labelLarge, color = Tone.muted, maxLines = 1, modifier = Modifier.padding(end = 4.dp))
        heights.forEach { height ->
            val label = qualityLabel(height)
            CopyChip(label, chosen = height == selected, onClick = { onSelect(height) }, description = s.seriesQualityPick(label))
        }
    }
}

/** "1080p", "4K": a picture height as a quality chip names it. */
internal fun qualityLabel(height: Int): String = if (height >= 2160) "4K" else "${height}p"

/**
 * The copy of [episode] nearest the show's chosen [height]: the same quality where the episode has
 * it, else the closest, the lower on a tie. [fallback] for an episode with one copy, or none with
 * a quality to compare.
 */
internal fun copyAt(episode: SeriesEpisode, height: Int?, fallback: MediaItem): MediaItem {
    if (height == null || episode.copies.size <= 1) return fallback
    return episode.copies
        .mapNotNull { copy -> VideoCopies.heightOf(copy)?.let { copy to it } }
        .minWithOrNull(compareBy<Pair<MediaItem, Int>> { kotlin.math.abs(it.second - height) }.thenBy { it.second })
        ?.first ?: fallback
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeLine(
    episode: SeriesEpisode,
    item: MediaItem,
    point: WatchPoint?,
    finished: Boolean,
    upNext: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)?,
    current: Boolean = false,
    holdOk: Boolean = false,
    name: String? = null,
    still: String? = null,
    overview: String? = null,
    large: Boolean = false,
    holdOverview: Boolean = false,
    /** "From Kitsu": whose words an anime's episode carries, on the line of the video's own facts. */
    credit: String? = null,
    /** The provider's `yyyy-MM-dd` for the episode, written in the UI language in the line of facts. */
    airDate: String? = null,
    /** The provider's running time, for an episode whose file does not say how long it is. */
    runtimeMin: Int? = null,
    compact: Boolean = false,
    artWidth: Dp? = null,
    versions: Int = 1,
    onVersions: (() -> Unit)? = null,
    versionsName: String? = null,
    versionsFocus: FocusRequester? = null,
    /** The focus and its tracking, hung on the focusable line (the card's look is [modifier]). */
    lineModifier: Modifier = Modifier,
    selected: Boolean? = null,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val cover = rememberCover(item)
    val art = artWidth ?: episodeArtWidth(large, tv)
    val chipShown = versions > 1 && onVersions != null
    val menuShown = !tv && onLongClick != null
    val hasTrailing = (chipShown && onVersions != null) || menuShown
    val codeLabel = remember(episode, s) {
        EpisodeLabel.of(s, episode.season, episode.episode, SeriesShelf.episodeOf(episode.item).lastEpisode, episode.partLetter)
    }
    // The player's list has the number before the name and the season on its tab, and the code again
    // was cut at its end: only a file of several episodes still needs it there.
    val showCode = !compact || (SeriesShelf.episodeOf(episode.item).lastEpisode ?: 0) > episode.episode
    val epNumberPrefix = remember(episode.episode, episode.partLetter) {
        "${episode.episode}${episode.partLetter.orEmpty()}."
    }
    val titleStyle = if (large || tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall
    val linePad = if (tv || large) 10.dp else 4.dp
    val lineGap = if (large) 16.dp else if (tv) 14.dp else 12.dp
    // What a finger's row needs beside the picture to keep the title's longest word whole, measured
    // in the title's own style, so it holds with whatever fonts the device has. Zero on a television.
    val wordsNeed = if (tv) {
        0
    } else {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val resolver = LocalFontFamilyResolver.current
        val direction = LocalLayoutDirection.current
        val title = name ?: s.seriesEpisode(episode.episode)
        val heading = titleStyle.copy(fontWeight = FontWeight.SemiBold)
        remember(title, epNumberPrefix, heading, density, resolver, direction) {
            val words = ParagraphIntrinsics(
                text = title,
                style = resolveDefaults(heading, direction),
                annotations = emptyList(),
                density = density,
                fontFamilyResolver = resolver,
            ).minIntrinsicWidth
            val number = measurer.measure(epNumberPrefix, heading, maxLines = 1).size.width
            with(density) { TITLE_NUMBER_GAP.roundToPx() } + number + kotlin.math.ceil(words).toInt() + 1
        }
    }
    val line: @Composable (Modifier) -> Unit = { lineMod ->
        Row(
            lineMod
                .fillMaxWidth()
                .clip(shape)
                .background(
                    when {
                        focused -> Tone.surfaceHigh
                        hovered && !tv -> Tone.hoverOverlay
                        else -> Color.Transparent
                    },
                )
                .focusEdge(focused, shape)
                .then(
                    if (onLongClick != null && tv && holdOk) {
                        Modifier.okHold(interactions, onClick, onLongClick)
                    } else if (onLongClick != null && !tv) {
                        Modifier.tvPressScale(interactions).combinedClickable(
                            interactionSource = interactions,
                            indication = androidx.compose.foundation.LocalIndication.current,
                            role = Role.Button,
                            onClick = onClick,
                            onLongClick = onLongClick,
                        )
                    } else {
                        Modifier.tvPressScale(interactions).clickable(
                            interactionSource = interactions,
                            indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                            role = Role.Button,
                            onClick = onClick,
                        )
                    },
                )
                .padding(horizontal = linePad, vertical = if (tv || large) 8.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(lineGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PickArt(
                LocalTicked.current,
                Modifier
                    .then(if (tv) Modifier.width(art) else Modifier.givingWay(art, lineGap, wordsNeed))
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(Corner.Small))
                    .testTag(EPISODE_ART_TAG),
                corner = Corner.Small,
                small = true,
            ) {
                com.tmplayer.ui.components.SensitiveShield(item) {
                    MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), cover = cover, compactCover = true, showCoverTitle = false)
                    EpisodeStill(still, Modifier.fillMaxSize())
                }
                val fraction = episodeBarFraction(point, finished)
                if (fraction > 0f) {
                    Box(Modifier.matchParentSize().background(Scrims.tileFoot))
                    com.tmplayer.ui.components.ProgressLine(fraction, Modifier.align(Alignment.BottomCenter), inset = 6.dp)
                }
                if (finished) {
                    WatchedBadge(
                        size = if (tv) 22.dp else 18.dp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(TileBadgeInset),
                    )
                }
                if (upNext && !finished) {
                    Icon(
                        TmIcons.Play,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(if (tv) 36.dp else 28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(4.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(TITLE_NUMBER_GAP),
                ) {
                    Text(
                        epNumberPrefix,
                        style = titleStyle,
                        color = Tone.muted,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        name ?: s.seriesEpisode(episode.episode),
                        style = titleStyle,
                        color = Tone.text,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val stopped = point?.takeIf { it.positionMs > 0 && !finished }
                    ?.let { s.seriesStoppedAt(StreamStats.formatClock(it.positionMs)) }
                val aired = remember(airDate, s) { airDate?.let { day(it, s) } }
                // Where it was left comes first: a narrow row cuts the line's end, never that.
                val meta = listOfNotNull(
                    stopped ?: s.seriesWatchedLabel.takeIf { finished },
                    MediaMapper.formatDuration(item.durationSec).ifEmpty { null }
                        ?: runtimeMin?.takeIf { it in 1..MAX_RUNTIME_MIN }?.let { MediaMapper.formatDuration(it * 60) }?.ifEmpty { null },
                    aired.takeIf { tv || large },
                    item.takeIf { episode.copies.size > 1 && VideoCopies.heightOf(it) != null }?.copyQuality(),
                    credit.takeIf { !compact },
                ).joinToString("  ·  ")
                val badge = when {
                    current -> s.episodesPlaying
                    upNext && !finished -> s.seriesUpNextBadge
                    else -> null
                }
                val subStyle = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (badge != null) EpisodeBadge(badge)
                    if (showCode) {
                        Text(
                            codeLabel,
                            style = subStyle,
                            color = Tone.muted,
                            maxLines = 1,
                        )
                    }
                    if (meta.isNotEmpty()) {
                        if (showCode) Box(Modifier.size(3.dp).clip(CircleShape).background(Tone.muted))
                        Text(
                            meta,
                            style = subStyle,
                            color = if (stopped != null || finished) Tone.accent else Tone.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
                if (overview != null || holdOverview) {
                    Text(
                        overview.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Tone.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
    if (selected != null) {
        Box(modifier) { TickedCard(selected, row = true) { line(lineModifier) } }
    } else if (hasTrailing) {
        val chip: @Composable () -> Unit = {
            if (chipShown && onVersions != null) {
                CopyChip(
                    s.detailVersions(versions),
                    chosen = false,
                    onClick = onVersions,
                    modifier = Modifier
                        .padding(end = if (menuShown) 0.dp else 6.dp)
                        .then(if (versionsFocus != null) Modifier.focusRequester(versionsFocus) else Modifier)
                        .testTag(EPISODE_VERSIONS_TAG),
                    description = s.seriesVersionsChip(versions, versionsName ?: s.seriesEpisode(episode.episode)),
                    minTarget = true,
                )
            }
        }
        val menu: @Composable () -> Unit = {
            if (menuShown && onLongClick != null) {
                val menuInteractions = remember { MutableInteractionSource() }
                val menuFocused by menuInteractions.collectIsFocusVisibleAsState()
                val menuHovered by menuInteractions.collectIsHoveredAsState()
                Box(
                    Modifier
                        .testTag(EPISODE_MORE_TAG)
                        .size(width = 40.dp, height = 48.dp)
                        .pressScale(menuInteractions)
                        .clip(CircleShape)
                        .background(
                            when {
                                menuFocused -> Tone.focusFill
                                menuHovered -> Tone.hoverOverlay
                                else -> Color.Transparent
                            },
                        )
                        .focusRing(menuFocused, CircleShape)
                        .clickable(
                            interactionSource = menuInteractions,
                            indication = androidx.compose.foundation.LocalIndication.current,
                            role = Role.Button,
                            onClick = onLongClick,
                        )
                        .semantics { contentDescription = s.commonMoreOptions },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        TmIcons.MoreVert,
                        contentDescription = null,
                        tint = if (menuFocused) Tone.onFocusFill else Tone.muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (tv) {
            Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                line(lineModifier.weight(1f))
                chip()
                menu()
            }
        } else {
            val needs = with(LocalDensity.current) { linePad.roundToPx() * 2 + art.roundToPx() + lineGap.roundToPx() } + wordsNeed
            // The chip under the title starts where the title does, the picture given way or not.
            val textStart: Density.(Int) -> Int = { width ->
                linePad.roundToPx() + shownArt(width - linePad.roundToPx() * 2, art, lineGap, wordsNeed) + lineGap.roundToPx()
            }
            TrailingGivesWay(needs, textStart, modifier, { line(lineModifier) }, chip, menu)
        }
    } else {
        line(modifier.then(lineModifier))
    }
}

/**
 * A touch or pointer episode row: the line, then its versions chip and its menu dots. Where they
 * would leave the line less than [lineNeeds] (the title's longest word would be cut), the chip
 * goes under the title, from [textStart] (of the row's width); where that is still not enough, the
 * dots go with it, and the line's picture gives way ([givingWay]).
 */
@Composable
private fun TrailingGivesWay(
    lineNeeds: Int,
    textStart: Density.(Int) -> Int,
    modifier: Modifier,
    line: @Composable () -> Unit,
    chip: @Composable () -> Unit,
    menu: @Composable () -> Unit,
) {
    Layout(contents = listOf(line, chip, menu), modifier = modifier) { (lines, chips, menus), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chipItem = chips.firstOrNull()?.measure(loose)
        val menuItem = menus.firstOrNull()?.measure(loose)
        val chipWidth = chipItem?.width ?: 0
        val menuWidth = menuItem?.width ?: 0
        val chipBeside = width - chipWidth - menuWidth >= lineNeeds
        val menuBeside = chipBeside || width - menuWidth >= lineNeeds
        val lineWidth = width - (if (chipBeside) chipWidth else 0) - (if (menuBeside) menuWidth else 0)
        val lineItem = lines.first().measure(constraints.copy(minWidth = lineWidth, maxWidth = lineWidth, minHeight = 0))
        val top = maxOf(
            lineItem.height,
            if (chipBeside) chipItem?.height ?: 0 else 0,
            if (menuBeside) menuItem?.height ?: 0 else 0,
        )
        val below = maxOf(
            if (chipBeside) 0 else chipItem?.height ?: 0,
            if (menuBeside) 0 else menuItem?.height ?: 0,
        )
        layout(width, top + below) {
            fun centred(height: Int) = (top - height) / 2
            lineItem.placeRelative(0, centred(lineItem.height))
            if (chipItem != null) {
                if (chipBeside) {
                    chipItem.placeRelative(lineWidth, centred(chipItem.height))
                } else {
                    val end = width - if (menuBeside) 0 else menuWidth
                    val x = textStart(lineWidth).coerceAtMost(end - chipWidth).coerceAtLeast(0)
                    chipItem.placeRelative(x, top + (below - chipItem.height) / 2)
                }
            }
            if (menuItem != null) {
                val y = if (menuBeside) centred(menuItem.height) else top + (below - menuItem.height) / 2
                menuItem.placeRelative(width - menuWidth, y)
            }
        }
    }
}

/** [art] in pixels, less where [room] leaves the title's longest word ([words]) too little: at least half. */
private fun Density.shownArt(room: Int, art: Dp, gap: Dp, words: Int): Int {
    val full = art.roundToPx()
    return (room - gap.roundToPx() - words).coerceIn(full / 2, full)
}

/** An episode row's picture, as wide as [shownArt] says. */
private fun Modifier.givingWay(art: Dp, gap: Dp, words: Int): Modifier = layout { measurable, constraints ->
    val width = shownArt(constraints.maxWidth, art, gap, words).coerceIn(constraints.minWidth, constraints.maxWidth)
    val placed = measurable.measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0))
    layout(placed.width, placed.height) { placed.placeRelative(0, 0) }
}

/** Between an episode's number and its name. */
private val TITLE_NUMBER_GAP = 5.dp

/** The versions chip of an episode row, for tests. */
const val EPISODE_VERSIONS_TAG = "episode_versions_chip"

/** The versions picker being open for [episode], [playing] its chosen version with the others in its versions. */
private class VersionsOpen(
    val episode: SeriesEpisode,
    val playing: MediaItem,
    val returnFocus: FocusRequester,
)

/**
 * An episode's still from the provider, faded in over whatever stands under it (the video's own
 * frame) once it is decoded, at the copy the card's drawn width needs
 * ([com.tmplayer.online.MetaImageSize.still]): TMDB's `w185` or `w300` for a card, a few
 * kilobytes that land at once, never the full size still a large backdrop would want. The card
 * holds its 16:9 place from the start, so nothing moves when it arrives.
 */
private sealed interface EpisodeStillState {
    data object Empty : EpisodeStillState
    data class Loaded(val bitmap: androidx.compose.ui.graphics.ImageBitmap) : EpisodeStillState
}

/**
 * An episode's still from the provider, faded in independently via [com.tmplayer.ui.components.FadeOver]
 * over [com.tmplayer.ui.theme.Motion.Normal] on non-TV once decoded (T3.23), or appearing at once
 * when cached or on television.
 */
@Composable
internal fun EpisodeStill(url: String?, modifier: Modifier = Modifier) {
    if (url == null) return
    val online = com.tmplayer.online.OnlineMetadata.current ?: return
    val screen = com.tmplayer.ui.components.rememberOnScreen()
    BoxWithConstraints(modifier.onScreen(screen)) {
        val pixels = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val sized = remember(url, pixels) { com.tmplayer.online.MetaImageSize.still(url, pixels) }
        val decode = pixels.coerceIn(EPISODE_STILL_MIN_DECODE, EPISODE_STILL_MAX_DECODE)
        var bitmap by remember(sized) { mutableStateOf(com.tmplayer.data.Thumbnails.peekOnline(sized, decode)) }
        LaunchedEffect(sized) {
            // Asked again on each epoch, a pause ending included, while the card is on screen.
            if (bitmap == null) {
                kotlinx.coroutines.withContext(screen.turn) {
                    online.epoch.untilKnown(
                        ask = { com.tmplayer.data.Thumbnails.online(sized, decode) { online.image(sized) } },
                        unknown = { it == null },
                        answer = { bitmap = it },
                    )
                }
            }
        }
        val state = bitmap?.let(EpisodeStillState::Loaded) ?: EpisodeStillState.Empty
        com.tmplayer.ui.components.FadeOver(
            target = state,
            modifier = Modifier.fillMaxSize(),
            durationMs = com.tmplayer.ui.theme.Motion.Normal,
        ) { shown ->
            if (shown is EpisodeStillState.Loaded) {
                androidx.compose.foundation.Image(
                    shown.bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    filterQuality = com.tmplayer.data.Thumbnails.drawFilter,
                )
            }
        }
    }
}

/** A running time past a day is garbage from outside, not a length. */
private const val MAX_RUNTIME_MIN = 24 * 60
private const val EPISODE_STILL_MIN_DECODE = 160
private const val EPISODE_STILL_MAX_DECODE = 420

/** The widest and tallest a title logo is set at the head of a show's page or a video's. */
internal val TITLE_LOGO_WIDTH = 320.dp
internal val TITLE_LOGO_HEIGHT = 96.dp
internal val TITLE_LOGO_WIDTH_TV = 380.dp
internal val TITLE_LOGO_HEIGHT_TV = 120.dp
internal val TITLE_LOGO_WIDTH_LARGE = 480.dp
internal val TITLE_LOGO_HEIGHT_LARGE = 150.dp

/**
 * The show's play pill, naming what it starts: "Resume S01E04 · 12 min left" for an episode left
 * part way (bare "Resume S01E04" while its length is unknown), "Continue S01E05" once earlier ones
 * are watched, else "Play S01E01". [withTimeLeft] false drops the time left (the Home hero's pill,
 * whose facts line already says it): "Resume S01E04".
 */
fun seriesPlayLabel(code: String, point: WatchPoint?, anyWatched: Boolean, withTimeLeft: Boolean = true): String {
    val at = point?.positionMs ?: 0L
    return when {
        withTimeLeft && at > 0 && point != null && point.durationMs > at -> {
            val minutes = ((point.durationMs - at + 59_999) / 60_000).coerceAtLeast(1)
            L.seriesResumeLeft(minutes = minutes, code = code)
        }
        at > 0 -> L.seriesResume(code)
        anyWatched -> L.seriesContinue(code)
        else -> L.seriesPlay(code)
    }
}

/** "Up next" or "Playing" beside an episode's label, in the accent. */
@Composable
private fun EpisodeBadge(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = Tone.onAccent,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(Tone.accent)
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

/**
 * A show opened, as a page: the backdrop (the show's own when posters and overviews have one,
 * else the next episode's Telegram thumbnail as a soft field, else its generated cover) with the
 * poster beside the title when online, the facts line ("2021 · 3 seasons · 24 eps · 12 of 24
 * watched · the chat"), the overview, one bright pill straight to the next episode and the other
 * actions round beside it, then the season picker and the episodes of the chosen season as cards.
 * Everything scrolls as one, so the backdrop leaves the screen as the episodes come up.
 *
 * [seasonPicker] is the platform's: tabs on a phone and a television ([SeasonTabs], the default),
 * a dropdown on the desktop. On a television the play button takes focus first, so OK straight
 * after opening a show carries on where the viewer left it, and Down walks to the seasons and
 * then the episodes.
 *
 * Beside the play button, Download queues the season shown. Once some of that season is watched
 * and some is not, Download season and Download unwatched are two buttons side by side, so a
 * remote reaches both along the same line.
 *
 * The bright pill always plays, whatever "Open a video's page first" says: it names the episode it
 * starts ("Play S01E04", "Resume S01E04 · 12 min left"), and a press that opened a page instead
 * would leave a viewer pressing Play again and getting the page again. An episode's own card is a
 * tile like any other, so [onOpenEpisode] is where a platform sends it to that episode's page
 * first; null plays it with [onPlay], as before.
 *
 * [contentPadding] is the page's margin for the words and the rows; the backdrop runs full bleed
 * under it. [trailing] sits at the top end over the backdrop, for the platform's own close or back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeriesPanel(
    series: Series,
    watch: SeriesWatch,
    onPlay: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onLongClick: ((MediaItem) -> Unit)? = null,
    seasonPicker: (@Composable (stops: List<EpisodeGuide.Season>, selected: Int, guide: Boolean, onSelect: (Int) -> Unit) -> Unit)? = null,
    /** At the top end over the backdrop, for the platform's own close or back control. */
    trailing: @Composable () -> Unit = {},
    /**
     * An episode card's click or OK, when it opens the episode's page rather than playing it.
     * Handed a way to put focus back on the card when that page closes. Null plays the episode.
     */
    onOpenEpisode: ((MediaItem, refocus: () -> Unit) -> Unit)? = null,
    /** Opens a video's detail, for "More like this"; null leaves that row out. */
    onOpenItem: ((MediaItem) -> Unit)? = onLongClick,
    /**
     * Queues the season shown, or its unwatched episodes, through the platform's multi-download;
     * null leaves the download buttons out.
     */
    onDownload: ((SeasonDownloadRequest) -> Unit)? = null,
    /** Stops a copy that is coming down, from an episode's Cancel download line; null leaves that line out. */
    onCancelDownload: ((MediaItem) -> Unit)? = null,
    /**
     * [MediaItem.id] of every episode copy in the Downloads folder, so the download buttons say
     * when the season is downloaded already, rather than offering it again. Kept up to date by
     * the platform, so a download deleted while the page is open offers it again.
     */
    downloadedIds: Set<String> = emptySet(),
    /** The chat the show was posted in, for the facts line; null leaves it out. */
    chatTitle: String? = null,
    /**
     * The round back button at the top start, for a finger or a pointer; null leaves it out (a
     * remote has Back). It sits in a band that fills in as the page scrolls, with the show's
     * name in it, so the page passes under the band rather than under a bare button.
     */
    onBack: (() -> Unit)? = null,
    /** What the band keeps clear at the top: the status bar on a phone, nothing on the desktop. */
    barInsets: WindowInsets = WindowInsets(0),
    /**
     * Plays an episode from its first frame, forgetting where it stopped. Offered beside the play
     * pill while that pill resumes an episode part way, as a video's own page offers it beside
     * Resume; null leaves it out.
     */
    onStartOver: ((MediaItem) -> Unit)? = null,
    /**
     * Watch later, Mark as watched (the season shown or the whole show, through [ShowMenu]) and
     * Go to the chat, as round buttons after Play (HX20); null leaves them out.
     */
    showActions: ShowActions? = null,
    /**
     * "Only show what I have" (T9): on, the page lists the seasons and episodes the chats hold and
     * nothing else; off, it lists everything the metadata knows. [onOnlyMine] flips it and keeps the
     * choice; null leaves the button out. Shown only for a show with something missing.
     */
    onlyMine: Boolean = false,
    onOnlyMine: ((Boolean) -> Unit)? = null,
    /**
     * "Fix this video" for the show: opens the platform's fix window over its first episode, which
     * the match of the whole show follows. Null leaves Fix match out of the More sheet.
     */
    onFixMatch: (() -> Unit)? = null,
    /**
     * "Find in other chats": searches the words (the show and the episode's code) across the
     * viewer's other chats. Null leaves that button out of a missing episode's card.
     */
    onFindElsewhere: ((String) -> Unit)? = null,
    /** "Keep the next 2 episodes" (WP-84); null leaves the button out. Hidden for a chat that restricts saving. */
    keepNext: KeepNextSwitch? = null,
    /**
     * Versions of an episode (issue #43): the remembered pick and how to remember one. Null leaves
     * the versions chip out, and each row plays the copy [SeriesWatch.pick] chooses.
     */
    versions: EpisodeVersionChoice? = null,
    /**
     * Whether the chat has been searched through for the show ([WholeSeries.Whole.complete]). Until
     * it has, the page lists what is held and calls nothing missing: the rest may be a page away.
     */
    complete: Boolean = true,
    /** Multi select of episodes, from their menu; null where the platform has none. */
    selection: EpisodeSelection? = null,
    /** How that search stands, for the line that says so; null shows it as still looking. */
    wholeRead: WholeSeries.Whole? = null,
    /** Searches the chat again after it failed. */
    onCheckAgain: () -> Unit = {},
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val uiState = remember(series.key) { SeriesUiState() }
    // The marks card, open while the Watched button's choices are up. Kept in one holder: see HX1 below.
    val marking = remember(series.key) { mutableStateOf(false) }
    // The episode whose hold menu is open (HX108), with the copy its card plays.
    val episodeHold = remember(series.key) { mutableStateOf<EpisodeHold?>(null) }
    val progress = watch.progress(series)
    val next = progress.next
    val metaState = com.tmplayer.ui.online.rememberSeriesMetaState(series)
    val meta = metaState.value
    val extrasState = com.tmplayer.ui.online.rememberMetaExtrasState(meta, metaState.settled)
    val extras = extrasState.value
    // Every season and episode the metadata knows, with the chats' videos laid over them; null
    // (the page as it always was) with no metadata, for a wrong match, or while it is switched off.
    val today = remember { SeriesGuideRows.today() }
    val full = remember(series, meta, extras, today, complete) {
        if (complete) SeriesGuideRows.full(series, meta, extras, today) else null
    }
    val guide = if (onlyMine) null else full
    val stops = remember(series, guide) { guide ?: SeriesGuideRows.held(series) }
    var season by rememberSaveable(series.key) {
        mutableIntStateOf(next?.season ?: series.seasons.first().number)
    }
    val shown = SeriesGuideRows.seasonOf(series, SeriesGuideRows.shownNumber(season, series, stops))
    // The qualities the show was posted in, highest first, and the one its episodes play: the
    // viewer's pick here, else that of the copy they watched last, else of the newest upload.
    val heights = remember(series) {
        series.episodes.flatMap { it.copies }.mapNotNull(VideoCopies::heightOf).distinct().sortedDescending()
    }
    var pickedHeight by rememberSaveable(series.key) { mutableStateOf<Int?>(null) }
    // The episode whose versions picker is open (issue #43), and the row to give focus back to.
    var choosingVersion by remember(series.key) { mutableStateOf<VersionsOpen?>(null) }
    choosingVersion?.let { open ->
        VersionsPicker(
            item = open.playing,
            onDismiss = {
                choosingVersion = null
                val _ = runCatching { open.returnFocus.requestFocus() }
            },
            onPick = { copy -> versions?.onPick?.invoke(copy) },
            chatTitle = chatTitle.orEmpty(),
            started = { copy -> (watch.point(copy)?.fraction ?: 0f) > 0f },
            // An episode is watched as a whole: with any version watched, every version says so.
            watched = open.playing.versions.any(watch.finished),
        )
    }
    val height = pickedHeight ?: (progress.like ?: next?.item ?: series.cover).let(VideoCopies::heightOf)
    fun copyOf(episode: SeriesEpisode, fallback: MediaItem) =
        if (pickedHeight == null) fallback else copyAt(episode, pickedHeight, fallback)
    val playFocus = remember { FocusRequester() }
    // Whether Play holds focus, and whether the viewer has pressed a key on the page yet: Play is
    // asked for until it has focus or a key has gone elsewhere. Not "until anything has focus":
    // the window hands focus to the first control it can reach as soon as it gets it, which on a
    // slow television is the season tab, before Play is even laid out.
    var playFocused by remember(series.key) { mutableStateOf(false) }
    var keyPressed by remember(series.key) { mutableStateOf(false) }
    // A page opened from a card on the TV home screen comes up before its window has focus, and a
    // request made then is lost; it is made again once the window has it.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // Set once Play has been placed. Play sits in a lazy list item in a window of its own, and on a
    // slow television that item is laid out well after the page opens: a request before then is
    // lost, so it waits for Play itself rather than for a count of frames, which a stick outlasts.
    var playPlaced by remember(series.key) { mutableStateOf(false) }
    // The episode OK last played from this page on a television, by its id: Back from the player
    // puts the remote back on it rather than on Play or the season tabs (user, 2026-10-23). Saved,
    // since a 1 GB stick may let the app go while the player is up and build the page again on the
    // way back, which used to start on Play. Any other OK on the page forgets it.
    val episodeReturn = com.tmplayer.ui.components.deviceForm() == com.tmplayer.data.DeviceForm.Tv && onOpenEpisode == null
    var returnEpisode by rememberSaveable(series.key) { mutableStateOf<String?>(null) }
    val episodeFocus = remember(series.key) { EpisodeFocus() }
    LaunchedEffect(series.key, windowFocused, playPlaced) {
        if (!tv || !windowFocused || !playPlaced) return@LaunchedEffect
        // Back from an episode: that episode takes the focus (below), not Play.
        if (returnEpisode != null) return@LaunchedEffect
        // Asked again on each frame until Play has focus, for as long as a slow first
        // layout may take.
        val until = System.nanoTime() + FOCUS_WAIT_NS
        while (System.nanoTime() < until) {
            withFrameNanos { }
            if (playFocused || keyPressed) return@LaunchedEffect
            val _ = runCatching { playFocus.requestFocus() }
        }
    }
    // Download is for the season shown, so its buttons follow the season picked.
    val downloads = onDownload != null && !SeasonDownload.restricted(shown)
    val buttons = rememberSeasonButtons(downloads, watch, series, shown, downloadedIds)
    val bothDownloads = downloads && SeasonDownload.unwatchedDiffers(shown, watch.finished)
    // An episode's own download line follows the season's gate and its own saving rule; one already
    // in the Downloads folder has none, one on the queue has Cancel.
    val queueNow = com.tmplayer.ui.components.rememberDownloadQueue()
    val episodeDownload = { episode: SeriesEpisode, chosen: MediaItem ->
        if (!downloads || SeasonDownload.restricted(episode) || episode.copies.any { it.id in downloadedIds }) {
            null
        } else {
            val coming = episode.copies.filter { queueNow.value[it.fileId]?.busy == true }
            EpisodeDownload(
                running = coming.isNotEmpty(),
                onDownload = { onDownload?.invoke(watch.downloadEpisode(episode, chosen)) },
                onCancel = onCancelDownload?.let { cancel -> { coming.forEach(cancel) } },
            )
        }
    }

    // The provider's names under the chat's numbers, where the chat counts straight through (issue 31).
    val numbering = remember(series, extras) { EpisodeGuide.numbering(series, extras) }
    val names = rememberSeasonEpisodes(meta, shown.number, remember(shown) { SeriesGuideRows.numbers(shown) }, numbering.seasons, numbering.split)
    val allRows = remember(series, shown, guide, names, extras, today) { SeriesGuideRows.rows(series, shown, guide, names, extras, today) }
    val rows = remember(allRows, uiState.filterUnwatched, uiState.filterDownloaded, downloadedIds, watch) {
        filterSeriesEpisodeRows(allRows, uiState.filterUnwatched, uiState.filterDownloaded, downloadedIds, watch)
    }
    val gapPrompt = remember(series.key) { GapPrompt() }
    // The first frame waits a moment for what the caches hold, so a show seen before is drawn
    // whole at once; what is still coming after that has its place held (DetailSlots.kt).
    val namesSettled = meta == null || meta.kind != com.tmplayer.online.MetaKind.Show || names != null
    val logoReady = com.tmplayer.ui.online.rememberTitleLogoReady(meta, metaState.settled)
    val firstPaint = rememberFirstPaint(series.key, metaState.settled && extrasState.settled && logoReady && namesSettled)
    val expired = rememberHoldExpired(series.key)
    val releaseMeta = (metaState.settled || expired) && meta == null
    val releaseExtras = releaseMeta || (expired && !extrasState.settled && extras == null)
    val titleHold = logoMayCome(metaState)
    val holdTitle = remember(series.key, firstPaint) { titleHold } && !releaseMeta
    val holdMetaLines = remember(series.key, firstPaint) { !extrasState.settled } && !releaseExtras
    val holdOverview = remember(series.key, firstPaint) { !metaState.settled } && !releaseMeta
    val holdPoster = meta?.posterUrl != null || (remember(series.key, firstPaint) { !metaState.settled } && !releaseMeta)
    val holdTrailer = extras?.trailer != null || (remember(series.key, firstPaint) { !extrasState.settled } && !releaseExtras)
    val yearInFacts = remember(series.key, firstPaint) { metaState.settled }
    val onlineBackdrop = remember(series.key, firstPaint) { meta?.backdropUrl != null || !metaState.settled }
    // A season's episode words held per season: from its first frame while its listing comes.
    val seasonExpired = rememberHoldExpired(series.key to shown.number)
    val namesComing = !seasonExpired && (!metaState.settled || (meta?.kind == com.tmplayer.online.MetaKind.Show && names == null))
    val holdEpisodeWords = remember(series.key, shown.number, firstPaint) { namesComing } && !releaseMeta && !seasonExpired
    val trailers = rememberTrailerLauncher()
    // The trailer's player, once for the page and outside its list: placed in the list's first
    // item it was composed twice while the first paint's list handed over to the live one, and
    // two players opened one over the other (sound over a black screen, 2026-10-22).
    TrailerHost(trailers)
    val target = next ?: series.episodes.first()
    val art = next?.item ?: target.item
    val (cover, source) = rememberSeriesArt(art, series.title, meta)
    val allowParallax = androidx.compose.runtime.rememberUpdatedState(
        rememberMotionAllowed() && !tv && !com.tmplayer.ui.theme.LocalFocusStyle.current.tv && !com.tmplayer.ui.theme.Motion.television,
    )
    val pad = contentPadding.horizontalOnly()

    // An anime season runs to hundreds of episodes, and scrolling to the 850th is no way to find
    // it. Past [EPISODE_RANGE] the season is cut into ranges, opened on the one holding the next
    // episode to watch.
    val ranges = remember(rows) {
        if (rows.size > EPISODE_RANGE) rows.chunked(EPISODE_RANGE) else emptyList()
    }
    var rangeAt by remember(shown) {
        mutableIntStateOf(ranges.indexOfFirst { range -> next != null && range.any { it is EpisodeGuide.Row.Have && it.episode.sameAs(next) } }.coerceAtLeast(0))
    }
    val listed = ranges.getOrNull(rangeAt) ?: rows
    // The copy an episode's line plays: the show's chosen quality, when the viewer picked one here,
    // outranks what was remembered per episode; else the version remembered for this episode, else
    // the show's own choice.
    fun playedCopy(episode: SeriesEpisode): MediaItem {
        val shownCopy = if (next != null && episode.sameAs(next)) next.item else watch.pick(episode, progress)
        return if (pickedHeight != null || versions == null) copyOf(episode, shownCopy) else EpisodeVersions.resolve(episode, versions.picks, shownCopy)
    }
    selection?.let { picking ->
        SideEffect {
            picking.onListed(
                listed.mapNotNull { row ->
                    when (row) {
                        is EpisodeGuide.Row.Have -> playedCopy(row.episode)
                        is EpisodeGuide.Row.Pack -> row.pack.item
                        is EpisodeGuide.Row.Gap -> null
                    }
                },
            )
        }
    }
    // The next rows are composed once the page is painted, so their stills are asked for before
    // any scroll. It follows the jumps into a long season too, which a cache window does not.
    val list = rememberJumpAheadListState(
        enabled = true,
        atLeast = if (tv) 3 else 6,
        contents = listOf(series.key, shown.number, rangeAt),
    )
    // Another season or range picked while the episodes fill the screen: back up to the picker,
    // with the new list under it. Opening is its own case, below. Saved, so a page brought back
    // after the phone is turned keeps where it was scrolled to rather than opening again.
    var opened by rememberSaveable(series.key) { mutableStateOf(false) }
    // Where the up-next episode sits in the list shown, or -1 when it is in another season or range.
    val upNextAt = if (next != null) listed.indexOfFirst { it is EpisodeGuide.Row.Have && it.episode.sameAs(next) } else -1
    val upNextFocus = remember(series.key) { FocusRequester() }
    // Episode cards a row on a large window (see the grid below); one elsewhere.
    val episodeColumns = remember(series.key) { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(shown.number, rangeAt, firstPaint) {
        // Nothing to scroll while the first frame is held for the caches.
        if (!firstPaint) return@LaunchedEffect
        if (!opened) {
            opened = true
            // A long season (an anime's hundreds) opens on its up-next episode under a finger, one
            // card of what came before above it, so nobody scrolls to the 57th by hand. A short one
            // opens at the top, where the hero and Play are. A remote gets there with Down from Play.
            // A large window's grid holds [episodeColumns] episodes a row: the row before the one
            // holding the up-next episode.
            val perRow = episodeColumns.intValue.coerceAtLeast(1)
            if (!tv && upNextAt > 0 && listed.size > LONG_SEASON) list.scrollToItem(FIRST_EPISODE_ITEM + (upNextAt / perRow - 1).coerceAtLeast(0))
            return@LaunchedEffect
        }
        if (list.firstVisibleItemIndex > SEASONS_ITEM) list.scrollToItem(SEASONS_ITEM)
    }
    // Back from the player (the window has the focus again, or the page was built again behind
    // it), the remote lands on the episode it was played from. Held for a few frames, as a list's
    // tile is after a video's page, so the page's own first focus does not take it back; scrolled
    // to first when the list has not composed it, and its range picked again when the page was
    // rebuilt on the up-next one.
    val ranged by rememberUpdatedState(ranges)
    val listedNow by rememberUpdatedState(listed)
    LaunchedEffect(series.key, windowFocused, firstPaint) {
        if (!episodeReturn || !windowFocused || !firstPaint) return@LaunchedEffect
        val id = returnEpisode ?: return@LaunchedEffect
        var settled = 0
        for (frame in 0 until EPISODE_RETURN_FRAMES) {
            withFrameNanos { }
            if (episodeFocus.focused == id) {
                if (++settled >= EPISODE_RETURN_SETTLED_FRAMES) break
                continue
            }
            settled = 0
            if (episodeFocus.request(id)) continue
            val at = listedNow.indexOfFirst { it.key == id }
            if (at >= 0) {
                list.scrollToItem(FIRST_EPISODE_ITEM + at)
                continue
            }
            val range = ranged.indexOfFirst { members -> members.any { it.key == id } }
            if (range < 0 || range == rangeAt) break
            rangeAt = range
        }
    }
    // Down to the up-next card, scrolled into view first since a lazy list has not composed it yet:
    // from the seasons on a television, whose one row steps down to them, from Play elsewhere.
    // Up from the cards still reaches the seasons.
    val rowOnTv = tvRowHere()
    val downToUpNext = if (tv && upNextAt >= 0) {
        // Not a preview: the season tabs inside see Down first, for a season the remote has not
        // rested on yet. This would take that press to the up-next card of the season being left.
        Modifier.onKeyEvent { event ->
            if (event.key != Key.DirectionDown) return@onKeyEvent false
            if (event.type == KeyEventType.KeyDown) {
                scope.launch {
                    list.scrollToItem((FIRST_EPISODE_ITEM + upNextAt - 1).coerceAtLeast(SEASONS_ITEM))
                    withFrameNanos { }
                    val _ = runCatching { upNextFocus.requestFocus() }
                }
            }
            true
        }
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier
            .onPreviewKeyEvent { event ->
                keyPressed = true
                // OK on anything else (Play, a download, a season tab) forgets the episode played
                // last; OK on an episode sets it again as the press is let go.
                if (event.type == KeyEventType.KeyDown && event.key in OK_KEYS) returnEpisode = null
                false
            }
            // Should focus come into the page from outside before Play has it, it goes to Play.
            .then(if (tv) Modifier.focusProperties { onEnter = { val _ = runCatching { playFocus.requestFocus() } } } else Modifier)
            .focusGroup(),
    ) {
        val wide = maxWidth > maxHeight || maxWidth >= WIDE_PAGE
        val tvRow = tvRowHere()
        val reallyTv = tv || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || com.tmplayer.ui.theme.Motion.television
        val portraitCentered = !wide && !reallyTv
        val unmatched = (metaState.settled || expired) && meta == null
        val large = wide && !tv && com.tmplayer.ui.components.deviceForm() == com.tmplayer.data.DeviceForm.Desktop && maxWidth >= LARGE_PAGE
        val heroHeight = if (large) {
            (maxHeight * 0.74f).coerceIn(400.dp, 800.dp)
        } else if (wide) {
            (maxHeight * 0.74f).coerceIn(280.dp, 680.dp)
        } else {
            tallBackdropHeight(maxWidth, maxHeight, online = onlineBackdrop && !unmatched)
        }
        val heading: @Composable () -> Unit = {
            val title = meta?.title?.takeIf { it.isNotBlank() } ?: series.title
            val logoHeight = if (large) TITLE_LOGO_HEIGHT_LARGE else if (tvRow) TV_LOGO_HEIGHT else if (tv) TITLE_LOGO_HEIGHT_TV else TITLE_LOGO_HEIGHT
            val logoWidth = if (large) TITLE_LOGO_WIDTH_LARGE else if (tvRow) TITLE_LOGO_WIDTH else if (tv) TITLE_LOGO_WIDTH_TV else TITLE_LOGO_WIDTH
            val align = if (portraitCentered) Alignment.BottomCenter else Alignment.BottomStart
            TitleSlot(logoHeight, hold = holdTitle, alignment = align) {
                com.tmplayer.ui.online.TitleArt(
                    meta,
                    maxWidth = logoWidth,
                    maxHeight = logoHeight,
                    alignment = align,
                    settled = metaState.settled,
                    skeletonHeight = logoHeight * 0.62f,
                    name = title,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = title
                    },
                )
            }
        }
        val poster: @Composable () -> Unit = {
            val url = meta?.posterUrl
            if (url != null || holdPoster) {
                Box(
                    Modifier
                        .width(if (large) SERIES_POSTER_LARGE else if (tv) SERIES_POSTER_TV * com.tmplayer.ui.theme.LocalCoverSize.current.factor else if (wide) SERIES_POSTER_WIDE else SERIES_POSTER)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(Corner.Medium))
                        .background(Tone.surfaceHigh),
                ) {
                    when {
                        url != null -> MetaPicture(url, Modifier.fillMaxSize(), maxWidth = 342, contentDescription = s.metadataPoster)
                        !metaState.settled && !expired -> PosterPlaceholder()
                        else -> com.tmplayer.ui.components.SensitiveShield(art) {
                            MediaArt(art.miniThumbnail, art.thumbnailFileId, Modifier.fillMaxSize(), cover = cover, compactCover = true, showCoverTitle = false)
                        }
                    }
                }
            }
        }
        val facts: @Composable () -> Unit = {
            if (tvRow) {
                // One line of facts, the chat last so it is what gets cut, then who made it.
                val targetPoint = watch.pointOf(target)
                val left = resumeLeftSec(targetPoint, false, target.item.durationSec)
                val genres = extras?.genres.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2)
                val cert = com.tmplayer.online.CertificationText.readable(extras?.certification, s.detailRatingAdults, s.detailRatingEveryone)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.heightIn(min = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val facts = buildList {
                            meta?.year?.let { add(Fact(it.toString())) }
                            if (!unmatched) genres.forEach { add(Fact(it)) }
                            add(Fact(seriesSummary(series, guide)))
                            if (!unmatched) cert?.takeIf { it.isNotBlank() }?.let { add(Fact(it)) }
                            seriesProgressLine(progress)?.let { add(Fact(it, accent = true)) }
                            if (left > 0L) add(Fact(s.browseTimeLeft(s.formatter.duration(left)), accent = true))
                            chatTitle?.takeIf { it.isNotBlank() }?.let { add(Fact(it)) }
                        }
                        Box(Modifier.weight(1f, fill = false)) { FactLine(facts, maxLines = 1) }
                        HeroBadgeRow(
                            extras = if (unmatched) null else extras,
                            provider = meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb,
                            quality = heights.firstOrNull()?.let(::qualityLabel),
                            hold = false,
                            waiting = false,
                            centered = false,
                            modifier = Modifier.heightIn(max = tvBadgeHeight()),
                        )
                    }
                    val people = extras?.takeIf { !unmatched }?.let { com.tmplayer.ui.online.metaPeopleLine(it, s) }
                    if (people != null) {
                        Text(people, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else if (portraitCentered) {
                SeriesPortraitFacts(
                    series = series,
                    guide = guide,
                    progress = progress,
                    meta = meta,
                    extras = extras,
                    quality = heights.firstOrNull()?.let(::qualityLabel),
                    chatTitle = chatTitle,
                    unmatched = unmatched,
                    holdMetaLines = holdMetaLines,
                    waiting = !extrasState.settled && !expired,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FactLine(
                        listOfNotNull(
                            meta?.year?.takeIf { yearInFacts }?.let { Fact(it.toString()) },
                            Fact(seriesSummary(series, guide)),
                            seriesProgressLine(progress)?.let { Fact(it, accent = true) },
                            chatTitle?.takeIf { it.isNotBlank() }?.let { Fact(it) },
                        ),
                        style = if (large) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                    )
                    if (!unmatched) {
                        DetailMetaLines(
                            extrasState,
                            year = meta?.year?.takeIf { !yearInFacts },
                            hold = holdMetaLines,
                            yearPending = !yearInFacts && !metaState.settled && !expired,
                            seasons = false,
                        )
                    }
                    val targetPoint = watch.pointOf(target)
                    val restartTarget = onStartOver?.let { restart ->
                        { restart(copyOf(target, next?.item ?: watch.pick(target, progress))) }
                    }
                    if (hasResumePoint(targetPoint)) {
                        ResumeLine(
                            watched = targetPoint,
                            finished = false,
                            durationSec = target.item.durationSec,
                            onStartOver = restartTarget,
                        )
                    } else if (progress.watched > 0) {
                        ProgressLine(progress.watched.toFloat() / progress.total, Modifier.widthIn(max = 240.dp))
                    }
                }
            }
        }
        // Without one, and none on its way, no slot is laid out: it would leave a double gap.
        val hasOverview = !meta?.overview.isNullOrBlank() || (holdOverview && !unmatched)
        val overview: @Composable () -> Unit = {
            val text = meta?.overview?.takeIf { it.isNotBlank() }
            if (hasOverview) {
                Column(Modifier.then(if (large) Modifier.widthIn(max = LARGE_READING) else Modifier), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SynopsisSlot(
                        text,
                        waiting = !metaState.settled && !expired,
                        hold = holdOverview && !unmatched,
                        style = if (large || tvRow) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                        modifier = if (tvRow) Modifier.offset(x = (-6).dp).widthIn(max = TV_STORY_WIDTH) else Modifier,
                        lines = if (large) LARGE_OVERVIEW_LINES else if (tvRow) 2 else if (wide) 3 else null,
                    )
                    if (!portraitCentered && !tvRow) {
                        MetaPeopleLine(extras)
                    }
                }
            }
        }
        val actions: @Composable () -> Unit = {
            val trailer = extras?.trailer
            val trailerGhost = !unmatched && trailer == null && holdTrailer
            val targetPoint = watch.pointOf(target)
            val playCurrent = { onPlay(copyOf(target, next?.item ?: watch.pick(target, progress))) }
            val startOverCurrent = onStartOver?.let { restart ->
                { restart(copyOf(target, next?.item ?: watch.pick(target, progress))) }
            }
            // What the More sheet holds ([SeriesMoreOverlay]): the page's lists, chat, Only mine (only
            // where a season has gaps), the download choices, Keep next, the qualities and Fix match.
            val hasMore = showActions != null ||
                onFixMatch != null ||
                (onOnlyMine != null && SeriesGuideRows.hasGaps(full)) ||
                downloads ||
                bothDownloads ||
                (keepNext != null && series.episodes.any { it.item.canBeSaved }) ||
                heights.size >= 2
            val playLabel = seriesPlayLabel(target.code, targetPoint, anyWatched = progress.watched > 0, withTimeLeft = false)
            SeriesPortraitActions(
                playLabel = playLabel,
                onPlay = playCurrent,
                playModifier = Modifier.then(if (rowOnTv) Modifier else downToUpNext).onPlaced { playPlaced = true }.onFocusChanged { playFocused = it.hasFocus },
                playFocus = playFocus,
                targetPoint = targetPoint,
                targetDurationSec = target.item.durationSec,
                onStartOver = startOverCurrent,
                showActions = showActions,
                allWatched = progress.finished,
                marking = marking,
                trailer = trailer,
                holdTrailer = holdTrailer && !unmatched,
                extrasWaiting = !extrasState.settled && !expired,
                onOpenTrailer = { trailer?.let(trailers::open); Unit },
                downloads = downloads,
                buttons = buttons,
                onDownloadSeason = {
                    buttons.asked = true
                    onDownload?.invoke(watch.download(series, shown, SeasonDownload.Which.Season))
                    Unit
                },
                hasMore = hasMore,
                onMoreLead = { uiState.moreLead = it },
                moreOpen = uiState.moreOpen,
                onOpenMore = { uiState.moreOpen = true },
                unopenedTrailer = trailers.unopened?.takeIf { it == extras?.trailer },
                centered = portraitCentered,
                large = large,
                modifier = if (tvRow) Modifier else Modifier.padding(pad),
            )
        }

        // One episode's card, in the list or in a row of the grid below.
        val episodeCard: @Composable (SeriesEpisode, Modifier) -> Unit = { episode, cardModifier ->
            androidx.compose.runtime.key(episode.item.id) {
                    val resolved = playedCopy(episode)
                    val rowFocus = remember { FocusRequester() }
                    val chipFocus = remember { FocusRequester() }
                    val versionCount = if (versions == null) 1 else remember(episode.copies) { EpisodeVersions.count(episode.copies) }
                    // The version that plays carries the episode's other versions, so a mark as watched
                    // (by hand or at the end of playback) reaches the episode as a whole.
                    val chosen = if (versionCount > 1 && resolved.versions.size < 2) resolved.asVersion(episode.item.copy(versions = episode.copies)) else resolved
                    if (episodeReturn) {
                        DisposableEffect(episode.item.id) {
                            episodeFocus.attach(episode.item.id, rowFocus)
                            onDispose { episodeFocus.detach(episode.item.id, rowFocus) }
                        }
                    }
                    EpisodeRow(
                        episode = episode,
                        point = watch.pointOf(episode),
                        finished = watch.finishedEpisode(episode),
                        upNext = next != null && episode.sameAs(next),
                        // An 18+ episode that is still hidden is revealed by the first press (LG7).
                        onClick = {
                            if (selection?.active == true) selection.tap(chosen, episode.copies) else com.tmplayer.ui.components.SensitiveGate.openOrReveal(chosen) {
                                val open = onOpenEpisode
                                if (open != null) {
                                    open(chosen) { val _ = runCatching { rowFocus.requestFocus() } }
                                } else {
                                    if (episodeReturn) returnEpisode = episode.item.id
                                    onPlay(chosen)
                                }
                            }
                        },
                        // The hold: this episode's own marks (HX108) where the show offers them, else the platform's menu.
                        // While ticking there is no menu, as in a chat's grid.
                        onLongClick = if (selection?.active != true && (showActions?.onMark != null || onLongClick != null || selection != null)) {
                            {
                                if (showActions != null && (selection != null || hasEpisodeMarks(series, watch, episode, showActions, episodeDownload(episode, chosen)))) {
                                    episodeHold.value = EpisodeHold(episode, chosen)
                                } else {
                                    onLongClick?.invoke(chosen)
                                }
                            }
                        } else {
                            null
                        },
                        holdOk = true,
                        selected = selection?.takeIf { it.active }?.let { picking -> episode.copies.any(picking.ticked) || picking.ticked(chosen) },
                        chosen = chosen,
                        modifier = cardModifier,
                        lineModifier = (if (next != null && episode.sameAs(next)) Modifier.focusRequester(upNextFocus) else Modifier)
                            .focusRequester(rowFocus)
                            .then(if (episodeReturn) Modifier.onFocusChanged { episodeFocus.changed(episode.item.id, it.hasFocus) } else Modifier),
                        name = EpisodeNames.listName(episode.season, episode.episode, names),
                        guide = EpisodeNames.listed(episode.season, episode.episode, names),
                        showOverview = true,
                        large = large,
                        holdOverview = holdEpisodeWords,
                        versions = versionCount,
                        versionsFocus = chipFocus,
                        onVersions = if (versionCount > 1 && selection?.active != true) {
                            { choosingVersion = VersionsOpen(episode, chosen.asVersion(episode.item.copy(versions = episode.copies)), chipFocus) }
                        } else {
                            null
                        },
                    )
            }
        }
        // A line of the list: a video the chats hold, or an episode they lack (quiet, never plays).
        val rowCard: @Composable (EpisodeGuide.Row, Modifier) -> Unit = { row, cardModifier ->
            when (row) {
                is EpisodeGuide.Row.Have -> episodeCard(row.episode, cardModifier)
                // A missing episode answers a press with "Find in other chats"; an upcoming one is no
                // control (no click, no focus), so a remote's Up and Down pass over it.
                is EpisodeGuide.Row.Gap -> androidx.compose.runtime.key(row.key) {
                    val gapFocus = remember { FocusRequester() }
                    val missing = row.episode.state == EpisodeGuide.State.Missing
                    GapRow(
                        row.episode,
                        large = large,
                        modifier = cardModifier,
                        onClick = if (missing) ({ gapPrompt.show(row.episode) { val _ = runCatching { gapFocus.requestFocus() } } }) else null,
                        focusRequester = gapFocus,
                    )
                }
                is EpisodeGuide.Row.Pack -> androidx.compose.runtime.key(row.key) {
                    val packFocus = remember { FocusRequester() }
                    Box(cardModifier) {
                        TickedCard(selection?.takeIf { it.active }?.ticked?.invoke(row.pack.item), row = true) {
                            PackRow(
                                row.pack,
                                large = large,
                                onClick = {
                                    if (selection?.active == true) {
                                        selection.toggle(row.pack.item)
                                    } else {
                                        com.tmplayer.ui.components.SensitiveGate.openOrReveal(row.pack.item) {
                                            val open = onOpenEpisode
                                            if (open != null) open(row.pack.item) { val _ = runCatching { packFocus.requestFocus() } } else onPlay(row.pack.item)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = packFocus,
                            )
                        }
                    }
                }
            }
        }
        // A large window lays the episodes side by side where two (or three) cards fit at a
        // width that still reads well, rather than one narrow column with the rest of the
        // window bare (user, 2026-11-01). A phone and a television keep their single list.
        val columns = if (large) {
            val room = maxWidth - pad.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) - pad.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
            ((room + EPISODE_GAP) / (EPISODE_CARD_MIN + EPISODE_GAP)).toInt().coerceIn(1, EPISODE_COLUMNS_MAX)
        } else {
            1
        }
        SideEffect { episodeColumns.intValue = columns }
        val trailingProgress = com.tmplayer.ui.components.rememberDetailTrailingProgress()
        // The page's ground, and the band's way back, for the moment the caches are asked.
        if (firstPaint) HeroStaysWhole(list) { StepList(list) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).keepTopInSight(list, enabled = tv).dropStaleRepeats(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 6.dp),
            ) {
                item(key = "hero") {
                    Column(verticalArrangement = Arrangement.spacedBy(if (large) 24.dp else 16.dp)) {
                        Box(Modifier.fillMaxWidth().then(if (tvRow) Modifier else Modifier.heightIn(min = heroHeight)).clipToBounds()) {
                            Box(Modifier.matchParentSize()) {
                                PageBackdrop(
                                    source,
                                    fromStart = wide,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .fillMaxWidth(if (wide) BACKDROP_SHARE else 1f)
                                        .fillMaxHeight(),
                                    // Motion.Parallax of the list's speed while the hero is on screen; none with motion off.
                                    // The picture alone moves, so its fade stays on the frame.
                                    art = Modifier.graphicsLayer {
                                        translationY = if (list.firstVisibleItemIndex == 0) {
                                            detailParallaxY(list.firstVisibleItemScrollOffset, allowParallax.value)
                                        } else {
                                            0f
                                        }
                                    },
                                )
                            }
                            if (portraitCentered) {
                                Column(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(pad)
                                        .padding(top = maxOf(heroHeight * 0.4f, com.tmplayer.ui.components.FloatingChrome.TopClearance), bottom = 8.dp)
                                        .detailTrailing(trailingProgress),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    heading()
                                }
                            } else if (tvRow) {
                                Column(Modifier.fillMaxWidth().padding(pad).padding(top = TV_TITLE_TOP).detailTrailing(trailingProgress)) {
                                    Column(Modifier.fillMaxWidth(0.6f)) { heading() }
                                    Spacer(Modifier.height(9.dp))
                                    facts()
                                    if (hasOverview) {
                                        Spacer(Modifier.height(4.dp))
                                        overview()
                                    }
                                    Spacer(Modifier.height(if (hasOverview) 8.dp else 16.dp))
                                    actions()
                                }
                            } else {
                                Row(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth(if (large) TEXT_SHARE_LARGE else if (wide) TEXT_SHARE else 1f)
                                        .padding(pad)
                                        .padding(top = maxOf(heroHeight * 0.35f, com.tmplayer.ui.components.FloatingChrome.TopClearance), bottom = if (wide) 8.dp else 0.dp)
                                        .then(if (large) Modifier.widthIn(max = LARGE_HERO_TEXT) else Modifier)
                                        .detailTrailing(trailingProgress),
                                    horizontalArrangement = Arrangement.spacedBy(if (tv || large) 24.dp else 16.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    poster()
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (large) 14.dp else 10.dp)) {
                                        heading()
                                        if (wide) {
                                            facts()
                                            overview()
                                        }
                                    }
                                }
                            }
                            Box(Modifier.align(Alignment.TopEnd)) { trailing() }
                        }
                        if (!tvRow) Column(
                            Modifier.detailTrailing(trailingProgress),
                            verticalArrangement = Arrangement.spacedBy(if (large) 24.dp else 14.dp),
                        ) {
                            if (!wide) {
                                Column(Modifier.padding(pad), verticalArrangement = Arrangement.spacedBy(12.dp)) { facts() }
                            }
                            actions()
                            if (!wide && hasOverview) Box(Modifier.padding(pad)) { overview() }
                        }
                        if (!tvRow) Spacer(Modifier.height(4.dp))
                    }
                }
                item(key = "seasons") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(pad)
                            .detailTrailing(trailingProgress),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // The quality chips stand between the tabs and the cards where there are two.
                        val downFromTabs = rowOnTv && heights.size < 2
                        Box(if (downFromTabs) downToUpNext else Modifier) {
                            if (seasonPicker != null) {
                                seasonPicker(stops, shown.number, guide != null) { season = it }
                            } else {
                                SeasonStopTabs(
                                    stops = stops,
                                    selected = shown.number,
                                    onSelect = { season = it },
                                    guide = guide != null,
                                    onMore = if (reallyTv) null else ({ uiState.moreOpen = true }),
                                )
                            }
                        }
                        if (!complete) MoreEpisodesLine(wholeRead, onCheckAgain)
                        if (!reallyTv) {
                            SeriesFilterAndGuideBar(
                                uiState = uiState,
                                stops = stops,
                                selectedNumber = shown.number,
                                guide = guide != null,
                                heights = heights,
                                selectedHeight = height?.takeIf { it in heights },
                                onSelectHeight = { pickedHeight = it },
                            )
                        } else {
                            Box(if (rowOnTv && heights.size >= 2) downToUpNext else Modifier) {
                                QualityPicker(heights, selected = height?.takeIf { it in heights }, onSelect = { pickedHeight = it })
                            }
                        }
                        if (guide != null && shown.episodes.isEmpty()) {
                            val stop = stops.firstOrNull { it.number == shown.number }
                            SeasonGapNote(shown.number, series.title, stop?.state ?: EpisodeGuide.State.Missing, stop?.airDate, onFindElsewhere)
                        }
                        if (ranges.isNotEmpty()) EpisodeRanges(ranges = ranges, selected = rangeAt, onSelect = { rangeAt = it })
                        Spacer(Modifier.height(2.dp))
                    }
                }
                if (columns > 1) {
                    items(listed.chunked(columns), key = { it.first().key }) { row ->
                        Row(
                            Modifier.fillMaxWidth().padding(pad).padding(bottom = EPISODE_GAP - 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(EPISODE_GAP),
                        ) {
                            row.forEach { rowCard(it, Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    items(listed, key = { it.key }) { row ->
                        rowCard(row, Modifier.padding(pad).widthIn(max = if (large) EPISODES_MAX_LARGE else EPISODES_MAX))
                    }
                }
                if (meta != null && extras != null) {
                    if (extras.cast.isNotEmpty()) {
                        item(key = "meta-cast") { MetaCastRow(extras.cast, Modifier.padding(pad).padding(top = 16.dp)) }
                    }
                    if (extras.similar.isNotEmpty() && onOpenItem != null) {
                        item(key = "meta-more") { MoreLikeThisRow(meta, extras, onOpenItem, Modifier.padding(pad).padding(top = 16.dp)) }
                    }
                }
                if (meta != null || (portraitCentered && extras != null)) {
                    item(key = "meta-footer") {
                        Column(
                            Modifier.padding(pad).padding(top = 12.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (portraitCentered) MetaPeopleLine(extras)
                            meta?.let { MetaCredit(it) }
                        }
                    }
                }
            }
        }
        }
        if (firstPaint) {
            ScrollToTop(list)
            // A long season is one hold from its end; the bubble names the episode on screen.
            val episodeLabels = remember(listed) {
                listed.associate { row ->
                    row.key to when (row) {
                        is EpisodeGuide.Row.Have -> EpisodeLabel.of(s, row.episode.season, row.episode.episode, SeriesShelf.episodeOf(row.episode.item).lastEpisode, row.episode.partLetter)
                        is EpisodeGuide.Row.Gap -> s.seriesEpisodeShort(row.episode.season, row.episode.number)
                        is EpisodeGuide.Row.Pack -> packTitle(row.pack, s)
                    }
                }
            }
            // By touch the handle starts under the top bar, which would otherwise cover half of it.
            val desktop = com.tmplayer.ui.components.deviceForm() == com.tmplayer.data.DeviceForm.Desktop
            val under = barInsets.asPaddingValues().calculateTopPadding() + com.tmplayer.ui.components.FloatingChrome.Bar
            FastScroller(list, label = { key -> episodeLabels[key] }, top = if (desktop) 8.dp else under + 8.dp)
        }
        SeriesTopChrome(
            list = list,
            heroHeight = heroHeight,
            title = meta?.title?.takeIf { it.isNotBlank() } ?: series.title,
            tv = tv,
            firstPaint = firstPaint,
            onBack = onBack,
            insets = barInsets,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
    GapPromptHost(gapPrompt, series.title, onFindElsewhere)
    if (uiState.moreOpen) {
        SeriesMoreOverlay(
            title = meta?.title?.takeIf { it.isNotBlank() } ?: series.title,
            lead = uiState.moreLead,
            series = series,
            shown = shown,
            watch = watch,
            showActions = showActions,
            marking = marking,
            onlyMine = onlyMine,
            onOnlyMine = if (onOnlyMine != null && SeriesGuideRows.hasGaps(full)) onOnlyMine else null,
            onFixMatch = onFixMatch,
            downloads = downloads,
            bothDownloads = bothDownloads,
            buttons = buttons,
            onDownload = onDownload,
            keepNext = keepNext,
            heights = heights,
            selectedHeight = height?.takeIf { it in heights },
            onSelectHeight = { pickedHeight = it },
            onDismiss = { uiState.moreOpen = false },
        )
    }
    if (showActions != null && marking.value) {
        ShowMenu(series, watch, showActions, onDismiss = { marking.value = false }, season = shown, marksOnly = true)
    }
    val hold = episodeHold.value
    if (showActions != null && hold != null) {
        EpisodeMarksMenu(
            series, watch, hold.episode, showActions,
            onDismiss = { episodeHold.value = null },
            download = episodeDownload(hold.episode, hold.chosen),
            onSelect = selection?.let { picking -> { picking.toggle(hold.chosen) } },
            onMore = onLongClick?.let { more -> { more(hold.chosen) } },
        )
    }
}

/**
 * The show's own round buttons on its page (HX20), in a video page's order: Watched (its choices
 * in [ShowMenu], [marking] opening them), Watch later, then the chat.
 */
private fun showPageActions(
    actions: ShowActions,
    allWatched: Boolean,
    marking: androidx.compose.runtime.MutableState<Boolean>,
    s: com.tmplayer.i18n.Messages,
): List<PageAction> = buildList {
    if (actions.onMark != null) {
        add(
            PageAction(
                if (allWatched) s.gridMarkUnwatched else s.gridMarkWatched,
                TmIcons.Check,
                { marking.value = true },
                short = if (allWatched) s.detailRoundUnwatched else s.detailRoundWatched,
            ),
        )
    }
    actions.watchLater?.let { on ->
        add(
            if (on) {
                PageAction(s.detailWatchLaterRemove, TmIcons.Close, { actions.onWatchLater(false) }, short = s.detailRoundRemove, toggles = false)
            } else {
                PageAction(s.detailWatchLaterAdd, TmIcons.Clock, { actions.onWatchLater(true) }, short = s.detailRoundWatchLater, toggles = true)
            },
        )
    }
    actions.onAddToList?.let { pick -> add(PageAction(s.listsAddTo, TmIcons.List, pick, short = s.detailRoundList)) }
    actions.onOpenChat?.let { chat ->
        add(PageAction(s.detailOpenChat(actions.chatTitle), TmIcons.ArrowForward, chat, short = s.detailRoundChat))
    }
}

/*
 * SeriesPanel's parts below are kept out of it on purpose (HX1). The desktop's release build runs
 * ProGuard, which computes every method's stack map frames again. Its liveness analysis covers only
 * a method's first 64 local slots, and SeriesPanel has almost a hundred: the art's chat and message
 * ids (longs, as remember keys) sat in slots 68 to 71, the compiler then reused slot 69 for a
 * String, and ProGuard still wrote slot 68 as a long in the next frame. 1.28.1's SeriesKt failed the
 * JVM's verifier and the desktop app crashed on the first show it drew. Keep longs and doubles out
 * of SeriesPanel's own locals; the desktop's ClassLinkCheck (verifyReleaseClasses and the packaged
 * app's --self-test) fails on any class the verifier refuses.
 */

/** The show's cover drawn from [art], under its own [title], and the page's backdrop over it. */
@Composable
private fun rememberSeriesArt(art: MediaItem, title: String, meta: com.tmplayer.online.MetaInfo?): Pair<com.tmplayer.ui.components.Cover, BackdropSource> {
    val cover = remember(art.chatId, art.messageId, title) { CoverArt.of(art).copy(title = title, number = null) }
    val ownPoster = rememberOwnPosterUrl(art)
    val wideUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.primaryUrl(meta, ownPoster) }
    val posterUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.fallbackPosterUrl(meta, ownPoster) }
    val source = remember(art.id, cover, wideUrl, posterUrl) { BackdropSource(art.miniThumbnail, art.thumbnailFileId, cover, wideUrl, posterUrl, gated = art, largeFileId = art.largeCoverFileId) }
    return cover to source
}

/**
 * What the season's download buttons stand for now, from the download index and the queue, so a
 * season kept already says Downloaded and does nothing, and one coming down says so with its ring.
 * Derived rather than read in the page: the queue ticks every second for any download's progress,
 * and the page only has to compose again when what a button says changes.
 */
private class SeasonButtons(
    state: State<SeasonDownload.State>,
    unwatchedLeft: State<Boolean>,
    progress: State<Float?>,
    asked: MutableState<Boolean>,
) {
    val state by state

    /**
     * Nothing left in the season means nothing left in its unwatched part either. That button
     * stays where it is, dimmed, rather than going (which would drop a remote's focus off the
     * row); the season's button beside it is the one that says Downloaded or Downloading.
     */
    val unwatchedLeft by unwatchedLeft

    /** How far the season's downloads have come, for the ring while it is coming down. */
    val progress by progress

    /**
     * Pressed, and on its way to the queue: an empty ring at once, so the press shows before the
     * queue does. Let go after a few seconds, in case nothing was queued (no room).
     */
    var asked by asked
}

@Composable
private fun rememberSeasonButtons(
    downloads: Boolean,
    watch: SeriesWatch,
    series: Series,
    shown: SeriesSeason,
    downloadedIds: Set<String>,
): SeasonButtons {
    val queue = com.tmplayer.ui.components.rememberDownloadQueue()
    val seasonState = remember(downloads, watch, series, shown, downloadedIds, queue) {
        derivedStateOf {
            if (!downloads) SeasonDownload.State.Nothing else watch.downloadState(
                series, shown, SeasonDownload.Which.Season, { it.id in downloadedIds }, { queue.value.containsKey(it.fileId) },
            )
        }
    }
    val unwatchedLeft = remember(downloads, watch, series, shown, downloadedIds, queue) {
        derivedStateOf {
            seasonState.value == SeasonDownload.State.Fetch && watch.downloadState(
                series, shown, SeasonDownload.Which.Unwatched, { it.id in downloadedIds }, { queue.value.containsKey(it.fileId) },
            ) == SeasonDownload.State.Fetch
        }
    }
    val seasonProgress = remember(downloads, watch, series, shown, downloadedIds, queue) {
        derivedStateOf {
            if (seasonState.value != SeasonDownload.State.Coming) null else {
                val entries = shown.episodes.flatMap { it.copies }.mapNotNull { queue.value[it.fileId] }
                val total = entries.sumOf { it.totalBytes }
                if (total > 0) (entries.sumOf { it.downloadedBytes }.toFloat() / total).coerceIn(0f, 1f) else 0f
            }
        }
    }
    val asked = remember(series.key, shown.number) { mutableStateOf(false) }
    LaunchedEffect(asked.value) {
        if (!asked.value) return@LaunchedEffect
        kotlinx.coroutines.delay(ASKED_RING_MS)
        asked.value = false
    }
    return remember(seasonState, unwatchedLeft, seasonProgress, asked) { SeasonButtons(seasonState, unwatchedLeft, seasonProgress, asked) }
}

/**
 * Floating Back over the show's backdrop at rest, and [com.tmplayer.ui.components.CollapsingTopBar]
 * naming the show once the hero art has scrolled past; hidden on a television.
 */
@Composable
private fun SeriesTopChrome(
    list: LazyListState,
    heroHeight: Dp,
    title: String,
    tv: Boolean,
    firstPaint: Boolean,
    onBack: (() -> Unit)?,
    insets: WindowInsets,
    modifier: Modifier,
) {
    val reallyTv = tv || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || com.tmplayer.ui.theme.Motion.television
    com.tmplayer.ui.components.BindSlideUpAtTop {
        list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
    }
    if (reallyTv && onBack == null) return
    val s = LocalStrings.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topInsetPx = insets.getTop(density)
    val barPx = with(density) { com.tmplayer.ui.components.FloatingChrome.Bar.roundToPx() }
    val thresholdPx = (with(density) { heroHeight.roundToPx() } - topInsetPx - barPx).coerceAtLeast(1)
    val barVisible by remember(list, thresholdPx, reallyTv, firstPaint) {
        derivedStateOf {
            !reallyTv && firstPaint &&
                (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset >= thresholdPx)
        }
    }
    Box(modifier.fillMaxWidth()) {
        if (!reallyTv) {
            com.tmplayer.ui.components.CollapsingTopBar(
                title = title,
                visible = barVisible,
                insets = insets,
                startClearance = if (onBack != null) {
                    com.tmplayer.ui.components.CollapsingTopBarDefaults.StartClearance
                } else {
                    com.tmplayer.ui.components.FloatingChrome.Inset
                },
                endClearance = com.tmplayer.ui.components.FloatingChrome.Inset + com.tmplayer.ui.components.LocalWindowControlsInset.current,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        onBack?.let { back ->
            PageDiscButton(
                TmIcons.ArrowBack,
                s.seriesBack,
                back,
                Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(insets)
                    .padding(start = com.tmplayer.ui.components.FloatingChrome.Inset, top = 10.dp),
                prominent = true,
            )
        }
    }
}

/**
 * A long season's episodes in ranges of [EPISODE_RANGE], "1-100", "101-200", drawn like the
 * season tabs. Numbered by the episodes in each range, so a season with gaps says what it holds.
 */
@Composable
private fun EpisodeRanges(
    ranges: List<List<EpisodeGuide.Row>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = !isTouch()
    val room = rememberGlideRoom()
    EdgeStep(start = 24.dp + room, end = 24.dp + room, enabled = tv) { Row(
        modifier.fillMaxWidth().glideJumps(horizontal = true).overhang(room).horizontalScroll(rememberScrollState()).padding(horizontal = room),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ranges.forEachIndexed { index, range ->
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusVisibleAsState()
            val chosen = index == selected
            val shape = RoundedCornerShape(Corner.Small)
            Text(
                "${range.first().number}-${range.last().number}",
                style = if (tv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    focused -> Tone.onFocusFill
                    chosen -> Tone.accent
                    else -> Tone.text
                },
                maxLines = 1,
                modifier = Modifier
                    .semantics {
                        role = Role.Tab
                        this.selected = chosen
                    }
                    .pressScale(interactions, Micro.PillPressScale)
                    .clickable(interactionSource = interactions, indication = null) { onSelect(index) }
                    .then(if (tv) Modifier else Modifier.minimumInteractiveComponentSize())
                    .clip(shape)
                    .background(
                        when {
                            focused -> Tone.focusFill
                            chosen -> Tone.accent.copy(alpha = 0.18f)
                            else -> Tone.surfaceHigh
                        },
                    )
                    .border(if (chosen && !focused) 1.5.dp else 0.dp, if (chosen && !focused) Tone.accent else Color.Transparent, shape)
                    .focusRing(focused, shape)
                    .padding(horizontal = if (tv) 18.dp else 14.dp, vertical = if (tv) 10.dp else 8.dp),
            )
        }
    } }
}

/** Episodes per range once a season is longer than this; see [EpisodeRanges]. */
private const val EPISODE_RANGE = 100

/** A season tab the chats hold none of, drawn quieter than the ones they do. */
private const val QUIET_SEASON = 0.62f

/**
 * A thin rounded bar of how much of a show or a course is watched, for the top of its list: the
 * tile's bar, drawn at rest on the page rather than over a picture.
 */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(Tone.muted.copy(alpha = 0.25f)),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Tone.accent))
    }
}

@Composable
fun PlayButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val tv = !isTouch()
    Row(
        modifier
            // A floor, not a fixed height: at a large font the label's own line is taller than 40 dp.
            .heightIn(min = 48.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(Tone.accent)
            .border(if (focused) 2.dp else 0.dp, if (focused) Tone.text else Color.Transparent, CircleShape)
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = Tone.onAccent
        Icon(TmIcons.Play, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 2)
    }
}

private fun PaddingValues.horizontalOnly(): PaddingValues =
    PaddingValues(
        start = calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
        end = calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
    )

private val SERIES_POSTER: Dp = 96.dp
private val SERIES_POSTER_WIDE: Dp = 120.dp
private val SERIES_POSTER_TV: Dp = 140.dp
private val SERIES_POSTER_LARGE: Dp = 176.dp

/** From this width a desktop show page is drawn large (see SeriesPanel). */
private val LARGE_PAGE: Dp = 1000.dp

/**
 * The words' share of a large page's width, from the start; the backdrop shows past them. Wide
 * enough that the overview beside the poster is not cut to a narrow column on a small window
 * (user, 2026-11-01: "cramped"), with [LARGE_HERO_TEXT] as its stop on a wide one.
 */
private const val TEXT_SHARE_LARGE = 0.72f

/** A large page's poster and words over the backdrop stop growing here. */
private val LARGE_HERO_TEXT: Dp = 900.dp

/** A large page's overview: four lines before "More". */
private const val LARGE_OVERVIEW_LINES = 4

/** A large page's episode cards are never narrower than this when laid side by side. */
private val EPISODE_CARD_MIN: Dp = 600.dp

/** At most this many episode cards side by side. */
private const val EPISODE_COLUMNS_MAX = 3

/** Between episode cards side by side. */
private val EPISODE_GAP: Dp = 16.dp

/** A large show page's overview: about 65 characters a line. */
private val LARGE_READING: Dp = 680.dp

/** A large show page's episode cards stop growing here. */
private val EPISODES_MAX_LARGE: Dp = 1120.dp

/** As wide as this, a show's page puts its backdrop at the end and its words over the start. */
private val WIDE_PAGE: Dp = 720.dp

/** How much of a wide page's width the title, facts and overview take, from the start. */
private const val TEXT_SHARE = 0.6f

/** The episode cards stop growing here, so a wide window does not stretch a line of text across it. */
private val EPISODES_MAX: Dp = 960.dp

/** The season picker's place in a show page's list, after the hero. */
private const val SEASONS_ITEM = 1

/** The first episode card's place in that list, after the hero and the season picker. */
private const val FIRST_EPISODE_ITEM = 2

/** A season longer than this opens on its up-next episode on a phone or a desktop. */
private const val LONG_SEASON = 12

/** The episode picture's test tag, for the tests that measure it. */
const val EPISODE_ART_TAG = "episode-art"

/** A phone's flat episode row picture: compact 16:9 thumbnail (~116-124 dp). */
private const val EPISODE_ART_SHARE = 0.30f
private val EPISODE_ART_TOUCH_MIN: Dp = 116.dp
private val EPISODE_ART_TOUCH_MAX: Dp = 124.dp

/** A television's episode picture: 16:9 and big enough to read from the sofa (was 176 dp, 2026-11-25). */
private val EPISODE_ART_TV: Dp = 264.dp

/** A large window's episode card: 256 dp is within a `w300` still at 1x, a little soft at 2x (see EpisodeStill). */
private val EPISODE_ART_LARGE: Dp = 256.dp

/**
 * The width of an episode row's 16:9 picture: 116 to 124 dp on touch, a fixed size on a television
 * and in a large window. The held episode's row, the gap's and the player's list all use it, so a
 * season's rows keep one left edge for their words.
 */
@Composable
internal fun episodeArtWidth(large: Boolean, tv: Boolean): Dp {
    if (large) return EPISODE_ART_LARGE
    if (tv) return EPISODE_ART_TV
    val window = with(androidx.compose.ui.platform.LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return (window * EPISODE_ART_SHARE).coerceIn(EPISODE_ART_TOUCH_MIN, EPISODE_ART_TOUCH_MAX)
}

private class SeriesUiState {
    /** What More leads with on an upright page. Not state: it is only read as the sheet opens. */
    var moreLead: List<DetailRow> = emptyList()

    var moreOpen by mutableStateOf(false)
    var filterUnwatched by mutableStateOf(false)
    var filterDownloaded by mutableStateOf(false)
}

private fun hasResumePoint(point: WatchPoint?): Boolean =
    point != null && point.positionMs > 0L

private fun filterSeriesEpisodeRows(
    rows: List<EpisodeGuide.Row>,
    unwatchedOnly: Boolean,
    downloadedOnly: Boolean,
    downloadedIds: Set<String>,
    watch: SeriesWatch,
): List<EpisodeGuide.Row> {
    if (!unwatchedOnly && !downloadedOnly) return rows
    return rows.filter { row ->
        when (row) {
            is EpisodeGuide.Row.Have -> {
                val unwatchedOk = !unwatchedOnly || !watch.finishedEpisode(row.episode)
                val downloadedOk = !downloadedOnly || row.episode.copies.any {
                    it.id in downloadedIds || it.locality == MediaItem.Locality.Downloaded
                }
                unwatchedOk && downloadedOk
            }
            is EpisodeGuide.Row.Pack -> {
                val unwatchedOk = !unwatchedOnly || !watch.finished(row.pack.item)
                val downloadedOk = !downloadedOnly || row.pack.item.id in downloadedIds || row.pack.item.locality == MediaItem.Locality.Downloaded
                unwatchedOk && downloadedOk
            }
            is EpisodeGuide.Row.Gap -> false
        }
    }
}

@Composable
private fun SeriesPortraitFacts(
    series: Series,
    guide: List<EpisodeGuide.Season>?,
    progress: SeriesProgress,
    meta: com.tmplayer.online.MetaInfo?,
    extras: com.tmplayer.online.MetaExtras?,
    quality: String?,
    chatTitle: String?,
    unmatched: Boolean,
    holdMetaLines: Boolean,
    waiting: Boolean,
) {
    val s = LocalStrings.current
    val summary = seriesSummary(series, guide)
    val progressText = seriesProgressLine(progress)
    val facts = remember(meta?.year, extras, summary, progressText, chatTitle, unmatched, s) {
        if (unmatched) {
            listOfNotNull(
                chatTitle?.takeIf { it.isNotBlank() }?.let { Fact(it) },
                Fact(summary),
                progressText?.let { Fact(it, accent = true) },
            )
        } else {
            val genres = extras?.genres.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2)
            val cert = com.tmplayer.online.CertificationText.readable(
                extras?.certification,
                s.detailRatingAdults,
                s.detailRatingEveryone,
            )
            buildList {
                meta?.year?.let { add(Fact(it.toString())) }
                genres.forEach { add(Fact(it)) }
                add(Fact(summary))
                cert?.takeIf { it.isNotBlank() }?.let { add(Fact(it)) }
                progressText?.let { add(Fact(it, accent = true)) }
            }
        }
    }
    val lineMinHeight = lineHeightOf(MaterialTheme.typography.labelLarge)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HeroBadgeRow(
            extras = if (unmatched) null else extras,
            provider = meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb,
            quality = quality,
            hold = holdMetaLines && !unmatched,
            waiting = waiting,
            centered = true,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = lineMinHeight)
                .then(if (holdMetaLines && !unmatched) Modifier.neverShrink(centered = true) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            FactLine(facts, centered = true, maxLines = 1)
        }
    }
}

@Composable
private fun SeriesPortraitActions(
    playLabel: String,
    onPlay: () -> Unit,
    playModifier: Modifier,
    playFocus: FocusRequester,
    targetPoint: WatchPoint?,
    targetDurationSec: Int,
    onStartOver: (() -> Unit)?,
    showActions: ShowActions?,
    allWatched: Boolean,
    marking: MutableState<Boolean>,
    trailer: com.tmplayer.online.MetaTrailer?,
    holdTrailer: Boolean,
    extrasWaiting: Boolean,
    onOpenTrailer: () -> Unit,
    downloads: Boolean,
    buttons: SeasonButtons,
    onDownloadSeason: () -> Unit,
    hasMore: Boolean,
    onMoreLead: (List<DetailRow>) -> Unit,
    moreOpen: Boolean,
    onOpenMore: () -> Unit,
    unopenedTrailer: com.tmplayer.online.MetaTrailer?,
    centered: Boolean,
    large: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val moreFocus = remember { FocusRequester() }
    MoreFocusReturn(moreOpen, moreFocus)
    val side = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val trailerRow = trailer?.let {
        DetailRow(com.tmplayer.data.DetailAction.Play, s.metadataTrailer, TrailerIcon, onSelect = onOpenTrailer)
    }
    // A trailer the extras turned out not to have leaves no gap.
    val trailerShown = trailerRow ?: DetailRow(com.tmplayer.data.DetailAction.Play, s.metadataTrailer, TrailerIcon, onSelect = {}, placeholder = true)
        .takeIf { holdTrailer && extrasWaiting }
    val tvRow = tvRowHere()
    val spread = !tvRow && centered && uprightRowHere()
    val seasonLabel = when (buttons.state) {
        SeasonDownload.State.Fetch, SeasonDownload.State.Nothing -> s.seriesDownloadSeason
        SeasonDownload.State.Coming -> s.downloadsDownloading
        SeasonDownload.State.Done -> s.downloadsDownloaded
    }
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = side,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val dlProgress = when (buttons.state) {
            SeasonDownload.State.Fetch -> if (buttons.asked) 0f else null
            SeasonDownload.State.Coming -> buttons.progress
            else -> null
        }
        val download = if (downloads) {
            DetailRow(
                com.tmplayer.data.DetailAction.Download,
                seasonLabel,
                TmIcons.Download,
                onSelect = onDownloadSeason,
                progress = dlProgress,
                enabled = buttons.state == SeasonDownload.State.Fetch,
                stateIcon = TmIcons.Download.takeIf { buttons.state == SeasonDownload.State.Done },
            )
        } else {
            null
        }
        val watchLater = showActions?.watchLater?.let { on ->
            DetailRow(
                if (on) com.tmplayer.data.DetailAction.RemoveWatchLater else com.tmplayer.data.DetailAction.AddWatchLater,
                if (on) s.detailWatchLaterRemove else s.detailWatchLaterAdd,
                TmIcons.Clock,
                onSelect = { showActions.onWatchLater(!on) },
                stateIcon = TmIcons.Clock.takeIf { on },
            )
        }
        val watched = if (showActions?.onMark != null) {
            DetailRow(
                if (allWatched) com.tmplayer.data.DetailAction.MarkUnwatched else com.tmplayer.data.DetailAction.MarkWatched,
                if (allWatched) s.gridMarkUnwatched else s.gridMarkWatched,
                TmIcons.Check,
                onSelect = { marking.value = true },
                stateIcon = TmIcons.Check.takeIf { allWatched },
            )
        } else {
            null
        }
        if (tvRow) {
            // Start over first, where an episode is begun.
            val startOver = onStartOver?.takeIf { hasResumePoint(targetPoint) }?.let {
                DetailRow(com.tmplayer.data.DetailAction.StartOver, s.detailStartOver, TmIcons.Refresh, onSelect = it)
            }
            TvActionRow(
                playLabel = playLabel,
                download = download,
                trailer = trailerShown,
                watchLater = watchLater,
                watched = watched,
                moreAlways = hasMore || startOver != null,
                playFocus = playFocus,
                moreFocus = moreFocus,
                onDropped = { onMoreLead(listOfNotNull(startOver) + it) },
                onMore = onOpenMore,
                modifier = Modifier.toastFloor(),
            ) {
                HeroPill(
                    label = playLabel,
                    icon = TmIcons.Play,
                    onClick = onPlay,
                    inRow = true,
                    modifier = playModifier,
                    focusRequester = playFocus,
                )
            }
        } else {
            OneActionRow(
                playLabel = playLabel,
                playShort = if (hasResumePoint(targetPoint)) s.commonResume else s.commonPlay,
                download = download,
                trailer = trailerShown,
                watchLater = watchLater,
                watched = watched,
                moreAlways = hasMore,
                moreFocus = moreFocus,
                onDropped = onMoreLead,
                onMore = onOpenMore,
                spread = spread,
                align = side,
                height = if (large) HERO_LARGE_HEIGHT else HERO_COMPACT_HEIGHT,
                modifier = if (com.tmplayer.ui.components.isTouch()) Modifier else Modifier.playRowEdge().toastFloor(),
            ) { rowModifier, label ->
                HeroPill(
                    label = label,
                    icon = TmIcons.Play,
                    onClick = onPlay,
                    compact = !large,
                    large = large,
                    modifier = rowModifier
                        .then(playModifier)
                        .then(if (label.isEmpty()) Modifier.semantics { contentDescription = playLabel } else Modifier),
                    focusRequester = playFocus,
                )
            }
        }
        // A television says the time left on its facts line and keeps Start over in More.
        if (hasResumePoint(targetPoint) && !tvRow) {
            ResumeLine(
                watched = targetPoint,
                finished = false,
                durationSec = targetDurationSec,
                onStartOver = onStartOver,
                centered = centered,
            )
        }
        unopenedTrailer?.let { TrailerQr(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesFilterAndGuideBar(
    uiState: SeriesUiState,
    stops: List<EpisodeGuide.Season>,
    selectedNumber: Int,
    guide: Boolean,
    heights: List<Int>,
    selectedHeight: Int?,
    onSelectHeight: (Int) -> Unit,
) {
    val s = LocalStrings.current
    val selectedStop = remember(stops, selectedNumber) { stops.firstOrNull { it.number == selectedNumber } }
    val guideCount = remember(selectedStop, guide, s) {
        if (!guide || selectedStop == null) {
            null
        } else {
            when (selectedStop.state) {
                EpisodeGuide.State.Missing -> null
                EpisodeGuide.State.Upcoming -> selectedStop.airDate?.let { s.detailAirsOn(day(it, s)) } ?: s.detailUpcoming
                EpisodeGuide.State.InChat -> selectedStop.total?.let { s.seriesEpisodesCount(it) }
            }
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        VersionSelectChip(
            label = s.gridFilterUnwatched,
            chosen = uiState.filterUnwatched,
            onClick = { uiState.filterUnwatched = !uiState.filterUnwatched },
            tag = SERIES_FILTER_UNWATCHED_TAG,
        )
        VersionSelectChip(
            label = s.gridBadgeDownloaded,
            chosen = uiState.filterDownloaded,
            onClick = { uiState.filterDownloaded = !uiState.filterDownloaded },
            tag = SERIES_FILTER_DOWNLOADED_TAG,
        )
        if (heights.size >= 2) {
            heights.forEach { h ->
                val label = qualityLabel(h)
                VersionSelectChip(
                    label = label,
                    chosen = h == selectedHeight,
                    description = s.seriesQualityPick(label),
                    onClick = { onSelectHeight(h) },
                )
            }
        }
        if (guideCount != null) {
            Text(
                guideCount,
                style = MaterialTheme.typography.labelMedium,
                color = Tone.muted,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun SeriesMoreOverlay(
    title: String,
    /** The lines the upright page's row had no room for. */
    lead: List<DetailRow>,
    series: Series,
    shown: SeriesSeason,
    watch: SeriesWatch,
    showActions: ShowActions?,
    marking: MutableState<Boolean>,
    onlyMine: Boolean,
    onOnlyMine: ((Boolean) -> Unit)?,
    onFixMatch: (() -> Unit)?,
    downloads: Boolean,
    bothDownloads: Boolean,
    buttons: SeasonButtons,
    onDownload: ((SeasonDownloadRequest) -> Unit)?,
    keepNext: KeepNextSwitch?,
    heights: List<Int>,
    selectedHeight: Int?,
    onSelectHeight: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val rows = buildList {
        showActions?.onAddToList?.let { pick ->
            add(DetailRow(com.tmplayer.data.DetailAction.AddToList, s.listsAddTo, TmIcons.List, s.listsAddToDetail, onSelect = pick))
        }
        showActions?.onOpenChat?.let { openChat ->
            add(DetailRow(com.tmplayer.data.DetailAction.OpenChat, s.detailOpenChat(showActions.chatTitle), TmIcons.ArrowForward, s.detailOpenChatDetail, onSelect = openChat))
        }
        if (onOnlyMine != null) {
            add(
                DetailRow(
                    action = com.tmplayer.data.DetailAction.Play,
                    label = if (onlyMine) s.seriesShowAll else s.seriesOnlyMine,
                    icon = TmIcons.FilterHorizontal,
                    onSelect = { onOnlyMine(!onlyMine) },
                    stateIcon = TmIcons.FilterHorizontal.takeIf { onlyMine },
                ),
            )
        }
        if (downloads) {
            val dlLabel = when (buttons.state) {
                SeasonDownload.State.Fetch, SeasonDownload.State.Nothing -> s.seriesDownloadSeason
                SeasonDownload.State.Coming -> s.downloadsDownloading
                SeasonDownload.State.Done -> s.downloadsDownloaded
            }
            add(
                DetailRow(
                    action = com.tmplayer.data.DetailAction.Download,
                    label = dlLabel,
                    icon = TmIcons.Download,
                    enabled = buttons.state == SeasonDownload.State.Fetch,
                    onSelect = {
                        buttons.asked = true
                        onDownload?.invoke(watch.download(series, shown, SeasonDownload.Which.Season))
                    },
                    stateIcon = TmIcons.Download.takeIf { buttons.state == SeasonDownload.State.Done },
                ),
            )
        }
        if (bothDownloads) {
            add(
                DetailRow(
                    action = com.tmplayer.data.DetailAction.Download,
                    label = s.seriesDownloadUnwatched,
                    icon = TmIcons.Download,
                    enabled = buttons.unwatchedLeft,
                    onSelect = {
                        buttons.asked = true
                        onDownload?.invoke(watch.download(series, shown, SeasonDownload.Which.Unwatched))
                    },
                ),
            )
        }
        if (keepNext != null && series.episodes.any { it.item.canBeSaved }) {
            val left = keepNextHasNext(series, watch.finished)
            add(
                DetailRow(
                    action = com.tmplayer.data.DetailAction.Download,
                    label = s.downloadsKeepNext(count = com.tmplayer.data.KeepNextPlanner.DEFAULT_COUNT),
                    icon = TmIcons.Download,
                    enabled = keepNext.on || left,
                    onSelect = { keepNext.onChange(!keepNext.on) },
                    stateIcon = TmIcons.Download.takeIf { keepNext.on },
                ),
            )
        }
        onFixMatch?.let { fix ->
            add(DetailRow(com.tmplayer.data.DetailAction.FixVideo, s.fixTitle, TmIcons.Edit, s.fixDetail, onSelect = fix))
        }
        if (heights.size >= 2) {
            heights.forEach { h ->
                val qLabel = qualityLabel(h)
                add(
                    DetailRow(
                        action = com.tmplayer.data.DetailAction.Play,
                        label = s.seriesQualityPick(qLabel),
                        icon = TmIcons.Audio,
                        onSelect = { onSelectHeight(h) },
                        stateIcon = TmIcons.Audio.takeIf { h == selectedHeight },
                    ),
                )
            }
        }
    }
    DetailMoreSheet(
        title = title,
        rows = lead + rows,
        onDismiss = onDismiss,
    )
}

/**
 * OK plays, holding OK is [onHold]: the remote's long press, written out of key events because
 * a D-pad hold does not reach `combinedClickable` on a television. A hold is a repeat of the key
 * while it is still down, which the system sends first at its own long-press interval (the signal
 * the app's `holdable` reads too); the press then counts on the way up, so a hold is never also a
 * play. A release with no press seen here (the OK that opened the window) does nothing.
 */
private fun Modifier.okHold(
    interactions: MutableInteractionSource,
    onClick: () -> Unit,
    onHold: () -> Unit,
): Modifier {
    // Not state: nothing draws from it. [0] 1 while a press is live; [1] 1 once this press has
    // been taken as a hold.
    val press = longArrayOf(0L, 0L)
    return this
        .semantics {
            role = Role.Button
            onClick { onClick(); true }
            onLongClick { onHold(); true }
        }
        .onPreviewKeyEvent { event ->
            if (event.key !in OK_KEYS) return@onPreviewKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (press[0] == 0L) {
                        press[0] = 1L
                        press[1] = 0L
                    } else if (press[1] == 0L) {
                        press[1] = 1L
                        onHold()
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    val pressed = press[0] != 0L
                    val held = press[1] != 0L
                    press[0] = 0L
                    press[1] = 0L
                    if (pressed && !held) onClick()
                    true
                }
                else -> false
            }
        }
        .focusable(interactionSource = interactions)
}

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * The show page's episode cards by id, and which one the remote is on, for putting it back on
 * the episode played last. Plain fields read only from an effect: the remote moving between
 * episodes is no reason to compose the page again.
 */
private class EpisodeFocus {
    private val requesters = HashMap<String, FocusRequester>()

    /** The episode the remote is on, or null when it is elsewhere on the page. */
    var focused: String? = null
        private set

    fun attach(id: String, requester: FocusRequester) {
        requesters[id] = requester
    }

    fun detach(id: String, requester: FocusRequester) {
        if (requesters[id] === requester) requesters.remove(id)
        if (focused == id) focused = null
    }

    fun changed(id: String, has: Boolean) {
        if (has) focused = id else if (focused == id) focused = null
    }

    /** Asks for the episode's focus; false when its card is not composed. */
    fun request(id: String): Boolean {
        val requester = requesters[id] ?: return false
        return runCatching { requester.requestFocus() }.isSuccess
    }
}

/** How many frames after the page has the focus back the episode played last is held. */
private const val EPISODE_RETURN_FRAMES = 12

/** Frames in a row the remote has to stay on that episode for it to count as back. */
private const val EPISODE_RETURN_SETTLED_FRAMES = 3

/** How long to keep asking for Play's focus after it is placed, before giving up on it. */
private const val FOCUS_WAIT_NS = 3_000_000_000L

/**
 * Where the page's list scrolls to bring a focused control into view, so the hero is never cut
 * at its top on a television, whose own rule stands every focused item a third of the way down
 * the screen: focused on opening, Play went up that far and took the show's name off the top.
 *
 * While the list is still on the hero, a control that fits with the list at its top takes the list
 * back to the top, and one already on screen moves nothing. Past the hero, and for the rows inside
 * the list (season tabs, cast), the platform's own rule stands.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroStaysWhole(list: LazyListState, content: @Composable () -> Unit) {
    val platform = LocalBringIntoViewSpec.current
    val spec = remember(list, platform) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val viewport = list.layoutInfo.viewportSize.height.toFloat()
                // A row inside the list asks with its own width: not this list's question.
                if (viewport <= 0f || containerSize != viewport || list.firstVisibleItemIndex != 0) {
                    return platform.calculateScrollDistance(offset, size, containerSize)
                }
                val toTop = -list.firstVisibleItemScrollOffset.toFloat()
                val atTop = offset - toTop
                if (atTop >= 0f && atTop + size <= containerSize) return toTop
                if (offset >= 0f && offset + size <= containerSize) return 0f
                return platform.calculateScrollDistance(offset, size, containerSize)
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** A round button beside a show's Play: the trailer, or a season's download in its present state. */
private data class PageAction(
    val label: String,
    val icon: ImageVector,
    val run: () -> Unit,
    val enabled: Boolean = true,
    val progress: Float? = null,
    /** The word under a round button, where [roundLabel] cannot tell it from [label]. */
    val short: String? = null,
    /** A switch: see [RoundAction]'s toggles. */
    val toggles: Boolean? = null,
    /** A switch that is on: drawn held in ([RoundAction]'s on). */
    val on: Boolean = false,
)

/** How long a pressed season download shows its empty ring while the queue has not shown it. */
private const val ASKED_RING_MS = 5_000L


/**
 * How full an episode card's bar is: a watched episode is a full bar, whatever place another copy
 * still holds (E85 with two copies showed a part-filled bar next to Visto). A [WatchPoint] carries
 * no time, so a rewatch in progress cannot be told from a stale place here: the mark wins.
 */
fun episodeBarFraction(point: com.tmplayer.data.WatchPoint?, finished: Boolean): Float = when {
    finished -> 1f
    point != null && point.fraction > 0f -> point.fraction
    else -> 0f
}
