package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/**
 * Home's first screen from the disk (UX2, 2026-12-06): [HomeCache] is the snapshot, so these pin the
 * cases the plan listed: empty, one card, 200 cards, 100 KB of garbage, a wrong version, another
 * profile's file, a card with no picture, right to left titles, the clock moving, a write cut
 * short, an upgrade from a version with no file, the caps, and the size limits applied to cached rows.
 */
class HomeSnapshotTest {

    private lateinit var dir: File
    private lateinit var base: File

    @Before
    fun open() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("tm-home-snapshot").toFile()
        base = File(dir, "home-cache.json")
        HomeCache.file = base
        HomeCache.clear()
    }

    @After
    fun close() {
        HomeCache.file = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun item(chat: Long, message: Long, title: String = "Clip $message", size: Long = 200_000_000, mini: ByteArray? = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) = MediaItem(
        chatId = chat, messageId = message, fileId = (message % 100_000).toInt() + 1, title = title, sizeBytes = size, durationSec = 3_600,
        mimeType = "video/mp4", thumbnailFileId = if (mini == null) 0 else 3, miniThumbnail = mini, date = 1_700_000_000 + message.toInt(),
        fileName = "$title.mp4",
    )

    private fun chat(id: Long) = ChatSummary(id = id, title = "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, isPinned = false)

    private fun snapshot(chats: Int, perChat: Int, recent: Int = 0, savedAt: Long = 1L): HomeCache.Snapshot {
        val loaded = LinkedHashMap<Long, List<MediaItem>>()
        for (c in 1..chats) loaded[c.toLong()] = (1..perChat).map { item(c.toLong(), it.toLong() + c * 1_000L) }
        return HomeCache.Snapshot(
            loaded = loaded,
            recent = if (recent == 0) null else (1..recent).map { item(1, 90_000L + it) },
            partial = emptySet(),
            art = emptyMap(),
            savedAt = savedAt,
            chats = (1..chats).map { chat(it.toLong()) },
        )
    }

    // ---- what the file holds -------------------------------------------------------------------

    @Test
    fun `an empty snapshot round trips and says it is empty`() {
        val empty = HomeCache.Snapshot(emptyMap(), null, emptySet(), emptyMap(), 5L)
        val back = HomeCache.decode(HomeCache.encode(empty))
        assertNotNull(back)
        assertTrue(back!!.isEmpty)
    }

    @Test
    fun `one card round trips`() {
        val one = snapshot(chats = 1, perChat = 1)
        assertEquals(one, HomeCache.decode(HomeCache.encode(one)))
    }

    @Test
    fun `200 cards round trip and read well inside the television's budget`() {
        // 8 rows of 25: 200 cards, the plan's size.
        val big = snapshot(chats = 8, perChat = 25)
        val text = HomeCache.encode(big)
        assertEquals(big, HomeCache.decode(text))
        // The best of several reads once warm: the TV stick is slower than this machine, so the
        // JVM number only has to leave room (the plan's budget is 50 ms on the Mi TV).
        repeat(20) { HomeCache.decode(text) }
        val best = (1..10).minOf { val t = System.nanoTime(); HomeCache.decode(text); (System.nanoTime() - t) / 1_000_000.0 }
        println("HomeCache.decode of 200 cards: ${"%.2f".format(best)} ms for ${text.length / 1024} KB (${text.length / 200} bytes a card)")
        assertTrue("a 200 card file read in $best ms", best < 10.0)
        assertTrue("a 200 card file is ${text.length} bytes", text.length < 160 * 1024)
    }

    @Test
    fun `a card with no picture and a right to left title survive`() {
        val bare = item(4, 1, title = "فيلم قصير ‏(2024)", mini = null)
        val mixed = item(4, 2, title = "שלום עולם Hello 123")
        val one = HomeCache.Snapshot(mapOf(4L to listOf(bare, mixed)), null, emptySet(), emptyMap(), 9L)
        val back = HomeCache.decode(HomeCache.encode(one))!!.loaded.getValue(4L)
        assertEquals(listOf(bare, mixed), back)
        assertNull(back[0].miniThumbnail)
        assertEquals(0, back[0].thumbnailFileId)
    }

    // ---- what it refuses -----------------------------------------------------------------------

    @Test
    fun `100 KB of garbage is no cache and is not read as one`() {
        val junk = Random(7).nextBytes(100 * 1024)
        base.writeBytes(junk)
        assertNull(HomeCache.decode(String(junk, Charsets.ISO_8859_1)))
        HomeCache.clearMemoryForTest()
        assertNull(HomeCache.load())
        // And a long run of text that only looks like JSON.
        assertNull(HomeCache.decode("{\"v\":1,\"chats\":" + "[".repeat(100_000)))
        assertNull(HomeCache.decode("[".repeat(100_000)))
    }

    @Test
    fun `a wrong version is no cache`() {
        val text = HomeCache.encode(snapshot(1, 3))
        assertNull(HomeCache.decode(text.replace("\"v\":1", "\"v\":2")))
        assertNull(HomeCache.decode(text.replace("\"v\":1", "\"v\":0")))
        assertNull(HomeCache.decode("{\"chats\":[]}"))
    }

    @Test
    fun `no file, as on the first start after an update from a version with none, is no cache`() {
        assertFalse(base.exists())
        HomeCache.clearMemoryForTest()
        assertNull(HomeCache.load())
    }

    @Test
    fun `another profile's file is never read as this one's`() {
        HomeCache.save(snapshot(2, 3))
        val mine = base.readBytes()
        // The other profile's copy beside it, with other chats in it.
        val other = File(dir, "home-cache-p2.json")
        other.writeBytes(HomeCache.encodeBinary(snapshot(chats = 1, perChat = 1).let { it.copy(loaded = mapOf(999L to it.loaded.getValue(1L))) }))
        HomeCache.clearMemoryForTest()
        assertEquals(setOf(1L, 2L), HomeCache.load()?.loaded?.keys)
        assertTrue(mine.contentEquals(base.readBytes()))
        assertFalse("p2's chat is nowhere in this profile's file", 999L in HomeCache.decode(mine)!!.loaded.keys)
    }

    @Test
    fun `a write cut short leaves the old file as it was`() {
        HomeCache.save(snapshot(2, 3))
        val good = base.readBytes()
        // The app was killed half way through the next write: a torn temporary file beside the real one.
        File(dir, "home-cache.json.tmp").writeBytes(good.copyOf(good.size / 2))
        HomeCache.clearMemoryForTest()
        assertEquals(setOf(1L, 2L), HomeCache.load()?.loaded?.keys)
        assertTrue(good.contentEquals(base.readBytes()))
        // The next write goes through the same temporary name, and the result is whole.
        HomeCache.save(snapshot(3, 3))
        assertEquals(setOf(1L, 2L, 3L), HomeCache.decode(base.readBytes())?.loaded?.keys)
        assertFalse(File(dir, "home-cache.json.tmp").exists())
    }

    // ---- the clock -----------------------------------------------------------------------------

    @Test
    fun `a clock set back or never set is not believed fresh`() {
        val minute = 60_000L
        assertTrue(HomeCacheRules.isFresh(savedAt = 1_000_000, now = 1_030_000, staleMs = minute))
        assertFalse("older than the window", HomeCacheRules.isFresh(1_000_000, 1_000_000 + minute, minute))
        assertFalse("written 'in the future': the clock moved back", HomeCacheRules.isFresh(2_000_000, 1_000_000, minute))
        assertFalse("never stamped", HomeCacheRules.isFresh(0, 10, minute))
        assertFalse("a day later", HomeCacheRules.isFresh(1_000_000, 1_000_000 + 86_400_000, minute))
    }

    // ---- the caps ------------------------------------------------------------------------------

    @Test
    fun `a small Home is written as it is`() {
        val small = snapshot(chats = 5, perChat = 20, recent = 30)
        assertSame(small, HomeCacheRules.capped(small))
    }

    @Test
    fun `a huge account writes a few hundred cards, the first rows whole and the deep rows to their first screen`() {
        val huge = snapshot(chats = 64, perChat = 60, recent = 400).let { it.copy(art = (1..300).associate { n -> "k$n" to item(1, n.toLong()) }) }
        val capped = HomeCacheRules.capped(huge)
        val cards = capped.loaded.values.sumOf { it.size } + (capped.recent?.size ?: 0)
        assertTrue("$cards cards", cards <= 8 * 60 + 56 * 12 + 60)
        assertEquals(60, capped.loaded.getValue(1L).size)
        assertEquals(12, capped.loaded.getValue(9L).size)
        assertEquals(12, capped.loaded.getValue(64L).size)
        assertEquals(HomeCacheRules.RECENT_CARDS, capped.recent!!.size)
        assertEquals(HomeCacheRules.ART_CARDS, capped.art.size)
        // A row cut short is marked as having more, so the refresh reads on.
        assertTrue(9L in capped.partial && 64L in capped.partial)
        assertFalse("a whole row is not marked", 1L in capped.partial)
        // Home's order is kept: the chats list's order first.
        assertEquals((1L..64L).toList(), capped.loaded.keys.toList())
        // The file stays small enough to read at once on the slowest stick.
        val text = HomeCache.encode(capped)
        assertTrue("${text.length / 1024} KB", text.length < 700 * 1024)
    }

    @Test
    fun `the rows come in Home's order, not the order they happened to arrive in`() {
        val s = snapshot(chats = 12, perChat = 40)
        // Chat 12 answered first; Home lists it first too.
        val shuffled = s.copy(
            loaded = s.loaded.entries.sortedByDescending { it.key }.associate { it.key to it.value },
            chats = s.chats.reversed(),
        )
        val capped = HomeCacheRules.capped(shuffled)
        assertEquals(60.coerceAtMost(40), capped.loaded.getValue(12L).size)
        // Chats 12 down to 5 are the first eight rows: whole. Chat 4 and under are deep rows.
        assertEquals(40, capped.loaded.getValue(5L).size)
        assertEquals(12, capped.loaded.getValue(4L).size)
        assertEquals((12L downTo 1L).toList(), capped.loaded.keys.toList())
    }

    @Test
    fun `saving writes the capped file`() {
        HomeCache.save(snapshot(chats = 30, perChat = 60, recent = 100))
        val back = HomeCache.decode(base.readBytes())!!
        assertEquals(HomeCacheRules.RECENT_CARDS, back.recent!!.size)
        assertEquals(12, back.loaded.getValue(30L).size)
    }

    @Test
    fun `an empty row is not written, so the next start waits for Telegram's answer instead of saying nothing to show`() {
        // Chat 2 failed for good last run and was shown empty; Recently added too.
        val s = snapshot(chats = 2, perChat = 3).let { it.copy(loaded = it.loaded + (2L to emptyList()), recent = emptyList(), partial = setOf(2L)) }
        val capped = HomeCacheRules.capped(s)
        assertEquals(setOf(1L), capped.loaded.keys)
        assertNull(capped.recent)
        assertFalse("a row that is not kept is not marked as having more", 2L in capped.partial)
        HomeCache.save(s)
        HomeCache.clearMemoryForTest()
        assertEquals(setOf(1L), HomeCache.load()?.loaded?.keys)
        assertNull(HomeCache.load()?.recent)
    }

    @Test
    fun `a Home of empty rows alone leaves the last good copy on the disk`() {
        HomeCache.save(snapshot(chats = 2, perChat = 3))
        val good = base.readBytes()
        HomeCache.save(HomeCache.Snapshot(mapOf(1L to emptyList(), 2L to emptyList()), emptyList(), emptySet(), emptyMap(), 9L, listOf(chat(1), chat(2))))
        assertTrue(good.contentEquals(base.readBytes()))
        HomeCache.clearMemoryForTest()
        assertEquals(setOf(1L, 2L), HomeCache.load()?.loaded?.keys)
    }

    // ---- the viewer's rules over cached rows ---------------------------------------------------

    @Test
    fun `size limits changed since the file was written hold for the cached rows`() {
        val rows = mapOf(
            1L to listOf(item(1, 1, size = 5_000_000), item(1, 2, size = 400_000_000), item(1, 3, size = 90_000_000_000)),
            2L to listOf(item(2, 1, size = 700_000_000)),
        )
        val keep = { it: MediaItem -> SizeFilter.matches(it.sizeBytes, 50_000_000L, 4L * SizeFilter.GB) }
        val within = HomeCacheRules.within(rows, keep)
        assertEquals(listOf(2L), within.getValue(1L).map { it.messageId })
        assertEquals(1, within.getValue(2L).size)
        // Nothing to cut: the very same map comes back, so a state holding it does not change.
        assertSame(within, HomeCacheRules.within(within, keep))
        assertNull(HomeCacheRules.within(null as List<MediaItem>?, keep))
        assertEquals(listOf(2L), HomeCacheRules.within(rows.getValue(1L), keep)!!.map { it.messageId })
    }

    @Test
    fun `a locked chat has no row because Home builds its rows from the chats the lock allows`() {
        // The kids lock leaves the chat out of the list Home picks from, and a cached row, or a
        // cached Recently added card, of a chat outside it has no place in a built row.
        val allowed = chat(1)
        val s = snapshot(chats = 2, perChat = 5, recent = 0)
        val recent = (s.loaded.getValue(1L) + s.loaded.getValue(2L)).sortedBy { it.messageId }
        val rows = HomeRows.build(
            emptyList(), listOf(allowed), s.loaded, recent, recentMinStarred = 1, starred = setOf(1L), autoFill = false,
        )
        val shown = rows.flatMap { row ->
            when (row) {
                is HomeRow.Chat -> row.entries
                is HomeRow.Recent -> row.entries
                else -> emptyList()
            }
        }.mapNotNull { (it as? ShelfEntry.File)?.item?.chatId }
        assertTrue(shown.isNotEmpty())
        assertTrue("only the allowed chat's cards: $shown", shown.all { it == 1L })
    }

    // ---- where it lives ------------------------------------------------------------------------

    @Test
    fun `the snapshot is the device's own, in no backup and no sync file`() {
        // Backups carry named preferences and memories; none names the Home cache.
        val named = Backups.SETTINGS.keys + Backups.MEMORY.keys
        assertTrue(named.none { it.contains("home_cache") || it.contains("home_snapshot") || it.contains("home-cache") })
        // And the code that writes the backup and the sync file never touches the cache.
        listOf("Backup.kt", "ResumeSync.kt", "WatchedStore.kt").forEach { name ->
            val source = File("src/commonMain/kotlin/com/tmplayer/data/$name")
            if (source.isFile) assertFalse("$name reads the Home cache", source.readText().contains("HomeCache"))
        }
        // The cache file sits in the app's private folder, which Android does not back up (allowBackup is off).
        assertEquals("home-cache.json", base.name)
    }
}
