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
    fun `an offered folder this account cannot follow takes none of them`() {
        val offered = listOf(SyncFolder(4, "Clips"))
        assertNull(ResumeSync.followAll(offered, FolderBook()))
        assertEquals(emptyList<AddedFolder>(), ResumeSync.followAll(emptyList(), FolderBook()))
    }

    @Test
    fun `an outcome that waits for the viewer stretches the gap as a write does`() {
        for (outcome in listOf(ResumeSync.Outcome.Choose, ResumeSync.Outcome.Unreadable, ResumeSync.Outcome.OtherAccount, ResumeSync.Outcome.TooNew(9))) {
            assertTrue("$outcome", ResumeSync.stretchesGap(outcome))
        }
        assertTrue(ResumeSync.stretchesGap(ResumeSync.Outcome.Done(0, wrote = true, dropped = 0)))
        assertEquals(false, ResumeSync.stretchesGap(ResumeSync.Outcome.Done(0, wrote = false, dropped = 0)))
        assertEquals(false, ResumeSync.stretchesGap(ResumeSync.Outcome.NoConnection))
    }

    @Test
    fun `a change held back by the echo's budget is asked for once a window`() {
        var now = 0L
        val ears = SyncEars(clock = { now }, syncChat = { 0L }, fileMessage = { 0L }, afterRun = {}, ask = {})
        assertTrue(ears.owePush())
        assertEquals(false, ears.owePush())
        now += SyncEars.ECHO_WINDOW_MS
        assertTrue(ears.owePush())
    }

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
