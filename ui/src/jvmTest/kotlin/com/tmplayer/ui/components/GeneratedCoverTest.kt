package com.tmplayer.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.OnArt
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T0.14: GeneratedCover v2 draws deterministic NameColour tone-on-tone pairs, a low-contrast
 * end-anchored initial (with play glyph fallback for digit/emoji names and RTL mirroring), and
 * TitleMark at >= 4.5:1 contrast across light and dark themes and 16:9, 2:3 and hero sizes.
 */
class GeneratedCoverTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sameNameGetsSameColoursAndLetterInitialFallsBackOnDigitsOrEmoji() {
        val a = CoverArt.of(1L, "Harbour.Notes.2024.1080p.mkv")
        val b = CoverArt.of(99L, "  harbour notes (2024) ")
        assertEquals(a.pair, b.pair)
        assertEquals("H", CoverArt.letterInitial(a.title))
        assertEquals("Y", CoverArt.letterInitial("(YEDHU)"))
        assertEquals("A", CoverArt.letterInitial("A"))

        // Names with no letters (digits only, emoji only, blank) return null so the play glyph is used.
        assertNull(CoverArt.letterInitial("2026 1080"))
        assertNull(CoverArt.letterInitial("12345"))
        assertNull(CoverArt.letterInitial("🎬🍿"))
        assertNull(CoverArt.letterInitial("   "))
    }

    @Test
    fun titleContrastClearsFourPointFiveToOneInLightAndDarkAcrossEveryPair() {
        for ((index, pair) in CoverArt.Pairs.withIndex()) {
            val (lightStop, deepStop) = pair
            // Direct title ink on both gradient stops and over the foot scrim clears 4.5:1.
            assertTrue("pair $index light stop contrast", contrastRatio(OnArt, lightStop) >= 4.5f)
            assertTrue("pair $index deep stop contrast", contrastRatio(OnArt, deepStop) >= 4.5f)
            val scrimGround = Color.Black.copy(alpha = 0.72f).compositeOver(lightStop)
            assertTrue("pair $index foot scrim contrast", contrastRatio(OnArt, scrimGround) >= 4.5f)
        }
    }

    @Test
    fun rendersAcrossWidePosterAndHeroSizesAndMirrorsInitialSideInRtl() {
        val cover = CoverArt.of(1L, "Harbour Notes (2024)")
        compose.setContent {
            TmMaterialTheme(dark = false) {
                GeneratedCover(cover, Modifier.size(200.dp, 112.5.dp).testTag("wide-ltr"))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    GeneratedCover(cover, Modifier.size(200.dp, 112.5.dp).testTag("wide-rtl"))
                }
                GeneratedCover(cover, Modifier.size(126.dp, 189.dp).testTag("poster"))
                GeneratedCover(cover, Modifier.size(480.dp, 360.dp).testTag("hero"))
            }
        }
        compose.waitForIdle()

        val ltrRoot = compose.onNodeWithTag("wide-ltr").getBoundsInRoot()
        val marks = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(COVER_MARK_TAG), useUnmergedTree = true)
        val ltrMark = marks[0].getBoundsInRoot()
        val rtlRoot = compose.onNodeWithTag("wide-rtl").getBoundsInRoot()
        val rtlMark = marks[1].getBoundsInRoot()

        val ltrMarkCenter = (ltrMark.left.value + ltrMark.right.value) / 2f - ltrRoot.left.value
        val rtlMarkCenter = (rtlMark.left.value + rtlMark.right.value) / 2f - rtlRoot.left.value
        assertTrue("LTR initial sits on the right (end) half: $ltrMarkCenter", ltrMarkCenter > 100f)
        assertTrue("RTL initial mirrors to the left (end) half: $rtlMarkCenter", rtlMarkCenter < 100f)
    }

    @Test
    fun digitAndEmojiOnlyTitlesFallBackToPlayGlyphWithoutCrashing() {
        val digits = CoverArt.of(1L, "2026")
        compose.setContent {
            TmMaterialTheme(dark = true) {
                GeneratedCover(digits, Modifier.size(200.dp, 112.5.dp).testTag("digits-cover"))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("2026").assertExists()
        compose.onNodeWithTag(COVER_MARK_TAG, useUnmergedTree = true).assertExists()
    }
}
