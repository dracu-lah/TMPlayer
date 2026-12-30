package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.Translator
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A video whose chat does not allow saving: Download is greyed out, saves nothing, and a press says why. */
class DownloadNotAllowedTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private val item = MediaItem(
        chatId = 7L,
        messageId = 90L,
        fileId = 90,
        title = "Harbour.Notes.2024.1080p.mkv",
        sizeBytes = 1_100_000_000L,
        durationSec = 5_000,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_700_000_000,
        fileName = "Harbour.Notes.2024.1080p.mkv",
        canBeSaved = false,
    )

    private val s = Translator.english()

    private var allowed by mutableStateOf(false)
    private var saved = 0
    private lateinit var focus: FocusManager

    private val download = "${PRIORITY_ACTION_TAG_PREFIX}${DetailAction.Download}"

    private fun show(tv: Boolean, fontScale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr) {
        Motion.reduced = true
        compose.setContent {
            focus = LocalFocusManager.current
            CompositionLocalProvider(
                LocalTvRowOverride provides tv,
                LocalUprightRowOverride provides !tv,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalLayoutDirection provides direction,
            ) {
                TmMaterialTheme(dark = true) {
                    Box(if (tv) Modifier.size(960.dp, 540.dp) else Modifier.size(411.dp, 891.dp)) {
                        val line = if (allowed) DetailAction.Download else DetailAction.DownloadNotAllowed
                        val rows = listOf(DetailAction.Play, line, DetailAction.MarkWatched).map { action ->
                            detailRow(action, s, null, "Archive", { if (action == line) saved++ })
                        }
                        MediaDetailScreen(item = item, chatTitle = "Archive", watched = null, finished = false, rows = rows, onClose = {}, onOpenItem = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun dialogs() = compose.onAllNodes(isDialog()).fetchSemanticsNodes().size

    @Test
    fun `a press says why, saves nothing and never stacks`() {
        show(tv = false)
        compose.onNodeWithTag(download).assertIsDisplayed().assertIsNotEnabled()
            .assertContentDescriptionEquals("${s.gridDownload}. ${s.downloadsNotSavable}")
        compose.onNodeWithTag(download).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(s.downloadsNotSavable).assertIsDisplayed()
        compose.onNodeWithTag(download).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, dialogs())
        compose.onNodeWithText(s.commonClose).performClick()
        compose.waitForIdle()
        assertEquals(0, dialogs())
        assertEquals(0, saved)
    }

    @Test
    fun `under a remote OK opens it, Close takes the remote and focus returns to the button`() {
        show(tv = true)
        compose.onNodeWithTag(download).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag(download).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, dialogs())
        compose.onNodeWithText(s.commonClose).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(0, dialogs())
        compose.onNodeWithTag(download).assertIsFocused()
        assertEquals(0, saved)
    }

    @Test
    fun `Back closes it and focus returns to the button`() {
        show(tv = true)
        compose.onNodeWithTag(download).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag(download).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNodeWithText(s.commonClose).performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(0, dialogs())
        compose.onNodeWithTag(download).assertIsFocused()
    }

    @Test
    fun `the remote walks on past the greyed button`() {
        show(tv = true)
        fun walk(to: FocusDirection) {
            compose.runOnIdle { focus.moveFocus(to) }
            compose.waitForIdle()
        }
        compose.onNodeWithTag(download).performSemanticsAction(SemanticsActions.RequestFocus)
        walk(FocusDirection.Right)
        compose.onNodeWithTag("${PRIORITY_ACTION_TAG_PREFIX}${DetailAction.MarkWatched}").assertIsFocused()
        walk(FocusDirection.Left)
        compose.onNodeWithTag(download).assertIsFocused()
    }

    @Test
    fun `choosing a version that may be saved makes Download work, and back`() {
        show(tv = false)
        allowed = true
        compose.waitForIdle()
        compose.onNodeWithTag(download).assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(1, saved)
        assertEquals(0, dialogs())
        allowed = false
        compose.waitForIdle()
        compose.onNodeWithTag(download).assertIsNotEnabled()
        val spoken = compose.onNodeWithTag(download).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)
        assertEquals(listOf("${s.gridDownload}. ${s.downloadsNotSavable}"), spoken)
    }

    @Test
    fun `at twice the font and right to left the button and its reason still show`() {
        show(tv = false, fontScale = 2f, direction = LayoutDirection.Rtl)
        compose.onNodeWithTag(download).assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(s.downloadsNotSavable).assertIsDisplayed()
        compose.onNodeWithText(s.commonClose).assertIsDisplayed()
    }
}
