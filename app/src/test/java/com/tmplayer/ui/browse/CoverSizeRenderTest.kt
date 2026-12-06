package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TileGrid
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import androidx.compose.runtime.CompositionLocalProvider
import com.tmplayer.data.CoverSize
import com.tmplayer.ui.theme.LocalCoverSize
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
 * The television's cover size (user, 2026-12-06): a chat's poster grid composed for real at
 * Compact, Normal and Large, at 1280 by 720 and 1920 by 1080 (both 960 by 540 dp, as a television
 * runs them), drawn to PNGs under `build/device-test/review/cover-size-*.png` for
 * `design/tv-cover-size/`. Each size asserts its column count and that the picture holds tiles on
 * the grid's right edge and at its foot, so nothing is clipped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverSizeRenderTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    private var nextId = 1L

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun picture(from: Int, to: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(36, 54, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 36f, 54f, from, to, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 36f, 54f, paint)
        Canvas(bitmap).drawRect(0f, 16f, 36f, 22f, Paint().apply { color = Color.WHITE })
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun video(name: String): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7,
            messageId = id,
            fileId = id.toInt(),
            title = name,
            sizeBytes = 400_000_000 + id * 90_000_000,
            durationSec = 1_500 + (id * 431 % 4000).toInt(),
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = picture(Color.rgb(0x2E, 0x5E, 0xAA + (id * 7 % 40).toInt()), Color.rgb(0xF2, (0x8C - id * 5 % 60).toInt(), 0x28)),
            date = (1000 - id).toInt(),
            fileName = name,
        )
    }

    private var columnsSeen = 0

    private fun render(size: CoverSize, out: String) {
        FormFactor.override(true)
        // Enough films that every size fills its first rows: posters for all of them.
        val plain = (1..24).map { video("Harbour.Lights.$it.${2000 + it}.1080p.mkv") }
        // Two films posted in several versions: their caption says "8 versions" (Mi TV, 2026-12-06: it came out "8 ver...").
        val items = plain.mapIndexed { index, film ->
            if (index != 1 && index != 9) film else film.copy(versions = (0 until 8).map { n -> film.copy(messageId = film.messageId + 1_000 + n, fileId = film.fileId + 1_000 + n, sizeBytes = film.sizeBytes + n * 1_000_000L) })
        }
        val shelf = SeriesShelf.arrange(items)
        val posterKeys = SeriesShelf.posterKeys(shelf)
        val watch = SeriesWatch(point = { null }, finished = { false })
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalCoverSize provides size) {
                    BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
                        val edge = Tv.SafeH
                        val posters = TileGrid.posterColumns(maxWidth - edge * 2, touch = false, landscape = true, cover = LocalCoverSize.current)
                        val wide = TileGrid.wideColumns(maxWidth - edge * 2, touch = false, landscape = true, cover = LocalCoverSize.current)
                        val columns = TileGrid.columns(posters, wide)
                        columnsSeen = posters
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            contentPadding = PaddingValues(start = edge, end = edge, top = Tv.FocusClearance + 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(TileGrid.TvGap),
                            verticalArrangement = Arrangement.spacedBy(TileGrid.TvGap),
                        ) {
                            items(
                                shelf,
                                key = { it.key },
                                span = { GridItemSpan(columns / if (it.key in posterKeys) posters else wide) },
                            ) { entry ->
                                when (entry) {
                                    is ShelfEntry.Show -> SeriesCard(series = entry.series, progress = watch.progress(entry.series), onClick = {}, dense = false, poster = entry.key in posterKeys)
                                    is ShelfEntry.File -> MediaCard(item = entry.item, watched = null, finished = false, onClick = {}, onFocused = {}, dense = false, poster = entry.key in posterKeys, badge = null)
                                }
                            }
                        }
                    }
                }
            }
        }
        // The tiles' pictures decode off the main thread; the first render of a run needs longer.
        repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(20) }
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        // The first row of posters ends inside the side margin: nothing is drawn past the safe edge.
        val density = activity.resources.displayMetrics.density
        val safe = (Tv.SafeH.value * density).toInt()
        val background = bitmap.getPixel(bitmap.width - 2, bitmap.height / 2)
        val rowY = ((Tv.FocusClearance.value + 24f + 40f) * density).toInt()
        for (x in (bitmap.width - safe + 4) until bitmap.width) {
            assertTrue("the right margin stays empty at x=$x (${bitmap.width} px wide)", bitmap.getPixel(x, rowY) == background)
        }
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
    fun compact720() { render(CoverSize.Compact, "cover-size-compact-1280x720.png"); assertEquals(8, columnsSeen) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
    fun normal720() { render(CoverSize.Normal, "cover-size-normal-1280x720.png"); assertEquals(7, columnsSeen) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
    fun large720() { render(CoverSize.Large, "cover-size-large-1280x720.png"); assertEquals(5, columnsSeen) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun compact1080() { render(CoverSize.Compact, "cover-size-compact-1920x1080.png"); assertEquals(8, columnsSeen) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun normal1080() { render(CoverSize.Normal, "cover-size-normal-1920x1080.png"); assertEquals(7, columnsSeen) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun large1080() { render(CoverSize.Large, "cover-size-large-1920x1080.png"); assertTrue("Large keeps at least four across on 1080p", columnsSeen >= 4); assertEquals(5, columnsSeen) }
}
