package com.tmplayer.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A folder added whole: what it may let through, and what it must never take away or open. */
class FolderGateTest {

    private val dir = Files.createTempDirectory("folder-gate").toFile()
    private val followed = AddedFolder(5, "Woodwork")
    private val picked = AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "a"), AddedChat(2, "b")), listOf(followed))

    @After
    fun clear() {
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
        FolderBooks.clear()
        FolderBooks.file = null
        dir.deleteRecursively()
    }

    private fun book(members: List<Long>?, title: String = "Woodwork", id: Int = 5) =
        FolderBook(listOf(BookFolder(ChatFolderSummary(id, title, "Custom", -1), members)))

    private fun show(folders: FolderBook, choice: AddedChoice = picked): Set<Long>? {
        AddedChats.set(choice, folders)
        return AddedChats.ids.value
    }

    @Test
    fun `a new chat in a followed folder appears`() {
        assertEquals(setOf(1L, 2L), show(book(listOf(1, 2))))
        assertEquals(setOf(1L, 2L, 3L), show(book(listOf(1, 2, 3))))
    }

    @Test
    fun `a chat left out stays out`() {
        val choice = picked.copy(folders = listOf(followed.copy(leftOut = setOf(3L))))
        assertEquals(setOf(1L, 2L, 4L), show(book(listOf(1, 2, 3, 4)), choice))
    }

    @Test
    fun `members never read take nothing away and add nothing`() {
        assertEquals(setOf(1L, 2L), show(book(null)))
        assertEquals(setOf(1L, 2L), show(FolderBook()))
    }

    @Test
    fun `a folder read half way, or gone, takes nothing away during use`() {
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(listOf(1, 2, 3, 4))))
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(listOf(3))))
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(null)))
        assertEquals(setOf(1L, 2L, 3L, 4L), show(FolderBook()))
    }

    @Test
    fun `switching the folder off takes what it added, not the ticks`() {
        show(book(listOf(3, 4)))
        assertEquals(setOf(1L, 2L), show(book(listOf(3, 4)), picked.copy(folders = emptyList())))
        // Followed again, it starts from what is there now.
        assertEquals(setOf(1L, 2L, 4L), show(book(listOf(4))))
    }

    @Test
    fun `an id that now stands for another folder adds nothing`() {
        show(book(listOf(2, 3)))
        assertEquals(setOf(1L, 2L), show(book(listOf(8, 9), title = "Gossip")))
        // A rename keeps the chats, so it is followed still.
        assertEquals(setOf(1L, 2L, 8L), show(book(listOf(2, 8), title = "Carving")))
    }

    @Test
    fun `no pick means every chat, whatever folders are kept`() {
        assertNull(show(book(listOf(3)), picked.copy(mode = AddedMode.All)))
        assertNull(show(book(listOf(3)), picked.copy(mode = AddedMode.Unanswered)))
    }

    @Test
    fun `the kids lock never follows a folder`() = runBlocking {
        ChatGate.set(setOf(1L))
        show(book(listOf(1, 2, 3)))
        assertEquals(setOf(1L), ChatGate.browsingNow())
        show(book(listOf(1, 2, 3, 4)))
        // Every question a surface asks: Home, Chats, Search, the widget, the TV rows, the new video checks.
        assertEquals(setOf(1L), ChatGate.browsingNow())
        assertEquals(setOf(1L), ChatGate.awaitBrowsing())
        assertEquals(setOf(1L), ChatGate.browsingWhenRead())
        assertEquals(setOf(1L), ChatGate.readBrowsing()?.chats)
        assertEquals(setOf(1L), ChatGate.allowed.value)
        assertFalse(KidsLock.allows(ChatGate.awaitReady(), 4))
        // A lock with nothing chosen stays shut.
        ChatGate.set(emptySet())
        assertEquals(emptySet<Long>(), ChatGate.browsingNow())
    }

    @Test
    fun `the kids picker offers a folder while some of it is not allowed, and only then`() {
        val folders = book(listOf(1, 2))
        assertEquals(listOf(5), KidsLock.folderOffers(folders, setOf(1L)).map { it.id })
        assertTrue(KidsLock.folderOffers(folders, setOf(1L, 2L)).isEmpty())
        assertTrue(KidsLock.folderOffers(book(null), emptySet()).isEmpty())
    }

    @Test
    fun `removing a chat leaves it out of the folders too`() {
        val next = AddedChats.removing(picked, 3, emptyList())
        assertEquals(setOf(1L, 2L), show(book(listOf(1, 2, 3)), next))
        val fromAll = AddedChats.removing(picked.copy(mode = AddedMode.Unanswered), 2, listOf(AddedChat(1, "a"), AddedChat(2, "b")))
        assertEquals(setOf(2L), fromAll.folders.single().leftOut)
    }

    @Test
    fun `an offline start answers from the disk, the folder included`() = runBlocking {
        FolderBooks.file = File(dir, "folder-book")
        FolderBooks.update(Accounts.stamp) { book(listOf(3)) }
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        settings.setAddedChoice(picked)
        AddedChats.set(settings.addedChats.first(), settings.folderBook.first())
        assertEquals(setOf(1L, 2L, 3L), AddedChats.ids.value)
    }

    @Test
    fun `the store keeps the folders beside the old keys`() = runBlocking {
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        settings.setAddedChoice(picked)
        assertEquals(picked, settings.addedChats.first())
        // A plain pick written by an older screen keeps them.
        settings.setAddedChats(picked.chats)
        assertEquals(listOf(followed), settings.addedChats.first().folders)
        settings.removeChat(2)
        assertEquals(setOf(2L), settings.addedChats.first().folders.single().leftOut)
        settings.addChat(2, "b")
        assertEquals(emptySet<Long>(), settings.addedChats.first().folders.single().leftOut)
        settings.addFolder(AddedFolder(7, "Lectures"), listOf(AddedChat(9, "i")))
        assertEquals(listOf(1L, 2L, 9L), settings.addedChats.first().chats.map { it.id }.sorted())
        settings.dropAddedFolders(setOf(5, 7))
        assertEquals(emptyList<AddedFolder>(), settings.addedChats.first().folders)
        assertEquals(listOf(1L, 2L, 9L), settings.addedChats.first().chats.map { it.id }.sorted())
    }

    @Test
    fun `the folders travel in a backup, and an older backup without them opens nothing to a child`() {
        assertEquals(Backups.Kind.TEXT, Backups.SETTINGS[AddedFolders.KEY])
        assertTrue(AddedFolders.KEY in AccountKeys.ACCOUNT)
        // What an older build restores and reads: the ticks, in the form it always had.
        assertEquals(picked.chats, AddedChats.decode(AddedChats.encode(picked.chats)))
        ChatGate.set(setOf(1L))
        show(book(listOf(3)), picked.copy(folders = emptyList()))
        assertEquals(setOf(1L), ChatGate.browsingNow())
    }

    @Test
    fun `garbage in the stored value is skipped`() {
        val random = java.util.Random(7)
        assertEquals(emptyList<AddedFolder>(), AddedFolders.decode(null))
        assertEquals(emptyList<AddedFolder>(), AddedFolders.decode("x\n\t\t\n-1\t\tn\n0\t1\tn\n5\t1"))
        repeat(500) {
            val bytes = ByteArray(random.nextInt(200)).also(random::nextBytes)
            AddedFolders.decode(String(bytes))
        }
        val back = AddedFolders.decode("5\t3,x,,4\tWood\twork\n5\t\tagain")
        assertEquals(listOf(AddedFolder(5, "Wood\twork", setOf(3L, 4L))), back)
        val kept = listOf(followed.copy(leftOut = setOf(-100L, 2L)), AddedFolder(9, "two\nlines"))
        assertEquals(listOf(kept[0], AddedFolder(9, "two lines")), AddedFolders.decode(AddedFolders.encode(kept)))
    }

    @Test
    fun `another profile starts from nothing held`() {
        show(book(listOf(3)))
        AddedChats.close()
        assertEquals(emptySet<Long>(), AddedChats.ids.value)
        assertEquals(setOf(1L, 2L), show(book(null)))
    }

    @Test
    fun `no code outside the gate reads the ticks to decide what shows`() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val direct = Regex("""(AddedChats\.choice|choice)(\.value)?\.ids\b""")
        val own = setOf("AddedChats.kt", "GlobalSearchViewModel.kt")
        val found = listOf("core", "ui", "app", "desktop").flatMap { File(root, "$it/src").walk().toList() }
            .filter { it.extension == "kt" && it.name !in own && !it.path.contains("Test") }
            .filter { direct.containsMatchIn(it.readText()) }
        assertEquals(emptyList<File>(), found)
    }
}
