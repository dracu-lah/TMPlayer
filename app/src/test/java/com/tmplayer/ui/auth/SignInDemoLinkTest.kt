package com.tmplayer.ui.auth

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import com.tmplayer.data.AuthState
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Profile
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * The reviewer demo's "Try a demo" link under the sign in pane (CP35 DM4): a click on a phone,
 * Down from the step's More then OK on a television, hidden when the build has no demo (no
 * callback) or a profile is signed in, and never the first focus.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SignInDemoLinkTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var opened = 0

    @After
    fun tearDown() = FormFactor.override(false)

    private fun pane(tv: Boolean, demo: Boolean = true, fontScale: Float = 1f, appTheme: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                // The app's own theme carries the television's type sizes.
                val theme: @androidx.compose.runtime.Composable (@androidx.compose.runtime.Composable () -> Unit) -> Unit =
                    { body -> if (appTheme) com.tmplayer.ui.theme.TMPlayerTheme { body() } else TmMaterialTheme(dark = true) { body() } }
                theme {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                        CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides Tone.text) {
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    LoginScreen(state = AuthState.Qr("tg://login?token=AAAA"), onSubmitPassword = {}, submitError = null)
                                }
                                SignInFooter(onTryDemo = if (demo) ({ opened++ }) else null)
                            }
                        }
                    }
                }
            }
        }
        if (tv) remoteWindow(rule.activity.window.decorView.parent)
        rule.waitForIdle()
    }

    private fun remoteWindow(viewRoot: Any) {
        ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun focusedText(): String =
        rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun shot(name: String) {
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        // Only when TMPLAYER_SHOTS names a folder, so a plain test run leaves the tree clean.
        val dir = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val file = dir.apply { mkdirs() }.resolve("demo-signin-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `phone click opens the demo`() {
        pane(tv = false)
        rule.onNodeWithText(L.authTryDemo).assertIsDisplayed().performClick()
        assertEquals(1, opened)
        shot("phone")
    }

    @Test
    fun `tv Down from More reaches the link, OK opens it, Up returns`() {
        pane(tv = true)
        assertTrue("the link never takes the first focus", focusedText() != L.authTryDemo)
        val trail = mutableListOf(focusedText())
        for (key in listOf(Key.DirectionRight, Key.DirectionRight, Key.DirectionRight)) {
            if (trail.last() == L.commonMore) break
            press(key)
            trail += focusedText()
        }
        assertEquals("focus walked: $trail", L.commonMore, trail.last())
        press(Key.DirectionDown)
        assertEquals(L.authTryDemo, focusedText())
        press(Key.DirectionUp)
        assertTrue("Up goes back onto the step's buttons", focusedText() != L.authTryDemo && focusedText().isNotEmpty())
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        assertEquals(L.authTryDemo, focusedText())
        press(Key.DirectionCenter)
        assertEquals(1, opened)
        shot("tv")
    }

    /** 1080p, xhdpi: the step over the link has to fit, or its logo and buttons are cut. */
    @Test
    fun `on a television the step stands whole over the link`() {
        pane(tv = true, appTheme = true)
        val scrolls = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNodes()
        assertTrue("the step is there", scrolls.isNotEmpty())
        scrolls.forEach { assertEquals("nothing scrolled off", 0f, it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue(), 0f) }
        shot("tv-rest")
    }

    @Test
    fun `font twice the size still shows the link`() {
        pane(tv = false, fontScale = 2f)
        rule.onNodeWithText(L.authTryDemo).assertIsDisplayed()
        shot("phone-font2")
    }

    @Test
    fun `hidden in a build with no demo`() {
        pane(tv = false, demo = false)
        assertEquals(0, count(L.authTryDemo))
    }

    @Test
    fun `hidden once a profile is signed in`() {
        val fresh = Profile("a", null)
        val signed = Profile("b", "b", telegramId = 42L)
        assertTrue(demoLinkShown(listOf(fresh)))
        assertFalse(demoLinkShown(listOf(fresh, signed)))
        assertFalse("a list not loaded yet hides it", demoLinkShown(null))
    }

    private fun stalled(tv: Boolean, stalled: Boolean, demo: Boolean = true) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                    StalledDemoLink(stalled, if (demo) ({ opened++ }) else null)
                }
            }
        }
        if (tv) remoteWindow(rule.activity.window.decorView.parent)
        rule.waitForIdle()
    }

    @Test
    fun `stalled loader shows the link only when stalled and a demo exists`() {
        stalled(tv = false, stalled = false)
        assertEquals(0, count(L.authTryDemo))
    }

    @Test
    fun `stalled loader with no demo shows nothing`() {
        stalled(tv = false, stalled = true, demo = false)
        assertEquals(0, count(L.authTryDemo))
    }

    @Test
    fun `stalled loader link opens the demo on a phone`() {
        stalled(tv = false, stalled = true)
        rule.onNodeWithText(L.authTryDemo).assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `stalled loader link takes a remote and OK opens it`() {
        stalled(tv = true, stalled = true)
        press(Key.DirectionDown)
        assertEquals(L.authTryDemo, focusedText())
        press(Key.DirectionCenter)
        assertEquals(1, opened)
    }
}
