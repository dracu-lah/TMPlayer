package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television's Settings rows and header, as walked by remote on 2026-12-24: the words of a switch
 * row stop short of the switch, a row keeps its card when "Reduce animations" is switched, and the
 * header's breadcrumb is read whole while no status stands beside it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SettingsTvRowsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val before = Motion.level

    private val de = Translator.load("de")

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.level = before
    }

    private fun show(fontScale: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { content() }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun wordsStopShortOfTheSwitch(fontScale: Float) {
        val detail = de.settingsHighContrastFocusDetail
        show(fontScale) {
            ToggleRow(
                title = de.settingsHighContrastFocus,
                subtitle = detail,
                icon = TmIcons.Visibility,
                checked = false,
                onToggle = {},
                modifier = Modifier.width(608.dp).testTag("row"),
            )
        }
        val row = rule.onNodeWithTag("row").fetchSemanticsNode().boundsInRoot
        val words = rule.onNodeWithText(detail, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        // The row's 20 dp padding and the 64 dp pill, with air between it and the words.
        val pill = row.right - with(rule.density) { (20 + 64).dp.toPx() }
        assertTrue("the words end at ${words.right}, the switch starts at $pill", words.right <= pill - with(rule.density) { 12.dp.toPx() })
    }

    @Test
    fun switchRowInGermanAtText13() = wordsStopShortOfTheSwitch(1.3f)

    @Test
    fun switchRowInGermanAtText20() = wordsStopShortOfTheSwitch(2f)

    @Test
    fun aRowKeepsItsCardWhenReduceAnimationsIsSwitched() {
        Motion.level = Effects.Full
        show {
            Column {
                ToggleRow(title = "Pure black", subtitle = "Dark", icon = TmIcons.PureBlack, checked = false, onToggle = {}, modifier = Modifier.width(608.dp).testTag("row"))
            }
        }
        fun ground() = rule.onNodeWithTag("row").captureToImage().toPixelMap().let { it[8, it.height / 2] }
        val card = ground()
        rule.runOnUiThread { Motion.level = Effects.Subtle }
        rule.waitForIdle()
        assertEquals(card, ground())
    }

    @Test
    fun theGermanBreadcrumbIsWholeBesideFindASetting() {
        val page = "Darstellung und Sprache"
        show {
            SettingsHeader(title = de.settingsTitle, crumb = page, find = { Box(Modifier.width(180.dp)) })
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val node = rule.onNodeWithTag(SETTINGS_CRUMB_TAG, useUnmergedTree = true).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals(page, node.config[SemanticsProperties.Text].joinToString("") { it.text })
        assertFalse("the breadcrumb is cut", layouts.single().isLineEllipsized(0))
    }
}
