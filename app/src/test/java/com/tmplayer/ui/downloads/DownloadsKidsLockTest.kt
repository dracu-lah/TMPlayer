package com.tmplayer.ui.downloads

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.tmplayer.data.ChatGate
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Under the kids lock the Downloads page names nothing from a chat the lock leaves out. */
// A tall screen: the page is a lazy list, so a row below the fold is never drawn, and "not named" would
// then pass for a row that is only further down.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h2000dp-port-xhdpi")
class DownloadsKidsLockTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private lateinit var settings: SettingsStore

    private val cache = object : com.tmplayer.data.TdFiles {
        override suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int) = storedFileId
        override suspend fun deleteFile(fileId: Int) = Unit
        override suspend fun localDownloadedBytes(fileId: Int) = 1_000_000L
        override suspend fun localPathAnyway(fileId: Int): String? = null
    }

    @Before
    fun clean() {
        FormFactor.override(false)
        settings = SettingsStore(rule.activity.applicationContext)
        runBlocking {
            settings.cachedVideos.first().forEach { settings.forgetCachedVideo(it.chatId, it.messageId) }
        }
    }

    @After
    fun tearDown() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        ChatGate.set(null)
    }

    private fun item(chat: Long, id: Long, title: String) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 2_000_000, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private fun shown(title: String) = rule.onAllNodesWithText(title, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    /** The disk is measured off the main thread: real time until [title] is drawn. */
    private fun waitFor(title: String) {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.waitForIdle()
            if (shown(title) > 0) return
            Thread.sleep(50)
        }
        error("$title never appeared")
    }

    private fun show(allowed: Set<Long>?) {
        ChatGate.set(allowed)
        runBlocking {
            settings.rememberCachedVideo(item(7, 1, "Hidden saved walk"), "Grown ups")
            settings.rememberCachedVideo(item(99, 2, "Open saved walk"), "Cartoons")
        }
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item(7, 3, "Hidden arriving clip"), "Grown ups"),
                downloadedBytes = 10, totalBytes = 100, stage = OfflineDownloads.Stage.Paused,
            ),
        )
        rule.setContent { TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}, tdFiles = cache) } }
    }

    @Test
    fun `under the lock neither a saved nor an arriving video of another chat is named`() {
        show(setOf(99L))
        waitFor("Open saved walk")
        assertEquals(0, shown("Hidden saved walk"))
        assertEquals(0, shown("Hidden arriving clip"))
    }

    @Test
    fun `without the lock the owner sees them all`() {
        show(null)
        waitFor("Hidden arriving clip")
        waitFor("Open saved walk")
        waitFor("Hidden saved walk")
    }
}
