package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.browse.ChatTotalsLine
import com.tmplayer.ui.browse.rememberChatTotalsLabel
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat's count and length line at the head of the desktop grid (user, 2026-12-06): shown,
 * kept to two lines in a narrow window at font scale 1.3, mirrored in a right to left layout, absent
 * while searching, and counted a page at a time for a chat of 50,000 videos.
 */
@OptIn(ExperimentalTestApi::class)
class ChatTotalsLineTest {

    private var next = 1L

    private fun video(seconds: Int) = MediaItem(
        chatId = 9, messageId = next++, fileId = 0, title = "Clip", sizeBytes = 1, durationSec = seconds,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4", caption = "",
    )

    @Test
    fun `the line is shown and fits two lines at font scale 1_3 in a narrow window`() = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) {
                    Box(Modifier.size(260.dp, 200.dp)) { ChatTotalsLine("1,204+ videos so far, at least 20h 04m") }
                }
            }
        }
        onNodeWithText("1,204+ videos so far, at least 20h 04m").assertIsDisplayed()
        val height = onNodeWithText("1,204+ videos so far, at least 20h 04m").getBoundsInRoot().let { it.bottom - it.top }
        assertTrue("two lines at most, was $height", height.value <= 2 * 20f * 1.3f + 4f)
    }

    @Test
    fun `a right to left layout draws it too`() = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.size(400.dp, 100.dp)) { ChatTotalsLine("12 videos, 2h 00m") }
                }
            }
        }
        onNodeWithText("12 videos, 2h 00m").assertIsDisplayed()
    }

    @Test
    fun `the label counts, says so far while pages come, and is gone while searching`() = runComposeUiTest {
        var items by mutableStateOf(listOf(video(60), video(120)))
        var end by mutableStateOf(false)
        var searching by mutableStateOf(false)
        var seen: String? = null
        setContent {
            TmMaterialTheme(dark = true) {
                ProvideStrings {
                    seen = rememberChatTotalsLabel(items, hidden = 0, endReached = end, searching = searching)
                }
            }
        }
        waitForIdle()
        assertEquals("2+ videos so far, at least 3m", seen)
        end = true
        waitForIdle()
        assertEquals("2 videos, 3m", seen)
        searching = true
        waitForIdle()
        assertNull(seen)
        searching = false
        items = emptyList()
        waitForIdle()
        assertNull(seen)
    }

    @Test
    fun `fifty thousand videos arriving forty at a time stay within a time bound`() = runComposeUiTest {
        val all = List(50_000) { video(90) }
        var items by mutableStateOf(all.subList(0, 40))
        var seen: String? = null
        setContent {
            TmMaterialTheme(dark = true) {
                ProvideStrings {
                    seen = rememberChatTotalsLabel(items, hidden = 0, endReached = items.size >= all.size, searching = false)
                }
            }
        }
        val started = System.nanoTime()
        for (end in 80..50_000 step 400) {
            items = all.subList(0, end)
            waitForIdle()
        }
        items = all
        waitForIdle()
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $ms ms", ms < 30_000)
        assertEquals("50,000 videos, 1,250h 00m", seen)
    }
}
