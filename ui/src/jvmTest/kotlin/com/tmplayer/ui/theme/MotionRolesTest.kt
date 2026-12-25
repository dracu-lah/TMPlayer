package com.tmplayer.ui.theme

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.VectorConverter
import com.tmplayer.data.Effects
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [Motion.Role] is the block "motion-roles" of docs/agents/motion.md (MS-1). */
class MotionRolesTest {

    private val block: String = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { it.resolve("docs/agents/motion.md") }.first { it.isFile }.readText()
        .substringAfter("```json motion-roles").substringBefore("```")

    private fun numbers(name: String): List<Float> =
        Regex("\"$name\"\\s*:\\s*\\[([^]]*)]").find(block)!!.groupValues[1].split(',').map { it.trim().toFloat() }

    private fun number(name: String): Float =
        Regex("\"$name\"\\s*:\\s*([\\d.]+)").find(block)!!.groupValues[1].toFloat()

    private fun key(role: Motion.Role) = role.name.replace(Regex("(?<=.)(?=[A-Z])"), "-").lowercase()

    @Test
    fun `every role in the list is here with its four lengths, and no other`() {
        val listed = Regex("\"([a-z-]+)\"\\s*:\\s*\\[").findAll(block.substringAfter("\"roles\"").substringBefore("\"scales\""))
            .map { it.groupValues[1] }.toList()
        assertEquals(listed, Motion.Role.entries.map(::key))
        for (role in Motion.Role.entries) {
            val here = listOf(role.inMs, role.outMs, role.tvInMs, role.tvOutMs).map { it.toFloat() }
            assertEquals(role.name, numbers(key(role)), here)
        }
    }

    @Test
    fun `the lengths, stiffnesses, curve and scales are the list's`() {
        val block = block
        val lengths = mapOf("quick" to Motion.Quick, "short" to Motion.Short, "medium" to Motion.Medium, "long" to Motion.Long)
        for ((name, ms) in lengths) {
            assertEquals(name, number(name), ms.toFloat(), 0f)
            val stiff = block.substringAfter("\"stiffness\"").substringAfter("\"$name\":").substringBefore(',')
            assertEquals(name, stiff.trim().trimEnd('}').trim().toInt(), Motion.stiffness(ms).roundToInt())
        }
        val (a, b, c, d) = numbers("curve")
        val listed = CubicBezierEasing(a, b, c, d)
        for (i in 0..20) assertEquals(listed.transform(i / 20f), Motion.Settle.transform(i / 20f), 0f)
        assertEquals(number("press-tile"), Motion.PressScale, 0f)
        assertEquals(number("press-button"), Motion.ButtonPressScale, 0f)
        assertEquals(number("press-icon"), Motion.IconPressScale, 0f)
        assertEquals(number("focus"), Motion.FocusGrow, 0f)
        assertEquals(number("focus-tile"), Motion.TileGrow, 0f)
        assertEquals(number("hover"), Motion.HoverScale, 0f)
        assertEquals(number("small"), Motion.SmallFrom, 0f)
        assertEquals(number("dialog"), Motion.DialogFrom, 0f)
        assertEquals(number("swap"), Motion.IconSwapScale, 0f)
    }

    @Test
    fun `the curve is the spring within 2 per cent at every length`() {
        for (ms in listOf(Motion.Quick, Motion.Short, Motion.Medium, Motion.Long)) {
            val spring = SpringSpec<Float>(1f, Motion.stiffness(ms)).vectorize(Float.VectorConverter)
            for (step in 0..100) {
                val at = spring.getValueFromNanos(ms * 10_000L * step, AnimationVector1D(0f), AnimationVector1D(1f), AnimationVector1D(0f)).value
                val curve = Motion.Settle.transform(step / 100f)
                assertTrue("$ms ms at $step %: spring $at, curve $curve", abs(at - curve) < 0.02f)
            }
        }
    }

    @Test
    fun `Subtle fades briefly, Off and a step at Subtle are at once, and nothing is over Long`() {
        for (role in Motion.Role.entries) for (tv in listOf(false, true)) for (entering in listOf(false, true)) {
            assertEquals(0, Motion.length(role, Effects.Off, entering, tv))
            val subtle = Motion.length(role, Effects.Subtle, entering, tv)
            assertTrue("$role $subtle", subtle == 0 || subtle == Motion.Quick || subtle == Motion.Short)
            assertTrue(Motion.length(role, Effects.Full, entering, tv) <= Motion.Long)
        }
        assertEquals(0, Motion.length(Motion.Role.Step, Effects.Subtle, entering = true, tv = true))
        assertEquals(Motion.Short, Motion.length(Motion.Role.Highlight, Effects.Subtle, entering = true, tv = true))
        assertEquals(Motion.Quick, Motion.length(Motion.Role.Highlight, Effects.Subtle, entering = true, tv = false))
        assertTrue(Motion.enter<Float>(Motion.Role.Deeper, Effects.Off) is SnapSpec<Float>)
        assertEquals(Motion.Medium, (Motion.leave<Float>(Motion.Role.Deeper, Effects.Full, tv = false) as TweenSpec<Float>).durationMillis)
    }

    @Test
    fun `a move that can be caught is a spring, a tween on a television, and only a weak one is cheap`() {
        assertTrue(Motion.caught(Motion.Role.Part, Effects.Full, entering = true, tv = false) is SpringSpec<Float>)
        assertTrue(Motion.caught(Motion.Role.Part, Effects.Full, entering = true, tv = true) is TweenSpec<Float>)
        assertTrue(Motion.cheap(Motion.Role.Deeper, tv = true, weak = true))
        for (tv in listOf(false, true)) for (weak in listOf(false, true)) {
            assertEquals(false, Motion.cheap(Motion.Role.Press, tv, weak))
            assertEquals(tv && weak, Motion.cheap(Motion.Role.Deeper, tv, weak))
        }
    }
}
