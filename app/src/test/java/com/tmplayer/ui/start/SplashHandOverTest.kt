package com.tmplayer.ui.start

import com.tmplayer.ui.components.StartLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android 12's splash with the moving slider and its hand-over (SL-1). */
class SplashHandOverTest {

    private val res = File("src/main/res")

    @After
    fun tearDown() = StartLoader.reset()

    @Test
    fun `Android 12 gets the icon whose slider alone moves, for 700 ms`() {
        val theme = File(res, "values-v31/themes.xml").readText()
        assertTrue(theme.contains("@drawable/splash_icon_start<"))
        assertTrue(theme.contains("""name="windowSplashScreenAnimationDuration">700<"""))
        val moved = File(res, "drawable/splash_icon_start.xml").readText()
        val targets = Regex("""<target android:name="([a-z]+)"""").findAll(moved).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("knob", "played"), targets)
    }

    @Test
    fun `there is no listener below Android 12 or on a television`() {
        val source = File("src/main/java/com/tmplayer/ui/start/SplashHandOver.kt").readText()
        assertTrue(source.contains("if (Build.VERSION.SDK_INT < 31 || FormFactor.isTv(activity)) return"))
    }

    @Test
    fun `the splash is removed once, after two frames, whatever the hand-over reads`() {
        val frames = ArrayDeque<() -> Unit>()
        for (began in listOf<() -> Long>({ 0L }, { 100L }, { -5L }, { error("broken") })) {
            var removed = 0
            runCatching { leaveSplash(began, 800L, { frames.add(it) }, { removed++ }) }
            assertEquals(0, removed)
            frames.removeFirst()()
            assertEquals(0, removed)
            frames.removeFirst()()
            assertEquals(1, removed)
            assertTrue(frames.isEmpty())
        }
    }
}
