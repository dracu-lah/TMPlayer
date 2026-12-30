package com.tmplayer.ui.browse

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.TrailerIcon
import com.tmplayer.ui.theme.Tone

/** Whether a page is a television's, with its one row of actions ([TvActionRow]). */
@Composable
internal fun tvRowHere(): Boolean =
    LocalTvRowOverride.current ?: (com.tmplayer.ui.components.deviceForm() == com.tmplayer.data.DeviceForm.Tv)

internal val LocalTvRowOverride = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/** One button of [TvActionRow] after Play. */
private class TvAction(
    val key: Any,
    val word: String,
    val row: DetailRow?,
    /** Every word the button can come to wear, so its width never changes under the remote. */
    val words: List<String>,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val onClick: () -> Unit,
)

/**
 * The television's one row: Play, Download, Trailer, Watch later, Watched and More, pills of one
 * height with an icon and a word. Where the words do not all fit, the pills first narrow their sides
 * and gaps; where they still do not (a large font, a long language)
 * they leave Watched first, then Watch later, Download, Trailer and More; a button without its word
 * is round and names itself under it while focused, in a line that is held for it. Only if the
 * rounds still do not fit do Watched and then Watch later go to More ([onDropped] is told which).
 * Left and Right walk the row and stop at its ends; coming back into it lands on the button left.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvActionRow(
    playLabel: String,
    download: DetailRow?,
    trailer: DetailRow?,
    watchLater: DetailRow?,
    watched: DetailRow?,
    moreAlways: Boolean,
    playFocus: FocusRequester?,
    moreFocus: FocusRequester,
    onDropped: (List<DetailRow>) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    /** Cancel, beside a held download's Resume. */
    cancel: DetailRow? = null,
    /** Put on each button after Play. */
    itemModifier: Modifier = Modifier,
    play: @Composable () -> Unit,
) {
    val s = LocalStrings.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
    fun textWidth(word: String): Dp {
        val capped = Density(density.density, density.fontScale.coerceAtMost(ROUND_CAPTION_MAX_SCALE))
        val px = measurer.measure(word, style, maxLines = 1, softWrap = false, density = capped).size.width
        return with(density) { (px + 1).toDp() }
    }
    fun action(key: Any, row: DetailRow, words: List<String> = emptyList()): TvAction {
        val save = row.action == DetailAction.AddWatchLater || row.action == DetailAction.RemoveWatchLater
        val word = row.progress?.takeIf { it > 0f }?.let { s.formatter.percent(it.toDouble()) } ?: roundLabel(row, s)
        return TvAction(key, word, row, words + word, row.roundIcon, row.onSelect)
    }
    val downloadWords = listOf(s.detailRoundDownload, s.detailRoundDownloaded, s.commonCancel, s.commonResume)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        var later = watchLater
        var seen = watched
        fun dropped() = listOfNotNull(watchLater.takeIf { later == null }, watched.takeIf { seen == null })
        fun items() = listOfNotNull(
            download?.let { action(DetailAction.Download, it, downloadWords) },
            cancel?.let { action(CANCEL_BESIDE, it) },
            trailer?.let { TvAction("trailer", s.detailRoundTrailer, it, listOf(s.detailRoundTrailer), TrailerIcon, it.onSelect) },
            later?.let { action(DetailAction.AddWatchLater, it) },
            seen?.let { action(DetailAction.MarkWatched, it) },
            TvAction("more-overflow", s.commonMore, null, listOf(s.commonMore), TmIcons.MoreVert, onMore)
                .takeIf { moreAlways || dropped().isNotEmpty() },
        )
        // "Play again" alone once turned Watched into a bare circle: sides and gaps give way before a word does.
        var squeeze = false
        fun gap() = if (squeeze) TV_ROW_GAP_SQUEEZED else TV_ROW_GAP
        fun wide(item: TvAction) = item.words.maxOf(::textWidth) + if (squeeze) TV_PILL_CHROME - 8.dp else TV_PILL_CHROME
        // Play as [HeroPill] draws it in this row: its icon, its word and its sides.
        fun playNeeds() = textWidth(playLabel) + TV_PILL_CHROME + if (squeeze) -8.dp else 8.dp
        fun total(all: List<TvAction>, rounds: Set<Any>): Dp {
            var sum = playNeeds()
            all.forEach { sum += gap() + if (it.key in rounds) HERO_COMPACT_HEIGHT else wide(it) }
            return sum
        }
        val rounds = HashSet<Any>()
        squeeze = total(items(), rounds) > maxWidth
        for (key in listOf<Any>(DetailAction.MarkWatched, DetailAction.AddWatchLater, CANCEL_BESIDE, DetailAction.Download, "trailer", "more-overflow")) {
            if (total(items(), rounds) <= maxWidth) break
            rounds += key
        }
        if (total(items(), rounds) > maxWidth) seen = null
        if (total(items(), rounds) > maxWidth) later = null
        val shown = items()
        val gone = dropped()
        SideEffect { onDropped(gone) }
        val named = shown.any { it.key in rounds }
        val nameStyle = MaterialTheme.typography.labelMedium
        // The line under a round button, held whether or not one is focused.
        val nameLine = if (named) lineHeightOf(nameStyle) else 0.dp
        androidx.compose.runtime.CompositionLocalProvider(LocalSqueezedPill provides squeeze) {
        Row(
            modifier
                .focusProperties {
                    exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusRestorer(playFocus ?: FocusRequester.Default)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(gap()),
            verticalAlignment = Alignment.Top,
        ) {
            // One height for all, however tall a script's letters are.
            Box(Modifier.height(HERO_COMPACT_HEIGHT), propagateMinConstraints = true) { play() }
            shown.forEach { item ->
                key(item.key) {
                    val round = item.key in rounds
                    val width = if (round) HERO_COMPACT_HEIGHT else wide(item)
                    if (item.row?.placeholder == true) {
                        TvActionPlace(width, HERO_COMPACT_HEIGHT)
                    } else {
                        var focused by remember { mutableStateOf(false) }
                        Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
                            val row = item.row
                            SecondaryRoundIconButton(
                                label = if (item.key == "trailer") s.metadataTrailer else row?.label ?: s.commonMore,
                                icon = item.icon,
                                onClick = item.onClick,
                                modifier = itemModifier
                                    .width(width)
                                    .height(HERO_COMPACT_HEIGHT)
                                    .then(if (row == null) Modifier.focusRequester(moreFocus) else Modifier)
                                    .onFocusChanged { focused = it.hasFocus }
                                    .testTag(PRIORITY_ACTION_TAG_PREFIX + item.key),
                                detail = row?.detail,
                                progress = row?.progress,
                                enabled = row?.enabled ?: true,
                                blocked = row?.blocked,
                                on = row?.on ?: false,
                                caption = item.word.takeIf { !round },
                                captionStyle = style,
                                calmOn = true,
                                toggles = row?.let { togglesOn(it.action) },
                            )
                            if (named) {
                                TvActionName(
                                    (if (item.key == "trailer") s.detailRoundTrailer else item.word).takeIf { round && focused },
                                    nameStyle,
                                    nameLine,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/** The place of a button still on its way, so nothing shifts when it comes. */
@Composable
internal fun TvActionPlace(width: Dp, height: Dp) {
    SkeletonBox(
        rememberShimmer(),
        Modifier.width(width).height(height).clearAndSetSemantics {},
        RoundedCornerShape(height / 2),
    )
}

/** The line under a round button: its [name] while it has the remote. */
@Composable
private fun TvActionName(name: String?, style: androidx.compose.ui.text.TextStyle, height: Dp) {
    Box(Modifier.height(height)) {
        if (name != null) {
            Text(
                name,
                style = style,
                color = Tone.text,
                maxLines = 1,
                softWrap = false,
                // Wider than its button where it must be, without moving a neighbour.
                modifier = Modifier.wrapContentWidth(unbounded = true).clearAndSetSemantics {},
            )
        }
    }
}

/** The television facts line's badges at their own height, not the 28 dp a phone's row keeps. */
@Composable
internal fun tvBadgeHeight(): Dp = lineHeightOf(MaterialTheme.typography.labelMedium) + 6.dp

/** Between the television row's buttons. */
internal val TV_ROW_GAP = 12.dp

/** [TV_ROW_GAP] where the words would not all fit with it. */
private val TV_ROW_GAP_SQUEEZED = 8.dp

/** A television pill less its word: 16 dp sides, a 22 dp icon and the 8 dp after it. */
private val TV_PILL_CHROME = 62.dp
