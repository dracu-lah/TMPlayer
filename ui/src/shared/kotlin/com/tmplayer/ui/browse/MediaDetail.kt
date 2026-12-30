package com.tmplayer.ui.browse

import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Bookmark
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaFacts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.MetaCredit
import com.tmplayer.online.MetaMatch
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Danger
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing

/*
 * The detail panel (R5) for a narrow pane: what a video is, what can be done with it, and room
 * for a poster and an overview once online metadata arrives. The television puts it in a side
 * pane in a window of its own; the desktop draws the large [WideDetailPanel] on a sheet over the
 * page instead, and the phone its own page ([MediaDetailScreen]). Which actions it offers is
 * decided by [com.tmplayer.data.DetailActions], not here.
 *
 * With posters and overviews on ([OnlineMetadata]), a match adds the provider's picture over the
 * video's own, a poster beside the title, the episode's name, and the overview in place of the
 * caption, credited underneath. With them off, one more line offers to turn them on.
 */

/** One action line, worded and wired by the platform that opened the panel. */
data class DetailRow(
    val action: DetailAction,
    val label: String,
    val icon: ImageVector,
    val detail: String? = null,
    val destructive: Boolean = false,
    val onSelect: () -> Unit,
    /** A download under way, 0 to 1, for the ring round its button; null for anything else. */
    val progress: Float? = null,
    /** A place held for a button still on its way (the trailer): laid out, unseen, unreachable. */
    val placeholder: Boolean = false,
    /**
     * False for a line that only says how things stand (a video already downloaded): drawn
     * dimmed and does nothing, but a remote can still stand on it, so focus is not thrown
     * elsewhere when the Download button it was on turns into this.
     */
    val enabled: Boolean = true,
    /**
     * Why this button cannot do what it names. With [enabled] false it still looks off, but a press
     * shows these words, and they are read out with the label.
     */
    val blocked: String? = null,
    /** The part of [detail] a one line menu keeps: the room left for a download. */
    val figure: String? = null,
    /**
     * The icon the round button wears while this line is a switch that is ON (Watched, Watch later):
     * the button then draws filled, so it reads as a button that is pressed in and not as a status
     * (Raju 5.1). Null for a step, and for a switch that is off.
     */
    val stateIcon: ImageVector? = null,
    /** A live line about this row under the buttons ("Downloading, 5 percent, 140 MB of 2.6 GB"); null for none. */
    val status: String? = null,
) {
    /** The icon the round button draws: [stateIcon] while the switch is on. */
    val roundIcon: ImageVector get() = stateIcon ?: icon

    /** Whether the round button draws as a switch that is on. */
    val on: Boolean get() = stateIcon != null
}

/**
 * The line under the round buttons while this video is coming down (Raju 5.2): where it stands, how far, and how much.
 * "Downloading, 5 percent, 140.2 MB of 2.59 GB"; a download that waits or stopped says that instead of "Downloading".
 * Pure so a test can hold the words to the figures.
 */
fun downloadStatusLine(progress: com.tmplayer.data.OfflineDownloads.Progress, s: Messages): String {
    val stage = when (progress.stage) {
        com.tmplayer.data.OfflineDownloads.Stage.Running, com.tmplayer.data.OfflineDownloads.Stage.Moving -> s.gridStageDownloading
        com.tmplayer.data.OfflineDownloads.Stage.Paused -> if (progress.interrupted) s.downloadsContinuesByItself else s.gridStagePausedLong
        com.tmplayer.data.OfflineDownloads.Stage.Queued -> s.gridStageQueued
        com.tmplayer.data.OfflineDownloads.Stage.Offline, com.tmplayer.data.OfflineDownloads.Stage.Yielding -> s.gridStageWaiting
        com.tmplayer.data.OfflineDownloads.Stage.NoWifi -> s.gridStageNoWifi
        com.tmplayer.data.OfflineDownloads.Stage.Failed -> s.gridStageFailed
    }
    val percent = progress.fraction?.let { s.formatter.percent(it.toDouble()) }
    val size = when {
        progress.totalBytes > 0 && progress.downloadedBytes > 0 ->
            s.commonOfTotal(done = s.formatter.bytes(progress.downloadedBytes), total = s.formatter.bytes(progress.totalBytes))
        progress.totalBytes > 0 -> s.formatter.bytes(progress.totalBytes)
        else -> null
    }
    val left = s.formatter.eta(progress.remainingSeconds).ifBlank { null }
    return listOfNotNull(stage, percent.takeIf { progress.downloadedBytes > 0 }, size, left).joinToString(", ")
}

/**
 * The second line of a menu's row. A remote's menu and the desktop's say what every press does. On a
 * phone ([oneLine]) the list is one line a row, keeping only a figure or a state: the room left for
 * a download, where a queued one stands, and what removing from history takes.
 */
fun heldDetail(action: DetailAction, detail: String?, oneLine: Boolean, figure: String?): String? = when {
    !oneLine -> detail
    action == DetailAction.Download || action == DetailAction.SaveToDownloads -> figure
    action == DetailAction.CancelDownload || action == DetailAction.RemoveFromHistory -> detail
    else -> null
}

/**
 * "Matched as ...", only when the match's name or year differs from what the file says, so a wrong
 * match is seen and a right one is not repeated.
 */
internal fun matchedAsLine(meta: MetaInfo?, item: MediaItem, s: Messages): String? {
    val match = meta ?: return null
    val parsed = item.parsedName
    val year = item.titleYear ?: parsed.year
    val sameName = MetaMatch.normalise(match.title) == MetaMatch.normalise(parsed.title.ifBlank { item.title })
    if (sameName && (match.year == null || year == null || match.year == year)) return null
    return match.year?.let { s.detailMatchedAs(match.title, it.toString()) } ?: s.detailMatchedAsNoYear(match.title)
}

/**
 * The usual wording and icon for [action]. A platform overrides a line where it knows more, such
 * as which stage a queued download is at, by building that [DetailRow] itself.
 */
fun detailRow(
    action: DetailAction,
    s: Messages,
    watched: WatchPoint?,
    chatTitle: String,
    onSelect: () -> Unit,
    /** The "x GB free" after a download line's detail, where the platform can measure it. */
    free: String? = null,
): DetailRow {
    fun withFree(detail: String) = if (free == null) detail else "$detail  ·  $free"
    return when (action) {
        DetailAction.Resume -> DetailRow(
            action,
            s.detailResumeAt(s.formatter.clock(watched?.positionMs ?: 0L)),
            TmIcons.Play,
            s.detailResumeAtDetail,
            onSelect = onSelect,
        )
        DetailAction.Play -> DetailRow(action, s.commonPlay, TmIcons.Play, onSelect = onSelect)
        DetailAction.PlayInTmPlayer -> DetailRow(action, s.externalPlayInTmplayer, TmIcons.Play, s.externalPlayInTmplayerDetail, onSelect = onSelect)
        DetailAction.StartOver -> DetailRow(action, s.detailStartOver, TmIcons.Refresh, s.detailStartOverDetail, onSelect = onSelect)
        DetailAction.MarkWatched -> DetailRow(action, s.gridMarkWatched, TmIcons.Check, s.gridMarkWatchedDetail, onSelect = onSelect)
        DetailAction.MarkUnwatched -> DetailRow(action, s.gridMarkUnwatched, TmIcons.Close, s.gridMarkUnwatchedDetail, onSelect = onSelect, stateIcon = TmIcons.Check)
        DetailAction.AddWatchLater -> DetailRow(action, s.detailWatchLaterAdd, TmIcons.Clock, s.detailWatchLaterAddDetail, onSelect = onSelect)
        DetailAction.RemoveWatchLater -> DetailRow(action, s.detailWatchLaterRemove, TmIcons.Close, onSelect = onSelect, stateIcon = TmIcons.Clock)
        DetailAction.AddToList -> DetailRow(action, s.listsAddTo, TmIcons.List, s.listsAddToDetail, onSelect = onSelect)
        DetailAction.RemoveFromHistory ->
            DetailRow(action, s.browseRemoveFromHistory, TmIcons.History, s.browseRemoveFromHistoryDetail, destructive = true, onSelect = onSelect)
        DetailAction.Download -> DetailRow(action, s.gridDownload, TmIcons.Download, withFree(s.gridDownloadDetail), onSelect = onSelect, figure = free)
        DetailAction.DownloadNotAllowed ->
            DetailRow(action, s.gridDownload, TmIcons.Download, onSelect = {}, enabled = false, blocked = s.downloadsNotSavable)
        DetailAction.SaveToDownloads ->
            DetailRow(action, s.gridSaveToDownloads, TmIcons.Download, withFree(s.gridSaveToDownloadsDetail), onSelect = onSelect, figure = free)
        DetailAction.InDownloads -> DetailRow(action, s.gridInDownloads, TmIcons.Download, s.gridInDownloadsDetail, onSelect = onSelect)
        DetailAction.RemoveDownload -> DetailRow(action, s.gridRemoveDownload, TmIcons.Delete, destructive = true, onSelect = onSelect)
        DetailAction.ResumeDownload -> DetailRow(action, s.commonResume, TmIcons.Download, onSelect = onSelect)
        DetailAction.CancelDownload -> DetailRow(action, s.gridCancelRunning, TmIcons.Close, onSelect = onSelect)
        DetailAction.SelectVideos -> DetailRow(action, s.gridSelectVideos, TmIcons.Checklist, s.gridSelectVideosDetail, onSelect = onSelect)
        DetailAction.Share -> DetailRow(action, s.commonShare, TmIcons.Share, onSelect = onSelect)
        DetailAction.OpenElsewhere -> DetailRow(action, s.commonOpenElsewhere, TmIcons.OpenExternal, onSelect = onSelect)
        DetailAction.CopyLink -> DetailRow(action, s.gridCopyLink, TmIcons.Share, s.gridCopyLinkDetail, onSelect = onSelect)
        DetailAction.OpenChat -> DetailRow(
            action,
            s.detailOpenChat(chatTitle),
            TmIcons.ArrowForward,
            s.detailOpenChatDetail,
            onSelect = onSelect,
        )
        DetailAction.SplitCopy -> DetailRow(action, s.gridNotSameVideo, TmIcons.Remove, s.gridNotSameVideoDetail, onSelect = onSelect)
        DetailAction.JoinCopies -> DetailRow(action, s.gridSameVideoAgain, TmIcons.Add, onSelect = onSelect)
        DetailAction.SameVideoAs -> DetailRow(action, s.gridSameVideoAs, TmIcons.Add, s.gridSameVideoAsDetail, onSelect = onSelect)
        DetailAction.FixVideo -> DetailRow(action, s.fixTitle, TmIcons.Edit, s.fixDetail, onSelect = onSelect)
        DetailAction.CommentVideos -> DetailRow(action, s.detailCommentsVideos, TmIcons.Chats, onSelect = onSelect)
        DetailAction.ExportCopy -> DetailRow(action, s.keepExportGallery, TmIcons.Image, s.keepExportGalleryDetail, onSelect = onSelect)
        DetailAction.Report -> DetailRow(action, s.reportLabel, TmIcons.Warning, s.reportVideoDetail, onSelect = onSelect)
    }
}

/**
 * The video's bookmarks, under a heading, each a line that opens the player at its moment: "Play
 * from 12:34" with the note under it. Nothing at all while there are none, or where the platform
 * has no way to open the player at a time ([onOpen] null).
 */
@Composable
internal fun DetailBookmarks(bookmarks: List<Bookmark>, onOpen: ((Bookmark) -> Unit)?) {
    if (bookmarks.isEmpty() || onOpen == null) return
    val s = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(if (isTouch()) 0.dp else 8.dp)) {
        Text(
            s.playerBookmarks,
            style = MaterialTheme.typography.labelLarge,
            color = Tone.muted,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        bookmarks.forEach { mark ->
            DetailActionRow(
                DetailRow(
                    action = DetailAction.Play,
                    label = s.detailBookmarkAt(s.formatter.clock(mark.positionMs)),
                    icon = TmIcons.Bookmark,
                    detail = mark.note.ifBlank { null },
                    onSelect = { onOpen(mark) },
                ),
            )
        }
    }
}

/**
 * The facts table and the synopsis. One block, focusable on a remote so the D-pad can scroll down
 * to it: without a stop of its own it would sit under the last button, out of reach.
 *
 * [large] is a large window's page: the table a size up, with room for the longer labels.
 */
@Composable
internal fun DetailFacts(
    item: MediaItem,
    facts: MediaFacts,
    s: Messages,
    overview: String?,
    credit: MetaInfo? = null,
    showSynopsis: Boolean = true,
    large: Boolean = false,
    /** A long file name may run to more lines, breaking anywhere, rather than be cut at three (a wide page's About block). */
    wrapName: Boolean = false,
) {
    val factStyle = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val remote = !isTouch()
    val lines = buildList {
        add(s.detailFileName to item.fileName.ifBlank { item.title })
        facts.resolution?.let { add(s.detailResolution to listOfNotNull(it, facts.pixels).joinToString("  ·  ")) }
        listOfNotNull(facts.videoCodec, facts.dynamicRange, facts.container).takeIf { it.isNotEmpty() }
            ?.let { add(s.detailVideo to it.joinToString("  ·  ")) }
        facts.audio?.let { add(s.detailAudio to it) }
        facts.tracks.takeIf { it.isNotEmpty() }?.let { tracks ->
            add(
                s.detailTracks to tracks.joinToString("  ·  ") {
                    when (it) {
                        MediaFacts.Track.DualAudio -> s.detailTrackDualAudio
                        MediaFacts.Track.MultiAudio -> s.detailTrackMultiAudio
                        MediaFacts.Track.Subtitles -> s.detailTrackSubtitles
                    }
                },
            )
        }
        facts.source?.let { add(s.detailSource to it) }
        if (item.sizeBytes > 0) add(s.detailSize to com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(item.sizeBytes)))
        if (item.durationSec > 0) add(s.detailLength to s.formatter.duration(item.durationSec.toLong()))
        if (item.date > TELEGRAM_LAUNCH) add(s.detailPosted to s.formatter.date(item.date * 1000L))
    }
    // At a large font a label word wider than its column ("Resolution" at twice the font) would
    // break in the middle of the word: then every label stands over its value instead, full width.
    val labelRoom = with(androidx.compose.ui.platform.LocalDensity.current) { (if (large) FACT_LABEL_LARGE - 12.dp else FACT_LABEL).toPx() }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labels = lines.map { it.first }
    // The measurer is keyed too: it carries the font scale, which labelRoom (in pixels) does not.
    val stacked = remember(labels, factStyle, labelRoom, measurer) {
        labels.any { label ->
            label.split(' ').any { it.isNotEmpty() && measurer.measure(it, factStyle, maxLines = 1, softWrap = false).size.width > labelRoom }
        }
    }
    val synopsis = (overview?.takeIf { it.isNotBlank() } ?: com.tmplayer.data.MediaText.overviewOf(item))
        ?.takeIf { showSynopsis }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (remote) {
                    // Read as one block by a screen reader: every fact and the synopsis in order (WP-90).
                    Modifier.semantics(mergeDescendants = true) { role = Role.Button }
                        .focusRing(focused, shape, filled = false).focusable(interactionSource = interactions)
                } else {
                    Modifier
                },
            )
            .background(if (focused) Tone.surfaceHigh else Color.Transparent)
            .padding(vertical = 8.dp, horizontal = if (remote) 8.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(if (large) 8.dp else 6.dp),
    ) {
        lines.forEach { (label, raw) ->
            val isName = label == s.detailFileName
            val value = if (isName) breakableFileName(raw) else raw
            val maxLines = if (wrapName && isName) FILE_NAME_LINES else 3
            if (stacked) {
                Column(Modifier.fillMaxWidth()) {
                    Text(label, style = factStyle, color = Tone.muted)
                    Text(value, style = factStyle, color = Tone.text, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        label,
                        style = factStyle,
                        color = Tone.muted,
                        modifier = if (large) Modifier.width(FACT_LABEL_LARGE).padding(end = 12.dp) else Modifier.width(FACT_LABEL),
                    )
                    Text(
                        value,
                        style = factStyle,
                        color = Tone.text,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (synopsis != null) {
            Spacer(Modifier.height(4.dp))
            Text(s.detailAbout, style = MaterialTheme.typography.titleSmall, color = Tone.text)
            Text(synopsis, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            credit?.let { MetaCredit(it) }
        }
    }
}

/**
 * One action. On a remote or a keyboard the row is a filled tile that takes the focus colour, the
 * way the television's menus are; under a finger or a pointer it is a list line with a ripple.
 */
@Composable
fun DetailActionRow(row: DetailRow, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val touch = isTouch()
    val shape = RoundedCornerShape(Corner.Medium)
    val background = when {
        focused && row.destructive -> Danger
        focused -> Tone.focusFill
        touch -> Color.Transparent
        else -> Tone.surfaceHigh
    }
    val foreground = when {
        focused -> Tone.onFocusFill
        row.destructive -> Tone.danger
        else -> Tone.text
    }
    Row(
        modifier
            .fillMaxWidth()
            .tvPressScale(interactions)
            .clip(shape)
            .background(background)
            .focusRing(focused, shape)
            .clickable(interactionSource = interactions, indication = if (touch) androidx.compose.foundation.LocalIndication.current else null, role = Role.Button, onClick = row.onSelect)
            .padding(horizontal = if (touch) 12.dp else 16.dp, vertical = if (touch) 12.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(row.icon, contentDescription = null, tint = if (focused) foreground else if (row.destructive) Tone.danger else Tone.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            // Two lines under a finger: at a large font a long label ("Mark as watched") is read whole.
            Text(row.label, style = MaterialTheme.typography.titleMedium, color = foreground, maxLines = if (touch) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (row.detail != null) {
                Text(
                    row.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) Tone.onFocusFill.copy(alpha = 0.85f) else Tone.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}


private val FACT_LABEL = 112.dp

/** Lines a long file name may take in a wide page's About block before it is cut. */
private const val FILE_NAME_LINES = 6

/** The facts table's labels on a large window's page, where they are set a size up. */
private val FACT_LABEL_LARGE = 132.dp
private val JOINERS = Regex("[-_.]+")

/**
 * A file name with a line break allowed after each dot and underscore (a zero width space), so a
 * name with no spaces ("Clip.2020.1080p.WEB-DL.x264.mkv") wraps at its own separators instead of
 * in the middle of "mkv" when it is wider than its column.
 */
fun breakableFileName(name: String): String = name.replace(NAME_SEPARATOR) { "${it.value}​" }

private val NAME_SEPARATOR = Regex("[._](?=[\\p{L}\\p{N}])")

/** August 2013, in seconds: a post dated before Telegram existed is a fixture, not a date worth printing. */
private const val TELEGRAM_LAUNCH = 1_375_000_000
