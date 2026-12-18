package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** HX109: Continue watching holds one card per show, the episode watched last, and a film stays one card. */
class ContinueBySeriesTest {

    private var nextId = 1L

    private fun record(fileName: String, chatId: Long = 7, updatedAt: Long = 0, positionMs: Long = 10_000) = ResumeRecord(
        chatId = chatId,
        messageId = nextId++,
        fileId = 1,
        title = fileName,
        chatTitle = "Shows",
        sizeBytes = 1,
        durationSec = 60,
        positionMs = positionMs,
        durationMs = 60_000,
        updatedAt = updatedAt,
        fileName = fileName,
    )

    private fun continueRow(records: List<ResumeRecord>, layout: HomeLayout = HomeLayout()): HomeRow.Continue? =
        HomeRows.build(records, emptyList(), emptyMap(), null, layout = layout).filterIsInstance<HomeRow.Continue>().firstOrNull()

    @Test
    fun `several episodes of one show are one card, the one watched last, with its own place`() {
        val old = record("Harbour.Notes.S01E02.mkv", updatedAt = 10, positionMs = 5_000)
        val last = record("Harbour.Notes.S02E04.mkv", updatedAt = 30, positionMs = 45_000)
        val mid = record("Harbour.Notes.S01E05.mkv", updatedAt = 20)
        val row = continueRow(listOf(old, last, mid))!!
        assertEquals(listOf(last.messageId), row.records.map { it.messageId })
        assertEquals(45_000L, row.records.single().positionMs)
        assertEquals(1, row.total)
    }

    @Test
    fun `a film stays one card of its own, beside the show's card, in the order they stood`() {
        val film = record("Quiet.Harbour.2021.1080p.mkv", updatedAt = 50)
        val a = record("Harbour.Notes.S01E02.mkv", updatedAt = 40)
        val b = record("Harbour.Notes.S01E03.mkv", updatedAt = 20)
        val other = record("Lighthouse.S03E01.mkv", updatedAt = 10)
        val row = continueRow(listOf(film, a, b, other))!!
        assertEquals(listOf(film.messageId, a.messageId, other.messageId), row.records.map { it.messageId })
    }

    @Test
    fun `a show spread over two chats is one card`() {
        val here = record("Harbour.Notes.S01E02.mkv", chatId = 7, updatedAt = 10)
        val there = record("Harbour.Notes.S01E03.mkv", chatId = 9, updatedAt = 20)
        val row = continueRow(listOf(here, there))!!
        assertEquals(listOf(there.messageId), row.records.map { it.messageId })
    }

    @Test
    fun `copies of one episode fold first, then the show`() {
        val small = record("Harbour.Notes.S01E02.480p.mkv", updatedAt = 10)
        val big = record("Harbour.Notes.S01E02.1080p.mkv", updatedAt = 20)
        val next = record("Harbour.Notes.S01E03.1080p.mkv", updatedAt = 15)
        val row = continueRow(listOf(small, big, next))!!
        assertEquals(listOf(big.messageId), row.records.map { it.messageId })
    }

    @Test
    fun `a file that names no show, and an old line with only a caption's code, fold with nothing else`() {
        val bare = record("S01E02.mkv", updatedAt = 10)
        val other = record("S01E03.mkv", chatId = 9, updatedAt = 20)
        val film = record("Khalifa.2026.mkv", updatedAt = 5)
        val film2 = record("Another.Film.2025.mkv", updatedAt = 4)
        assertNull(HomeRows.seriesKeyOf(film))
        assertEquals(4, continueRow(listOf(bare, other, film, film2))!!.records.size)
    }

    @Test
    fun `a huge history folds in one pass and keeps the newest of each show`() {
        val records = (1..2_000).map { n -> record("Show.${n % 50}.S01E${(n % 20) + 1}.mkv", updatedAt = n.toLong()) } +
            (1..2_000).map { n -> record("Film.$n.20${10 + n % 15}.mkv", updatedAt = n.toLong()) }
        val folded = HomeRows.foldSeries(HomeRows.foldCopies(records))
        // 50 shows and 2000 films, nothing lost but the older episodes of a show.
        assertEquals(2_050, folded.size)
        val shows = folded.filter { HomeRows.seriesKeyOf(it) != null }
        assertEquals(50, shows.size)
        for (show in shows) {
            val key = HomeRows.seriesKeyOf(show)
            assertTrue(records.filter { HomeRows.seriesKeyOf(it) == key }.all { it.updatedAt <= show.updatedAt })
        }
    }

    @Test
    fun `a remake with another year is another show, in one chat or two`() {
        val old = record("Doctor.Who.1963.S01E02.mkv", updatedAt = 10)
        val new = record("Doctor.Who.2005.S01E03.mkv", updatedAt = 20)
        val elsewhere = record("Doctor.Who.2005.S01E04.mkv", chatId = 9, updatedAt = 5)
        assertEquals(setOf(old.messageId, new.messageId), continueRow(listOf(old, new))!!.records.map { it.messageId }.toSet())
        // The 2005 episodes still fold with each other, across chats.
        assertEquals(2, continueRow(listOf(old, new, elsewhere))!!.records.size)
    }

    @Test
    fun `a show with a year and the same title with none are never folded`() {
        val plain = record("Fargo.S01E02.mkv", updatedAt = 10)
        val dated = record("Fargo.2014.S01E03.mkv", updatedAt = 20)
        assertEquals(2, continueRow(listOf(plain, dated))!!.records.size)
        val moreDated = record("Fargo.2014.S01E05.mkv", chatId = 9, updatedAt = 30)
        assertEquals(listOf(plain.messageId, moreDated.messageId), continueRow(listOf(plain, dated, moreDated))!!.records.map { it.messageId })
    }

    @Test
    fun `a film with an episode-like name and a year never folds with a show`() {
        val show = record("Harbour.Notes.S01E02.mkv", updatedAt = 10)
        val film = record("Harbour.Notes.2021.1080p.mkv", updatedAt = 20)
        assertNull(HomeRows.seriesKeyOf(film))
        assertEquals(2, continueRow(listOf(show, film))!!.records.size)
    }

    @Test
    fun `an empty history and Continue off leave no row`() {
        assertNull(continueRow(emptyList()))
        val a = record("Harbour.Notes.S01E02.mkv")
        assertNull(continueRow(listOf(a), HomeLayout(continueWatching = false)))
    }

    @Test
    fun `removing a show's card takes every episode of it in progress, so the show does not come back`() = runBlocking {
        val dir = Files.createTempDirectory("tm-continue-series").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val old = MediaItemFor("Harbour.Notes.S01E02.mkv", 1)
        val last = MediaItemFor("Harbour.Notes.S01E03.mkv", 2)
        val other = MediaItemFor("Other.Show.S01E01.mkv", 3)
        for ((item, at) in listOf(old to 10L, last to 20L, other to 30L)) {
            settings.saveResumePosition(
                item.chatId, item.messageId, 600_000L, 3_600_000L,
                ResumeRecord.encode(fileId = 1, title = item.title, chatTitle = "Shows", sizeBytes = 5_000, durationSec = 3_600, updatedAt = at, fileName = item.fileName),
            )
        }
        val cards = HomeRows.foldSeries(HomeRows.foldCopies(settings.continueWatching.first()))
        val card = cards.first { it.messageId == last.messageId }
        val undo = HistoryEdits.removeContinueCards(settings, watched, listOf(card))
        val after = HomeRows.foldSeries(HomeRows.foldCopies(settings.continueWatching.first()))
        assertEquals(listOf(other.messageId), after.map { it.messageId })
        // Undo brings the whole show back, in its old order.
        HistoryEdits.undo(settings, watched, undo)
        assertEquals(cards.map { it.messageId }, HomeRows.foldSeries(HomeRows.foldCopies(settings.continueWatching.first())).map { it.messageId })
        assertEquals(setOf(old.messageId, last.messageId, other.messageId), settings.continueWatching.first().map { it.messageId }.toSet())
    }

    @Test
    fun `bare episode files of one chat are one card, in two chats two cards`() {
        val a = record("Episode 78.mkv", updatedAt = 10).copy(caption = "Harbour Notes")
        val b = record("Episode 82.mkv", updatedAt = 20).copy(caption = "Harbour Notes")
        val c = record("Episode 85.mkv", updatedAt = 30).copy(caption = "Harbour Notes")
        assertEquals(listOf(c.messageId), continueRow(listOf(a, b, c))!!.records.map { it.messageId })
        val x = record("Episode 78.mkv", chatId = 9, updatedAt = 15).copy(caption = "Harbour Notes")
        val y = record("Episode 85.mkv", chatId = 9, updatedAt = 25).copy(caption = "Harbour Notes")
        assertEquals(2, continueRow(listOf(a, b, c, x, y))!!.records.size)
    }

    @Test
    fun `a blank file name and a blank caption do not crash`() {
        val blank = record("", updatedAt = 1).copy(title = "", caption = "")
        val spaces = record("   ", updatedAt = 2).copy(title = " ", caption = "  ")
        HomeRows.seriesKeyOf(blank)
        HomeRows.seriesKeyOf(spaces)
        continueRow(listOf(blank, spaces))
    }

    @Test
    fun `removing a bare-code card removes all of its episodes`() = runBlocking {
        val dir = Files.createTempDirectory("tm-continue-bare").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val items = listOf("Episode 78.mkv", "Episode 82.mkv", "Episode 85.mkv").mapIndexed { n, name -> MediaItemFor(name, n + 1L) }
        items.forEachIndexed { n, item ->
            settings.saveResumePosition(
                item.chatId, item.messageId, 600_000L, 3_600_000L,
                ResumeRecord.encode(fileId = 1, title = item.title, chatTitle = "Shows", sizeBytes = 5_000, durationSec = 3_600, updatedAt = 10L + n, fileName = item.fileName, caption = "Harbour Notes"),
            )
        }
        val cards = HomeRows.foldSeries(HomeRows.foldCopies(settings.continueWatching.first()))
        assertEquals(1, cards.size)
        HistoryEdits.removeContinueCards(settings, watched, cards)
        assertTrue(settings.continueWatching.first().isEmpty())
    }

    @Test
    fun `a finished episode drops the copy in another chat and notes its removal for sync`() = runBlocking {
        val dir = Files.createTempDirectory("tm-continue-finish").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val here = MediaItemFor("Harbour.Notes.S01E02.mkv", 1)
        val there = MediaItemFor("Harbour.Notes.S01E02.mkv", 2).copy(chatId = 9)
        for (item in listOf(here, there)) {
            settings.saveResumePosition(
                item.chatId, item.messageId, 600_000L, 3_600_000L,
                ResumeRecord.encode(fileId = 1, title = item.title, chatTitle = "Shows", sizeBytes = 5_000, durationSec = 3_600, updatedAt = 10L, fileName = item.fileName),
            )
        }
        // Played to the credits in the first chat.
        settings.saveResumePosition(here.chatId, here.messageId, 3_590_000L, 3_600_000L)
        assertTrue(settings.continueWatching.first().isEmpty())
        val removals = settings.rawEntries().keys.filter { it.startsWith(SyncDocuments.RESUME_REMOVAL_PREFIX) }
        assertTrue(SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(there.chatId, there.messageId) in removals)
    }

    @Test
    fun `unnamed episodes are never folded, and removing one keeps the other's progress`() = runBlocking {
        val a = record("Episode 78.mkv", updatedAt = 10)
        val b = record("Episode 85.mkv", updatedAt = 20)
        assertNull(HomeRows.seriesKeyOf(a))
        assertEquals(2, continueRow(listOf(a, b))!!.records.size)
        val dir = Files.createTempDirectory("tm-continue-unnamed").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        for ((n, name) in listOf("Episode 78.mkv", "Episode 85.mkv").withIndex()) {
            val item = MediaItemFor(name, n + 1L)
            settings.saveResumePosition(
                item.chatId, item.messageId, 600_000L, 3_600_000L,
                ResumeRecord.encode(fileId = 1, title = item.title, chatTitle = "Shows", sizeBytes = 5_000, durationSec = 3_600, updatedAt = 10L + n, fileName = item.fileName),
            )
        }
        val cards = HomeRows.foldSeries(HomeRows.foldCopies(settings.continueWatching.first()))
        HistoryEdits.removeContinueCards(settings, watched, listOf(cards.first()))
        assertEquals(1, settings.continueWatching.first().size)
    }

    @Test
    fun `a finished copy with no place of its own notes no removal`() = runBlocking {
        val dir = Files.createTempDirectory("tm-continue-noplace").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val here = MediaItemFor("Harbour.Notes.S01E02.mkv", 1)
        val there = MediaItemFor("Harbour.Notes.S01E02.mkv", 2).copy(chatId = 9)
        // Only the meta line of the other copy is left (its place already gone).
        settings.saveResumePosition(
            here.chatId, here.messageId, 600_000L, 3_600_000L,
            ResumeRecord.encode(fileId = 1, title = here.title, chatTitle = "Shows", sizeBytes = 5_000, durationSec = 3_600, updatedAt = 10L, fileName = here.fileName),
        )
        settings.saveResumePosition(here.chatId, here.messageId, 3_590_000L, 3_600_000L)
        val removals = settings.rawEntries().keys.filter { it.startsWith(SyncDocuments.RESUME_REMOVAL_PREFIX) }
        assertFalse(SyncDocuments.RESUME_REMOVAL_PREFIX + ProgressKeys.of(there.chatId, there.messageId) in removals)
    }

    private fun MediaItemFor(name: String, id: Long) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 1, durationSec = 60, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    @Test
    fun `an up next card stands for a show with no resume record, and is folded away by a real one`() {
        val next = record("Harbour.Notes.S01E03.mkv", updatedAt = 30, positionMs = 0)
        val row = HomeRows.build(emptyList(), emptyList(), emptyMap(), null, upNext = listOf(next)).filterIsInstance<HomeRow.Continue>().single()
        assertEquals(listOf(next.messageId), row.records.map { it.messageId })
        val real = record("Harbour.Notes.S01E04.mkv", updatedAt = 20)
        val both = HomeRows.build(listOf(real), emptyList(), emptyMap(), null, upNext = listOf(next)).filterIsInstance<HomeRow.Continue>().single()
        assertEquals(listOf(next.messageId), both.records.map { it.messageId })
    }
}
