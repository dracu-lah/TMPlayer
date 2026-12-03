package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The chat listings kept between launches read back as they were written, and go on sign out. */
class ChatGridDiskTest {

    @Test
    fun aKeptListingReadsBackWhole() {
        val dir = Files.createTempDirectory("grids").toFile()
        try {
            val disk = ChatGridDisk(dir.resolve("chat-grids.json"))
            val item = MediaItem(
                chatId = 9, messageId = 77, fileId = 5, title = "Harbour Days", sizeBytes = 1_000, durationSec = 60,
                mimeType = "video/mp4", thumbnailFileId = 3, miniThumbnail = byteArrayOf(1, 2), date = 10, fileName = "a.mp4",
            )
            val archive = ArchiveFile(9, 70, 6, "set.zip", 2_000, 9, ArchiveKind.Zip)
            val grid = ChatGrid(
                items = listOf(item),
                cursors = MediaCursors(video = 77, document = 70, animation = 0, animationDone = true),
                endReached = false,
                archives = listOf(archive),
                selfDestructing = 2,
                scrollIndex = 12,
                scrollOffset = 40,
            )
            disk.save(listOf(SavedGrid(9, 3, grid, 1234)), Accounts.stamp)
            val back = ChatGridDisk(dir.resolve("chat-grids.json")).load().single()
            assertEquals(9L, back.chatId)
            assertEquals(3, back.topicId)
            assertEquals(1234L, back.savedAt)
            assertEquals(grid.cursors, back.grid.cursors)
            assertEquals(grid.archives, back.grid.archives)
            assertEquals(12, back.grid.scrollIndex)
            assertEquals(77L, back.grid.items.single().messageId)
            assertTrue(back.grid.items.single().miniThumbnail!!.contentEquals(byteArrayOf(1, 2)))
            disk.clear()
            assertFalse(dir.resolve("chat-grids.json").exists())
            assertTrue(disk.load().isEmpty())
            assertTrue("an unreadable file is no listing", ChatGridDisk.decode("{nope").isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * HX97 (2026-12-03): profile pictures turned into video posters and back. A TDLib file id is
     * the running client's number; the listings and Home kept on the disk were drawn by a later
     * client (the next launch, or another profile after a switch) with the old numbers, which name
     * other files there: a chat's photo on a video's card. Another client's picture ids are dropped
     * on reading; the inline preview (bytes) stays, and the video's own id is kept for the player,
     * which checks it ([Td.fileIdFits]).
     */
    @Test
    fun pictureIdsOfAnotherClientAreDroppedOnReading() {
        val item = MediaItem(
            chatId = 9, messageId = 77, fileId = 5, title = "Harbour Days", sizeBytes = 1_000, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 3, miniThumbnail = byteArrayOf(1, 2), date = 10, fileName = "a.mp4",
            albumPhotoFileId = 8,
        )
        val grid = ChatGrid(items = listOf(item), cursors = MediaCursors(), endReached = false)
        val gridText = ChatGridDisk.encode(listOf(SavedGrid(9, 0, grid, 1)))
        val homeText = HomeCache.encode(HomeCache.Snapshot(mapOf(9L to listOf(item.copy(versions = listOf(item)))), listOf(item), emptySet(), mapOf("k" to item), 1L))
        // The same client reads its own ids back as they were.
        assertEquals(3, ChatGridDisk.decode(gridText).single().grid.items.single().thumbnailFileId)
        assertEquals(3, HomeCache.decode(homeText)!!.loaded.getValue(9L).single().thumbnailFileId)
        val before = FileIdScope.generation
        try {
            FileIdScope.started(before + 1)
            val fromGrid = ChatGridDisk.decode(gridText).single().grid.items.single()
            assertEquals(0, fromGrid.thumbnailFileId)
            assertEquals(0, fromGrid.albumPhotoFileId)
            assertEquals(5, fromGrid.fileId)
            assertTrue(fromGrid.miniThumbnail!!.contentEquals(byteArrayOf(1, 2)))
            val home = HomeCache.decode(homeText)!!
            val listed = home.loaded.getValue(9L).single()
            assertEquals(0, listed.thumbnailFileId)
            assertEquals(0, listed.versions.single().thumbnailFileId)
            assertEquals(0, home.recent!!.single().thumbnailFileId)
            assertEquals(0, home.art.getValue("k").albumPhotoFileId)
            // A cache from before the stamp was written is another client's too.
            val unstamped = gridText.replace(Regex("\"ids\":\"[^\"]*\","), "")
            FileIdScope.started(before)
            assertEquals(0, ChatGridDisk.decode(unstamped).single().grid.items.single().thumbnailFileId)
        } finally {
            FileIdScope.started(before)
        }
    }

    /**
     * HX96 review (2026-12-03): the stamp keeps this process, not only the client generation. Every
     * run counts its clients from the same start, so the first client of the next launch has the
     * generation of this one; TDLib's file database does not keep the integer ids across restarts
     * ([FileIdScope]), so a cache written by an earlier run with the same generation must still
     * drop its picture ids.
     */
    @Test
    fun anEarlierRunWithTheSameGenerationIsAnotherClient() {
        val item = MediaItem(
            chatId = 9, messageId = 78, fileId = 5, title = "Harbour Days", sizeBytes = 1_000, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 3, miniThumbnail = byteArrayOf(1), date = 10, fileName = "a.mp4",
        )
        val grid = ChatGrid(items = listOf(item), cursors = MediaCursors(), endReached = false)
        val gridText = ChatGridDisk.encode(listOf(SavedGrid(9, 0, grid, 1)))
        val token = FileIdScope.token
        assertTrue(token.endsWith(":${FileIdScope.generation}"))
        assertTrue(token.substringBeforeLast(':').isNotBlank())
        val earlierRun = gridText.replace(token, "earlier-run:${FileIdScope.generation}")
        assertTrue(earlierRun != gridText)
        assertEquals(3, ChatGridDisk.decode(gridText).single().grid.items.single().thumbnailFileId)
        val read = ChatGridDisk.decode(earlierRun).single().grid.items.single()
        assertEquals(0, read.thumbnailFileId)
        assertEquals(5, read.fileId)
    }
}
