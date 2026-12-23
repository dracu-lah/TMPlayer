package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN-1a: a button, a switch and a tick at Full, Subtle and Off. Full moves, Subtle only fades, Off
 * is there on the next frame; all three settle on the same picture, ask for no frames at rest, and a
 * press answers before any frame is drawn. With `WRITE_SHOTS=1` it also writes the filmstrips of
 * design/motion-2026-12-23.
 */
@OptIn(InternalComposeUiApi::class)
class ToggleMotionTest {

    @After
    fun reset() {
        Motion.level = Effects.Full
        Motion.lowEnd = false
    }

    private var on by mutableStateOf(false)

    /** A scene with its own clock, in milliseconds. */
    private class Film(width: Int, height: Int, density: Float, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width, height, Density(density), content = content)
        var now = 0L

        fun frame(after: Long = 16): ByteArray {
            now += after
            return scene.render(now * 1_000_000).encodeToData()!!.bytes
        }

        /** Runs the clock on until everything has landed, and returns the picture. */
        fun settle(): ByteArray {
            var last = frame()
            repeat(80) { last = frame() }
            return last
        }
    }

    private fun film(content: @Composable () -> Unit) = Film(96, 72, 1f) {
        TmMaterialTheme(dark = true) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { content() }
        }
    }

    private class Run(val start: ByteArray, val frames: List<ByteArray>, val end: ByteArray)

    /** Turns [on] from false to true at [level] and records the frames. */
    private fun toggle(level: Effects, content: @Composable () -> Unit): Run {
        Motion.level = level
        on = false
        val film = film(content)
        val start = film.settle()
        assertFalse("frames asked for at rest ($level)", film.scene.hasInvalidations())
        on = true
        Snapshot.sendApplyNotifications()
        val frames = List(5) { film.frame() }
        val end = film.settle()
        assertFalse("frames asked for once settled ($level)", film.scene.hasInvalidations())
        film.scene.close()
        return Run(start, frames, end)
    }

    /** Whether some frame shows a picture that is neither where it started nor where it ends. */
    private fun Run.inBetween() = frames.any { !it.contentEquals(start) && !it.contentEquals(end) }

    private fun states(content: @Composable () -> Unit) {
        val full = toggle(Effects.Full, content)
        val subtle = toggle(Effects.Subtle, content)
        val off = toggle(Effects.Off, content)
        assertTrue("Full moves", full.inBetween())
        assertTrue("Subtle fades", subtle.inBetween())
        assertTrue("Off is there by the second frame", off.frames[1].contentEquals(off.end))
        assertTrue("Full and Subtle settle alike", full.end.contentEquals(subtle.end))
        assertTrue("Full and Off settle alike", full.end.contentEquals(off.end))
    }

    @Test
    fun aSwitch() = states { TmSwitch(checked = on, onCheckedChange = null) }

    @Test
    fun aTick() = states { TmCheckbox(checked = on, onCheckedChange = null) }

    @Test
    fun aRadio() = states { TmRadioButton(selected = on, onClick = null) }

    @Test
    fun aChip() = states { TmFilterChip(selected = on, onClick = {}, label = { Text("All") }) }

    @Test
    fun theTelevisionsSwitch() = states { PillSwitch(checked = on, track = if (on) Color.Gray else Color.DarkGray, knob = Color.Red) }

    /** The middle of what is red, from the left. */
    private fun knobAt(png: ByteArray): Double {
        val image = ImageIO.read(ByteArrayInputStream(png))
        var sum = 0L
        var count = 0
        for (x in 0 until image.width) for (y in 0 until image.height) {
            val rgb = image.getRGB(x, y)
            if ((rgb shr 16 and 255) > 90 && (rgb shr 8 and 255) < 60) {
                sum += x
                count++
            }
        }
        return if (count == 0) -1.0 else sum.toDouble() / count
    }

    @Test
    fun theKnobSlidesAtFullAndOnlyFadesAtSubtle() {
        val content: @Composable () -> Unit = { PillSwitch(checked = on, track = Color.Black, knob = Color.Red) }
        val full = toggle(Effects.Full, content)
        val (from, to) = knobAt(full.start) to knobAt(full.end)
        assertTrue("the knob crosses", to - from > 20)
        assertTrue("on its way at Full", full.frames.map(::knobAt).any { it > from + 3 && it < to - 3 })
        val subtle = toggle(Effects.Subtle, content)
        assertTrue("never on its way at Subtle", subtle.frames.map(::knobAt).none { it > from + 3 && it < to - 3 })
    }

    @Test
    fun aButtonSinksAtFullOnlyAndItsPressActsAtOnce() {
        val rest = mutableListOf<ByteArray>()
        val held = mutableMapOf<Effects, ByteArray>()
        for (level in Effects.entries) {
            Motion.level = level
            var clicks = 0
            val source = MutableInteractionSource()
            val film = film {
                PressButton(onClick = { clicks++ }, modifier = Modifier.size(80.dp, 40.dp), interactionSource = source) {}
            }
            val before = film.settle()
            assertFalse(film.scene.hasInvalidations())
            source.tryEmit(PressInteraction.Press(Offset(40f, 20f)))
            // Past Material's ripple, which is not this recipe's: the two pictures of one level differ by it too.
            held[level] = film.settle()
            film.scene.close()

            val tap = film { PressButton(onClick = { clicks++ }, modifier = Modifier.size(80.dp, 40.dp)) {} }
            tap.settle()
            tap.scene.sendPointerEvent(PointerEventType.Press, Offset(48f, 36f))
            tap.scene.sendPointerEvent(PointerEventType.Release, Offset(48f, 36f))
            assertEquals("the click waits for no frame at $level", 1, clicks)
            tap.scene.close()
            rest += before
        }
        assertTrue(rest.all { it.contentEquals(rest.first()) })
        assertTrue("Subtle and Off hold a press alike", held[Effects.Subtle]!!.contentEquals(held[Effects.Off]!!))
        assertNotEquals("Full sinks under it", held[Effects.Full]!!.toList(), held[Effects.Off]!!.toList())
    }

    @Test
    fun theSystemsAnimationsOffWins() {
        for (level in Effects.entries) {
            assertEquals(Effects.Off, Motion.shown(level, systemStill = true))
            assertEquals(level, Motion.shown(level, systemStill = false))
        }
    }

    @Test
    fun filmstrips() {
        if (System.getenv("WRITE_SHOTS") != "1") return
        strip("tv", 560, 110, 1f, tv = true)
        strip("phone", 940, 150, 2f, tv = false)
        strip("desktop", 500, 76, 1f, tv = false)
    }

    /** One picture: a row of frames for each level, everything changing at 0 ms. */
    private fun strip(name: String, width: Int, height: Int, density: Float, tv: Boolean) {
        val times = listOf(0L, 16L, 32L, 48L, 64L, 96L, 128L, 200L)
        val source = MutableInteractionSource()
        val rows = Effects.entries.map { level ->
            Motion.level = level
            on = false
            val film = Film(width, height, density) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(LocalFocusStyle provides if (tv) FocusStyle.tv(highContrast = false) else FocusStyle.Standard) {
                        Row(
                            Modifier.fillMaxSize().background(Tone.background).padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Parts(tv, source) }
                    }
                }
            }
            film.settle()
            on = true
            Snapshot.sendApplyNotifications()
            val press = PressInteraction.Press(Offset(10f, 10f))
            source.tryEmit(press)
            val start = film.now
            val shots = times.map { at -> ImageIO.read(ByteArrayInputStream(film.frame(start + at + 1 - film.now))) }
            source.tryEmit(PressInteraction.Release(press))
            film.scene.close()
            level to shots
        }
        val label = 56
        val head = 18
        val sheet = java.awt.image.BufferedImage(label + times.size * (width + 2), head + rows.size * (height + 2), java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.color = java.awt.Color(0x60, 0x60, 0x60)
        g.fillRect(0, 0, sheet.width, sheet.height)
        g.color = java.awt.Color.WHITE
        times.forEachIndexed { i, at -> g.drawString("$at ms", label + i * (width + 2) + 4, 13) }
        rows.forEachIndexed { row, (level, shots) ->
            val y = head + row * (height + 2)
            g.drawString(level.name, 4, y + height / 2)
            shots.forEachIndexed { i, shot -> g.drawImage(shot, label + i * (width + 2), y, null) }
        }
        g.dispose()
        val out = File("../design/motion-2026-12-23/$name.png")
        out.parentFile.mkdirs()
        ImageIO.write(sheet, "png", out)
    }

    @Composable
    private fun Parts(tv: Boolean, source: MutableInteractionSource) {
        val ink = if (on) Tone.onSelected else Tone.text
        if (tv) {
            PillSwitch(checked = on, track = if (on) Tone.accent else Tone.surfaceHigh, knob = if (on) Tone.onFocusFill else Tone.surface)
            Box(Modifier.size(120.dp, 48.dp).fadingFill(if (on) Tone.focusFill else Tone.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                Text("Watched", color = if (on) Tone.onFocusFill else Color.White)
            }
        } else {
            PressButton(onClick = {}, interactionSource = source) { Text("Play") }
            TmSwitch(checked = on, onCheckedChange = null)
            TmCheckbox(checked = on, onCheckedChange = null)
            TmRadioButton(selected = on, onClick = null)
            TmFilterChip(selected = on, onClick = {}, label = { Text("Videos") })
        }
        Box(Modifier.size(48.dp).fadingFill(if (on) Tone.selectedFill else Tone.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
            SwapIcon(if (on) TmIcons.CheckCircle else TmIcons.Bookmark, ink, size = 22.dp)
        }
        Box(Modifier.size(MaterialTheme.typography.bodyLarge.lineHeight.value.dp)) {
            SelectableIcon(TmIcons.Home, selected = on, tint = if (on) Tone.accent else Tone.text)
        }
    }
}
