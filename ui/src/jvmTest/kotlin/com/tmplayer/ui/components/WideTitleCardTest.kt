package com.tmplayer.ui.components

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T0.10: WideTitleCard holds logo bounds within 60 % wide x 36 % tall at bottom-start (mirroring in
 * RTL), falls back to TitleMark without overflowing the card, contains vertical 9:16 and square 1:1
 * clips (using a flat tint without blur on low-end TV), shows copies only above 1, and takes TV focus.
 */
class WideTitleCardTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.television = false
        Motion.lowEnd = false
        Motion.reduced = false
    }

    @Test
    fun pureArtPriorityAndContainedClipRulesHold() {
        assertEquals(WideCardArtStep.Backdrop, pickWideCardArtStep(hasBackdrop = true, hasFrame = true))
        assertEquals(WideCardArtStep.Frame, pickWideCardArtStep(hasBackdrop = false, hasFrame = true))
        assertEquals(WideCardArtStep.Cover, pickWideCardArtStep(hasBackdrop = false, hasFrame = false))

        assertTrue("9:16 vertical clip is contained", isContainedWideClip(1080, 1920))
        assertTrue("1:1 square clip is contained", isContainedWideClip(1080, 1080))
        assertFalse("16:9 clip crops", isContainedWideClip(1920, 1080))
        assertFalse("4:3 clip crops", isContainedWideClip(1440, 1080))
        assertFalse("zero dimensions safe", isContainedWideClip(0, 0))
    }

    @Test
    fun aLandscapeLogoCardSaysItsNameToAScreenReader() {
        val logo = solidBitmap(400, 120, Color.White)
        compose.setContent {
            TmMaterialTheme(dark = true) {
                LandscapeMark("Harbour Notes", null, Modifier.size(240.dp, 135.dp), logoBitmap = logo)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Harbour Notes").assertExists()
    }

    @Test
    fun logoBoxStaysWithinSixtyByThirtySixPercentAndMirrorsInRtl() {
        val wideLogo = solidBitmap(400, 120, Color.White)
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column {
                    WideTitleCard(
                        title = "Harbour Notes",
                        onClick = {},
                        width = 240.dp,
                        logoBitmap = wideLogo,
                        modifier = Modifier.testTag("ltr-card"),
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        WideTitleCard(
                            title = "Harbour Notes",
                            onClick = {},
                            width = 240.dp,
                            logoBitmap = wideLogo,
                            modifier = Modifier.testTag("rtl-card"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val cardBounds = compose.onNodeWithTag("ltr-card").getBoundsInRoot()
        val cardW = cardBounds.right - cardBounds.left
        val cardH = cardBounds.bottom - cardBounds.top
        val logos = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(WIDE_CARD_LOGO_TAG), useUnmergedTree = true)
        val ltrLogo = logos[0].getBoundsInRoot()
        val logoW = ltrLogo.right - ltrLogo.left
        val logoH = ltrLogo.bottom - ltrLogo.top

        assertTrue("logo width $logoW <= 60% of $cardW", logoW.value <= cardW.value * CardSize.WideLogoMaxWidthShare + 0.6f)
        assertTrue("logo height $logoH <= 36% of $cardH", logoH.value <= cardH.value * CardSize.WideLogoMaxHeightShare + 0.6f)
        assertTrue("LTR logo sits at bottom-start (left half)", (ltrLogo.left - cardBounds.left).value < cardW.value * 0.25f)
        assertTrue("logo sits in bottom half", (ltrLogo.top - cardBounds.top).value > cardH.value * 0.45f)

        val rtlCard = compose.onNodeWithTag("rtl-card").getBoundsInRoot()
        val rtlLogo = logos[1].getBoundsInRoot()
        assertTrue("RTL logo mirrors to bottom-right (start)", (rtlCard.right - rtlLogo.right).value < cardW.value * 0.25f)
    }

    @Test
    fun longTwoLineTitleAndChipsStayInsideCardBoundsAtLargeFontAndCopiesShowOnlyAboveOne() {
        val baseDensity = Density(1f, 2f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides baseDensity) {
                TmMaterialTheme(dark = true) {
                    Column {
                        WideTitleCard(
                            title = "An Extraordinarily Long Unmatched Video Title That Must Wrap Cleanly And Ellipsise Inside Two Lines Without Ever Leaving Its Frame",
                            onClick = {},
                            width = 200.dp,
                            kindChip = "Series",
                            remainingSec = 2700L,
                            copies = 300,
                            progress = 0.65f,
                            modifier = Modifier.testTag("crowded-card"),
                        )
                        WideTitleCard(
                            title = "Single Copy Clip",
                            onClick = {},
                            width = 200.dp,
                            remainingSec = 0L,
                            copies = 1,
                            modifier = Modifier.testTag("plain-card"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val card = compose.onNodeWithTag("crowded-card").getBoundsInRoot()
        val title = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(WIDE_CARD_TITLE_TAG), useUnmergedTree = true)[0].getBoundsInRoot()
        val kind = compose.onNodeWithTag(WIDE_CARD_KIND_TAG, useUnmergedTree = true).getBoundsInRoot()
        val time = compose.onNodeWithTag(WIDE_CARD_TIME_LEFT_TAG, useUnmergedTree = true).getBoundsInRoot()
        val versions = compose.onNodeWithTag(WIDE_CARD_VERSIONS_TAG, useUnmergedTree = true).getBoundsInRoot()

        for ((name, rect) in listOf("title" to title, "kind" to kind, "time" to time, "versions" to versions)) {
            assertTrue("$name stays inside left edge", rect.left >= card.left - 0.5.dp)
            assertTrue("$name stays inside right edge", rect.right <= card.right + 0.5.dp)
            assertTrue("$name stays inside top edge", rect.top >= card.top - 0.5.dp)
            assertTrue("$name stays inside bottom edge", rect.bottom <= card.bottom + 0.5.dp)
        }
        assertTrue("title does not collide horizontally with versions badge", title.right <= versions.left + 1.dp)
        compose.onNodeWithText("300 versions", useUnmergedTree = true).assertExists()

        // Single copy (copies = 1) and missing duration (remainingSec = 0) emit neither chip.
        assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(WIDE_CARD_VERSIONS_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(WIDE_CARD_TIME_LEFT_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun verticalClipUsesFlatTintOnLowEndTvAndCardAcceptsTvFocusAndActivation() {
        Motion.television = true
        Motion.lowEnd = true
        val verticalClip = solidBitmap(90, 160, Color(0xFF2266AA))
        val requester = FocusRequester()
        var clicked = 0

        compose.setContent {
            CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(highContrast = false)) {
                TmMaterialTheme(dark = true) {
                    WideTitleCard(
                        title = "Vertical Clip",
                        onClick = { clicked++ },
                        width = 176.dp,
                        frameBitmap = verticalClip,
                        modifier = Modifier
                            .focusRequester(requester)
                            .testTag("tv-wide-card"),
                    )
                }
            }
        }
        compose.runOnIdle { requester.requestFocus() }
        compose.waitForIdle()

        compose.onNodeWithTag("tv-wide-card").assertIsFocused()
        compose.onNodeWithTag(WIDE_CARD_CONTAINED_FILL_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("tv-wide-card").performClick()
        compose.waitForIdle()
        assertEquals(1, clicked)
    }

    private fun solidBitmap(w: Int, h: Int, color: Color): ImageBitmap {
        val bmp = ImageBitmap(w, h)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { this.color = color }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        return bmp
    }
}
