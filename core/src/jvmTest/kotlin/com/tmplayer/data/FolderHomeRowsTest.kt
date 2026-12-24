package com.tmplayer.data

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's folder video rows: only the added ones, only what the gate lets through. */
class FolderHomeRowsTest {

    private fun video(chatId: Long, messageId: Long, date: Int) = MediaItem(
        chatId = chatId, messageId = messageId, fileId = messageId.toInt(), title = "Holiday $messageId.mp4", sizeBytes = 1,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = "Holiday $messageId.mp4",
    )

    private fun folder(id: Int) = ChatFolderSummary(id, "Folder $id", "Custom")

    private fun read(vararg videos: MediaItem, loaded: Boolean = true) = HomeRows.FolderRead(videos.toList(), loaded)

    private fun rows(
        layout: HomeLayout,
        folders: List<ChatFolderSummary>,
        chats: Map<Int, List<Long>>,
        reads: Map<Int, HomeRows.FolderRead> = emptyMap(),
    ) = HomeRows.folderRows(layout, folders, chats, reads)

    @Test
    fun `no row comes by itself, however many folders`() {
        for (count in listOf(0, 1, 2, 30)) {
            val folders = (2 until 2 + count).map(::folder)
            val chats = folders.associate { it.id to listOf(1L) }
            assertTrue(rows(HomeLayout(), folders, chats).isEmpty())
        }
    }

    @Test
    fun `added folders stand in the order added, twelve at most`() {
        val folders = (2..31).map(::folder)
        val added = HomeLayout(folders = folders.map { it.id }.reversed())
        val built = rows(added, folders, folders.associate { it.id to listOf(1L) })
        assertEquals((31 downTo 20).toList(), built.map { it.folderId })
        assertTrue(built.none { it.loaded })
    }

    @Test
    fun `a gone, switched off, hidden or empty folder has no row`() {
        val folders = listOf(folder(2), folder(3), folder(4))
        val layout = HomeLayout(folders = listOf(2, 3, 4, 9), off = setOf(HomeOrder.folderKey(2)))
        val built = rows(layout, folders, mapOf(2 to listOf(1L), 3 to emptyList(), 4 to listOf(1L)), mapOf(4 to read()))
        assertTrue(built.isEmpty())
    }

    @Test
    fun `a video of a chat the gate left out is never shown, and the viewer's name heads the row`() {
        val layout = HomeLayout(folders = listOf(2), rowNames = mapOf("folder-2" to "Lessons"))
        val built = rows(layout, listOf(folder(2)), mapOf(2 to listOf(1L)), mapOf(2 to read(video(1, 5, 50), video(7, 6, 60))))
        val row = built.single()
        assertEquals("Lessons", row.title)
        assertEquals("Folder 2", row.folderName)
        assertEquals(listOf(1L), row.entries.map { (it as ShelfEntry.File).item.chatId })
        assertEquals(listOf(1L), row.chatIds)
    }

    @Test
    fun `the rows stand under Folders, and repeat what another row shows`() {
        val chat = ChatSummary(1L, "Chat", null, 0, ChatKind.Channel)
        val item = video(1, 5, 50)
        val folders = listOf(folder(2), folder(3))
        val layout = HomeLayout(folders = listOf(2))
        val videos = rows(layout, folders, mapOf(2 to listOf(1L)), mapOf(2 to read(item)))
        val built = HomeRows.build(
            emptyList(), listOf(chat), mapOf(1L to listOf(item)), listOf(item), recentMinStarred = 1,
            layout = layout, folders = folders, folderVideos = videos,
        )
        val keys = built.map { it.key }
        assertEquals(listOf("recent", "folders", "folder-2", "chat-1"), keys)
    }

    @Test
    fun `stored ids and names survive garbage`() {
        assertEquals(listOf(4, 2), HomeLayout.folderIds("4,x,-1,,2,4,99999999999"))
        val names = mapOf("folder-2" to "A, b", "folder-3" to "C")
        assertEquals(names, HomeLayout.rowNames(HomeLayout.encodeRowNames(names)))
        assertEquals(emptyMap<String, String>(), HomeLayout.rowNames("nonsense\nchat-1\tX\nfolder-2\t   \n\u0000\t\u0000"))
        assertTrue(HomeLayout.rowNames("folder-2\t" + "n".repeat(500_000)).getValue("folder-2").length <= HomeLayout.NAME_MAX)
    }

    @Test
    fun `Edit Home lists the added folders under Folders`() {
        val keys = HomeOrder.editorRows(emptyList(), emptyList(), folders = true, added = listOf(folder(3))).map { it.key }
        assertEquals(keys.indexOf("folders") + 1, keys.indexOf("folder-3"))
    }

    private fun cache(rows: List<HomeRow>) = HomeCache.Snapshot(
        loaded = emptyMap(), recent = null, partial = emptySet(), art = emptyMap(), savedAt = 10L, rows = rows,
    )

    @Test
    fun `the saved Home keeps a folder row`() {
        val row = HomeRow.FolderVideos(2, "Lessons", "Folder 2", listOf(ShelfEntry.File(video(1, 5, 50))), true, listOf(1L), fetched = 1)
        val back = HomeCache.decodeBinary(HomeCache.encodeBinary(cache(listOf(row))))!!.rows.single() as HomeRow.FolderVideos
        assertEquals(row.copy(entries = back.entries), back)
        assertEquals(listOf("1-5"), back.entries.map { (it as ShelfEntry.File).item.let { i -> "${i.chatId}-${i.messageId}" } })
    }

    @Test
    fun `a version 5 file is still read`() {
        val now = HomeCache.encodeBinary(cache(listOf(HomeRow.Folders(listOf(folder(2).copy(color = 3))))))
        // Version 5 ends at the rows: without the two "none" bytes version 7 added after them.
        val bytes = now.copyOf(now.size - 2)
        bytes[4] = 5
        var sum = -0x7ee3623b
        for (i in 9 until bytes.size) sum = (sum xor (bytes[i].toInt() and 0xFF)) * 0x01000193
        ByteBuffer.wrap(bytes, 5, 4).putInt(sum)
        val back = HomeCache.decodeBinary(bytes)
        assertNotNull(back)
        assertEquals(3, (back!!.rows.single() as HomeRow.Folders).folders.single().color)
    }
}
