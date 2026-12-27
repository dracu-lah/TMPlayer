package com.tmplayer.ui.downloads

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** UX-D: a phone's Downloads starts with the videos: a storage line, what is running, the videos, the notes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class PhoneDownloadsOrderTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var settings: SettingsStore

    @Before
    fun clean() {
        FormFactor.override(false)
        settings = SettingsStore(rule.activity.applicationContext)
        runBlocking {
            settings.downloadsNow().forEach { settings.forgetDownload(it.chatId, it.messageId) }
            settings.cachedVideos.first().forEach { settings.forgetCachedVideo(it.chatId, it.messageId) }
        }
    }

    @After
    fun tearDown() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
    }

    private fun item(id: Long, title: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 8L * 1024 * 1024, durationSec = 3_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private fun keep(count: Int) = runBlocking {
        val dir = File(rule.activity.filesDir, "downloads").apply { mkdirs() }
        for (id in 1L..count) {
            val file = File(dir, "v$id.mp4").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(8L * 1024 * 1024) } }
            settings.noteDownload(item(id, "Harbour Lights $id"), "Weekend series", file.absolutePath)
        }
    }

    private fun show() {
        rule.setContent {
            TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}, onBrowse = {}, onDownloadSeason = {}) }
        }
        // The disk is measured off the main thread.
        repeat(12) {
            Thread.sleep(80)
            rule.waitForIdle()
        }
    }

    private fun tops(text: String) = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot.top }

    private val half get() = rule.onRoot().fetchSemanticsNode().boundsInRoot.height / 2

    @Test
    fun `the first video starts above half the screen`() {
        keep(3)
        show()
        val first = tops("Harbour Lights").minOrNull()
        assertTrue("first video at $first, half the screen is $half", first != null && first < half)
    }

    @Test
    fun `the running download comes before the videos`() {
        keep(1)
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item(90, "Mountain railway"), "Travel clips"),
                downloadedBytes = 3L * 1024 * 1024, totalBytes = 8L * 1024 * 1024, stage = OfflineDownloads.Stage.Running,
            ),
        )
        show()
        val running = tops("Mountain railway").minOrNull()
        val kept = tops("Harbour Lights").minOrNull()
        assertTrue("running $running above the video $kept", running != null && kept != null && running < kept && running < half)
    }

    private fun startRunning() = OfflineDownloads.note(
        OfflineDownloads.Progress(
            request = DownloadRequest.from(item(90, "Mountain railway"), "Travel clips"),
            downloadedBytes = 3L * 1024 * 1024, totalBytes = 8L * 1024 * 1024, stage = OfflineDownloads.Stage.Running,
        ),
    )

    private fun runningStandsAboveStorage() {
        val running = tops("Mountain railway").minOrNull()
        val storage = tops(L.downloadsFreeUpSpace).minOrNull()
        assertTrue("running $running above the storage line $storage", running != null && storage != null && running < storage)
    }

    @Test
    fun `the running download stands above the storage line`() {
        keep(1)
        startRunning()
        show()
        runningStandsAboveStorage()
    }

    @Test
    fun `it does so at twice the text size`() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        keep(1)
        startRunning()
        show()
        runningStandsAboveStorage()
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-port-xhdpi")
    fun `Pause and Cancel are whole words on a narrow phone at twice the text size`() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        startRunning()
        show()
        for (word in listOf(L.commonPause, L.commonCancel)) {
            val node = rule.onAllNodesWithText(word, useUnmergedTree = true).fetchSemanticsNodes().first()
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val layout = results.single()
            assertTrue("$word is cut", layout.lineCount == 1 && !layout.isLineEllipsized(0))
        }
    }

    @Test
    fun `a download started while the page is open comes into sight`() {
        keep(3)
        show()
        startRunning()
        rule.waitForIdle()
        runningStandsAboveStorage()
    }

    @Test
    fun `the chart is inside Free up space, not on the page`() {
        keep(1)
        show()
        val donut = SemanticsMatcher("the storage ring") { it.config.getOrElse(SemanticsProperties.TestTag) { "" } == "usage-donut" }
        assertTrue("no ring on the page", rule.onAllNodes(donut, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue("Free up space is on the line", tops(L.downloadsFreeUpSpace).any { it < half })
    }
}
