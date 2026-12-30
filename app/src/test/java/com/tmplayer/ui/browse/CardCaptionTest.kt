package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The facts stand right under a one line name, the spare line at the card's foot, at one card height. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardCaptionTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() = FormFactor.override(false)

    private fun check(tv: Boolean, short: String, long: String, sameHeight: Boolean = true) {
        FormFactor.override(tv)
        rule.setContent {
            TMPlayerTheme {
                Row {
                    listOf("short" to short, "long" to long).forEach { (tag, name) ->
                        VideoTile(
                            title = name,
                            onClick = {},
                            poster = true,
                            modifier = Modifier.width(130.dp).testTag("card-$tag"),
                            meta = { Text("1 h 30 min", maxLines = 1, modifier = Modifier.testTag("facts-$tag")) },
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        rule.waitForIdle()
        fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val shortCard = bounds("card-short")
        val longCard = bounds("card-long")
        if (sameHeight) assertEquals("card height", (longCard.bottom - longCard.top).value, (shortCard.bottom - shortCard.top).value, 0.5f)
        val lift = (bounds("facts-long").top - bounds("facts-short").top).value
        assertTrue("the facts of a one line name did not move up: $lift dp", lift > 12f)
        assertTrue("moved more than a line: $lift dp", lift < 45f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
    fun `phone`() = check(tv = false, short = "Harbour", long = "Harbour lights over the long northern coast road")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", fontScale = 2.0f)
    fun `phone font 2`() = check(tv = false, short = "Sea", long = "Harbour lights over the long northern coast road")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `television in Malayalam`() = check(tv = true, short = "കടൽ", long = "തുറമുഖത്തെ വിളക്കുകൾ വടക്കൻ തീരത്തെ നീണ്ട വഴിയിലൂടെ")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `television in Arabic`() = check(tv = true, short = "بحر", long = "أضواء الميناء على طول الطريق الساحلي الشمالي الطويل", sameHeight = false)
}
