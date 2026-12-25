package com.tmplayer.ui.online

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
    fun drawnAsAStarAndAFigureOrAsNamedText() {
        val extras = MetaExtras(scores = listOf(imdb, rt, tmdb, critic), scoresAsked = true)
        rule.setContent {
            MaterialTheme {
                Column {
                    RatingLine(extras)
                    NamedScores(extras)
                }
            }
        }
        rule.onNodeWithText("7.8", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("IMDb 7.8", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Rotten Tomatoes 91%", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("TMDB", substring = true, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Metacritic", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }
}
