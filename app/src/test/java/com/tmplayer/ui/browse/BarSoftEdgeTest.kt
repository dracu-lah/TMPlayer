package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * The floating bar's edge (user, 2026-12-31: too much shadow and border at the bottom): over a plain
 * page nothing round or under it may draw a line or a dark band. Also writes pictures of the bar over
 * bright posters to `build/device-test/bar-soft`, for the eye.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarSoftEdgeTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val nav = TouchNav(
        account = null,
        favoriteCount = 0,
        downloadCount = 2,
        updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {}, onFavourites = {},
        onDownloads = {}, onHistory = {}, onUpdate = {},
    )

    @After
    fun tearDown() {
        FormFactor.override(false)
        runBlocking {
            val settings = SettingsStore(RuntimeEnvironment.getApplication())
            settings.setThemeChoice(ThemeChoice.Default)
            settings.setPureBlack(false)
        }
    }

    private var ground = 0

    private fun show(posters: Boolean, black: Boolean = false, navigation: Int = 24, pill: Boolean = false) {
        FormFactor.override(false)
        // System follows the test's night qualifier, so each scene is the theme it says it is.
        runBlocking {
            val settings = SettingsStore(rule.activity)
            settings.setThemeChoice(if (black) ThemeChoice.Dark else ThemeChoice.System)
            settings.setPureBlack(black)
        }
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    TouchNavHost(nav, TouchChrome(), "chats") {
                        CompositionLocalProvider(LocalTouchPageKey provides "chats") {
                            TouchPage(
                                TouchPageSpec(
                                    current = TouchDestination.Home,
                                    actions = if (pill) {
                                        { com.tmplayer.ui.components.FloatingBarIcon(com.tmplayer.ui.icons.TmIcons.Checklist, "Select", {}) }
                                    } else {
                                        null
                                    },
                                ),
                            )
                            if (posters) Posters()
                        }
                    }
                }
            }
        }
        val px = (navigation * rule.activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        fun walk(view: View) {
            if (view.javaClass.name.contains("AndroidComposeView")) ViewCompat.dispatchApplyWindowInsets(view, insets)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(rule.activity.window.decorView)
        repeat(4) {
            rule.waitForIdle()
            Thread.sleep(100)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(700)
        }
        rule.waitForIdle()
    }

    @androidx.compose.runtime.Composable
    private fun Posters() {
        val colours = listOf(0xFFFFF176, 0xFFFFFFFF, 0xFF4FC3F7, 0xFFFF8A65, 0xFFAED581, 0xFFF06292)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(12) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { column ->
                        Box(
                            Modifier.weight(1f).height(120.dp).background(androidx.compose.ui.graphics.Color(colours[(row * 3 + column + row) % colours.size])),
                        ) { Text("Evening walk", color = androidx.compose.ui.graphics.Color.Black, modifier = Modifier.padding(8.dp)) }
                    }
                }
            }
        }
    }

    private fun shot(name: String): Bitmap {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/bar-soft/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun light(pixel: Int) = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000

    /**
     * Every pixel under the pill and beside it, down to the window's foot: how far the darkest is
     * below the page's ground, and the biggest step from one pixel to the next (a line).
     */
    private fun measure(name: String): Edge {
        val bitmap = shot(name)
        val density = rule.activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        // The tag sits inside the pill's side padding, so the pill as drawn is that much wider.
        val tagged = rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot
        val pill = tagged.copy(left = tagged.left - PILL_PADDING.value * density, right = tagged.right + PILL_PADDING.value * density)
        val ground = light(bitmap.getPixel(px(4), bitmap.height / 2))
        var dark = 0
        var line = 0
        fun look(x: Int, y: Int) {
            val here = light(bitmap.getPixel(x, y))
            dark = maxOf(dark, ground - here)
            if (y + 1 < bitmap.height) line = maxOf(line, abs(here - light(bitmap.getPixel(x, y + 1))))
        }
        val middle = (pill.left.toInt() + px(28)) until (pill.right.toInt() - px(28))
        // Under: from the first whole row below the pill.
        for (y in pill.bottom.toInt() + 2 until bitmap.height) for (x in middle step 7) look(x, y)
        // Beside: from the window's edge to just short of the pill's round ends.
        for (y in pill.top.toInt() until bitmap.height) {
            for (x in 0 until pill.left.toInt() - 2 step 3) look(x, y)
            for (x in pill.right.toInt() + 3 until bitmap.width step 3) look(x, y)
        }
        // The pill's own foot, inside: a border there is a row unlike the fill above it.
        val x = pill.left.toInt() + px(32)
        val rim = (1..px(2)).maxOf { abs(light(bitmap.getPixel(x, pill.bottom.toInt() - it)) - light(bitmap.getPixel(x, pill.bottom.toInt() - px(3)))) }
        val fill = light(bitmap.getPixel(x, pill.bottom.toInt() - px(3)))
        val edge = Edge(dark, line, rim, fill - ground)
        File("../build/device-test/bar-soft/$name.txt").writeText(edge.toString())
        return edge
    }

    private data class Edge(val dark: Int, val line: Int, val rim: Int, val step: Int)

    private fun check(edge: Edge) {
        assertTrue("a dark band round the bar: $edge", edge.dark <= DARKEST)
        assertTrue("a line round the bar: $edge", edge.line <= LINE)
        assertTrue("a border on the bar: $edge", edge.rim <= LINE)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-notnight-xxhdpi")
    fun `light, nothing heavy round the bar`() {
        show(posters = false)
        check(measure("plain-light"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
    fun `dark, the bar is a lighter step and casts nothing`() {
        show(posters = false)
        val edge = measure("plain-dark")
        check(edge)
        assertTrue("the bar stands off the ground: $edge", edge.step >= STEP)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
    fun `black, the bar is a lighter step and casts nothing`() {
        show(posters = false, black = true)
        val edge = measure("plain-black")
        check(edge)
        assertTrue("the bar stands off the ground: $edge", edge.step >= STEP)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h700dp-port-notnight-xhdpi")
    fun `light, narrow over three buttons`() {
        show(posters = false, navigation = 48)
        check(measure("plain-light-320"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-notnight-xxhdpi")
    fun `pictures over posters, light`() {
        show(posters = true)
        shot("posters-light")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
    fun `pictures over posters, dark`() {
        show(posters = true)
        shot("posters-dark")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
    fun `pictures over posters, black with a page's pill`() {
        show(posters = true, black = true, pill = true)
        shot("posters-black-pill")
    }

    @Test
    @Config(sdk = [30], qualifiers = "w360dp-h800dp-port-notnight-xhdpi")
    fun `pictures over posters, light without blur`() {
        show(posters = true, navigation = 48)
        shot("posters-light-noblur")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-notnight-xhdpi")
    fun `pictures over posters, the rail`() {
        show(posters = true, navigation = 0)
        shot("rail-light")
    }

    private companion object {
        /** How much darker than a plain page, in grey levels of 255, anything round the bar may be. */
        const val DARKEST = 16

        /** The most one pixel row may differ from the next: a hairline or a hard edge is far over. */
        const val LINE = 6

        /** How much lighter than a dark page the bar's fill is, to stand off it with no shadow. */
        const val STEP = 8
    }
}
