package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.i18n.Translator
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** An episode row's title is never cut inside a word: the versions chip and the dots give way. */
class EpisodeTitleBreakTest {
    @get:Rule val compose = createComposeRule()

    private data class Shape(val screen: Int, val scale: Float, val tag: String, val versions: Int = 2, val name: String? = null)

    private var shape by mutableStateOf(Shape(360, 1f, "en"))

    private fun show() {
        val item = MediaItem(
            chatId = 2L, messageId = 1L, fileId = 0, title = "Harbour", sizeBytes = 900_000_000L, durationSec = 2_700,
            mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_710_000_000,
            fileName = "Harbour.S01E07.mkv", width = 1920, height = 1080,
        )
        compose.setContent {
            val case = shape
            androidx.compose.runtime.key(case) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(1f, case.scale),
                        com.tmplayer.ui.i18n.LocalStrings provides Translator.load(case.tag),
                        LocalLayoutDirection provides if (case.tag == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        // The page's own margins are 16 dp a side.
                        Box(Modifier.width((case.screen - 32).dp)) {
                            EpisodeRow(
                                episode = SeriesEpisode(item, 1, 7),
                                point = null,
                                finished = false,
                                upNext = false,
                                onClick = {},
                                onLongClick = {},
                                versions = case.versions,
                                onVersions = {},
                                artWidth = 116.dp,
                                name = case.name,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun title() = compose.onNodeWithText(shape.name ?: Translator.load(shape.tag).seriesEpisode(7), useUnmergedTree = true)

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first()
    }

    private fun chipBelowTitle(): Boolean {
        val chip = compose.onNodeWithTag(EPISODE_VERSIONS_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val name = title().fetchSemanticsNode().boundsInRoot
        return chip.top >= name.bottom && chip.left < name.right
    }

    @Test
    fun `no title breaks inside a word on a phone at any width, size or language`() {
        show()
        val broken = mutableListOf<Shape>()
        for (screen in listOf(320, 360, 393)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                for (tag in listOf("en", "es", "de", "ar")) {
                    // The long word stands for a font wider than this machine's: beside the full picture it
                    // does not fit a 320 row at twice the font.
                    for ((versions, name) in listOf(1 to null, 2 to null, 2 to "Homeward")) {
                        shape = Shape(screen, scale, tag, versions, name)
                        compose.waitForIdle()
                        val layout = title().layout()
                        val text = layout.layoutInput.text.text
                        val cut = (1 until layout.lineCount).any { line ->
                            val start = layout.getLineStart(line)
                            !text[start - 1].isWhitespace() && !text[start].isWhitespace()
                        }
                        if (cut) broken += shape
                    }
                }
            }
        }
        assertEquals(emptyList<Shape>(), broken)
    }

    @Test
    fun `the chip stays beside the title where there is room and goes under it where there is none`() {
        show()
        shape = Shape(900, 1f, "es")
        compose.waitForIdle()
        assertTrue("wide row keeps the chip beside", !chipBelowTitle())
        shape = Shape(320, 2f, "es")
        compose.waitForIdle()
        assertTrue("narrow row puts the chip under", chipBelowTitle())
    }
}
