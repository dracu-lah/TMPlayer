package com.tmplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.ui.browse.SearchResultCard
import com.tmplayer.ui.components.SensitiveCover
import com.tmplayer.ui.components.WideTitleCard
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** Renders of the cards that stand on a blurred picture, for a look before and after. Written to `build/still-blur-shots/`. */
class StillBlurShots {

    @get:Rule
    val compose = createComposeRule()

    private val out = File("build/still-blur-shots").apply { mkdirs() }

    /** Blocks of colour with hard edges: a blur of the wrong strength shows at once. */
    private fun clip(width: Int, height: Int): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        val canvas = Canvas(bitmap)
        val colours = listOf(Color(0xFFD03030), Color(0xFF30A050), Color(0xFF3050D0), Color(0xFFE0C030))
        val cell = width / 4f
        var row = 0
        var y = 0f
        while (y < height) {
            for (column in 0 until 4) {
                canvas.drawRect(column * cell, y, (column + 1) * cell, y + cell, Paint().apply { color = colours[(column + row) % 4] })
            }
            y += cell
            row++
        }
        return bitmap
    }

    private fun mini(): ByteArray {
        val image = BufferedImage(40, 22, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 22) image.setRGB(x, y, if ((x / 4) % 2 == 0) 0xC03030 else 0x3030C0)
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.75f)) {
                TmMaterialTheme(dark = true) { Box(Modifier.testTag("stage").background(Color.Black)) { content() } }
            }
        }
        repeat(4) {
            compose.waitForIdle()
            Thread.sleep(300)
        }
        compose.waitForIdle()
        ImageIO.write(compose.onNodeWithTag("stage").captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    @Test
    fun wideCard() {
        val frame = clip(180, 320)
        shot("wide") { WideTitleCard(title = "Vertical clip", onClick = {}, width = 210.dp, frameBitmap = frame) }
    }

    @Test
    fun sensitiveCard() {
        val bytes = mini()
        shot("sensitive") { SensitiveCover(bytes, Modifier.size(210.dp, 118.dp)) }
    }

    @Test
    fun searchCard() {
        val item = MediaItem(
            chatId = 1L, messageId = 7L, fileId = 1, title = "Holiday clip", sizeBytes = 1, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = mini(), date = 0,
        )
        shot("search") { SearchResultCard(ResultGroup("k", listOf(item)), emptyMap(), { null }, Modifier.width(360.dp)) }
    }
}
