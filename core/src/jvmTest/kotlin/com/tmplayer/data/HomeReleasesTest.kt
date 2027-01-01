package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.file.Files

/** New releases on Home: who gets the row, what Recently added draws beside it, and what is kept. */
class HomeReleasesTest {

    private val dirs = ArrayList<java.io.File>()

    @Before
    fun setUp() {
        PlayPolicy.storeBuild = false
    }

    @After
    fun tearDown() {
        PlayPolicy.storeBuild = false
        ChatGate.set(null)
        dirs.forEach { it.deleteRecursively() }
    }

    private class Device(val settings: SettingsStore, val service: BackupService)

    private fun device(): Device {
        val dir = Files.createTempDirectory("tm-releases").toFile().also(dirs::add)
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val bookmarks = BookmarkStore(BookmarkStore.openDataStore(dir.resolve(BookmarkStore.FILE_NAME)))
        val metadata = com.tmplayer.online.MetadataStore(dir.resolve("metadata.properties"))
        return Device(settings, BackupService(settings, watched, metadata, "1.29.16", now = { 1L }, bookmarks = bookmarks))
    }

    private suspend fun Device.layout() = settings.homeLayout.first()

    private suspend fun Device.row() = layout().isOn(HomeOrder.RELEASES)

    private fun backup(vararg settings: Pair<String, Any>) = Backup(
        createdAt = 1, appVersion = "1.29.16", settings = mapOf(*settings), metadata = emptyMap(),
        favourites = emptySet(), recentSearches = emptyList(), memory = emptyMap(), resume = emptyList(), watched = emptyList(),
    )

    private fun video(id: Long, chatId: Long = 1, name: String = "Holiday ${id}x.mp4") = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_000,
        mimeType = "video/mp4", thumbnailFileId = 1, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private val chats = listOf(ChatSummary(1, "Chat 1", null, 0, ChatKind.Channel))
    private val videos = (1L..20L).map { video(it) }

    private fun cards(vararg ids: Long): List<ShelfEntry> = ids.map { ShelfEntry.File(videos[it.toInt() - 1]) }

    private fun build(
        layout: HomeLayout = HomeLayout(),
        releases: List<ShelfEntry> = cards(20, 19, 18, 17),
        shown: Boolean = false,
        continueWatching: List<ResumeRecord> = emptyList(),
    ) = HomeRows.build(
        continueWatching = continueWatching, favourites = chats, loaded = mapOf(1L to videos), recent = videos,
        recentMinStarred = 1, starred = setOf(1L), autoFill = true, layout = layout.copy(starredRows = false),
        releases = releases, releasesShown = shown,
    )

    private fun ids(entries: List<ShelfEntry>) = entries.map { (it as ShelfEntry.File).item.messageId }

    private fun List<HomeRow>.recent() = filterIsInstance<HomeRow.Recent>().single()

    private fun resume(id: Long) = ResumeRecord(
        chatId = 1, messageId = id, fileId = 1, title = "Film", chatTitle = "", sizeBytes = 1, durationSec = 60,
        positionMs = 10_000, durationMs = 60_000, updatedAt = 1,
    )

    // ---- the Default table -------------------------------------------------------------------

    @Test
    fun `a new viewer has the row between Continue watching and Recently added`() = runBlocking {
        val device = device()
        assertTrue(device.row())
        val rows = build(device.layout(), continueWatching = listOf(resume(1)))
        assertEquals(listOf("continue", "new-releases", "recent"), rows.map { it.key })
    }

    @Test
    fun `a viewer who never arranged Home has it, and Hide puts Home back as it was`() = runBlocking {
        val device = device()
        device.settings.setHomeRowOn(HomeOrder.WATCH_LATER, true)
        device.settings.setHomeContinue(false)
        assertTrue(device.row())
        device.settings.setHomeRowOn(HomeOrder.RELEASES, false)
        assertFalse(device.row())
        assertEquals(build(releases = emptyList(), layout = device.layout()), build(device.layout()))
        assertNull(build(device.layout()).recent().beside)
    }

    @Test
    fun `arranging Home keeps the row as it then stood`() = runBlocking {
        val device = device()
        device.settings.setHomeOrder(listOf("recent", "new-releases", "continue"))
        assertTrue(device.row())
        device.settings.setHomeRowOn(HomeOrder.RELEASES, false)
        device.settings.setHomeOrder(listOf("new-releases", "recent", "continue"))
        assertFalse("an order naming it does not switch it back on", device.row())
    }

    @Test
    fun `a viewer who arranged Home has it off, and Edit Home lists it`() = runBlocking {
        val device = device()
        device.service.restore(backup("home_order" to "recent,continue"))
        assertFalse(device.row())
        val listed = HomeOrder.editorRows(emptyList(), device.layout().order).map { it.key }
        assertTrue(HomeOrder.RELEASES in listed)
        // Moving a row in Edit Home leaves it off, though the saved order now names it.
        device.settings.setHomeOrder(listed)
        assertFalse(device.row())
        assertEquals(listOf("recent"), build(device.layout()).map { it.key })
        device.settings.setHomeRowOn(HomeOrder.RELEASES, true)
        assertTrue(device.row())
    }

    @Test
    fun `Recently added turned off before the row existed leaves it off, either way it is switched`() = runBlocking {
        val device = device()
        device.service.restore(backup("home_recent" to false))
        assertFalse(device.row())
        device.settings.setHomeRecent(true)
        assertFalse(device.row())
    }

    @Test
    fun `turning Recently added off keeps the row as it stood`() = runBlocking {
        val viaSettings = device()
        viaSettings.settings.setHomeRecent(false)
        assertTrue(viaSettings.row())
        val viaEditHome = device()
        viaEditHome.settings.setHomeRowOn(HomeOrder.RECENT, false)
        assertTrue(viaEditHome.row())
        val layout = viaEditHome.layout().copy(carousel = false)
        assertTrue("the row reads Recently added's chats", layout.needsRecent)
        assertFalse(layout.allOff)
    }

    @Test
    fun `an older device's order keeps the row off unless it names it`() = runBlocking {
        val off = device()
        off.service.restore(backup("home_order" to "continue,recent"))
        assertFalse(off.row())
        val on = device()
        on.service.restore(backup("home_order" to "continue,new-releases,recent"))
        assertTrue(on.row())
    }

    @Test
    fun `an old backup of a Home nobody arranged has the row, and the choice travels`() = runBlocking {
        val device = device()
        device.service.restore(backup("home_carousel" to false))
        assertTrue(device.row())
        device.settings.setHomeRowOn(HomeOrder.RELEASES, false)
        val fresh = device()
        fresh.service.restore((fresh.service.read(device.service.export()) as BackupRead.Ok).backup)
        assertFalse(fresh.row())
    }

    @Test
    fun `Default order changes no switch`() = runBlocking {
        val arranged = device()
        arranged.service.restore(backup("home_order" to "recent,continue"))
        arranged.settings.setHomeOrder(emptyList())
        assertTrue(arranged.layout().order.isEmpty())
        assertFalse(arranged.row())
        val never = device()
        never.settings.setHomeOrder(emptyList())
        assertTrue(never.row())
    }

    @Test
    fun `the carousel is led by the row's cards only while the row stands`() {
        assertEquals(listOf(20L, 19L, 18L, 17L), ids(build().recent().lead))
        assertEquals(emptyList<ShelfEntry>(), build(layout = HomeLayout(releases = false)).recent().lead)
        assertEquals(emptyList<ShelfEntry>(), build(releases = cards(20, 19, 18)).recent().lead)
        PlayPolicy.storeBuild = true
        assertEquals(emptyList<ShelfEntry>(), build().recent().lead)
    }

    @Test
    fun `fewer than four cards is no row, and once shown it stays down to two`() {
        val few = build(releases = cards(20, 19, 18))
        assertEquals(listOf("recent"), few.map { it.key })
        assertNull(few.recent().beside)
        assertEquals("new-releases", build(releases = cards(20, 19), shown = true).first().key)
        assertEquals(listOf("recent"), build(releases = cards(20), shown = true).map { it.key })
    }

    @Test
    fun `the Play build has no row and lists none`() = runBlocking {
        PlayPolicy.storeBuild = true
        val device = device()
        device.settings.setHomeRowOn(HomeOrder.RELEASES, true)
        assertFalse(device.row())
        assertEquals(listOf("recent"), build(device.layout()).map { it.key })
        assertFalse(HomeOrder.editorRows(emptyList(), emptyList()).any { it.key == HomeOrder.RELEASES })
    }

    @Test
    fun `a restored arrangement that never said takes the stored row off`() = runBlocking {
        for (old in listOf(backup("home_order" to "recent,continue"), backup("home_recent" to false))) {
            val device = device()
            device.settings.setHomeRowOn(HomeOrder.RELEASES, true)
            assertTrue(device.service.plan(old).settingsChanged > 0)
            device.service.restore(old)
            assertFalse(old.settings.toString(), device.row())
        }
        val untouched = device()
        untouched.settings.setHomeRowOn(HomeOrder.RELEASES, false)
        untouched.service.restore(backup("home_carousel" to false))
        assertFalse(untouched.row())
    }

    private suspend fun Device.stored() = "home_releases" in settings.rawEntries()

    private suspend fun Device.exported() = "home_releases" in (service.read(service.export()) as BackupRead.Ok).backup.settings

    @Test
    fun `the Play build stores nothing about the row and exports nothing`() = runBlocking {
        PlayPolicy.storeBuild = true
        val device = device()
        device.settings.setHomeOrder(listOf("recent", "continue"))
        device.settings.setHomeRecent(false)
        device.settings.setHomeRowOn(HomeOrder.RECENT, true)
        device.settings.setHomeRowOn(HomeOrder.RELEASES, true)
        assertFalse(device.stored())
        assertFalse(device.exported())
        // Even one stored by another build stays at home.
        PlayPolicy.storeBuild = false
        val before = device()
        before.settings.setHomeRowOn(HomeOrder.RELEASES, true)
        PlayPolicy.storeBuild = true
        assertFalse(before.exported())
    }

    @Test
    fun `the Play build takes nothing about the row from a backup`() = runBlocking {
        PlayPolicy.storeBuild = true
        val device = device()
        device.service.restore(backup("home_releases" to true, "home_order" to "recent,continue"))
        assertFalse(device.stored())
    }

    @Test
    fun `only the row on and nothing to draw says everything is off, once read`() {
        val layout = HomeLayout(carousel = false, continueWatching = false, recentlyAdded = false, starredRows = false, releases = true)
        assertTrue(build(layout, releases = cards(20, 19, 18)).none { it is HomeRow.Releases })
        assertFalse("still being read", layout.allOff(releasesRead = false))
        assertTrue(layout.allOff(releasesRead = true))
        assertFalse(layout.copy(continueWatching = true).allOff(releasesRead = true))
        assertTrue(layout.copy(releases = false).allOff(releasesRead = false))
    }

    // ---- the two rows ------------------------------------------------------------------------

    @Test
    fun `Recently added draws without the row's cards, and keeps all of them for the rest`() {
        val off = build(HomeLayout(releases = false)).recent()
        val on = build().recent()
        assertEquals(off.entries, on.entries)
        assertEquals((16L downTo 7L).toList(), ids(on.drawn))
        assertEquals((20L downTo 11L).toList(), ids(off.drawn))
    }

    @Test
    fun `another copy of a card is not drawn under it`() {
        val card = videos[19].copy(versions = listOf(videos[19], videos[18]))
        val rows = build(releases = listOf<ShelfEntry>(ShelfEntry.File(card)) + cards(17, 16, 15))
        val drawn = ids(rows.recent().drawn)
        assertFalse(20L in drawn)
        assertFalse(19L in drawn)
    }

    @Test
    fun `where the row holds all there is, Recently added draws it too`() {
        val four = videos.takeLast(4)
        val rows = HomeRows.build(
            emptyList(), chats, mapOf(1L to four), recent = four, recentMinStarred = 1, starred = setOf(1L),
            layout = HomeLayout(starredRows = false), releases = cards(20, 19, 18, 17),
        )
        assertNull(rows.recent().beside)
    }

    @Test
    fun `cards out of the chats read, 18+ or in Continue watching are not drawn`() {
        val other = ShelfEntry.File(video(30, chatId = 9))
        val marked = ShelfEntry.File(videos[0].copy(sensitive = true))
        val rows = build(releases = listOf(other, marked) + cards(20, 19, 18, 17, 16), continueWatching = listOf(resume(16)))
        assertEquals(listOf(20L, 19L, 18L, 17L), ids(rows.filterIsInstance<HomeRow.Releases>().single().entries))
    }

    // ---- the saved Home ----------------------------------------------------------------------

    private fun snapshot(rows: List<HomeRow>) = HomeCache.Snapshot(emptyMap(), null, emptySet(), emptyMap(), 1L, rows = rows)

    private fun kept(rows: List<HomeRow>) = HomeCache.decodeBinary(HomeCache.encodeBinary(snapshot(rows)))!!.rows

    @Test
    fun `the row and what Recently added draws beside it are read back`() {
        val rows = build()
        val back = kept(rows)
        assertEquals(rows.map { it.key }, back.map { it.key })
        assertEquals(listOf(1L), (back[0] as HomeRow.Releases).chatIds)
        assertEquals(ids((rows[0] as HomeRow.Releases).entries), ids((back[0] as HomeRow.Releases).entries))
        assertEquals(ids(rows.recent().drawn), ids(back.recent().drawn))
        assertEquals(ids(rows.recent().entries), ids(back.recent().entries))
    }

    @Test
    fun `an 18+ or locked card is never written`() {
        ChatGate.set(setOf(1L))
        val marked = ShelfEntry.File(video(40).copy(sensitive = true))
        val inCopy = ShelfEntry.File(video(41).copy(versions = listOf(video(41), video(42).copy(sensitive = true))))
        val locked = ShelfEntry.File(video(43, chatId = 2))
        val bytes = HomeCache.encodeBinary(snapshot(listOf(HomeRow.Releases(listOf(marked, inCopy, locked) + cards(20), listOf(1L)))))
        val back = HomeCache.decodeBinary(bytes)!!.rows.single() as HomeRow.Releases
        assertEquals(listOf(20L), ids(back.entries))
        val text = bytes.decodeToString()
        listOf(40, 41, 42, 43).forEach { assertFalse("video $it is in the file", "Holiday ${it}x" in text) }
        assertEquals(emptyList<HomeRow>(), kept(listOf(HomeRow.Releases(listOf(marked, locked), listOf(1L)))))
    }

    @Test
    fun `a version 7 frame still reads`() {
        val rows = build(HomeLayout(releases = false))
        val bytes = HomeCache.encodeBinary(snapshot(rows))
        // The row is last: its "no beside" byte stands before the pages, layout and card shape.
        val at = bytes.size - 4
        val old = bytes.copyOfRange(0, at) + bytes.copyOfRange(at + 1, bytes.size)
        old[4] = 7
        var sum = -0x7ee3623b
        for (i in 9 until old.size) sum = (sum xor (old[i].toInt() and 0xFF)) * 0x01000193
        ByteBuffer.wrap(old, 5, 4).putInt(sum)
        val back = HomeCache.decodeBinary(old)!!.rows
        assertEquals(ids(rows.recent().entries), ids(back.recent().entries))
        assertNull(back.recent().beside)
    }
}
