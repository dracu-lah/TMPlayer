package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons

/**
 * What the detail page's one row holds after Play, in the row's order: Download, Trailer, Watch
 * later, Watched and More. Everything else (Episodes, Share, Add to list, Open in chat, Fix match,
 * Only mine, Keep next, Download season, File info) is a line of the More sheet, so each action stays
 * one step away on a touch screen, a keyboard and a remote. Every form factor draws this order:
 * [TvActionRow] on a television, [OneActionRow] everywhere else.
 */
internal class ActionBarModel(
    /** Null when the page has no download to offer, as for each of the next four. */
    val download: DetailRow?,
    /** Cancel, beside [download] while that is a held download's Resume; else null, [download] being it. */
    val cancel: DetailRow?,
    /** May be a held place (`placeholder`) while the extras are on their way. */
    val trailer: DetailRow?,
    val watchLater: DetailRow?,
    val watched: DetailRow?,
    /** The More sheet's lines. */
    val more: List<DetailRow>,
    /** Whether the row ends in More. */
    val hasMore: Boolean,
)

/**
 * Sorts [rows] (Play first, then the page's actions) into the row and the More sheet. [episodes]
 * and [trailer] are the page's own rows for those two when it has them.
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
    // Start over is the resume line's, so More does not repeat it.
    val startOver = rest.firstOrNull { it.action == DetailAction.StartOver }
    val used = listOfNotNull(download, cancel, watchLater, watched, share, startOver)
    val more = listOfNotNull(episodes, share) + rest.filter { it !in used }
    return ActionBarModel(download, cancel, trailer, watchLater, watched, more, hasMore = more.isNotEmpty() || !unmatched)
}

internal val DOWNLOAD_ACTIONS = setOf(
    DetailAction.Download,
    DetailAction.SaveToDownloads,
    DetailAction.InDownloads,
    DetailAction.ResumeDownload,
    DetailAction.CancelDownload,
)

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
 * The one row of every page that is not a television's ([TvActionRow] is its own): Play, Download,
 * Trailer, Watch later, Watched and More, all one [height] and one gap apart.
 *
 * [spread] is the upright phone and tablet. A phone's (narrower than [PHONE_ROW_BELOW]) is two
 * rows: Play and Download side by side with their words, or one under the other where the words do
 * not fit, then the round buttons centred; with no Download, Play takes the width. A tablet's is one
 * row where Play takes what is left beside round buttons. Elsewhere (a phone on its side, a wide
 * window, the desktop) Play is as wide as its words, and the buttons wear their word as well where
 * all of them fit.
 *
 * Where the row does not fit (a narrow phone, a long translation, a large system font), it first
 * closes the gaps, narrows Play's sides ([LocalSqueezedPill]), then says [playShort]; only then does Watched leave, then Watch later, and they
 * lead More ([onDropped] is told which). Download (Resume and Cancel of a held one) and Trailer never leave. A last resort keeps
 * Play's triangle alone, named to a screen reader.
 */
@Composable
internal fun OneActionRow(
    playLabel: String,
    playShort: String,
    download: DetailRow?,
    trailer: DetailRow?,
    watchLater: DetailRow?,
    watched: DetailRow?,
    moreAlways: Boolean,
    moreFocus: FocusRequester,
    onDropped: (List<DetailRow>) -> Unit,
    onMore: () -> Unit,
    spread: Boolean,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.Start,
    height: Dp = HERO_COMPACT_HEIGHT,
    /** Put on the Download button. */
    downloadModifier: Modifier = Modifier,
    /** Cancel, beside a held download's Resume. */
    cancel: DetailRow? = null,
    /** The word on a phone's Download where it is not the video's own ("Download season"). */
    downloadName: String? = null,
    /** Every word that Download can come to wear, so the rows do not move as its state changes. */
    downloadNames: List<String>? = null,
    play: @Composable (Modifier, String) -> Unit,
) {
    val s = LocalStrings.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    fun textWidth(word: String): Dp {
        val capped = Density(density.density, density.fontScale.coerceAtMost(ROUND_CAPTION_MAX_SCALE))
        val px = measurer.measure(word, style, maxLines = 1, softWrap = false, density = capped).size.width
        return with(density) { (px + 1).toDp() }
    }
    val fullNeeds = compactHeroPillWidth(playLabel)
    val shortNeeds = compactHeroPillWidth(playShort)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        var later = watchLater
        var seen = watched
        var gap = if (spread) PORTRAIT_GAP else WIDE_GAP
        var label = playLabel
        var needs = fullNeeds
        var squeeze = 0.dp
        fun dropped() = listOfNotNull(watchLater.takeIf { later == null }, watched.takeIf { seen == null })
        fun shown() = listOfNotNull(download, cancel, trailer, later, seen)
        fun more() = moreAlways || dropped().isNotEmpty()
        fun fits(): Boolean = needs + (height + gap) * (shown().size + if (more()) 1 else 0) <= maxWidth
        // Words only where every button and Play have room for theirs.
        fun wordsOf(row: DetailRow): Dp = textWidth(wordOf(row, s)) + WORD_PILL_CHROME

        @Composable
        fun action(row: DetailRow, size: Modifier, placeWidth: Dp, word: String?) {
            val slot = if (row === trailer) "trailer" else if (row === cancel) CANCEL_BESIDE else slotOf(row)
            androidx.compose.runtime.key(slot) {
                if (row.placeholder) {
                    TvActionPlace(placeWidth, height)
                } else {
                    SecondaryRoundIconButton(
                        label = row.label,
                        icon = row.roundIcon,
                        onClick = row.onSelect,
                        modifier = (if (row === download) downloadModifier else Modifier)
                            .then(size)
                            .testTag(PRIORITY_ACTION_TAG_PREFIX + slot),
                        detail = row.detail,
                        progress = row.progress,
                        enabled = row.enabled,
                        on = row.on,
                        caption = word,
                        toggles = togglesOn(row.action),
                        // Only the phone's: the wider rows keep theirs as it was.
                        alongPill = spread,
                    )
                }
            }
        }

        @Composable
        fun moreButton(size: Modifier, word: String?) {
            SecondaryRoundIconButton(
                label = s.commonMore,
                icon = TmIcons.MoreVert,
                onClick = onMore,
                modifier = size.focusRequester(moreFocus).testTag(PRIORITY_ACTION_TAG_PREFIX + "more-overflow"),
                caption = word,
            )
        }

        if (spread && maxWidth < PHONE_ROW_BELOW) {
            fun rounds() = listOfNotNull(cancel, trailer, later, seen)
            fun roundsFit(): Boolean {
                val count = rounds().size + if (more()) 1 else 0
                return height * count + gap * (count - 1).coerceAtLeast(0) <= maxWidth
            }
            if (!roundsFit()) gap = TIGHT_GAP
            if (!roundsFit()) seen = null
            if (!roundsFit()) later = null
            val gone = dropped()
            SideEffect { onDropped(gone) }
            val half = (maxWidth - PORTRAIT_GAP) / 2
            val names = downloadNames
                ?: listOf(s.detailRoundDownload, s.detailRoundSave, s.detailRoundDownloaded, s.commonCancel, s.commonResume)
            val beside = download != null && fullNeeds <= half &&
                names.all { textWidth(it) + WORD_PILL_CHROME <= half }
            val word = download?.let { row ->
                if ((row.progress ?: 0f) > 0f) wordOf(row, s) else downloadName ?: wordOf(row, s)
            }
            val words = if (fullNeeds <= maxWidth) playLabel else playShort
            Column(
                modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PORTRAIT_GAP),
            ) {
                if (beside && download != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PORTRAIT_GAP)) {
                        play(Modifier.weight(1f).height(height), words)
                        action(download, Modifier.weight(1f).height(height), height, word)
                    }
                } else {
                    play(Modifier.fillMaxWidth(), words)
                    if (download != null) action(download, Modifier.fillMaxWidth().heightIn(min = height), height, word)
                }
                if (rounds().isNotEmpty() || more()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        rounds().forEach { action(it, Modifier.size(height), height, null) }
                        if (more()) moreButton(Modifier.size(height), null)
                    }
                }
            }
            return@BoxWithConstraints
        }
        val worded = !spread &&
            fullNeeds + WIDE_PLAY_EXTRA +
            shown().fold(0.dp) { sum, row -> sum + gap + wordsOf(row) } +
            (if (more()) gap + textWidth(s.commonMore) + WORD_PILL_CHROME else 0.dp) <= maxWidth
        if (!worded) {
            if (!fits()) gap = TIGHT_GAP
            if (!fits()) {
                squeeze = (HERO_COMPACT_SIDE_PAD - HERO_SQUEEZED_SIDE_PAD) * 2
                needs -= squeeze
            }
            if (!fits()) {
                label = playShort
                needs = shortNeeds - squeeze
            }
            if (!fits()) seen = null
            if (!fits()) later = null
            if (!fits()) label = ""
        }
        val gone = dropped()
        SideEffect { onDropped(gone) }
        Row(
            modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap, align),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Weighted either way, so the buttons are measured first and Play is what gives way.
            val playModifier = Modifier.weight(1f, fill = spread)
            androidx.compose.runtime.CompositionLocalProvider(LocalSqueezedPill provides (squeeze > 0.dp)) {
                play(playModifier, label)
            }
            shown().forEach { row ->
                val size = if (worded) Modifier.width(wordsOf(row)).height(height) else Modifier.size(height)
                action(row, size, if (worded) wordsOf(row) else height, wordOf(row, s).takeIf { worded })
            }
            if (more()) {
                val size = if (worded) Modifier.width(textWidth(s.commonMore) + WORD_PILL_CHROME).height(height) else Modifier.size(height)
                moreButton(size, s.commonMore.takeIf { worded })
            }
        }
    }
}

/** The word a row's button wears where it has room for one. */
private fun wordOf(row: DetailRow, s: com.tmplayer.i18n.Messages): String =
    row.progress?.takeIf { it > 0f }?.let { s.formatter.percent(it.toDouble()) } ?: roundLabel(row, s)

/**
 * Whether an upright page spreads [OneActionRow] across its width: a phone or a tablet, and not the
 * desktop, whose tall window keeps Play as wide as its words. [LocalUprightRowOverride] lets a desktop test see
 * the phone's page.
 */
@Composable
internal fun uprightRowHere(): Boolean =
    LocalUprightRowOverride.current ?: (com.tmplayer.ui.components.deviceForm() != com.tmplayer.data.DeviceForm.Desktop)

internal val LocalUprightRowOverride = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/** A row narrower than this is a phone's: a 600 dp screen, where tablets begin, less the page's 16 dp sides. */
internal val PHONE_ROW_BELOW = 568.dp

/** Between Play and each round button of the upright row, of a wider one, and of a tight one. */
internal val PORTRAIT_GAP = 8.dp
private val WIDE_GAP = 12.dp
private val TIGHT_GAP = 4.dp

/** A button's pill less its word: 16 dp sides, a 22 dp icon and the 8 dp after it. */
private val WORD_PILL_CHROME = 62.dp

/** What a wide page's Play takes over the compact pill's measure: its wider sides and larger words. */
private val WIDE_PLAY_EXTRA = 40.dp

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
