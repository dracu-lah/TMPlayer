package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The carousel led by New releases: that row's cards first, then what it would have shown. */
class ReleasesLeadTest {

    private fun video(name: String, date: Int, chat: Long = 1) = MediaItem(
        chatId = chat, messageId = date.toLong(), fileId = date, title = name, sizeBytes = 900_000_000, durationSec = 6_000,
        mimeType = "video/mp4", thumbnailFileId = date, miniThumbnail = null, date = date, fileName = name,
    )

    private fun entry(name: String, date: Int) = ShelfEntry.File(video(name, date))

    private val added = listOf(entry("Quiet Harbour 2019.mkv", 50), entry("Night Train 2018.mkv", 40), entry("Paper Kite 2026.mkv", 30))
    private val release = entry("Salt Road 2026.mkv", 10)

    private fun recent(lead: List<ShelfEntry> = emptyList()) =
        HomeRow.Recent(added, loaded = true, starredOnly = false, lead = lead)

    private fun ids(picks: List<FeaturedPick>?) = picks?.map { it.item.messageId }

    @Test
    fun `with no row the candidates are today's`() {
        assertEquals(HomeFeatured.pick(added, 10), HomeFeatured.candidates(recent()))
    }

    @Test
    fun `new releases come first in the row's order, then today's order, each once`() {
        val lead = listOf(release, entry("Paper Kite 2026.mkv", 30))
        assertEquals(listOf(10L, 30L, 50L, 40L), ids(HomeFeatured.candidates(recent(lead))))
    }

    @Test
    fun `a long row leaves places for the rest`() {
        val lead = (1..10).map { entry("Release ${'A' + it} 2026.mkv", 100 + it) }
        val got = HomeFeatured.candidates(recent(lead))
        assertEquals(HomeFeatured.LIMIT + added.size, got.size)
    }

    @Test
    fun `a release's page stays while the row holds it, and the pages up keep their places`() {
        val shown = listOf(FeaturedPick(added[0]), FeaturedPick(release))
        val decided = listOf(FeaturedPick(added[1]), FeaturedPick(added[0]))
        val rows = listOf<HomeRow>(recent(listOf(release)))
        assertEquals(listOf(50L, 10L, 40L), ids(HomeFeatured.hold(shown, decided, rows)))
    }

    @Test
    fun `a page the rows no longer show is taken down, even while the fill is being decided`() {
        val locked = FeaturedPick(ShelfEntry.File(video("Salt Road 2026.mkv", 10, chat = 9)))
        val pages = listOf(locked, FeaturedPick(added[0]))
        assertEquals(listOf(50L), ids(HomeFeatured.present(pages, listOf(recent()))))
        assertEquals(null, HomeFeatured.present(listOf(locked), listOf(recent())))
        // The same title elsewhere does not keep the locked chat's copy up.
        val twin = FeaturedPick(ShelfEntry.File(video("Quiet Harbour 2019.mkv", 50, chat = 9)))
        assertEquals(null, HomeFeatured.present(listOf(twin), listOf(recent())))
    }

    @Test
    fun `last run's release page is found in the lead`() {
        val keys = listOf(FeaturedPick(release).key)
        assertEquals(listOf(10L), ids(HomeFeatured.saved(keys, added, emptyList(), lead = listOf(release))))
    }
}
