package com.tmplayer.desktop.ui

import com.tmplayer.ui.components.CardNameRoom
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.tmplayer.platform.Background
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.data.EpisodeGuide
import com.tmplayer.ui.browse.seasonName
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesSeason
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.browse.SeriesArt
import com.tmplayer.ui.browse.SeriesPanel
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.ShowMenu
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import com.tmplayer.ui.browse.rememberShowActions
import com.tmplayer.ui.browse.seriesProgressLine
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch

/**
 * The Watched list and saved positions, read the way [MediaTile] reads them, for the series view,
 * with when each was last watched for the "New" badge on a show's poster.
 */
@Composable
internal fun rememberSeriesWatch(state: ShellState): SeriesWatch {
    val progress by state.settings.watchProgress.collectAsState(initial = emptyMap())
    val watched by state.watched.watched.collectAsState(initial = emptyMap())
    val resume by state.settings.continueWatching.collectAsState(initial = emptyList())
    val times = remember(resume, watched) { com.tmplayer.data.NewEpisodes.touchTimes(resume, watched.values) }
    return remember(progress, watched, times) {
        SeriesWatch(
            point = { progress[SettingsStore.progressKey(it.chatId, it.messageId)] },
            finished = { SettingsStore.progressKey(it.chatId, it.messageId) in watched },
            touchedAt = { times[SettingsStore.progressKey(it.chatId, it.messageId)] },
            seen = progress.keys + watched.keys,
        )
    }
}

/**
 * A show in a chat's grid, laid out like a video's poster: the art with its stack, the name and
 * "2 seasons · 18 eps". Hover or keyboard focus lifts it as it does a poster; a click or Enter opens
 * the show.
 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun SeriesPoster(
    series: Series,
    watch: SeriesWatch,
    onOpen: () -> Unit,
    nav: KeyboardNav? = null,
    index: Int = 0,
    /** A 2:3 poster card, as in a chat's grid of films and shows. */
    poster: Boolean = false,
    /**
     * For the show's menu ([ShowMenu]) on a right click or the context menu key, as a video's
     * poster has its own (HX20); null leaves the menu out.
     */
    state: ShellState? = null,
    /** In a grid outside the show's chat (Home): the menu offers Go to it. */
    outsideChat: Boolean = true,
    /** The Details layout: the show as a row with its seasons, story and a Play button for the next episode. */
    rows: Boolean = false,
    /** False in a chat's grid not yet read to its start: see [com.tmplayer.ui.browse.seriesCardCounts]. */
    allRead: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var hasFocus by remember { mutableStateOf(false) }
    // The lift and the ring are the keyboard's; a click leaves none behind.
    val focused = hasFocus && com.tmplayer.ui.theme.FocusVisibility.visible
    val scale by animateFloatAsState(if (hovered || focused) 1.05f else 1f)
    val requester = remember { FocusRequester() }
    val progress = watch.progress(series)
    var menu by remember(series.key) { mutableStateOf(false) }
    val behaviour = Modifier
            .hoverable(interaction)
            .then(if (nav != null) Modifier.navCell(nav, index, requester) else Modifier.focusRequester(requester))
            .onFocusChanged { hasFocus = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar -> {
                        onOpen()
                        true
                    }
                    state != null && event.key == Key.Menu -> {
                        menu = true
                        true
                    }
                    else -> false
                }
            }
            .then(
                if (state != null) {
                    Modifier.onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { event ->
                        val macContext = com.tmplayer.desktop.os.OsInfo.isMac && event.keyboardModifiers.isCtrlPressed && event.buttons.isPrimaryPressed
                        if (event.buttons.isSecondaryPressed || macContext) menu = true
                    }
                } else {
                    Modifier
                },
            )
            .pressScale(interaction, Micro.PillPressScale)
            .clickable(interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen)
    if (menu && state != null) {
        val whole = com.tmplayer.ui.browse.rememberWholeSeries(series)
        val toast = rememberToast()
        val actions = rememberShowActions(
            whole, watch, state.settings, state.watched,
            chatTitle = state.chatTitleOf(series.cover.chatId),
            onMessage = toast,
            onOpenChat = if (outsideChat) state.chatOf(series.cover.chatId)?.let { chat -> { state.openChatFromAway(chat) } } else null,
            undoToast = com.tmplayer.ui.components.rememberActionToast(),
        )
        ShowMenu(whole, watch, actions, onDismiss = { menu = false; val _ = runCatching { requester.requestFocus() } }, onOpen = onOpen)
    }
    if (rows) {
        val summary = com.tmplayer.ui.browse.rememberSeriesCardCounts(series, allRead).line
        val facts = com.tmplayer.ui.browse.rememberShowRowFacts(series.cover, series.title, summary, progress.watched, progress.total, progress.finished)
        val next = progress.next
        val playNext: (() -> Unit)? = if (state != null && next != null) ({ state.openPlayer(watch.pick(next, progress), startFromBeginning = false) }) else null
        val playPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        com.tmplayer.ui.browse.DetailListRow(
            facts = facts,
            art = { artModifier ->
                Box(artModifier) {
                    SeriesArt(series, progress, Modifier.fillMaxSize(), poster = true, fresh = remember(series, watch) { watch.newEpisodes(series) > 0 }, allRead = allRead)
                }
            },
            body = behaviour
                .background(if (hovered || focused) Tone.surfaceHigh else androidx.compose.ui.graphics.Color.Transparent)
                .then(if (focused) Modifier.border(com.tmplayer.ui.theme.Focus.Ring, Tone.accent, MaterialTheme.shapes.medium) else Modifier),
            onPlay = playNext,
            playModifier = if (playNext != null) Modifier.pressScale(playPress).clickable(interactionSource = playPress, indication = androidx.compose.foundation.LocalIndication.current, role = androidx.compose.ui.semantics.Role.Button) { playNext() } else Modifier,
            large = true,
        )
        return
    }
    Column(
        behaviour,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(if (focused) Modifier.border(com.tmplayer.ui.theme.Focus.Ring, Tone.accent, MaterialTheme.shapes.medium) else Modifier),
        ) {
            SeriesArt(series, progress, Modifier.fillMaxWidth(), poster = poster, fresh = remember(series, watch) { watch.newEpisodes(series) > 0 }, allRead = allRead)
        }
        // The poster's own lines (see Poster), so a show sits level with the videos beside it.
        val nameRoom = remember { CardNameRoom() }
        if (poster && com.tmplayer.ui.components.LocalLandscapeCards.current) {
            // The name is on the art.
        } else if (poster) {
            Text(series.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = with(nameRoom) { Modifier.nameBox() }, onTextLayout = nameRoom::read)
        } else {
            Text(series.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            listOfNotNull(com.tmplayer.ui.browse.rememberSeriesCardCounts(series, allRead).line, seriesProgressLine(progress)).joinToString("  ·  "),
            modifier = with(nameRoom) { Modifier.underName() },
            style = if (poster) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = if (progress.watched > 0) Tone.accent else Tone.muted,
            // A poster is three quarters of a card wide, where "2 seasons · 8 eps · 1 of 8
            // watched" lost its end even in English; it gets a second line.
            maxLines = if (poster) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A show opened on the desktop: the shared panel, with the seasons in a dropdown rather than tabs,
 * which suits a pointer and keeps a show of twelve seasons on one line. Back, Escape or the arrow
 * returns to the chat's grid.
 *
 * Download season and Download unwatched go through [downloadSelected], the grid's own batch, once
 * every episode kept or coming down in any copy is left out; the toast is the batch's sentence.
 */
@Composable
internal fun SeriesPage(
    state: ShellState,
    shown: Series,
    watch: SeriesWatch,
    onClose: () -> Unit,
    startOpen: Boolean = false,
    /** Opened outside the show's chat (Home, search, Watch later): the page offers Go to it. */
    outsideChat: Boolean = true,
) {
    // Every episode its chat holds, not only those the screen behind had read.
    var checkAgain by remember(shown.key) { androidx.compose.runtime.mutableIntStateOf(0) }
    val wholeRead = com.tmplayer.ui.browse.rememberWhole(shown, attempt = checkAgain)
    val whole = wholeRead.series
    // Group versions of an episode (issue #43): one row with a versions chip, or a row per version.
    val groupVersions by state.settings.groupEpisodeVersions.collectAsState(initial = true)
    val picks by state.settings.copyPicks.collectAsState(initial = emptyMap())
    val series = remember(whole, groupVersions) { if (groupVersions) whole else com.tmplayer.data.EpisodeVersions.ungrouped(whole) }
    val s = LocalStrings.current
    BackHandler(enabled = true) { onClose() }
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val history by state.settings.downloadHistory.collectAsState(initial = emptyList())
    val onlyMine by state.settings.seriesOnlyMine.collectAsState(initial = false)
    val index = remember(history) { history.associateBy { "${it.chatId}:${it.messageId}" } }
    // Over the page and its header, with none of its own: the window's buttons show on their own.
    CoverWindowControls()
    // The same margin as a video's page, so the two title pages start on one line.
    val margin = titlePageMargin()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // A window wider than the content column keeps the words and the episodes in a centred
        // column with equal gutters, as a video's page does; the backdrop still runs full bleed.
        val gutter = maxOf(margin, (maxWidth - com.tmplayer.ui.browse.TitlePageContentMax) / 2)
        // Fix match: the dialog of a video's page, over the show's first episode (the match is the show's).
        val fixItem = series.episodes.firstOrNull()?.item
        var fixing by remember { mutableStateOf(false) }
        if (fixing && fixItem != null) {
            val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
            val fixState = com.tmplayer.ui.browse.rememberFixVideoState(
                fixItem,
                corrections[fixItem.id],
                com.tmplayer.ui.online.rememberMatched(fixItem)?.info,
                canReportTitle = com.tmplayer.data.TitleReports.canReport(fixItem),
            )
            FixVideoDialog(
                state = fixState,
                onSave = {
                    fixing = false
                    Background.scope.launch {
                        val fault = runCatchingCancellable { com.tmplayer.ui.browse.saveFix(state.settings, fixState, state.chatTitleOf(fixItem.chatId).ifBlank { null }) }.getOrNull()
                        if (fault != null) toast(s.fixOwnSavedNot(com.tmplayer.ui.browse.ownPosterMessage(fault, s)), ToastKind.Error)
                    }
                },
                onDismiss = { fixing = false },
            )
        }
        SeriesPanel(
            series = series,
            complete = wholeRead.complete,
            wholeRead = wholeRead,
            onCheckAgain = { checkAgain++ },
            watch = watch,
            onFixMatch = if (fixItem != null) ({ fixing = true }) else null,
            versions = if (groupVersions) {
                remember(picks) {
                    com.tmplayer.ui.browse.EpisodeVersionChoice(picks) { copy -> scope.launch { val _ = runCatchingCancellable { state.settings.setCopyPick(copy) }.logFailure("SeriesViews", "settings.setCopyPick") } }
                }
            } else {
                null
            },
            // The Play pill plays, always: it names the episode it starts, and one that opened
            // the pane instead was pressed again and again for the same pane.
            onPlay = { state.openPlayer(it, startFromBeginning = false) },
            onStartOver = { state.openPlayer(it, startFromBeginning = true) },
            // An episode's card is a tile: its page first, as a poster opens it (Settings, "Open a
            // video's page first"), and the card has the keyboard again when the pane closes.
            onOpenEpisode = if (state.detailFirst) {
                { episode, refocus ->
                    state.openDetail(DetailRequest(episode, state.chatTitleOf(episode.chatId), outsideChat = true, onClosed = refocus))
                }
            } else {
                null
            },
            contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current),
            modifier = Modifier.fillMaxSize(),
            seasonPicker = if (startOpen) {
                { stops, selected, guide, onSelect -> SeasonDropdown(stops, selected, guide, onSelect, startOpen = true) }
            } else {
                null
            },
            // Every season the metadata knows, or only the viewer's own: kept for the next show too.
            onlyMine = onlyMine,
            onOnlyMine = { on -> scope.launch { state.settings.setSeriesOnlyMine(on) } },
            // The search palette on the show and the episode's code, over this page.
            onFindElsewhere = { words -> state.searchEverywhere(words) },
            onOpenItem = { state.openDetail(DetailRequest(it, state.chatTitleOf(it.chatId), outsideChat = true)) },
            onDownload = { request ->
                scope.launch {
                    val active = OfflineDownloads.active.value
                    val chosen = request.copies { it.id in index || active[it.fileId]?.busy == true }
                    val said = if (chosen.isEmpty()) {
                        s.browseAlreadyDownloaded
                    } else {
                        downloadSelected(state.downloads, state.settings, chosen, state.chatTitleOf(chosen.first().chatId), index)
                    }
                    said?.let { toast(it) }
                }
            },
            onCancelDownload = { item -> OfflineDownloads.cancel(state.downloads, item.fileId) },
            // The season's buttons say Downloaded once every episode is, from the same index.
            downloadedIds = index.keys,
            chatTitle = state.chatTitleOf(series.cover.chatId),
            // Over the backdrop on a dark disc, in a band that fills in as the page scrolls.
            onBack = onClose,
            // Watch later, Mark as watched and, from outside the show's chat, Go to it (HX20).
            showActions = rememberShowActions(
                series, watch, state.settings, state.watched,
                chatTitle = state.chatTitleOf(series.cover.chatId),
                onMessage = toast,
                onOpenChat = if (outsideChat) state.chatOf(series.cover.chatId)?.let { chat -> { onClose(); state.openChatFromAway(chat) } } else null,
                undoToast = com.tmplayer.ui.components.rememberActionToast(),
            ),
        )
    }
}

/** "Season 2 · 4 episodes" on a button, and every season in the menu under it, those held with a dot. */
@Composable
internal fun SeasonDropdown(
    seasons: List<EpisodeGuide.Season>,
    selected: Int,
    guide: Boolean,
    onSelect: (Int) -> Unit,
    startOpen: Boolean = false,
) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(startOpen) }
    // No seasons, nothing to pick from: the button is left out rather than crash on a show with none.
    val current = seasons.firstOrNull { it.number == selected } ?: seasons.firstOrNull() ?: return
    Box {
        PressOutlinedButton(onClick = { open = true }) {
            Text(
                seasonName(current.number, s) + (seasonLine(current, guide, s)?.let { "  ·  $it" } ?: ""),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(TmIcons.ChevronDown, contentDescription = s.seriesSeasonPicker, modifier = Modifier.size(20.dp))
        }
        com.tmplayer.ui.components.TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            seasons.forEach { season ->
                val held = season.state == EpisodeGuide.State.InChat
                DropdownMenuItem(
                    text = {
                        Column(Modifier.alpha(if (held || season.number == selected) 1f else 0.62f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                // "In your chats" by presence, not by a count that may be wrong.
                                if (guide && held) {
                                    Box(
                                        Modifier.size(7.dp).clip(CircleShape).background(Tone.accent)
                                            .clearAndSetSemantics { contentDescription = s.seriesInYourChats },
                                    )
                                }
                                Text(
                                    seasonName(season.number, s),
                                    color = if (season.number == selected) Tone.accent else Color.Unspecified,
                                )
                            }
                            seasonLine(season, guide, s)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
                            }
                        }
                    },
                    onClick = {
                        onSelect(season.number)
                        open = false
                    },
                )
            }
        }
    }
}

/** The line under a season's name: the metadata's count, "Not in your chats yet", or when it airs. */
private fun seasonLine(season: EpisodeGuide.Season, guide: Boolean, s: com.tmplayer.i18n.Messages): String? = when {
    !guide -> s.seriesEpisodesCount(season.inChat)
    season.state == EpisodeGuide.State.Missing -> s.seriesNotInChats
    season.state == EpisodeGuide.State.Upcoming -> season.airDate?.let { s.detailAirsOn(com.tmplayer.ui.browse.day(it, s)) } ?: s.detailUpcoming
    else -> season.total?.let { s.seriesEpisodesCount(it) }
}
