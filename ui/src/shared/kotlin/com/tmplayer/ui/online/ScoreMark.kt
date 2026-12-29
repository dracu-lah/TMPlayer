package com.tmplayer.ui.online

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.RatingColors
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone

/**
 * One named score on a title's page: the source's small mark, then the figure. A screen reader
 * hears [spoken] alone. The mark is no taller than [style]'s line, so no row grows.
 */
@Composable
internal fun ScoreMark(score: MetaScore, value: String, spoken: String, style: TextStyle) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(Space.X1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (score.source) {
            ScoreSource.Imdb -> Label("IMDb", RatingColors.ImdbFill, style, RatingColors.ImdbInk)
            ScoreSource.Tmdb -> Label("TMDB", RatingColors.TmdbFill, style, brush = TmdbInk)
            ScoreSource.AniList -> Label("AniList", RatingColors.AniListFill, style, RatingColors.AniListInk)
            ScoreSource.TvMaze -> Label("TVmaze", RatingColors.TvMazeFill, style, RatingColors.TvMazeInk)
            ScoreSource.RottenTomatoes -> Image(
                if (score.fresh) Tomato else Splat,
                contentDescription = null,
                modifier = Modifier.size(with(LocalDensity.current) { (style.fontSize * ICON_EM).toDp() }),
            )
            // The figure is the mark: in a square of its band's colour.
            ScoreSource.Metacritic -> Unit
        }
        if (score.source == ScoreSource.Metacritic) {
            Label(value, RatingColors.band(score.value), style, RatingColors.BandInk, scale = 1f)
        } else {
            Text(value, style = style, color = Tone.text, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Label(
    text: String,
    fill: Color,
    style: TextStyle,
    ink: Color = Color.Unspecified,
    brush: Brush? = null,
    scale: Float = LABEL_SCALE,
) {
    val small = style.copy(fontSize = style.fontSize * scale, fontWeight = FontWeight.Bold, letterSpacing = 0.sp) // size-ok: a mark's letters are not tracked
    val square = with(LocalDensity.current) { (style.fontSize * SQUARE_EM).toDp() }
    Text(
        text,
        Modifier.background(fill, RoundedCornerShape(Corner.ExtraSmall)).padding(horizontal = 4.dp).widthIn(min = square - 8.dp),
        style = if (brush != null) small.copy(brush = brush) else small.copy(color = ink),
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
    )
}

private const val LABEL_SCALE = 0.86f
private const val ICON_EM = 1.2f
private const val SQUARE_EM = 1.6f

private val TmdbInk = Brush.horizontalGradient(listOf(RatingColors.TmdbGreen, RatingColors.TmdbBlue))

private fun drawn(name: String, vararg parts: Pair<String, Color>): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for ((path, colour) in parts) addPath(addPathNodes(path), fill = SolidColor(colour))
    }.build()

/** Our own tomato, a flat fruit with one leaf and a bent stalk: fresh. Not the site's artwork. */
private val Tomato by lazy {
    drawn(
        "ScoreTomato",
        "M12 6.5C18 6 22.5 9.3 22.5 14C22.5 19 17.8 22.5 12 22.5C6.2 22.5 1.5 19 1.5 14C1.5 9.3 6 6 12 6.5Z" to RatingColors.TomatoRed,
        "M11 8C10.8 5 11.8 2.8 14.2 1.5L15.4 3.2C13.8 4.2 13.2 5.8 13.3 8Z" to RatingColors.TomatoLeaf,
        "M11.6 7.6C9.8 3.9 6.4 3.6 4.4 4.6C5.6 8 8.8 9.2 11.6 7.6Z" to RatingColors.TomatoLeaf,
    )
}

/** Our own splat, a flat puddle with two drops thrown off it: under 60 per cent. */
private val Splat by lazy {
    drawn(
        "ScoreSplat",
        "M11 3.5C13.8 3 13.6 7.4 16 8C18.4 8.6 20.6 9 20.8 11.4C21 13.8 17.6 13.8 17.8 16C18 18.4 17 20.6 14.6 20.2C12.6 19.9 12.4 18 10.4 18.4C8.4 18.8 7.6 22 5.2 20.8C2.8 19.6 5.4 16.8 4.6 15C3.8 13.2 1.4 12.6 2.2 10.2C3 7.8 6 9.4 7.4 8C8.8 6.6 8.2 4 11 3.5Z" to RatingColors.SplatGreen,
        "M17.6 4.2a2.1 2.1 0 1 0 4.2 0a2.1 2.1 0 1 0 -4.2 0Z" to RatingColors.SplatGreen,
        "M19.4 19.6a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0Z" to RatingColors.SplatGreen,
    )
}
