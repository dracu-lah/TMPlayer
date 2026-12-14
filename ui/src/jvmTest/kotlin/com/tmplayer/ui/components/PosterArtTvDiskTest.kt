package com.tmplayer.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.Thumbnails
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * TV PosterArt disk-cache fast path: while online metadata is still pending (`posterPending = true`),
 * a thumbnail already kept in [HomeThumbs] renders immediately without waiting for online resolution
 * or calling TDLib. When a `posterUrl` is already known on TV, the disk thumbnail is not decoded
 * underneath it.
 */
class PosterArtTvDiskTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var dir: File
    private val onlineBefore = OnlineMetadata.current
    private val tvBefore = Motion.television

    private class NeverAnswers : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse = awaitCancellation()
    }

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tm-poster-tv-disk").toFile()
        HomeThumbs.dir = dir
        HomeThumbs.resetForTest()
        Thumbnails.trim(everything = true)
        Motion.television = true
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("tv-key", store, MetadataCache(File(dir, "cache")), "test", NeverAnswers(), sleep = {})
    }

    @After
    fun tearDown() {
        OnlineMetadata.current = onlineBefore
        Motion.television = tvBefore
        Thumbnails.trim(everything = true)
        HomeThumbs.dir = null
        HomeThumbs.resetForTest()
        dir.deleteRecursively()
    }

    private fun solidPortraitPng(name: String, rgb: Int): File {
        val image = java.awt.image.BufferedImage(40, 60, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) image.setRGB(x, y, rgb)
        }
        return File(dir, name).also { javax.imageio.ImageIO.write(image, "png", it) }
    }

    @Test
    fun `on TV a cached HomeThumbs picture draws while posterPending is true`() {
        val key = "AQADtvDiskHit01"
        HomeThumbs.keep(key, solidPortraitPng("green.png", 0x00FF00))
        assertNull("not in RAM before composition", Thumbnails.peekFull(0, key))

        compose.setContent {
            MaterialTheme {
                PosterArt(
                    miniThumbnail = null,
                    thumbnailFileId = 0,
                    cover = CoverArt.of(1L, "Sample Video.mkv"),
                    posterUrl = null,
                    posterPending = true,
                    thumbnailKey = key,
                    modifier = Modifier.size(60.dp, 90.dp).testTag("poster"),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { Thumbnails.peekFull(0, key) != null }
        compose.waitForIdle()

        assertNotNull("disk thumbnail was decoded into memory", Thumbnails.peekFull(0, key))
        val pixels = compose.onNodeWithTag("poster").captureToImage().toPixelMap()
        val center = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue("expected green disk thumbnail pixel, got $center", center.green > 0.8f && center.red < 0.2f && center.blue < 0.2f)
    }

    @Test
    fun `on TV a known posterUrl skips decoding the disk thumbnail underneath`() {
        val key = "AQADtvPosterKnown02"
        HomeThumbs.keep(key, solidPortraitPng("blue.png", 0x0000FF))

        compose.setContent {
            MaterialTheme {
                PosterArt(
                    miniThumbnail = null,
                    thumbnailFileId = 0,
                    cover = CoverArt.of(1L, "Sample Video.mkv"),
                    posterUrl = "https://image.tmdb.org/t/p/w342/sample.jpg",
                    posterPending = false,
                    thumbnailKey = key,
                    modifier = Modifier.size(60.dp, 90.dp).testTag("poster"),
                )
            }
        }
        compose.waitForIdle()

        assertNull("disk thumbnail must not be decoded when posterUrl is already known on TV", Thumbnails.peekFull(0, key))
    }
}
