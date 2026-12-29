package com.tmplayer.ui.theme

import androidx.compose.ui.graphics.Color
import com.tmplayer.online.ScoreSource

/**
 * The one table of the colours a score wears, so a source reads at a glance. A label brings its own
 * fill and ink, the same in every theme (4.5:1 or more, the High contrast setting included); only
 * the star, which sits on the page itself, has a deeper partner for a light ground. No site's logo
 * is drawn: these are colours behind names we write and shapes we drew. The web player's copy is the
 * --score-* block in webapp/src/styles.css; change both together.
 */
object RatingColors {
    val ImdbFill = Color(0xFFF5C518)
    val ImdbInk = Color(0xFF000000)

    val TmdbFill = Color(0xFF0D253F)
    val TmdbGreen = Color(0xFF90CEA1)
    val TmdbBlue = Color(0xFF01B4E4)

    val AniListFill = Color(0xFF02A9FF)
    val AniListInk = Color(0xFF0B1622)

    val TvMazeFill = Color(0xFF3C948B)
    val TvMazeInk = Color(0xFF000000)

    /** Metacritic's three bands: 61 and over, 40 to 60, under 40. */
    val BandGood = Color(0xFF66CC33)
    val BandMixed = Color(0xFFFFCC33)
    val BandPoor = Color(0xFFFF6874)
    val BandInk = Color(0xFF111111)

    val TomatoRed = Color(0xFFE5402F)
    val TomatoLeaf = Color(0xFF3E8E41)
    val SplatGreen = Color(0xFF5A9E2F)

    fun band(outOfHundred: Double): Color = when {
        outOfHundred >= 61 -> BandGood
        outOfHundred >= 40 -> BandMixed
        else -> BandPoor
    }

    /** The star beside a lone figure; [darkGround] is true where the figure is written in light ink. */
    fun star(source: ScoreSource, darkGround: Boolean): Color = when (source) {
        ScoreSource.Imdb -> if (darkGround) ImdbFill else Color(0xFF8A6D00)
        ScoreSource.Tmdb -> if (darkGround) TmdbBlue else Color(0xFF01739A)
        ScoreSource.AniList -> if (darkGround) AniListFill else Color(0xFF02679C)
        ScoreSource.TvMaze -> if (darkGround) Color(0xFF4DB6AC) else Color(0xFF2B716A)
        // Never alone beside a star ([com.tmplayer.online.MetaScore.cardPick]).
        ScoreSource.RottenTomatoes -> TomatoRed
        ScoreSource.Metacritic -> if (darkGround) BandGood else Color(0xFF3D7A1F)
    }
}
