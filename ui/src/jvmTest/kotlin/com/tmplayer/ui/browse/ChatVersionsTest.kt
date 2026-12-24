package com.tmplayer.ui.browse

import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** O-02: the video page asks its own chat once for more versions of a film. */
class ChatVersionsTest {

    @Before
    fun clear() {
        ChatVersions.clearForTest()
    }

    private fun video(id: Long, name: String, size: Long = id * 1_000_000_000, chat: Long = 7) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = size,
        durationSec = 5_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    private val playing = video(1, "Quiet.Coast.2021.1080p.mkv")
    private val small = video(2, "Quiet.Coast.2021.720p.mkv")
    private val asked = mutableListOf<String>()

    private suspend fun find(item: MediaItem, page: List<MediaItem>?) = ChatVersions.find(item) { title, _ ->
        asked += title
        page?.let { MediaPage(it, MediaCursors(), endReached = true) }
    }

    @Test
    fun `the chat is asked once for a video, and its versions kept`() = runBlocking {
        val other = video(3, "Night.Ferry.2020.mkv")
        val found = find(playing, listOf(playing, small, other))
        assertEquals(listOf(1L, 2L), found.versions.map { it.messageId })
        // The page's facts stay on the video itself.
        assertEquals(playing.sizeBytes, found.sizeBytes)
        assertEquals(listOf(1L, 2L), find(playing, null).versions.map { it.messageId })
        // The other version's page, after a pick: the same film, asked already.
        assertEquals(setOf(1L, 2L), find(small, null).versions.map { it.messageId }.toSet())
        assertEquals(listOf("Quiet Coast"), asked)
        assertEquals(listOf(1L, 2L), ChatVersions.known(playing).versions.map { it.messageId })
    }

    @Test
    fun `no year, an episode or no chat asks nothing`() = runBlocking {
        for (item in listOf(video(1, "Holiday clip.mp4"), video(1, "Harbour.S01E02.2021.mkv"), video(1, "Quiet.Coast.2021.mkv", chat = 0))) {
            assertSame(item, find(item, listOf(small)))
        }
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `no answer is asked again, and the same file twice is no version`() = runBlocking {
        assertSame(playing, find(playing, null))
        assertSame(playing, find(playing, listOf(playing, playing.copy(messageId = 9))))
        assertEquals(2, asked.size)
    }
}
