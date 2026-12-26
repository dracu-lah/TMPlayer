package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The episode count and the score along a show card's foot never lie over each other. */
class FootChipsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(width: Dp) = compose.setContent {
        FootChips(
            start = { Box(Modifier.size(80.dp, 22.dp).testTag("episodes")) },
            end = { Box(Modifier.size(70.dp, 20.dp).testTag("score")) },
            modifier = Modifier.width(width),
        )
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot()

    @Test
    fun aNarrowCardStandsTheScoreAboveTheCount() {
        show(126.dp)
        assertTrue("${bounds("score")} over ${bounds("episodes")}", bounds("score").bottom <= bounds("episodes").top)
        assertEquals(126f, bounds("score").right.value, 1f)
    }

    @Test
    fun aWideCardKeepsBothOnOneLine() {
        show(200.dp)
        assertEquals(bounds("episodes").bottom.value, bounds("score").bottom.value, 1f)
        assertTrue(bounds("score").left >= bounds("episodes").right)
    }
}
