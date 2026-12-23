package com.tmplayer.data

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import org.junit.After
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class FolderBookTest {

    private val dir = createTempDirectory("folder-book").toFile()

    @After
    fun tidy() {
        FolderBooks.clear()
        FolderBooks.file = null
        dir.deleteRecursively()
    }

    private fun info(id: Int, title: String = "Folder $id", color: Int = -1) =
        ChatFolderSummary(id, title, "Custom", color)

    @Test
    fun `Telegram's list sets the order and looks, and members stay with their folder`() {
        val book = FolderBook().withInfo(listOf(info(2), info(3))).withMembers(mapOf(2 to listOf(9L, 4L)))
        assertEquals(listOf(9L, 4L), book.members(2))
        assertNull("never read is not empty", book.members(3))

        val renamed = book.withInfo(listOf(info(3), info(2, "Courses", 5)))
        assertEquals(listOf(3, 2), renamed.folders.map { it.id })
        assertEquals("Courses", renamed.folder(2)?.info?.title)
        assertEquals(listOf(9L, 4L), renamed.members(2))
    }

    @Test
    fun `a deleted folder's id starts empty when it comes back`() {
        val book = FolderBook().withInfo(listOf(info(2))).withMembers(mapOf(2 to listOf(1L)))
        assertNull(book.withInfo(emptyList()).withInfo(listOf(info(2))).members(2))
    }

    @Test
    fun `a failed read keeps the members, an empty read empties the folder`() {
        val book = FolderBook().withInfo(listOf(info(2), info(3))).withMembers(mapOf(2 to listOf(1L), 3 to listOf(2L)))
        val after = book.withMembers(mapOf(3 to emptyList()))
        assertEquals(listOf(1L), after.members(2))
        assertEquals(emptyList<Long>(), after.members(3))
    }

    @Test
    fun `thirty folders of three hundred chats are kept whole, the caps hold past that`() {
        val ids = (1..30).toList()
        val book = FolderBook().withInfo(ids.map { info(it) })
            .withMembers(ids.associateWith { folder -> (1L..300L).map { it * 10 + folder } })
        assertTrue(book.folders.all { it.members?.size == 300 })
        assertEquals(book, FolderBookDisk.decode(FolderBookDisk.encode(book)))

        val huge = FolderBook().withInfo(ids.map { info(it) })
            .withMembers(ids.associateWith { (1L..5_000L).toList() })
        assertTrue(huge.folders.all { (it.members?.size ?: 0) <= FolderBook.MAX_MEMBERS })
        assertTrue(huge.folders.sumOf { it.members?.size ?: 0 } <= FolderBook.MAX_MEMBERS_TOTAL)
    }

    @Test
    fun `a cut or garbage file is no book, never a crash`() {
        val whole = FolderBookDisk.encode(
            FolderBook().withInfo(listOf(info(2), info(3))).withMembers(mapOf(2 to listOf(1L, 2L))),
        )
        for (length in 0 until whole.length) assertNull("cut at $length", FolderBookDisk.decode(whole.take(length)))
        for (text in listOf("", "null", "[]", "{}", "{\"v\":9,\"folders\":[]}", "{\"v\":1,\"folders\":7}", "[".repeat(200_000))) {
            assertNull(FolderBookDisk.decode(text))
        }
        val random = Random(7)
        repeat(3_000) {
            val bytes = whole.toCharArray()
            repeat(1 + random.nextInt(8)) { bytes[random.nextInt(bytes.size)] = random.nextInt(32, 127).toChar() }
            val read = FolderBookDisk.decode(String(bytes)) ?: return@repeat
            assertTrue(read.folders.all { folder -> folder.info.color in -1..6 && folder.info.title.length <= 64 })
        }
    }

    @Test
    fun `a bad folder or member is left out, the rest is read`() {
        val read = FolderBookDisk.decode(
            """{"v":1,"folders":[7,{"title":"no id"},{"id":2,"title":"A","color":99,"members":[1,"x",null,0,2,2]},{"id":2,"title":"twice"}]}""",
        )
        assertNotNull(read)
        assertEquals(listOf(2), read!!.folders.map { it.id })
        assertEquals(-1, read!!.folders.single().info.color)
        assertEquals(listOf(1L, 2L), read.members(2))
    }

    @Test
    fun `the book is written, read on the next start, and dropped on sign out`() {
        FolderBooks.file = File(dir, "folder-book")
        FolderBooks.clear()
        val written = FolderBooks.update(Accounts.stamp) { it.withInfo(listOf(info(2))).withMembers(mapOf(2 to listOf(5L))) }
        assertEquals(written, FolderBookDisk.read(File(dir, "folder-book")))
        assertEquals(written, FolderBooks.book.value)

        FolderBooks.clear()
        assertEquals(FolderBook(), FolderBooks.book.value)
        assertEquals(FolderBook(), FolderBooks.load())
    }

    @Test
    fun `a read that outlived a profile switch writes nothing`() {
        FolderBooks.file = File(dir, "folder-book")
        FolderBooks.clear()
        val gone = AccountStamp(Accounts.stamp.generation + 1, "other")
        assertNull(FolderBooks.update(gone) { it.withInfo(listOf(info(2))) })
        assertEquals(FolderBook(), FolderBooks.load())
    }
}
