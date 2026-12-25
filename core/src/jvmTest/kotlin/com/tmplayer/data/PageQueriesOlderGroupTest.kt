package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The kept listings of an upgraded group: live changes, the gate and the copy on the disk. */
class PageQueriesOlderGroupTest {

    private val chat = -1_000_000_000_055L
    private val older = -77L
    private val key = QueryKey.ChatMedia(chat)

    private fun video(chatId: Long, id: Long) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "v$id", sizeBytes = 1_000, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = "v$id.mp4",
    )

    private val grid = ChatGrid(
        items = listOf(video(chat, 5), video(older, 5), video(older, 4)),
        cursors = MediaCursors(video = 4, older = older),
        endReached = false,
    )

    private fun kept() = PageQueries.cache.data<ChatGrid>(key)!!.items.map { it.chatId to it.messageId }

    @After
    fun tearDown() {
        ChatGate.set(null)
        PageQueries.cache.remove { it.chatId == chat }
    }

    @Test
    fun theOldGroupsDeletionsCountAndItsPostsDoNot() {
        PageQueries.cache.put(key, grid)
        PageQueries.apply(VideoBatch(older, listOf(video(older, 9)), emptySet(), setOf(5L)))
        assertEquals(listOf(chat to 5L, older to 4L), kept())
        PageQueries.apply(VideoBatch(chat, emptyList(), emptySet(), setOf(4L)))
        assertEquals(listOf(chat to 5L, older to 4L), kept())
    }

    @Test
    fun aHiddenOldGroupLeavesTheKeptListingAndTheRestoredOne() {
        ChatGate.set(null)
        PageQueries.cache.put(key, grid)
        ChatGate.set(setOf(chat))
        PageQueries.hideOlderGroups()
        assertEquals(listOf(chat to 5L), kept())

        PageQueries.cache.remove { it.chatId == chat }
        PageQueries.restore(listOf(SavedGrid(chat, 0, grid, 1)))
        assertEquals(listOf(chat to 5L), kept())

        PageQueries.cache.remove { it.chatId == chat }
        ChatGate.set(setOf(chat, older))
        PageQueries.restore(listOf(SavedGrid(chat, 0, grid, 1)))
        assertEquals(3, kept().size)
    }
}
