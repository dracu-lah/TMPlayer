package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files

class HomeCacheTest {

    private lateinit var dir: File
    private lateinit var base: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("home-cache-bin-test").toFile()
        base = File(dir, "home-cache.json")
        HomeCache.file = base
        HomeCache.clear()
    }

    @After
    fun tearDown() {
        HomeCache.file = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun item(
        chatId: Long,
        messageId: Long,
        title: String = "Show S01E0$messageId",
        fileName: String = "Show.S01E0$messageId.1080p.mkv",
        thumbId: Int = 91,
        thumbKey: String = "uniq_${chatId}_$messageId",
    ) = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = (messageId * 10).toInt(),
        title = title,
        sizeBytes = 750_000_000L,
        durationSec = 2_700,
        mimeType = "video/x-matroska",
        thumbnailFileId = thumbId,
        miniThumbnail = byteArrayOf(10, 20, 30, 40, -5, -120),
        date = 1_700_000_000 + messageId.toInt(),
        fileName = fileName,
        locality = MediaItem.Locality.Remote,
        onDevice = false,
        canBeSaved = true,
        caption = "Episode $messageId",
        width = 1920,
        height = 1080,
        topicId = 3,
        albumId = 99L,
        startSec = 12,
        albumPhotoFileId = 44,
        hasCover = true,
        pictureKey = thumbKey,
    )

    /** A badge written down may no longer be true: after a restart nothing says On device until the disk is read. */
    @Test
    fun aSavedCopyIsReadBackWithoutItsOnDeviceBadge() {
        val kept = item(7L, 1L, "Harbour Notes", "Harbour.Notes.mp4").copy(locality = MediaItem.Locality.Downloaded, onDevice = true)
        HomeCache.save(HomeCache.Snapshot(mapOf(7L to listOf(kept)), null, emptySet(), emptyMap(), 1L))
        HomeCache.clearMemoryForTest()
        val back = HomeCache.load()!!.loaded.getValue(7L).single()
        assertFalse(back.onDevice)
        assertEquals(MediaItem.Locality.Remote, back.locality)
    }

    @Test
    fun binarySnapshotRoundTripsEveryBuiltHomeRowVariantAndDeduplicatesMediaPool() {
        val ep1 = item(7L, 1L, "Harbour Notes S01E01", "Harbour.Notes.S01E01.1080p.mkv")
        val ep2 = item(7L, 2L, "Harbour Notes S01E02", "Harbour.Notes.S01E02.1080p.mkv")
        val pack = item(7L, 3L, "Harbour Notes Season 1", "Harbour.Notes.S01.Complete.mkv")
        val film = item(8L, 10L, "Northern Lights (2024)", "Northern.Lights.2024.1080p.mp4")
        val extra = item(8L, 11L, "Behind the Scenes", "Behind.mp4")

        val series = Series(
            key = "harbournotes",
            title = "Harbour Notes",
            seasons = listOf(
                SeriesSeason(
                    number = 1,
                    episodes = listOf(
                        SeriesEpisode(item = ep1, season = 1, episode = 1, copies = listOf(ep1)),
                        SeriesEpisode(item = ep2, season = 1, episode = 2, copies = listOf(ep2), alsoIn = listOf(ep1), part = 1),
                    ),
                ),
            ),
            packs = listOf(SeriesPack(item = pack, season = 1, seasonEnd = 2)),
        )
        val resumeRec = ResumeRecord(
            chatId = 8L,
            messageId = 10L,
            fileId = film.fileId,
            title = film.title,
            chatTitle = "Films",
            sizeBytes = film.sizeBytes,
            durationSec = film.durationSec,
            positionMs = 600_000L,
            durationMs = 2_700_000L,
            updatedAt = 123_456L,
            state = ResumeState(audioTrack = 1, audioLanguage = "en", subtitleTrack = 0, subtitleLanguage = "en", speed = 1.25f),
            fileName = film.fileName,
            caption = film.caption,
        )
        val laterRec = WatchLaterRecord(
            chatId = 7L,
            messageId = 1L,
            fileId = ep1.fileId,
            title = "Harbour Notes",
            fileName = ep1.fileName,
            chatTitle = "Shows",
            sizeBytes = ep1.sizeBytes,
            durationSec = ep1.durationSec,
            mimeType = ep1.mimeType,
            addedAt = 88_000L,
            series = "harbournotes",
        )
        val builtRows = listOf(
            HomeRow.Folders(listOf(ChatFolderSummary(3, "🎬 Clips", "Custom"), ChatFolderSummary(4, "Work"))),
            HomeRow.Continue(records = listOf(resumeRec)),
            HomeRow.Recent(
                entries = listOf(ShelfEntry.Show(series), ShelfEntry.File(film)),
                loaded = true,
                starredOnly = false,
                chatIds = listOf(7L, 8L),
                asRow = true,
            ),
            HomeRow.WatchLater(records = listOf(laterRec)),
            HomeRow.Listed(listId = "favs", name = "Weekend", records = listOf(laterRec), count = 3),
            HomeRow.NewEpisodes(episodes = listOf(NewEpisode(item = ep2, show = "Harbour Notes", code = "S01E02"))),
            HomeRow.Chat(
                chatId = 7L,
                title = "Shows",
                entries = listOf(ShelfEntry.Show(series)),
                loaded = true,
                more = listOf(extra),
                complete = false,
                fetched = 4,
            ),
        )
        val chats = listOf(
            ChatSummary(7L, "Shows", null, 0, ChatKind.Channel, isPinned = true),
            ChatSummary(8L, "Films", null, 0, ChatKind.Group, isPinned = false),
        )
        val snapshot = HomeCache.Snapshot(
            loaded = mapOf(7L to listOf(ep1, ep2, pack), 8L to listOf(film, extra)),
            recent = listOf(film, ep2, ep1),
            partial = setOf(7L),
            art = mapOf("8_10" to film),
            savedAt = 999_111L,
            chats = chats,
            rows = builtRows,
        )

        HomeCache.save(snapshot)
        assertTrue(base.isFile)
        val diskBytes = base.readBytes()
        assertEquals(0x544D4843, ByteBuffer.wrap(diskBytes, 0, 4).getInt())

        HomeCache.clearMemoryForTest()
        val loadedBack = HomeCache.load()
        assertNotNull(loadedBack)
        assertEquals(snapshot, loadedBack)
        assertEquals(builtRows, loadedBack!!.rows)

        // Pool deduplication shares identical MediaItem instances across loaded, recent, art, and built rows.
        val fromLoaded = loadedBack.loaded.getValue(8L).first()
        val fromRecent = loadedBack.recent!!.first()
        val fromRow = ((loadedBack.rows[2] as HomeRow.Recent).entries[1] as ShelfEntry.File).item
        assertTrue(fromLoaded === fromRecent && fromLoaded === fromRow)
    }

    @Test
    fun legacyJsonFileUpgradesGracefullyOnLoadAndNextSaveWritesBinary() {
        val film = item(5L, 12L, "Classic Film", "Classic.2020.mp4")
        val legacySnapshot = HomeCache.Snapshot(
            loaded = mapOf(5L to listOf(film)),
            recent = listOf(film),
            partial = emptySet(),
            art = emptyMap(),
            savedAt = 42_000L,
            chats = listOf(ChatSummary(5L, "Classics", null, 0, ChatKind.Channel)),
        )
        // Simulate pre-upgrade v1 JSON file on disk.
        base.writeText(HomeCache.encode(legacySnapshot))
        HomeCache.clearMemoryForTest()

        val upgradedRead = HomeCache.load()
        assertNotNull(upgradedRead)
        assertEquals(setOf(5L), upgradedRead!!.loaded.keys)
        assertTrue(upgradedRead.rows.isEmpty())

        // Saving with built rows replaces the file with binary TMHC format.
        val withBuilt = upgradedRead.copy(
            rows = listOf(HomeRow.Chat(5L, "Classics", listOf(ShelfEntry.File(film)), loaded = true, fetched = 1)),
        )
        HomeCache.save(withBuilt)
        assertEquals(0x544D4843, ByteBuffer.wrap(base.readBytes(), 0, 4).getInt())
        HomeCache.clearMemoryForTest()
        assertEquals(1, HomeCache.load()?.rows?.size)
    }

    @Test
    fun corruptTruncatedAndWrongVersionBinaryFramesReturnNullSafely() {
        val film = item(5L, 12L, "Classic Film", "Classic.2020.mp4")
        val valid = HomeCache.encodeBinary(
            HomeCache.Snapshot(
                loaded = mapOf(5L to listOf(film)),
                recent = listOf(film),
                partial = emptySet(),
                art = emptyMap(),
                savedAt = 10L,
                rows = listOf(HomeRow.Chat(5L, "Classics", listOf(ShelfEntry.File(film)), loaded = true, fetched = 1)),
            ),
        )
        assertNotNull(HomeCache.decodeBinary(valid))

        // Truncated at every prefix length.
        for (cut in listOf(0, 1, 4, 8, 9, valid.size / 2, valid.size - 1)) {
            assertNull("cut at $cut must return null", HomeCache.decode(valid.copyOf(cut)))
        }

        // Flipped payload byte fails checksum.
        val corrupted = valid.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 0x5A).toByte() }
        assertNull(HomeCache.decode(corrupted))

        // Wrong version byte is rejected.
        val wrongVersion = valid.copyOf().also { it[4] = 99 }
        assertNull(HomeCache.decode(wrongVersion))

        // Trailing garbage byte is rejected.
        assertNull(HomeCache.decode(valid + byteArrayOf(0x01)))
    }

    @Test
    fun multiAccountProfilesIsolateBinarySnapshotsAndWipeOnPurge() {
        val book = Accounts.open(dir)
        val adoptedId = book.active.id
        val second = Profile(id = "p2", folder = "k8m3n1")
        book.update { it.copy(profiles = it.profiles + second) }

        val itemA = item(1L, 1L, "Profile A", "A.mp4")
        val rowA = HomeRow.Chat(1L, "A", listOf(ShelfEntry.File(itemA)), loaded = true, fetched = 1)
        HomeCache.save(HomeCache.Snapshot(mapOf(1L to listOf(itemA)), null, emptySet(), emptyMap(), 100L, rows = listOf(rowA)))
        assertTrue(base.isFile)

        book.update { it.copy(activeId = second.id) }
        assertNull("second profile sees nothing of adopted profile", HomeCache.load())

        val itemB = item(2L, 2L, "Profile B", "B.mp4")
        val rowB = HomeRow.Chat(2L, "B", listOf(ShelfEntry.File(itemB)), loaded = true, fetched = 1)
        HomeCache.save(HomeCache.Snapshot(mapOf(2L to listOf(itemB)), null, emptySet(), emptyMap(), 200L, rows = listOf(rowB)))
        val secondFile = File(dir, "home-cache-k8m3n1.json")
        assertTrue(secondFile.isFile)

        book.update { it.copy(activeId = adoptedId) }
        HomeCache.clearMemoryForTest()
        assertEquals(listOf(rowA), HomeCache.load()?.rows)

        kotlinx.coroutines.runBlocking { book.purgeKeys("k8m3n1") }
        assertFalse(secondFile.exists())
    }

    @Test
    fun aSnapshotPastTheReadersLimitsIsNotWrittenAndTheLastGoodFileStays() {
        HomeCache.save(HomeCache.Snapshot(mapOf(7L to listOf(item(7L, 1L))), null, emptySet(), emptyMap(), 1L))
        val good = base.readBytes()
        val huge = item(7L, 2L).copy(caption = "x".repeat(70_000))
        HomeCache.save(HomeCache.Snapshot(mapOf(7L to listOf(item(7L, 1L), huge)), null, emptySet(), emptyMap(), 2L))
        assertTrue("a file the reader would refuse is never written", good.contentEquals(base.readBytes()))
        HomeCache.clearMemoryForTest()
        assertEquals(listOf(1L), HomeCache.load()?.loaded?.get(7L)?.map { it.messageId })
    }

    @Test
    fun theBinaryFrameKeepsTheSensitiveMark() {
        val marked = item(5L, 12L, "Marked", "Marked.2020.mp4").copy(sensitive = true)
        val plain = item(5L, 13L, "Plain", "Plain.2020.mp4")
        val bytes = HomeCache.encodeBinary(
            HomeCache.Snapshot(
                loaded = mapOf(5L to listOf(marked, plain)), recent = null, partial = emptySet(), art = emptyMap(), savedAt = 10L,
            ),
        )
        val back = HomeCache.decodeBinary(bytes)!!.loaded.getValue(5L)
        assertEquals(listOf(true, false), back.map { it.sensitive })
        // A frame of the previous format (version 2) is discarded, to be rebuilt.
        val old = bytes.copyOf()
        assertNull(HomeCache.decodeBinary(old.also { it[4] = 2 }))
    }

    @Test
    fun theLargeCoverIsKeptAndAnOlderCacheWithoutItStillReads() {
        val large = item(5L, 12L).copy(largeCoverFileId = 77)
        fun frame(one: MediaItem) = HomeCache.encodeBinary(
            HomeCache.Snapshot(loaded = mapOf(5L to listOf(one)), recent = null, partial = emptySet(), art = emptyMap(), savedAt = 10L),
        )
        val bytes = frame(large)
        assertEquals(77, HomeCache.decodeBinary(bytes)!!.loaded.getValue(5L).single().largeCoverFileId)

        // Version 3 has no id after the item: the one place 77 is written.
        val back = HomeCache.decodeBinary(olderFrame(bytes, version = 3, without = 77))!!.loaded.getValue(5L).single()
        assertEquals(0, back.largeCoverFileId)
        assertEquals(large.title, back.title)
    }

    @Test
    fun theFolderColorIsKeptAndAnOlderCacheWithoutItStillReads() {
        val folder = ChatFolderSummary(3, "Clips", "Custom", color = 77)
        val snapshot = HomeCache.Snapshot(emptyMap(), null, emptySet(), emptyMap(), 10L, rows = listOf(HomeRow.Folders(listOf(folder))))
        val bytes = HomeCache.encodeBinary(snapshot)
        assertEquals(listOf(HomeRow.Folders(listOf(folder))), HomeCache.decodeBinary(bytes)!!.rows)

        val back = HomeCache.decodeBinary(olderFrame(bytes, version = 4, without = 77))!!.rows
        assertEquals(listOf(HomeRow.Folders(listOf(folder.copy(color = -1)))), back)
    }

    /** [bytes] as [version] wrote them: the one number [without] taken out and the checksum made anew. */
    private fun olderFrame(bytes: ByteArray, version: Byte, without: Byte): ByteArray {
        val marker = byteArrayOf(0, 0, 0, without)
        val at = (9..bytes.size - 4).single { i -> bytes.copyOfRange(i, i + 4).contentEquals(marker) }
        // Nor did it write version 7's last three bytes (no pages, no layout, no card shape).
        val old = bytes.copyOfRange(0, at) + bytes.copyOfRange(at + 4, bytes.size - 3)
        old[4] = version
        var sum = -0x7ee3623b
        for (i in 9 until old.size) sum = (sum xor (old[i].toInt() and 0xFF)) * 0x01000193
        ByteBuffer.wrap(old, 5, 4).putInt(sum)
        return old
    }
}
