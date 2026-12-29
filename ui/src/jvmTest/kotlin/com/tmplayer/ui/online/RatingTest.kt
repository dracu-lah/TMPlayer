package com.tmplayer.ui.online

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.json.JSONObject
import com.tmplayer.ui.theme.RatingColors
import com.tmplayer.ui.theme.TmSchemes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** RT-1: one rating everywhere (IMDb, else TMDB, else the provider's), two named ones on a title's page. */
class RatingTest {
    @get:Rule
    val rule = createComposeRule()

    private val imdb = MetaScore(ScoreSource.Imdb, 7.8)
    private val rt = MetaScore(ScoreSource.RottenTomatoes, 91.0)
    private val tmdb = MetaScore(ScoreSource.Tmdb, 7.1)
    private val critic = MetaScore(ScoreSource.Metacritic, 74.0)
    private val anime = MetaScore(ScoreSource.AniList, 82.0)

    @Test
    fun thePickIsImdbThenTmdbThenTheProvidersOwnOutOfTen() {
        assertEquals(imdb, MetaScore.rating(listOf(critic, rt, tmdb, imdb)))
        assertEquals(tmdb, MetaScore.rating(listOf(critic, rt, tmdb)))
        assertEquals(8.2, MetaScore.rating(listOf(anime))?.outOfTen!!, 0.001)
        assertNull(MetaScore.rating(listOf(rt, critic)))
        assertNull(MetaScore.rating(listOf(MetaScore(ScoreSource.Imdb, 99.9), MetaScore(ScoreSource.Tmdb, Double.NaN))))
    }

    @Test
    fun aPageNamesAtMostTwo() {
        assertEquals(listOf(imdb, rt), MetaScore.detailPick(listOf(imdb, rt, critic, tmdb)))
        assertEquals(listOf(tmdb, rt), MetaScore.detailPick(listOf(rt, critic, tmdb)))
        assertEquals(emptyList<MetaScore>(), MetaScore.detailPick(listOf(critic)))
    }

    @Test
    fun drawnAsAStarAndAFigureOrAsMarkedScores() {
        val extras = MetaExtras(scores = listOf(imdb, rt, tmdb, critic), scoresAsked = true)
        rule.setContent {
            MaterialTheme {
                Column {
                    RatingLine(extras)
                    NamedScores(extras)
                }
            }
        }
        rule.onAllNodesWithText("7.8", useUnmergedTree = true).onFirst().assertIsDisplayed()
        rule.onAllNodesWithContentDescription("IMDb 7.8", substring = true).assertCountEquals(2)
        rule.onNodeWithContentDescription("Rotten Tomatoes 91", substring = true).assertIsDisplayed()
        rule.onNodeWithText("TMDB", substring = true, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("TMDB", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Metacritic", substring = true).assertDoesNotExist()
    }

    @Test
    fun aMarkStaysInsideANarrowPageAtDoubleTextSize() {
        val extras = MetaExtras(scores = listOf(imdb, rt), scoresAsked = true)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MaterialTheme { Column(Modifier.width(320.dp).testTag("page")) { NamedScores(extras, maxLines = 2) } }
            }
        }
        val page = rule.onNodeWithTag("page").getUnclippedBoundsInRoot()
        for (name in listOf("IMDb", "Rotten Tomatoes")) {
            val mark = rule.onNodeWithContentDescription(name, substring = true).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$name ends at ${mark.right}", mark.right <= page.right)
        }
    }

    @Test
    fun theBandsAndTheFreshLineFallWhereTheSitesPutThem() {
        assertEquals(RatingColors.BandGood, RatingColors.band(61.0))
        assertEquals(RatingColors.BandMixed, RatingColors.band(60.0))
        assertEquals(RatingColors.BandMixed, RatingColors.band(40.0))
        assertEquals(RatingColors.BandPoor, RatingColors.band(39.0))
        assertTrue(MetaScore(ScoreSource.RottenTomatoes, 60.0).fresh)
        assertFalse(MetaScore(ScoreSource.RottenTomatoes, 59.0).fresh)
    }

    /** A source this version does not know, from a kept answer, is skipped and the rest kept. */
    @Test
    fun anUnknownSourceIsDropped() {
        val kept = MetaScore.listToJson(listOf(imdb)).put(JSONObject().put("source", "Elsewhere").put("value", 9.0))
        assertEquals(listOf(imdb), MetaScore.listFromJson(kept))
    }

    @Test
    fun everyLabelAndStarCanBeRead() {
        fun ratio(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        with(RatingColors) {
            val labels = listOf(
                ImdbInk to ImdbFill, TmdbGreen to TmdbFill, TmdbBlue to TmdbFill, AniListInk to AniListFill,
                TvMazeInk to TvMazeFill, BandInk to BandGood, BandInk to BandMixed, BandInk to BandPoor,
            )
            for ((ink, fill) in labels) assertTrue("$ink on $fill", ratio(ink, fill) >= 4.5f)
            // Shapes, not words: 3:1 against the page.
            val dark = TmSchemes.of(dark = true).background
            val light = TmSchemes.of(dark = false).background
            for (source in ScoreSource.entries) {
                assertTrue("$source on black", ratio(star(source, true), Color.Black) >= 3f)
                assertTrue("$source on dark", ratio(star(source, true), dark) >= 3f)
                assertTrue("$source on light", ratio(star(source, false), light) >= 3f)
            }
            for (shape in listOf(TomatoRed, SplatGreen)) for (ground in listOf(dark, light, Color.Black)) {
                assertTrue("$shape on $ground", ratio(shape, ground) >= 3f)
            }
        }
    }
}
