package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SeriesProgress
import com.tmplayer.ui.browse.SeriesArt
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Rule
import org.junit.Test

/**
 * The Portrait cards as the parts Card shape touches draw them. Uses only what was there before the
 * setting, so the same test run on the older sources gives pictures to compare byte for byte.
 */
class CardShapePortraitShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun portraitCards() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.testTag("page").background(Tone.background).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf("Harbour Notes", "ملاحظات الميناء").forEachIndexed { i, name ->
                            val show = showNamed(name, i + 1L)
                            SeriesArt(show, SeriesProgress(0, 1, null), Modifier.width(126.dp), poster = true)
                        }
                        CardSkeleton(rememberShimmer(), 126.dp, poster = true, caption = CardCaption.entries.first())
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.shot("portrait")
    }
}
