package com.tmplayer.ui.online

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.browse.DetailRow
import com.tmplayer.ui.browse.LocalSeriesWatch
import com.tmplayer.ui.browse.MediaDetailScreen
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.components.IsSkeletonBox
import com.tmplayer.ui.components.MarkBox
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO

/**
 * T1.24 (I11): the Home hero title slot and the detail page resolve cleanly when online metadata
 * never answers, returns `Unavailable` forever, or returns `NoMatch` after 2 s, and a late logo at
 * 10 s swaps in over the text mark without changing the hero slot's height.
 */
class TitleSlotTest {

    @get:Rule
    val compose = createComposeRule()

    private val before = OnlineMetadata.current

    @After
    fun restore() {
        OnlineMetadata.current = before
        Motion.reduced = false
    }

    private fun installOnline(transport: HttpTransport): OnlineMetadata {
        val dir = Files.createTempDirectory("tm-title-slot").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        return OnlineMetadata("slot-key", store, MetadataCache(File(dir, "cache")), "test", transport, sleep = {}).also {
            OnlineMetadata.current = it
        }
    }

    /** Suspends forever, never answering any provider request. */
    private class NeverAnswers : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse = awaitCancellation()
    }

    /** Fails every network call so [OnlineMetadata.lookup] returns `MetaResult.Unavailable` forever. */
    private class UnavailableForever : HttpTransport {
        val tried = AtomicBoolean(false)
        override suspend fun send(request: HttpRequest): HttpResponse {
            tried.set(true)
            throw IOException("network blocked")
        }
    }

    /** Holds the search until released at 2 s virtual time, then answers empty (`MetaResult.NoMatch`). */
    private class GatedNoMatch : HttpTransport {
        val release = CompletableDeferred<Unit>()
        val answered = AtomicBoolean(false)
        override suspend fun send(request: HttpRequest): HttpResponse {
            release.await()
            answered.set(true)
            return HttpResponse(200, body = """{"results":[]}""".toByteArray())
        }
    }

    /** Holds the search until released at 10 s virtual time, then returns a match and a real PNG logo. */
    private class GatedLogo : HttpTransport {
        val release = CompletableDeferred<Unit>()
        val logoDelivered = AtomicBoolean(false)
        private val png: ByteArray = ByteArrayOutputStream().also { out ->
            val img = BufferedImage(200, 80, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.color = Color(240, 195, 70, 255)
            g.fillRect(10, 15, 180, 50)
            g.dispose()
            ImageIO.write(img, "png", out)
        }.toByteArray()

        override suspend fun send(request: HttpRequest): HttpResponse {
            release.await()
            val url = request.url
            return when {
                "search/movie" in url -> HttpResponse(
                    200,
                    body = """{"results":[{"id":77,"title":"Night Train","original_title":"Night Train","release_date":"2019-05-01","overview":"Across the plains.","poster_path":"/nt.jpg","backdrop_path":"/nt-wide.jpg"}]}""".toByteArray(),
                )
                "movie/77/images" in url -> HttpResponse(
                    200,
                    body = """{"logos":[{"file_path":"/nt-logo.png","iso_639_1":"en","width":200,"height":80,"aspect_ratio":2.5,"vote_average":5.0,"vote_count":3}]}""".toByteArray(),
                )
                "/nt-logo.png" in url -> {
                    logoDelivered.set(true)
                    HttpResponse(200, body = png)
                }
                else -> HttpResponse(200, body = """{"results":[]}""".toByteArray())
            }
        }
    }

    private fun unmatchedShowPick(): FeaturedPick {
        val ep9 = MediaItem(
            chatId = 5, messageId = 109, fileId = 109, title = "Indias.Got.Latent.S01E09.1080p.mkv",
            sizeBytes = 885L * 1024 * 1024, durationSec = 3_600, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_009, fileName = "Indias.Got.Latent.S01E09.1080p.mkv",
        )
        val ep10 = ep9.copy(messageId = 110, fileId = 110, title = "Indias.Got.Latent.S01E10.1080p.mkv", date = 1_790_000_010, fileName = "Indias.Got.Latent.S01E10.1080p.mkv")
        return FeaturedPick(SeriesShelf.arrange(listOf(ep10, ep9)).single())
    }

    private fun filmPick(): FeaturedPick {
        val item = MediaItem(
            chatId = 5, messageId = 77, fileId = 77, title = "Night.Train.2019.1080p.mkv",
            sizeBytes = 885L * 1024 * 1024, durationSec = 5_400, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_077, fileName = "Night.Train.2019.1080p.mkv",
            width = 1920, height = 1080,
        )
        return FeaturedPick(ShelfEntry.File(item))
    }

    @Composable
    private fun HeroTitleHarness(pick: FeaturedPick) {
        val metaState = rememberFeaturedMetaState(pick)
        val title = remember(pick) { pick.series?.title?.ifBlank { null } ?: pick.loneEpisode?.title ?: SeriesShelf.tileTitle(pick.item) }
        Box(Modifier.width(411.dp)) {
            TitleArt(
                metaState.value,
                maxWidth = 260.dp,
                maxHeight = 84.dp,
                alignment = Alignment.BottomCenter,
                settled = metaState.settled,
                name = title,
                markBox = MarkBox.Hero,
                modifier = Modifier.testTag(HERO_SLOT_TAG),
            )
        }
    }

    private fun isSkeleton() = SemanticsMatcher.expectValue(IsSkeletonBox, true)

    private fun skeletonCount(): Int =
        compose.onAllNodes(isSkeleton(), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun logoSkeletonCount(): Int =
        compose.onAllNodesWithTag(LOGO_SKELETON_TAG, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun heroSlotShowsTitleMarkByThreeSecondsWhenLookupNeverAnswers() {
        installOnline(NeverAnswers())
        val pick = unmatchedShowPick()
        var shown by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                TmMaterialTheme(dark = true) {
                    if (shown) HeroTitleHarness(pick)
                }
            }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(1, logoSkeletonCount())

            compose.mainClock.advanceTimeBy(3_000L)
            compose.onNodeWithText("Indias Got Latent").assertExists()
            assertEquals(0, logoSkeletonCount())
            assertEquals(0, skeletonCount())
        } finally {
            shown = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test
    fun heroSlotShowsTitleMarkWhenLookupReturnsUnavailableForever() {
        val transport = UnavailableForever()
        installOnline(transport)
        val pick = unmatchedShowPick()
        var shown by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                TmMaterialTheme(dark = true) {
                    if (shown) HeroTitleHarness(pick)
                }
            }
            compose.mainClock.advanceTimeByFrame()
            waitReal { transport.tried.get() }
            compose.mainClock.advanceTimeBy(3_000L)
            compose.onNodeWithText("Indias Got Latent").assertExists()
            assertEquals(0, logoSkeletonCount())
            assertEquals(0, skeletonCount())
        } finally {
            shown = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test
    fun heroSlotShowsTitleMarkWhenNoMatchArrivesAtTwoSeconds() {
        val transport = GatedNoMatch()
        installOnline(transport)
        val pick = filmPick()
        var shown by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                TmMaterialTheme(dark = true) {
                    if (shown) HeroTitleHarness(pick)
                }
            }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(2_000L)
            assertEquals(1, logoSkeletonCount())

            transport.release.complete(Unit)
            waitReal { transport.answered.get() }
            // Settles before the 2.5 s ceiling even expires, and stays clean at 3 s.
            Thread.sleep(30)
            compose.mainClock.advanceTimeBy(1_000L)
            compose.onNodeWithText("Night Train").assertExists()
            assertEquals(0, logoSkeletonCount())
            assertEquals(0, skeletonCount())
        } finally {
            shown = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test
    fun lateLogoAtTenSecondsReplacesTitleMarkWithoutChangingSlotHeight() {
        val transport = GatedLogo()
        installOnline(transport)
        val pick = filmPick()
        var shown by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    TmMaterialTheme(dark = false) {
                        Surface(color = Tone.background) {
                            if (shown) HeroTitleHarness(pick)
                        }
                    }
                }
            }
            compose.mainClock.advanceTimeByFrame()
            val heightAtStart = compose.onNodeWithTag(HERO_SLOT_TAG).getUnclippedBoundsInRoot().height

            // At 3 s virtual time: TitleMark is visible, no LogoSkeleton.
            compose.mainClock.advanceTimeBy(3_000L)
            compose.onNodeWithText("Night Train").assertExists()
            assertEquals(0, logoSkeletonCount())
            val heightAt3s = compose.onNodeWithTag(HERO_SLOT_TAG).getUnclippedBoundsInRoot().height
            assertEquals(heightAtStart.value, heightAt3s.value, 0.5f)

            // At 10 s virtual time: lookup + logo arrive and cross-fade in over Motion.Normal.
            compose.mainClock.advanceTimeBy(7_000L)
            transport.release.complete(Unit)
            repeat(80) {
                Thread.sleep(15)
                compose.mainClock.advanceTimeByFrame()
            }
            assertTrue("logo PNG was fetched", transport.logoDelivered.get())
            compose.mainClock.advanceTimeBy((Motion.Normal + 150).toLong())

            assertEquals("TitleMark replaced by logo", 0, compose.onAllNodesWithText("Night Train", useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, logoSkeletonCount())
            assertEquals(0, skeletonCount())
            val heightAt10s = compose.onNodeWithTag(HERO_SLOT_TAG).getUnclippedBoundsInRoot().height
            assertEquals("slot height unchanged when late logo lands", heightAt3s.value, heightAt10s.value, 0.5f)
        } finally {
            shown = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test
    fun detailPageResolvesWithZeroSkeletonsWhenLookupNeverAnswers() {
        assertDetailResolvesAtThreeSeconds(NeverAnswers()) {}
    }

    @Test
    fun detailPageResolvesWithZeroSkeletonsWhenLookupIsUnavailableForever() {
        val transport = UnavailableForever()
        assertDetailResolvesAtThreeSeconds(transport) { waitReal { transport.tried.get() } }
    }

    @Test
    fun detailPageResolvesWithZeroSkeletonsWhenNoMatchArrivesAtTwoSeconds() {
        val transport = GatedNoMatch()
        assertDetailResolvesAtThreeSeconds(transport) {
            transport.release.complete(Unit)
            waitReal { transport.answered.get() }
            Thread.sleep(30)
        }
    }

    private fun assertDetailResolvesAtThreeSeconds(transport: HttpTransport, atTwoSeconds: () -> Unit) {
        installOnline(transport)
        val item = filmPick().item
        val expectedSize = L.messages.formatter.size(item.sizeBytes)
        val rows = listOf(
            DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
            DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
        )
        var shown by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f),
                    LocalSeriesWatch provides SeriesWatch.None,
                ) {
                    TmMaterialTheme(dark = true) {
                        Surface(Modifier.size(412.dp, 900.dp), color = Tone.background) {
                            if (shown) MediaDetailScreen(item, "Film Club", null, false, rows, onClose = {})
                        }
                    }
                }
            }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(2_000L)
            atTwoSeconds()
            compose.mainClock.advanceTimeBy(1_000L)

            compose.onNodeWithContentDescription("Night Train", substring = true).assertExists()
            assertTrue(compose.onAllNodesWithText("Night Train", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            assertTrue(compose.onAllNodesWithText("Film Club", substring = true).fetchSemanticsNodes().isNotEmpty())
            assertTrue(compose.onAllNodesWithText(expectedSize, substring = true).fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("Play").assertExists()
            assertEquals(0, skeletonCount())
        } finally {
            shown = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    private fun waitReal(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!done() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue("timed out waiting for background transport", done())
    }

    @Test
    fun scanLogoAutoCropsTransparentMarginsAndDetectsDarkAndBrightInk() {
        fun bitmapOf(width: Int, height: Int, draw: (java.awt.Graphics2D) -> Unit): androidx.compose.ui.graphics.ImageBitmap {
            val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            draw(g)
            g.dispose()
            val bytes = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
            return org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        }

        // Near-black ink (< 0.15 luminance) inside generous transparent margins, plus alpha=4 export dust at (0, 0).
        val darkLogo = bitmapOf(300, 200) { g ->
            g.color = Color(255, 255, 255, 4)
            g.fillRect(0, 0, 5, 5)
            g.color = Color(12, 14, 18, 255)
            g.fillRect(40, 60, 200, 50)
        }
        val darkScan = scanLogo(darkLogo)
        assertTrue("near-black ink is marked dark", darkScan.dark)
        assertEquals(false, darkScan.bright)
        assertEquals(40, darkScan.left)
        assertEquals(60, darkScan.top)
        assertEquals(200, darkScan.width)
        assertEquals(50, darkScan.height)

        // Near-white ink (> 0.72 luminance).
        val brightLogo = bitmapOf(200, 80) { g ->
            g.color = Color(248, 250, 252, 255)
            g.fillRect(10, 15, 180, 45)
        }
        val brightScan = scanLogo(brightLogo)
        assertTrue("white ink is marked bright", brightScan.bright)
        assertEquals(false, brightScan.dark)
        assertEquals(180, brightScan.width)
        assertEquals(45, brightScan.height)

        // Coloured gold/red logo (between 0.15 and 0.72): neither tinted on light nor inverted on dark.
        val goldLogo = bitmapOf(200, 80) { g ->
            g.color = Color(210, 130, 30, 255)
            g.fillRect(0, 0, 200, 80)
        }
        val goldScan = scanLogo(goldLogo)
        assertEquals(false, goldScan.bright)
        assertEquals(false, goldScan.dark)

        // Fully transparent PNG keeps original bounds safely without dividing by zero.
        val blankLogo = bitmapOf(120, 60) {}
        val blankScan = scanLogo(blankLogo)
        assertEquals(false, blankScan.bright)
        assertEquals(false, blankScan.dark)
        assertEquals(120, blankScan.width)
        assertEquals(60, blankScan.height)

        // TitleLogoImage renders dark-ink cropped logos cleanly on dark grounds.
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Surface(color = Tone.background) {
                    TitleLogoImage(TitleLogo(darkLogo, darkScan), maxWidth = 240.dp, maxHeight = 80.dp)
                }
            }
        }
        compose.waitForIdle()
    }
}

private const val HERO_SLOT_TAG = "heroTitleSlot"
