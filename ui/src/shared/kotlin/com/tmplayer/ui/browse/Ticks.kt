package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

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
 * A History card in select mode: a round tick at its corner, filled when [ticked], and an accent
 * edge, so what is ticked reads across a room whatever the remote stands on. [ticked] null is a
 * card outside select mode, drawn as it is.
 */
@Composable
fun TickedCard(ticked: Boolean?, row: Boolean, content: @Composable () -> Unit) {
    if (ticked == null) {
        content()
        return
    }
    val s = LocalStrings.current
    val shape = RoundedCornerShape(if (row) 12.dp else 16.dp)
    Box(if (ticked) Modifier.border(2.dp, Tone.accent, shape) else Modifier) {
        content()
        val ring = if (isTouch()) 26.dp else 34.dp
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
