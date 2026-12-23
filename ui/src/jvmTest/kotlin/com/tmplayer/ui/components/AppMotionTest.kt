package com.tmplayer.ui.components

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberEvenProgress
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN-2: what a phone and a desktop move. A listing taking the place of its grey tiles, a progress
 * bar moving on, a bar's highlight and a page's few rows, at Full, Subtle and Off, with no frames at
 * rest and nothing moving on first show. With `WRITE_SHOTS=1` it writes the filmstrips of
 * design/motion-2026-12-23/phone and desktop.
 */
@OptIn(InternalComposeUiApi::class)
class AppMotionTest {

    @After
    fun reset() {
        Motion.level = Effects.Full
        Motion.television = false
    }

    private var listed by mutableStateOf(false)
    private var fraction by mutableFloatStateOf(0.2f)

    private class Film(width: Int, height: Int, density: Float, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width, height, Density(density), content = content)
        var now = 0L

        fun frame(after: Long = 16): ByteArray {
            Snapshot.sendApplyNotifications()
            now += after
            return scene.render(now * 1_000_000).encodeToData()!!.bytes
        }

        fun settle(): ByteArray {
            var last = frame()
            repeat(60) { last = frame() }
            return last
        }
    }

    @Composable
    private fun Page(fromSkeleton: Boolean) = TmMaterialTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(Tone.background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val even by rememberEvenProgress(fraction)
            LinearProgressIndicator(progress = { even }, modifier = Modifier.fillMaxWidth())
            if (listed) {
                CompositionLocalProvider(LocalFromSkeleton provides booleanArrayOf(fromSkeleton)) {
                    Column(Modifier.fromSkeleton(), verticalArrangement = Arrangement.spacedBy(12.dp)) { repeat(4) { Row() } }
                }
            }
        }
    }

    @Composable
    private fun Row() = Box(Modifier.fillMaxWidth().height(40.dp).background(Tone.surfaceHighest))

    /** The frame a change lands on, and the one everything has come to rest on. */
    private fun change(level: Effects, fromSkeleton: Boolean, act: () -> Unit): Pair<ByteArray, ByteArray> {
        Motion.level = level
        listed = false
        fraction = 0.2f
        val film = Film(360, 320, 1f) { Page(fromSkeleton) }
        film.settle()
        act()
        // A snap lands a frame after the change is read, a tween is still on its way then.
        film.frame()
        val first = film.frame()
        val rest = film.settle()
        assertFalse("$level: frames at rest", film.scene.hasInvalidations())
        film.scene.close()
        return first to rest
    }

    @Test
    fun whatTakesTheGreyTilesPlaceFadesInAtFullAndSubtleOnly() {
        for (level in listOf(Effects.Full, Effects.Subtle)) {
            val (first, rest) = change(level, fromSkeleton = true) { listed = true }
            assertFalse("$level: no fade", first.contentEquals(rest))
        }
        val (first, rest) = change(Effects.Off, fromSkeleton = true) { listed = true }
        assertArrayEquals("Off moved", rest, first)
    }

    @Test
    fun aListingThatWasThereAtOnceDoesNotMove() {
        for (level in Effects.entries) {
            val (first, rest) = change(level, fromSkeleton = false) { listed = true }
            assertArrayEquals("$level moved", rest, first)
        }
    }

    @Test
    fun aProgressBarMovesEvenlyAndSnapsAtOff() {
        for (level in listOf(Effects.Full, Effects.Subtle)) {
            val (first, rest) = change(level, fromSkeleton = false) { fraction = 0.9f }
            assertFalse("$level jumped", first.contentEquals(rest))
        }
        val (first, rest) = change(Effects.Off, fromSkeleton = false) { fraction = 0.9f }
        assertArrayEquals("Off moved", rest, first)
    }

    @Test
    fun theBarHighlightGlidesAtFullWithNoBounceAndIsThereAtOnceElse() {
        val full = Motion.barSlide<Float>(Effects.Full) as SpringSpec<Float>
        assertTrue(full.dampingRatio >= Motion.Springs.SpatialDamping)
        assertTrue(Motion.barSlide<Float>(Effects.Subtle) is SnapSpec<Float>)
        assertTrue(Motion.barSlide<Float>(Effects.Off) is SnapSpec<Float>)
        assertTrue(Motion.progress<Float>(Effects.Subtle) is TweenSpec<Float>)
        assertTrue(Motion.progress<Float>(Effects.Off) is SnapSpec<Float>)
    }

    @Test
    fun aPhoneAndADesktopMoveOnlyTheFewRowsTheyAreTold() {
        fun modifiers(level: Effects): Pair<Modifier, Modifier> {
            Motion.level = level
            var every: Modifier = Modifier
            var few: Modifier = Modifier
            val film = Film(100, 100, 1f) {
                LazyColumn {
                    item {
                        every = joinMotion()
                        few = joinMotion(few = true)
                        Box(Modifier.height(10.dp))
                    }
                }
            }
            film.settle()
            film.scene.close()
            return every to few
        }
        for (level in listOf(Effects.Full, Effects.Subtle)) {
            val (every, few) = modifiers(level)
            assertEquals(Modifier, every)
            assertFalse(few == Modifier)
        }
        assertEquals(Modifier to Modifier, modifiers(Effects.Off))
    }

    @Test
    fun filmstrips() {
        if (System.getenv("WRITE_SHOTS") != "1") return
        for ((form, width, height, density) in listOf(Form("phone", 720, 640, 2f), Form("desktop", 1024, 420, 1f))) {
            for (level in Effects.entries) {
                Motion.level = level
                listed = false
                fraction = 0.2f
                val film = Film(width, height, density) { Page(fromSkeleton = true) }
                film.settle()
                listed = true
                fraction = 0.9f
                val frames = List(6) { film.frame(if (it == 0) 16 else 40) }
                write(File("../design/motion-2026-12-23/$form/content-${level.name.lowercase()}.png"), frames)
                film.scene.close()
            }
        }
    }

    private data class Form(val name: String, val width: Int, val height: Int, val density: Float)

    private fun write(file: File, frames: List<ByteArray>) {
        val pictures = frames.map { ImageIO.read(ByteArrayInputStream(it)) }
        val gap = 8
        val strip = java.awt.image.BufferedImage(pictures.sumOf { it.width } + gap * (pictures.size - 1), pictures.first().height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val graphics = strip.createGraphics()
        pictures.forEachIndexed { i, picture -> graphics.drawImage(picture, i * (picture.width + gap), 0, null) }
        graphics.dispose()
        file.parentFile.mkdirs()
        ImageIO.write(strip, "png", file)
    }
}
