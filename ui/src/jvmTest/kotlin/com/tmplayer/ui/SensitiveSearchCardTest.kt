package com.tmplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.Thumbnails
import com.tmplayer.ui.browse.TopResultCard
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Search's wide cards ([com.tmplayer.ui.components.WideTitleCard]) and an 18+ video (LG7). The
 * video's thumbnail is a synthetic black and white stripe field, put where a fetched one is kept:
 * drawn as it is, a row through it swings from dark to light; covered, it is nearly flat. Renders go
 * to `build/sensitive-shots/`.
 */
class SensitiveSearchCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val out = File("build/sensitive-shots").apply { mkdirs() }

    @Before
    fun setUp() {
        SensitiveGate.reset()
        val sharp = BufferedImage(320, 180, BufferedImage.TYPE_INT_ARGB)
        for (x in 0 until 320) for (y in 0 until 180) sharp.setRGB(x, y, if ((x / 8) % 2 == 0) -1 else -16777216)
        Thumbnails.keepBlurred(Thumbnails.fileKey(FILE), sharp.toComposeImageBitmap())
    }

    @After
    fun tearDown() = SensitiveGate.reset()

    private fun mini(): ByteArray {
        val image = BufferedImage(40, 22, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 22) image.setRGB(x, y, if (x % 2 == 0) 0xFFFFFF else 0x000000)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun item(sensitive: Boolean) = MediaItem(
        chatId = 1L, messageId = if (sensitive) 7L else 8L, fileId = 1, title = "clip", sizeBytes = 1, durationSec = 1,
        mimeType = "video/mp4", thumbnailFileId = FILE, miniThumbnail = mini(), date = 0, sensitive = sensitive,
    )

    /** How far the luminance swings along a row clear of the chips, the label and the title. */
    private fun swing(map: PixelMap): Float {
        val y = (map.height * 0.25f).toInt()
        var low = 1f
        var high = 0f
        for (x in map.width / 4 until map.width * 3 / 4) {
            val c = map[x, y]
            val l = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
            low = minOf(low, l)
            high = maxOf(high, l)
        }
        return high - low
    }

    private var opened = 0

    private fun show(item: MediaItem) {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box {
                    TopResultCard(
                        group = ResultGroup("video:${item.id}", listOf(item)),
                        chats = emptyMap(),
                        progress = { null },
                        onClick = { opened++ },
                        onPlay = {},
                        modifier = Modifier.width(320.dp),
                        artModifier = Modifier.testTag("art"),
                    )
                }
            }
        }
    }

    private fun settle() {
        compose.waitForIdle()
        // The minithumbnail is decoded off the composition thread.
        Thread.sleep(600)
        compose.waitForIdle()
    }

    private fun measure(name: String): Float {
        settle()
        val image = compose.onNodeWithTag("art").captureToImage()
        ImageIO.write(image.toAwtImage(), "png", File(out, "search-$name.png"))
        return swing(image.toPixelMap())
    }

    @Test
    fun anEighteenPlusVideoIsBlurredAndItsFirstPressOnlyReveals() {
        show(item(sensitive = true))
        val before = measure("hidden")
        assertTrue("hidden picture must be nearly flat, swings $before", before < 0.15f)

        compose.onNodeWithTag("art").performClick()
        assertEquals("the first press reveals, it does not open", 0, opened)
        val after = measure("revealed")
        assertTrue("revealed picture must be sharp, swings $after", after > 0.4f)

        compose.onNodeWithTag("art").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aPlainVideoIsSharpAndOpensAtOnce() {
        show(item(sensitive = false))
        val swing = measure("plain")
        assertTrue("plain picture must be sharp, swings $swing", swing > 0.4f)
        compose.onNodeWithTag("art").performClick()
        assertEquals(1, opened)
    }

    private companion object {
        const val FILE = 9
    }
}
