package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Thumbnails
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A tile reused for something with no picture of its own (another chat in the same slot, the header
 * after an account switch) drops the preview it decoded for the one before.
 */
class MediaArtReuseTest {

    @get:Rule
    val compose = createComposeRule()

    private fun png(): ByteArray {
        val image = java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) for (x in 0 until image.width) image.setRGB(x, y, 0xCC2222)
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `a slot reused with no picture shows its stand-in, not the last preview`() {
        Thumbnails.trim(everything = true)
        var mini by mutableStateOf<ByteArray?>(png())
        var standIn = false
        compose.setContent {
            MaterialTheme {
                MediaArt(mini, 0, Modifier.size(40.dp)) {
                    standIn = true
                    Box(Modifier.size(40.dp).testTag("stand-in"))
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("stand-in").assertDoesNotExist()

        mini = null
        compose.waitUntil(5_000) { standIn }
        assertTrue(standIn)
        compose.onNodeWithTag("stand-in").assertExists()
    }
}
