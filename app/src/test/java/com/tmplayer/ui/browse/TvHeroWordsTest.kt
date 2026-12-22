package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The words on the television's hero (2026-12-08: the Signal page's description was drawn as half
 * a line ending in an ellipsis, its glyphs cut at the foot, and the words stood 10 dp in from the
 * buttons and the rows). [TvHeroWords] is composed at the hero's real geometry (the top bar plus
 * [tvFeaturedHeight] of a 1080p and a 720p window, the real Play and Details pills, the pager and a
 * row under it) and each line of the description is checked to be drawn whole: never cut by its box,
 * ending in an ellipsis only on its last line, and absent, with no gap, when it has no room or no
 * text. Drawn to `build/device-test/review/tv-hero-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroWordsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val long = "Detectives from the present and a detective from the past communicate via an old walkie-talkie " +
        "and work together to solve cold cases, but every change they make to the past rewrites the present they came from."
    private val short = "A walkie-talkie links two detectives across fifteen years."

    private fun film(): FeaturedPick = HomeFeatured.pick(
        SeriesShelf.arrange(
            listOf(
                MediaItem(
                    chatId = 7, messageId = 1, fileId = 1, title = "Signal.2016.1080p.mkv", sizeBytes = 900_000_000, durationSec = 2_400,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000, fileName = "Signal.2016.1080p.mkv",
                ),
            ),
        ),
    ).first()

    private fun info(overview: String) = MetaInfo(
        provider = MetaProvider.Tmdb, id = "1", kind = MetaKind.Film, title = "Signal", year = 2016, overview = overview,
    )

    private val extras = MetaExtras(genres = listOf("Crime", "Mystery"), runtimeMin = 60, scores = listOf(MetaScore(ScoreSource.Tmdb, 8.1)), scoresAsked = true)

    /** A 1080p window is 960 x 540 dp, a 720p one 853 x 480. */
    private enum class Window(val width: Int, val height: Int) { P1080(960, 540), P720(853, 480) }

    private fun show(window: Window, overview: String, fontScale: Float = 1f, rtl: Boolean = false) {
        FormFactor.override(true)
        Motion.reduced = true
        val pick = film()
        rule.setContent {
            TMPlayerTheme {
                val d = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(d.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    val height = tvFeaturedHeight(window.height.dp)
                    val barPx = with(LocalDensity.current) { TV_BAR_HEIGHT.toPx() }
                    Column(Modifier.size(window.width.dp, window.height.dp).background(Tone.background)) {
                        Box(Modifier.fillMaxWidth().height(TV_BAR_HEIGHT + height)) {
                            TvHeroWords(
                                pick, info(overview), "Signal", leftSec = null, start = 48.dp,
                                headerFade = { barPx }, roomy = tvHeroRoomy(height),
                                modifier = Modifier.align(Alignment.BottomStart), extras = extras,
                            )
                            Row(
                                Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HeroPill(label = "Play S02E01", onClick = {}, calm = true)
                                TvDetailsPill(label = "Details", onClick = {})
                            }
                            TvCarouselPager(count = 5, current = 0, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 16.dp).height(HERO_LARGE_HEIGHT))
                        }
                        // The first row under it: its heading and first card start where the hero's words do.
                        Text("Recently added", style = MaterialTheme.typography.titleLarge, color = Tone.text, modifier = Modifier.padding(start = 48.dp, top = 24.dp))
                        Box(Modifier.padding(start = 48.dp, top = 12.dp).size(126.dp, 189.dp).clip(RoundedCornerShape(12.dp)).background(Tone.surfaceHigh))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun layoutOf(node: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.first()
    }

    /** Every line of [text] drawn whole: its box holds the whole layout and nothing overflows it. */
    private fun assertWhole(text: String, lines: IntRange) {
        val node = rule.onNodeWithText(text, substring = true)
        val layout = layoutOf(node)
        val box = node.fetchSemanticsNode().size
        assertTrue("\"$text\" is drawn in ${layout.lineCount} lines, wanted $lines", layout.lineCount in lines)
        assertTrue("the box is ${box.height} px for a layout ${layout.size.height} px tall: the glyphs are cut", box.height >= layout.size.height)
        for (line in 0 until layout.lineCount) {
            assertTrue("\"$text\" line $line bottom ${layout.getLineBottom(line)} box ${box.height} layout ${layout.size.height} lines ${layout.lineCount}", layout.getLineBottom(line) <= box.height.toFloat() + 0.5f)
            // An ellipsis only where the text ends.
            if (line < layout.lineCount - 1) assertFalse("an ellipsis in the middle, line $line", layout.isLineEllipsized(line))
        }
    }

    @Test
    fun `at 1080p the description shows two whole lines and ends in an ellipsis on the second`() {
        show(Window.P1080, long)
        val node = rule.onNodeWithText("Detectives", substring = true)
        val layout = layoutOf(node)
        assertWhole("Detectives", 2..2)
        assertTrue("the second line ends in the ellipsis", layout.isLineEllipsized(1))
        rule.onNodeWithText("Detectives", substring = true).let { save("tv-hero-1080p.png") }
    }

    @Test
    fun `at 720p the description shows two whole lines`() {
        show(Window.P720, long)
        assertWhole("Detectives", 2..2)
        save("tv-hero-720p.png")
    }

    @Test
    fun `a short description is one whole line with no ellipsis`() {
        show(Window.P1080, short)
        assertWhole("A walkie-talkie", 1..1)
        assertFalse(layoutOf(rule.onNodeWithText("A walkie-talkie", substring = true)).isLineEllipsized(0))
        save("tv-hero-short.png")
    }

    @Test
    fun `no description leaves no gap under the scores`() {
        show(Window.P1080, "")
        rule.onNode(hasText("Detectives", substring = true)).assertDoesNotExist()
        // The facts line is whole too, and the column still stands at the buttons' start edge.
        assertWhole("Video", 1..1)
        save("tv-hero-none.png")
    }

    private fun largeFont(scale: Float) {
        show(Window.P1080, long, fontScale = scale)
        val shown = rule.onAllNodes(hasText("Detectives", substring = true)).fetchSemanticsNodes().isNotEmpty()
        if (shown) assertWhole("Detectives", 1..3)
        assertWhole("Video", 1..1)
        save("tv-hero-font-${scale.toString().replace('.', '_')}.png")
    }

    @Test
    fun `font 1_3 drops whole lines of the description rather than cut one`() = largeFont(1.3f)

    @Test
    fun `font 2_0 drops whole lines of the description rather than cut one`() = largeFont(2.0f)

    @Test
    fun `right to left draws the same lines whole`() {
        show(Window.P1080, long, rtl = true)
        assertWhole("Detectives", 2..2)
        save("tv-hero-rtl.png")
    }

    @Test
    fun `the words start where the buttons and the first row start`() {
        show(Window.P1080, long)
        val density = rule.activity.resources.displayMetrics.density
        val start = 48 * density
        val words = rule.onNodeWithText("Video", substring = true).fetchSemanticsNode().boundsInRoot.left
        val heading = rule.onNodeWithText("Recently added").fetchSemanticsNode().boundsInRoot.left
        val play = rule.onNodeWithText("Play S02E01").fetchSemanticsNode().boundsInRoot.left
        val details = rule.onNodeWithText("Details").fetchSemanticsNode().boundsInRoot
        assertEquals("the facts line", start, words, 1.5f)
        assertEquals("the row's heading", start, heading, 1.5f)
        assertEquals("the Play pill", start, play, 1.5f)
        assertEquals("Play and Details are the same height", rule.onNodeWithText("Play S02E01").fetchSemanticsNode().boundsInRoot.height, details.height, 1.5f)
    }

    private fun save(name: String) {
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
