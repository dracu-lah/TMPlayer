package com.tmplayer.ui.browse

import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.LibraryQuery
import com.tmplayer.data.MediaItem
import com.tmplayer.data.VideoCorrection
import com.tmplayer.data.VideoCorrections
import com.tmplayer.online.Genre
import com.tmplayer.ui.online.rememberMatched
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** What the index learnt once and must not go on answering. */
class LibraryStaleTest {

    @get:Rule
    val compose = createComposeRule()

    private val item = MediaItem(
        chatId = 1, messageId = 1, fileId = 1, title = "clip.mp4", sizeBytes = 1, durationSec = 600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4",
    )

    @Before
    fun fill() {
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        VideoCorrections.set(emptyMap())
        LibraryIndex.resetForTest(Accounts.stamp)
        LibraryIndex.note(listOf(item))
    }

    @After
    fun tidy() {
        VideoCorrections.set(emptyMap())
        LibraryIndex.resetForTest(Accounts.stamp)
    }

    private fun ask(query: LibraryQuery = LibraryQuery()) = runBlocking { LibraryIndex.query(query) }

    @Test
    fun `a video marked 18+ since it was listed is not picked, and the index learns it`() {
        val browse = LibraryBrowse(open = { _, _ -> item.copy(sensitive = true) })
        runBlocking { browse.pickOne(emptySet()) }
        assertNull(browse.pick?.item)
        assertEquals(0, ask().hits.size)
    }

    @Test
    fun `a deleted video makes the Unwatched row read again`() {
        val before = LibraryIndex.removals.value
        val key = unwatchedKey(emptySet(), null, null, before, 1)
        LibraryIndex.remove(1, listOf(1L))
        assertNotEquals(key, unwatchedKey(emptySet(), null, null, LibraryIndex.removals.value, 1))
    }

    @Test
    fun `Wrong match takes the genres off`() {
        LibraryIndex.setGenres(mapOf(item.id to (1L shl Genre.Comedy.bit)), (System.currentTimeMillis() / 1000).toInt())
        assertEquals(1, ask().withGenre)
        VideoCorrections.set(mapOf(item.id to VideoCorrection(wrongMatch = true)))
        compose.setContent { rememberMatched(item) }
        compose.waitUntil(5_000) { ask().withGenre == 0 }
    }
}
