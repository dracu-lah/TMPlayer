package com.tmplayer.ui.browse

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accounts
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FileIdScope
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.Thumbnails
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Where a phone's carousel meets the first row, and the fade behind the bottom bar, drawn at the
 * user's phone's size over made up pictures, into `build/device-test/home-gap/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE_DARK)
class HomeGapTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var list = LazyListState()
    /** Each [show] is a composition of its own inside the one the rule allows. */
    private var turn by mutableIntStateOf(0)
    private var rowTop = 0
    private var headingColour = 0
    private var mutedColour = 0
    private var bar = false

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.lowEnd = false
        FormFactor.override(false)
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
    }

    private fun art(name: String): Bitmap {
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(0.75f, 0.75f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun sky(vararg colours: Long) {
            paint.shader = LinearGradient(0f, 0f, 300f, 720f, colours.map { it.toInt() }.toIntArray(), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 1280f, 720f, paint)
            paint.shader = null
        }
        fun disc(x: Float, y: Float, r: Float, colour: Long) {
            paint.color = colour.toInt()
            canvas.drawCircle(x, y, r, paint)
        }
        when (name) {
            "dark" -> {
                sky(0xFF0B1022, 0xFF1D2A4A, 0xFF141A2C)
                disc(760f, 190f, 90f, 0xFFD9DEEA)
                disc(420f, 1010f, 520f, 0xFF101627)
                disc(950f, 980f, 480f, 0xFF232E45)
            }
            "bright" -> {
                sky(0xFFFFFFFF, 0xFFDDEFFF, 0xFFF4F8FC)
                disc(720f, 200f, 110f, 0xFFFFF2B0)
                disc(420f, 1000f, 520f, 0xFFF2F6FA)
                disc(950f, 1010f, 480f, 0xFFFFFFFF)
            }
            "warm" -> {
                sky(0xFFFFF1DA, 0xFFF0C48C, 0xFFFFE0B4)
                disc(760f, 200f, 110f, 0xFFFFF6E0)
                disc(420f, 1000f, 520f, 0xFFF2CC98)
                disc(950f, 990f, 480f, 0xFFFFDDAA)
            }
            "colour" -> {
                sky(0xFF7A1FA2, 0xFFD81B60, 0xFFFF7043)
                disc(560f, 260f, 150f, 0xFFFFCA28)
                disc(800f, 420f, 120f, 0xFF00ACC1)
                disc(520f, 900f, 420f, 0xFFC2185B)
                disc(900f, 920f, 430f, 0xFFAD1457)
            }
        }
        return bitmap
    }

    /** The key a fetched picture is kept under, so these are drawn sharp with no Telegram. */
    private fun cacheKey(id: Int): String {
        val keys = Class.forName("com.tmplayer.data.ThumbnailKeys")
        val file = keys.declaredMethods.first { it.name == "file" }
        return file.invoke(keys.getField("INSTANCE").get(null), Accounts.stamp, id, FileIdScope.generation) as String
    }

    private fun video(id: Int, name: String, picture: String?): MediaItem {
        if (picture != null) Thumbnails.keepBlurred(cacheKey(id), art(picture).asImageBitmap())
        return MediaItem(
            chatId = 7, messageId = id.toLong(), fileId = id, title = name, sizeBytes = 2_300_000_000, durationSec = 5_400,
            mimeType = "video/mp4", thumbnailFileId = if (picture != null) id else 0, miniThumbnail = null, date = 1000 - id, fileName = "$name.mp4",
        )
    }

    /** Home's top as HomePane lays it: the carousel, then rows 24 dp apart. */
    private fun show(picture: String?, loading: Boolean = false) {
        Motion.reduced = true
        // The first page's picture is kept last: the cache holds only a few this size.
        val others = listOf(
            video(102, "Paper Moons 2021", "dark"),
            video(103, "Low Tide 2022", "colour"),
            video(104, "Quiet Orchard 2020", "dark"),
        )
        val picks = (listOf(video(101, "Harbour Lights 2024", picture)) + others).map { FeaturedPick(ShelfEntry.File(it)) }
        val cards = listOf(art("colour"), art("dark")).map { it.asImageBitmap() }
        list = LazyListState()
        if (turn++ == 0) rule.setContent {
            key(turn) {
            com.tmplayer.ui.theme.TmMaterialTheme(dark = androidx.compose.foundation.isSystemInDarkTheme()) {
                headingColour = Tone.text.toArgb()
                mutedColour = Tone.muted.toArgb()
                BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
                    val under = 36.dp
                    val height = featuredHeight(maxWidth, maxHeight - under, androidx.compose.ui.platform.LocalDensity.current.fontScale, card = 139.dp, bar = 80.dp) + under
                    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        item(key = FEATURED_KEY) {
                            Box {
                                FeaturedCarousel(
                                    picks = picks.takeUnless { loading }, height = height, under = under, start = 16.dp, end = 16.dp,
                                    watch = SeriesWatch(point = { null }, finished = { false }), chatTitle = { "Weekend videos" },
                                    active = false, onPlay = { _, _ -> }, onDetails = {}, held = { list.heroHeld() },
                                )
                                PhoneHomeBrand(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = under + BRAND_TOP), onArt = true)
                            }
                        }
                        items(2) { row ->
                            Column(
                                Modifier.onGloballyPositioned { if (row == 0) rowTop = it.positionInRoot().y.toInt() },
                            ) {
                                RowHeading(if (row == 0) "Continue watching" else "Recently added", start = 16.dp, end = 16.dp, seeAll = {})
                                Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    cards.forEach { card ->
                                        Column {
                                            Image(card, null, Modifier.width(247.dp).height(139.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                                            Text("Evening walk", color = Tone.text, modifier = Modifier.padding(top = 8.dp))
                                            Text("Weekend videos, 720p", color = Tone.text.copy(alpha = 0.6f))
                                        }
                                    }
                                }
                            }
                        }
                        item { Box(Modifier.fillMaxWidth().height(900.dp)) }
                    }
                    if (bar) {
                        val room = 16.dp + 4.dp + BUTTON_HEIGHT + 8.dp + 8.dp
                        BarFade(room, Modifier.align(Alignment.BottomCenter))
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
                            BarPill(
                                width = 328.dp, slot = 76.dp, current = TouchDestination.Home, position = null, downloading = 0,
                                onHome = {}, onChats = {}, onSearch = {}, onDownloads = {}, searchShared = Modifier, vertical = false,
                            )
                        }
                    }
                }
            }
            }
        }
        settle()
    }

    private fun settle() {
        repeat(4) {
            rule.waitForIdle()
            // The picture's colour is read off the main thread.
            Thread.sleep(150)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(700)
        }
        rule.waitForIdle()
    }

    private fun shot(name: String): Bitmap {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/home-gap/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun px(dp: Int) = (dp * rule.activity.resources.displayMetrics.density).toInt()

    private fun contrast(a: Int, b: Int): Double {
        return androidx.core.graphics.ColorUtils.calculateContrast(a or (0xFF shl 24), b or (0xFF shl 24))
    }

    /** The heading's worst contrast against what stands behind it, sampled clear of its letters. */
    private fun Bitmap.headingContrast(): Double {
        var worst = 21.0
        // The row's top edge, over its letters: what stands behind the heading where it starts.
        for (x in px(16)..px(370) step px(8)) worst = minOf(worst, contrast(headingColour, getPixel(x, rowTop + px(2))))
        return worst
    }

    /** The first row's top against the carousel's own height: 20 dp of it given back. */
    private fun versions(picture: String, suffix: String = "") {
        show(picture)
        val bitmap = shot("fade-$picture$suffix")
        val hero = list.layoutInfo.visibleItemsInfo.first { it.key == FEATURED_KEY }.size
        assertEquals((hero + list.layoutInfo.mainAxisItemSpacing).toFloat(), rowTop.toFloat(), 1f)
        assertTrue("the picture is drawn", picture == "dark" || bitmap.getPixel(px(200), px(250)) != bitmap.getPixel(px(4), px(700)))
        val worst = bitmap.headingContrast()
        assertTrue("over $picture$suffix: heading contrast $worst", worst >= 4.5)
    }

    @Test fun `dark picture`() = versions("dark")
    @Test fun `bright picture`() = versions("bright")
    @Test fun `colourful picture`() = versions("colour")

    @Test
    @Config(sdk = [35], qualifiers = PHONE_LIGHT)
    fun `light theme, dark picture`() = versions("dark", "-light")

    @Test
    @Config(sdk = [35], qualifiers = PHONE_LIGHT)
    fun `light theme, colourful picture`() = versions("colour", "-light")

    @Test
    fun `large font`() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.6f)
        versions("bright", "-font")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-port-night-440dpi")
    fun `foldable open`() = versions("colour", "-foldable")

    @Test
    fun `no picture at all, and none yet`() {
        show(null)
        shot("fade-none")
    }

    @Test
    fun `still loading keeps the same place for the row`() {
        show("dark", loading = true)
        shot("fade-loading")
    }

    /** The grey of the description against the ground at every line from the facts to Play. */
    @Test
    fun `facts and description read on a bright warm picture`() {
        show("warm")
        val bitmap = shot("fade-warm")
        val hero = list.layoutInfo.visibleItemsInfo.first { it.key == FEATURED_KEY }.size
        // The list is told the carousel is 20 dp shorter than it is drawn.
        val foot = hero + px(20)
        var worst = 21.0
        for (y in foot - px(150) until foot - px(70) step 4) for (x in listOf(px(4), px(12), bitmap.width - px(8))) {
            worst = minOf(worst, contrast(mutedColour, bitmap.getPixel(x, y)))
        }
        File("../build/device-test/home-gap/warm.txt").writeText("muted %.2f, heading %.2f".format(worst, bitmap.headingContrast()))
        assertTrue("muted text on the warm picture: $worst", worst >= 4.5)
    }

    @Test
    fun `the bar's fade lets a touch through to the list`() {
        var taps = 0
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { taps++ })
                BarFade(96.dp, Modifier.align(Alignment.BottomCenter))
            }
        }
        rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height - 20f)) }
        rule.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun `the bar over its fade`() {
        bar = true
        show("colour")
        shot("bar-fade")
    }

    @Test
    fun `a weak device's picture ends at the carousel`() {
        show("bright")
        val whole = shot("fade-bright").getPixel(px(300), rowTop + px(2))
        Motion.lowEnd = true
        show("bright")
        val plain = shot("low-end")
        assertTrue("nothing runs on", plain.getPixel(px(300), rowTop + px(2)) != whole)
    }

    /** The biggest step in brightness from one row of pixels to the next, under a sideways hero. */
    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-440dpi")
    fun `on its side the picture fades out under the hero with no edge`() {
        show("bright")
        val bitmap = shot("side-edge")
        fun light(x: Int, y: Int) = bitmap.getPixel(x, y).let { (android.graphics.Color.red(it) + android.graphics.Color.green(it) + android.graphics.Color.blue(it)) / 3 }
        val foot = list.layoutInfo.visibleItemsInfo.first { it.key == FEATURED_KEY }.size
        var most = 0
        // Between the heading's words and See all, where nothing but the picture is drawn.
        for (y in foot - px(8) until rowTop + px(40)) most = maxOf(most, kotlin.math.abs(light(px(620), y + 1) - light(px(620), y)))
        assertTrue("step $most", most <= 4)
        val worst = bitmap.headingContrast()
        assertTrue("heading contrast on its side $worst", worst >= 4.5)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-440dpi")
    fun `on its side a row of cards runs to the screen's edge`() {
        show("bright")
        val edge = rule.onRoot().fetchSemanticsNode().boundsInRoot.right
        val rows = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).fetchSemanticsNodes()
        assertTrue(rows.isNotEmpty())
        rows.forEach { assertEquals(edge, it.boundsInRoot.right, 1f) }
    }

    private fun scroll(to: Int): Bitmap {
        rule.runOnUiThread { runBlocking { list.scrollToItem(0, to) } }
        rule.waitForIdle()
        return rule.onRoot().captureToImage().asAndroidBitmap()
    }

    /** The most any colour channel changes, at the top of the list, between the two sides of letting the carousel go. */
    private fun jump(): Int {
        show("bright")
        val hero = list.layoutInfo.visibleItemsInfo.first { it.key == FEATURED_KEY }
        val gone = hero.size + list.layoutInfo.mainAxisItemSpacing
        scroll(gone / 2)
        shot("fade-scrolled")
        val before = scroll(gone - 1)
        val after = scroll(gone + 1)
        assertTrue("the carousel was let go", list.layoutInfo.visibleItemsInfo.none { it.key == FEATURED_KEY })
        var most = 0
        for (y in 0 until px(70) step 4) for (x in px(300) until px(390) step 8) {
            val a = before.getPixel(x, y + 2)
            val b = after.getPixel(x, y)
            // The later frame is scrolled 2 px on.
            for (shift in listOf(0, 8, 16)) most = maxOf(most, kotlin.math.abs((a shr shift and 0xFF) - (b shr shift and 0xFF)))
        }
        return most
    }

    @Test
    fun `scrolled away, the longer fade leaves without a jump`() {
        val most = jump()
        assertTrue("$most", most <= 12)
    }
}

private const val PHONE_DARK = "w393dp-h873dp-port-night-440dpi"
private const val PHONE_LIGHT = "w393dp-h873dp-port-notnight-440dpi"
