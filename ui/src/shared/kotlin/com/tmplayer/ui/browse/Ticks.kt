package com.tmplayer.ui.browse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotion

/**
 * A show page's multi select, which the platform holds and draws the bar for: an episode's menu
 * starts it with [toggle], and while [active] a tap on an episode ticks instead of playing.
 */
class EpisodeSelection(
    val active: Boolean,
    /** Whether the video is ticked; asked for every copy of an episode. */
    val ticked: (MediaItem) -> Boolean,
    val toggle: (MediaItem) -> Unit,
    /** The videos the list shows, one per line, for Select all. */
    val onListed: (List<MediaItem>) -> Unit,
) {
    /** A tap on a line standing for [copies], which plays [video]: unticks whichever was ticked. */
    fun tap(video: MediaItem, copies: List<MediaItem>) = toggle(copies.firstOrNull(ticked) ?: video)
}

/**
 * Set by [TickedCard] on a touch screen: the card or row is in a selection, and the picture in it
 * ([PickArt]) draws the mark. Null outside a selection.
 */
val LocalTicked = compositionLocalOf<Boolean?> { null }

/** How much of its frame a ticked picture keeps; the rest shows the soft accent round it. */
private const val PICKED_SCALE = 0.89f

/**
 * A picture while videos are ticked on a touch screen. Ticked: it draws in a little, inside its own
 * frame so nothing round it moves, over a soft accent tone, with a filled check at the top start.
 * Not ticked: as it was, with an empty ring there. Null [ticked]: just the picture. Whatever a card
 * draws at its own top start must make way ([ticked] not null).
 */
@Composable
fun PickArt(
    ticked: Boolean?,
    modifier: Modifier = Modifier,
    /** The picture's own corner; a ticked one is a little rounder. */
    corner: Dp = Corner.Medium,
    /** A list row's thumbnail: a smaller mark, nearer the edge. */
    small: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val moves = rememberMotion() == Effects.Full
    val scale = animateFloatAsState(
        if (ticked == true) PICKED_SCALE else 1f,
        if (moves) Motion.standard(Motion.Fast) else snap(),
        label = "picked",
    )
    Box(modifier) {
        if (ticked == true) Box(Modifier.matchParentSize().background(Tone.accent.copy(alpha = 0.26f)))
        // One box in or out of a selection, so ticking never loads the picture again.
        Box(
            Modifier.matchParentSize().graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                clip = ticked == true
                shape = RoundedCornerShape(corner + 4.dp)
            },
        ) {
            CompositionLocalProvider(LocalTicked provides null) { content() }
        }
        if (ticked != null) PickMark(ticked, Modifier.align(Alignment.TopStart).padding(if (small) 3.dp else 6.dp), small)
    }
}

/** The round mark of a selection: a filled check when [ticked], else an empty ring that reads on any picture. */
@Composable
fun PickMark(
    ticked: Boolean,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    description: String = LocalStrings.current.browseBadgeSelected,
) {
    val size = if (small) 20.dp else 24.dp
    if (ticked) {
        Box(
            modifier.size(size).clip(CircleShape).background(Tone.accent).border(1.5.dp, Tone.background, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TmIcons.Check, contentDescription = description, tint = Tone.onAccent, modifier = Modifier.size(size * 0.66f))
        }
    } else {
        // A thin dark line outside the white ring and a light shade inside it, on light posters and dark.
        Box(
            modifier
                .size(size)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.22f))
                .border(1.dp, Color.Black.copy(alpha = 0.45f), CircleShape)
                .padding(1.dp)
                .border(1.5.dp, Color.White, CircleShape),
        )
    }
}

/**
 * A card or row in select mode. On a touch screen the picture inside wears the mark ([PickArt]) and
 * a ticked [row] gets a soft tone behind all of it. On a television or desktop a round tick at its
 * corner and an accent edge, so what is ticked reads across a room whatever the remote stands on.
 * [ticked] null is a card outside select mode, drawn as it is.
 */
@Composable
fun TickedCard(ticked: Boolean?, row: Boolean, content: @Composable () -> Unit) {
    val touch = isTouch()
    if (touch) {
        val tone = if (ticked == true && row) {
            Modifier.clip(RoundedCornerShape(Corner.Medium)).background(Tone.accent.copy(alpha = 0.14f))
        } else {
            Modifier
        }
        Box(tone.then(if (ticked == null) Modifier else Modifier.semantics { selected = ticked })) {
            CompositionLocalProvider(LocalTicked provides ticked) { content() }
        }
        return
    }
    if (ticked == null) {
        content()
        return
    }
    val s = LocalStrings.current
    val shape = RoundedCornerShape(if (row) 12.dp else 16.dp)
    Box(if (ticked) Modifier.border(2.dp, Tone.accent, shape) else Modifier) {
        content()
        val ring = 34.dp
        Box(
            Modifier
                .align(if (row) Alignment.CenterEnd else Alignment.TopEnd)
                .padding(10.dp)
                .size(ring)
                .clip(CircleShape)
                .background(if (ticked) Tone.accent else Color.Black.copy(alpha = 0.55f))
                .border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (ticked) {
                Icon(TmIcons.Check, contentDescription = s.browseBadgeSelected, tint = Tone.onAccent, modifier = Modifier.size(ring * 0.6f))
            }
        }
    }
}
