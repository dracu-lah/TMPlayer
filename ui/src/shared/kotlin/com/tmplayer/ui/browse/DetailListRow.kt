package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.WatchPoint
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.FormatBadge
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.StarRating
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/*
 * The "Details" layout's row (user, 2026-12-06: videos shown with their details like other OTT
 * platforms), shared by the phone, the television and the desktop: a 2:3 poster at a fixed width,
 * the title, a line of year, length, age rating and genres with the score, the first lines of the
 * story, badges (quality, size, copies, where playback stopped) and a Play button, all without
 * opening the page. The poster grid stays the default; this is the optional list view of Plex and
 * Jellyfin. The component draws and says; what a press does belongs to the caller, through
 * [DetailListRow]'s `body` and `playModifier`, so each platform keeps its own focus and click rules.
 */

/** The row's measures: a phone's, and the larger one a television and a desktop have room for. */
object DetailRowSpec {
    /** The poster's fixed width, so no row shifts while its picture loads. */
    val PosterWidthPhone = 72.dp
    val PosterWidthLarge = 96.dp

    /** A phone at a font scale from [BIG_FONT]: a narrower poster, so the words keep their room. */
    val PosterWidthBigFont = 56.dp
    const val BIG_FONT = 1.5f

    /** The story's lines: two on a phone, three where there is room. */
    const val STORY_LINES_PHONE = 2
    const val STORY_LINES_LARGE = 3

    /** The Play button's size: a finger's 48 dp on a phone, the same on a remote's focus ring. */
    val PlaySize = 48.dp

    /** The disc drawn inside the touch target. */
    val PlayDisc = 40.dp
}

/**
 * One row. [art] draws the picture into the poster frame it is given (with its own progress line,
 * watched tick and download badge, as the grid's tile does); [body] is the caller's press and focus
 * behaviour for everything but the Play button, [onPlay] and [playModifier] the button's. The Play
 * button is a sibling of the body, so a remote's Right from the body lands on it and Left comes
 * back. [onPlay] null leaves the button out (a video that cannot play yet).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailListRow(
    facts: DetailRowFacts,
    art: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    body: Modifier = Modifier,
    onPlay: (() -> Unit)? = null,
    playModifier: Modifier = Modifier,
    large: Boolean = !isTouch(),
    /** The row's fill and edge when it is ticked in a selection. */
    selected: Boolean = false,
) {
    val s = LocalStrings.current
    val shape = RoundedCornerShape(Corner.Medium)
    val touch = isTouch()
    // At a very large font the words need the room: a smaller poster, and the score above the line.
    val bigFont = LocalDensity.current.fontScale >= DetailRowSpec.BIG_FONT
    val poster = if (large) DetailRowSpec.PosterWidthLarge else if (bigFont) DetailRowSpec.PosterWidthBigFont else DetailRowSpec.PosterWidthPhone
    val storyLines = if (large) DetailRowSpec.STORY_LINES_LARGE else DetailRowSpec.STORY_LINES_PHONE
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Tone.accent.copy(alpha = if (touch) 0.14f else 0.12f).compositeOver(Tone.surface) else Tone.surface)
            // A touch row's tone and its picture's mark say it; a television's edge reads from the sofa.
            .border(if (selected && !touch) 2.dp else 1.dp, if (selected && !touch) Tone.accent else Tone.outline, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            body
                .weight(1f)
                // One spoken label for the whole row: the name, the year, the quality, the size, where it stopped.
                .semantics(mergeDescendants = true) { contentDescription = facts.spoken }
                .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = if (onPlay == null) 10.dp else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (large) 16.dp else 12.dp),
        ) {
            Box(
                Modifier
                    .width(poster)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(Corner.Small))
                    // The picture's own colour behind it, so the frame holds its shape while it loads.
                    .background(Tone.surfaceHigh),
            ) {
                // The row's frame is 2:3 whatever Card shape says: a landscape card drawn into it was
                // a cropped wide picture with the name over it.
                CompositionLocalProvider(com.tmplayer.ui.components.LocalLandscapeCards provides false) { art(Modifier.fillMaxSize()) }
            }
            DetailRowText(facts, large, storyLines, bigFont, Modifier.weight(1f))
        }
        if (onPlay != null) {
            val label = s.gridRowPlay(title = facts.title)
            Box(
                playModifier
                    .padding(end = 6.dp)
                    .size(DetailRowSpec.PlaySize)
                    .clip(CircleShape)
                    .semantics { role = Role.Button; contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(DetailRowSpec.PlayDisc).clip(CircleShape).background(Tone.accent), contentAlignment = Alignment.Center) {
                    Icon(TmIcons.PlaySolid, contentDescription = null, tint = Tone.onAccent, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailRowText(facts: DetailRowFacts, large: Boolean, storyLines: Int, bigFont: Boolean, modifier: Modifier) {
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            facts.title,
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            color = Tone.text,
            maxLines = if (large) 3 else 2,
            overflow = TextOverflow.Ellipsis,
        )
        val info = facts.infoLine
        if (facts.score != null || info.isNotEmpty()) {
            @Composable
            fun score() {
                // The score is in the row's spoken label already.
                facts.score?.let { StarRating(it, Modifier.clearAndSetSemantics { }) }
            }

            @Composable
            fun line(modifier: Modifier) {
                if (info.isNotEmpty()) {
                    Text(
                        info,
                        style = MaterialTheme.typography.labelMedium,
                        color = Tone.muted,
                        maxLines = if (bigFont) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = modifier,
                    )
                }
            }
            if (bigFont) {
                score()
                line(Modifier)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    score()
                    line(Modifier.weight(1f, fill = false))
                }
            }
        }
        when {
            facts.story != null -> Text(
                facts.story,
                style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                maxLines = if (bigFont) storyLines + 1 else storyLines,
                overflow = TextOverflow.Ellipsis,
            )
            // The provider's words are on their way: their room is held, so the row does not jump when they land.
            facts.pending -> StoryPlaceholder(storyLines)
        }
        val chips = facts.quality != null || facts.size != null || facts.versions != null || facts.progressText != null
        if (chips) {
            FlowRow(
                Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                facts.quality?.let { FormatBadge(it) }
                facts.size?.let { RowChip(it) }
                facts.versions?.let { RowChip(it) }
                facts.progressText?.let { RowChip(it, accent = !facts.watched) }
            }
        }
    }
}

/** Two quiet bars where the story will be, the height of [lines] lines of body text, no words. */
@Composable
private fun StoryPlaceholder(lines: Int) {
    val bar = Tone.surfaceHigh
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(lines.coerceIn(1, 3)) { index ->
            Spacer(
                Modifier
                    .fillMaxWidth(if (index == lines - 1) 0.6f else 1f)
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(bar),
            )
        }
    }
}

/** A plain pill for a fact that is not a format tag: the size, the copies, where playback stopped. */
@Composable
private fun RowChip(text: String, accent: Boolean = false) {
    val tone = if (accent) Tone.accent else Tone.muted
    val shape = RoundedCornerShape(Corner.ExtraSmall)
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = tone,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .border(1.dp, tone.copy(alpha = if (accent) 0.6f else 0.35f), shape)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

// ---- what the row knows -------------------------------------------------------------------

/**
 * The facts of a video's row, drawn from what the card already knows plus the provider's answer
 * when posters and details are on and the title matched. [pending] holds the story's room while
 * the answer is on its way. Never fetches more than the detail page does: the extras (genres,
 * length, score) come from this device's memory and disk first, and are asked of the provider
 * only once the row has stayed on screen for a moment ([RowExtras]).
 */
@Composable
fun rememberDetailRowFacts(
    item: MediaItem,
    title: String,
    watched: WatchPoint?,
    finished: Boolean,
): DetailRowFacts {
    val s = LocalStrings.current
    val state = com.tmplayer.ui.online.rememberMetaState(item, showOnly = false)
    val meta = state.value
    val extras = rememberRowExtras(meta)
    val score = com.tmplayer.ui.online.rememberCardScore(meta)
    return remember(item, title, watched, finished, s, meta, extras, score, state.pending) {
        DetailRowFacts.of(item, title, watched, finished, s, meta, extras, score, pending = state.pending)
    }
}

/** A show's row facts: the show's own words (matched on its newest episode, as its card's picture is). */
@Composable
fun rememberShowRowFacts(
    cover: MediaItem,
    title: String,
    summary: String,
    watched: Int,
    total: Int,
    finished: Boolean,
): DetailRowFacts {
    val s = LocalStrings.current
    val state = com.tmplayer.ui.online.rememberMetaState(cover, showOnly = true)
    val meta = state.value
    val extras = rememberRowExtras(meta)
    val score = com.tmplayer.ui.online.rememberCardScore(meta)
    return remember(cover, title, summary, watched, total, finished, s, meta, extras, score, state.pending) {
        DetailRowFacts.ofShow(title, summary, watched, total, finished, s, meta, extras, score, pending = state.pending)
    }
}

/**
 * The provider's extras for [meta] (genres, length, score), without a request per row: memory
 * first, then the disk, and from the provider only after the row stayed on screen for
 * [RowExtras.SETTLE_MS], two requests at a time for the whole list. Null for none, and for lookups off.
 */
@Composable
fun rememberRowExtras(meta: MetaInfo?): MetaExtras? {
    val online = OnlineMetadata.current ?: return null
    if (meta == null) return null
    val known = remember(meta) { online.peekExtras(meta) }
    val found by produceState(known, meta) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) { runCatching { online.storedExtras(meta) }.getOrNull() }
        if (value != null) return@produceState
        // A row that scrolled past is cancelled here, before it asks anybody.
        delay(RowExtras.SETTLE_MS)
        value = RowExtras.gate.withPermit { runCatching { online.extras(meta) }.getOrNull() }
    }
    return found
}

/** How the rows ask the provider for their extras: after a rest, and a few at a time. */
object RowExtras {
    const val SETTLE_MS = 500L
    const val AT_ONCE = 2
    internal val gate = Semaphore(AT_ONCE)
}
