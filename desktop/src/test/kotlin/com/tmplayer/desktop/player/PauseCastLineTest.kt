package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cast line (T15) shows nothing for a video no title was matched to, paused or not. */
@OptIn(ExperimentalTestApi::class)
class PauseCastLineTest {
    private val item = MediaItem(chatId = 1, messageId = 1, fileId = 1, title = "Clip", sizeBytes = 0, durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0)

    @Test
    fun `an unmatched video shows no names`() = runComposeUiTest {
        setContent { Box(Modifier.fillMaxSize()) { PauseCastLine(item, paused = true) } }
        waitForIdle()
        assertEquals(0, onAllNodesWithText(",", substring = true).fetchSemanticsNodes().size)
    }
}
