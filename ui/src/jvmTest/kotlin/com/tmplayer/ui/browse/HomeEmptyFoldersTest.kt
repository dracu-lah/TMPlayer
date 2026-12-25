package com.tmplayer.ui.browse

import com.tmplayer.data.HomeRows
import org.junit.Assert.assertEquals
import org.junit.Test

/** Edit Home's "No videos yet" is said of a folder only once it is known to hold none. */
class HomeEmptyFoldersTest {

    private fun empty(chatsRead: Boolean, read: HomeRows.FolderRead?, shown: List<Long> = listOf(1L)) =
        HomeEmptyFolders.of(listOf(3), chatsRead, { listOf(1L) }, { shown }, { read })

    @Test
    fun `before the chat list is in no folder is empty`() {
        assertEquals(emptySet<Int>(), empty(chatsRead = false, read = null, shown = emptyList()))
        assertEquals(setOf(3), empty(chatsRead = true, read = null, shown = emptyList()))
    }

    @Test
    fun `a read the limits cut short does not call the folder empty`() {
        assertEquals(emptySet<Int>(), empty(true, HomeRows.FolderRead(emptyList(), loaded = true, complete = false)))
        assertEquals(setOf(3), empty(true, HomeRows.FolderRead(emptyList(), loaded = true, complete = true)))
    }
}
