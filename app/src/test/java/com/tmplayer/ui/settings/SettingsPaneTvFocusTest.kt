package com.tmplayer.ui.settings

import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import com.tmplayer.data.ChatGate
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UiScale
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.MoreBelow
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.UiScaled
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television's Settings rail and pane by remote (WP-07): Settings opens on Playback in the rail
 * (or the category used last), the pane follows the rail once it rests, Right and OK go into the
 * pane on its first row, Left comes back to the open category drawn selected, Back goes from the
 * pane to the rail and from the rail out of Settings, the rail's ends and far side hold, and a held
 * Down over the rail shows one page when it stops, not every page it passed.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SettingsPaneTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    /** Back that reached the caller: Settings left. */
    private var leaves = 0

    /** Every page the screen told its caller about, in order. */
    private val pagesShown = mutableListOf<SettingsPage?>()

    @Before
    fun setUp() {
        SettingsRail.last = null
        Motion.reduced = true
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        SettingsRail.last = null
        Motion.reduced = false
    }

    private fun show(page: SettingsPage? = null, scale: UiScale = UiScale.Default, font: Float = 1f) {
        FormFactor.override(true)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                // The interface size multiplies the density as the app does (UiScaled).
                UiScaled(scale, keepTextSize = true) {
                    TMPlayerTheme {
                        // The caller's own Back, composed first as MainActivity's is: it leaves Settings.
                        BackHandler { leaves++ }
                        Box(Modifier.fillMaxSize().background(Tone.background)) {
                            SettingsScreen(
                                chats = emptyList(),
                                onLoggedOut = {},
                                initialPage = page,
                                onPageChange = { pagesShown += it },
                                accountFolders = emptyList(),
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        // A window the remote works in, as on a television.
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        settle()
    }

    private fun settle(ms: Long = 500) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun rail(page: SettingsPage): SemanticsNodeInteraction = rule.onNodeWithTag(railTag(page))

    private fun row(title: String): SemanticsNodeInteraction = rule.onNode(hasText(title) and hasClickAction())

    private fun SemanticsNodeInteraction.press(key: Key) {
        performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    /**
     * A row further down the pane than it shows, reached as a remote does: Down from the focused
     * row until it has the remote (a lazy list composes only what it shows).
     */
    private fun reach(title: String) {
        var presses = 0
        while (rule.onAllNodes(hasText(title) and hasClickAction() and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isEmpty()) {
            check(presses++ < 30) { "$title not reached" }
            rule.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            rule.waitForIdle()
        }
    }

    private fun crumb(): String = rule.onNodeWithTag(SETTINGS_CRUMB_TAG, useUnmergedTree = true).fetchSemanticsNode()
        .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }

    @Test
    fun `nine categories, the remote on Playback, the pane follows Down, Right enters, Left comes back selected`() {
        show()
        // Nine on a television, in the shared order (WP-08).
        assertEquals(
            listOf(
                SettingsPage.Accounts, SettingsPage.Playback, SettingsPage.Subtitles, SettingsPage.Storage,
                SettingsPage.Appearance, SettingsPage.Library, SettingsPage.Privacy, SettingsPage.Help, SettingsPage.About,
            ),
            SettingsRail.pages(),
        )
        rail(SettingsPage.Playback).assertIsFocused().assertIsSelected()
        rule.onNodeWithTag(railTag(SettingsPage.Notifications)).assertDoesNotExist()
        row("Play the next episode automatically").assertExists()

        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).assertIsFocused().assertIsSelected()
        rail(SettingsPage.Playback).assertIsNotSelected()
        assertEquals("Subtitles and audio", crumb())
        row("Subtitle style").assertExists()
        // The pane followed, the remote stayed on the rail.
        row("Subtitle style").assertIsNotFocused()

        rail(SettingsPage.Subtitles).press(Key.DirectionRight)
        settle()
        row("Subtitle style").assertIsFocused()

        row("Subtitle style").press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Subtitles).assertIsFocused().assertIsSelected()
    }

    /** Whether the page's list has more under its foot. */
    private fun moreBelow(): Boolean {
        val range = rule.onAllNodes(
            hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex),
        ).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange]
        return range.value() < range.maxValue()
    }

    /** Whether the column of the scroll bar, beside the list, has anything drawn on it. */
    private fun barDrawn(image: android.graphics.Bitmap, list: androidx.compose.ui.geometry.Rect): Boolean {
        val x = (list.right + (MoreBelow.BarGap.value + 1.5f) * rule.density.density).toInt()
        val ground = image.getPixel((list.left - 8 * rule.density.density).toInt(), list.center.y.toInt())
        return (list.top.toInt() + 2 until list.bottom.toInt() - 2 step 4).any { image.getPixel(x, it) != ground }
    }

    /** What the pane shows now: more below means a next row under the fade and a bar; at the end, neither a fade. */
    private fun assertEndIsPlain(where: String) {
        val list = paneList()
        val density = rule.density.density
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        if (!moreBelow()) return
        assertTrue("$where: a scroll bar says there is more", barDrawn(image, list))
        val fadeTop = list.bottom - MoreBelow.Fade.value * density
        val peeks = rule.onAllNodes(hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .any { it.positionInRoot.y < list.bottom - 4 * density && it.positionInRoot.y + it.size.height > fadeTop && it.size.height < list.height / 2 }
        assertTrue("$where: the next row shows under the fade", peeks)
        assertTrue("$where: the fade ends on the page colour", bare(image, list, (list.bottom - 1f).toInt()))
    }

    private fun walkEverySection(page: SettingsPage) {
        if (page.parent == null) {
            show()
            val _ = rail(page).requestFocus()
            settle()
            rail(page).press(Key.DirectionRight)
        } else {
            show(page)
        }
        settle(1_500)
        // The remote is in the page; Left puts it on the rail, where the page still says it goes on.
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        assertEndIsPlain("$page, the rail has the remote")
        rail(page.railItem).assertIsFocused()
        rail(page.railItem).press(Key.DirectionRight)
        settle()
        var last = ""
        var steps = 0
        while (steps++ < 60) {
            val list = paneList()
            val focused = rule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
            assertTrue("$page step $steps: the focused row is whole ($focused in $list)", focused.top >= list.top - 1f && focused.bottom <= list.bottom + 1f)
            if (moreBelow()) {
                val room = list.bottom - MoreBelow.Fade.value * rule.density.density
                assertTrue("$page step $steps: the fade never covers the focused row ${focusedText()} ($focused in $list)", focused.bottom <= room + 1f)
            }
            assertEndIsPlain("$page step $steps")
            val now = focusedText() + focused.toString()
            if (now == last) break
            last = now
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        assertTrue("$page: the walk reached the foot", steps < 60)
    }

    @Test
    fun `Account says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Accounts)

    @Test
    fun `Playback says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Playback)

    @Test
    fun `Subtitles and audio says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Subtitles)

    @Test
    fun `Downloads and data says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Storage)

    @Test
    fun `Appearance says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Appearance)

    @Test
    fun `Home and library says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Library)

    @Test
    fun `Privacy and lock says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Privacy)

    @Test
    fun `Help says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Help)

    @Test
    fun `Troubleshooting says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.Troubleshooting)

    @Test
    fun `About says where it goes on, and ends plainly`() = walkEverySection(SettingsPage.About)

    /** The words of the row the remote is on. */
    private fun focusedText(): String = rule.onNode(isFocused()).fetchSemanticsNode().config
        .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text } ?: ""

    @Test
    fun `Right from a rail item lands on the row used last in that category (WP-75)`() {
        show()
        rail(SettingsPage.Playback).press(Key.DirectionRight)
        settle()
        val first = focusedText()
        repeat(3) { rule.onNode(isFocused()).press(Key.DirectionDown) }
        settle()
        val fourth = focusedText()
        assertTrue("three Down moved off the first row", fourth != first)
        // Left, over to Subtitles and audio (the pane follows), in, and back out.
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Playback).assertIsFocused()
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionRight)
        settle()
        val subtitlesFirst = focusedText()
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionUp)
        settle()
        rail(SettingsPage.Playback).assertIsFocused()
        // The first time into a category is its first row; the second time, the row left on.
        rail(SettingsPage.Playback).press(Key.DirectionRight)
        settle()
        assertEquals(fourth, focusedText())
        // Subtitles and audio, once more: the row it was left on, which was its first.
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionRight)
        settle()
        assertEquals(subtitlesFirst, focusedText())
    }

    @Test
    fun `Right from Downloads and data lands on Storage location when there is nothing to free (cleared all data)`() {
        // Nothing measured and nothing to free is the state after the storage was cleared: the page has no Free up space
        // button, and the remote used to be sent to Remove after watching, a row the lazy list had not composed, so the
        // request failed and Right did nothing (user, 2026-12-07).
        java.io.File(com.tmplayer.data.AndroidPaths.cacheDir(RuntimeEnvironment.getApplication()), "videos").deleteRecursively()
        show()
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Storage).assertIsFocused()
        rail(SettingsPage.Storage).press(Key.DirectionRight)
        settle()
        rail(SettingsPage.Storage).assertIsNotFocused()
        assertTrue("the remote is in the pane, on Storage location, not left on the rail: ${focusedText()}", focusedText().contains("Storage location"))
    }

    /**
     * Something to free: a video in the watch cache that no record names (a stray, counted as cached) and a disk the
     * measurement can read, so Free up space is on.
     */
    private fun somethingToFree() {
        val context = RuntimeEnvironment.getApplication()
        val videos = java.io.File(com.tmplayer.data.AndroidPaths.cacheDir(context), "videos").apply { mkdirs() }
        java.io.File(videos, "stray.mp4").writeBytes(ByteArray(256 * 1024) { 1 })
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 1_000_000, 500_000, 500_000)
    }

    @Test
    fun `Downloads and data, Down from Storage location lands on Playing videos and the whole row is drawn in the pane`() {
        // Mi TV, 2026-12-08: Down from Storage location put the remote on the Playing videos tabs, but the row stood
        // across the strip, so the pane left the whole item out and drew an empty area: no focused row showed, and the
        // next Down went on to "Download the whole video first". The row's own request had moved the list only far
        // enough for the small tabs, not the item that holds them.
        somethingToFree()
        show()
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionDown)
        settle(1_500)
        rail(SettingsPage.Storage).press(Key.DirectionRight)
        settle()
        // Clear, Choose videos and Remove after watching come first.
        repeat(3) {
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        assertTrue("on Storage location: ${focusedText()}", focusedText().contains("Storage location"))
        rule.onNode(isFocused()).press(Key.DirectionDown)
        settle()
        rule.onNodeWithTag(STREAM_SWITCH_TAG).assertIsFocused()
        val list = paneList()
        val density = rule.density.density
        val s = com.tmplayer.i18n.L
        val title = rule.onNode(hasText(s.settingsStreamTitle) and hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG))).fetchSemanticsNode()
        val detail = rule.onNode((hasText(s.settingsStreamSaveDetail) or hasText(s.settingsStreamKeepDetail)) and hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG))).fetchSemanticsNode()
        // Unclipped sizes: a node the list cuts reports bounds clipped to it.
        val top = title.positionInRoot.y
        val bottom = detail.positionInRoot.y + detail.size.height
        assertTrue("the row's title is inside the pane ($top in $list)", top >= list.top)
        val room = if (moreBelow()) PANE_FOOT_ROOM.value * density else 0f
        assertTrue("the row's last line is inside the pane, clear of the fade ($bottom in $list)", bottom <= list.bottom - room + 1f)
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val middle = rule.onNodeWithTag(STREAM_SWITCH_TAG).fetchSemanticsNode().boundsInRoot.let { ((it.top + it.bottom) / 2f).toInt() }
        assertTrue("the focused tabs are drawn", !bare(image, list, middle))
    }

    @Test
    fun `Settings opened straight onto Downloads and data with something to free lands on Clear (back from the review)`() {
        somethingToFree()
        show(SettingsPage.Storage)
        settle(1_500)
        assertTrue("the return lands on Clear: ${focusedText()}", focusedText().contains("Clear"))
    }

    @Test
    fun `Downloads and data with something to free, Right lands on Clear on every visit, Up and Down walk Choose videos and Storage location in order`() {
        // Mi TV, 2026-12-07: on later visits Right landed on Storage location (the row used last) and Up from Storage
        // location skipped the enabled Free up space and went to Find a setting.
        somethingToFree()
        show()
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionDown)
        settle(1_500)
        rail(SettingsPage.Storage).assertIsFocused()
        rail(SettingsPage.Storage).press(Key.DirectionRight)
        settle()
        assertTrue("the first visit lands on Clear: ${focusedText()}", focusedText().contains("Clear"))
        // Down to Choose videos, then Remove after watching, then out to the rail and in again.
        rule.onNode(isFocused()).press(Key.DirectionDown)
        settle()
        assertTrue("Down from Clear is Choose videos: ${focusedText()}", focusedText().contains("Choose videos"))
        rule.onNode(isFocused()).press(Key.DirectionDown)
        settle()
        assertTrue("Down from Choose videos is Remove after watching: ${focusedText()}", focusedText().contains("Remove after watching"))
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Storage).assertIsFocused()
        rail(SettingsPage.Storage).press(Key.DirectionRight)
        settle()
        assertTrue("a later visit lands on Clear too: ${focusedText()}", focusedText().contains("Clear"))
        // Out to another page and back: the same.
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Storage).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Appearance).press(Key.DirectionUp)
        settle()
        rail(SettingsPage.Storage).press(Key.DirectionRight)
        settle()
        assertTrue("back from another page, Clear again: ${focusedText()}", focusedText().contains("Clear"))
        // Down to Storage location, then Up retraces: Remove after watching, Choose videos, Clear.
        repeat(3) {
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        assertTrue(focusedText().contains("Storage location"))
        rule.onNode(isFocused()).press(Key.DirectionUp)
        settle()
        assertTrue("Up from Storage location is Remove after watching: ${focusedText()}", focusedText().contains("Remove after watching"))
        rule.onNode(isFocused()).press(Key.DirectionUp)
        settle()
        assertTrue("Up from Remove after watching is Choose videos: ${focusedText()}", focusedText().contains("Choose videos"))
        rule.onNode(isFocused()).press(Key.DirectionUp)
        settle()
        assertTrue("Up from Choose videos is Clear: ${focusedText()}", focusedText().contains("Clear"))
    }

    /** The pane's list: the node under the pane that scrolls. */
    private fun paneList(): androidx.compose.ui.geometry.Rect = rule.onAllNodes(
        hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex),
    ).fetchSemanticsNodes().first().boundsInRoot

    /**
     * Whether the line of pixels [y] across the list is the ground only (nothing drawn there), compared with the gap
     * between the rail and the pane at the same height.
     */
    private fun bare(image: android.graphics.Bitmap, list: androidx.compose.ui.geometry.Rect, y: Int): Boolean {
        val ground = image.getPixel((list.left - 8 * rule.density.density).toInt(), y)
        fun near(a: Int, b: Int) = kotlin.math.abs(a - b) <= 6
        for (x in (list.left + 2).toInt() until (list.right - 2).toInt()) {
            val p = image.getPixel(x, y)
            if (!near(android.graphics.Color.red(p), android.graphics.Color.red(ground)) ||
                !near(android.graphics.Color.green(p), android.graphics.Color.green(ground)) ||
                !near(android.graphics.Color.blue(p), android.graphics.Color.blue(ground))
            ) return false
        }
        return true
    }

    private fun walkPage(page: SettingsPage, fromPlayback: Int) {
        show()
        repeat(kotlin.math.abs(fromPlayback)) {
            rule.onNode(isFocused()).press(if (fromPlayback > 0) Key.DirectionDown else Key.DirectionUp)
            settle()
        }
        rail(page).assertIsFocused()
        rail(page).press(Key.DirectionRight)
        settle()
        val density = rule.density.density
        val foot = PANE_FOOT_ROOM.value * density
        var cut = 0
        var last = ""
        var steps = 0
        while (steps++ < 40) {
            val list = paneList()
            val focused = rule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
            assertTrue("$page step $steps: the focused row is whole under the header ($focused in $list)", focused.top >= list.top - 1f)
            assertTrue(
                "$page step $steps: the focused row keeps ${PANE_FOOT_ROOM} above the foot ($focused in $list)",
                focused.bottom <= list.bottom - (if (moreBelow()) foot else 0f) + 1f,
            )
            // Anything the head cuts through is not drawn; the foot fades to the page colour while more follows.
            val crossing = rule.onAllNodes(hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG))).fetchSemanticsNodes()
                .any { it.boundsInRoot.top < list.bottom - 3f && it.boundsInRoot.bottom > list.bottom - 2f && it.boundsInRoot.height < list.height }
            if (crossing) cut++
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            if (moreBelow()) assertTrue("$page step $steps: the foot is faded", bare(image, list, (list.bottom - 1f).toInt()))
            assertTrue("$page step $steps: nothing drawn cut under the header", bare(image, list, (list.top + 1f).toInt()))
            val now = focusedText() + focused.toString()
            if (now == last) break
            last = now
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        assertTrue("$page: the walk met an item the foot cuts, so the fade was checked", cut > 0)
    }

    @Test
    fun `Home and library walked to the end draws no row or heading cut at the strip, and the focused row keeps room above it`() {
        // Mi TV, 2026-12-07, once the dark fade at the foot was gone: "OK picks a row up" cut at the strip.
        walkPage(SettingsPage.Library, fromPlayback = 4)
    }

    @Test
    fun `Home and library walked back up keeps the focused row drawn on screen at every step`() {
        // TV pass 2 (Mi TV, 2026-12-08): Up from "Carry on from the last chat" put the remote on the Order of rows
        // block, whose top the list's head cut, so the whole block was left undrawn and no focused row showed.
        walkPage(SettingsPage.Library, fromPlayback = 4)
        val density = rule.density.density
        var last = ""
        var steps = 0
        while (steps++ < 40) {
            rule.onNode(isFocused()).press(Key.DirectionUp)
            settle()
            if (rule.onAllNodes(hasTestTag(FIND_BUTTON_TAG) and isFocused()).fetchSemanticsNodes().isNotEmpty()) break
            val list = paneList()
            val focused = rule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
            val now = focusedText() + focused.toString()
            assertTrue("Up step $steps moved", now != last)
            last = now
            assertTrue("Up step $steps: the focused row is in the list ($focused in $list)", focused.top >= list.top - 1f && focused.bottom <= list.bottom + 1f)
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            // The row's middle line has something drawn on it: it was not left out with the item round it.
            val middle = ((focused.top + focused.bottom) / 2f).toInt()
            assertTrue("Up step $steps: the focused row ${focusedText()} is drawn", !bare(image, list, middle))
            // And the row's top edge too, a few pixels in, not only a sliver of it.
            assertTrue("Up step $steps: the focused row's top is drawn", !bare(image, list, (focused.top + 4 * density).toInt()))
        }
        assertTrue("the walk came back up to Find a setting", steps < 40)
    }

    @Test
    fun `Privacy and lock draws no heading cut at the strip`() {
        // Mi TV: "PRIVACY" cut through its letters at the strip on the first view after Right, "Hide the controls after"
        // on Playback.
        walkPage(SettingsPage.Privacy, fromPlayback = 5)
    }

    @Test
    fun `About's privacy paragraph takes the remote and is brought whole into view`() {
        // Mi TV: the paragraph was cut at the strip and the remote could not reach the rest.
        show()
        repeat(7) {
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        rail(SettingsPage.About).assertIsFocused()
        rail(SettingsPage.About).press(Key.DirectionRight)
        settle()
        val note = com.tmplayer.i18n.L.settingsPrivacyNote
        var presses = 0
        while (!focusedText().contains(note.take(30))) {
            check(presses++ < 12) { "the paragraph never took the remote: ${focusedText()}" }
            rule.onNode(isFocused()).press(Key.DirectionDown)
            settle()
        }
        val list = paneList()
        val focused = rule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        assertTrue("the paragraph is whole in the pane ($focused in $list)", focused.top >= list.top - 1f && focused.bottom <= list.bottom + 1f)
        // It is small print under the card: clear of the last row, and clear of the pane's foot.
        val gap = with(rule.density) { 8.dp.toPx() }
        val about = row(com.tmplayer.i18n.L.settingsAbout).fetchSemanticsNode().boundsInRoot
        assertTrue("the paragraph is under the card ($focused, About $about)", focused.top >= about.bottom + gap - 1f)
        assertTrue("there is room under the paragraph ($focused in $list)", focused.bottom <= list.bottom - gap + 1f)
        // Down from the last thing on the page stays on it; Up goes back to the row above.
        rule.onNode(isFocused()).press(Key.DirectionDown)
        settle()
        assertTrue(focusedText().contains(note.take(30)))
        rule.onNode(isFocused()).press(Key.DirectionUp)
        settle()
        assertTrue("Up leaves the paragraph: ${focusedText()}", !focusedText().contains(note.take(30)))
    }

    @Test
    fun `Page Down jumps to the first row of the next section, Page Up back, and the hint waits for a Page key (WP-75)`() {
        show()
        val hint = "Page or Channel keys jump between sections"
        rail(SettingsPage.Playback).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.Subtitles).press(Key.DirectionRight)
        settle()
        val first = focusedText()
        val firstSection = crumb()
        rule.onAllNodesWithText(hint).assertCountEquals(0)
        rule.onNode(isFocused()).press(Key.PageDown)
        settle()
        val second = focusedText()
        assertTrue("Page Down moved the remote to another section's first row", second != first)
        assertTrue("it is in another section: ${crumb()} after $firstSection", crumb() != firstSection)
        // The key having arrived, the hint is allowed: once, in the pane. That the key arrived is written
        // to the settings store in real time, which the test clock does not wait for.
        rule.waitUntil(10_000) { rule.onAllNodesWithText(hint).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText(hint).assertCountEquals(1)
        // Down one row and Page Up: this section's first row, which is where Page Down put the remote.
        rule.onNode(isFocused()).press(Key.DirectionDown)
        settle()
        rule.onNode(isFocused()).press(Key.PageUp)
        settle()
        assertEquals(second, focusedText())
        // Once more: the section before, whose first row is the page's first.
        rule.onNode(isFocused()).press(Key.PageUp)
        settle()
        assertEquals(first, focusedText())
        // Channel Down and Fast forward do the same as Page Down.
        rule.onNode(isFocused()).press(Key.ChannelDown)
        settle()
        assertEquals(second, focusedText())
    }

    @Test
    fun `Up from the first row reaches Find a setting, a typed word lands on its row, and Back returns to the panel with the word kept (WP-09)`() {
        show()
        rail(SettingsPage.Playback).press(Key.DirectionRight)
        settle()
        // Up from the page's first row: the header's button, not a dead end.
        rule.onNode(isFocused()).press(Key.DirectionUp)
        settle()
        rule.onNodeWithTag(FIND_BUTTON_TAG).assertIsFocused()
        rule.onNodeWithTag(FIND_BUTTON_TAG).press(Key.DirectionCenter)
        settle()
        // The panel opens on its field; an empty query shows the rows people come for.
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
        rule.onAllNodesWithText("Back up").assertCountEquals(1)
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("back")
        settle()
        // OK on the first result opens its page on the row, the remote on it. (The panel is a window of
        // its own: moving the remote inside it, Down from the field, is checked on the device.)
        val result = rule.onAllNodes(hasText("Back up") and hasClickAction()).onFirst()
        result.performClick()
        settle()
        rail(SettingsPage.Storage).assertIsSelected()
        rule.onNode(isFocused() and hasText("Back up", substring = true)).assertExists()
        // Back from the result's page: the panel, with the word still in the field.
        back()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).assertTextEquals("back")
        assertEquals("Back stayed in Settings", 0, leaves)
        // Back from the panel itself (the button again) is its own window's Back: checked on the device.
    }

    @Test
    fun `OK on a rail item goes in on its first row, Back goes to the rail and then out`() {
        show()
        rail(SettingsPage.Playback).press(Key.DirectionUp)
        settle()
        rail(SettingsPage.Accounts).assertIsFocused()
        rail(SettingsPage.Accounts).press(Key.DirectionCenter)
        settle()
        row("Connected devices").assertIsFocused()
        rail(SettingsPage.Accounts).assertIsSelected()

        back()
        rail(SettingsPage.Accounts).assertIsFocused()
        assertEquals("Back in the pane stays in Settings", 0, leaves)
        back()
        assertEquals("Back on the rail leaves Settings", 1, leaves)
    }

    @Test
    fun `the rail's ends and far side hold, and Up from the pane's first row stays`() {
        show()
        rail(SettingsPage.Playback).press(Key.DirectionUp)
        settle()
        rail(SettingsPage.Accounts).press(Key.DirectionUp)
        settle()
        rail(SettingsPage.Accounts).assertIsFocused()
        rail(SettingsPage.Accounts).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Accounts).assertIsFocused()

        // The whole rail fits (no scroll): its last item is on screen.
        rail(SettingsPage.About).requestFocus()
        settle()
        rail(SettingsPage.About).press(Key.DirectionDown)
        settle()
        rail(SettingsPage.About).assertIsFocused()

        // Up from a page's first row: never the rail by accident; the header's Find a setting (WP-09).
        rail(SettingsPage.Accounts).requestFocus()
        settle()
        rail(SettingsPage.Accounts).press(Key.DirectionRight)
        settle()
        row("Connected devices").assertIsFocused()
        row("Connected devices").press(Key.DirectionUp)
        settle()
        rule.onNodeWithTag(FIND_BUTTON_TAG).assertIsFocused()
        // And Up again goes nowhere: the header is one line.
        rule.onNodeWithTag(FIND_BUTTON_TAG).press(Key.DirectionUp)
        settle()
        rule.onNodeWithTag(FIND_BUTTON_TAG).assertIsFocused()
    }

    @Test
    fun `a held Down over the rail shows one page when it stops`() {
        show()
        rule.mainClock.autoAdvance = false
        pagesShown.clear()
        // Four presses 50 ms apart, each well inside the settle: no page follows on the way.
        val order = listOf(SettingsPage.Playback, SettingsPage.Subtitles, SettingsPage.Storage, SettingsPage.Appearance)
        for (from in order) {
            rail(from).performKeyInput { pressKey(Key.DirectionDown) }
            rule.mainClock.advanceTimeBy(50)
        }
        rail(SettingsPage.Library).assertIsFocused()
        assertEquals("nothing followed while the key was held", emptyList<SettingsPage?>(), pagesShown)
        rule.mainClock.advanceTimeBy(400)
        rule.mainClock.autoAdvance = true
        settle()
        assertEquals(listOf<SettingsPage?>(SettingsPage.Library), pagesShown)
        rail(SettingsPage.Library).assertIsFocused().assertIsSelected()
    }

    @Test
    fun `Settings opens on the category used last in this session`() {
        SettingsRail.last = SettingsPage.Privacy
        show()
        rail(SettingsPage.Privacy).assertIsFocused().assertIsSelected()
    }

    @Test
    fun `a deep link opens its page with the remote on the first row, Back goes to its rail item`() {
        show(SettingsPage.Appearance)
        row("Language").assertIsFocused()
        rail(SettingsPage.Appearance).assertIsSelected()
        back()
        rail(SettingsPage.Appearance).assertIsFocused()
        assertEquals(0, leaves)
    }

    @Test
    fun `the header names the focused row's section`() {
        show(SettingsPage.Subtitles)
        reach("Downmix to stereo")
        settle()
        assertEquals("Subtitles and audio, Sound", crumb())
        // On the rail: the page alone.
        row("Downmix to stereo").press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Subtitles).assertIsFocused()
        assertEquals("Subtitles and audio", crumb())
    }

    @Test
    fun `a sub-page keeps Help selected and Back closes it on the row that opened it`() {
        // Help's Troubleshooting opens in the pane, under Help on the rail.
        show(SettingsPage.Help)
        reach("Troubleshooting")
        row("Troubleshooting").press(Key.DirectionCenter)
        settle()
        assertEquals("Troubleshooting", crumb().substringBefore(","))
        rail(SettingsPage.Help).assertIsSelected()
        // Back from a sub-page closes it first, on the row that opened it, still in the pane.
        back()
        row("Troubleshooting").assertIsFocused()
        assertEquals(0, leaves)
    }

    /** Down from Playback to the last category: every item is reached, shown, and the end holds. */
    private fun walkRailToTheEnd() {
        val order = SettingsRail.pages()
        rail(SettingsPage.Playback).assertIsFocused()
        repeat(order.size) { rule.onNode(isFocused()).press(Key.DirectionDown) }
        settle()
        rail(SettingsPage.About).assertIsFocused().assertIsDisplayed()
    }

    @Test
    fun `the rail reaches About at Default (F-04)`() {
        show()
        walkRailToTheEnd()
    }

    @Test
    fun `the rail reaches About at Larger (F-04)`() {
        show(scale = UiScale.Larger, font = 1.3f)
        walkRailToTheEnd()
    }

    @Test
    fun `the rail scrolls to About at Largest with the font at 1_3 (F-04)`() {
        show(scale = UiScale.Largest, font = 1.3f)
        rail(SettingsPage.Playback).assertIsFocused()
        // Down 7 times over the nine items, the rail scrolling to keep the remote's item in view.
        repeat(8) { rule.onNode(isFocused()).press(Key.DirectionDown) }
        settle()
        rail(SettingsPage.About).assertIsFocused().assertIsDisplayed()
        // And back up: the first item is shown again.
        repeat(9) { rule.onNode(isFocused()).press(Key.DirectionUp) }
        settle()
        rail(SettingsPage.Accounts).assertIsFocused().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun `the rail reaches About at 1920 by 1080 dp at Largest (F-04)`() {
        show(scale = UiScale.Largest, font = 1.3f)
        walkRailToTheEnd()
    }

    @Test
    fun `Right on the open page's rail item lands on a row after the pane was scrolled (F-05)`() {
        show()
        rail(SettingsPage.Playback).press(Key.DirectionRight)
        settle()
        val inPane = hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and isFocused()
        rule.onNode(inPane).assertExists()
        // Far down the page: the first row is gone from the lazy list.
        repeat(15) { rule.onNode(isFocused()).press(Key.DirectionDown) }
        settle()
        rule.onNode(isFocused()).press(Key.DirectionLeft)
        settle()
        rail(SettingsPage.Playback).assertIsFocused()
        rail(SettingsPage.Playback).press(Key.DirectionRight)
        settle()
        rule.onNode(inPane).assertExists()
        rule.onNode(inPane).assertIsDisplayed()
    }

    // ---- rows that remove themselves, reached in the pane (WP-06 under WP-07) --------------------

    private fun seedLibrary(favourites: Boolean, history: Boolean, lastChat: Boolean) = runBlocking {
        ChatGate.set(null)
        val store = SettingsStore(RuntimeEnvironment.getApplication())
        if (favourites) store.toggleFavorite(3L)
        if (history) {
            val line = com.tmplayer.data.ResumeRecord.encode(
                fileId = 4, title = "Coast S01E04", chatTitle = "Nature", sizeBytes = 1_000_000,
                durationSec = 2_640, updatedAt = System.currentTimeMillis(),
            )
            store.saveResumePosition(-100L, 4L, 1_320_000L, 2_640_000L, description = line)
        }
        if (lastChat) {
            store.setOpenLastChat(true)
            store.rememberChatOpened(5L)
        }
    }

    /** Library from the rail, as a remote opens it: the rail item, then Right into the pane. */
    private fun intoLibrary() {
        SettingsRail.last = SettingsPage.Library
        show()
        rail(SettingsPage.Library).assertIsFocused()
        rail(SettingsPage.Library).press(Key.DirectionRight)
        settle()
        rule.onNode(hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and isFocused()).assertExists()
    }

    /** The prompt's Clear, by the remote. */
    private fun confirmClear() {
        val clear = hasText("Clear") and hasClickAction()
        rule.onNode(clear).requestFocus()
        rule.onNode(clear).performKeyInput { pressKey(Key.Enter) }
        settle()
    }

    /** The remote is on the pane's row titled [title], waited for while the row before it goes. */
    private fun assertPaneRowFocused(title: String) {
        val there = hasText(title) and hasClickAction() and isFocused() and hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG))
        rule.waitUntil(5_000) { rule.waitForIdle(); rule.onAllNodes(there).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(there).assertIsFocused()
    }

    @Test
    fun `in the pane, Forget it hands the remote to Hide small clips under it`() {
        seedLibrary(favourites = false, history = false, lastChat = true)
        intoLibrary()
        reach("Forget it")
        row("Forget it").press(Key.Enter)
        settle()
        assertPaneRowFocused("Hide small clips")
        rule.waitUntil(5_000) { rule.waitForIdle(); rule.onAllNodes(hasText("Forget it")).fetchSemanticsNodes().isEmpty() }
        assertEquals(0, rule.onAllNodes(hasText("Forget it")).fetchSemanticsNodes().size)
    }

    @Test
    fun `in the pane, Clear favourites, confirmed, hands the remote to Clear history under it`() {
        seedLibrary(favourites = true, history = true, lastChat = false)
        intoLibrary()
        reach("Clear favourites")
        row("Clear favourites").press(Key.Enter)
        confirmClear()
        assertPaneRowFocused("Clear history")
        rule.waitUntil(5_000) { rule.waitForIdle(); rule.onAllNodes(hasText("Clear favourites")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `in the pane, Clear history, confirmed, hands the remote to the row under it`() {
        seedLibrary(favourites = false, history = true, lastChat = false)
        intoLibrary()
        reach("Clear history")
        row("Clear history").press(Key.Enter)
        confirmClear()
        // The posters switch under it; a build without the lookups has none, and the remote goes up.
        assertPaneRowFocused(if (com.tmplayer.online.OnlineMetadata.current != null) "Show posters and overviews" else "Chosen chats")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Clear history") and hasClickAction()).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `Downloads and data has no paragraph about what stays, the row on playing says it`() {
        show(SettingsPage.Storage)
        val note = hasText(com.tmplayer.i18n.L.settingsStorageNoteTv)
        val lists = rule.onAllNodes(hasScrollToNodeAction())
        repeat(lists.fetchSemanticsNodes().size) { at ->
            val found = runCatching { lists[at].performScrollToNode(note) }.isSuccess
            org.junit.Assert.assertFalse("the note is still on the page", found)
        }
    }
}
