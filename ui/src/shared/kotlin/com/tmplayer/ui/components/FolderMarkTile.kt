package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderGlyph
import com.tmplayer.data.FolderHue
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.FolderMarks
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TileHue

/** The marks of [folders] (the whole list Home keeps, never one tile's), worked out once per list and choices. */
@Composable
fun rememberFolderMarks(folders: List<ChatFolderSummary>, choices: Map<Int, FolderMarkChoice>): Map<Int, FolderMark> =
    remember(folders, choices) { FolderMarks.of(folders, choices, ::canDrawEmoji) }

/** [folder]'s mark out of [marks]; one the list left out (Telegram's Unread, say) is marked by itself. */
fun Map<Int, FolderMark>.of(folder: ChatFolderSummary, choices: Map<Int, FolderMarkChoice>): FolderMark =
    get(folder.id) ?: FolderMarks.of(listOf(folder), choices, ::canDrawEmoji).getValue(folder.id)

val FolderHue.tile: TileHue
    get() = when (this) {
        FolderHue.RED -> TileHue.Red
        FolderHue.ORANGE -> TileHue.Orange
        FolderHue.VIOLET -> TileHue.Violet
        FolderHue.GREEN -> TileHue.Green
        FolderHue.CYAN -> TileHue.Cyan
        FolderHue.BLUE -> TileHue.Blue
        FolderHue.PINK -> TileHue.Pink
        FolderHue.SLATE -> TileHue.Slate
    }

val FolderGlyph.vector: ImageVector
    get() = when (this) {
        FolderGlyph.FOLDER -> TmIcons.Folder
        FolderGlyph.VIDEO -> TmIcons.Video
        FolderGlyph.CLAPPER -> TmIcons.Trailer
        FolderGlyph.REEL -> TmIcons.Reel
        FolderGlyph.TV -> TmIcons.Tv
        FolderGlyph.MUSIC -> TmIcons.Music
        FolderGlyph.NEWS -> TmIcons.News
        FolderGlyph.PHONE -> TmIcons.Phone
        FolderGlyph.WORK -> TmIcons.Work
        FolderGlyph.STUDY -> TmIcons.Study
        FolderGlyph.BOOK -> TmIcons.Book
        FolderGlyph.CODE -> TmIcons.Code
        FolderGlyph.MONEY -> TmIcons.Money
        FolderGlyph.GROUP -> TmIcons.Group
        FolderGlyph.KIDS -> TmIcons.Kids
        FolderGlyph.HOME -> TmIcons.Home
        FolderGlyph.HEART -> TmIcons.Favorite
        FolderGlyph.STAR -> TmIcons.StarOutline
        FolderGlyph.SPORT -> TmIcons.Sport
        FolderGlyph.GAME -> TmIcons.Game
        FolderGlyph.TRAVEL -> TmIcons.Travel
        FolderGlyph.FOOD -> TmIcons.Food
        FolderGlyph.NATURE -> TmIcons.Nature
        FolderGlyph.ART -> TmIcons.Palette
        FolderGlyph.IDEA -> TmIcons.Idea
        FolderGlyph.NOTE -> TmIcons.Note
        FolderGlyph.TASKS -> TmIcons.Checklist
        FolderGlyph.CAT -> TmIcons.Cat
        FolderGlyph.CROWN -> TmIcons.Crown
        FolderGlyph.MASK -> TmIcons.Mask
        FolderGlyph.PARTY -> TmIcons.Party
        FolderGlyph.GUITAR -> TmIcons.Guitar
        FolderGlyph.LIKE -> TmIcons.Like
        FolderGlyph.CHART -> TmIcons.Chart
        FolderGlyph.TAKEOFF -> TmIcons.Takeoff
        FolderGlyph.FLOWER -> TmIcons.Flower
        FolderGlyph.TROPHY -> TmIcons.Trophy
        FolderGlyph.FITNESS -> TmIcons.Fitness
        FolderGlyph.GLOBE -> TmIcons.Language
        FolderGlyph.PLAY -> TmIcons.PlayCircle
        FolderGlyph.CHANNEL -> TmIcons.Channel
        FolderGlyph.PERSON -> TmIcons.Person
        FolderGlyph.BELL -> TmIcons.Bell
        FolderGlyph.UNREAD -> TmIcons.Unread
        FolderGlyph.BOT -> TmIcons.Bot
        FolderGlyph.HEADPHONES -> TmIcons.Audio
        FolderGlyph.CHIP -> TmIcons.Chip
    }

/** The corner of a small mark of [size]. */
private fun markShape(size: Dp): Shape = RoundedCornerShape(
    when {
        size <= 20.dp -> 6.dp
        size <= 24.dp -> 7.dp
        size <= 28.dp -> 8.dp
        size <= 48.dp -> 12.dp
        else -> 16.dp
    },
)

/** A folder's mark small, on a chip or a rail row: flat in its colour, the glyph at 60 %. */
@Composable
fun FolderMarkTile(mark: FolderMark, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(markShape(size)).background(mark.hue.tile.fill).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        MarkGlyph(mark, size * 0.6f, letter = false, emojiSize = size * 0.62f)
    }
}

/** How far the two ends of a tile at rest stand towards black. */
private const val REST_TOP = 0.72f
private const val REST_FOOT = 0.54f

private fun Color.dimmed(to: Float) = Color(red * to, green * to, blue * to, alpha)

/** The two ends of a tile at rest, top left to bottom right: white reads 7.4 to 1 or more on both. */
fun folderRestColors(fill: Color): List<Color> = listOf(fill.dimmed(REST_TOP), fill.dimmed(REST_FOOT))

/**
 * A folder's tile on Home: a dark shade of its colour, the exact Settings colour under the remote.
 * [lit] is how far lit, 0 to 1, read only while drawing: the light follows the tile's grow.
 */
@Composable
fun FolderMarkArt(mark: FolderMark, size: Dp, shape: Shape, modifier: Modifier = Modifier, lit: () -> Float = { 0f }) {
    val fill = mark.hue.tile.fill
    Box(
        modifier.size(size).clip(shape).drawWithCache {
            val rest = Brush.linearGradient(folderRestColors(fill))
            onDrawBehind {
                drawRect(rest)
                val on = lit()
                if (on > 0f) drawRect(fill, alpha = on)
            }
        }.clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        MarkGlyph(mark, size * 0.42f, letter = size >= LETTER_FROM, emojiSize = size * 0.4f)
    }
}

/** Below this the letter inside the folder is too small to read. */
private val LETTER_FROM = 56.dp

@Composable
private fun MarkGlyph(mark: FolderMark, glyph: Dp, letter: Boolean, emojiSize: Dp) {
    // A mark sized to its square, not text to read larger.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        val emoji = mark.emoji
        if (emoji != null) {
            Text(emoji, fontSize = emojiSize.value.sp, maxLines = 1)
            return@CompositionLocalProvider
        }
        Box(contentAlignment = Alignment.Center) {
            Icon(mark.glyph.vector, contentDescription = null, tint = Color.White, modifier = Modifier.size(glyph))
            val initial = mark.letter
            if (letter && initial != null && mark.glyph == FolderGlyph.FOLDER) {
                Text(
                    initial,
                    // Its centre at 58 % of the folder's height, inside the folder's body.
                    modifier = Modifier.offset(y = glyph * 0.08f),
                    color = Color.White,
                    maxLines = 1,
                    style = TextStyle(
                        fontSize = (glyph.value * 0.36f).sp,
                        lineHeight = (glyph.value * 0.36f).sp,
                        fontWeight = FontWeight.Bold,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ),
                )
            }
        }
    }
}
