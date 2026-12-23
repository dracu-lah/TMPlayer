package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.icons.TmIcons

/**
 * What the detail page keeps beside and below Play. A phone or tablet held upright draws one row,
 * [PortraitActionRow]; every other layout (a phone on its side, a wide window, the desktop's large
 * detail and the television) has the round Download beside Play and a bar below it of at most [MAX_PRIORITY_ACTIONS] actions, Watch later, Watched, Trailer or Share, and More.
 * Everything else (Add to list, Open in chat, Fix match, Only mine, Keep next, Download season,
 * File info, Episodes where it is not the primary) is a line of the More sheet, so each action
 * stays one step away on a touch screen, a keyboard and a remote.
 */
internal class ActionBarModel(
    /** Beside Play, as a round button; null when the page has no download to offer. */
    val download: DetailRow?,
    /** Cancel, beside [download] while that is a held download's Resume; else null, [download] being it. */
    val cancel: DetailRow?,
    /** The bar's actions before More. */
    val bar: List<DetailRow>,
    /** The More sheet's lines. */
    val more: List<DetailRow>,
    /** Whether the bar ends in More. */
    val hasMore: Boolean,
)

/**
 * Sorts [rows] (Play first, then the page's actions) into the bar and the More sheet. [episodes]
 * and [trailer] are the page's own rows for those two when it has them; [trailer] may be a held
 * place (`placeholder`) while the extras are on their way.
 */
internal fun actionBarModel(
    rows: List<DetailRow>,
    episodes: DetailRow?,
    trailer: DetailRow?,
    unmatched: Boolean,
): ActionBarModel {
    val rest = rows.drop(1)
    val download = rest.firstOrNull { it.action in DOWNLOAD_ACTIONS }
    val cancel = rest.firstOrNull { it.action == DetailAction.CancelDownload }.takeIf { it !== download }
    val watchLater = rest.firstOrNull { it.action == DetailAction.AddWatchLater || it.action == DetailAction.RemoveWatchLater }
    val watched = rest.firstOrNull { it.action == DetailAction.MarkWatched || it.action == DetailAction.MarkUnwatched }
    val share = rest.firstOrNull { it.action == DetailAction.Share }

    val used = HashSet<DetailRow>()
    download?.let(used::add)
    cancel?.let(used::add)
    // Start over is the resume line's, so neither the bar nor More repeats it.
    rest.firstOrNull { it.action == DetailAction.StartOver }?.let(used::add)
    val candidates = buildList {
        trailer?.let(::add)
        watchLater?.let { used += it; add(it) }
        watched?.let { used += it; add(it) }
        if (trailer == null && episodes != null) {
            add(episodes)
        } else if (trailer == null && share != null) {
            used += share
            add(share)
        }
    }
    val overflow = buildList {
        if (episodes != null && episodes !in candidates) add(episodes)
        rest.forEach { row -> if (row !in used) add(row) }
    }
    val hasMore = overflow.isNotEmpty() || !unmatched
    val bar = if (hasMore) candidates.take(MAX_PRIORITY_ACTIONS - 1) else candidates.take(MAX_PRIORITY_ACTIONS)
    // A candidate trimmed to make room for More goes into More, a held place for the trailer excepted.
    val trimmed = candidates.drop(bar.size).filter { !it.placeholder }
    return ActionBarModel(download, cancel, bar, trimmed + overflow, hasMore)
}

internal val DOWNLOAD_ACTIONS = setOf(
    DetailAction.Download,
    DetailAction.SaveToDownloads,
    DetailAction.InDownloads,
    DetailAction.ResumeDownload,
    DetailAction.CancelDownload,
)

/** The bar as items for [FlatPriorityActionRow]; [onMore] opens the sheet, [moreFocus] is put on its button. */
internal fun ActionBarModel.items(
    s: Messages,
    extrasWaiting: Boolean,
    moreFocus: FocusRequester?,
    onMore: () -> Unit,
): List<PriorityActionItem> = buildList {
    bar.forEach { row ->
        val isSave = row.action == DetailAction.AddWatchLater || row.action == DetailAction.RemoveWatchLater
        add(
            PriorityActionItem(
                key = slotOf(row),
                label = row.label,
                short = roundLabel(row, s),
                icon = if (isSave && !row.on) TmIcons.Bookmark else row.roundIcon,
                onClick = row.onSelect,
                detail = row.detail,
                toggles = togglesOn(row.action),
                on = row.on,
                enabled = row.enabled,
                ghost = row.placeholder,
                waiting = row.placeholder && extrasWaiting,
            ),
        )
    }
    if (hasMore) {
        add(
            PriorityActionItem(
                key = "more-overflow",
                label = s.commonMore,
                short = s.commonMore,
                icon = TmIcons.MoreVert,
                onClick = onMore,
                focusRequester = moreFocus,
            ),
        )
    }
}

/** The key of a Cancel that stands beside Resume: the slot of [DetailAction.Download] is Resume's then. */
internal const val CANCEL_BESIDE = "cancel-download"

internal fun slotOf(row: DetailRow): Any = when (row.action) {
    DetailAction.MarkWatched, DetailAction.MarkUnwatched -> DetailAction.MarkWatched
    DetailAction.AddWatchLater, DetailAction.RemoveWatchLater -> DetailAction.AddWatchLater
    DetailAction.Download, DetailAction.SaveToDownloads, DetailAction.InDownloads,
    DetailAction.ResumeDownload, DetailAction.CancelDownload,
    -> DetailAction.Download
    DetailAction.Play -> row.label
    else -> row.action
}

internal fun togglesOn(action: DetailAction): Boolean? = when (action) {
    DetailAction.MarkWatched, DetailAction.AddWatchLater -> true
    DetailAction.MarkUnwatched, DetailAction.RemoveWatchLater -> false
    else -> null
}

/**
 * The bar and its More sheet. The sheet is a bottom sheet on a touch screen and a dialog on a
 * television or a desktop, which opens on its first line; closing it puts focus back on More.
 */
@Composable
internal fun DetailActionBar(
    model: ActionBarModel,
    title: String,
    extrasWaiting: Boolean,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.CenterHorizontally,
    fileDetails: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val moreFocus = remember { FocusRequester() }
    MoreFocusReturn(open, moreFocus)
    val items = remember(model, s, extrasWaiting) { model.items(s, extrasWaiting, moreFocus) { open = true } }
    FlatPriorityActionRow(items, modifier, align)
    if (open) {
        DetailMoreSheet(title = title, rows = model.more, onDismiss = { open = false }, fileDetails = fileDetails)
    }
}

/**
 * The upright page's one row: Play takes what is left, then equal round buttons, Download, Watch
 * later, Watched and More, all as tall as Play and one [PORTRAIT_GAP] apart. Where Play's words
 * would be cut (a narrow phone, a long translation, a large system font), Watched and then Watch
 * later leave the row; [onDropped] is told which, for the More sheet, and More stands whenever
 * that or [moreAlways] gives it a line.
 */
@Composable
internal fun PortraitActionRow(
    playLabel: String,
    download: DetailRow?,
    watchLater: DetailRow?,
    watched: DetailRow?,
    moreAlways: Boolean,
    moreFocus: FocusRequester,
    onDropped: (List<DetailRow>) -> Unit,
    onMore: () -> Unit,
    cancel: DetailRow? = null,
    play: @Composable (Modifier) -> Unit,
) {
    val s = LocalStrings.current
    val playNeeds = compactHeroPillWidth(playLabel)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        var later = watchLater
        var seen = watched
        fun dropped() = listOfNotNull(watchLater.takeIf { later == null }, watched.takeIf { seen == null })
        fun fits(): Boolean {
            val more = moreAlways || dropped().isNotEmpty()
            val rounds = listOfNotNull(download, cancel, later, seen).size + if (more) 1 else 0
            return playNeeds + (HERO_COMPACT_HEIGHT + PORTRAIT_GAP) * rounds <= maxWidth
        }
        if (!fits()) seen = null
        if (!fits()) later = null
        val gone = dropped()
        SideEffect { onDropped(gone) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PORTRAIT_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            play(Modifier.weight(1f))
            listOfNotNull(download, cancel, later, seen).forEach { row ->
                val slot = if (row === cancel) CANCEL_BESIDE else slotOf(row)
                val save = row.action == DetailAction.AddWatchLater || row.action == DetailAction.RemoveWatchLater
                androidx.compose.runtime.key(slot) {
                    SecondaryRoundIconButton(
                        label = row.label,
                        icon = if (save && !row.on) TmIcons.Bookmark else row.roundIcon,
                        onClick = row.onSelect,
                        modifier = Modifier.testTag(PRIORITY_ACTION_TAG_PREFIX + slot),
                        detail = row.detail,
                        progress = row.progress,
                        enabled = row.enabled,
                        on = row.on,
                        toggles = togglesOn(row.action),
                    )
                }
            }
            if (moreAlways || gone.isNotEmpty()) {
                SecondaryRoundIconButton(
                    label = s.commonMore,
                    icon = TmIcons.MoreVert,
                    onClick = onMore,
                    modifier = Modifier.focusRequester(moreFocus).testTag(PRIORITY_ACTION_TAG_PREFIX + "more-overflow"),
                )
            }
        }
    }
}

/**
 * Whether an upright page draws [PortraitActionRow]: a phone or a tablet, and not the desktop,
 * whose tall window keeps the bar under Play. [LocalUprightRowOverride] lets a desktop test see
 * the phone's page.
 */
@Composable
internal fun uprightRowHere(): Boolean =
    LocalUprightRowOverride.current ?: (com.tmplayer.ui.components.deviceForm() != com.tmplayer.data.DeviceForm.Desktop)

internal val LocalUprightRowOverride = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/** Between Play and each round button of the upright row. */
internal val PORTRAIT_GAP = 8.dp

/** Hands focus back to [target] one frame after the sheet that [open] stands for has closed. */
@Composable
internal fun MoreFocusReturn(open: Boolean, target: FocusRequester) {
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) {
            wasOpen = true
        } else if (wasOpen) {
            wasOpen = false
            requestFocusWhenReady(target)
        }
    }
}

/** Asks for focus on [target] once it is on screen: a window of its own (a dialog) takes a few frames to attach it. */
internal suspend fun requestFocusWhenReady(target: FocusRequester) {
    repeat(FOCUS_ATTACH_FRAMES) {
        androidx.compose.runtime.withFrameNanos { }
        if (runCatching { target.requestFocus() }.isSuccess) return
    }
}

private const val FOCUS_ATTACH_FRAMES = 12
