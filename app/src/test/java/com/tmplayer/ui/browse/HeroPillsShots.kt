package com.tmplayer.ui.browse

import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.components.BackdropArt
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** The carousel's pills with the third page part filled, drawn into design/hero-pills-2026-12-23/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HeroPillsShots {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        FormFactor.override(false)
        RuntimeEnvironment.setFontScale(1f)
    }

    /** The picture under the marks: the border has to carry them on the bright one. */
    private var colours = 0xFF2E5EAA.toInt() to 0xFFF28C28.toInt()

    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 64f, 36f, colours.first, colours.second, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 64f, 36f, paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun picks(): List<FeaturedPick> = HomeFeatured.pick(
        SeriesShelf.arrange(
            listOf("Night.Train", "Paper.Moons", "Low.Tide", "Mountains", "Quiet.Orchard").mapIndexed { i, name ->
                val file = "$name.20${10 + i}.1080p.mkv"
                MediaItem(
                    chatId = 7, messageId = i + 1L, fileId = i + 1, title = file, sizeBytes = 900_000_000L + i, durationSec = 2_400,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = picture(), date = 1000 - i, fileName = file,
                )
            },
        ),
    )

    private fun shot(name: String, tv: Boolean = false, rtl: Boolean = false, fontScale: Float = 1f) {
        FormFactor.override(tv)
        Motion.reduced = false
        RuntimeEnvironment.setFontScale(fontScale)
        val all = picks()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
                        val under = 24.dp
                        val height = if (tv) tvFeaturedHeight(maxHeight) else featuredHeight(maxWidth, maxHeight - under) + under
                        Column {
                            if (tv) {
                                TvFeaturedCarousel(
                                    picks = all, height = height, start = 48.dp, end = 48.dp,
                                    watch = SeriesWatch(point = { null }, finished = { false }),
                                    chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                                )
                            } else {
                                FeaturedCarousel(
                                    picks = all, height = height, under = under, start = 16.dp, end = 16.dp,
                                    watch = SeriesWatch(point = { null }, finished = { false }),
                                    chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        // Two turns, then half of the third page's time.
        repeat(2) { rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs + 700) }
        rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 2)
        save(name)
    }

    private fun save(name: String) {
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { root.draw(Canvas(bitmap)) }
        val file = File("../design/hero-pills-2026-12-23/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-port-night-xhdpi")
    fun `phone 320`() = shot("phone-320")

    @Test
    @Config(qualifiers = "w320dp-h700dp-port-night-xhdpi")
    fun `phone 320 at twice the font, right to left`() = shot("phone-320-font2-rtl", rtl = true, fontScale = 2f)

    @Test
    @Config(qualifiers = "w360dp-h780dp-port-night-xhdpi")
    fun `phone 360`() = shot("phone-360")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television 1080p`() = shot("tv-1080p-dark", tv = true)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television 1080p marks on a bright picture`() = marks("tv-1080p-bright")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `television 540p`() = shot("tv-540p-dark", tv = true)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `television 540p marks on a bright picture`() = marks("tv-540p-bright")

    /** The television's marks alone over bright picture colours, the border's worst case. */
    private fun marks(name: String) {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize()) {
                    listOf(0xFFFFFFFF, 0xFFE8C9A0, 0xFF8FB4D9, 0xFF808080).forEach { ground ->
                        Box(Modifier.fillMaxWidth().height(60.dp).background(Color(ground)).padding(start = 48.dp), contentAlignment = Alignment.CenterStart) {
                            TvCarouselPager(count = 5, current = 2, progress = { 0.5f })
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        save(name)
    }

    /** A real white picture in the hero itself, the marks where the carousel stands them. */
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television marks on a white hero picture`() {
        FormFactor.override(true)
        val white = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        rule.setContent {
            TMPlayerTheme {
                val ground = remember { mutableStateOf(Color.Black) }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    val height = TV_BAR_HEIGHT + tvFeaturedHeight(540.dp)
                    TvHeroPicture(BackdropArt(picture = white.asImageBitmap()), Cover("Orbit Nine", null, 0), ground, topFade = true, Modifier.fillMaxWidth().height(height))
                    Box(Modifier.fillMaxWidth().height(height).padding(end = 48.dp, bottom = BUTTONS_FOOT), contentAlignment = Alignment.BottomEnd) {
                        TvCarouselPager(count = 5, current = 2, progress = { 0.5f })
                    }
                }
            }
        }
        rule.waitForIdle()
        save("tv-1080p-white-picture")
    }
}
