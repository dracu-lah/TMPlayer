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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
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
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings, Home and library: the Video size limits rows (2026-12). The smallest and the largest video
 * shown are there on a phone (360 and 393 wide), a tablet and a television, at a 1.3 font, in German and in
 * Arabic (right to left), each row fits the screen and says its value; a step writes the store, a smallest
 * not below the largest is refused and keeps the old value, Reset appears only off the defaults, and on a
 * television the remote changes the value with Left and Right, OK, and keeps focus on the row.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SizeLimitRowsSettingsTest {

    // The dispatcher keeps state writes on the test's thread: the default one let the size flows write
    // while the LazyColumn built its items, and the Reset row stayed with the defaults already read.
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        FormFactor.override(false)
        Translator.use(Languages.ENGLISH)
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

    /** Drags the smallest thumb of the two-thumb slider (a phone) to [bytes], as TalkBack's set-progress does. */
    private fun moveSmallestTo(bytes: Long) {
        val ladder = com.tmplayer.data.SizeLadder.of(smallest(), largest())
        val to = ladder.stops.indexOf(bytes)
        assertTrue("$bytes is a stop", to >= 0)
        rule.onNode(hasContentDescription(L.settingsSmallest))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(to.toFloat()) }
        rule.waitForIdle()
    }

    private fun smallest() = settings.let { runBlocking { it.minSizeBytes.first() } }
    private fun largest() = settings.let { runBlocking { it.maxSizeBytes.first() } }

    private fun waitFor(what: String, condition: () -> Boolean) {
        rule.waitUntil(5_000) { condition() }
        assertTrue(what, condition())
    }

    /** Both rows, the group's title and the line under them are drawn whole inside the window. */
    private fun checkDrawn() {
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        for (title in listOf(L.settingsSmallest, L.settingsLargest)) {
            val node = rule.onAllNodes(hasText(title, substring = true)).onFirst().fetchSemanticsNode()
            val box = node.boundsInRoot
            assertTrue("$title $box runs off the left", box.left >= -0.5f)
            assertTrue("$title $box runs off the right of $width", box.right <= width + 0.5f)
            assertTrue("$title has a size", box.width > 0f && box.height > 0f)
        }
        assertTrue("the group is titled", rule.onAllNodes(hasText(L.settingsSizeLimits, ignoreCase = true, substring = true)).fetchSemanticsNodes().isNotEmpty())
        // Nothing chosen: the defaults, so the line says what the 50 MB leaves out, and there is no Reset.
        assertTrue(
            "the line under the rows",
            rule.onAllNodes(hasText(SizeFilter.hiddenLine(SizeFilter.DEFAULT_MIN, SizeFilter.DEFAULT_MAX), substring = true)).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue("no Reset at the defaults", rule.onAllNodes(hasText(L.settingsSizeReset)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `a phone 360 wide draws both rows with the default 50 MB and No limit`() {
        show(tv = false)
        checkDrawn()
        assertTrue(rule.onAllNodes(hasText("50 MB", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodes(hasText(SizeFilter.maxLabel(SizeFilter.CEILING), substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(SizeFilter.CLIP_MIN, smallest())
        assertEquals(SizeFilter.CEILING, largest())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `a phone 393 wide, a step changes the smallest, Reset appears and puts the defaults back`() {
        show(tv = false)
        checkDrawn()
        moveSmallestTo(100 * SizeFilter.MB)
        waitFor("one step up from 50 MB is 100 MB") { smallest() == 100 * SizeFilter.MB }
        // The store has the value before the page does: the row arrives when the page has read it.
        waitFor("Reset is there off the defaults") { rule.onAllNodes(hasText(L.settingsSizeReset)).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText(L.settingsSizeReset)).onFirst().performClick()
        waitFor("Reset puts 50 MB back") { smallest() == SizeFilter.CLIP_MIN && largest() == SizeFilter.CEILING }
        waitFor("Reset goes when there is nothing to reset") { rule.onAllNodes(hasText(L.settingsSizeReset)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `a smallest that would not be below the largest is refused and the old value stays`() {
        runBlocking { settings.setMaxSizeBytes(SizeFilter.GB) }
        runBlocking { settings.setMinSizeBytes(500 * SizeFilter.MB) }
        show(tv = false)
        // 500 MB to 1 GB is the largest itself: refused, nothing written.
        moveSmallestTo(SizeFilter.GB)
        rule.waitForIdle()
        assertEquals(500 * SizeFilter.MB, smallest())
        assertEquals(SizeFilter.GB, largest())
        // The store says so in plain words too.
        assertTrue(runBlocking { settings.setMinSizeBytes(SizeFilter.GB) }.refusal!!.isNotBlank())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h4000dp-port-night-xhdpi")
    fun `a tablet draws both rows`() {
        show(tv = false)
        checkDrawn()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `at a 1_3 font the rows still fit a phone`() {
        show(tv = false, fontScale = 1.3f)
        checkDrawn()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `in German the rows fit and say their words`() {
        Translator.use("de")
        show(tv = false)
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        for (title in listOf(L.settingsSmallest, L.settingsLargest)) {
            val box = rule.onAllNodes(hasText(title, substring = true)).onFirst().fetchSemanticsNode().boundsInRoot
            assertTrue("$title $box fits", box.left >= -0.5f && box.right <= width + 0.5f)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h4000dp-port-night-xhdpi")
    fun `in Arabic, right to left, the rows fit`() {
        Translator.use("ar")
        show(tv = false, rtl = true)
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        for (title in listOf(L.settingsSmallest, L.settingsLargest)) {
            val box = rule.onAllNodes(hasText(title, substring = true)).onFirst().fetchSemanticsNode().boundsInRoot
            assertTrue("$title $box fits", box.left >= -0.5f && box.right <= width + 0.5f)
        }
    }

    // ---- the television's remote ------------------------------------------------------------

    private fun tvRow(title: String) = hasText(title) and isFocusable()

    /**
     * Waits until [title]'s row itself says [value]. The store has a step before the page does: a key
     * pressed then still steps from the old value (Left after Right went 50 MB to 25 MB, not 100 to 50).
     */
    private fun waitForRow(title: String, value: String) = waitFor("$title says $value") {
        rule.onAllNodes(tvRow(title) and hasStateDescription(value)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Brings [title]'s row into the lazy list the way a remote does: Down from the focused row. */
    private fun reveal(title: String) {
        fun there() = rule.onAllNodes(tvRow(title)).fetchSemanticsNodes().isNotEmpty()
        if (there()) return
        repeat(80) {
            if (there()) return
            val focused = rule.onAllNodes(androidx.compose.ui.test.isFocused())
            if (focused.fetchSemanticsNodes().isEmpty()) return
            focused.onFirst().performKeyInput { pressKey(Key.DirectionDown) }
            rule.waitForIdle()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television Right and Left change the value, OK takes the next, the remote stays on the row and Reset hands it on`() {
        show(tv = true)
        reveal(L.settingsSmallest)
        rule.onNode(tvRow(L.settingsSmallest)).requestFocus()
        rule.onNode(tvRow(L.settingsSmallest)).assertIsFocused()
        // Right is the next value: 50 MB to 100 MB. The row never moves under the remote.
        rule.onNode(tvRow(L.settingsSmallest)).performKeyInput { pressKey(Key.DirectionRight) }
        waitFor("Right is one step up") { smallest() == 100 * SizeFilter.MB }
        waitForRow(L.settingsSmallest, SizeFilter.minLabel(100 * SizeFilter.MB))
        rule.onNode(tvRow(L.settingsSmallest)).assertIsFocused()
        // Left is back to 50 MB, and Left again to 25 MB.
        rule.onNode(tvRow(L.settingsSmallest)).performKeyInput { pressKey(Key.DirectionLeft) }
        waitFor("Left is one step down") { smallest() == SizeFilter.CLIP_MIN }
        waitForRow(L.settingsSmallest, SizeFilter.minLabel(SizeFilter.CLIP_MIN))
        // OK takes the next value, once per press.
        rule.onNode(tvRow(L.settingsSmallest)).performKeyInput { pressKey(Key.Enter) }
        waitFor("OK is the next value") { smallest() == 100 * SizeFilter.MB }
        waitForRow(L.settingsSmallest, SizeFilter.minLabel(100 * SizeFilter.MB))
        rule.onNode(tvRow(L.settingsSmallest)).assertIsFocused()
        // The largest: its own row, the same keys, 1 GB after No limit; the smallest is below it.
        reveal(L.settingsLargest)
        rule.onNode(tvRow(L.settingsLargest)).requestFocus()
        rule.onNode(tvRow(L.settingsLargest)).performKeyInput { pressKey(Key.DirectionRight) }
        waitFor("the largest steps to 1 GB") { largest() == SizeFilter.GB }
        waitForRow(L.settingsLargest, SizeFilter.maxLabel(SizeFilter.GB))
        rule.onNode(tvRow(L.settingsLargest)).assertIsFocused()
        // Reset is a row now; OK on it puts the defaults back and the remote lands on the largest row, not nowhere.
        reveal(L.settingsSizeReset)
        rule.onNode(tvRow(L.settingsSizeReset)).requestFocus()
        rule.onNode(tvRow(L.settingsSizeReset)).performKeyInput { pressKey(Key.Enter) }
        waitFor("Reset puts the defaults back") { smallest() == SizeFilter.CLIP_MIN && largest() == SizeFilter.CEILING }
        waitFor("Reset is gone") { rule.onAllNodes(hasText(L.settingsSizeReset)).fetchSemanticsNodes().isEmpty() }
        rule.onNode(tvRow(L.settingsLargest)).assertIsFocused()
    }

    /** The smallest row folds only at "Any size": a 10 or 25 MB limit is in force and stays in sight. */
    private fun smallestRowAt(bytes: Long, there: Boolean) {
        runBlocking { settings.setMinSizeBytes(bytes) }
        show(tv = false)
        rule.waitForIdle()
        // Composed with the default first, which draws the row too: a row that stays is checked only
        // once the page says the stored size, and a folded one once it has gone.
        if (there) {
            waitFor("the page says ${SizeFilter.minLabel(bytes)}") {
                rule.onAllNodes(hasText(SizeFilter.minLabel(bytes), substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        waitFor("the smallest row at $bytes is drawn: $there") {
            rule.onAllNodes(hasContentDescription(L.settingsSmallest)).fetchSemanticsNodes().isNotEmpty() == there
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `at Any size the smallest row is folded`() = smallestRowAt(SizeFilter.FLOOR, there = false)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `at 10 MB the smallest row is drawn`() = smallestRowAt(10 * SizeFilter.MB, there = true)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `at 25 MB the smallest row is drawn`() = smallestRowAt(25 * SizeFilter.MB, there = true)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h4000dp-port-night-xhdpi")
    fun `at 50 MB the smallest row is drawn`() = smallestRowAt(SizeFilter.CLIP_MIN, there = true)

}
