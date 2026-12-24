package com.tmplayer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.noHeroHeld
import com.tmplayer.ui.browse.rememberSavedPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The desktop's carousel on the last run's pages: found only in the rows, and "none" held for the visit. */
@OptIn(ExperimentalTestApi::class)
class HomeSavedPagesTest {

    private fun film(chatId: Long, name: String) = MediaItem(
        chatId = chatId, messageId = 1, fileId = chatId.toInt(), title = "$name.2019.1080p.mkv", sizeBytes = 900_000_000,
        durationSec = 7_200, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        fileName = "$name.2019.1080p.mkv",
    )

    private val shown = film(7, "Night.Train")
    private val locked = film(8, "Paper.Moons")

    private fun art(vararg items: MediaItem) = items.associateBy { SettingsStore.progressKey(it.chatId, it.messageId) }

    @Test
    fun `a locked chat's saved page is not found, even with its picture still held`() = runComposeUiTest {
        val keys = listOf(locked, shown).map { FeaturedPick(ShelfEntry.File(it)).key }
        val record = ResumeRecord(
            chatId = 7, messageId = 1, fileId = 7, title = "Night", chatTitle = "Films", sizeBytes = 900_000_000,
            durationSec = 7_200, positionMs = 600_000, durationMs = 7_200_000, updatedAt = 3,
        )
        var rows by mutableStateOf(listOf<HomeRow>(HomeRow.Continue(listOf(record))))
        var pages: List<FeaturedPick>? = null
        setContent { pages = rememberSavedPages(keys, rows, art(shown, locked)) }
        waitForIdle()
        assertEquals(listOf(7L), pages!!.map { it.item.chatId })
        rows = emptyList()
        waitForIdle()
        assertNull(pages)
    }

    @Test
    fun `none stays none for the visit, until it is forgotten`() = runComposeUiTest {
        var saved by mutableStateOf<List<String>?>(emptyList())
        var held = false
        setContent { held = noHeroHeld(saved) }
        waitForIdle()
        assertEquals(true, held)
        saved = listOf("a")
        waitForIdle()
        assertEquals("pages found now wait for the next visit", true, held)
        saved = null
        waitForIdle()
        saved = listOf("a")
        waitForIdle()
        assertEquals(false, held)
    }
}
