package com.tmplayer.ui.browse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderNames
import com.tmplayer.ui.components.FolderMarkArt
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing
import com.tmplayer.ui.theme.rememberMotion

/*
 * The square tiles of Home's My channels and Folders rows, the same on every device: a rounded
 * square, so neither reads as a row of people, over its name in two lines.
 */

/** The shape of a tile's picture, the corner every card has. */
val HomeTileShape = RoundedCornerShape(Corner.Medium)

/**
 * A channel in My channels: its picture over its name. The caller adds the press and the hold.
 *
 * @param quietFor how long ago a key or a touch was last heard, in milliseconds: the big photo is
 *   not asked for while a remote's key is held.
 */
@Composable
fun HomeChannelTile(
    chat: ChatSummary,
    width: Dp,
    modifier: Modifier = Modifier,
    focused: State<Boolean>? = null,
    press: State<Float>? = null,
    quietFor: () -> Long = { Long.MAX_VALUE },
) {
    HomeSquareTile(chat.title, width, modifier, focused, press) { art, _ ->
        val sharper = rememberSharpChatPhoto(chat.bigPhotoFileId, with(LocalDensity.current) { art.roundToPx() }, quietFor)
        ChatAvatar(ChatBrief(chat.id, chat.title, chat.kind, chat.photoFileId, chat.miniThumbnail), art, shape = HomeTileShape, sharper = sharper)
    }
}

/** A Telegram folder: its [mark] ([com.tmplayer.data.FolderMarks]) over its name. The caller adds the press and the hold. */
@Composable
fun HomeFolderTile(folder: ChatFolderSummary, mark: FolderMark, width: Dp, modifier: Modifier = Modifier, focused: State<Boolean>? = null, press: State<Float>? = null) {
    val (_, name) = FolderNames.split(folder.title)
    HomeSquareTile(name, width, modifier, focused, press) { art, lit ->
        // Under the remote the tile's dim colour lights up: no outline, and it reads from the sofa.
        FolderMarkArt(mark, art, HomeTileShape, lit = lit)
    }
}

/**
 * @param focused a television's focus on this tile, or null elsewhere. There the focused tile
 *   grows ([Motion.TileGrow]) with no outline, and says which it is by its name too: full ink and
 *   bold where the others are quiet. With motion off it stands grown at once.
 */
@Composable
private fun HomeSquareTile(name: String, width: Dp, modifier: Modifier, focused: State<Boolean>?, press: State<Float>?, art: @Composable (Dp, () -> Float) -> Unit) {
    val on = focused?.value == true
    val grown = if (focused == null) {
        null
    } else {
        animateFloatAsState(if (on) Motion.TileGrow else 1f, Motion.focus(on, rememberMotion()), label = "homeTileGrow")
    }
    Column(
        // The grow and the press in one layer ([rememberPressSink]).
        (if (grown == null && press == null) Modifier else Modifier.graphicsLayer {
            val scale = (if (Motion.still) 1f else grown?.value ?: 1f) * (press?.value ?: 1f)
            scaleX = scale
            scaleY = scale
        }).then(modifier).width(width).padding(HomeTileInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Where nothing grows ([Motion.still]) a ring says where the remote is, on the channel's photo too.
        Box(if (Motion.still) Modifier.focusRing(on, HomeTileShape) else Modifier) {
            // How far lit: the same float that grows the tile.
            art(width - HomeTileInset * 2) { grown?.let { ((it.value - 1f) / (Motion.TileGrow - 1f)).coerceIn(0f, 1f) } ?: 0f }
        }
        com.tmplayer.ui.components.WholeWordsText(
            name,
            width = width - HomeTileInset * 2,
            style = MaterialTheme.typography.labelLarge,
            color = if (focused == null || on) Tone.text else Tone.muted,
            fontWeight = if (on) FontWeight.Bold else null,
            minLines = 2,
        )
    }
}

/** A tile's own padding round its picture: the room it grows into beside its neighbours. */
val HomeTileInset = 8.dp
