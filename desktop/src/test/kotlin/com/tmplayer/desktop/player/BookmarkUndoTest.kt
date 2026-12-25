package com.tmplayer.desktop.player

import com.tmplayer.data.BookmarkStore
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkUndoTest {

    private val dir = Files.createTempDirectory("tm-bookmark-undo").toFile()
    private val store = BookmarkStore(BookmarkStore.openDataStore(dir.resolve(BookmarkStore.FILE_NAME)))

    @Test
    fun `a deleted bookmark is offered back with its note`() = runBlocking {
        val mark = store.add(-100L, 1L, positionMs = 10_000, note = "Lemma", now = 10)
        val parent = Job()
        val scope = CoroutineScope(coroutineContext + parent)
        var offered: (() -> Unit)? = null
        deleteBookmarkWithUndo(scope, store, mark, { _, _, undo -> offered = undo }, "Bookmark deleted", "Undo").join()
        assertEquals(emptyList<Any>(), store.bookmarksNow(-100L, 1L))
        offered!!.invoke()
        parent.children.toList().joinAll()
        assertEquals(listOf(mark), store.bookmarksNow(-100L, 1L))
        parent.cancel()
    }
}
