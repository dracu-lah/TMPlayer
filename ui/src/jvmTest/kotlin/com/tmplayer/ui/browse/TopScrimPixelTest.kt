package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Pixel checks for the top status-bar scrims over light art (T3.27): no row in the top 48 dp has a
 * hard alpha step on the hero top fade, Home's status ground, or the phone detail page at rest.
 */
class TopScrimPixelTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private fun luminance(color: Color): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    private fun assertNoHardAlphaStepInTopRows(
        map: PixelMap,
        rows: Int,
        x: Int = map.width / 2,
        maxStep: Float = 0.05f,
    ) {
        val limit = minOf(rows, map.height - 1)
        assertTrue("expected at least 24 rows, got $limit", limit >= 24)
        for (y in 0 until limit) {
            val step = abs(luminance(map[x, y + 1]) - luminance(map[x, y]))
            assertTrue(
                "hard alpha step of $step between rows $y and ${y + 1} (limit $maxStep)",
                step <= maxStep,
            )
        }
    }

    private fun lightThumbnailBytes(): ByteArray {
        val image = BufferedImage(64, 36, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = java.awt.Color(250, 248, 244)
        g.fillRect(0, 0, 64, 36)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    @Test
    fun heroTopOverLightArtStaysUnderCapAndHasNoHardStepInTop48Dp() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(
                    Modifier
                        .size(360.dp, 140.dp)
                        .background(Color.White)
                        .testTag("hero-top-stage"),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(24.dp + 72.dp)
                            .drawWithCache {
                                val brush = Scrims.heroTop(size.height)
                                onDrawBehind { drawRect(brush) }
                            },
                    )
                }
            }
        }
        compose.waitForIdle()

        val map = compose.onNodeWithTag("hero-top-stage").captureToImage().toPixelMap()
        val x = map.width / 2
        val topWhiteShare = map[x, 0].red
        val topDarkAlpha = 1f - topWhiteShare
        assertTrue(
            "heroTop alpha at row 0 ($topDarkAlpha) must be capped <= ${Scrims.HERO_TOP_CAP}",
            topDarkAlpha <= Scrims.HERO_TOP_CAP + 0.02f,
        )
            assertNoHardAlphaStepInTopRows(map, rows = 48)
            assertNoHardAlphaStepInTopRows(map, rows = 96, maxStep = 0.065f)
    }

    @Test
    fun statusGroundOverLightArtMeltsOutWithNoHardStepAcrossTop48Dp() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                val background = Tone.background
                Box(
                    Modifier
                        .size(360.dp, 140.dp)
                        .background(Color.White)
                        .testTag("status-ground-stage"),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(24.dp + 48.dp)
                            .drawWithCache {
                                val brush = Scrims.statusTop(background, size.height)
                                onDrawBehind { drawRect(brush) }
                            },
                    )
                }
            }
        }
        compose.waitForIdle()

        val map = compose.onNodeWithTag("status-ground-stage").captureToImage().toPixelMap()
        assertNoHardAlphaStepInTopRows(map, rows = 48)
        assertNoHardAlphaStepInTopRows(map, rows = 72)
    }

    @Test
    fun phoneDetailAtRestDropsOpaqueStatusBandAndHasNoHardStepInTop48DpOverLightArt() {
        Motion.reduced = true
        val item = MediaItem(
            chatId = 1L,
            messageId = 42L,
            fileId = 0,
            title = "Bright Sky Morning",
            sizeBytes = 420L * 1024 * 1024,
            durationSec = 1_800,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = lightThumbnailBytes(),
            date = 1_700_000_000,
            fileName = "Bright.Sky.Morning.2024.1080p.mp4",
            width = 1920,
            height = 1080,
        )
        val rows = listOf(
            DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
            DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
        )

        compose.mainClock.autoAdvance = false
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    Box(Modifier.size(390.dp, 844.dp).testTag("detail-top-stage")) {
                        MediaDetailScreen(
                            item = item,
                            chatTitle = "Archive",
                            watched = null,
                            finished = false,
                            rows = rows,
                            onClose = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(400)

        val map = compose.onNodeWithTag("detail-top-stage").captureToImage().toPixelMap()
        val x = map.width / 2
        val topLuminance = luminance(map[x, 2])
        assertTrue(
            "expected clean unshaded art at top with no top shadow band (got luminance $topLuminance)",
            topLuminance >= 0.85f,
        )
        assertNoHardAlphaStepInTopRows(map, rows = 48, x = x)
    }

    @Test
    fun theStatusShadeMeltsOutFortyDpUnderTheBar() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(360.dp, 140.dp).background(Color.White).testTag("shade-stage")) {
                    com.tmplayer.ui.components.StatusBarShade(24.dp)
                }
            }
        }
        compose.waitForIdle()

        val map = compose.onNodeWithTag("shade-stage").captureToImage().toPixelMap()
        val density = compose.density.density
        // Still tinting 20 dp under the bar, gone by 40 dp, and no step on the way.
        assertTrue(map[map.width / 2, (44 * density).toInt()].red < 0.99f)
        assertTrue(map[map.width / 2, (66 * density).toInt()].red >= 0.99f)
        assertNoHardAlphaStepInTopRows(map, rows = (64 * density).toInt())
    }
}
