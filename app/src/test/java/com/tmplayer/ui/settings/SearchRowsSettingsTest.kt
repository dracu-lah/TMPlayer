package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SizeFilter
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings, Home and library: "Hide small clips" and "Search only my chats" (issue 44) on a phone
 * (360 and 393 wide), a tablet and a television, at a 1.3 font, in German and in Arabic (right to
 * left), and under the remote: each row fits the screen, is a switch, and OK changes what is stored.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchRowsSettingsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private val before = OnlineMetadata.current
    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        OnlineMetadata.current = before
        FormFactor.override(false)
        Translator.use(Languages.ENGLISH)
    }

    private fun online() {
        OnlineMetadata.current = OnlineMetadata(
            buildKey = "test-key",
            store = MetadataStore(dir.newFile()),
            cache = MetadataCache(dir.newFolder()),
            appVersion = "test",
            http = HttpTransport { HttpResponse(404, body = "{}".toByteArray()) },
        )
    }

    private fun show(tv: Boolean, fontScale: Float = 1f, rtl: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Library, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
        if (tv) {
            // A window the remote works in: out of touch mode and holding focus, as on a television.
            val viewRoot = rule.activity.window.decorView.parent
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
            rule.waitForIdle()
        }
    }

    private fun row(title: String) = hasText(title) and isFocusable()

    private fun titles() = listOf(L.settingsHideSmallClips, L.metadataSearchOnlyMine)

    /** Both rows are drawn whole inside the window, as switches, and a tap changes what is kept. */
    private fun checkTouch() {
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        for (title in titles()) {
            val node = rule.onAllNodes(row(title)).onFirst().fetchSemanticsNode()
            val box = node.boundsInRoot
            assertTrue("$title $box runs off the left", box.left >= 0f)
            assertTrue("$title $box runs off the right of $width", box.right <= width + 0.5f)
            assertTrue("$title has a size", box.width > 0f && box.height > 0f)
            assertEquals(Role.Switch, node.config.getOrNull(SemanticsProperties.Role))
            // Both are on by default: the smallest video shown is 50 MB, and search reads the viewer's chats alone.
            rule.onAllNodes(row(title)).onFirst().assertIsOn()
        }
        rule.onAllNodes(row(L.settingsHideSmallClips)).onFirst().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.minSizeBytes.first() } == 0L }
        // The switch redraws once the stored value reaches the screen: a slow runner is a frame behind.
        rule.waitUntil(5_000) { runCatching { rule.onAllNodes(row(L.settingsHideSmallClips)).onFirst().assertIsOff() }.isSuccess }
        rule.onAllNodes(row(L.metadataSearchOnlyMine)).onFirst().performClick()
        rule.waitUntil(5_000) { !OnlineMetadata.current!!.settings.value.searchOnlyMine }
        rule.onAllNodes(row(L.metadataSearchOnlyMine)).onFirst().assertIsOff()
        // On again: the floor is the clip floor, and the other choice is switched back off.
        rule.onAllNodes(row(L.settingsHideSmallClips)).onFirst().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.minSizeBytes.first() } == SizeFilter.CLIP_MIN }
        rule.onAllNodes(row(L.metadataSearchOnlyMine)).onFirst().performClick()
        rule.waitUntil(5_000) { OnlineMetadata.current!!.settings.value.searchOnlyMine }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `a phone 360 wide draws both rows whole`() {
        online()
        show(tv = false)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `a phone 393 wide draws both rows whole`() {
        online()
        show(tv = false)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h4000dp-port-night-xhdpi")
    fun `a tablet draws both rows whole`() {
        online()
        show(tv = false)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `at a 1_3 font the rows still fit a 360 wide phone`() {
        online()
        show(tv = false, fontScale = 1.3f)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `German at a 1_3 font keeps both rows on the screen`() {
        Translator.use("de")
        online()
        show(tv = false, fontScale = 1.3f)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `Arabic reads right to left and keeps both rows on the screen`() {
        Translator.use("ar")
        online()
        show(tv = false, fontScale = 1.3f, rtl = true)
        checkTouch()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `a build without online lookups has no Search only my chats row but keeps Hide small clips`() {
        OnlineMetadata.current = null
        show(tv = false)
        assertTrue(rule.onAllNodes(row(L.settingsHideSmallClips)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodes(hasText(L.metadataSearchOnlyMine)).fetchSemanticsNodes().isEmpty())
    }

    // ---- the television's remote ------------------------------------------------------------

    /** Brings [matcher] into the lazy list the way a remote does: Down, then Up, from the focused row. */
    private fun reveal(matcher: SemanticsMatcher) {
        fun there() = rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        if (there()) return
        for (key in listOf(Key.DirectionDown, Key.DirectionUp)) {
            repeat(80) {
                if (there()) return
                if (rule.onAllNodes(isFocused()).fetchSemanticsNodes().isEmpty()) return
                rule.onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(key) }
                rule.waitForIdle()
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the remote reaches both rows and OK switches them`() {
        online()
        show(tv = true)
        for (title in titles()) {
            reveal(row(title))
            rule.onNode(row(title)).requestFocus()
            rule.onNode(row(title)).assertIsFocused()
            assertEquals(Role.Switch, rule.onNode(row(title)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        }
        // The second row is far below the first now (the size rows sit between them), so the list is scrolled back.
        reveal(row(L.settingsHideSmallClips))
        rule.onNode(row(L.settingsHideSmallClips)).requestFocus()
        rule.onNode(row(L.settingsHideSmallClips)).performKeyInput { pressKey(Key.Enter) }
        // On by default, so OK turns it off: Any size, stored as 0.
        rule.waitUntil(5_000) { runBlocking { settings.minSizeBytes.first() } == 0L }
        // The remote stays on the row after the press.
        rule.onNode(row(L.settingsHideSmallClips)).assertIsFocused()
        // The switch redraws once the stored value reaches the screen: a slow runner is a frame behind.
        rule.waitUntil(5_000) { runCatching { rule.onNode(row(L.settingsHideSmallClips)).assertIsOff() }.isSuccess }
        rule.onNode(row(L.settingsHideSmallClips)).assertIsOff()
        reveal(row(L.metadataSearchOnlyMine))
        rule.onNode(row(L.metadataSearchOnlyMine)).requestFocus()
        rule.onNode(row(L.metadataSearchOnlyMine)).performKeyInput { pressKey(Key.Enter) }
        rule.waitUntil(5_000) { !OnlineMetadata.current!!.settings.value.searchOnlyMine }
        rule.onNode(row(L.metadataSearchOnlyMine)).assertIsFocused()
        assertTrue("the first switch kept its own state", !SizeFilter.hidesSmallClips(runBlocking { settings.minSizeBytes.first() }))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television at a 1_3 font the rows are reached and fit`() {
        online()
        show(tv = true, fontScale = 1.3f)
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        for (title in titles()) {
            reveal(row(title))
            rule.onNode(row(title)).requestFocus()
            rule.onNode(row(title)).assertIsFocused()
            val box = rule.onNode(row(title)).fetchSemanticsNode().boundsInRoot
            assertTrue("$title $box is off the screen of $width", box.left >= 0f && box.right <= width + 0.5f)
        }
    }
}
