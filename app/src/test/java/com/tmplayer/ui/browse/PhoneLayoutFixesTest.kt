package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.LIBRARY_TILE_ICON
import com.tmplayer.ui.components.LIBRARY_TILE_LABEL
import com.tmplayer.ui.components.LIBRARY_TILE_TAG
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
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
import kotlin.math.abs
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary

/**
 * Two phone layout bugs from the real phone (user, 2026-11-25): on its side Home's "TMPlayer" sat
 * under the account's picture ("TMPl" then the avatar), and the account sheet's three library tiles
 * kept their content at the top over an empty foot when no tile had a count.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneLayoutFixesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val density get() = rule.activity.resources.displayMetrics.density

    // Landscape: the name and the picture ---------------------------------------------------------

    private fun corner(fontScale: Float) {
        FormFactor.override(false)
        Motion.reduced = true
        val nav = TouchNav(
            account = Account(name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0),
            favoriteCount = 0, downloadCount = 0, watchingCount = 0, watchedCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        val chrome = TouchChrome()
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        TouchNavHost(nav, chrome, "home") {
                            CompositionLocalProvider(LocalTouchPageKey provides "home") {
                                TouchPage(TouchPageSpec(current = TouchDestination.Home))
                                Box(Modifier.fillMaxSize()) { PhoneHomeCorner(start = 16.dp, under = 24.dp) }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun checkCorner(fontScale: Float) {
        corner(fontScale)
        val name = rule.onNode(hasContentDescription("TMPlayer", substring = true)).fetchSemanticsNode().boundsInRoot
        val avatar = rule.onNodeWithTag(ACCOUNT_BUTTON_TAG).fetchSemanticsNode().boundsInRoot
        val window = rule.onNode(androidx.compose.ui.test.isRoot()).fetchSemanticsNode().boundsInRoot
        assertFalse("the name $name and the picture $avatar must not meet", name.overlaps(avatar))
        assertTrue("the name is at the start, left of the middle: $name", name.right < window.width / 2f)
        assertTrue("the picture is at the end: $avatar", avatar.left > window.width / 2f)
        assertTrue("the name is whole on the screen: $name", name.left >= 0f && name.right <= window.width)
        val layout = rule.onAllNodes(hasText("TMPlayer"), useUnmergedTree = true).fetchSemanticsNodes().firstNotNullOfOrNull { node ->
            val out = ArrayList<TextLayoutResult>()
            val _ = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            out.firstOrNull()
        }
        // The name is measured at its own width: what it needs is what its box has (hasVisualOverflow
        // is always true for a text laid out unbounded, so it is not asked).
        if (layout != null) assertTrue("the name is not clipped", layout.multiParagraph.maxIntrinsicWidth <= name.width + 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-440dpi")
    fun `on its side the name is at the start and the picture at the end, never meeting`() = checkCorner(1f)

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-440dpi")
    fun `on its side at 1_3 and 2 times the font they still do not meet`() {
        checkCorner(1.3f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w640dp-h320dp-land-night-xhdpi")
    fun `a small phone on its side at twice the font`() = checkCorner(2f)

    // The account sheet's tiles --------------------------------------------------------------------

    private fun sheet(starred: Int, watching: Int, watched: Int) {
        FormFactor.override(false)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(FloatingTone.sheet)) {
                    AccountMenuContent(
                        account = Account(name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0),
                        profile = null,
                        name = "Asha Rao",
                        first = androidx.compose.ui.focus.FocusRequester(),
                        onRefresh = {},
                        favoriteCount = starred,
                        watchingCount = watching,
                        watchedCount = watched,
                        onFavourites = {}, onHistory = {}, onWatchLater = {}, onSettings = {}, onUpdate = {}, onAbout = {},
                        onSwitchProfile = null,
                        onSwitchOrAdd = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun tile(tag: String) = rule.onNodeWithTag("$LIBRARY_TILE_TAG-$tag", useUnmergedTree = true).fetchSemanticsNode()

    private fun checkTiles(withCounts: Boolean) {
        if (withCounts) sheet(7, 3, 12) else sheet(0, 0, 0)
        val tiles = listOf("favourites", "history", "watch-later").map { tile(it) }
        val heights = tiles.map { it.boundsInRoot.height }
        assertTrue("one tile height: $heights", heights.all { abs(it - heights.first()) < 1.5f })
        assertTrue("a 48 dp target at the least: $heights", heights.all { it >= 48f * density })
        assertTrue("one tile top: ${tiles.map { it.boundsInRoot.top }}", tiles.all { abs(it.boundsInRoot.top - tiles.first().boundsInRoot.top) < 1.5f })
        // The icons stand level at one top and the names on one line under them, whatever counts the
        // tiles carry: the counts hang under the name and only grow the tile downward.
        val tags = listOf("favourites", "history", "watch-later")
        fun part(tag: String, part: String) = rule.onNodeWithTag("$LIBRARY_TILE_TAG-$tag-$part", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val icons = tags.map { part(it, LIBRARY_TILE_ICON) }
        val labels = tags.map { part(it, LIBRARY_TILE_LABEL) }
        assertTrue("icons at one top: ${icons.map { it.top }}", icons.all { abs(it.top - icons.first().top) < 1.5f })
        assertTrue("names at one top: ${labels.map { it.top }}", labels.all { abs(it.top - labels.first().top) < 1.5f })
        tiles.forEachIndexed { i, node ->
            val box = node.boundsInRoot
            // The icon starts one padding (12 dp) under the tile's top, and the name hangs under it.
            assertEquals("icon top padding in tile $i", 12f * density, icons[i].top - box.top, 2f)
            assertTrue("the name is under the icon in tile $i", labels[i].top >= icons[i].bottom - 1.5f)
            if (!withCounts) {
                // With no count the least height is padding, icon and one name line: no empty foot.
                val below = box.bottom - labels[i].bottom
                assertEquals("no empty foot in tile $i: ${below}px under the name", 12f * density, below, 3f * density)
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-440dpi")
    fun `with no counts the three tiles stand level with their icons and names on one line`() = checkTiles(withCounts = false)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-440dpi")
    fun `with counts on two tiles the three are still one height with icons and names level`() = checkTiles(withCounts = true)

    // Moved from GroupAFixesTest: same tests, same assertions.
    /**
     * Raju's group A on the phone (4.2, 4.4): the "Jump back in" strip only over a list longer than
     * itself, and the star mode Home's "Choose favourites" opens on the chat list.
     */

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val groupAFixesDrain = DrainMainLooperRule()

    @After
    fun groupAFixesTearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun chats(n: Int) = (1..n).map { ChatSummary(it.toLong(), "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel) }

    private fun list(
        count: Int,
        starMode: Boolean = false,
        onStar: (ChatSummary) -> Unit = {},
        onOpen: (ChatSummary) -> Unit = {},
        onDone: () -> Unit = {},

    ) {
        Motion.reduced = true
        FormFactor.override(false)
        val all = chats(count)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = all,
                        favorites = emptySet(),
                        recentChats = all.take(8),
                        insets = TouchInsets,
                        autoFocus = false,
                        onOpenChat = onOpen,
                        onHold = {},
                        launchChatId = 0,
                        starMode = starMode,
                        onStar = onStar,
                        onStarDone = onDone,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun listed(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `the strip is not worth its place over a short list`() {
        assertFalse(jumpBackInShown(0))
        assertFalse(jumpBackInShown(2))
        assertFalse("a strip of all eight chats over a list of eight says everything twice", jumpBackInShown(8))
        assertTrue(jumpBackInShown(9))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `two chats show no Jump back in strip and each chat once`() {
        list(2)
        rule.onNodeWithText("Jump back in").assertDoesNotExist()
        assertEquals("Chat 1 is listed once", 1, listed("Chat 1"))
        rule.onNodeWithText("Chat 2").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `a long list keeps its strip`() {
        list(12)
        rule.onNodeWithText("Jump back in").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `in star mode a tap stars the chat instead of opening it, under a line with Done`() {
        val starred = mutableListOf<Long>()
        val opened = mutableListOf<Long>()
        var done = 0
        list(3, starMode = true, onStar = { starred += it.id }, onOpen = { opened += it.id }, onDone = { done++ })
        rule.onNodeWithText("Tap a chat to star it. Tap it again to take the star off.").assertIsDisplayed()
        rule.onNodeWithText("Chat 2").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2L), starred)
        assertTrue("a tap in star mode never opens the chat", opened.isEmpty())
        rule.onNodeWithText("Done").performClick()
        assertEquals(1, done)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `the favourites card on the phone has a button and short words, the television's has none`() {
        Motion.reduced = true
        FormFactor.override(false)
        var chose = 0
        rule.setContent {
            TMPlayerTheme {
                androidx.compose.foundation.layout.Column {
                    FavouritesHintCard(
                        "Star a chat to get a row of its videos here.",
                        start = 16.dp, end = 16.dp, buttonLabel = "Choose favourites", onChoose = { chose++ },
                    )
                    FavouritesHintCard("Hold OK on a chat", start = 16.dp, end = 16.dp)
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Star a chat to get a row of its videos here.").assertIsDisplayed()
        assertEquals("one button, on the card that was given a way to act", 1, listed("Choose favourites"))
        rule.onNodeWithText("Choose favourites").performClick()
        assertEquals(1, chose)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun `out of star mode a tap opens the chat and there is no line`() {
        val starred = mutableListOf<Long>()
        val opened = mutableListOf<Long>()
        list(3, onStar = { starred += it.id }, onOpen = { opened += it.id })
        rule.onNodeWithText("Tap a chat to star it. Tap it again to take the star off.").assertDoesNotExist()
        rule.onNodeWithText("Chat 2").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2L), opened)
        assertTrue(starred.isEmpty())
    }
}
