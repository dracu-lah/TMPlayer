package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.focusRing

/**
 * The shared pieces of the space-saving video list row (History, Lists, Downloads): a small 16:9
 * thumbnail with a [DurationBadge] on its foot, a title of up to two lines, one line of facts
 * ([compactRowMeta]) and a trailing [RowMoreButton] that holds every action the row used to carry
 * as buttons. A phone draws the thumbnail [COMPACT_THUMB_TOUCH] wide, a television and the
 * desktop [COMPACT_THUMB_LARGE]: no tall portrait picture, no file name line, no format chips.
 */
val COMPACT_THUMB_TOUCH: Dp = 112.dp
val COMPACT_THUMB_LARGE: Dp = 160.dp

/** The facts of a row on one line: its non-blank parts joined by the middle dot ("Film Club  ·  1.4 GB"). */
fun compactRowMeta(vararg parts: String?): String =
    parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString("  ·  ")

/** A video's length on the foot of its thumbnail: small, so a 112 dp picture keeps its picture. */
@Composable
fun DurationBadge(text: String, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        maxLines = 1,
        modifier = modifier
            .background(TileBadgeFill, CircleShape)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * The three dots at a row's end. [onClick] opens the row's menu (a dropdown, or the hold menu the
 * row already has). Focusable with a ring, so a remote's Right and a keyboard's Tab reach it.
 */
@Composable
fun RowMoreButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = LocalStrings.current.commonMoreOptions
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    IconTip(label) {
        PressIconButton(
            onClick = onClick,
            interactionSource = interactions,
            modifier = modifier.size(48.dp).focusRing(focused, CircleShape, com.tmplayer.ui.theme.Tone.accent),
        ) {
            Icon(TmIcons.MoreVert, contentDescription = label, tint = com.tmplayer.ui.theme.Tone.muted)
        }
    }
}
