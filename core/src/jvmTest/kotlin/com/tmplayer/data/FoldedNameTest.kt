package com.tmplayer.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** A name is folded once, and the answers are the ones of the two string [Fuzzy.score]. */
class FoldedNameTest {

    private fun video(name: String, caption: String = "") = MediaItem(
        chatId = 1, messageId = 16, fileId = 1, title = name.substringBeforeLast('.'), sizeBytes = 1, durationSec = 60,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name, caption = caption,
    )

    private fun folds(block: () -> Unit): List<String> {
        val folded = ArrayList<String>()
        MediaItem.onFold = { folded += it }
        try {
            block()
        } finally {
            MediaItem.onFold = null
        }
        return folded
    }

    @Test
    fun `the prepared score agrees with the plain one`() {
        val words = listOf("harbour", "Kilimanjaro", "x", "men", "s01", "e02", "1x02", "Spider", "kid", "don't", "\u0915\u093E\u0932\u093E", "\u00DF", "2019")
        val random = Random(3)
        fun phrase(most: Int) = (0..random.nextInt(most)).joinToString(listOf(" ", ".", "-", "")[random.nextInt(4)]) { words[random.nextInt(words.size)] }
        val names = List(2_000) { phrase(5) }
        val queries = List(50) { phrase(3) }
        try {
            for (wide in listOf(true, false)) {
                Fuzzy.wide = wide
                val items = names.map { video(it) }
                for (query in queries) {
                    val prepared = Fuzzy.prepare(query)
                    for (item in items) assertEquals("${item.fileName} by $query", Fuzzy.score(item.searchText, query), Fuzzy.score(item.searchFolded, prepared))
                }
            }
        } finally {
            Fuzzy.wide = Fuzzy.WIDE
        }
    }

    @Test
    fun `a name is folded once for ten searches`() {
        val item = video("Harbour.Lights.2019.mkv")
        val folded = folds {
            repeat(10) {
                GlobalSearch.matchesLocally(item, GlobalSearch.parse("zebra $it", 2030))
                ChatSearch.matches(item, "zebra")
                ChatSearch.rank(listOf(item), "harb")
            }
        }
        assertEquals(folded.toString(), folded.distinct(), folded)
    }

    @Test
    fun `a copy with another caption is folded again, one with the same is not`() {
        val item = video("Harbour.mkv", "one")
        item.searchFolded
        val same = folds { item.copy(durationSec = 9).keptReads(item).searchFolded }
        assertEquals(emptyList<String>(), same)
        val other = item.copy(caption = "lantern").keptReads(item)
        assertEquals(true, ChatSearch.matches(other, "lantern"))
    }

    @Test
    fun `a small heap keeps nothing for a long caption`() {
        MediaItem.keepLongCaptions = false
        try {
            val item = video("Harbour.mkv", "a ".repeat(300))
            assertEquals(2, folds { repeat(2) { item.searchFolded } }.size)
            val short = video("Harbour.mkv", "short")
            assertEquals(1, folds { repeat(2) { short.searchFolded } }.size)
        } finally {
            MediaItem.keepLongCaptions = true
        }
    }
}
