package com.tmplayer.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.StorageChart
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.browse.MediaArt
import com.tmplayer.ui.components.compactRowMeta
import com.tmplayer.ui.components.storagePartColor
import com.tmplayer.ui.components.storageSharePercent
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing

/** The one storage line's test tag is [STORAGE_CARD_TAG]; a download card's starts with this. */
internal const val TV_CARD_TAG = "tv-download-"

/** A card's height at the normal font size; a large font grows it. */
private val CARD_MIN_HEIGHT = 72.dp
private val THUMB_WIDTH = 80.dp
private val THUMB_HEIGHT = 45.dp

/**
 * A focusable surface of the television's Downloads page: the page's surface at rest, the focus
 * colour under the remote. OK is [onClick], holding it [onHold].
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
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier = modifier.focusRing(focused, shape),
        interactionSource = interactions,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Tone.surface,
            contentColor = Tone.text,
            focusedContainerColor = Tone.focusFill,
            focusedContentColor = Tone.onFocusFill,
            pressedContainerColor = Tone.focusFill,
            pressedContentColor = Tone.onFocusFill,
        ),
    ) { content() }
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
            Text(
                when {
                    !measured -> s.storageUsageTitle
                    share == null -> s.formatter.bytes(figures.app)
                    else -> s.storageUsageLine(
                        size = s.formatter.bytes(figures.app),
                        percent = if (share.tiny) s.storageUsageShareUnderOne else storageSharePercent(share.fraction, s.formatter),
                    )
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            hint()
            Icon(TmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

/** One finished download: a small picture, the title on one line and one line of facts. No buttons. */
@Composable
internal fun TvDownloadCard(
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
    val size = if (row.partial && row.totalBytes > row.bytes) {
        s.commonOfTotal(done = s.formatter.bytes(row.bytes), total = s.formatter.bytes(row.totalBytes))
    } else {
        s.formatter.bytes(row.bytes).takeIf { row.bytes > 0 }
    }
    val facts = compactRowMeta(
        if (row.missing) s.downloadsFileMissing else null,
        if (row.cached) s.downloadsAutoSaved else null,
        size,
        left,
    )
    TvTile(
        onClick = onClick,
        onHold = onHold,
        modifier = modifier.fillMaxWidth().testTag(TV_CARD_TAG + row.key)
            .then(if (picking) Modifier.semantics { toggleableState = ToggleableState(checked) } else Modifier),
    ) {
        CardBody(name, facts, if (checked) Tone.accent else null) {
            Box(Modifier.size(THUMB_WIDTH, THUMB_HEIGHT).clip(RoundedCornerShape(Corner.Small))) {
                val fraction = when {
                    row.partial && row.totalBytes > 0 -> (row.bytes.toFloat() / row.totalBytes).coerceIn(0f, 1f)
                    else -> watched?.let { if (it.durationMs > 0) (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) else 0f } ?: 0f
                }
                val seen = if (fraction > 0f) WatchPoint(positionMs = (fraction * 10_000).toLong(), durationMs = 10_000) else null
                MediaArt(item.copy(onDevice = false), seen, Modifier.size(THUMB_WIDTH, THUMB_HEIGHT), compact = true, poster = false, thumb = true)
                if (picking) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(2.dp).size(20.dp).clip(CircleShape)
                            .background(if (checked) Tone.accent else Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (checked) Icon(TmIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

/** A video still coming down: the same card, its line saying the stage and how far it is. */
@Composable
internal fun TvActiveCard(
    progress: OfflineDownloads.Progress,
    place: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = com.tmplayer.ui.browse.rememberVideoName(remember(progress.request) { progress.request.item() })
    val line = tvActiveLine(progress, place)
    val failed = progress.stage == OfflineDownloads.Stage.Failed
    TvTile(onClick = onClick, onHold = onClick, modifier = modifier.fillMaxWidth().testTag(TV_CARD_TAG + "active_${progress.fileId}")) {
        val item = remember(progress.request) { progress.request.item() }
        CardBody(
            name,
            line,
            accent = if (failed) MaterialTheme.colorScheme.error else null,
            bar = progress.fraction.takeIf { !failed },
        ) {
            Box(Modifier.size(THUMB_WIDTH, THUMB_HEIGHT).clip(RoundedCornerShape(Corner.Small))) {
                MediaArt(item.copy(onDevice = false), null, Modifier.size(THUMB_WIDTH, THUMB_HEIGHT), compact = true, poster = false, thumb = true)
            }
        }
    }
}

/** The one line a running card (and its menu) says. */
@Composable
internal fun tvActiveLine(progress: OfflineDownloads.Progress, place: Int): String {
    val s = LocalStrings.current
    val percent = progress.fraction?.let { s.formatter.percent(it.toDouble()) }
    val total = s.formatter.bytes(progress.totalBytes).takeIf { progress.totalBytes > 0 }
    val state = when (progress.stage) {
        OfflineDownloads.Stage.Failed -> return progress.failure.orEmpty()
        OfflineDownloads.Stage.Queued -> if (place <= 0) s.downloadsNextInQueue else s.downloadsPlaceInQueue(place = place + 1)
        OfflineDownloads.Stage.Paused -> s.downloadsPaused
        OfflineDownloads.Stage.NoWifi -> s.downloadsWaitingWifi
        OfflineDownloads.Stage.Offline -> s.downloadsWaitingConnection
        OfflineDownloads.Stage.Yielding -> s.downloadsWaitingPlayback
        OfflineDownloads.Stage.Moving -> return if (progress.heldByPlayer) s.downloadsFinishesAfterPlayback else s.downloadsMovingIntoDownloads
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
private fun CardBody(
    name: String,
    facts: String,
    accent: Color?,
    bar: Float? = null,
    picture: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CARD_MIN_HEIGHT)
            .then(if (accent != null) Modifier.background(accent.copy(alpha = 0.16f)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) {
                Text(facts, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (bar != null) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Tone.muted.copy(alpha = 0.35f))) {
                    Box(Modifier.fillMaxWidth(bar.coerceIn(0f, 1f)).fillMaxHeight().background(Tone.accent))
                }
            }
        }
    }
}
