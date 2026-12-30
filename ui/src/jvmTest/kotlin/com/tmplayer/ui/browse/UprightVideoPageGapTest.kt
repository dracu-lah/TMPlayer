package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/** The upright phone's video page: the facts stand close under the title's logo, on the picture. */
@OptIn(ExperimentalTestApi::class)
class UprightVideoPageGapTest {

    private val before = OnlineMetadata.current

    @Before
    fun setUp() {
        Motion.reduced = true
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = before
    }

    private fun picture(width: Int, height: Int, color: Color, format: String, type: Int): ByteArray {
        val image = BufferedImage(width, height, type)
        val g = image.createGraphics()
        g.color = color
        g.fillRect(0, 0, width, height)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }

    private val logo = picture(200, 80, Color(210, 30, 30), "png", BufferedImage.TYPE_INT_ARGB)

    private inner class Answers : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = request.url
            return when {
                "search/movie" in url -> HttpResponse(
                    200,
                    body = """{"results":[{"id":77,"title":"Night Train","original_title":"Night Train","release_date":"2019-05-01","overview":"Across the plains."}]}""".toByteArray(),
                )
                "movie/77/images" in url -> HttpResponse(
                    200,
                    body = """{"logos":[{"file_path":"/gap-logo.png","iso_639_1":"en","width":200,"height":80,"aspect_ratio":2.5,"vote_average":5.0,"vote_count":3}]}""".toByteArray(),
                )
                "/gap-logo.png" in url -> HttpResponse(200, body = logo)
                else -> HttpResponse(200, body = """{"results":[]}""".toByteArray())
            }
        }
    }

    private val item = MediaItem(
        chatId = 5, messageId = 77, fileId = 0, title = "Night.Train.2019.1080p.mkv",
        sizeBytes = 885L * 1024 * 1024, durationSec = 5_400, mimeType = "video/x-matroska",
        thumbnailFileId = 0, miniThumbnail = picture(64, 36, Color(90, 170, 230), "jpg", BufferedImage.TYPE_INT_RGB),
        date = 1_790_000_077, fileName = "Night.Train.2019.1080p.mkv", width = 1920, height = 1080,
    )

    private fun isLogo(c: androidx.compose.ui.graphics.Color) = c.red > 0.75f && c.green < 0.2f && c.blue < 0.2f

    private fun logoFoot(map: PixelMap): Int? = (map.height - 1 downTo 0).firstOrNull { y -> isLogo(map[map.width / 2, y]) }

    private fun page(dark: Boolean, rtl: Boolean, scale: Float, name: String) = runDesktopComposeUiTest(393, 873) {
        val dir = Files.createTempDirectory("tm-video-gap").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("gap-key", store, MetadataCache(File(dir, "cache")), "test", Answers(), sleep = {})
        val rows = listOf(
            DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
            DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
        )
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale), LocalFloatingChromeOverride provides true) {
                TmMaterialTheme(dark = dark) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        MediaDetailScreen(item, "Film Club", null, false, rows, onClose = {}, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 15_000) { logoFoot(onRoot().captureToImage().toPixelMap()) != null }
        waitForIdle()
        val shot = onRoot().captureToImage()
        File("build/device-test/review").apply { mkdirs() }.resolve("video-page-$name.png")
            .writeBytes(Image.makeFromBitmap(shot.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val map = shot.toPixelMap()
        val foot = logoFoot(map)!!
        // The quality chip is 3 dp taller than its words on each side.
        val chip = onNodeWithText("1080p").getBoundsInRoot()
        val gap = chip.top.value - 3 - (foot + 1)
        assertTrue("logo to chips is $gap dp", gap in 18f..22f)
        // The picture is still behind the chips' row: the page's ground is not there yet.
        val ground = map[2, map.height - 2]
        val atChips = map[2, chip.top.value.toInt()]
        assertTrue("plain ground at the chips: $atChips", atChips != ground)
    }

    @Test
    fun darkPage() = page(dark = true, rtl = false, scale = 1f, name = "dark")

    @Test
    fun lightPageRightToLeftAtLargeText() = page(dark = false, rtl = true, scale = 2f, name = "light-rtl-2x")
}
