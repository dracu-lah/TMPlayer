package com.tmplayer.data

import org.junit.Test

class MergeCostTest {
    @Test
    fun cost() {
        val items = (1..4500).map { n ->
            val name = "Title ${n / 3} story ${2000 + n / 3 % 20 + n % 3 / 2}.1080p.x265.mkv"
            MediaItem(
                chatId = 1, messageId = n.toLong(), fileId = n, title = name, sizeBytes = 900_000_000L + n,
                durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = n, fileName = name,
            )
        }
        repeat(20) { SeriesShelf.arrange(items) }
        val times = (1..15).map { val t = System.nanoTime(); SeriesShelf.arrange(items); (System.nanoTime() - t) / 1_000_000.0 }.sorted()
        java.io.File("/tmp/claude-1000/s/795051247148/scratchpad/cost.txt").appendText("median ${times[7]} ms, cards ${SeriesShelf.arrange(items).size}\n")
    }
}
