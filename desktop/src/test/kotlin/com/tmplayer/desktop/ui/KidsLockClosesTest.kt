package com.tmplayer.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import java.nio.file.Files
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A video or an open chat the kids lock leaves out closes as the lock starts. */
@OptIn(ExperimentalTestApi::class)
class KidsLockClosesTest {

    private val dir = Files.createTempDirectory("tm-kids-closes")
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME).toFile()))
    private val state = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME).toFile())),
    )

    private fun item(chat: Long) = MediaItem(
        chatId = chat, messageId = 5, fileId = 5, title = "Clip", sizeBytes = 1, durationSec = 0,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    @Test
    fun `a playing video and an open chat close when the lock starts`() = runComposeUiTest {
        ChatGate.set(null)
        try {
            state.openChat(ChatSummary(id = 2, title = "Busy", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel))
            state.nowPlaying = PlayRequest(item(2), startFromBeginning = false, chatTitle = "Busy")
            setContent { KidsLockCloses(state) }
            waitForIdle()
            assertNotNull(state.nowPlaying)
            ChatGate.set(setOf(1L))
            waitForIdle()
            assertNull(state.nowPlaying)
            assertNull(state.openChat)
        } finally {
            ChatGate.set(null)
        }
    }
}
