package com.tmplayer.data

import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The debug "No poster only" rule: what counts as a real picture, which tiles stay, and why. */
class NoPosterFilterTest {

    private fun video(fileName: String, thumbnail: Boolean = false, id: Long = 1) = MediaItem(
        chatId = 7,
        messageId = id,
        fileId = id.toInt() + 100,
        title = fileName,
        sizeBytes = 1_500_000_000,
        durationSec = 0,
        mimeType = "video/x-matroska",
        thumbnailFileId = if (thumbnail) 5 else 0,
        miniThumbnail = null,
        date = id.toInt(),
        fileName = fileName,
        caption = "",
    )

    private fun info(poster: String?) = MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Night Lantern", 2022, posterUrl = poster)

    @Test
    fun `a poster or a real thumbnail is a picture, the generated tile is not`() {
        assertTrue(NoPosterFilter.hasPoster("https://image.example/p.jpg", hasThumbnail = false, promoCover = false))
        assertTrue(NoPosterFilter.hasPoster(null, hasThumbnail = true, promoCover = false))
        // The viewer's own picture counts as a poster.
        assertTrue(NoPosterFilter.hasPoster("tmplayer-own:abc", hasThumbnail = false, promoCover = false))
        // A channel's advert is no picture of the video.
        assertFalse(NoPosterFilter.hasPoster(null, hasThumbnail = true, promoCover = true))
        // Nothing at all: the generated name tile.
        assertFalse(NoPosterFilter.hasPoster(null, hasThumbnail = false, promoCover = false))
        assertFalse(NoPosterFilter.hasPoster("", hasThumbnail = false, promoCover = false))
        assertFalse(NoPosterFilter.hasPoster("  ", hasThumbnail = false, promoCover = false))
    }

    @Test
    fun `the screen keeps tiles with no picture and drops the ones that have one`() {
        val posters = video("Night.Lantern.2022.1080p.mkv", id = 1)
        val generated = video("Harbour.Notes.2021.1080p.mkv", id = 2)
        val nameless = video("video.mp4", id = 3)
        val entries = listOf(posters, generated, nameless).map { ShelfEntry.File(it) }
        val kept = NoPosterFilter.screen(entries) { it.id == posters.id }
        assertEquals(listOf(generated.id, nameless.id), kept.map { (it as ShelfEntry.File).item.id })
        // Nothing has a picture: every tile stays, in the same order.
        assertEquals(entries, NoPosterFilter.screen(entries) { false })
        assertTrue(NoPosterFilter.screen(emptyList()) { false }.isEmpty())
    }

    @Test
    fun `the reason says what is missing`() {
        val named = video("Night.Lantern.2022.1080p.mkv")
        val query = MetaQuery.of(named.nameForParsing, named.caption)
        assertEquals(NoPosterFilter.Why.NotSearchedYet, NoPosterFilter.why(named.parsedName, query, null, backed = false))
        assertEquals(NoPosterFilter.Why.NoMatch, NoPosterFilter.why(named.parsedName, query, MetaResult.NoMatch, backed = false))
        assertEquals(NoPosterFilter.Why.NotBackedUp, NoPosterFilter.why(named.parsedName, query, MetaResult.Found(info("p")), backed = false))
        assertEquals(NoPosterFilter.Why.ProviderHasNone, NoPosterFilter.why(named.parsedName, query, MetaResult.Found(info(null)), backed = true))
    }

    @Test
    fun `a name with no title is called so, whatever was asked`() {
        for (name in listOf("video.mp4", "1080p.mkv", "IMG_3936.MOV", "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08.mp4", "")) {
            val item = video(name)
            val query = item.metaQuery
            assertEquals(name, NoPosterFilter.Why.NoTitle, NoPosterFilter.why(item.parsedName, query, null, backed = false))
            assertEquals(name, NoPosterFilter.Why.NoTitle, NoPosterFilter.why(item.parsedName, null, MetaResult.NoMatch, backed = false))
        }
    }
}
