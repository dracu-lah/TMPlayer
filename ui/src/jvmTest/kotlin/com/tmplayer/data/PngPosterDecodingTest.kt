package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** A PNG with an alpha channel is drawn for every caller, smaller or at its own size: read as opaque it was refused. */
class PngPosterDecodingTest {
    @Test
    fun aPngWithAlphaIsDecodedWhetherOrNotAlphaWasAskedFor() {
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(667, 1010, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
        for (alpha in listOf(false, true)) {
            assertEquals(342, decodeScaled(png, 342, alpha)?.width)
            assertEquals(667, decodeScaled(png, 1000, alpha)?.width)
        }
    }
}
