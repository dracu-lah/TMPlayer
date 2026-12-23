package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatKind
import com.tmplayer.data.MediaItem
import com.tmplayer.data.VersionChoices
import com.tmplayer.online.MetaInfo
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.online.MetaState
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The television's versions page at its edges (user, 2026-12-23): the foot fade, the gap under the logo, right to left, an unknown chat. */
@OptIn(ExperimentalTestApi::class)
class TvVersionsEdgesTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun restore() {
        Motion.reduced = false
    }

    private fun file(id: Long, name: String, size: Long = 3_700_000_000) = MediaItem(
        chatId = 7L, messageId = id, fileId = id.toInt(), title = name, sizeBytes = size, durationSec = 5_000,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000, fileName = name,
    )

    private val copies = (1..8).map { file(it.toLong(), "Harbour.Notes.2026.720p.v$it.mkv", it * 1_000_000_000L) }

    private fun chooser(rtl: Boolean = false, chat: String = "Film Club") {
        Motion.reduced = true
        val choices = VersionChoices.of(copies, currentId = copies[0].id, allowed = null)
        var sheet = Color.Unspecified
        compose.setContent {
            TmMaterialTheme(dark = true) {
                sheet = FloatingTone.sheet
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.size(800.dp, 330.dp).background(sheet).testTag("box")) {
                        CopyChooser(header = false, item = copies[0].copy(versions = copies), choices = choices, chatTitle = chat, started = { false }, tv = true, onChoose = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        ground = sheet
    }

    private var ground = Color.Unspecified

    @Test
    fun `the foot of a list that goes on fades into the page`() {
        chooser()
        val pixels = compose.onNodeWithTag("box").captureToImage().toPixelMap()
        val y = pixels.height - 1
        // Inside the margins: the scrollbar stands beside them.
        val worst = (20 until pixels.width - 20).maxOf { x ->
            val at = pixels[x, y]
            maxOf(abs(at.red - ground.red), abs(at.green - ground.green), abs(at.blue - ground.blue))
        }
        assertTrue("the last line is cut hard, off the page's colour by $worst", worst < 0.04f)
    }

    @Test
    fun `right to left, each fact of a card is kept in its own order`() {
        chooser(rtl = true)
        compose.onAllNodesWithText("\u2068${com.tmplayer.i18n.Translator.english().formatter.size(1_000_000_000)}\u2069", useUnmergedTree = true)[0].assertExists()
    }

    @Test
    fun `left to right the words are left as they are`() {
        chooser()
        compose.onAllNodesWithText(com.tmplayer.i18n.Translator.english().formatter.size(1_000_000_000), useUnmergedTree = true)[0].assertExists()
    }

    @Test
    fun `a chat with no name has a video glyph in its disc`() {
        compose.setContent {
            TmMaterialTheme(dark = true) { ChatAvatar(ChatBrief(9L, "", ChatKind.Group), 40.dp) }
        }
        compose.onNodeWithTag(AVATAR_GLYPH_TAG, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the count stands eight dp under the title`() {
        Motion.reduced = true
        compose.setContent {
            TmMaterialTheme(dark = true) {
                TvCopiesPage(
                    source = BackdropSource(null, 0, com.tmplayer.ui.components.Cover("Harbour Notes", null, 0)),
                    title = "Harbour Notes",
                    meta = MetaState<MetaInfo>(null, settled = true),
                    subtitle = "3 versions",
                    onClose = {},
                    list = {},
                )
            }
        }
        compose.waitForIdle()
        val title = compose.onNodeWithTag(COPIES_TITLE_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val count = compose.onNodeWithText("3 versions").getUnclippedBoundsInRoot()
        assertTrue("gap is ${count.top - title.bottom}", count.top - title.bottom >= 7.5.dp)
    }
}
