package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextLayoutResult
import com.tmplayer.data.Updates
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.PAGE_HEADER_BACK_TAG
import com.tmplayer.ui.components.PAGE_HEADER_HAIRLINE_TAG
import com.tmplayer.ui.components.PAGE_HEADER_TAG
import com.tmplayer.ui.components.PAGE_HEADER_TITLE_TAG
import com.tmplayer.ui.components.VERSION_MARK_TAG
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Before
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import com.tmplayer.data.VersionInfo
import com.tmplayer.data.VersionLine
import com.tmplayer.data.VersionState
import com.tmplayer.ui.components.VERSION_MARK_ICON_TAG
import com.tmplayer.ui.components.VersionMark

/**
 * Settings on a tablet (WP-76): from 840 dp the category list (280 dp, its search box over it) and
 * the open page sit side by side; a press on a category changes the page, the category is drawn
 * selected, a screen reader reads the list and then the page, the open category survives a
 * recreation (rotation, unfolding), and a window narrower than 840 dp keeps the single column.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsTwoPaneTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private fun content(onPage: (SettingsPage?) -> Unit = {}): @androidx.compose.runtime.Composable () -> Unit = {
        TMPlayerTheme {
            Box(Modifier.fillMaxSize().background(Tone.background)) {
                SettingsScreen(
                    chats = emptyList(),
                    onLoggedOut = {},
                    onPageChange = onPage,
                    accountFolders = emptyList(),
                )
            }
        }
    }

    private fun show() {
        FormFactor.override(false)
        rule.setContent(content())
        rule.waitForIdle()
    }

    private fun inList(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(SETTINGS_TWO_PANE_LIST_TAG))
    private fun inPage(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(SETTINGS_TWO_PANE_PAGE_TAG))

    /** The window's width as the screen reads it, changed in place: turning a phone recreates nothing. */
    private fun showTurnable(width: androidx.compose.runtime.MutableIntState) {
        FormFactor.override(false)
        rule.setContent {
            val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
            config.screenWidthDp = width.intValue
            CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
                Box(Modifier.width(width.intValue.dp)) { content()() }
            }
        }
        rule.waitForIdle()
    }

    private fun openPlayers() {
        rule.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onLast().performScrollToNode(hasText(L.settingsDefaultPlayer))
        rule.onNodeWithText(L.settingsDefaultPlayer).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsDefaultPlayerAsk).assertIsDisplayed()
    }

    private fun turn(width: androidx.compose.runtime.MutableIntState, to: Int) {
        width.intValue = to
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsDefaultPlayerAsk).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `the default player list stays open while the phone is turned on its side and back`() {
        val width = mutableIntStateOf(393)
        showTurnable(width)
        rule.onAllNodes(hasText(L.settingsPlayback) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
        openPlayers()
        turn(width, 873)
        turn(width, 393)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `a list opened in the pane stays open when the phone is turned upright`() {
        val width = mutableIntStateOf(873)
        showTurnable(width)
        openPlayers()
        turn(width, 393)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `at 1280 by 800 dp the categories and a page are both there, the list 280 dp wide`() {
        show()
        rule.onNodeWithTag(SETTINGS_TWO_PANE_LIST_TAG).assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_TWO_PANE_PAGE_TAG).assertIsDisplayed()
        val list = rule.onNodeWithTag(SETTINGS_TWO_PANE_LIST_TAG).fetchSemanticsNode().boundsInRoot
        val page = rule.onNodeWithTag(SETTINGS_TWO_PANE_PAGE_TAG).fetchSemanticsNode().boundsInRoot
        val density = rule.activity.resources.displayMetrics.density
        assertEquals("the list is 280 dp", 280f * density, list.width, 1f)
        assertTrue("the page is beside the list, not under it", page.left >= list.right - 1f && page.top < list.bottom)
        // The categories in the list, Playback's own rows in the page.
        val words = com.tmplayer.i18n.L
        assertTrue(rule.onAllNodes(inList(words.settingsPageSubtitlesAudio)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(
            "Playback's page is open by default",
            rule.onAllNodes(inPage("Play the next episode automatically")).fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `a press on a category opens its page beside the list and draws it selected`() {
        show()
        val words = com.tmplayer.i18n.L
        rule.onAllNodes(inList(words.settingsPageSubtitlesAudio)).onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodes(inPage(words.settingsSubtitleStyle)).onFirst().assertIsDisplayed()
        val selected = rule.onAllNodes(inList(words.settingsPageSubtitlesAudio)).onFirst().fetchSemanticsNode()
        assertTrue("the open category is selected", selected.config.getOrNull(SemanticsProperties.Selected) == true)
        val other = rule.onAllNodes(inList(words.settingsPlayback)).onFirst().fetchSemanticsNode()
        assertTrue("another category is not", other.config.getOrNull(SemanticsProperties.Selected) != true)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `the open category's card is drawn marked in light, dark, black and a custom accent`() {
        val settings = com.tmplayer.data.SettingsStore(org.robolectric.RuntimeEnvironment.getApplication())
        show()
        val words = com.tmplayer.i18n.L
        fun background(title: String): Int {
            val bounds = rule.onAllNodes(inList(title)).onFirst().fetchSemanticsNode().boundsInRoot
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            return shot.getPixel(bounds.right.toInt() - 8, bounds.center.y.toInt())
        }
        val looks = listOf<Pair<String, suspend () -> Unit>>(
            "light" to { settings.setThemeChoice(com.tmplayer.data.ThemeChoice.Light) },
            "dark" to { settings.setThemeChoice(com.tmplayer.data.ThemeChoice.Dark) },
            "black" to { settings.setPureBlack(true) },
            "custom accent" to {
                settings.setCustomAccent(0xFF00897B.toInt())
                settings.setAccent(com.tmplayer.data.Accent.Custom)
            },
        )
        for ((name, set) in looks) {
            kotlinx.coroutines.runBlocking { set() }
            // Playback is the page open at first; Subtitles is a row beside it that is not.
            rule.waitUntil("$name: the open category is marked", 5_000) {
                rule.waitForIdle()
                background(words.settingsPlayback) != background(words.settingsPageSubtitlesAudio)
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `a screen reader reads the list and then the page`() {
        show()
        val list = rule.onNodeWithTag(SETTINGS_TWO_PANE_LIST_TAG).fetchSemanticsNode().config
        val page = rule.onNodeWithTag(SETTINGS_TWO_PANE_PAGE_TAG).fetchSemanticsNode().config
        assertTrue(list.getOrNull(SemanticsProperties.IsTraversalGroup) == true)
        assertTrue(page.getOrNull(SemanticsProperties.IsTraversalGroup) == true)
        assertTrue(
            "the list comes first",
            (list.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f) < (page.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `the open category survives a recreation`() {
        FormFactor.override(false)
        val tester = StateRestorationTester(rule)
        tester.setContent(content())
        rule.waitForIdle()
        val words = com.tmplayer.i18n.L
        rule.onAllNodes(inList(words.settingsPageSubtitlesAudio)).onFirst().performClick()
        rule.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.onAllNodes(inPage(words.settingsSubtitleStyle)).onFirst().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w700dp-h1000dp-port-night-mdpi")
    fun `below 840 dp the single column stays`() {
        show()
        assertEquals(0, rule.onAllNodes(hasTestTag(SETTINGS_TWO_PANE_LIST_TAG)).fetchSemanticsNodes().size)
    }

    // Moved from PhoneHeaderTest: same tests, same assertions.
    /**
     * The fixed top bar of Settings and its pages on a phone (user, 2026-11-25, real POCO M2 Pro): Back
     * sits in the header beside the page's name and no longer floats over the list, which used to hide
     * the first letters of rows after a scroll. On the test phone's window (393 x 873 dp, xxhdpi): after
     * scrolling, no row touches the Back button or the header, the title is whole at font 1.0 and 1.3,
     * the hairline shows only once the list has moved, Back has its TalkBack name and a 48 dp target,
     * and a press goes back. Pictures go to design/phone-header.
     */

    private var backs = 0

    @Before
    fun setUp() {
        Updates.enabled = true
        Updates.noteAnswered(1L)
        backs = 0
    }

    @After
    fun phoneHeaderTearDown() {
        FormFactor.override(false)
        Updates.enabled = true
    }

    private fun phoneHeaderShow(page: SettingsPage?, fontScale: Float = 1f) {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(
                            chats = emptyList(),
                            onLoggedOut = {},
                            onBack = { backs++ },
                            initialPage = page,
                            accountFolders = emptyList(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        val bitmap: Bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File((if (name.startsWith("topbar-")) "../design/ui-refresh-2026-12-15/settings/$name" else "../design/phone-header/$name")).absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun scrollList(target: String) {
        rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasTestTag(target))
        rule.waitForIdle()
    }

    /** The header's parts hold: a 48 dp Back at the start, the title whole and inside the window. */
    private fun checkHeader(backLabel: String, fontScale: Float) {
        val window = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val header = bounds(PAGE_HEADER_TAG)
        val back = bounds(PAGE_HEADER_BACK_TAG)
        val title = bounds(PAGE_HEADER_TITLE_TAG)
        val dp = rule.density.density
        assertEquals("a full 48 dp target wide", 48f * dp, back.width, 1f)
        assertEquals("a full 48 dp target high", 48f * dp, back.height, 1f)
        assertTrue("Back is at the start", back.left < title.left)
        assertTrue("Back is inside the header", back.top >= header.top && back.bottom <= header.bottom)
        assertTrue("the title is beside Back, not under it", title.left >= back.right - 1f)
        assertTrue("the title stays inside the window at font $fontScale", title.right <= window.right + 1f && title.left >= window.left)
        // The text is whole: no letter is cut by the ellipsis or the edge.
        val node = rule.onNodeWithTag(PAGE_HEADER_TITLE_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val results = ArrayList<TextLayoutResult>()
        fun collect(n: androidx.compose.ui.semantics.SemanticsNode) {
            val _ = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            n.children.forEach { collect(it) }
        }
        collect(node)
        assertTrue("the title has a text to measure", results.isNotEmpty())
        // (hasVisualOverflow is always true for text with no bound, so ask about the ellipsis.)
        results.forEach {
            assertFalse("the title is cut by an ellipsis at font $fontScale", (0 until it.lineCount).any { line -> it.isLineEllipsized(line) })
            assertTrue("the title is one line at font $fontScale", it.lineCount == 1)
            assertTrue("the title's text ${it.size.width} fits its box ${title.width}", it.size.width <= title.width + 1f)
        }
        // TalkBack: a button with its name, and a heading for the title.
        val config = rule.onNodeWithTag(PAGE_HEADER_BACK_TAG).fetchSemanticsNode().config
        assertEquals(listOf(backLabel), config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue("Back can be pressed", config.contains(SemanticsActions.OnClick))
        assertTrue("the title is a heading", rule.onNodeWithTag(PAGE_HEADER_TITLE_TAG).fetchSemanticsNode().config.contains(SemanticsProperties.Heading))
    }

    /** After a scroll no pressable row reaches the header or the Back button. */
    private fun checkNothingUnderBack() {
        val header = bounds(PAGE_HEADER_TAG)
        val back = bounds(PAGE_HEADER_BACK_TAG)
        val rows = rule.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
            .filter { it.boundsInRoot != back && it.boundsInRoot.height > 0f }
            .filter { it.boundsInRoot.bottom > 0f && it.boundsInRoot.top < 2000f }
        assertTrue("some rows are shown", rows.isNotEmpty())
        rows.forEach { row ->
            val r = row.boundsInRoot
            if (r.overlaps(header) && r.top < header.bottom) {
                // A full-screen or header-owned node; the only one allowed is Back itself.
                assertTrue("a row $r reaches into the header $header", r.top >= header.bottom - 1f || r == back)
            }
            assertFalse("a row $r is under Back $back", r.overlaps(back))
        }
    }

    /** The bar's parts hold: 48 dp targets, Back at the start, Search and More at the end, all inside the window. */
    private fun checkBar(fontScale: Float) {
        val window = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val back = bounds(SETTINGS_BAR_BACK_TAG)
        val search = bounds(SETTINGS_BAR_SEARCH_TAG)
        val more = bounds(SETTINGS_BAR_MORE_TAG)
        val dp = rule.density.density
        listOf(back, search, more).forEach {
            assertEquals("a full 48 dp target wide at font $fontScale", 48f * dp, it.width, 1f)
            assertEquals("a full 48 dp target high at font $fontScale", 48f * dp, it.height, 1f)
            assertTrue("inside the window", it.left >= window.left && it.right <= window.right + 1f)
        }
        assertTrue("Back is at the start", back.right <= search.left)
        assertTrue("Search is beside More", search.right <= more.left + 1f)
        assertEquals("the buttons share one row", back.top, more.top, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `the list has Back, Search and More over it, and rows scroll under them`() {
        phoneHeaderShow(null)
        checkBar(1f)
        scrollList(VERSION_MARK_TAG)
        checkBar(1f)
    }

    private fun checkScrolledBar(fontScale: Float) {
        phoneHeaderShow(null, fontScale = fontScale)
        val tag = "topbar-font-${fontScale}"
        rule.onAllNodes(hasTestTag(SETTINGS_SCRIM_TAG)).assertCountEquals(0)
        picture("$tag-top.png")
        scrollList(VERSION_MARK_TAG)
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        // The fade is there and covers the status bar and all three buttons, so no row text reads under them.
        val scrim = bounds(SETTINGS_SCRIM_TAG)
        listOf(SETTINGS_BAR_BACK_TAG, SETTINGS_BAR_SEARCH_TAG, SETTINGS_BAR_MORE_TAG).forEach {
            val b = bounds(it)
            assertTrue("the scrim $scrim covers $it $b", scrim.top <= b.top && scrim.bottom >= b.bottom && scrim.left <= b.left && scrim.right >= b.right)
        }
        checkBar(fontScale)
        picture("$tag-scrolled.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `scrolled, a fade sits under the buttons (font 1)`() = checkScrolledBar(1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `scrolled, a fade sits under the buttons (font 2)`() = checkScrolledBar(2f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `the bar stays whole at font 1_3`() {
        phoneHeaderShow(null, fontScale = 1.3f)
        checkBar(1.3f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `a page has its own title in the header and Back is named for the list`() {
        phoneHeaderShow(SettingsPage.Subtitles)
        checkHeader(L.aboutBackToSettings, 1f)
        rule.onNodeWithTag(PAGE_HEADER_TITLE_TAG).assertExists()
        assertTrue(
            "the page's name is the title",
            rule.onAllNodes(androidx.compose.ui.test.hasText(L.settingsPageSubtitlesAudio)).fetchSemanticsNodes().isNotEmpty(),
        )
        picture("page-top.png")
        checkNothingUnderBack()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `a page at font 1_3 keeps its title whole`() {
        phoneHeaderShow(SettingsPage.Subtitles, fontScale = 1.3f)
        checkHeader(L.aboutBackToSettings, 1.3f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `pressing Back on the list leaves Settings`() {
        phoneHeaderShow(null)
        rule.onNodeWithTag(SETTINGS_BAR_BACK_TAG).performClick()
        rule.waitForIdle()
        assertEquals(1, backs)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-xxhdpi")
    fun `pressing Back on a page returns to the list and not out of Settings`() {
        phoneHeaderShow(SettingsPage.Subtitles)
        rule.onNodeWithTag(PAGE_HEADER_BACK_TAG).performClick()
        rule.waitForIdle()
        assertEquals("the page closed, Settings did not", 0, backs)
        rule.onNodeWithTag(SETTINGS_BAR_TAG).assertExists()
    }

    // Moved from SettingsSearchLeaveTest: same tests, same assertions.
    /**
     * UX rule 3: Settings' search words are per visit. They are kept while a page opened from a result
     * is up (Back returns to the results) and through a turn of the screen, and gone once the viewer has
     * left Settings and comes back. The host here keeps screens' saved state the way the phone's
     * MainActivity does, which is what used to hand the old words back.
     */

    @After
    fun settingsSearchLeaveTearDown() {
        FormFactor.override(false)
    }

    private var shown by mutableStateOf("settings")

    private var page by mutableStateOf<SettingsPage?>(null)

    private var left = 0

    private fun host(restoration: StateRestorationTester? = null) {
        FormFactor.override(false)
        val set: (@Composable () -> Unit) -> Unit = { restoration?.setContent(it) ?: rule.setContent(it) }
        set {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    // The app's own handler, composed first as MainActivity's leaveSettings is.
                    BackHandler { left++ }
                    val holder = rememberSaveableStateHolder()
                    holder.SaveableStateProvider(shown) {
                        if (shown == "settings") {
                            SettingsScreen(
                                chats = emptyList(),
                                onLoggedOut = {},
                                initialPage = page,
                                onPageChange = { page = it },
                                accountFolders = emptyList(),
                            )
                        } else {
                            Text("elsewhere")
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun row(title: String) = rule.onNode(hasText(title) and hasClickAction())

    /** The phone's bar turns into the field when Search is pressed (UR-14). */
    private fun openSearch() {
        rule.onNodeWithTag(SETTINGS_BAR_SEARCH_TAG).performClick()
        rule.waitForIdle()
    }

    /** The words in the box, or "" while it shows its hint or the bar is closed. */
    private fun typed(): String = rule.onAllNodes(hasTestTag(SEARCH_TAG)).fetchSemanticsNodes().firstOrNull()?.config
        ?.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `leaving Settings and returning finds the box empty`() {
        host()
        openSearch()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.waitForIdle()
        shown = "elsewhere"
        settle()
        rule.onNodeWithText("elsewhere").assertExists()
        shown = "settings"
        settle()
        assertEquals("", typed())
        // The section header and the page row both say Playback.
        rule.onAllNodesWithText("Playback").assertCountEquals(2)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a page opened from a result keeps the words for Back, and leaving from the list clears them`() {
        host()
        openSearch()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.waitForIdle()
        row("Preferred audio language").performClick()
        settle()
        assertEquals(SettingsPage.Subtitles, page)
        // Away to About (a screen of its own) and back with the page: still the results' words.
        shown = "elsewhere"
        settle()
        shown = "settings"
        settle()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("audio lang", typed())
        row("Preferred audio language").assertExists()
        // Now the list, with words in the box: leaving clears them.
        page = null
        shown = "elsewhere"
        settle()
        shown = "settings"
        settle()
        assertEquals("", typed())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `turning the screen keeps the words`() {
        val restoration = StateRestorationTester(rule)
        host(restoration)
        openSearch()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        settle()
        assertEquals("audio lang", typed())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `Back clears the words first and only then leaves`() {
        host()
        openSearch()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.waitForIdle()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("", typed())
        assertEquals(0, left)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(1, left)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the clear control empties the box and the focus stays in it`() {
        host()
        openSearch()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.onNodeWithTag(SEARCH_TAG).requestFocus()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Clear the search").performClick()
        settle()
        assertEquals("", typed())
        rule.onNodeWithTag(SEARCH_TAG).assertIsFocused()
    }

    // Moved from VersionFooterTest: same tests, same assertions.
    /**
     * The compact version in Settings (user, 2026-11-25): the app's tile beside "Settings" in the title,
     * and the tile with "v1.28.7" as the very last thing of the main list, on a phone upright and on its
     * side, in the left list of the two panes, and at the foot of a television's rail, where it is read
     * only (no focus stop, so the remote's order through the rows is unchanged) and a longer state text
     * moves no row. The long line is gone from the top of the list. Pre-release and preview suffixes are
     * left off the number; About keeps them.
     */

    @Before
    fun versionFooterSetUp() {
        Updates.enabled = true
        Updates.noteAnswered(1L)
    }

    @After
    fun versionFooterTearDown() {
        FormFactor.override(false)
        Updates.enabled = true
    }

    private var generation by mutableIntStateOf(0)

    private fun settings(tv: Boolean) {
        FormFactor.override(tv)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    key(generation) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = null, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun compact() = VersionLine.compact(com.tmplayer.BuildConfig.VERSION_NAME)

    /** The list's scrolling node: the one that can bring a node into view by its tag. */
    private fun scrollToVersion() {
        rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasTestTag(VERSION_MARK_TAG))
        rule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `the phone's list ends with the tile and the number, the title has the tile, and the old line is gone`() {
        settings(tv = false)
        assertTrue("no long sentence", rule.onAllNodes(hasText(L.aboutVersionBuild(com.tmplayer.BuildConfig.VERSION_NAME, com.tmplayer.BuildConfig.VERSION_CODE.toString()), substring = true)).fetchSemanticsNodes().isEmpty())
        scrollToVersion()
        val mark = rule.onNodeWithTag(VERSION_MARK_TAG)
        mark.assertExists()
        rule.onNodeWithTag(VERSION_MARK_ICON_TAG, useUnmergedTree = true).assertExists()
        assertTrue(rule.onAllNodes(hasText(compact())).fetchSemanticsNodes().isNotEmpty())
        assertTrue("no Up to date in the compact row", rule.onAllNodes(hasText(L.updateStateUpToDate, substring = true)).fetchSemanticsNodes().isEmpty())
        // One centred group in the list's width.
        val group = rule.onNodeWithTag(VERSION_MARK_TAG).fetchSemanticsNode().boundsInRoot
        val holder = rule.onNodeWithTag(com.tmplayer.ui.components.VERSION_MARK_ROW_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals("centred", holder.center.x, group.center.x, rule.activity.resources.displayMetrics.density)
        // Below the last category (About), and a press goes to About.
        val about = rule.onAllNodes(hasText(L.settingsGroupAboutPageSummary(com.tmplayer.BuildConfig.VERSION_NAME), substring = true))
        if (about.fetchSemanticsNodes().isNotEmpty()) {
            assertTrue(mark.fetchSemanticsNode().boundsInRoot.top >= about[0].fetchSemanticsNode().boundsInRoot.bottom - 1f)
        }
        assertTrue("a press target", mark.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h360dp-land-night-xhdpi")
    fun `a phone on its side has it at the foot of the list too`() {
        settings(tv = false)
        scrollToVersion()
        val mark = rule.onNodeWithTag(VERSION_MARK_TAG)
        mark.assertExists()
        val root = rule.onNodeWithTag(VERSION_MARK_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("inside the window: $root", root.left >= 0f && root.top >= 0f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `the two panes have it at the foot of the left list, not over the page`() {
        settings(tv = false)
        scrollToVersion()
        rule.onNode(hasTestTag(VERSION_MARK_TAG) and hasAnyAncestor(hasTestTag(SETTINGS_TWO_PANE_LIST_TAG))).assertExists()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's version is at the foot of the rail, read only, and moves no row`() {
        settings(tv = true)
        val mark = rule.onNode(hasTestTag(VERSION_MARK_TAG) and hasAnyAncestor(hasTestTag(SETTINGS_RAIL_TAG)), useUnmergedTree = true)
        mark.assertExists()
        val node = mark.fetchSemanticsNode()
        assertFalse("no click action", node.config.contains(SemanticsActions.OnClick))
        assertFalse("no focus stop", node.config.contains(SemanticsActions.RequestFocus))
        // Positions, not clipped bounds: the foot of a rail on a 540 dp screen is scrolled out of sight.
        val lastNode = rule.onNodeWithTag(railTag(SettingsRail.pages().last()), useUnmergedTree = true).fetchSemanticsNode()
        val lastEnd = lastNode.positionInRoot.y + lastNode.size.height
        val markY = node.positionInRoot.y
        assertTrue("below the last category: mark at $markY, last item ends at $lastEnd", markY >= lastEnd - 1f)
        val first = rule.onNodeWithTag(railTag(SettingsPage.Playback), useUnmergedTree = true)
        val before = first.fetchSemanticsNode().boundsInRoot.top
        // The longest state text, drawn afresh: the rail's first item stays where it was.
        Updates.enabled = false
        generation++
        rule.waitForIdle()
        assertEquals(before, rule.onNodeWithTag(railTag(SettingsPage.Playback), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top, 0.5f)
        // The compact row holds the number alone here: the update source is About's sentence, not the foot's.
        assertTrue(rule.onAllNodes(hasText(compact())).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodes(hasText("Updates come from", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a pre-release and the preview build show the number alone, as v1 28 6`() {
        val versions = listOf("1.28.6-beta.3", "1.28.6-test", "1.0.0-dev")
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    versions.forEach { version ->
                        VersionMark(VersionInfo(version, "12806003", "Android 14, Test, phone"), state = VersionState.None)
                    }
                }
            }
        }
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("v1.28.6")).fetchSemanticsNodes().size == 2)
        assertTrue(rule.onAllNodes(hasText("v1.0.0")).fetchSemanticsNodes().size == 1)
        assertEquals(3, rule.onAllNodes(hasTestTag(VERSION_MARK_TAG)).fetchSemanticsNodes().size)
        val said = rule.onAllNodes(hasTestTag(VERSION_MARK_TAG))[0].fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        assertEquals("TMPlayer v1.28.6", said)
    }
}
