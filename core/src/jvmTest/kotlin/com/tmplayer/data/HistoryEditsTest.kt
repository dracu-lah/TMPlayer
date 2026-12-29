package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Remove from history, Clear history and their Undo ([HistoryEdits]). */
class HistoryEditsTest {

    private class Device {
        val dir = Files.createTempDirectory("tm-history").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
    }

    private fun line(title: String, updatedAt: Long) = ResumeRecord.encode(
        fileId = 11, title = title, chatTitle = "Films", sizeBytes = 5_000, durationSec = 6_000, updatedAt = updatedAt,
        state = ResumeState(audioTrack = 1, audioLanguage = "eng", speed = 1.25f),
    )

    private fun mark(messageId: Long, at: Long) = WatchedRecord(
        chatId = -100L, messageId = messageId, fileId = 7, title = "Ep $messageId", chatTitle = "Show",
        sizeBytes = 1_000, durationSec = 1_400, watchedAt = at, manual = true,
    )

    private fun later(messageId: Long, at: Long) = WatchLaterRecord(
        chatId = -100L, messageId = messageId, fileId = 9, title = "Film $messageId", fileName = "film$messageId.mkv",
        chatTitle = "Films", sizeBytes = 2_000, durationSec = 5_400, mimeType = "video/x-matroska", addedAt = at,
    )

    @Test
    fun `remove takes the card out and undo puts back the same place and order`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 1L, 600_000L, 3_600_000L, line("Alpha", 100))
        d.settings.saveResumePosition(-100L, 2L, 900_000L, 3_600_000L, line("Beta", 200))
        val before = d.settings.continueWatching.first()
        val beta = before.first { it.messageId == 2L }

        val undo = HistoryEdits.removeContinueCards(d.settings, d.watched, listOf(beta))
        assertEquals(1, undo.count)
        assertEquals(listOf(1L), d.settings.continueWatching.first().map { it.messageId })

        HistoryEdits.undo(d.settings, d.watched, undo)
        val after = d.settings.continueWatching.first()
        assertEquals(before, after)
        assertEquals(900_000L, d.settings.resumePosition(-100L, 2L))
        // The playing state kept in the description comes back with it.
        assertEquals(1.25f, after.first { it.messageId == 2L }.state?.speed)
    }

    @Test
    fun `removing the same card twice takes nothing the second time`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 1L, 600_000L, 3_600_000L, line("Alpha", 100))
        val card = d.settings.continueWatching.first().single()
        HistoryEdits.removeContinueCards(d.settings, d.watched, listOf(card))
        val second = HistoryEdits.removeContinueCards(d.settings, d.watched, listOf(card))
        assertTrue(second.isEmpty)
    }

    @Test
    fun `undo keeps a newer place written after the removal`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 1L, 600_000L, 3_600_000L, line("Alpha", 100))
        val card = d.settings.continueWatching.first().single()
        val undo = HistoryEdits.removeContinueCards(d.settings, d.watched, listOf(card))
        // Played again on this device before Undo was pressed.
        d.settings.saveResumePosition(-100L, 1L, 1_200_000L, 3_600_000L, line("Alpha", 300))
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(1_200_000L, d.settings.resumePosition(-100L, 1L))
    }

    @Test
    fun `remove from history takes the watched tick of the same video too`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 5L, 600_000L, 3_600_000L, line("Rewatch", 100))
        d.watched.markWatched(mark(5L, 50))
        val card = d.settings.continueWatching.first().single()
        val undo = HistoryEdits.removeContinueCards(d.settings, d.watched, listOf(card))
        assertTrue(d.settings.continueWatching.first().isEmpty())
        assertTrue(d.watched.history.first().isEmpty())
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(1, d.settings.continueWatching.first().size)
        assertEquals(listOf(mark(5L, 50)), d.watched.history.first())
    }

    @Test
    fun `bulk remove of watched cards and its undo`() = runBlocking {
        val d = Device()
        (1L..4L).forEach { d.watched.markWatched(mark(it, it * 10)) }
        val cards = d.watched.history.first().filter { it.messageId % 2 == 0L }
        val undo = HistoryEdits.removeWatchedCards(d.settings, d.watched, cards)
        assertEquals(2, undo.count)
        assertEquals(listOf(3L, 1L), d.watched.history.first().map { it.messageId })
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(4L, 3L, 2L, 1L), d.watched.history.first().map { it.messageId })
    }

    @Test
    fun `clear history empties both lists, keeps watch later, and undo brings them back`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 1L, 600_000L, 3_600_000L, line("Alpha", 100))
        d.settings.saveResumePosition(-100L, 2L, 700_000L, 3_600_000L, line("Beta", 200))
        d.watched.markWatched(mark(3L, 30))
        d.watched.watchLater.add(later(9L, 90))
        val before = d.settings.continueWatching.first()

        val undo = HistoryEdits.clear(d.settings, d.watched)
        assertEquals(3, undo.count)
        assertTrue(d.settings.continueWatching.first().isEmpty())
        assertTrue(d.watched.history.first().isEmpty())
        assertEquals(1, d.watched.watchLater.items.first().size)

        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(before, d.settings.continueWatching.first())
        assertEquals(1, d.watched.history.first().size)
        // Twice is harmless.
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(before, d.settings.continueWatching.first())
    }

    @Test
    fun `watch later remove, clear and undo keep each video's place in the list`() = runBlocking {
        val d = Device()
        (1L..3L).forEach { d.watched.watchLater.add(later(it, it * 10)) }
        val undo = HistoryEdits.removeLater(d.watched, listOf(later(2L, 0).key), 1)
        assertEquals(listOf(3L, 1L), d.watched.watchLater.items.first().map { it.messageId })
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(3L, 2L, 1L), d.watched.watchLater.items.first().map { it.messageId })

        val cleared = HistoryEdits.clearLater(d.watched)
        assertTrue(d.watched.watchLater.items.first().isEmpty())
        HistoryEdits.undo(d.settings, d.watched, cleared)
        assertEquals(listOf(3L, 2L, 1L), d.watched.watchLater.items.first().map { it.messageId })
    }

    private fun video(messageId: Long) = MediaItem(
        chatId = -100L, messageId = messageId, fileId = 11, title = "Alpha", sizeBytes = 5_000, durationSec = 6_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    @Test
    fun `mark as watched leaves Continue watching and undo restores the exact place`() = runBlocking {
        val d = Device()
        d.settings.saveResumePosition(-100L, 1L, 6_000_000L, 9_000_000L, line("Alpha", 100))
        d.watched.watchLater.add(later(1L, 90))
        val before = d.settings.continueWatching.first()

        val undo = HistoryEdits.markWatched(d.settings, d.watched, video(1L), "Films", now = 500)
        assertTrue(d.settings.continueWatching.first().isEmpty())
        assertTrue(d.watched.watchLater.items.first().isEmpty())
        assertEquals(listOf(1L), d.watched.history.first().map { it.messageId })

        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(before, d.settings.continueWatching.first())
        assertEquals(6_000_000L, d.settings.resumePosition(-100L, 1L))
        assertTrue(d.watched.history.first().isEmpty())
        assertEquals(listOf(1L), d.watched.watchLater.items.first().map { it.messageId })

        // Pressed twice: what is back stays, nothing doubles.
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(before, d.settings.continueWatching.first())
        assertTrue(d.watched.history.first().isEmpty())
    }

    @Test
    fun `undo of mark as watched keeps an earlier tick and a place played since`() = runBlocking {
        val d = Device()
        d.watched.markWatched(mark(1L, 50))
        d.settings.saveResumePosition(-100L, 1L, 6_000_000L, 9_000_000L, line("Alpha", 100))
        val undo = HistoryEdits.markWatched(d.settings, d.watched, video(1L), "Films", now = 500)
        // Played again before Undo: that newer place stands.
        d.settings.saveResumePosition(-100L, 1L, 7_000_000L, 9_000_000L, line("Alpha", 900))
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(7_000_000L, d.settings.resumePosition(-100L, 1L))
        assertEquals(listOf(mark(1L, 50)), d.watched.history.first())
    }

    @Test
    fun `ticks of several chats are written under their own names with one undo`() = runBlocking {
        val d = Device()
        val names = mapOf(1L to "Harbour", 2L to "Orchard")
        val undo = HistoryEdits.markManyWatched(d.settings, d.watched, listOf(video(1L), video(2L)), titleOf = { names.getValue(it.messageId) })
        assertEquals(2, undo.count)
        assertEquals(names, d.watched.history.first().associate { it.messageId to it.chatTitle })
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertTrue(d.watched.history.first().isEmpty())
    }

    @Test
    fun `mark many watched ticks all 40, undo takes only those it wrote, mark many unwatched reverses`() = runBlocking {
        val d = Device()
        val all = (1L..40L).map { video(it) }
        // One was watched on an earlier day: Undo must leave its tick alone.
        d.watched.markWatched(mark(7L, 50))
        d.settings.saveResumePosition(-100L, 3L, 600_000L, 3_600_000L, line("Ep 3", 100))

        val undo = HistoryEdits.markManyWatched(d.settings, d.watched, all, "Show", now = 10_000L)
        assertEquals(40, undo.count)
        assertEquals(40, d.watched.history.first().map { it.messageId }.toSet().size)
        assertEquals(0L, d.settings.resumePosition(-100L, 3L))

        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(7L), d.watched.history.first().map { it.messageId })
        assertEquals(600_000L, d.settings.resumePosition(-100L, 3L))

        HistoryEdits.markManyWatched(d.settings, d.watched, all, "Show", now = 20_000L)
        assertEquals(40, d.watched.history.first().size)
        HistoryEdits.markManyUnwatched(d.watched, all)
        assertTrue(d.watched.history.first().isEmpty())
    }

    @Test
    fun `mark many watched on nothing changes nothing`() = runBlocking {
        val d = Device()
        val undo = HistoryEdits.markManyWatched(d.settings, d.watched, emptyList(), "Show")
        assertTrue(undo.isEmpty)
        assertTrue(d.watched.history.first().isEmpty())
    }

    private fun episode(number: Int) = MediaItem(
        chatId = -100L, messageId = number.toLong(), fileId = number, title = "Harbour.Notes.S01E0$number.mkv",
        sizeBytes = 1_000L + number, durationSec = 2_700, mimeType = "video/x-matroska", thumbnailFileId = 0,
        miniThumbnail = null, date = 1, fileName = "Harbour.Notes.S01E0$number.mkv",
    )

    private suspend fun begin(d: Device, number: Int, at: Long) = d.settings.saveResumePosition(
        -100L, number.toLong(), 2_376_000L, 2_700_000L,
        ResumeRecord.encode(
            fileId = number, title = episode(number).title, chatTitle = "Show", sizeBytes = 1_000L + number,
            durationSec = 2_700, updatedAt = at, fileName = episode(number).fileName,
        ),
    )

    /** What Home's Continue watching shows: the places, and the up next cards beside them. */
    private suspend fun home(d: Device): List<Long> {
        val resume = d.settings.continueWatching.first()
        val marks = d.watched.history.first()
        val shows = NewEpisodes.inProgress(resume, marks)
        val pool = (1..6).map { episode(it) }
        val next = UpNext.cards(shows, shows.associate { it.key to pool }, resume, marks, d.settings.upNextDismissed.first())
        return (resume.map { it.messageId } + next.map { it.messageId }).sorted()
    }

    @Test
    fun `removing a begun episode from its menu leaves no card of the show`() = runBlocking {
        val d = Device()
        (1..4).forEach { d.watched.markWatched(WatchedRecord.of(episode(it), "Show", it * 1_000L, manual = false)) }
        begin(d, 5, 10_000L)
        assertEquals(listOf(5L), home(d))
        val undo = HistoryEdits.removeVideo(d.settings, d.watched, episode(5))
        assertEquals(emptyList<Long>(), home(d))
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(5L), home(d))
    }

    @Test
    fun `removing one of two begun episodes does not bring the other one up`() = runBlocking {
        val d = Device()
        begin(d, 4, 9_000L)
        begin(d, 5, 10_000L)
        val undo = HistoryEdits.removeVideo(d.settings, d.watched, episode(5))
        assertEquals(emptyList<Long>(), home(d))
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(4L, 5L), home(d))
    }

    @Test
    fun `removing an up next card takes the card, and undo brings it back`() = runBlocking {
        val d = Device()
        d.watched.markWatched(WatchedRecord.of(episode(4), "Show", 4_000L, manual = false))
        assertEquals(listOf(5L), home(d))
        val undo = HistoryEdits.removeVideo(d.settings, d.watched, episode(5))
        assertEquals(emptyList<Long>(), home(d))
        HistoryEdits.undo(d.settings, d.watched, undo)
        assertEquals(listOf(5L), home(d))
    }

    @Test
    fun `the one time tidy drops places a finish left behind and keeps a real rewatch`() = runBlocking {
        val d = Device()
        // 88 % and marked; marked after the place; begun again after the mark.
        begin(d, 1, 10_000L)
        d.settings.saveResumePosition(-100L, 2L, 600_000L, 2_700_000L, line("Two", 10_000L))
        d.settings.saveResumePosition(-100L, 3L, 600_000L, 2_700_000L, line("Three", 30_000L))
        (1..3).forEach { d.watched.markWatched(WatchedRecord.of(episode(it), "Show", 20_000L, manual = false)) }
        HistoryEdits.tidyFinished(d.settings, d.watched)
        assertEquals(listOf(3L), d.settings.continueWatching.first().map { it.messageId })
        assertEquals(3, d.watched.history.first().size)
    }
}
