package com.tmplayer.ui.components

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesSeason
import org.jetbrains.skia.Image
import java.io.File

internal fun showNamed(title: String, id: Long): Series {
    val item = MediaItem(
        chatId = 1, messageId = id, fileId = 0, title = "$title S01E01", sizeBytes = 900_000_000L,
        durationSec = 1_800, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "$title.S01E01.mp4",
    )
    return Series(title, title, listOf(SeriesSeason(1, listOf(SeriesEpisode(item, 1, 1)))))
}

/** Writes the node tagged [tag] to `build/card-shape/[name].png` and gives its bytes. */
internal fun ComposeContentTestRule.shot(name: String, tag: String = "page"): ByteArray {
    waitForIdle()
    val bitmap = onNodeWithTag(tag).captureToImage().asSkiaBitmap()
    val png = requireNotNull(Image.makeFromBitmap(bitmap).encodeToData()).bytes
    File("build/card-shape").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    return png
}
