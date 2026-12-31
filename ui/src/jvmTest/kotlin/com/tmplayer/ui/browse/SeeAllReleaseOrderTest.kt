package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.ReleaseDate
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoSort
import com.tmplayer.data.VideoSorting
import com.tmplayer.i18n.L
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Recently added's See all by release date, and its New releases chip. */
class SeeAllReleaseOrderTest {

    private fun video(n: Int, name: String) = MediaItem(
        chatId = -1, messageId = n.toLong(), fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_000_000 - n, fileName = name,
    )

    // As they arrived, the newest first.
    private val yearOnly = video(1, "Salt road.mp4")
    private val unknown = video(2, "Night ferry.mp4")
    private val march = video(3, "Kite season.mp4")
    private val oldEpisode = video(4, "Lamp Street S01E01.mp4")
    private val newEpisode = video(5, "Lamp Street S01E02.mp4")
    private val may = video(6, "Glass harbour.mp4")
    private val alsoMarch = video(7, "Paper boats.mp4")

    private val entries = SeriesShelf.arrange(listOf(yearOnly, unknown, march, oldEpisode, newEpisode, may, alsoMarch))

    private val releases = SeeAllReleases(
        entries,
        mapOf(
            SeeAllReleases.id(yearOnly) to ReleaseDate(2026),
            SeeAllReleases.id(march) to ReleaseDate(2026, 20_520),
            SeeAllReleases.id(oldEpisode) to ReleaseDate(2019, 18_000),
            SeeAllReleases.id(newEpisode) to ReleaseDate(2026, 20_550),
            SeeAllReleases.id(may) to ReleaseDate(2026, 20_580),
            SeeAllReleases.id(alsoMarch) to ReleaseDate(2026, 20_520),
        ),
        fresh = setOf(SeeAllReleases.id(newEpisode), SeeAllReleases.id(may)),
    )

    private fun names(list: List<ShelfEntry>) = list.map {
        when (it) {
            is ShelfEntry.Show -> "Lamp Street"
            is ShelfEntry.File -> it.item.title.removeSuffix(".mp4")
        }
    }

    private fun screen(picks: SeeAllPicks, fresh: Set<String>? = releases.fresh) = SeeAllFilters.screen(
        entries, picks, listOf(-1L), { VideoSorting.Progress.Untouched }, 0L, fresh,
    )

    @Before
    fun github() {
        PlayPolicy.storeBuild = false
    }

    @After
    fun tidy() {
        PlayPolicy.storeBuild = false
    }

    @Test
    fun `by release date - days, a year alone, a show by its newest episode, two alike, no date last`() {
        assertEquals(
            listOf("Glass harbour", "Lamp Street", "Kite season", "Paper boats", "Salt road", "Night ferry"),
            names(SeeAllFilters.ordered(entries, VideoSort.Released, releases)),
        )
    }

    @Test
    fun `newest added and an index not yet read leave the order alone`() {
        assertEquals(entries, SeeAllFilters.ordered(entries, VideoSort.Newest, releases))
        assertEquals(entries, SeeAllFilters.ordered(entries, VideoSort.Released, null))
    }

    @Test
    fun `the chip keeps new releases, a show by any episode, and nothing before the index answers`() {
        val picks = SeeAllPicks(fresh = true)
        assertEquals(listOf("Lamp Street", "Glass harbour"), names(screen(picks)))
        assertTrue(screen(picks, fresh = null).isEmpty())
        assertEquals(1, picks.count)
        assertEquals(0, picks.behind)
    }

    @Test
    fun `the picks survive their saved string`() {
        for (picks in listOf(SeeAllPicks(), SeeAllPicks(fresh = true), SeeAllPicks(unwatched = true), SeeAllPicks(unwatched = true, fresh = true))) {
            assertEquals(picks, SeeAllPicks.decode(picks.encode()))
        }
    }

    @Test
    fun `the line says the order and what is filtered`() {
        val s = L.messages
        val title = { _: Long -> "Weekend" }
        assertEquals(s.homeSeeAllOrder, SeeAllFilters.line(SeeAllPicks(), 6, false, s, title))
        assertEquals(s.homeSeeAllReleasedOrder, SeeAllFilters.line(SeeAllPicks(), 6, true, s, title, VideoSort.Released))
        assertTrue(SeeAllFilters.line(SeeAllPicks(), 6, false, s, title, VideoSort.Released).contains(s.gridSortLoadedNote(6)))
        assertEquals(
            s.homeSeeAllReleasedFiltered(s.homeNewReleases, 2),
            SeeAllFilters.line(SeeAllPicks(fresh = true), 2, true, s, title, VideoSort.Released),
        )
    }

    @Test
    fun `the Play build offers neither`() {
        assertEquals(listOf(VideoSort.Newest, VideoSort.Released), SeeAllFilters.orders)
        PlayPolicy.storeBuild = true
        assertFalse(SeeAllFilters.releasesOffered)
        assertTrue(SeeAllFilters.orders.isEmpty())
    }
}
