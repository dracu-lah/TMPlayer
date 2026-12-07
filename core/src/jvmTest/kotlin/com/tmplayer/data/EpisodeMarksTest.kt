package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** HX108: an episode's Mark this and earlier as watched and Mark following as watched. */
class EpisodeMarksTest {

    private var nextId = 1L

    private fun video(fileName: String, size: Long = 1, seconds: Int = 60) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = nextId.toInt(),
        title = fileName,
        sizeBytes = size,
        durationSec = seconds,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
    )

    private fun showOf(items: List<MediaItem>) =
        SeriesShelf.arrange(items).filterIsInstance<ShelfEntry.Show>().single().series

    private fun key(episode: SeriesEpisode) = ProgressKeys.of(episode.item.chatId, episode.item.messageId)

    private fun lines(choices: List<ShowMarks.Choice>) = choices.map { it.scope to it.count }

    private fun ten() = showOf((1..10).map { video("Harbour.Notes.S01E${it.toString().padStart(2, '0')}.mkv") })

    @Test
    fun `a middle episode offers earlier and following, each with its count`() {
        val show = ten()
        val fifth = show.episodes[4]
        val choices = ShowMarks.around(show, fifth) { false }
        assertEquals(listOf(ShowMarks.Scope.Through to 5, ShowMarks.Scope.Following to 5), lines(choices))
        assertEquals(fifth, choices.first().anchor)
        assertTrue(choices.all { it.watched })
        // Through ends on the episode itself, in the show's order.
        assertEquals(show.episodes.take(5), choices[0].episodes)
        assertEquals(show.episodes.drop(5), choices[1].episodes)
    }

    @Test
    fun `the first episode has nothing earlier and the last nothing after`() {
        val show = ten()
        assertEquals(listOf(ShowMarks.Scope.Following to 9), lines(ShowMarks.around(show, show.episodes.first()) { false }))
        assertEquals(listOf(ShowMarks.Scope.Through to 10), lines(ShowMarks.around(show, show.episodes.last()) { false }))
    }

    @Test
    fun `watched episodes are left out so their day is not touched`() {
        val show = ten()
        val done = show.episodes.take(3).map(::key).toSet() + key(show.episodes[6])
        val choices = ShowMarks.around(show, show.episodes[4]) { key(it) in done }
        assertEquals(listOf(ShowMarks.Scope.Through to 2, ShowMarks.Scope.Following to 4), lines(choices))
        for (choice in choices) for (episode in choice.episodes) assertFalse(key(episode) in done)
        // Everything earlier already watched: no "earlier" line, the page's own button covers the anchor.
        val earlierDone = show.episodes.take(4).map(::key).toSet()
        assertEquals(listOf(ShowMarks.Scope.Following to 5), lines(ShowMarks.around(show, show.episodes[4]) { key(it) in earlierDone }))
        // All watched: nothing at all.
        assertTrue(ShowMarks.around(show, show.episodes[4]) { true }.isEmpty())
    }

    @Test
    fun `two seasons with the same episode number keep their own place in the order`() {
        val show = showOf(
            (1..3).map { video("Harbour.Notes.S01E0$it.mkv") } + (1..3).map { video("Harbour.Notes.S02E0$it.mkv") },
        )
        val secondOne = show.seasons[1].episodes[0]
        // Season two's first episode: all of season one is earlier, none of season two.
        val choices = ShowMarks.around(show, secondOne) { false }
        assertEquals(listOf(ShowMarks.Scope.Through to 4, ShowMarks.Scope.Following to 2), lines(choices))
        assertEquals(show.seasons[0].episodes + secondOne, choices[0].episodes)
        // Season one's last: following runs into season two.
        val firstThree = show.seasons[0].episodes[2]
        assertEquals(listOf(ShowMarks.Scope.Through to 3, ShowMarks.Scope.Following to 3), lines(ShowMarks.around(show, firstThree) { false }))
    }

    @Test
    fun `specials are a run of their own`() {
        val show = showOf(
            (1..3).map { video("Harbour.Notes.S00E0$it.mkv") } + (1..4).map { video("Harbour.Notes.S01E0$it.mkv") },
        )
        val special = show.episodes.first { it.season == 0 && it.episode == 2 }
        val regular = show.episodes.first { it.season == 1 && it.episode == 3 }
        val fromSpecial = ShowMarks.around(show, special) { false }
        assertTrue(fromSpecial.flatMap { it.episodes }.all { it.season == 0 })
        assertEquals(listOf(ShowMarks.Scope.Through to 2, ShowMarks.Scope.Following to 1), lines(fromSpecial))
        val fromRegular = ShowMarks.around(show, regular) { false }
        assertTrue(fromRegular.flatMap { it.episodes }.none { it.season == 0 })
        assertEquals(listOf(ShowMarks.Scope.Through to 3, ShowMarks.Scope.Following to 1), lines(fromRegular))
    }

    @Test
    fun `the same episode posted twice is one row, and a second row under its number comes after it`() {
        val twice = showOf(
            (1..4).flatMap { n -> listOf(video("Harbour.Notes.S01E0$n.mkv", size = 350), video("Harbour.Notes.S01E0$n.mkv", size = 1800)) },
        )
        // Copies fold: four rows, so three earlier of the fourth and an anchor found from either copy.
        assertEquals(4, twice.episodes.size)
        val third = twice.episodes[2]
        assertEquals(third, ShowMarks.anchorOf(twice, third.copies.last()))
        assertEquals(listOf(ShowMarks.Scope.Through to 3, ShowMarks.Scope.Following to 1), lines(ShowMarks.around(twice, third) { false }))
        // One mark per episode, however many copies it has.
        assertEquals(3, ShowMarks.toMark(ShowMarks.around(twice, third) { false }[0].episodes) { it.copies.first() }.size)
    }

    @Test
    fun `a show of one episode and a video with no number offer nothing`() {
        val one = Series(
            key = "solo", title = "Solo",
            seasons = listOf(SeriesSeason(1, listOf(SeriesEpisode(video("Solo.S01E01.mkv"), 1, 1)))),
        )
        assertTrue(ShowMarks.around(one, one.episodes.single()) { false }.isEmpty())
        // A file with no number is no episode of the show.
        assertNull(ShowMarks.anchorOf(ten(), video("Harbour.Notes.behind.the.scenes.mkv")))
    }

    @Test
    fun `five hundred episodes are two lines and linear`() {
        val big = showOf((1..500).map { video("Long.Anime.S01E${it.toString().padStart(3, '0')}.mkv") })
        val choices = ShowMarks.around(big, big.episodes[249]) { false }
        assertEquals(listOf(ShowMarks.Scope.Through to 250, ShowMarks.Scope.Following to 250), lines(choices))
    }

    @Test
    fun `marking a range is one write, forgets the place in progress and Undo puts back only what it did`() = runBlocking {
        val dir = Files.createTempDirectory("tm-episode-marks").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val show = ten()
        val inProgress = show.episodes[2].item
        settings.saveResumePosition(
            inProgress.chatId, inProgress.messageId, 600_000L, 3_600_000L,
            ResumeRecord.encode(fileId = 1, title = "Harbour Notes", chatTitle = "Shows", sizeBytes = 1, durationSec = 3_600, updatedAt = 5),
        )
        watched.watchLater.add(WatchLaterRecord.of(show.episodes[1].item, "Shows", 1L))
        // Episode one was watched on its own day; the range must leave that day alone.
        val earlier = WatchedRecord.of(show.episodes[0].item, "Shows", 111L, manual = true)
        watched.markWatched(earlier)

        val choice = ShowMarks.around(show, show.episodes[4]) { key(it) == key(show.episodes[0]) }.first()
        assertEquals(4, choice.count)
        val (count, undo) = ShowEdits.applyWatched(settings, watched, choice, "Shows", now = 5_000L)
        assertEquals(4, count)
        assertNotNull(undo)

        val marks = watched.watched.first()
        for (index in 0..4) assertTrue(key(show.episodes[index]) in marks)
        assertFalse(key(show.episodes[5]) in marks)
        assertEquals(111L, marks.getValue(key(show.episodes[0])).watchedAt)
        assertEquals(0L, settings.resumePosition(inProgress.chatId, inProgress.messageId))
        assertTrue(watched.watchLater.items.first().isEmpty())

        HistoryEdits.undo(settings, watched, undo!!)
        val after = watched.watched.first()
        // The earlier mark stays; the four the range wrote are gone; place and Watch later are back.
        assertEquals(setOf(key(show.episodes[0])), after.keys)
        assertEquals(111L, after.getValue(key(show.episodes[0])).watchedAt)
        assertEquals(600_000L, settings.resumePosition(inProgress.chatId, inProgress.messageId))
        assertEquals(1, watched.watchLater.items.first().size)
    }

    @Test
    fun `five hundred marks are written together and the Watched list keeps to its cap`() = runBlocking {
        val dir = Files.createTempDirectory("tm-episode-marks-big").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val big = showOf((1..500).map { video("Long.Anime.S01E${it.toString().padStart(3, '0')}.mkv") })
        val choice = ShowMarks.around(big, big.episodes[499]) { false }.single()
        assertEquals(500, choice.count)
        val (count, undo) = ShowEdits.applyWatched(settings, watched, choice, "Shows", now = 1_000_000L)
        assertEquals(500, count)
        assertEquals(500, watched.watched.first().size)
        HistoryEdits.undo(settings, watched, undo!!)
        assertTrue(watched.watched.first().isEmpty())
        // The removals noted for other devices stay within their cap.
        assertTrue(watched.rawEntries().keys.count { it.startsWith("w_") } == 0)
    }
}
