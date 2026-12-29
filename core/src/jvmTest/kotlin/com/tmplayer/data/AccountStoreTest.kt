package com.tmplayer.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** The profile list (HX88): adopted in place, added to, removed from, at most 3, and read back whatever is on the disk. */
class AccountStoreTest {

    private val dir: File = Files.createTempDirectory("account-store").toFile()
    private val base = TempPaths()
    private val file = File(dir, Accounts.FILE_NAME)

    private val host = FakeHost()

    private fun switcher(book: AccountBook, host: FakeHost = this.host) =
        AccountSwitcher(book, host, base = { base }, clock = { 5_000L }, closeTimeoutMs = 2_000L)

    @Test
    fun `the login on the device is adopted in place, nothing moved, and written down`() {
        base.databaseDir.mkdirs()
        File(base.databaseDir, "td.binlog").writeText("session")
        val book = testBook(dir)
        val list = book.list.value
        assertEquals(1, list.profiles.size)
        assertEquals(AccountRules.ADOPTED_ID, list.activeId)
        assertNull("the platform's own folders", list.active?.folder)
        assertSame("TDLib is handed the platform's folders themselves", base, AccountDirs.pathsFor(base, list.active))
        assertTrue(File(base.databaseDir, "td.binlog").isFile)
        assertTrue("recorded", file.isFile)
        assertEquals(list, testBook(dir).list.value)
    }

    @Test
    fun `an added profile gets folders of its own beside the platform's`() = runBlocking {
        val book = testBook(dir)
        val added = switcher(book).add() as AddResult.Added
        val paths = AccountDirs.pathsFor(base, added.profile)
        assertEquals(File(base.root, "tdlib-${added.profile.folder}"), paths.databaseDir)
        assertEquals(File(base.root, "cache-${added.profile.folder}"), paths.filesDir)
        assertEquals(File(base.root, "downloads-${added.profile.folder}"), paths.downloadsDir)
        assertTrue(paths.databaseDir.isDirectory)
        assertEquals(added.profile.id, book.list.value.activeId)
        assertTrue("not signed in yet", book.list.value.active?.adding == true)
    }

    @Test
    fun `no more than three profiles`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        assertTrue(s.add() is AddResult.Added)
        assertTrue(s.add() is AddResult.Added)
        assertEquals(AddResult.Full, s.add())
        assertEquals(3, book.list.value.profiles.size)
    }

    @Test
    fun `no new profile without room for its folders`() = runBlocking {
        base.free = 10L * 1024 * 1024
        val result = switcher(testBook(dir)).add()
        assertTrue(result is AddResult.NoSpace)
        assertEquals(AccountSwitcher.MIN_FREE_BYTES, (result as AddResult.NoSpace).neededBytes)
        assertFalse(base.root.listFiles().orEmpty().any { it.name.startsWith("tdlib-") })
    }

    @Test
    fun `removing a sleeping profile deletes its folders and keeps downloads that are there`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        val added = (s.add() as AddResult.Added).profile
        val paths = AccountDirs.pathsFor(base, added)
        paths.downloadsDir.mkdirs()
        File(paths.downloadsDir, "kept.mp4").writeText("x")
        File(paths.filesDir, "videos").mkdirs()
        assertEquals(SwitchResult.Switched, s.switchTo(AccountRules.ADOPTED_ID))
        assertEquals(RemoveResult.Removed, s.remove(added.id))
        assertNull(book.list.value.byId(added.id))
        assertFalse(paths.databaseDir.exists())
        assertFalse(paths.filesDir.exists())
        assertTrue("the viewer's files", File(paths.downloadsDir, "kept.mp4").isFile)
        assertTrue(book.list.value.trash.isEmpty())
    }

    @Test
    fun `the open profile and the last one are not removed`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        assertEquals(RemoveResult.Last, s.remove(AccountRules.ADOPTED_ID))
        val added = (s.add() as AddResult.Added).profile
        assertEquals(RemoveResult.Active, s.remove(added.id))
    }

    @Test
    fun `the same Telegram account on a second profile is refused and the first opens again`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book, host)
        s.noteSignedIn(host.me(book, 42L, "Asha", null))
        assertEquals(42L, book.list.value.active?.telegramId)
        val added = (s.add() as AddResult.Added).profile
        val events = mutableListOf<AccountEvent>()
        val listen = launchCollect(s, events)
        s.noteSignedIn(host.me(book, 42L, "Asha", null))
        assertEquals(1, host.logOuts)
        assertNull("the duplicate is gone", book.list.value.byId(added.id))
        assertEquals(AccountRules.ADOPTED_ID, book.list.value.activeId)
        assertEquals("tdlib", host.openOn)
        assertFalse(AccountDirs.pathsFor(base, added).databaseDir.exists())
        kotlinx.coroutines.delay(50)
        listen.cancel()
        assertEquals(listOf<AccountEvent>(AccountEvent.SameAccount(book.list.value.byId(AccountRules.ADOPTED_ID)!!)), events)
    }

    @Test
    fun `a signed in profile records who it is and its photo`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        val added = (s.add() as AddResult.Added).profile
        s.noteSignedIn(host.me(book, 7L, "Ravi", byteArrayOf(1, 2, 3)))
        val now = book.list.value.byId(added.id)!!
        assertEquals(7L, now.telegramId)
        assertEquals("Ravi", now.name)
        assertFalse(now.adding)
        assertTrue(File(now.photo!!).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `a file that does not parse starts again with the device's own login, the copy before when there is one`() {
        file.writeText("{\"v\":1,\"profiles\":[{\"id\":")
        assertEquals(AccountRules.adopted(1_000L), testBook(dir).list.value)

        val book = testBook(dir)
        book.update { it.copy(profiles = it.profiles + Profile("p2", "p2", telegramId = 9L)) }
        book.update { it.replace(it.byId("p2")!!.copy(name = "Second")) }
        file.writeText("garbage")
        val read = testBook(dir).list.value
        assertEquals("the backup copy from the write before", listOf(AccountRules.ADOPTED_ID, "p2"), read.profiles.map { it.id })
    }

    @Test
    fun `entries that are not plain names, repeats and a fourth profile are skipped`() {
        val text = """{"v":1,"active":"zz","profiles":[
            {"id":"main","folder":null},
            {"id":"../x","folder":"p1"},
            {"id":"p2","folder":"../../etc"},
            {"id":"p3","folder":"p3","telegramId":"lots"},
            {"id":"p3","folder":"p9"},
            {"id":"p4","folder":"p4"},
            {"id":"p5","folder":"p5"},
            {"id":"p6","folder":null}
        ]}"""
        val list = AccountCodec.decode(text)!!
        assertEquals(listOf("main", "p3", "p4"), list.profiles.map { it.id })
        assertEquals("an active id that is not there is the first", "main", list.activeId)
        assertEquals(0L, list.byId("p3")?.telegramId)
    }

    @Test
    fun `a signed in profile whose folder is gone is recoverable, not a crash`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        val added = (s.add() as AddResult.Added).profile
        s.noteSignedIn(host.me(book, 5L, "Gone", null))
        s.switchTo(AccountRules.ADOPTED_ID)
        val paths = AccountDirs.pathsFor(base, added)
        paths.databaseDir.deleteRecursively()
        val signedIn = book.list.value.byId(added.id)!!
        assertEquals(ProfileState.Recoverable(ProfileState.Reason.FolderMissing), s.stateOf(signedIn))
        val result = s.switchTo(added.id)
        assertEquals(SwitchResult.Recoverable(ProfileState.Recoverable(ProfileState.Reason.FolderMissing)), result)
        assertEquals("nothing opened", AccountRules.ADOPTED_ID, book.list.value.activeId)
        assertEquals(SwitchResult.Switched, s.switchTo(added.id, signInAgain = true))
        assertTrue(paths.databaseDir.isDirectory)

        paths.databaseDir.deleteRecursively()
        paths.databaseDir.writeText("not a folder")
        assertEquals(ProfileState.Recoverable(ProfileState.Reason.NotAFolder), AccountDirs.stateOf(paths, signedIn))
    }

    @Test
    fun `a profile PIN waits 30 seconds after five wrong tries`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        assertFalse(s.setPin(AccountRules.ADOPTED_ID, "12a4"))
        assertTrue(s.setPin(AccountRules.ADOPTED_ID, "1234"))
        val stored = book.list.value.active!!.pin!!
        assertTrue("a salted hash, never the digits", stored.startsWith("v1:") && "1234" !in stored)
        var now = 100_000L
        repeat(4) { assertTrue(s.checkPin(AccountRules.ADOPTED_ID, "0000", now) is PinCheck.Wrong) }
        val fifth = s.checkPin(AccountRules.ADOPTED_ID, "0000", now) as PinCheck.Wrong
        assertEquals(now + ProfilePin.WAIT_MS, fifth.attempts.waitUntil)
        now += 10_000
        assertEquals(PinCheck.Waiting(20_000L), s.checkPin(AccountRules.ADOPTED_ID, "1234", now))
        // The wait outlives a restart.
        val again = AccountSwitcher(testBook(dir), FakeHost(), base = { base })
        assertTrue(again.checkPin(AccountRules.ADOPTED_ID, "1234", now + 1_000) is PinCheck.Waiting)
        now += 20_000
        assertEquals(PinCheck.Right, s.checkPin(AccountRules.ADOPTED_ID, "1234", now))
        assertEquals(0, book.list.value.active?.pinFailures)
        assertTrue(s.setPin(AccountRules.ADOPTED_ID, null))
        assertEquals(PinCheck.NoPin, s.checkPin(AccountRules.ADOPTED_ID, "1234", now))
    }

    @Test
    fun `killed part way through adding, the half made profile and its folder go and the last one reopens`() = runBlocking {
        val book = testBook(dir)
        val half = Profile("pabc123", "pabc123", adding = true)
        AccountDirs.make(AccountDirs.pathsFor(base, half))
        book.update { it.copy(profiles = it.profiles + half, switchingTo = half.id) }

        val restarted = testBook(dir)
        val list = restarted.list.value
        assertEquals(AccountRules.ADOPTED_ID, list.activeId)
        assertNull(list.switchingTo)
        assertNull(list.byId(half.id))
        assertEquals(listOf("pabc123"), list.trash)
        restarted.sweep(base)
        assertFalse(AccountDirs.pathsFor(base, half).databaseDir.exists())
        assertTrue(restarted.list.value.trash.isEmpty())
    }

    @Test
    fun `the open profile's cache leaves room for the sleeping ones, never under a quarter`() {
        assertEquals(700L, AccountRules.sharedCeiling(1_000L, 300L))
        assertEquals(250L, AccountRules.sharedCeiling(1_000L, 2_000L))
        assertEquals(1_000L, AccountRules.sharedCeiling(1_000L, -5L))
    }

    @Test
    fun `scoped files are the adopted profile's own names, another profile's beside them`() {
        assertNotNull(Accounts.scopedFile(File("/x/home-cache.json")))
        assertEquals("home-cache.json", Accounts.scopedFile(File("/x/home-cache.json")).name)
        assertEquals(File("/a/tdlib-p1"), AccountDirs.beside(File("/a/tdlib"), "p1"))
    }
    private fun entry(extra: String) =
        "{\"v\":1,\"active\":\"main\",\"profiles\":[{\"id\":\"main\",\"folder\":null$extra}]}"

    @Test
    fun `a stored PIN that is blank, oversized or not text locks, never reads as no PIN`() {
        val bad = listOf("\"\"", "\"   \"", "\"" + "x".repeat(300) + "\"", "1234", "true", "[]", "{}", "1.5")
        for (value in bad) {
            val pin = AccountCodec.decode(entry(",\"pin\":$value"))!!.profiles.single().pin
            assertEquals(value, ProfilePin.DAMAGED, pin)
        }
        val locked = AccountCodec.decode(entry(",\"pin\":\"\""))!!.profiles.single()
        for (guess in listOf("0000", "1234", "9999")) assertTrue(ProfilePin.check(locked, guess, 0L).second is PinCheck.Wrong)
        assertEquals("it stays locked once written", ProfilePin.DAMAGED, AccountCodec.decode(AccountCodec.encode(AccountCodec.decode(entry(",\"pin\":7"))!!))!!.profiles.single().pin)
    }

    @Test
    fun `someone who never set a PIN is not locked, from an old file or a damaged one`() {
        assertNull("an old file without the key", AccountCodec.decode(entry(""))!!.profiles.single().pin)
        assertNull(AccountCodec.decode(entry(",\"pin\":null"))!!.profiles.single().pin)
        assertNull(AccountCodec.decode(entry(",\"pinFailures\":\"x\",\"pinWaitLeftMs\":[],\"name\":5"))!!.profiles.single().pin)
        for (damaged in listOf("", "{", "\u0000\u0000", "x".repeat(300_000))) {
            file.writeText(damaged)
            File(file.path + ".bak").writeText(damaged)
            assertNull(testBook(dir).list.value.active?.pin)
        }
    }

    @Test
    fun `the copy before never opens a profile that has a new PIN`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        assertTrue(s.setPin(AccountRules.ADOPTED_ID, "1234"))
        for (damaged in listOf("", "{ not json", "x".repeat(300_000))) {
            file.writeText(damaged)
            val pin = testBook(dir).list.value.active?.pin
            assertNotNull(damaged.take(12), pin)
            assertTrue(PinHash.verify("1234", pin))
        }
    }

    @Test
    fun `a list with a PIN written by the version before gets it into the copy at the next start`() = runBlocking {
        val pinned = AccountRules.adopted(1L).let { l -> l.replace(ProfilePin.set(l.profiles.single(), "1234")!!) }
        File(file.path + ".bak").writeText(AccountCodec.encode(AccountRules.adopted(1L)))
        file.writeText(AccountCodec.encode(pinned))
        testBook(dir)
        file.writeText("cut short")
        assertNotNull(testBook(dir).list.value.active?.pin)
    }

    @Test
    fun `removing the PIN reaches the copy too, so a damaged file does not bring it back`() = runBlocking {
        val s = switcher(testBook(dir))
        s.setPin(AccountRules.ADOPTED_ID, "1234")
        s.setPin(AccountRules.ADOPTED_ID, null)
        file.writeText("")
        assertNull(testBook(dir).list.value.active?.pin)
    }

    @Test
    fun `the two-step note is missing until looked, off when unreadable, and survives the file`() {
        assertNull(AccountCodec.decode(entry(",\"pin\":\"x\""))!!.profiles.single().pinReset)
        assertNull(AccountCodec.decode(entry(",\"pinReset\":null"))!!.profiles.single().pinReset)
        for (value in listOf("\"100\"", "-1", "1.5", "[]", "{}", "true")) {
            assertEquals(value, 0L, AccountCodec.decode(entry(",\"pinReset\":$value"))!!.profiles.single().pinReset)
        }
        val kept = AccountCodec.decode(entry(",\"pinReset\":5000000000"))!!
        assertEquals(5_000_000_000L, AccountCodec.decode(AccountCodec.encode(kept))!!.profiles.single().pinReset)
    }

    @Test
    fun `the note is for a PIN profile that is open, for its own account, and a new PIN forgets it`() = runBlocking {
        val book = testBook(dir)
        val s = switcher(book)
        val id = AccountRules.ADOPTED_ID
        s.noteSignedIn(SignedInAs(id, host.generation, 100L, "Asha", null))
        s.noteTwoStep(id, true, 100L)
        assertNull("no PIN", book.list.value.active?.pinReset)
        s.setPin(id, "1234")
        s.noteTwoStep(id, true, 101L)
        assertNull("another account", book.list.value.active?.pinReset)
        s.noteTwoStep(id, false, 100L)
        assertEquals(0L, book.list.value.active?.pinReset)
        s.noteTwoStep(id, true, 100L)
        assertEquals(100L, book.list.value.active?.pinReset)
        s.setPin(id, "5678")
        assertNull(book.list.value.active?.pinReset)
    }

    @Test
    fun `a damaged main file never replaces the good copy before it`() {
        val pinned = AccountRules.adopted(1L).let { l -> l.replace(ProfilePin.set(l.profiles.single(), "1234")!!) }
        File(file.path + ".bak").writeText(AccountCodec.encode(pinned))
        file.writeText("cut short")
        AccountStore(file).write(pinned)
        assertNotNull(AccountCodec.decode(File(file.path + ".bak").readText())?.profiles?.single()?.pin)
    }

    @Test
    fun `a list that cannot be read keeps a PIN asked for`() {
        val dir = Files.createTempDirectory("tm-accounts-locked").toFile()
        val files = pinnedList(dir)
        files.forEach { it.setReadable(false, false) }
        if (files.any { it.canRead() }) return
        val profile = testBook(dir).list.value.profiles.single()
        assertTrue(ProfilePin.check(profile, "1234", 1L).second is PinCheck.Wrong)
        files.forEach { it.setReadable(true, false) }
        val again = testBook(dir).list.value.profiles.single()
        assertEquals(PinCheck.Right, ProfilePin.check(again, "1234", 1L).second)
    }

    @Test
    fun `an unread or damaged list with no byte kept opens`() {
        for (damage in listOf<(File) -> Unit>({ it.setReadable(false, false) }, { it.writeText("{") })) {
            val dir = Files.createTempDirectory("tm-accounts-nobyte").toFile()
            val files = pinnedList(dir)
            File(files.first().path + ".pins").delete()
            files.forEach(damage)
            assertNull(testBook(dir).list.value.profiles.single().pin)
            files.forEach { it.setReadable(true, false) }
        }
    }

    @Test
    fun `both copies damaged with a PIN stay locked until the session is ended`() {
        val dir = Files.createTempDirectory("tm-accounts-damaged").toFile()
        val files = pinnedList(dir)
        files.forEach { it.writeText("{") }
        repeat(2) {
            val profile = testBook(dir).list.value.profiles.single()
            assertTrue(ProfilePin.check(profile, "1234", 1L).second is PinCheck.Wrong)
            assertEquals("{", files.first().readText())
        }
        // A sign in step with no session ended: opens for this run, the files as they were.
        val book = testBook(dir)
        book.releaseStandIn(ended = false)
        assertNull(book.list.value.profiles.single().pin)
        assertEquals("{", files.first().readText())
        // Ended from Telegram: set aside, and a new list.
        book.releaseStandIn(ended = true)
        assertEquals("{", File(files.first().path + ".damaged").readText())
        val again = testBook(dir)
        assertNull(again.list.value.profiles.single().pin)
        assertFalse(again.listUnread)
    }

    @Test
    fun `an ended session over an unread list opens it and keeps every profile and PIN`() {
        val dir = Files.createTempDirectory("tm-accounts-ended").toFile()
        val files = pinnedList(dir)
        testBook(dir).run {
            update { l -> l.copy(profiles = l.profiles + Profile(id = "p2", folder = "p2")) }
            settle()
        }
        val before = testBook(dir).list.value
        fun unread() = AccountBook(AccountStore(files.first()) { throw IOException("disk") }, pause = {})
        val book = unread()
        assertTrue(ProfilePin.check(book.list.value.profiles.single(), "1234", 1L).second is PinCheck.Wrong)
        book.releaseStandIn(ended = true)
        assertNull(book.list.value.profiles.single().pin)
        // Still unread on the next run: open, and nothing moved or written over.
        assertNull(unread().list.value.profiles.single().pin)
        assertTrue(files.none { File(it.path + ".damaged").exists() })
        assertEquals(before, testBook(dir).list.value)
        assertEquals(PinCheck.Right, ProfilePin.check(before.profiles.first(), "1234", 1L).second)
    }

    @Test
    fun `a PIN set while the list stays unreadable is asked for at the next start, with the way back`() {
        val dir = Files.createTempDirectory("tm-accounts-newpin").toFile()
        val files = pinnedList(dir)
        fun unread() = AccountBook(AccountStore(files.first()) { throw IOException("disk") }, pause = {})
        val kept = files.first().readText()
        val book = unread()
        book.releaseStandIn(ended = true)
        book.update { l -> l.replace(ProfilePin.set(l.profiles.single(), "9999")!!) }
        book.settle()
        val next = unread()
        assertNotNull(next.list.value.profiles.single().pin)
        assertEquals(kept, files.first().readText())
        next.releaseStandIn(ended = true)
        assertNull(next.list.value.profiles.single().pin)
        assertNull(unread().list.value.profiles.single().pin)
    }

    @Test
    fun `a PIN set and removed while the list stays unreadable leaves the byte as it was`() {
        for (was in listOf<Byte?>(null, 0, 1)) {
            val dir = Files.createTempDirectory("tm-accounts-unpin").toFile()
            val files = pinnedList(dir)
            val pins = File(files.first().path + ".pins")
            if (was == null) pins.delete() else pins.writeBytes(byteArrayOf(was))
            val book = AccountBook(AccountStore(files.first()) { throw IOException("disk") }, pause = {})
            book.releaseStandIn(ended = false)
            book.update { l -> l.replace(ProfilePin.set(l.profiles.single(), "9999")!!) }
            book.update { l -> l.copy(profiles = l.profiles.map { it.copy(pin = null) }) }
            book.settle()
            assertEquals("byte before: $was", was, if (pins.isFile) pins.readBytes().single() else null)
        }
    }

    @Test
    fun `no profile is added while the list is unread`() = runBlocking {
        val dir = Files.createTempDirectory("tm-accounts-noadd").toFile()
        val files = pinnedList(dir)
        val book = AccountBook(AccountStore(files.first()) { throw IOException("disk") }, pause = {})
        book.releaseStandIn(ended = true)
        assertEquals(AddResult.Failed, switcher(book).add())
        assertEquals(1, book.list.value.profiles.size)
        val model = ProfilePicker.model(book.list.value, { ProfileState.Ready }, false, book.listUnread)
        assertFalse(model.canAdd)
        assertFalse("not the limit line either", model.atLimit)
    }

    @Test
    fun `a read that works when tried again gives the list`() {
        val dir = Files.createTempDirectory("tm-accounts-retry").toFile()
        val files = pinnedList(dir)
        files.forEach { it.setReadable(false, false) }
        if (files.any { it.canRead() }) return
        val book = AccountBook(AccountStore(files.first()), pause = { files.forEach { it.setReadable(true, false) } })
        assertFalse(book.listUnread)
        assertEquals(PinCheck.Right, ProfilePin.check(book.list.value.profiles.single(), "1234", 1L).second)
    }

    @Test
    fun `a list with no PIN that cannot be read opens as before`() {
        val dir = Files.createTempDirectory("tm-accounts-open").toFile()
        val files = pinnedList(dir)
        testBook(dir).run { update { l -> l.replace(l.profiles.single().copy(pin = null)) }; settle() }
        files.forEach { it.setReadable(false, false) }
        if (files.any { it.canRead() }) return
        assertNull(testBook(dir).list.value.profiles.single().pin)
        files.forEach { it.setReadable(true, false) }
    }

    @Test
    fun `no list and an empty list open with no PIN`() {
        val fresh = Files.createTempDirectory("tm-accounts-fresh").toFile()
        assertNull(testBook(fresh).list.value.profiles.single().pin)
        val empty = Files.createTempDirectory("tm-accounts-empty").toFile()
        empty.resolve(Accounts.FILE_NAME).writeText("")
        assertNull(testBook(empty).list.value.profiles.single().pin)
    }

    /** A list and its copy with a PIN, as a run left them. */
    private fun pinnedList(dir: File): List<File> {
        testBook(dir).run {
            update { l -> l.replace(ProfilePin.set(l.profiles.single(), "1234")!!) }
            settle()
        }
        val file = dir.resolve(Accounts.FILE_NAME)
        return listOf(file, File(file.path + ".bak"))
    }

    @Test
    fun `a list that could not be read is never written over`() {
        val pinned = AccountRules.adopted(1L).let { l -> l.replace(ProfilePin.set(l.profiles.single(), "1234")!!) }
        val backup = File(file.path + ".bak")
        file.writeText(AccountCodec.encode(pinned))
        backup.writeText(AccountCodec.encode(pinned))
        val files = listOf(file, backup)
        files.forEach { it.setReadable(false, false) }
        // Nothing to take away on Windows or as root.
        if (files.any { it.canRead() }) return
        val book = testBook(dir)
        book.update { it.copy(trash = listOf("gone")) }
        book.settle()
        files.forEach { it.setReadable(true, false) }
        // Readable again: what is in memory is still not the list, so it stays unwritten.
        book.settle()
        assertEquals(pinned, testBook(dir).list.value)
    }
}

private fun launchCollect(s: AccountSwitcher, into: MutableList<AccountEvent>) =
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        s.events.collect { synchronized(into) { into += it } }
    }
