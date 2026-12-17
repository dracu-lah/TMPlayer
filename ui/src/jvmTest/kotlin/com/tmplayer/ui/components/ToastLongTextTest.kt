package com.tmplayer.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Archives
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** An archive refusal toast shows its whole text (both sentences) on a phone, in the longest locale, at big fonts. */
class ToastLongTextTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun english() = Translator.use(Languages.ENGLISH)

    private fun layoutOf(message: String, widthDp: Int, fontScale: Float, compact: Boolean = false): TextLayoutResult {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                TmMaterialTheme(dark = false) {
                    ToastCard(ToastKind.Warning, message, Modifier.width((widthDp - 32).dp).testTag("toast"), fillWidth = true, animateIcon = false, compact = compact)
                }
            }
        }
        compose.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(message).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun `a long refusal shows whole on phone widths and font sizes`() {
        for (tag in listOf("pt-BR", "de", "ru", "en")) {
            Translator.use(tag)
            val message = checkNotNull(Archives.blockedOnOpen("Show.S01.r00"))
            for (w in listOf(360, 412)) for (scale in listOf(1f, 2f)) {
                val layout = layoutOf(message, w, scale)
                assertFalse("$tag ${w}dp x$scale clipped: ${layout.lineCount} lines", layout.hasVisualOverflow)
                assertTrue("$tag ${w}dp x$scale ${layout.lineCount} lines", layout.lineCount <= ToastLayout.MessageMaxLines)
            }
        }
    }

    @Test
    fun `a compact badge stays on one line`() {
        Translator.use(Languages.ENGLISH)
        val message = checkNotNull(Archives.blockedOnOpen("Show.S01.r00"))
        val layout = layoutOf(message, 360, 1f, compact = true)
        assertEquals(1, layout.lineCount)
    }
}
