package com.tmplayer.ui.browse

import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesProgress
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressable
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusDrawn

/*
 * The "Details" layout on the phone and the television (user, 2026-12-06): a chat's videos as rows
 * with their poster, year, score, genres, story and badges ([DetailListRow]), in the grid's own lazy
 * list so a chat of thousands scrolls the same way. A tap or OK does what the poster tile does
 * (the page first, or play, by Settings), the Play button plays, a long press or a hold of OK is
 * the tile's menu. The row and its Play button are two focus stops side by side, so the remote's
 * Right goes to Play and Left comes back.
 */

/** A video as a detail row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoDetailRow(
    item: MediaItem,
    watched: WatchPoint?,
    finished: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    /** Ticked, unticked, or null outside a selection (see [MediaCard]). */
    selected: Boolean? = null,
    /** A phone's menu where [onLongClick] starts selecting ([com.tmplayer.ui.components.pickPress]). */
    onMenu: (() -> Unit)? = null,
) {
    val renamed = com.tmplayer.ui.components.rememberCorrection(item.id)?.title
    val title = remember(item, renamed) { if (SeriesShelf.isFilm(item)) SeriesShelf.posterTitle(item) else SeriesShelf.tileTitle(item) }
    val facts = com.tmplayer.ui.browse.rememberDetailRowFacts(item, title, watched, finished)
    DetailRowFrame(
        facts = facts,
        art = { art ->
            MediaArt(item, watched, art, compact = true, selected = selected, finished = finished, poster = true, thumb = true)
        },
        onClick = onClick,
        onPlay = if (selected == null) onPlay else null,
        onLongClick = onLongClick,
        onFocused = onFocused,
        selected = selected,
        onMenu = onMenu,
        modifier = modifier.warmUpOnIntent(item),
    )
}

/** A show as a detail row: its seasons and how far through, the show's story; Play carries on with the next episode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeriesDetailRow(
    series: Series,
    progress: SeriesProgress,
    fresh: Boolean,
    onClick: () -> Unit,
    onPlay: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    allRead: Boolean = true,
) {
    val summary = com.tmplayer.ui.browse.rememberSeriesCardCounts(series, allRead).line
    val facts = com.tmplayer.ui.browse.rememberShowRowFacts(series.cover, series.title, summary, progress.watched, progress.total, progress.finished)
    DetailRowFrame(
        facts = facts,
        art = { art -> SeriesArt(series, progress, art, compact = true, poster = true, fresh = fresh, clip = false, allRead = allRead) },
        onClick = onClick,
        onPlay = onPlay,
        onLongClick = onLongClick,
        onFocused = onFocused,
        selected = null,
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRowFrame(
    facts: DetailRowFacts,
    art: @Composable (Modifier) -> Unit,
    onClick: () -> Unit,
    onPlay: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onFocused: (() -> Unit)?,
    selected: Boolean?,
    modifier: Modifier,
    onMenu: (() -> Unit)? = null,
) {
    val touch = isTouch()
    val bodyInteractions = remember { MutableInteractionSource() }
    val playInteractions = remember { MutableInteractionSource() }
    val bodyFocus = bodyInteractions.collectIsFocusedAsState()
    val playFocus = playInteractions.collectIsFocusedAsState()
    val latest = rememberUpdatedState(onFocused)
    if (onFocused != null) {
        LaunchedEffect(bodyFocus) { snapshotFlow { bodyFocus.value }.collect { if (it) latest.value?.invoke() } }
    }
    val shape = RoundedCornerShape(Corner.Medium)
    val body = if (touch) {
        Modifier.longPressable(onClick, onLongClick, onMenu, selected)
    } else {
        // The remote's row: OK opens, a hold of OK is the menu; the ring is drawn only on the focused one.
        Modifier.tvPressScale(bodyInteractions).holdOrPress(bodyInteractions, onClick, onLongClick).focusDrawn(bodyFocus, Tone.accent, shape, fill = Tone.surfaceHigh)
    }
    val play = if (touch) {
        // no-press: touch row: the ripple is the recipe
        Modifier.clickable(role = Role.Button) { onPlay?.invoke() }
    } else {
        Modifier.pressScale(playInteractions).pressable(playInteractions, { onPlay?.invoke() }).focusDrawn(playFocus, Tone.accent, CircleShape)
    }
    DetailListRow(
        facts = facts,
        art = art,
        // The caller's focus and paging marks go on the body, the stop the remote lands on.
        body = modifier.then(body),
        onPlay = onPlay,
        playModifier = play,
        large = !touch,
        selected = selected == true,
    )
}
