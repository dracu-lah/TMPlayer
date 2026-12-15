package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.AndroidPaths
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The guard on Storage's Clear (UR-07 review): a download ticked is asked about first, Keep them
 * leaves everything, Confirm hands the Downloads group to the clear, and with Downloads unticked
 * Clear asks nothing and never names it. The page counts whole groups, so the review's own
 * question (which counts items) could not do this.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h3000dp-xhdpi")
class SettingsStorageClearTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var download: File
    private var cleared: Set<FreeUpReview.Group>? = null

    @Before
    fun seed() {
        val folder = File(context.filesDir, "clear-test").apply { mkdirs() }
        download = File(folder, "Video 1.mp4").apply { writeBytes(ByteArray(2 * 1024 * 1024)) }
        val item = MediaItem(
            chatId = 1L, messageId = 1L, fileId = 1, title = "Video 1", sizeBytes = download.length(),
            durationSec = 0, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        runBlocking { SettingsStore(context).noteDownload(item, "Chat", download.path) }
        File(AndroidPaths.cacheDir(context), "videos").deleteRecursively()
    }

    @After
    fun clean() {
        File(AndroidPaths.cacheDir(context), "videos").deleteRecursively()
    }

    private fun stray() {
        val videos = File(AndroidPaths.cacheDir(context), "videos").apply { mkdirs() }
        File(videos, "stray.mp4").writeBytes(ByteArray(256 * 1024) { 1 })
    }

    private fun show() {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(
                        chats = emptyList(),
                        onLoggedOut = {},
                        initialPage = SettingsPage.Storage,
                        accountFolders = emptyList(),
                        onClearStorage = { cleared = it },
                    )
                }
            }
        }
        rule.waitUntil(15_000) {
            rule.waitForIdle()
            rule.onAllNodesWithTag("usage-row").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The Downloads part is the last row (largest first, Downloads last). */
    private fun tickDownloads() {
        val rows = rule.onAllNodesWithTag("usage-row")
        rows[rows.fetchSemanticsNodes().size - 1].performClick()
        rule.waitForIdle()
    }

    @Test
    fun `Downloads ticked, Clear asks with the size, Keep them clears nothing and keeps the file`() {
        show()
        tickDownloads()
        rule.onNodeWithTag("usage-clear").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete your downloads?").assertExists()
        rule.onNode(hasText("MB", substring = true) and hasText("deleted from this device", substring = true)).assertExists()
        rule.onNodeWithText("Keep them").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Delete your downloads?").assertCountEquals(0)
        assertNull("nothing was handed to the clear", cleared)
        assertTrue("the download is still there", download.exists())
    }

    @Test
    fun `Downloads ticked, Confirm hands the Downloads group to the clear`() {
        show()
        tickDownloads()
        rule.onNodeWithTag("usage-clear").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Delete and free up", substring = true)).performClick()
        rule.waitForIdle()
        assertEquals(setOf(FreeUpReview.Group.Downloads), cleared)
    }

    @Test
    fun `Downloads unticked, Clear asks nothing, never names Downloads and leaves the download`() {
        stray()
        show()
        rule.onNodeWithTag("usage-clear").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Delete your downloads?").assertCountEquals(0)
        val groups = cleared
        assertTrue("something was cleared: $groups", !groups.isNullOrEmpty())
        assertTrue("Downloads was not: $groups", FreeUpReview.Group.Downloads !in groups.orEmpty())
        assertTrue("the download is still there", download.exists())
    }
}
