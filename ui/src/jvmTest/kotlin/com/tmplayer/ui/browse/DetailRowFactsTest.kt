package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Translator
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a Details row says (user, 2026-12-06): the file's own facts always, the provider's only
 * when it matched, nothing for what is missing, and no value however bad ever reaches the row.
 */
class DetailRowFactsTest {
    private val s = Translator.english()

    private fun video(
        fileName: String = "Harbour.Notes.2021.1080p.WEB-DL.mkv",
        size: Long = 1_500_000_000,
        duration: Int = 6_600,
        width: Int = 1920,
        height: Int = 1080,
    ) = MediaItem(
        chatId = 7, messageId = 1, fileId = 1, title = fileName, sizeBytes = size, durationSec = duration,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = fileName,
        width = width, height = height,
    )

    private fun meta(year: Int? = 2021, overview: String = "A harbour town keeps a secret.") =
        MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Harbour Notes", year = year, overview = overview)

    @Test
    fun `with no match the row is the cleaned name, size, length and quality and nothing else`() {
        val facts = DetailRowFacts.of(video(), "Harbour Notes", null, false, s)
        assertEquals("Harbour Notes", facts.title)
        assertNull(facts.story)
        assertNull(facts.score)
        assertTrue(facts.genres.isEmpty())
        assertEquals("1080p", facts.quality?.text)
        assertEquals(s.formatter.size(1_500_000_000), facts.size)
        // The length stands in the line where the provider's runtime would be.
        assertEquals(s.formatter.duration(6_600), facts.runtime)
        assertFalse(facts.infoLine.contains("null"))
    }

    @Test
    fun `a match adds the year, the story, the genres, the runtime and the score`() {
        val extras = MetaExtras(genres = listOf("Drama", "Mystery", "Thriller", "Crime"), runtimeMin = 112, certification = "PG-13")
        val facts = DetailRowFacts.of(video(), "Harbour Notes", null, false, s, meta(), extras, MetaScore(ScoreSource.Imdb, 7.84))
        assertEquals(2021, facts.year)
        assertEquals("A harbour town keeps a secret.", facts.story)
        assertEquals(listOf("Drama", "Mystery", "Thriller"), facts.genres)
        assertEquals(s.formatter.duration(112 * 60L), facts.runtime)
        assertEquals(s.formatter.decimal(7.84, 1), facts.score)
        assertTrue(facts.infoLine.startsWith("2021"))
        assertTrue(facts.infoLine.contains("PG-13"))
        assertTrue(facts.hasDetails)
    }

    @Test
    fun `an episode's own story is the row's story when the provider has one`() {
        val info = meta().copy(episode = com.tmplayer.online.MetaEpisode(1, 2, "Two", overview = "The second night."))
        assertEquals("The second night.", DetailRowFacts.of(video(), "x", null, false, s, info).story)
    }

    @Test
    fun `the year comes from the name when nothing matched and is dropped when it cannot be a film's`() {
        assertEquals(2021, DetailRowFacts.of(video(), "x", null, false, s).year)
        assertNull(DetailRowFacts.cleanYear(0))
        assertNull(DetailRowFacts.cleanYear(-5))
        assertNull(DetailRowFacts.cleanYear(9999))
        assertEquals(1895, DetailRowFacts.cleanYear(1895))
        assertNull(DetailRowFacts.of(video("clip.mp4"), "clip", null, false, s, meta(year = 99999)).year)
    }

    @Test
    fun `garbage numbers never reach the row`() {
        val bad = video("clip.mp4", size = -5, duration = 0, width = -1, height = -1)
        val facts = DetailRowFacts.of(bad, "clip", WatchPoint(-4, -1), false, s)
        assertNull(facts.size)
        assertNull(facts.runtime)
        assertEquals(0f, facts.progress, 0f)
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 99.9, 1e12)) {
            assertNull("score $value", DetailRowFacts.scoreText(MetaScore(ScoreSource.Imdb, value), s))
        }
        assertEquals(0f, DetailRowFacts.cleanFraction(Float.NaN), 0f)
        assertEquals(1f, DetailRowFacts.cleanFraction(7f), 0f)
        assertEquals(0f, DetailRowFacts.cleanFraction(-3f), 0f)
        assertNull(DetailRowFacts.scoreText(MetaScore(ScoreSource.RottenTomatoes, 250.0), s))
        assertNull(DetailRowFacts.scoreText(MetaScore(ScoreSource.Metacritic, 1000.0), s))
        assertEquals(s.formatter.number(100), DetailRowFacts.scoreText(MetaScore(ScoreSource.Metacritic, 100.0), s)?.first)
        // A runtime of a million minutes is no runtime.
        val absurd = DetailRowFacts.of(video(), "x", null, false, s, null, MetaExtras(runtimeMin = 1_000_000))
        assertEquals(s.formatter.duration(6_600), absurd.runtime)
    }

    @Test
    fun `the story is one paragraph, cut short, with no control characters`() {
        assertNull(DetailRowFacts.cleanStory(null))
        assertNull(DetailRowFacts.cleanStory("   \n\t "))
        assertEquals("One two three.", DetailRowFacts.cleanStory("  One\n\ntwo\u0000   three.  "))
        val long = DetailRowFacts.cleanStory("word ".repeat(5_000))!!
        assertTrue(long.length <= DetailRowFacts.STORY_CHARS)
    }

    @Test
    fun `genres are trimmed, distinct, three at most and each cut`() {
        assertEquals(listOf("Drama"), DetailRowFacts.cleanGenres(listOf(" Drama ", "", "Drama", "  ")))
        assertEquals(3, DetailRowFacts.cleanGenres(listOf("a", "b", "c", "d", "e")).size)
        assertTrue(DetailRowFacts.cleanGenres(listOf("x".repeat(500))).single().length <= DetailRowFacts.GENRE_CHARS)
        assertTrue(DetailRowFacts.cleanGenres(null).isEmpty())
    }

    @Test
    fun `a name that is empty falls back to the file name, then to words`() {
        assertEquals("a.mkv", DetailRowFacts.cleanTitle("  ", "a.mkv", "Untitled video"))
        assertEquals("Untitled video", DetailRowFacts.cleanTitle("", "\u0000\u0001", "Untitled video"))
        assertEquals(DetailRowFacts.TITLE_CHARS, DetailRowFacts.cleanTitle("x".repeat(10_000), null, "u").length)
        val nameless = DetailRowFacts.of(video("", size = 0, duration = 0), "", null, false, s)
        assertEquals(s.gridRowUntitled, nameless.title)
    }

    @Test
    fun `progress at 0, 50 and 100 per cent and watched`() {
        val none = DetailRowFacts.of(video(), "x", null, false, s)
        assertEquals(0f, none.progress, 0f)
        assertNull(none.progressText)
        val half = DetailRowFacts.of(video(), "x", WatchPoint(3_300_000, 6_600_000), false, s)
        assertEquals(0.5f, half.progress, 0.001f)
        assertEquals(s.gridStoppedAt(s.formatter.clock(3_300_000)), half.progressText)
        val done = DetailRowFacts.of(video(), "x", WatchPoint(6_600_000, 6_600_000), true, s)
        assertEquals(0f, done.progress, 0f)
        assertEquals(s.commonWatched, done.progressText)
        assertTrue(done.watched)
        // A zero position is not "stopped at 0:00".
        assertNull(DetailRowFacts.of(video(), "x", WatchPoint(0, 6_600_000), false, s).progressText)
    }

    @Test
    fun `a show's row says its seasons and how far through, and keeps the counts in range`() {
        val facts = DetailRowFacts.ofShow("Harbour", "2 seasons", 3, 18, false, s, meta())
        assertEquals(s.seriesProgress(3, 18), facts.progressText)
        assertEquals(3f / 18, facts.progress, 0.001f)
        assertEquals("2 seasons", facts.runtime)
        val over = DetailRowFacts.ofShow("Harbour", "", 50, 18, false, s)
        assertEquals(1f, over.progress, 0f)
        val empty = DetailRowFacts.ofShow("Harbour", "", -4, -1, false, s)
        assertEquals(0f, empty.progress, 0f)
        assertNull(empty.progressText)
        assertEquals(s.seriesAllWatched, DetailRowFacts.ofShow("H", "", 18, 18, true, s).progressText)
        // 1 and 100 episodes.
        assertEquals(s.seriesProgress(1, 1), DetailRowFacts.ofShow("H", "", 1, 1, false, s).progressText)
        assertEquals(s.seriesProgress(40, 100), DetailRowFacts.ofShow("H", "", 40, 100, false, s).progressText)
    }

    @Test
    fun `the spoken label is the name, year, quality, size and where it stopped, in one go`() {
        val facts = DetailRowFacts.of(video(), "Harbour Notes", WatchPoint(3_300_000, 6_600_000), false, s)
        val spoken = facts.spoken
        assertTrue(spoken, spoken.startsWith("Harbour Notes, 2021, 1080p"))
        assertTrue(spoken.contains(s.formatter.size(1_500_000_000)))
        assertTrue(spoken.contains(s.formatter.clock(3_300_000)))
    }

    @Test
    fun `a title with an emoji or right to left text is kept as it is`() {
        val emoji = DetailRowFacts.of(video("x.mkv"), "Cats 🐱 2021", null, false, s)
        assertEquals("Cats 🐱 2021", emoji.title)
        val arabic = DetailRowFacts.of(video("x.mkv"), "ميناء المدينة", null, false, s)
        assertEquals("ميناء المدينة", arabic.title)
    }
}
