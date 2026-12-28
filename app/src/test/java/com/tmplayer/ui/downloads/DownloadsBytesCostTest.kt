package com.tmplayer.ui.downloads

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What a download's byte step costs the Downloads page (FM7): the progress is read by the row that
 * shows it and nowhere else, so the page is not composed again however often the figures move.
 * Counted by the compiler's own trace markers, one per composable run.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DownloadsBytesCostTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var page = 0
    private var rows = 0
    private var tracing = false

    private val tracer = object : CompositionTracer {
        override fun isTraceInProgress() = tracing
        override fun traceEventEnd() = Unit
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            if (info.startsWith("com.tmplayer.ui.downloads.DownloadsScreen (")) page++
            if (info.startsWith("com.tmplayer.ui.downloads.ActiveDownloadCard (") ||
                info.startsWith("com.tmplayer.ui.downloads.TvActiveRow (")
            ) {
                rows++
            }
        }
    }

    @Before
    fun clean() {
        val settings = SettingsStore(rule.activity.applicationContext)
        runBlocking {
            settings.downloadsNow().forEach { settings.forgetDownload(it.chatId, it.messageId) }
            settings.cachedVideos.first().forEach { settings.forgetCachedVideo(it.chatId, it.messageId) }
        }
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        Composer.setTracer(tracer)
    }

    @After
    fun tearDown() {
        tracing = false
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun item(id: Long, title: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 812L * 1024 * 1024, durationSec = 3_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private fun queue(id: Long, mb: Long, stage: OfflineDownloads.Stage = OfflineDownloads.Stage.Running) =
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item(id, "Railway $id"), "Travel clips"),
                downloadedBytes = mb * 1024 * 1024, totalBytes = 812L * 1024 * 1024, stage = stage,
                order = id,
            ),
        )

    private fun settle() = repeat(8) {
        Thread.sleep(60)
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun step() {
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun show(tv: Boolean) {
        FormFactor.override(tv)
        Motion.reduced = true
        queue(1, 100)
        queue(2, 200)
        rule.mainClock.autoAdvance = false
        rule.setContent { TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}) } }
        settle()
    }

    private fun shows(text: String) =
        rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun tenByteSteps() {
        page = 0
        rows = 0
        tracing = true
        repeat(10) {
            queue(1, 101L + it)
            step()
        }
        tracing = false
        println("FM7| 10 byte steps of one file: page composed $page times, rows $rows times")
    }

    @Test
    fun `a phone composes the row that moved and not the page`() {
        show(tv = false)
        tenByteSteps()
        assertEquals("page", 0, page)
        assertEquals("rows", 10, rows)
        assertTrue("the row shows the new figure", shows(Translator.messages.formatter.bytes(110L * 1024 * 1024)))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television composes the row that moved and not the page`() {
        show(tv = true)
        tenByteSteps()
        assertEquals("page", 0, page)
        assertEquals("rows", 10, rows)
        assertTrue("the row shows how far it is now", shows(Translator.messages.formatter.percent((110f / 812f).toDouble())))
    }

    @Test
    fun `a stage change still reaches the page, and the order stays`() {
        show(tv = false)
        queue(1, 110)
        step()
        page = 0
        tracing = true
        queue(1, 110, OfflineDownloads.Stage.Paused)
        queue(2, 200, OfflineDownloads.Stage.Paused)
        step()
        tracing = false
        assertTrue("the page heard of it", page > 0)
        assertTrue("the heading says so", shows(L.downloadsPaused))
    }

    @Test
    fun `the remote stays on its row while the bytes run`() {
        show(tv = true)
        fun focused() = rule.onAllNodes(SemanticsMatcher("focused") { it.config.getOrNull(SemanticsProperties.Focused) == true })
            .fetchSemanticsNodes().map { it.id }
        val before = focused()
        tenByteSteps()
        assertEquals(before, focused())
    }

    @Test
    fun `a row that fails while the bytes run says why`() {
        show(tv = false)
        queue(1, 101)
        OfflineDownloads.stage(2, OfflineDownloads.Stage.Failed, failure = "The line dropped")
        step()
        queue(1, 110)
        step()
        assertTrue("the failed row", shows("The line dropped"))
        assertTrue("the other goes on", shows(Translator.messages.formatter.bytes(110L * 1024 * 1024)))
    }

    @Test
    fun `a row that leaves the queue while the bytes run is gone`() {
        show(tv = false)
        queue(1, 101)
        OfflineDownloads.forget(2)
        step()
        queue(1, 110)
        step()
        settle()
        assertFalse("the finished row", shows("Railway 2"))
        assertTrue("the other goes on", shows(Translator.messages.formatter.bytes(110L * 1024 * 1024)))
    }

    @Test
    fun `an open menu keeps up with the bytes and closes with its row`() {
        show(tv = true)
        rule.onNodeWithTag(TV_CARD_TAG + "active_1").performSemanticsAction(SemanticsActions.OnLongClick)
        settle()
        assertTrue("the menu is up", shows(L.commonCancel))
        tenByteSteps()
        assertEquals("page", 0, page)
        assertTrue("still up", shows(L.commonCancel))
        val now = Translator.messages.formatter.percent((110f / 812f).toDouble())
        assertEquals("the row and the menu", 2, rule.onAllNodesWithText(now, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        OfflineDownloads.forget(1)
        step()
        settle()
        assertFalse("closed with its row", shows(L.commonCancel))
    }

    @Test
    fun `a picked video stays picked while the bytes run`() {
        val settings = SettingsStore(rule.activity.applicationContext)
        val file = File(rule.activity.filesDir, "kept.mp4").apply { writeBytes(ByteArray(64)) }
        runBlocking { settings.noteDownload(item(9, "Harbour lights"), "Travel clips", file.absolutePath) }
        FormFactor.override(false)
        Motion.reduced = true
        queue(1, 100)
        rule.mainClock.autoAdvance = false
        rule.setContent { TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}) } }
        settle()
        rule.onNodeWithText("Harbour lights", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
        settle()
        rule.onNode(isToggleable()).assertIsOn()
        tenByteSteps()
        assertEquals("page", 0, page)
        rule.onNode(isToggleable()).assertIsOn()
    }

}
