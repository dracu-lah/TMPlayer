package com.tmplayer.ui.browse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderNames
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotion

/*
 * The square tiles of Home's My channels and Folders rows, the same on every device: a rounded
 * square, so neither reads as a row of people, over its name in two lines.
 */

/** The shape of a tile's picture, the corner every card has. */
val HomeTileShape = RoundedCornerShape(Corner.Medium)

/** A channel in My channels: its picture over its name. The caller adds the press and the hold. */
@Composable
fun HomeChannelTile(chat: ChatSummary, width: Dp, modifier: Modifier = Modifier, focused: State<Boolean>? = null, press: State<Float>? = null) {
    HomeSquareTile(chat.title, width, modifier, focused, press) { art, _ ->
        ChatAvatar(ChatBrief(chat.id, chat.title, chat.kind, chat.photoFileId, chat.miniThumbnail), art, shape = HomeTileShape)
    }
}

/** A Telegram folder: its emoji, or its icon's glyph, over its name. The caller adds the press and the hold. */
@Composable
fun HomeFolderTile(folder: ChatFolderSummary, width: Dp, modifier: Modifier = Modifier, focused: State<Boolean>? = null, press: State<Float>? = null) {
    val (emoji, name) = FolderNames.split(folder.title)
    HomeSquareTile(name, width, modifier, focused, press) { art, on ->
        // Under the remote a folder's dark square is lifted too: the grow alone read weak from the sofa.
        val ground = if (on) lerp(Tone.surface, Tone.text, FOLDER_FOCUS_LIFT) else Tone.surface
        Box(Modifier.size(art).clip(HomeTileShape).background(ground), contentAlignment = Alignment.Center) {
            if (emoji != null) {
                // A mark sized to its square, not text to read larger.
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                    Text(emoji, fontSize = (art.value * 0.4f).sp, maxLines = 1)
                }
            } else {
                Icon(folderIcon(folder.icon), contentDescription = null, tint = Tone.text, modifier = Modifier.size(art * 0.4f))
            }
        }
    }
}

/**
 * @param focused a television's focus on this tile, or null elsewhere. There the focused tile
 *   grows ([Motion.TileGrow]) with no outline, and says which it is by its name too: full ink and
 *   bold where the others are quiet. With motion off it stands grown at once.
 */
@Composable
private fun HomeSquareTile(name: String, width: Dp, modifier: Modifier, focused: State<Boolean>?, press: State<Float>?, art: @Composable (Dp, Boolean) -> Unit) {
    val on = focused?.value == true
    val grown = if (focused == null) {
        null
    } else {
        animateFloatAsState(if (on) Motion.TileGrow else 1f, Motion.focus(on, rememberMotion()), label = "homeTileGrow")
    }
    Column(
        // The grow and the press in one layer ([rememberPressSink]).
        (if (grown == null && press == null) Modifier else Modifier.graphicsLayer {
            val scale = (grown?.value ?: 1f) * (press?.value ?: 1f)
            scaleX = scale
            scaleY = scale
        }).then(modifier).width(width).padding(HomeTileInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        art(width - HomeTileInset * 2, on)
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = if (focused == null || on) Tone.text else Tone.muted,
            fontWeight = if (on) FontWeight.Bold else null,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** How far a focused folder tile's ground moves from the surface towards the text colour. */
private const val FOLDER_FOCUS_LIFT = 0.18f

/** A tile's own padding round its picture: the room it grows into beside its neighbours. */
val HomeTileInset = 8.dp
