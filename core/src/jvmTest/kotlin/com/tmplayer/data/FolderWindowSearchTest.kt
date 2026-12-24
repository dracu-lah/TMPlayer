package com.tmplayer.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two searches a folder's window is made of ([ChatRepository.folderWindow]). */
class FolderWindowSearchTest {

    @Test
    fun `both searches name no chat list, so archived chats are searched too`() = runTest {
        val lists = ArrayList<Any?>()
        val answers = ChatRepository.folderSearches { list, _ -> lists += list; lists.size }
        assertEquals(2, answers.size)
        assertEquals(2, lists.size)
        lists.forEach { assertNull(it) }
    }

    @Test
    fun `one search failing fails the window rather than answering with half`() = runTest {
        var asked = 0
        val outcome = runCatching {
            ChatRepository.folderSearches { _, _ -> if (++asked == 2) throw java.io.IOException("no line") else asked }
        }
        assertTrue(outcome.exceptionOrNull() is java.io.IOException)
    }
}
