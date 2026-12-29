package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The phone's featured carousel at the top of Home, composed for real and drawn to PNGs under
 * `build/device-test/review/`: its stand-in while the starred chats load, then its pages, in both
 * themes. What sits under it must not move when the pages arrive.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FeaturedCarouselRenderTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var nextId = 1L

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 64f, 36f, Color.rgb(0x2E, 0x5E, 0xAA), Color.rgb(0xF2, 0x8C, 0x28), Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 64f, 36f, paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun video(name: String, chatId: Long = 7) = nextId++.let { id ->
        MediaItem(
            chatId = chatId,
            messageId = id,
            fileId = id.toInt(),
            title = name,
            sizeBytes = 900_000_000 + id * 90_000_000,
            durationSec = 2_400,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = picture(),
            date = (1000 - id).toInt(),
            fileName = name,
        )
    }

    private fun picks(): List<FeaturedPick> = HomeFeatured.pick(
        SeriesShelf.arrange(
            listOf(
                video("Night.Train.2019.1080p.WEB-DL.mkv"),
                video("Harbour.Lights.S02E06.720p.mkv"),
                video("Harbour.Lights.S02E05.720p.mkv"),
                video("Paper.Moons.2018.1080p.BluRay.mkv", chatId = 8),
                video("Low.Tide.2022.720p.WEB.mkv", chatId = 8),
                video("Mountains.2021.2160p.HDR.mkv"),
                video("Quiet.Orchard.2020.1080p.mkv"),
            ),
        ),
    )

    private fun render(out: String, rtl: Boolean = false, tv: Boolean = false) {
        FormFactor.override(tv)
        // Still: the stand-in's shimmer is an endless animation the paused looper would never get
        // past, and the pages then hold still with their segments drawn static, as with Reduce motion.
        Motion.reduced = true
        val loading = compose(null, rtl, tv)
        draw(loading.first, "featured-loading-$out")
        val pages = compose(picks(), rtl, tv)
        draw(pages.first, "featured-$out")
        assertTrue(loading.second > 0f)
        assertEquals("the row under the carousel stays put as the pages arrive", loading.second, pages.second, 0.5f)
    }

    /** Home's top with the carousel showing [shown], and where the row under it starts. */
    private fun compose(shown: List<FeaturedPick>?, rtl: Boolean = false, tv: Boolean = false): Pair<ComponentActivity, Float> {
        var rowTop = -1f
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
            // The theme takes the direction from the app's language, English here, so a right to
            // left page is asked for inside it.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
                    val under = 24.dp
                    val height = if (tv) tvFeaturedHeight(540.dp) else featuredHeight(maxWidth, maxHeight - under, androidx.compose.ui.platform.LocalDensity.current.fontScale, card = 139.dp, bar = 80.dp) + under
                    Column(Modifier.fillMaxSize()) {
                      if (tv) {
                        // The television's carousel: no status bar, a fixed height.
                        TvFeaturedCarousel(
                            picks = shown,
                            height = height,
                            start = 48.dp,
                            end = 48.dp,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            chatTitle = { if (it == 8L) "Film Club" else "Weekend Films" },
                            active = false,
                            onPlay = { _, _ -> },
                            onDetails = {},
                        )
                      } else {
                      // The carousel with the app's name over its top corner, as HomePane sets it.
                      Box {
                        FeaturedCarousel(
                            picks = shown,
                            height = height,
                            under = under,
                            start = 16.dp,
                            end = 16.dp,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            chatTitle = { if (it == 8L) "Film Club" else "Weekend Films" },
                            active = false,
                            onPlay = { _, _ -> },
                            onDetails = {},
                        )
                        PhoneHomeBrand(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = under + BRAND_TOP), onArt = true)
                      }
                      }
                        // The first row under it.
                        Box(
                            Modifier.fillMaxWidth().height(40.dp)
                                .onGloballyPositioned { rowTop = it.positionInRoot().y },
                        )
                    }
                }
            }
        }
        }
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        return activity to rowTop
    }

    private fun draw(activity: ComponentActivity, out: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun `television`() = render("tv", tv = true)

    @Test
    fun `five different pages from the starred chats`() {
        val picks = picks()
        assertEquals(HomeFeatured.LIMIT, picks.size)
        // The show is one page, newest first.
        assertEquals(1, picks.count { it.series != null })
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone, dark`() = render("phone-dark")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-notnight-xhdpi")
    fun `phone, light`() = render("phone-light")

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone on its side`() = render("phone-land")

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w914dp-h411dp-land-night-xhdpi")
    fun `phone on its side, right to left`() = render("phone-land-rtl", rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun `tablet lying down`() = render("tablet-land")

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-port-night-xhdpi")
    fun `foldable open`() = render("foldable")

    @Test
    fun `on its side Continue watching shows under the carousel`() {
        // A phone held sideways, about 914 by 411 dp, 24 dp of it the status bar.
        val under = 24.dp
        val window = 411.dp
        val carousel = featuredHeight(914.dp, window - under) + under
        assertTrue("a row's worth shows under it", window - carousel >= 100.dp)
        // Upright stays as it was.
        assertEquals(featuredHeight(411.dp, 867.dp), (867.dp * 0.7f).coerceAtMost(411.dp * 1.33f))
    }

    @Test
    fun `a large font takes the carousel's height until the first row fits above the bar`() {
        val card = 139.dp
        val bar = 80.dp
        val usual = featuredHeight(360.dp, 776.dp)
        assertEquals(usual, featuredHeight(360.dp, 776.dp, 1f, card, bar))
        val large = featuredHeight(360.dp, 776.dp, 1.3f, card, bar)
        val larger = featuredHeight(360.dp, 776.dp, 2f, card, bar)
        assertTrue("$usual $large $larger", large < usual && larger < large && larger >= 300.dp)
        // Gap, heading, card and two lines of name: all above the bar.
        assertTrue(776.dp - bar - larger >= 24.dp + 48.dp + 10.dp + card + 8.dp + 88.dp)
        // Held sideways and on a tablet nothing changes.
        assertEquals(featuredHeight(800.dp, 336.dp), featuredHeight(800.dp, 336.dp, 2f, card, bar))
        assertEquals(featuredHeight(800.dp, 1256.dp), featuredHeight(800.dp, 1256.dp, 2f, card, bar))
    }

    private fun playStaysWhole(scale: Float) {
        try {
            org.robolectric.RuntimeEnvironment.setFontScale(scale)
            draw(compose(picks()).first, "featured-phone-font-$scale")
            rule.onNodeWithTag(HERO_PLAY_TAG).assertIsDisplayed()
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `Play stays whole on a small phone at font 1,3`() = playStaysWhole(1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `Play stays whole on a small phone at font 2`() = playStaysWhole(2f)

    @Test
    fun `an auto turn is a slide of more than six frames with no overshoot`() {
        val spec = Motion.HeroTurn.vectorize(Float.VectorConverter)
        fun at(frame: Int) = spec.getValueFromNanos(frame * 16_666_667L, AnimationVector1D(0f), AnimationVector1D(1f), AnimationVector1D(0f)).value
        val frames = (0..60).map(::at)
        assertTrue("took ${frames.indexOfFirst { it >= 0.99f }} frames", frames.indexOfFirst { it >= 0.99f } > 6)
        assertTrue(frames.max() <= 1.005f)
    }

    @Test
    fun `at half a page the art is shifted by minus a fifth of the width, mirrored in rtl, and 0 with motion off`() {
        assertEquals(-0.2f * 1000f, heroArtShift(0.5f, 1000f, rtl = false, moving = true), 0.001f)
        assertEquals(0.2f * 1000f, heroArtShift(0.5f, 1000f, rtl = true, moving = true), 0.001f)
        assertEquals(0f, heroArtShift(0.5f, 1000f, rtl = false, moving = false), 0f)
        assertEquals(0f, heroArtShift(Float.NaN, 1000f, rtl = false, moving = true), 0f)
        assertEquals(0f, heroArtShift(0f, 1000f, rtl = false, moving = true), 0f)
    }

    @Test
    fun `the words are whole to 70 per cent of the travel, fade over the last 30 per cent and stay whole with motion off`() {
        assertEquals(1f, heroWordsAlpha(0f, moving = true), 0f)
        assertEquals(1f, heroWordsAlpha(0.7f, moving = true), 0.0001f)
        assertEquals(0.5f, heroWordsAlpha(-0.85f, moving = true), 0.0001f)
        assertEquals(0f, heroWordsAlpha(1f, moving = true), 0f)
        assertEquals(1f, heroWordsAlpha(0.9f, moving = false), 0f)
    }

    private fun solidPicture(rgb: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(rgb)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }.toByteArray()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `neighboring page backdrop does not bleed onto the settled page when parallax motion is on`() {
        FormFactor.override(false)
        Motion.reduced = false
        val redItem = MediaItem(
            chatId = 7,
            messageId = 901L,
            fileId = 901,
            title = "Crimson.Harbour.2024.1080p.mkv",
            sizeBytes = 800_000_000,
            durationSec = 2_400,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = solidPicture(Color.rgb(240, 20, 20)),
            date = 2_000,
            fileName = "Crimson.Harbour.2024.1080p.mkv",
        )
        val greenItem = MediaItem(
            chatId = 8,
            messageId = 902L,
            fileId = 902,
            title = "Emerald.Meadow.2023.1080p.mkv",
            sizeBytes = 750_000_000,
            durationSec = 2_200,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = solidPicture(Color.rgb(20, 235, 35)),
            date = 1_999,
            fileName = "Emerald.Meadow.2023.1080p.mkv",
        )
        val twoSlides = HomeFeatured.pick(SeriesShelf.arrange(listOf(redItem, greenItem)))
        assertEquals(2, twoSlides.size)

        val (activity, _) = compose(twoSlides, rtl = false, tv = false)
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))

        val sampleY = (root.height * 0.22f).toInt()
        val leftPixel = bitmap.getPixel((root.width * 0.25f).toInt(), sampleY)
        val rightPixel = bitmap.getPixel((root.width * 0.78f).toInt(), sampleY)
        val farRightPixel = bitmap.getPixel((root.width * 0.90f).toInt(), sampleY)

        assertTrue(
            "left side of page 0 is red (r=${Color.red(leftPixel)}, g=${Color.green(leftPixel)})",
            Color.red(leftPixel) > Color.green(leftPixel) + 80,
        )
        assertTrue(
            "right 40% of page 0 has zero green bleed from page 1 (r=${Color.red(rightPixel)}, g=${Color.green(rightPixel)})",
            Color.red(rightPixel) > Color.green(rightPixel) + 80,
        )
        assertTrue(
            "far right of page 0 has zero green bleed from page 1 (r=${Color.red(farRightPixel)}, g=${Color.green(farRightPixel)})",
            Color.red(farRightPixel) > Color.green(farRightPixel) + 80,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `top 48 dp of phone carousel over light art has no hard alpha step`() {
        FormFactor.override(false)
        Motion.reduced = true
        val lightItem = MediaItem(
            chatId = 7,
            messageId = 903L,
            fileId = 903,
            title = "Snowline.2024.1080p.mkv",
            sizeBytes = 700_000_000,
            durationSec = 2_100,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = solidPicture(Color.rgb(250, 250, 250)),
            date = 2_010,
            fileName = "Snowline.2024.1080p.mkv",
        )
        val slides = HomeFeatured.pick(SeriesShelf.arrange(listOf(lightItem)))
        val (activity, _) = compose(slides, rtl = false, tv = false)
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))

        val density = activity.resources.displayMetrics.density
        val top48Px = (48f * density).toInt()
        val x = bitmap.width / 2
        fun lum(y: Int): Float {
            val px = bitmap.getPixel(x, y)
            return (0.2126f * Color.red(px) + 0.7152f * Color.green(px) + 0.0722f * Color.blue(px)) / 255f
        }
        // The one shade is behind the status icons ([HeroStatusShade], 24 dp here as in [compose]).
        val clear = (26f * density).toInt()
        assertTrue("light art stays clean below the status bar (lum=${lum(clear)})", lum(clear) >= 0.85f)
        for (y in 0 until top48Px) {
            val step = kotlin.math.abs(lum(y + 1) - lum(y))
            assertTrue("hard alpha step $step between y=$y and y=${y + 1}", step <= 0.05f)
        }
    }

    private fun assertHeroPlayPillOneLine(
        pick: FeaturedPick,
        rtl: Boolean,
        fontScale: Float = 1.3f,
    ) {
        val point = WatchPoint(positionMs = 900_000L, durationMs = 2_400_000L)
        val watch = SeriesWatch(point = { point }, finished = { false })
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                val base = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides Density(base.density, fontScale),
                    androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        FeaturedCarousel(
                            picks = listOf(pick),
                            height = 480.dp,
                            under = 24.dp,
                            start = 16.dp,
                            end = 16.dp,
                            watch = watch,
                            chatTitle = { "Film Club" },
                            active = false,
                            onPlay = { _, _ -> },
                            onDetails = {},
                        )
                    }
                }
            }
        }
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val nodes = mutableListOf<androidx.compose.ui.semantics.SemanticsNode>()
        fun walk(view: android.view.View) {
            if (view is androidx.compose.ui.platform.ViewRootForTest) {
                nodes += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        val pill = checkNotNull(nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == HERO_PLAY_TAG }) {
            "hero play pill present"
        }
        val textNode = checkNotNull(
            pill.children.firstOrNull { it.config.getOrNull(SemanticsProperties.Text) != null }
                ?: nodes.firstOrNull { n ->
                    n.config.getOrNull(SemanticsProperties.Text) != null &&
                        pill.boundsInRoot.contains(n.boundsInRoot.center)
                },
        ) { "hero play pill label present" }
        val layouts = ArrayList<TextLayoutResult>()
        val _ = textNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.single()
        assertEquals("hero Play pill stays one line (text=${layout.layoutInput.text})", 1, layout.lineCount)
        assertEquals("hero Play pill is not ellipsized (text=${layout.layoutInput.text})", false, layout.isLineEllipsized(0))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `hero Play pill stays one line at font 1_3 and in RTL without time left (T2_1)`() {
        FormFactor.override(false)
        Motion.reduced = true
        val showSlides = HomeFeatured.pick(
            SeriesShelf.arrange(
                listOf(
                    video("Harbour.Lights.S02E06.720p.mkv"),
                    video("Harbour.Lights.S02E05.720p.mkv"),
                ),
            ),
        )
        val lonePick = FeaturedPick(ShelfEntry.File(video("Quiet.Coast.S01E04.1080p.mkv")))
        val filmPick = FeaturedPick(ShelfEntry.File(video("Night.Train.2019.1080p.mkv")))
        for (pick in listOf(showSlides.single(), lonePick, filmPick)) {
            assertHeroPlayPillOneLine(pick, rtl = false, fontScale = 1.3f)
            assertHeroPlayPillOneLine(pick, rtl = true, fontScale = 1.3f)
        }
        com.tmplayer.i18n.Translator.use("ar")
        try {
            assertHeroPlayPillOneLine(lonePick, rtl = true, fontScale = 1.3f)
        } finally {
            com.tmplayer.i18n.Translator.use(com.tmplayer.i18n.Languages.ENGLISH)
        }
    }

    private fun checkSwipeOnPlayMovesHeroNotOuterTab(rtl: Boolean) {
        FormFactor.override(false)
        Motion.reduced = false
        val slides = HomeFeatured.pick(
            SeriesShelf.arrange(
                listOf(
                    video("Night.Train.2019.1080p.WEB-DL.mkv"),
                    video("Paper.Moons.2018.1080p.BluRay.mkv", chatId = 8),
                    video("Mountains.2021.2160p.HDR.mkv"),
                ),
            ),
        )
        val played = mutableListOf<String>()
        var outerPage = -1
        var outerOffset = -1f
        rule.setContent {
            TMPlayerTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    val outerPager = rememberPagerState(initialPage = 0) { 2 }
                    outerPage = outerPager.currentPage
                    outerOffset = outerPager.currentPageOffsetFraction
                    HorizontalPager(state = outerPager, modifier = Modifier.fillMaxSize()) { tabPage ->
                        if (tabPage == 0) {
                            Column(Modifier.fillMaxSize()) {
                                FeaturedCarousel(
                                    picks = slides,
                                    height = 480.dp,
                                    under = 24.dp,
                                    start = 16.dp,
                                    end = 16.dp,
                                    watch = SeriesWatch(point = { null }, finished = { false }),
                                    chatTitle = { "Film Club" },
                                    active = false,
                                    onPlay = { item, _ -> played += item.title },
                                    onDetails = {},
                                )
                            }
                        } else {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Horizontal drag starting directly on the Play pill turns the hero carousel, never the outer tab pager.
        rule.onNodeWithTag(HERO_PLAY_TAG).performTouchInput {
            if (rtl) swipeRight() else swipeLeft()
        }
        rule.waitForIdle()
        assertEquals("outer tab pager did not turn (rtl=$rtl)", 0, outerPage)
        assertEquals("outer tab pager offset stayed 0 (rtl=$rtl)", 0f, outerOffset, 0.01f)
        assertTrue("swipe on Play did not trigger onPlay", played.isEmpty())

        // Tapping Play now plays the second hero slide, confirming the hero carousel advanced to page 1.
        rule.onNodeWithTag(HERO_PLAY_TAG).performClick()
        rule.waitForIdle()
        assertEquals("hero carousel moved to slide 1 (rtl=$rtl)", listOf(slides[1].item.title), played)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `horizontal drag starting on Play moves the hero carousel and not the tab pager (T2_8)`() =
        checkSwipeOnPlayMovesHeroNotOuterTab(rtl = false)

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w411dp-h891dp-port-night-xhdpi")
    fun `horizontal drag starting on Play in RTL moves the hero carousel and not the tab pager (T2_8)`() =
        checkSwipeOnPlayMovesHeroNotOuterTab(rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone carousel removes Details button, shrinks Play width, opens info on long press, and loops both ways`() {
        FormFactor.override(false)
        Motion.reduced = false
        val slides = HomeFeatured.pick(
            SeriesShelf.arrange(
                listOf(
                    video("Night.Train.2019.1080p.WEB-DL.mkv"),
                    video("Paper.Moons.2018.1080p.BluRay.mkv", chatId = 8),
                    video("Mountains.2021.2160p.HDR.mkv"),
                ),
            ),
        )
        val played = mutableListOf<String>()
        val heldInfo = mutableListOf<String>()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    FeaturedCarousel(
                        picks = slides,
                        height = 480.dp,
                        under = 24.dp,
                        start = 16.dp,
                        end = 16.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Film Club" },
                        active = false,
                        onPlay = { item, _ -> played += item.title },
                        onDetails = {},
                        onHold = { pick -> heldInfo += pick.item.title },
                    )
                }
            }
        }
        rule.waitForIdle()

        // 1. No separate (i) Details circle button exists.
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Details")).fetchSemanticsNodes().size)

        // 2. Play pill is compact (well under half the 411 dp phone width) and centred horizontally.
        val bounds = rule.onNodeWithTag(HERO_PLAY_TAG).getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Play pill width $widthDp is compact (<= 220.dp)", widthDp <= 220.dp)
        assertEquals("Play pill is centred in 411 dp portrait frame", 205.5f, (bounds.left.value + bounds.right.value) / 2f, 2f)

        // 3. Long press on Play opens the info popup (onHold) without playing, and exposes OnLongClick for TalkBack.
        val pillSemantics = rule.onNodeWithTag(HERO_PLAY_TAG).fetchSemanticsNode()
        assertEquals("Details", pillSemantics.config.getOrNull(SemanticsActions.OnLongClick)?.label)
        rule.onNodeWithTag(HERO_PLAY_TAG).performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(listOf(slides[0].item.title), heldInfo)
        assertTrue("long press did not trigger play", played.isEmpty())

        // 4. Swiping right from the very first slide wraps backward to the last slide; tapping a dot jumps cleanly.
        rule.onNodeWithTag(HERO_PLAY_TAG).performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag(HERO_PLAY_TAG).performClick()
        rule.waitForIdle()
        assertEquals("wrapped backward from slide 0 to last slide", listOf(slides.last().item.title), played)

        // Swiping left from the last slide wraps forward back to slide 0.
        rule.onNodeWithTag(HERO_PLAY_TAG).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag(HERO_PLAY_TAG).performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals("wrapped forward back to slide 0", slides[0].item.title, heldInfo.last())

        // Tapping dot 3 ("Page 3 of 3") scrolls directly to slide 2.
        rule.onNodeWithContentDescription("Page 3 of 3").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(HERO_PLAY_TAG).performClick()
        rule.waitForIdle()
        assertEquals("dot tap scrolled to slide 2", slides[2].item.title, played.last())
    }
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `tapping the page body opens detail and tapping Play plays (T3_4)`() {
        FormFactor.override(false)
        Motion.reduced = false
        val slides = HomeFeatured.pick(SeriesShelf.arrange(listOf(video("Night.Train.2019.1080p.WEB-DL.mkv"))))
        val played = mutableListOf<String>()
        val opened = mutableListOf<String>()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    FeaturedCarousel(
                        picks = slides,
                        height = 480.dp,
                        under = 24.dp,
                        start = 16.dp,
                        end = 16.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Film Club" },
                        active = false,
                        onPlay = { item, _ -> played += item.title },
                        onDetails = { pick -> opened += pick.item.title },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(HERO_PLAY_TAG).performClick()
        rule.waitForIdle()
        assertEquals(listOf(slides[0].item.title), played)
        assertTrue("Play did not also open detail", opened.isEmpty())
        // A tap on the picture, well above the words and Play.
        rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, height * 0.15f)) }
        rule.waitForIdle()
        assertEquals(listOf(slides[0].item.title), opened)
        assertEquals("the body tap did not play", 1, played.size)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the page body is not a click target, only Play is`() {
        FormFactor.override(true)
        Motion.reduced = false
        val slides = HomeFeatured.pick(SeriesShelf.arrange(listOf(video("Night.Train.2019.1080p.WEB-DL.mkv"))))
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    FeaturedCarousel(
                        picks = slides, height = 480.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Film Club" }, active = false, onPlay = { _, _ -> }, onDetails = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val clickable = rule.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
        assertTrue("only Play and the dots click on a television", clickable.none { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open details" })
        FormFactor.override(false)
    }
}
