package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Home's Folders row: when it stands, where it stands in a stored order, and what it keeps. */
class HomeFoldersTest {

    private fun folder(id: Int, title: String = "Folder $id") = ChatFolderSummary(id, title)

    private val channel = ChatSummary(1L, "Chat 1", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    private fun build(folders: List<ChatFolderSummary>, layout: HomeLayout = HomeLayout(), channels: List<ChatSummary> = listOf(channel)) =
        HomeRows.build(emptyList(), emptyList(), emptyMap(), emptyList(), layout = layout, channels = channels, folders = folders)

    private fun row(rows: List<HomeRow>) = rows.filterIsInstance<HomeRow.Folders>().singleOrNull()

    @Test
    fun fromTwoFolders_inTelegramsOrder_underMyChannels() {
        assertNull(row(build(emptyList())))
        assertNull(row(build(listOf(folder(1)))))
        val rows = build(listOf(folder(9), folder(2), folder(9)))
        assertEquals(listOf(9, 2), row(rows)?.folders?.map { it.id })
        assertEquals(listOf(HomeOrder.MY_CHANNELS, HomeOrder.FOLDERS), rows.map { it.key })
        assertEquals(30, row(build((1..30).map(::folder)))?.folders?.size)
    }

    @Test
    fun standsWithoutMyChannels() {
        assertEquals(listOf("folders"), build(listOf(folder(1), folder(2)), channels = emptyList()).map { it.key })
    }

    @Test
    fun hiddenStaysHidden_andNoFoldersIsNoRow() {
        val off = HomeLayout.of(null, null, null, null, off = "folders")
        assertNull(row(build(listOf(folder(1), folder(2)), off)))
    }

    @Test
    fun aStoredOrderFromBeforePutsItAfterMyChannels_wherever() {
        val old = HomeOrder.parse("my-channels,continue,recent,hints")
        assertEquals(
            listOf("my-channels", "folders", "continue", "recent"),
            HomeOrder.arrange(listOf("continue", "recent", "my-channels", "folders"), old),
        )
        val editor = HomeOrder.editorRows(emptyList(), old, folders = true).map { it.key }
        assertEquals("folders", editor[editor.indexOf("my-channels") + 1])
        assertTrue("folders" !in HomeOrder.editorRows(emptyList(), old).map { it.key })
    }

    @Test
    fun anOlderAppKeepsTheKeyOnce() {
        // The older build lists no Folders row; its reorder must neither drop nor double the key.
        val stored = HomeOrder.parse("continue,folders,recent")
        val saved = HomeOrder.merge(stored, listOf("recent", "continue"))
        assertEquals(listOf("recent", "continue", "folders"), saved)
        assertEquals(saved, HomeOrder.parse(HomeOrder.encode(saved + "folders")))
    }

    @Test
    fun folderNames_leadingEmojiBecomesTheMark() {
        assertEquals("🎬" to "Clips", FolderNames.split("🎬 Clips"))
        assertEquals("👨‍👩‍👧" to "Family", FolderNames.split("👨‍👩‍👧Family"))
        assertEquals("🇮🇳" to "India", FolderNames.split("🇮🇳 India"))
        assertEquals("❤️" to "Loved", FolderNames.split("❤️ Loved"))
        assertEquals(null to "Plain 🎬", FolderNames.split("Plain 🎬"))
        assertEquals("🎬" to "🎬", FolderNames.split("🎬"))
        assertEquals(null to "", FolderNames.split(""))
        assertEquals(null to "\uD83C", FolderNames.split("\uD83C"))
    }
}
