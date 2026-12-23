package com.tmplayer.promo

import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeLibraryTest {

    private val pictures = PromoCatalog.Pictures { it.encodeToByteArray() }

    @Test
    fun `each size holds what it says, every video once`() {
        for (size in LargeLibrary.Size.entries) {
            val library = LargeLibrary.build(size, pictures)
            assertEquals(size.chats, library.chats.size)
            assertEquals(size.chats, library.chats.map { it.id }.toSet().size)
            assertEquals(size.videos, library.all.size)
            assertEquals(size.videos, library.all.map { it.id }.toSet().size)
            assertTrue(library.byChat.values.all { it.isNotEmpty() })
            assertEquals(LargeLibrary.DOWNLOADS, library.downloads.map { it.id }.toSet().size)
            assertEquals(LargeLibrary.CONTINUE, library.continueWatching.map { it.messageId }.toSet().size)
            assertEquals(LargeLibrary.LATER, library.watchLater.size)
        }
    }

    @Test
    fun `the first chat shows one long show, long, right to left and pictureless names`() {
        val library = LargeLibrary.build(LargeLibrary.Size.M, pictures)
        val shows = SeriesShelf.arrange(library.opened).filterIsInstance<ShelfEntry.Show>()
        assertEquals(LargeLibrary.EPISODES, shows.maxOf { it.series.episodeCount })
        assertTrue(library.all.any { it.fileName.length > 120 })
        assertTrue(library.all.any { video -> video.fileName.any { it in '\u0590'..'\u06FF' } })
        assertTrue(library.all.any { it.miniThumbnail == null })
        assertTrue(library.all.any { it.height > it.width })
    }

    @Test
    fun `the same seed gives the same library`() {
        fun names(seed: Int) = LargeLibrary.build(LargeLibrary.Size.M, pictures, seed).all.map { "${it.fileName} ${it.sizeBytes}" }
        assertEquals(names(1), names(1))
        assertTrue(names(1) != names(2))
    }

    @Test
    fun `S and nonsense are the demo library`() {
        for (name in listOf(null, "", "S", "XL", "\u0000")) assertNull(LargeLibrary.Size.of(name))
        assertEquals(LargeLibrary.Size.L, LargeLibrary.Size.of("l"))
    }
}
