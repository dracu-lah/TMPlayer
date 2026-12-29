package com.tmplayer.ui.downloads

import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.StorageChart
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.browse.MediaArt
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.storagePartColor
import com.tmplayer.ui.components.storageSharePercent
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing

/** The one storage line's test tag is [STORAGE_CARD_TAG]; a download row's starts with this. */
internal const val TV_CARD_TAG = "tv-download-"

/** A row's height at the normal font size; a large font grows it. */
private val ROW_MIN_HEIGHT = 52.dp
private val THUMB_WIDTH = 64.dp
private val THUMB_HEIGHT = 36.dp

/** The two columns at a row's end, at the normal font size; they widen with the font. */
private val STATE_COLUMN = 184.dp
private val SIZE_COLUMN = 88.dp

/**
 * A focusable surface of the television's Downloads page: the page's surface at rest, the focus
 * colour under the remote, as every other television row. OK is [onClick], holding it [onHold].
 */
@Composable
private fun TvTile(
    onClick: () -> Unit,
    modifier: Modifier,
    onHold: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    Box(
        modifier
            .pressScale(interactions, Micro.PillPressScale)
            .focusRing(focused, shape)
            .clip(shape)
            .background(if (focused) Tone.focusFill else Tone.surface)
            .holdable(interactions, onClick, onHold ?: onClick),
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused) Tone.onFocusFill else Tone.text) { content() }
    }
}

/**
 * What TMPlayer holds, on one line: a thin bar in the storage page's colours, then "220 MB used,
 * 4.6% of storage". OK opens the full storage page, where the parts are cleared.
 */
@Composable
internal fun TvStorageLine(
    figures: StorageChart.Figures,
    measured: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Free up space is running, then what it did: said here in place of the figures. */
    busy: Boolean = false,
    result: String? = null,
    /** The one-time hint, at the line's end. */
    hint: @Composable () -> Unit = {},
) {
    val s = LocalStrings.current
    TvTile(onClick = onOpen, modifier = modifier.fillMaxWidth().testTag(STORAGE_CARD_TAG)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.width(200.dp).height(6.dp).clip(CircleShape).background(Tone.surfaceHigh)) {
                if (measured) {
                    figures.shown.filter { it != StorageChart.Part.Free }.forEach { part ->
                        val share = figures.share(part).toFloat()
                        if (share > 0f) Box(Modifier.width(200.dp * share).fillMaxHeight().background(storagePartColor(part)))
                    }
                }
            }
            val share = if (measured && figures.app > 0) StorageChart.deviceShare(figures) else null
            val notice = if (busy) s.downloadsReviewFreeing else result
            Text(
                when {
                    notice != null -> notice
                    !measured -> s.storageUsageTitle
                    share == null -> s.formatter.bytes(figures.app)
                    else -> s.storageUsageLine(
                        size = s.formatter.bytes(figures.app),
                        percent = if (share.tiny) s.storageUsageShareUnderOne else storageSharePercent(share.fraction, s.formatter),
                    )
                },
                style = MaterialTheme.typography.titleSmall,
                // A notice is read whole, on as many lines as it takes.
                maxLines = if (notice != null) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
            if (notice == null) hint()
            Icon(TmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

/** One finished download: a small picture, the whole name, then its state and size. No buttons. */
@Composable
internal fun TvDownloadRow(
    row: DownloadRow,
    watched: WatchPoint?,
    picking: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val item = remember(row.record) { row.record.toMediaItem() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)
    val left = watched?.takeIf { it.positionMs > 0 && it.durationMs > it.positionMs }
        ?.let { s.browseTimeLeft(time = s.formatter.duration((it.durationMs - it.positionMs) / 1000)) }
    val state = when {
        row.missing -> s.downloadsFileMissing
        row.cached && row.partial -> s.downloadsPartCached
        row.cached -> s.downloadsAutoSaved
        row.partial -> s.downloadsPartDownloaded
        else -> left.orEmpty()
    }
    val loaded = if (row.partial && row.totalBytes > 0) (row.bytes.toFloat() / row.totalBytes).coerceIn(0f, 1f) else null
    TvTile(
        onClick = onClick,
        onHold = onHold,
        modifier = modifier.fillMaxWidth().testTag(TV_CARD_TAG + row.key)
            .then(if (picking) Modifier.semantics { toggleableState = ToggleableState(checked) } else Modifier),
    ) {
        RowBody(
            name = name,
            state = state,
            size = if (row.bytes > 0) s.formatter.bytes(row.bytes) else "",
            accent = if (checked) Tone.accent else null,
            bar = loaded,
        ) {
            val fraction = loaded ?: watched?.let { if (it.durationMs > 0) (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) else 0f } ?: 0f
            val seen = if (fraction > 0f) WatchPoint(positionMs = (fraction * 10_000).toLong(), durationMs = 10_000) else null
            // No file id: the picture would draw its own download badge, cut at this size.
            MediaArt(item.copy(onDevice = false, fileId = 0), seen, Modifier.size(THUMB_WIDTH, THUMB_HEIGHT), compact = true, poster = false, thumb = true, queueBadge = false)
            if (picking) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(2.dp).size(18.dp).clip(CircleShape)
                        .background(if (checked) Tone.accent else Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) Icon(TmIcons.Check, contentDescription = null, tint = Tone.background, modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

/** A video still coming down: the same row, its state saying the stage and how far it is. */
@Composable
internal fun TvActiveRow(
    progress: OfflineDownloads.Progress,
    place: Int,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val item = remember(progress.request) { progress.request.item() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)
    val failed = progress.stage == OfflineDownloads.Stage.Failed
    TvTile(onClick = onClick, onHold = onHold, modifier = modifier.fillMaxWidth().testTag(TV_CARD_TAG + "active_${progress.fileId}")) {
        RowBody(
            name = name,
            // The reason is long: the row says it failed, Details says why.
            state = if (failed) s.gridStageFailed else tvActiveLine(progress, place, withSize = false),
            size = progress.totalBytes.takeIf { it > 0 }?.let { s.formatter.bytes(it) }.orEmpty(),
            accent = if (failed) MaterialTheme.colorScheme.error else null,
            bar = (progress.copiedFraction ?: progress.fraction).takeIf { !failed },
        ) {
            MediaArt(item.copy(onDevice = false, fileId = 0), null, Modifier.size(THUMB_WIDTH, THUMB_HEIGHT), compact = true, poster = false, thumb = true, queueBadge = false)
        }
    }
}

/** The one line a running video's menu says; a row leaves the size to its own column. */
@Composable
internal fun tvActiveLine(progress: OfflineDownloads.Progress, place: Int, withSize: Boolean = true): String {
    val s = LocalStrings.current
    val percent = progress.fraction?.let { s.formatter.percent(it.toDouble()) }
    val total = s.formatter.bytes(progress.totalBytes).takeIf { withSize && progress.totalBytes > 0 }
    val state = when (progress.stage) {
        OfflineDownloads.Stage.Failed -> return progress.failure.orEmpty()
        OfflineDownloads.Stage.Queued -> if (place <= 0) s.downloadsNextInQueue else s.downloadsPlaceInQueue(place = place + 1)
        OfflineDownloads.Stage.Paused -> if (progress.interrupted) s.downloadsContinuesByItself else s.downloadsPaused
        OfflineDownloads.Stage.NoWifi -> s.downloadsWaitingWifi
        OfflineDownloads.Stage.Offline -> s.downloadsWaitingConnection
        OfflineDownloads.Stage.Yielding -> s.downloadsWaitingPlayback
        OfflineDownloads.Stage.Moving -> return if (progress.heldByPlayer) {
            s.downloadsFinishesAfterPlayback
        } else {
            listOfNotNull(
                s.downloadsMovingIntoDownloads,
                progress.copiedFraction?.let { s.formatter.percent(it.toDouble()) },
            ).joinToString(DOT)
        }
        OfflineDownloads.Stage.Running -> null
    }
    return listOfNotNull(
        state,
        percent,
        total,
        s.formatter.eta(progress.remainingSeconds).ifBlank { null }.takeIf { progress.stage == OfflineDownloads.Stage.Running },
    ).joinToString(DOT)
}

@Composable
private fun RowBody(
    name: String,
    state: String,
    size: String,
    accent: Color?,
    bar: Float? = null,
    picture: @Composable BoxScope.() -> Unit,
) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN_HEIGHT)
            .then(if (accent != null) Modifier.background(accent.copy(alpha = 0.16f)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(THUMB_WIDTH, THUMB_HEIGHT).clip(RoundedCornerShape(Corner.Small)), content = picture)
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // With nothing to say the name takes the column's room.
        if (state.isNotEmpty() || bar != null) Column(Modifier.width(STATE_COLUMN * scale), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Two lines where a language needs them: nothing here is cut.
            if (state.isNotEmpty()) Text(state, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            if (bar != null) {
                // In the row's own ink, so it reads on the focus fill too.
                val ink = LocalContentColor.current
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(ink.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(bar.coerceIn(0f, 1f)).fillMaxHeight().background(ink))
                }
            }
        }
        Text(size, style = MaterialTheme.typography.bodySmall, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(SIZE_COLUMN * scale))
    }
}
