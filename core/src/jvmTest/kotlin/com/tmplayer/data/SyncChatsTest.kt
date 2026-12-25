package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The choice of chats in the sync file (EG2-2): what travels, what an old or garbled file means, which wins. */
class SyncChatsTest {

    private val now = 1_000_000_000_000L

    private fun read(json: String): SyncDocument =
        (SyncDocuments.decode(json.encodeToByteArray(), 7L) as SyncRead.Ok).doc

    private fun file(extra: String) = """{"format":"tmplayer-sync","version":1,"account":7$extra}"""

    private fun doc(chats: SyncChats?) = SyncDocument(account = 7, chats = chats)

    private fun chats(at: Long, vararg ids: Long) = SyncChats(false, ids.toList(), at, "TV")

    @Test
    fun `a file without the field says nothing, and one without a choice writes none`() {
        assertNull(read(file("")).chats)
        assertTrue(!SyncDocuments.json(doc(null)).has("chats"))
    }

    @Test
    fun `the field round trips and leaves the file's version as it was`() {
        val choice = SyncChats(true, listOf(-100L, 5L), 9L, "Pixel 8", listOf(SyncFolder(3, "Trips", listOf(4L))))
        val encoded = SyncDocuments.encode(doc(choice))
        assertEquals(choice, (SyncDocuments.decode(encoded.bytes, 7L) as SyncRead.Ok).doc.chats)
        assertEquals(SyncDocuments.LISTLESS_VERSION, SyncDocuments.json(doc(choice)).getInt("version"))
    }

    @Test
    fun `garbage in the field is read past, the rest of the file kept`() {
        val bad = listOf(
            "null", "1", "\"x\"", "[]", "{}", """{"all":"yes","at":3}""", """{"all":true}""", """{"all":true,"at":-1}""",
            """{"all":true,"at":"3"}""",
        )
        for (value in bad) assertNull(read(file(""","chats":$value""")).chats, value)
        val got = read(
            file(""","chats":{"all":false,"at":3,"ids":[5,"6",0,null,5,{}],"folders":[{"id":"a"},{"id":2,"name":"F","out":"no"},4,{"id":2,"name":"G"}]}"""),
        ).chats
        assertEquals(SyncChats(false, listOf(5L), 3L, "", listOf(SyncFolder(2, "F"))), got)
        val huge = (1..5_000).joinToString(",")
        assertEquals(SyncDocuments.MAX_CHOSEN, assertNotNull(read(file(""","chats":{"all":false,"at":1,"ids":[$huge]}""")).chats).ids.size)
    }

    @Test
    fun `the newest choice wins either way round, a missing one never erases it, a fast clock is clamped`() {
        val old = doc(chats(10, 1))
        val new = doc(chats(20, 2))
        for (m in listOf(SyncDocuments.merge(old, new, now), SyncDocuments.merge(new, old, now))) {
            assertEquals(listOf(2L), m.chats?.ids)
            assertEquals(listOf(2L), SyncDocuments.merge(m, doc(null), now).chats?.ids)
        }
        val tie = doc(chats(1, 3))
        val other = doc(chats(1, 4))
        assertEquals(SyncDocuments.merge(tie, other, now).chats, SyncDocuments.merge(other, tie, now).chats)
        val ahead = doc(chats(now + 2 * SyncDocuments.MAX_SKEW_MS, 8))
        assertEquals(now, SyncDocuments.merge(ahead, old, now).chats?.at)
    }

    @Test
    fun `this device's choice comes from its settings, only once it has chosen`() {
        assertNull(SyncDocuments.chatsOf(emptyMap(), 7L, "TV"))
        val raw = mapOf<String, Any>(
            AddedChats.MODE_KEY to AddedChats.MODE_PICKED,
            AddedChats.KEY to AddedChats.encode(listOf(AddedChat(5, "Secret name"))),
            SyncDocuments.FOLDERS_KEY to "3\t7\t4,9\tTrips\n4\t8\t\tAnother account's\nrubbish",
        )
        val got = assertNotNull(SyncDocuments.chatsOf(raw, 7L, "TV"))
        // Dated before this was kept: the oldest, so a dated choice beats it.
        assertEquals(SyncChats(false, listOf(5L), 1L, "TV", listOf(SyncFolder(3, "Trips", listOf(4L, 9L)))), got)
        val text = SyncDocuments.json(doc(got)).toString()
        assertTrue("Secret name" !in text, "no chat names travel")
    }

    @Test
    fun `only a folder with the same number and name here is followed, with what was left out`() {
        fun book(vararg names: Pair<Int, String>) = FolderBook(names.map { (id, name) -> BookFolder(ChatFolderSummary(id, name, "Custom", -1)) }, 7L)
        val offered = listOf(SyncFolder(3, "Trips", listOf(4L, 9L)), SyncFolder(5, "Gone"), SyncFolder(6, "Cooking"))
        // 5 is no folder here, and 6 is another folder now.
        val got = SyncDocuments.followable(offered, book(3 to "Trips", 6 to "Work"))
        assertEquals(listOf(AddedFolder(3, "Trips", setOf(4L, 9L), 7L)), got)
        assertEquals(emptyList(), SyncDocuments.followable(offered, FolderBook()))
    }
}
