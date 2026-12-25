package com.tmplayer.ui.lock

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.i18n.LocalStrings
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

/** A television's Cancel key never steps its word under 14 sp: a word that does not fit gives way to the cross. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class PinPadTvWordsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun show(tag: String) {
        FormFactor.override(true)
        val words = Translator.load(tag)
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalStrings provides words) {
                    PinPad(
                        settings = SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>()),
                        purpose = PinPurpose.Check,
                        title = "PIN",
                        onDone = {},
                        onCancel = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun check(tag: String) {
        show(tag)
        val cancel = Translator.load(tag).commonCancel
        val words = rule.onAllNodes(hasText(cancel), useUnmergedTree = true).fetchSemanticsNodes()
        if (words.isEmpty()) {
            assertTrue("no word and no named cross for $tag", rule.onAllNodes(hasContentDescription(cancel)).fetchSemanticsNodes().isNotEmpty())
            return
        }
        val layouts = mutableListOf<TextLayoutResult>()
        words.first().config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
        val layout = layouts.single()
        assertTrue("$tag: ${layout.layoutInput.style.fontSize} is under 14 sp", layout.layoutInput.style.fontSize >= 14.sp)
        assertEquals("$tag: the word is cut", false, layout.didOverflowWidth)
    }

    @Test fun english() = check("en")

    /** "Abbrechen" does not fit the key at 14 sp. */
    @Test
    fun germanGivesWayToTheCross() {
        show("de")
        val cancel = Translator.load("de").commonCancel
        assertEquals(0, rule.onAllNodes(hasText(cancel), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(rule.onAllNodes(hasContentDescription(cancel)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun french() = check("fr")

    @Test fun russian() = check("ru")

    @Test fun malayalam() = check("ml")
}
