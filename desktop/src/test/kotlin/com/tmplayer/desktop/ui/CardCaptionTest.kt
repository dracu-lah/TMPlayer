package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A show's card with a one line name: the facts right under it, at the height of a two line card. */
@OptIn(ExperimentalTestApi::class)
class CardCaptionTest {

    private fun show(name: String, id: Long) = SeriesShelf.arrange(
        (1..2).map { n ->
            val file = "$name.S01E0$n.720p.mkv"
            MediaItem(
                chatId = 2, messageId = id + n, fileId = (id + n).toInt(), title = file, sizeBytes = 900_000_000,
                durationSec = 1500, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
                date = (1000 - n), fileName = file,
            )
        },
    ).filterIsInstance<ShelfEntry.Show>().single().series

    @Test
    fun `the facts of a one line name stand right under it`() = runComposeUiTest {
        val short = show("Coast", 10)
        val long = show("The.Very.Long.Road.Along.The.Northern.Harbour.Lights", 20)
        setContent {
            TmMaterialTheme(dark = true) {
                Row {
                    listOf(short, long).forEach { series ->
                        Box(Modifier.width(150.dp)) {
                            SeriesPoster(series = series, watch = SeriesWatch({ null }, { false }), onOpen = {}, poster = true)
                        }
                    }
                }
            }
        }
        val facts = onAllNodesWithText("eps", substring = true, useUnmergedTree = true)
        val lift = (facts[1].getUnclippedBoundsInRoot().top - facts[0].getUnclippedBoundsInRoot().top).value
        assertTrue("the facts of a one line name did not move up: $lift dp", lift > 12f && lift < 30f)
    }
}
