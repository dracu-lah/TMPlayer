package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CoverSize
import com.tmplayer.ui.browse.DetailListRow
import com.tmplayer.ui.browse.DetailRowFacts
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A skeleton is the size of the real thing it stands for, on a phone, a television and the
 * desktop, at a normal and a large font, so nothing moves when the content arrives (UX1).
 */
class SkeletonShapesTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun size(tag: String): Pair<Dp, Dp> {
        val bounds = compose.onNodeWithTag(tag).getBoundsInRoot()
        return (bounds.right - bounds.left) to (bounds.bottom - bounds.top)
    }

    private fun near(expected: Dp, actual: Dp, what: String) =
        assertEquals(what, expected.value, actual.value, 0.6f)

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                // Unbounded, so a case below the window's edge is measured as it would be on screen.
                Column(Modifier.wrapContentHeight(androidx.compose.ui.Alignment.Top, unbounded = true)) { content() }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun AtFont(fontScale: Float, content: @Composable () -> Unit) {
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) { content() }
    }

    /** One card case: the skeleton, the art alone, and the caption the real cards reserve (Text lines of each style). */
    private class CardCase(val id: String, val caption: CardCaption, val poster: Boolean, val width: Dp, val fontScale: Float)

    @Composable
    private fun CardCaseContent(case: CardCase) {
        AtFont(case.fontScale) {
            val type = MaterialTheme.typography
            // HomePane's tiles on a phone and a television, the desktop's Poster.
            val parts = when (case.caption) {
                CardCaption.Touch -> listOf(Triple(type.titleSmall, 2, 8.dp), Triple(type.labelMedium, 1, 2.dp))
                CardCaption.Tv -> listOf(Triple(type.titleMedium, 1, 10.dp), Triple(type.labelMedium, 1, 2.dp))
                CardCaption.Desktop ->
                    if (case.poster) listOf(Triple(type.bodyMedium, 2, 8.dp), Triple(type.labelSmall, 1, 4.dp))
                    else listOf(Triple(type.titleSmall, 1, 8.dp), Triple(type.labelMedium, 1, 4.dp))
                CardCaption.None -> emptyList()
            }
            CardSkeleton(rememberShimmer(), case.width, case.poster, case.caption, Modifier.testTag("${case.id}-skeleton"))
            Column(Modifier.width(case.width).testTag("${case.id}-art")) {
                Spacer(Modifier.fillMaxWidth().aspectRatio(if (case.poster) 2f / 3f else 16f / 9f))
            }
            Column(Modifier.width(100.dp).testTag("${case.id}-caption")) {
                for ((style, lines, gap) in parts) {
                    Spacer(Modifier.height(gap))
                    Text(" ", style = style, minLines = lines, maxLines = lines)
                }
            }
        }
    }

    private fun cardsMatch(cases: List<CardCase>) {
        show { cases.forEach { CardCaseContent(it) } }
        for (case in cases) {
            val (w, h) = size("${case.id}-skeleton")
            val art = size("${case.id}-art").second
            val text = size("${case.id}-caption").second
            near(case.width, w, "${case.id} width")
            near(art + text, h, "${case.id}: art $art + caption $text")
        }
    }

    @Test
    fun aPhonesCardSkeletonIsTheCardsSize() {
        cardsMatch(
            listOf(1f, 1.3f, 2f).map { CardCase("poster-$it", CardCaption.Touch, true, CardSize.poster(touch = true), it) } +
                CardCase("wide", CardCaption.Touch, false, CardSize.wide(touch = true), 1f),
        )
    }

    @Test
    fun aTelevisionsCardSkeletonIsTheCardsSizeAtEveryCoverSize() {
        cardsMatch(
            CoverSize.entries.map { CardCase("poster-$it", CardCaption.Tv, true, CardSize.poster(touch = false, cover = it), 1f) } +
                CardCase("wide", CardCaption.Tv, false, CardSize.wide(touch = false), 1f),
        )
    }

    @Test
    fun aDesktopCardSkeletonIsThePostersSize() {
        cardsMatch(
            listOf(
                CardCase("poster", CardCaption.Desktop, true, 180.dp, 1f),
                CardCase("wide", CardCaption.Desktop, false, 280.dp, 1f),
            ),
        )
    }

    @Test
    fun aDetailRowSkeletonIsTheRowsSize() {
        val cases = listOf(false to 1f, true to 1f, false to 1.6f)
        show {
            cases.forEachIndexed { at, (large, font) ->
                AtFont(font) {
                    DetailRowSkeleton(modifier = Modifier.width(400.dp).testTag("skeleton-$at"), large = large)
                    DetailListRow(
                        DetailRowFacts(title = "A"),
                        art = {},
                        modifier = Modifier.width(400.dp).testTag("row-$at"),
                        onPlay = {},
                        large = large,
                    )
                }
            }
        }
        cases.forEachIndexed { at, (large, font) ->
            val (sw, sh) = size("skeleton-$at")
            val (rw, rh) = size("row-$at")
            near(rw, sw, "row width, large $large font $font")
            near(rh, sh, "row height, large $large font $font")
        }
    }

    @Test
    fun aChipSkeletonIsAChipsHeight() {
        show { ChipSkeleton(rememberShimmer(), Modifier.testTag("chip")) }
        near(FilterChipDefaults.Height, size("chip").second, "chip")
    }

    @Test
    fun garbageCountsAndFractionsDrawSomethingSensible() {
        show {
            TextLineSkeleton(rememberShimmer(), MaterialTheme.typography.bodyMedium, Modifier.testTag("single"))
            TextLineSkeleton(rememberShimmer(), MaterialTheme.typography.bodyMedium, Modifier.testTag("none"), lines = -4, fraction = Float.NaN)
            TextLineSkeleton(rememberShimmer(), MaterialTheme.typography.bodyMedium, Modifier.testTag("many"), lines = Int.MAX_VALUE, fraction = 9f)
        }
        // One line for a count under one, a capped count for a huge one; no crash on NaN.
        // Measured against a plain one-line skeleton, so the font a machine falls back to cannot move it.
        val one = size("single").second
        assertEquals("one line", one.value, size("none").second.value, 0.5f)
        // Stacked lines are not exactly n times one line on every font, so the cap is a range: taller than a few lines, far from a million.
        val many = size("many").second.value
        assertTrue("capped near eight lines, got $many against one line $one", many > one.value * 4 && many < one.value * 12)
    }

    @Test
    fun aStalledSkeletonTurnsIntoTheStillLoadingLineAfterThreeSeconds() {
        compose.mainClock.autoAdvance = false
        var stalled: Boolean? = null
        compose.setContent { TmMaterialTheme(dark = true) { stalled = rememberSkeletonStalled("chat") } }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(false, stalled)
        compose.mainClock.advanceTimeBy(SkeletonTimeouts.STILL_LOADING_AFTER_MS + 100)
        assertEquals(true, stalled)
    }

    @Test
    fun wideCardSkeletonMatchesWideTitleCardAcrossPhoneTvCoverSizesDesktopAndFontScales() {
        val widths = listOf(
            "phone" to CardSize.wide(touch = true),
            "desktop" to 280.dp,
        ) + CoverSize.entries.map { "tv-$it" to CardSize.wide(touch = false, cover = it) }
        val fonts = listOf(1f, 1.3f, 2f)

        show {
            val shimmer = rememberShimmer()
            for ((form, w) in widths) {
                for (font in fonts) {
                    AtFont(font) {
                        val id = "$form-$font"
                        WideCardSkeleton(shimmer, width = w, modifier = Modifier.testTag("wide-skel-$id"))
                        WideTitleCard(
                            title = "Harbour Notes Season Two Episode Nine",
                            onClick = {},
                            width = w,
                            kindChip = "Show",
                            progress = 0.42f,
                            remainingSec = 1440L,
                            copies = 4,
                            modifier = Modifier.testTag("wide-card-$id"),
                        )
                    }
                }
            }
        }

        for ((form, w) in widths) {
            for (font in fonts) {
                val id = "$form-$font"
                val (sw, sh) = size("wide-skel-$id")
                val (cw, ch) = size("wide-card-$id")
                near(w, sw, "$id skeleton width")
                near(cw, sw, "$id width matches card")
                near(ch, sh, "$id height matches card")
            }
        }
    }
}
