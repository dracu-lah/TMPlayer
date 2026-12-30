package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsoredMessageRepositoryTest {

    private fun sponsored(id: Long) = SponsoredItem(
        messageId = id,
        label = "Sponsored",
        title = "Example",
        text = "Complete sponsored text",
        buttonText = "Open",
        sponsorInfo = "Sponsor information",
        additionalInfo = "Additional information",
        sponsorUrl = "https://example.com",
        canBeReported = true,
        miniThumbnail = null,
        thumbnailFileId = 0,
    )

    @Test
    fun `ordinary media stays unchanged when Telegram returns no sponsored messages`() {
        val result = placeSponsored(listOf("a", "b"), null)

        assertEquals(
            listOf(MediaFeedEntry.Media("a"), MediaFeedEntry.Media("b")),
            result,
        )
    }

    @Test
    fun `sponsored messages follow Telegram spacing without replacing media`() {
        val result = placeSponsored(
            media = listOf("a", "b", "c", "d", "e"),
            sponsored = SponsoredBatch(
                messages = listOf(sponsored(10), sponsored(11)),
                messagesBetween = 2,
            ),
        )

        assertEquals(
            listOf(
                MediaFeedEntry.Media("a"),
                MediaFeedEntry.Media("b"),
                MediaFeedEntry.Sponsored(sponsored(10)),
                MediaFeedEntry.Media("c"),
                MediaFeedEntry.Media("d"),
                MediaFeedEntry.Sponsored(sponsored(11)),
                MediaFeedEntry.Media("e"),
            ),
            result,
        )
    }

    @Test
    fun `zero spacing places one sponsored message after the media`() {
        val result = placeSponsored(
            media = listOf("a"),
            sponsored = SponsoredBatch(listOf(sponsored(10), sponsored(11)), 0),
        )

        assertEquals(
            listOf(MediaFeedEntry.Media("a"), MediaFeedEntry.Sponsored(sponsored(10))),
            result,
        )
    }

    private fun shape(feed: List<MediaFeedEntry<String>>) =
        feed.joinToString("") { if (it is MediaFeedEntry.Media) it.item else "*" }

    @Test
    fun `in a grid a sponsored card waits for its row to fill`() {
        val batch = SponsoredBatch(listOf(sponsored(10), sponsored(11)), 3)
        val media = "abcdefghij".map { it.toString() }

        assertEquals("abcde*fghij*", shape(placeSponsored(media, batch, columns = 5)))
        assertEquals("abcd*efgh*ij", shape(placeSponsored(media, batch, columns = 2)))
        // Fewer videos than the spacing: no card, as in a list.
        assertEquals("ab", shape(placeSponsored(media.take(2), batch, columns = 5)))
        // The list ending inside a row is the end of that row.
        assertEquals("abcd*", shape(placeSponsored(media.take(4), batch, columns = 5)))
    }

    @Test
    fun `posters and wide cards end a row where the next one does not fit`() {
        // Six columns: a lower case video is a poster of two, an upper case one a wide card of three.
        val batch = SponsoredBatch(listOf(sponsored(10)), 2)
        val feed = placeSponsored(listOf("a", "b", "C", "D"), batch, columns = 6) { if (it == it.lowercase()) 2 else 3 }

        assertEquals("ab*CD", shape(feed))
    }

    @Test
    fun `view is recorded only when the complete text block is in the viewport`() {
        assertTrue(isSponsoredTextFullyVisible(20f, 180f, 200f))
        assertFalse(isSponsoredTextFullyVisible(-1f, 180f, 200f))
        assertFalse(isSponsoredTextFullyVisible(20f, 201f, 200f))
        assertFalse(isSponsoredTextFullyVisible(20f, 180f, 0f))
    }

    @Test
    fun `a block clipped away or scrolled out is not shown, whatever its clipped bounds say`() {
        // Whole and unclipped: shown.
        assertTrue(isSponsoredBlockShown(20f, 180f, 20f, 180f, 200f))
        // Composed below the window: Compose's clipped bounds are empty (0 to 0), which must not count.
        assertFalse(isSponsoredBlockShown(1_000f, 1_080f, 0f, 0f, 200f))
        // Half under the top edge of a scrolling parent: the clipped part is shorter than the block.
        assertFalse(isSponsoredBlockShown(-40f, 40f, 0f, 40f, 200f))
        // Clipped by a scrolling parent at the bottom while the window still has room.
        assertFalse(isSponsoredBlockShown(150f, 230f, 150f, 200f, 300f))
        // An empty block and no viewport never count.
        assertFalse(isSponsoredBlockShown(10f, 10f, 10f, 10f, 200f))
        assertFalse(isSponsoredBlockShown(20f, 180f, 20f, 180f, 0f))
    }
}
