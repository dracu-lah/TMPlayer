package com.tmplayer.ui.browse

import com.tmplayer.data.ChatFolderSummary
import org.junit.Test
import org.junit.Assert.assertEquals

class HiddenFolderChipsTest {

    private val folders = listOf(ChatFolderSummary(2, "Woodwork"), ChatFolderSummary(3, "Recipes"))

    @Test
    fun `a hidden folder has no chip`() {
        assertEquals(listOf(3), chatPageChips(folders, hidden = setOf(2)).filterIsInstance<ChatPageChip.Folder>().map { it.folder.id })
        assertEquals(listOf(3), chipFolders(folders, setOf(2)).map { it.id })
        assertEquals(listOf(2, 3), chipFolders(folders).map { it.id })
    }
}
