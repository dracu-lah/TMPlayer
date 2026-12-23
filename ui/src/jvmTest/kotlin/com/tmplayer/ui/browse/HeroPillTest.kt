package com.tmplayer.ui.browse

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.Accent
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.displayFamily
import com.tmplayer.ui.theme.withFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T0.12: Unified HeroPill keeps compact phone bounds (160..200.dp x 48.dp), fits "Resume S02E09"
 * on one line at font scale 1.3x without wrapping, ellipsises long translated labels on one line,
 * preserves long-press support, mirrors in RTL, and unifies with DetailHero's PLAY_PILL_TAG overload.
 */
class HeroPillTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactHeroPillFitsResumeS02E09OnOneLineAtFontOnePointThreeWithinBounds() {
        var layout: TextLayoutResult? = null
        var clicked = 0
        var longClicked = 0

        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.3f)) {
                TmMaterialTheme(dark = true, accent = Accent.Red) {
                    // The system face differs per machine (Noto here, wider on CI), so pin the app's bundled Manrope.
                    MaterialTheme(typography = MaterialTheme.typography.withFamily(displayFamily())) {
                        HeroPill(
                            label = "Resume S02E09",
                            onClick = { clicked++ },
                            compact = true,
                            onLongClick = { longClicked++ },
                            onLongClickLabel = "Details",
                            onTextLayout = { layout = it },
                            modifier = Modifier.testTag("compact-pill"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val bounds = compose.onNodeWithTag("compact-pill").getBoundsInRoot()
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        assertTrue("width $width in 160..200.dp", width >= HERO_COMPACT_MIN - width * 0.01f && width <= HERO_COMPACT_MAX + width * 0.01f)
        assertEquals(48f, height.value, 1f)

        val textLayout = checkNotNull(layout)
        assertEquals("single line at 1.3x font scale", 1, textLayout.lineCount)
        assertFalse("Resume S02E09 fits without ellipsis at 1.3x", textLayout.hasVisualOverflow)

        val semantics = compose.onNodeWithTag("compact-pill").fetchSemanticsNode()
        assertEquals("Details", semantics.config.getOrNull(SemanticsActions.OnLongClick)?.label)

        compose.onNodeWithTag("compact-pill").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(1, longClicked)
        assertEquals(0, clicked)

        compose.onNodeWithTag("compact-pill").performClick()
        compose.waitForIdle()
        assertEquals(1, clicked)
    }

    @Test
    fun longTranslatedLabelsEllipsiseOnOneLineAndDetailOverloadSharesUnifiedPill() {
        var longLayout: TextLayoutResult? = null
        var rtlLayout: TextLayoutResult? = null

        compose.setContent {
            TmMaterialTheme(dark = false) {
                HeroPill(
                    label = "Weiterspielen Staffel 02 Episode 19 (1080p)",
                    onClick = {},
                    compact = true,
                    onTextLayout = { longLayout = it },
                    modifier = Modifier.testTag("translated-pill"),
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    HeroPill(
                        label = "متابعة الموسم ٢ الحلقة ٩",
                        onClick = {},
                        compact = true,
                        calm = true,
                        onTextLayout = { rtlLayout = it },
                        modifier = Modifier.testTag("rtl-calm-pill"),
                    )
                }
                HeroPill(
                    label = "Play",
                    icon = TmIcons.Play,
                    onClick = {},
                )
            }
        }
        compose.waitForIdle()

        val translatedBounds = compose.onNodeWithTag("translated-pill").getBoundsInRoot()
        assertTrue("translated compact width <= 200.dp", (translatedBounds.right - translatedBounds.left).value <= 200.6f)
        val settledLong = checkNotNull(longLayout)
        assertEquals(1, settledLong.lineCount)
        assertTrue("long label ellipsises cleanly", settledLong.hasVisualOverflow)

        val settledRtl = checkNotNull(rtlLayout)
        assertEquals(1, settledRtl.lineCount)
        compose.onNodeWithTag(PLAY_PILL_TAG).assertExists()
    }

    /** A button at rest and a focused one must not both read as focused on a television (2026-12-23). */
    private fun restAgainstFocus(dark: Boolean) {
        compose.setContent {
            TmMaterialTheme(dark = dark) {
                CompositionLocalProvider(com.tmplayer.ui.theme.LocalFocusStyle provides com.tmplayer.ui.theme.FocusStyle.tv(false)) {
                    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.compose.foundation.layout.Column(
                        Modifier.background(MaterialTheme.colorScheme.background),
                    ) {
                        HeroPill(label = "Play", onClick = {}, focus = focus, inRow = true, modifier = Modifier.testTag("focused-pill"))
                        HeroPill(label = "Play", onClick = {}, inRow = true, modifier = Modifier.testTag("rest-pill"))
                    }
                    androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
                }
            }
        }
        compose.waitForIdle()
        fun fill(tag: String): androidx.compose.ui.graphics.Color {
            val image = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return image[10, image.height / 2]
        }
        val ratio = com.tmplayer.ui.theme.contrastRatio(fill("focused-pill"), fill("rest-pill"))
        assertTrue("focused and rest fills differ by 3:1, got $ratio (dark=$dark)", ratio >= 3f)
    }

    @Test
    fun aRestingTvButtonDoesNotLookFocusedOnDark() = restAgainstFocus(true)

    @Test
    fun aRestingTvButtonDoesNotLookFocusedOnLight() = restAgainstFocus(false)
}
