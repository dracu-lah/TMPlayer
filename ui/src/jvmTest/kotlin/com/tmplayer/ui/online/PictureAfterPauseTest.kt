package com.tmplayer.ui.online

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.browse.EpisodeStill
import com.tmplayer.ui.components.rememberWideCardBackdrop
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/** A picture refused with a 429 is asked for again once the pause ends: an episode's still, a wide card's backdrop. */
class PictureAfterPauseTest {

    @get:Rule
    val compose = createComposeRule()

    private val before = OnlineMetadata.current

    @After
    fun restore() {
        OnlineMetadata.current = before
    }

    /** Refuses every call while [busy], then answers with a red picture. */
    private class Pictures : HttpTransport {
        @Volatile
        var busy = true

        @Volatile
        var calls = 0

        private val red = ByteArrayOutputStream().also { out ->
            val image = BufferedImage(32, 18, BufferedImage.TYPE_INT_RGB)
            image.createGraphics().apply {
                color = java.awt.Color.RED
                fillRect(0, 0, 32, 18)
                dispose()
            }
            ImageIO.write(image, "png", out)
        }.toByteArray()

        override suspend fun send(request: HttpRequest): HttpResponse {
            synchronized(this) { calls++ }
            if (busy) return HttpResponse(429, mapOf("retry-after" to "5"), "{}".toByteArray())
            return HttpResponse(200, mapOf("content-type" to "image/png"), red)
        }
    }

    private fun online(pictures: Pictures) {
        val dir = Files.createTempDirectory("tm-picture-pause").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata(
            "pause-key", store, MetadataCache(File(dir, "cache")), "test", pictures,
            elapsed = { compose.mainClock.currentTime }, sleep = { },
        )
    }

    @Test
    fun anEpisodeStillArrivesAfterThePause() {
        val pictures = Pictures()
        online(pictures)
        compose.setContent {
            EpisodeStill("https://image.tmdb.org/t/p/w300/paused-still.png", Modifier.size(160.dp, 90.dp).testTag("still"))
        }
        compose.waitUntil(10_000) { pictures.calls > 0 }
        pictures.busy = false
        compose.waitUntil(30_000) {
            val pixels = compose.onNodeWithTag("still").captureToImage().toPixelMap()
            pixels[pixels.width / 2, pixels.height / 2] == Color.Red
        }
    }

    @Test
    fun aWideCardBackdropArrivesAfterThePause() {
        val pictures = Pictures()
        online(pictures)
        var shown: ImageBitmap? = null
        compose.setContent {
            val picture = rememberWideCardBackdrop("https://image.tmdb.org/t/p/w780/paused-backdrop.png", null)
            SideEffect { shown = picture }
        }
        compose.waitUntil(10_000) { pictures.calls > 0 }
        pictures.busy = false
        compose.waitUntil(30_000) { shown != null }
    }
}
