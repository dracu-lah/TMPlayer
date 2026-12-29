package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A video the viewer renamed is found by the new title and still by its file name. */
class RenamedSearchTest {

    @After
    fun tidy() = VideoCorrections.set(emptyMap())

    private val video = MediaItem(
        chatId = 1, messageId = 1, fileId = 1, title = "clip_0001.mp4", sizeBytes = 1, durationSec = 600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip_0001.mp4",
    )

    private fun rename() = VideoCorrections.set(mapOf(video.id to VideoCorrection(title = "Garden lesson")))

    @Test
    fun `a search inside a chat finds it by either name`() {
        rename()
        for (words in listOf("garden less", "clip 0001")) {
            assertEquals(listOf(video), ChatSearch.local(listOf(video), 1, words))
            assertEquals(listOf(video), ChatSearch.rank(listOf(video), words))
            assertTrue(ChatSearch.matches(video, words))
        }
    }

    @Test
    fun `a search over all chats finds it by either name`() {
        rename()
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.resetForTest(Accounts.stamp)
        LibraryIndex.note(listOf(video))
        for (words in listOf("garden", "clip 0001")) {
            assertEquals(listOf(video), GlobalSearch.localVideos(listOf(video), GlobalSearch.parse(words)))
            // And among the videos kept from earlier runs.
            val kept = runBlocking { LibraryIndex.search(GlobalSearch.parse(words)) }
            assertEquals(listOf(video.id), kept.map { it.id })
        }
        LibraryIndex.resetForTest(Accounts.stamp)
    }

    @Test
    fun `a rename undone is no longer searched`() {
        rename()
        VideoCorrections.set(emptyMap())
        assertEquals(emptyList<MediaItem>(), ChatSearch.local(listOf(video), 1, "garden"))
    }
}
