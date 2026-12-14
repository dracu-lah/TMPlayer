package com.tmplayer.ui.online

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import androidx.compose.material3.MaterialTheme
import org.junit.Rule
import org.junit.Test

/** LG10: IMDb, Rotten Tomatoes, Metacritic and AniList render as plain text without bundled logos. */
class MetaScoresRowTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `renders IMDb, Rotten Tomatoes, Metacritic and AniList as plain text`() {
        val extras = MetaExtras(
            scores = listOf(
                MetaScore(ScoreSource.Imdb, 7.8),
                MetaScore(ScoreSource.RottenTomatoes, 91.0),
                MetaScore(ScoreSource.Metacritic, 74.0),
                MetaScore(ScoreSource.AniList, 82.0),
            ),
            scoresAsked = true,
        )
        rule.setContent {
            MaterialTheme {
                MetaScoresRow(extras)
            }
        }
        rule.onNodeWithText("IMDb", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("7.8", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Rotten Tomatoes", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("91%", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Metacritic", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("74", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("AniList", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("82%", useUnmergedTree = true).assertIsDisplayed()
    }
}
