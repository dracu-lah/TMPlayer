package com.tmplayer.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A folder added whole: what it may let through, and what it must never take away or open. */
class FolderGateTest {

    private val dir = Files.createTempDirectory("folder-gate").toFile()
    private val followed = AddedFolder(5, "Woodwork", account = ME)
    private val picked = AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "a"), AddedChat(2, "b")), listOf(followed))

    @After
    fun clear() {
        AddedChats.unfollowForTest()
        AddedChats.unreadForTest()
        ChatGate.set(null)
        FolderBooks.clear()
        FolderBooks.file = null
        dir.deleteRecursively()
    }

    private fun book(members: List<Long>?, title: String = "Woodwork", id: Int = 5, account: Long = ME, rules: Boolean = false) =
        FolderBook(listOf(BookFolder(ChatFolderSummary(id, title, "Custom", -1), members, rules)), account)

    /** The app's own wiring: a store and the folder book on disk, followed by the gate. */
    private fun followed(choice: AddedChoice = picked, folders: FolderBook? = null): SettingsStore {
        FolderBooks.file = File(dir, "folder-book")
        folders?.let { write(it) }
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        runBlocking { settings.setAddedChoice(choice) }
        AddedChats.unfollowForTest()
        AddedChats.unreadForTest()
        AddedChats.follow(settings)
        return settings
    }

    private fun write(folders: FolderBook) {
        FolderBooks.update(Accounts.stamp) { folders }
    }

    private fun gate(expected: Set<Long>) = runBlocking {
        // The store and the book answer on other threads.
        val seen = withTimeoutOrNull(5_000) { AddedChats.ids.first { it == expected } }
        assertEquals(expected, seen ?: AddedChats.ids.value)
    }

    /** What Home, Chats, Search, the widget, the TV launcher's rows and the new video checks ask. */
    private fun surfaces(expected: Set<Long>) = runBlocking {
        assertEquals("Home and Chats", expected, ChatGate.browsingNow())
        assertEquals("Home's first frame", expected, ChatGate.browsingWhenRead())
        assertEquals("Search and the library", expected, ChatGate.awaitBrowsing())
        assertEquals("widget, TV rows, new video checks", expected, ChatGate.readBrowsing()?.chats)
        assertEquals("Search's chats", expected, AddedChats.withFolders(AddedChats.choice.value).map { it.id }.filter { KidsLock.allows(ChatGate.allowed.value, it) }.toSet())
    }

    private fun show(folders: FolderBook, choice: AddedChoice = picked): Set<Long>? {
        AddedChats.set(choice, folders)
        return AddedChats.ids.value
    }

    @Test
    fun `a new chat in a followed folder appears`() {
        assertEquals(setOf(1L, 2L), show(book(listOf(1, 2))))
        assertEquals(setOf(1L, 2L, 3L), show(book(listOf(1, 2, 3))))
        // Settings' count of chosen chats counts the later one too (O-11).
        assertEquals(3, AddedChats.withFolders(AddedChats.choice.value).size)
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
    fun `without its account a folder is not followed`() {
        assertEquals(setOf(1L, 2L), show(book(listOf(3), account = 0)))
        assertEquals(setOf(1L, 2L), show(book(listOf(3), account = ME + 1)))
        assertEquals(setOf(1L, 2L), show(book(listOf(3)), picked.copy(folders = listOf(followed.copy(account = 0)))))
    }

    @Test
    fun `another account in the book takes what was held, and its members are not kept`() {
        assertEquals(setOf(1L, 2L, 3L), show(book(listOf(3))))
        val theirs = book(listOf(3)).ownedBy(ME + 1)
        assertNull(theirs.members(5))
        assertEquals(setOf(1L, 2L), show(theirs))
    }

    @Test
    fun `a chat taken out of a hand made folder, or the folder emptied, leaves at once`() {
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(listOf(3, 4))))
        assertEquals(setOf(1L, 2L, 4L), show(book(listOf(4))))
        assertEquals(setOf(1L, 2L), show(book(emptyList())))
    }

    @Test
    fun `a rule folder read half way, or gone, takes nothing away during use`() {
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(listOf(1, 2, 3, 4), rules = true)))
        assertEquals(setOf(1L, 2L, 3L, 4L), show(book(listOf(3), rules = true)))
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
    fun `a rename not seen keeps the folder while a chat is shared, and drops it otherwise`() {
        val before = book(listOf(3, 4), title = "Carving")
        // Until it is read and settled, nothing of it shows.
        assertEquals(setOf(1L, 2L), show(before))
        fun settled(fresh: List<Long>?, stored: AddedFolder = followed) =
            AddedFolders.settled(listOf(stored), before, mapOf(5 to "Carving"), fresh?.let { mapOf(5 to it) }.orEmpty(), ME)
        assertEquals(listOf(followed.copy(name = "Carving")), settled(listOf(4, 9)).followed)
        assertEquals(AddedFolders.Settled(emptyList(), listOf("Woodwork")), settled(listOf(8, 9)))
        assertEquals(listOf(followed), settled(null).followed)
        assertEquals(listOf(followed.copy(name = "Carving")), settled(listOf(3), followed.copy(account = 0)).followed)
        // Another account's is left as it is.
        val theirs = followed.copy(account = ME + 1)
        assertEquals(listOf(theirs), settled(listOf(8), theirs).followed)
    }

    @Test
    fun `a rename seen happening keeps the folder followed`() {
        val kept = AddedFolders.listed(listOf(followed), setOf(5), mapOf(5 to ("Woodwork" to "Carving")))
        assertEquals("Carving", kept.single().name)
        assertEquals("Woodwork", AddedFolders.listed(listOf(followed), setOf(5), mapOf(5 to ("Other" to "Carving"))).single().name)
        assertTrue(AddedFolders.listed(listOf(followed), emptySet(), emptyMap()).isEmpty())
    }

    @Test
    fun `no pick means every chat, whatever folders are kept`() {
        assertNull(show(book(listOf(3)), picked.copy(mode = AddedMode.All)))
        assertNull(show(book(listOf(3)), picked.copy(mode = AddedMode.Unanswered)))
    }

    @Test
    fun `the kids lock never follows a folder, on any surface`() {
        ChatGate.set(setOf(1L))
        followed(folders = book(listOf(1, 2, 3)))
        gate(setOf(1L, 2L, 3L))
        surfaces(setOf(1L))
        write(book(listOf(1, 2, 3, 4)))
        gate(setOf(1L, 2L, 3L, 4L))
        surfaces(setOf(1L))
        assertEquals(setOf(1L), ChatGate.allowed.value)
        assertFalse(KidsLock.allows(runBlocking { ChatGate.awaitReady() }, 4))
        // A lock with nothing chosen stays shut.
        ChatGate.set(emptySet())
        assertEquals(emptySet<Long>(), ChatGate.browsingNow())
    }

    @Test
    fun `every surface shows the picks and the folder, and loses only the folder when it is deleted`() {
        val settings = followed(folders = book(listOf(3, 4)))
        gate(setOf(1L, 2L, 3L, 4L))
        surfaces(setOf(1L, 2L, 3L, 4L))
        // The only folder is deleted in Telegram.
        write(book(listOf(3, 4)).withInfo(emptyList()))
        runBlocking { settings.listedFolders(emptySet()) }
        gate(setOf(1L, 2L))
        surfaces(setOf(1L, 2L))
        assertEquals(emptyList<AddedFolder>(), runBlocking { settings.addedChats.first() }.folders)
        // Its id comes back for another folder of the same name: not followed.
        write(book(listOf(9)))
        gate(setOf(1L, 2L))
    }

    @Test
    fun `a sign out and a profile switch keep the picks and show nothing of the old folder`() {
        followed(folders = book(listOf(3)))
        gate(setOf(1L, 2L, 3L))
        AddedChats.close()
        FolderBooks.clear()
        assertFalse(3L in AddedChats.ids.value.orEmpty())
        // The next account in this profile reads the same folder id and name.
        write(book(listOf(8), account = ME + 1))
        gate(setOf(1L, 2L))
    }

    @Test
    fun `the kids picker offers a folder while some of it is not allowed, and only then`() {
        val folders = book(listOf(1, 2))
        assertEquals(listOf(5), KidsLock.folderOffers(folders, setOf(1L), setOf(1L, 2L)).map { it.id })
        assertTrue(KidsLock.folderOffers(folders, setOf(1L, 2L), setOf(1L, 2L)).isEmpty())
        assertTrue(KidsLock.folderOffers(book(null), emptySet(), setOf(1L)).isEmpty())
        // A member with no row in the parent's sheet is never allowed by the folder's line.
        assertEquals(listOf(2L), KidsLock.folderOffers(folders, emptySet(), setOf(2L, 7L)).single().members)
        assertTrue(KidsLock.folderOffers(folders, setOf(1L), setOf(1L)).isEmpty())
    }

    @Test
    fun `removing a chat leaves it out of the folders too`() {
        val next = AddedChats.removing(picked, 3, emptyList())
        assertEquals(setOf(1L, 2L), show(book(listOf(1, 2, 3)), next))
        val fromAll = AddedChats.removing(picked.copy(mode = AddedMode.Unanswered), 2, listOf(AddedChat(1, "a"), AddedChat(2, "b")))
        assertEquals(setOf(2L), fromAll.folders.single().leftOut)
    }

    @Test
    fun `an offline start answers from the disk, the folder included`() {
        followed(folders = book(listOf(3)))
        gate(setOf(1L, 2L, 3L))
        surfaces(setOf(1L, 2L, 3L))
    }

    @Test
    fun `the new video check asks Telegram about no chat the gate keeps out`() = runBlocking {
        val telegram = FakeTelegram()
        telegram.install()
        try {
            ChatGate.set(setOf(1L))
            val settings = followed(folders = book(listOf(3)))
            settings.setNewVideoAlerts(true)
            listOf(1L, 3L, 9L).forEach { settings.toggleFavorite(it) }
            gate(setOf(1L, 2L, 3L))
            NewVideoAlerts.check(telegram.client, settings, ChatGate.readBrowsing()?.chats)
            assertEquals(setOf(1L), telegram.chatsAsked.toSet())
            ChatGate.set(null)
            telegram.chatsAsked.clear()
            NewVideoAlerts.check(telegram.client, settings, ChatGate.readBrowsing()?.chats)
            assertEquals(setOf(1L, 3L), telegram.chatsAsked.toSet())
        } finally {
            telegram.uninstall()
        }
    }

    @Test
    fun `a follow with no account is never stored`() = runBlocking {
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        settings.setAddedChoice(picked.copy(folders = emptyList()))
        settings.addFolder(followed.copy(account = 0))
        assertTrue(settings.addedChats.first().folders.isEmpty())
    }

    @Test
    fun `members never read do not drop a renamed folder`() {
        val fresh = book(null, title = "Carving")
        val settled = AddedFolders.settled(listOf(followed), fresh, mapOf(5 to "Carving"), mapOf(5 to listOf(8L)), ME)
        assertEquals(AddedFolders.Settled(listOf(followed), emptyList()), settled)
    }

    @Test
    fun `turning off All chats beside a followed folder adds no chat`() {
        val saved = ChatSummary(ME, "Saved Messages", null, 0, ChatKind.Saved)
        val all = picked.copy(mode = AddedMode.All, chats = emptyList())
        assertEquals(emptyList<AddedChat>(), AddedChats.turningOffAll(all, listOf(saved), true).chats)
        assertEquals(listOf(ME), AddedChats.turningOffAll(all.copy(folders = emptyList()), listOf(saved), true).chats.map { it.id })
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
        settings.addFolder(AddedFolder(7, "Lectures", account = ME))
        assertEquals(listOf(1L, 2L), settings.addedChats.first().chats.map { it.id }.sorted())
        settings.listedFolders(emptySet())
        assertEquals(emptyList<AddedFolder>(), settings.addedChats.first().folders)
        assertEquals(listOf(1L, 2L), settings.addedChats.first().chats.map { it.id }.sorted())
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
        assertEquals(emptyList<AddedFolder>(), AddedFolders.decode("x\n\t\t\t\n-1\t7\t\tn\n0\t7\t1\tn\n5\tme\t1\tn\n5\t7\t1"))
        repeat(500) {
            val bytes = ByteArray(random.nextInt(200)).also(random::nextBytes)
            AddedFolders.decode(String(bytes))
        }
        val back = AddedFolders.decode("5\t7\t3,x,,4\tWood\twork\n5\t7\t\tagain")
        assertEquals(listOf(AddedFolder(5, "Wood\twork", setOf(3L, 4L), account = 7)), back)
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
        val direct = Regex("""(AddedChats\.choice|choice|answer)(\.value)?\??\.(ids|chats)\b""")
        // The gate itself, the two stores, and the picker, which writes the picks.
        val own = setOf("AddedChats.kt", "SettingsStore.kt", "SettingsBook.kt", "AddChatsViewModel.kt", "AddChatsScreen.kt")
        val found = listOf("core", "ui", "app", "desktop").flatMap { File(root, "$it/src").walk().toList() }
            .filter { it.extension == "kt" && it.name !in own && !it.path.contains("Test") && !it.path.contains("/src/dev/") }
            .filter { direct.containsMatchIn(it.readText()) }
        assertEquals(emptyList<File>(), found)
    }

    private companion object {
        const val ME = 7L
    }
}
