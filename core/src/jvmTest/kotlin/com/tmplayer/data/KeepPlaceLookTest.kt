package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's one look for another device (UX-C): a failed read is no answer, and its chats are taken whole. */
class KeepPlaceLookTest {

    private val file = SyncDocuments.encode(SyncDocument(account = 7L)).bytes

    private fun peek(files: List<Int>?, bytes: (Int) -> ByteArray?) =
        runBlocking { ResumeSync.readPeek(7L, 1_000L, files) { bytes(it) } }

    @Test
    fun `a failed search or download is no answer`() {
        assertNull(peek(null) { file })
        assertNull("one file read, one not", peek(listOf(1, 2)) { if (it == 1) file else null })
        assertTrue(peek(listOf(1)) { file }!!.found)
        assertEquals(false, peek(emptyList()) { file }!!.found)
        assertEquals("garbage is no file of ours", false, peek(listOf(1)) { ByteArray(3) { 9 } }!!.found)
    }

    @Test
    fun `the chat lists are loaded for a chat not held yet, and a part of the offer is none of it`() = runBlocking {
        var mainPages = 0
        var archived = false
        val held = { id: Long -> id == 1L || (id == 2L && mainPages >= 2) || (id == 3L && archived) }
        val load: suspend (Boolean) -> Boolean = { archive ->
            if (archive) archived = true else mainPages++
            if (archive) false else mainPages < 3
        }
        val chat: suspend (Long) -> AddedChat? = { id -> if (held(id)) AddedChat(id, "Chat $id") else null }
        assertEquals(listOf(1L, 2L, 3L), ResumeSync.resolveAll(listOf(1L, 2L, 3L, 2L), chat, load)?.map { it.id })
        assertNull(ResumeSync.resolveAll(listOf(1L, 4L), chat, load))
    }
}
