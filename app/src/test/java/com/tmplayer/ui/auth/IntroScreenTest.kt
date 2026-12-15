package com.tmplayer.ui.auth

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ThemeChoice
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * The intro carousel (UR-10): swiping and keys turn the words, Get started ends it, Back walks the
 * pages back and then lets the app go, RTL mirrors the swipe, the title is a heading, the picture
 * says nothing to a screen reader, and with motion off the picture keeps still.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-night-xhdpi")
class IntroScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var started = 0
    private var theme: ThemeChoice? = null

    @Before
    fun setUp() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        FormFactor.override(false)
        ThemeReveal.clear()
    }

    private fun intro(rtl: Boolean = false, host: Boolean = false) {
        rule.setContent {
            // Inside the theme, which sets the direction of the app's language.
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Surface(color = Tone.background, contentColor = Tone.text) {
                        if (host) Host() else IntroScreen(onGetStarted = { started++ }, onThemeChoice = { theme = it })
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    /** MainActivity's sign in host in small: Get started stores the flag and the number pane follows. */
    @Composable
    private fun Host() {
        var seen by remember { mutableStateOf(false) }
        if (seen) {
            Text("number pane")
        } else {
            IntroScreen(onGetStarted = { started++; seen = true }, onThemeChoice = {})
        }
    }

    private fun page(): String =
        rule.onNodeWithTag(PAGER_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()

    private fun pageOf(n: Int) = L.homeFeaturedPage(n, 4)

    @Test
    fun `a swipe turns one page, both ways`() {
        intro()
        assertEquals(pageOf(1), page())
        rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
        rule.onNodeWithText(L.onboardingIntro2Title).assertIsDisplayed()
        rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(pageOf(1), page())
    }

    @Test
    fun `a swipe on the picture turns the page too`() {
        intro()
        rule.onNodeWithTag(STAGE_TAG).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
    }

    @Test
    fun `right to left, a swipe to the right goes forward`() {
        intro(rtl = true)
        rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
    }

    @Test
    fun `the arrow keys turn the pages and mirror in right to left`() {
        intro()
        rule.onNodeWithTag(PAGER_TAG).requestFocus()
        rule.onNodeWithTag(PAGER_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
        rule.onNodeWithTag(PAGER_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertEquals(pageOf(3), page())
        rule.onNodeWithTag(PAGER_TAG).performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
    }

    @Test
    fun `the pager shows a focus ring for keys, never on touch`() {
        intro()
        val edge = { rule.onNodeWithTag(PAGER_TAG).captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, 1) } }
        val touch = edge()
        ReflectionHelpers.callInstanceMethod<Any>(
            rule.activity.window.decorView.parent, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        rule.waitForIdle()
        rule.onNodeWithTag(PAGER_TAG).requestFocus()
        rule.onNodeWithTag(PAGER_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertTrue("the pager kept focus", rule.onNodeWithTag(PAGER_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true)
        assertTrue("no ring after a key", edge() != touch)
    }

    @Test
    fun `right to left, Left goes forward`() {
        intro(rtl = true)
        rule.onNodeWithTag(PAGER_TAG).requestFocus()
        rule.onNodeWithTag(PAGER_TAG).performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
    }

    @Test
    fun `Get started ends the intro and the number pane follows`() {
        intro(host = true)
        rule.onNodeWithTag(START_TAG).performClick()
        rule.waitForIdle()
        assertEquals(1, started)
        rule.onNodeWithText("number pane").assertIsDisplayed()
    }

    @Test
    fun `Get started is on every page`() {
        intro()
        repeat(3) {
            rule.onNodeWithTag(START_TAG).assertIsDisplayed()
            rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
            rule.waitForIdle()
        }
        assertEquals(pageOf(4), page())
        rule.onNodeWithTag(START_TAG).assertIsDisplayed().performClick()
        assertEquals(1, started)
    }

    @Test
    fun `Back walks the pages back, then leaves to the system`() {
        intro()
        val back = rule.activity.onBackPressedDispatcher
        assertFalse("page 1 lets Back go", back.hasEnabledCallbacks())
        repeat(2) {
            rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
            rule.waitForIdle()
        }
        assertEquals(pageOf(3), page())
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        assertEquals(pageOf(2), page())
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        assertEquals(pageOf(1), page())
        assertFalse(back.hasEnabledCallbacks())
    }

    @Test
    fun `the title is a heading and the picture says nothing`() {
        intro()
        rule.onNodeWithText("TMPlayer").assert(isHeading())
        rule.onNodeWithTag(STAGE_TAG).assert(
            SemanticsMatcher("no text, description or action") { node ->
                node.config.none { (key, _) -> key.name != SemanticsProperties.TestTag.name }
            },
        )
    }

    @Test
    fun `the toggle is named for the theme it gives and stores it`() {
        intro()
        rule.onNodeWithContentDescription(L.onboardingIntroThemeLight).performClick()
        rule.waitForIdle()
        rule.waitUntil(2_000) { theme != null }
        assertEquals(ThemeChoice.Light, theme)
    }

    @Test
    fun `with motion off the picture keeps still, and with it on the loop plays`() {
        Motion.reduced = true
        intro()
        rule.mainClock.autoAdvance = false
        val before = stage()
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue("the picture moved with motion off", before.sameAs(stage()))
    }

    @Test
    fun `with motion on the idle loop moves the picture`() {
        rule.mainClock.autoAdvance = false
        intro()
        rule.mainClock.advanceTimeBy(600)
        val before = stage()
        rule.mainClock.advanceTimeBy(700)
        assertFalse("the logo's playhead did not move", before.sameAs(stage()))
    }

    private fun stage(): Bitmap = rule.onNodeWithTag(STAGE_TAG).captureToImage().asAndroidBitmap()

    @Test
    fun `key words are bold and a broken mark reads plain`() {
        val strong = SpanStyle(fontWeight = FontWeight.SemiBold)
        val body = introBody("A player for the **videos in your chats** and channels.", strong)
        assertEquals("A player for the videos in your chats and channels.", body.text)
        assertEquals(1, body.spanStyles.size)
        assertEquals("videos in your chats", body.text.substring(body.spanStyles[0].start, body.spanStyles[0].end))
        for (broken in listOf("one **mark", "**", "a ** b ** c **")) {
            val plain = introBody(broken, strong)
            assertEquals(broken.replace("**", ""), plain.text)
            assertTrue(plain.spanStyles.isEmpty())
        }
        assertEquals("", introBody("", strong).text)
        assertEquals("plain", introBody("plain", strong).text)
    }

    @Test
    fun `words fade by their distance from the middle`() {
        assertEquals(1f, wordsAlpha(0f))
        assertEquals(0.5f, wordsAlpha(0.3f), 1e-4f)
        assertEquals(0f, wordsAlpha(-0.6f))
        assertEquals(0f, wordsAlpha(2f))
        assertEquals(0f, wordsAlpha(Float.NaN))
    }
}

/**
 * Review pictures of the intro (`-Pshots=true` only): phone portrait at 0, half and one page, 360 by
 * 640, landscape, tablet, fonts 1, 1.3 and 2, right to left, light and dark, into
 * `design/ui-refresh-2026-12-15/intro/` beside the mock's own shots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1300dp-h1300dp-mdpi")
class IntroScreenShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private class Look(val w: Int, val h: Int, val dark: Boolean = true, val font: Float = 1f, val rtl: Boolean = false)

    private var look by mutableStateOf(Look(412, 915))

    @After
    fun tearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun show(still: Boolean) {
        FormFactor.override(false)
        Motion.reduced = still
        rule.setContent {
            val l = look
            val base = LocalDensity.current
            // The app's default look (Monochrome accent, so the button and the toggle are neutral).
            CompositionLocalProvider(LocalDensity provides Density(base.density, l.font)) {
                TmMaterialTheme(dark = l.dark) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (l.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Box(Modifier.requiredSize(l.w.dp, l.h.dp).testTag("screen")) {
                            Surface(color = Tone.background, contentColor = Tone.text) {
                                IntroScreen(onGetStarted = {}, onThemeChoice = {}, footer = { SignInFooter() })
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val bitmap = rule.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val dir = File("../design/ui-refresh-2026-12-15/intro").absoluteFile.apply { mkdirs() }
        val file = dir.resolve("$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun turn(times: Int) = repeat(times) {
        rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
        rule.waitForIdle()
    }

    @Test
    fun stills() {
        show(still = true)
        for (dark in listOf(true, false)) {
            val theme = if (dark) "dark" else "light"
            look = Look(412, 915, dark)
            for (page in 1..4) {
                shot("intro-$page-$theme")
                if (page < 4) turn(1)
            }
            repeat(3) {
                rule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeRight() }
                rule.waitForIdle()
            }
        }
        for ((font, tag) in listOf(1.3f to "fs13", 2f to "fs20")) {
            look = Look(412, 915, font = font)
            shot("intro-1-dark-$tag")
            look = Look(360, 640, font = font)
            shot("intro-small-$tag")
        }
        look = Look(360, 640)
        shot("intro-small-dark")
        look = Look(915, 412)
        shot("intro-land-dark")
        look = Look(800, 1280)
        shot("intro-tablet-dark")
        look = Look(1280, 800)
        shot("intro-tablet-land-dark")
        look = Look(412, 915, dark = false, rtl = true)
        shot("intro-rtl-1-light")
    }

    @Test
    fun midSwipe() {
        show(still = false)
        rule.mainClock.autoAdvance = false
        val pager = rule.onNodeWithTag(PAGER_TAG)
        for ((name, travel) in listOf("intro-mid-12-dark" to 0.5f, "intro-mid-12-quarter-dark" to 0.25f)) {
            pager.performTouchInput {
                down(center)
                moveBy(Offset(-width * travel, 0f))
            }
            rule.mainClock.advanceTimeBy(1_000)
            shot(name)
            pager.performTouchInput { moveBy(Offset(width * travel, 0f)); up() }
            rule.mainClock.advanceTimeBy(1_000)
        }
        rule.mainClock.autoAdvance = true
    }
}
