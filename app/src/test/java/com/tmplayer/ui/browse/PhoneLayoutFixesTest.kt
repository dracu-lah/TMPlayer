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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.components.BigEmpty
import com.tmplayer.ui.components.BigError
import com.tmplayer.ui.components.LocalBottomChrome
import org.junit.Before
import org.junit.Assert.assertNotNull
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlinx.coroutines.runBlocking
import java.io.File
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.pageBackScale
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame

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

    @After
    fun groupAFixesTearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun chats(n: Int) = (1..n).map { ChatSummary(it.toLong(), "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel) }

    private fun list(
        count: Int,
        starMode: Boolean = false,
        byName: Boolean = false,
        onStar: (ChatSummary) -> Unit = {},
        onOpen: (ChatSummary) -> Unit = {},
        onDone: () -> Unit = {},
    ) {
        Motion.reduced = true
        FormFactor.override(false)
        val all = chats(count)
        val ordered = if (byName) all.reversed() else all
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = ordered,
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
    fun `the strip is not worth its place over a short list or a list whose first rows it repeats`() {
        assertFalse(jumpBackInShown(emptyList(), emptyList()))
        assertFalse(jumpBackInShown(chats(2), chats(2)))
        assertFalse("a strip of all eight chats over a list of eight says everything twice", jumpBackInShown(chats(8), chats(8).reversed()))
        assertFalse("repeating the first rows of a longer list says them twice", jumpBackInShown(chats(12), chats(12).take(8)))
        assertTrue(jumpBackInShown(chats(9).reversed(), chats(9).take(8)))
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
    fun `a long list sorted differently keeps its strip`() {
        list(12, byName = true)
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

    // Moved from LargeTextUnderBarTest: same tests, same assertions.
    /**
     * Large text under the phone's floating bar. Home's first-run card and the shared loading, empty
     * and failed pages scroll far enough to bring every line and button out from under the bar: with
     * iOS's large text an iPhone 14 showed the card's last line under the bar, on a page too short to
     * scroll (2026-11-15). An empty state inside a list row (Downloads) still draws, with no scroll of
     * its own to fail in a list. Pictures go to `build/device-test/review/`.
     */

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    // The page at rest: riseIn's lift and fade are an animation the test's clock does not always
    // play to its end. Stored as well as set: the app copies the stored choice into Motion.reduced
    // when it starts (App.kt), and that copy could land after a bare write and turn motion back on.
    @Before
    fun still() {
        runBlocking { settings.setEffects(com.tmplayer.data.Effects.Off) }
        Motion.reduced = true
        Snapshot.sendApplyNotifications()
    }

    @After
    fun largeTextUnderBarTearDown() {
        runBlocking { settings.setEffects(com.tmplayer.data.Effects.Full) }
        Motion.reduced = false
        FormFactor.override(false)
    }

    /** About what the floating bar keeps on an iPhone: the bar, its gap and the home indicator. */
    private val bar = 110.dp

    private val long = "Nothing has been played here yet. Forward a video to Saved Messages in Telegram, " +
        "then open Saved Messages here to watch it, or star a chat to give it a row of its own."

    private fun open(fontScale: Float, page: @Composable () -> Unit): ComponentActivity {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalBottomChrome provides bar,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize()) {
                        page()
                        // The floating bar's stand-in, where the real one draws.
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(bar)
                                .background(Color(0xCC2A4A6A))
                                .testTag(BAR),
                        )
                    }
                }
            }
        }
        idle()
        return activity
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }

    private fun nodes(activity: ComponentActivity): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(view: View) {
            if (view is ViewRootForTest) out += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return out
    }

    private fun words(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun draw(activity: ComponentActivity, out: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    /**
     * Checks that the page can scroll far enough to bring every line and every button out from
     * under the bar: what still sits under it must be within the scroll left to do. (The scroll
     * action itself animates, which the test's clock does not play.)
     */
    private fun assertAllAboveTheBar(activity: ComponentActivity, picture: String) {
        val all = nodes(activity)
        val barTop = all.first { it.config.getOrNull(SemanticsProperties.TestTag) == BAR }.boundsInRoot.top
        val range = all.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) }
        val left = range?.let { it.maxValue() - it.value() } ?: 0f
        val shown = all.filter { words(it).isNotEmpty() || it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertTrue("the page has words", shown.isNotEmpty())
        // Drawn first, so a failure leaves its picture.
        draw(activity, picture)
        for (node in shown) {
            val bottom = node.boundsInRoot.bottom - left
            assertTrue("${words(node)} ends at $bottom at the most, under the bar at $barTop", bottom <= barTop + 1f)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w390dp-h844dp-port-night-xhdpi")
    fun `Home's first-run card scrolls clear of the bar at double text`() {
        val activity = open(fontScale = 2f) { FirstVideoEmpty(onOpen = {}) }
        assertAllAboveTheBar(activity, "large-text-home-first-run.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w390dp-h844dp-port-night-xhdpi")
    fun `Home's first-run card at 1_3 text ends above the bar`() {
        val activity = open(fontScale = 1.3f) { FirstVideoEmpty(onOpen = {}) }
        assertAllAboveTheBar(activity, "large-text-home-first-run-13.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
    fun `an empty page with a button scrolls clear of the bar on a small phone at double text`() {
        val activity = open(fontScale = 2f) { BigEmpty(long, actionLabel = "Go to chats", onAction = {}) }
        assertAllAboveTheBar(activity, "large-text-empty-page.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
    fun `a failed page keeps Try again and Send logs clear of the bar on a small phone at double text`() {
        val activity = open(fontScale = 2f) { BigError(long, onRetry = {}) }
        assertAllAboveTheBar(activity, "large-text-failed-page.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w390dp-h844dp-port-night-xhdpi")
    fun `an empty state in a list row still draws, without a scroll of its own`() {
        val activity = open(fontScale = 1f) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    // As Downloads gives its empty sections a height of their own.
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 300.dp),
                        contentAlignment = Alignment.Center,
                        propagateMinConstraints = true,
                    ) { BigEmpty("Nothing downloading") }
                }
                item { Text("Recently played") }
            }
        }
        val all = nodes(activity)
        val empty = all.firstOrNull { "Nothing downloading" in words(it) }
        val next = all.firstOrNull { "Recently played" in words(it) }
        assertNotNull("the empty state drew", empty)
        assertNotNull("the row under it drew", next)
        val density = activity.resources.displayMetrics.density
        assertTrue("the row kept its height", next!!.boundsInRoot.top >= 300f * density - 1f)
        draw(activity, "large-text-empty-in-row.png")
    }

    private companion object {
        const val BAR = "floating-bar"
    }

    // Moved from PhonePolishTest: same tests, same assertions.
    /**
     * /** WP-44: Select all says how many it takes, the bar caption is 12 sp capped at 1.3, the page shrinks under a back gesture. */
     */

    @After
    fun phonePolishTearDown() {
        FormFactor.override(false)
    }

    private fun selectAllNodes(label: String): Int =
        rule.onAllNodesWithText(label).fetchSemanticsNodes().size +
            rule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().size

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun selectAllSaysHowManyAreShown() {
        FormFactor.override(false)
        rule.setContent {
            TMPlayerTheme { SelectionBar(count = 2, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp, shown = 300) }
        }
        rule.waitForIdle()
        assertTrue(selectAllNodes(L.gridSelectAllShown(300)) > 0)
        assertEquals("the plain words are not drawn beside it", 0, selectAllNodes(L.gridSelectAll))
    }

    /** A show's page is a dialog with no surface under the bar, where unstyled words came out black. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun theCountIsReadableOverAPageWithNoSurface() {
        FormFactor.override(false)
        var text = androidx.compose.ui.graphics.Color.Unspecified
        rule.setContent {
            TMPlayerTheme {
                text = com.tmplayer.ui.theme.Tone.text
                SelectionBar(count = 8, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp)
            }
        }
        rule.waitForIdle()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithText(L.gridSelectedCount(8)).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals(text, layouts.single().layoutInput.style.color)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun theTouchBarOffersMarkWatchedWithUnwatchedUnderTheDots() {
        FormFactor.override(false)
        val marks = mutableListOf<Boolean>()
        rule.setContent {
            TMPlayerTheme { SelectionBar(count = 40, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp, onMark = { marks += it }) }
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(L.gridMarkWatched).performClick()
        rule.onNodeWithContentDescription(L.commonMoreOptions).performClick()
        rule.onNodeWithText(L.gridMarkUnwatched).performClick()
        assertEquals(listOf(true, false), marks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun theMarkActionsWaitForSomethingTicked() {
        FormFactor.override(false)
        val marks = mutableListOf<Boolean>()
        rule.setContent {
            TMPlayerTheme { SelectionBar(count = 0, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp, onMark = { marks += it }) }
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(L.gridMarkWatched).assertIsNotEnabled()
        assertEquals("no dots with nothing ticked", 0, selectAllNodes(L.commonMoreOptions))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theTelevisionBarOffersMarkWatchedAndUnwatchedPills() {
        FormFactor.override(true)
        val marks = mutableListOf<Boolean>()
        rule.setContent {
            TMPlayerTheme { SelectionBar(count = 40, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp, onMark = { marks += it }) }
        }
        rule.waitForIdle()
        // Both are the heading's own pills (the shared focusable part), named and pressable.
        rule.onNodeWithText(L.gridMarkWatched).performClick()
        rule.onNodeWithText(L.gridMarkUnwatched).performClick()
        assertEquals(listOf(true, false), marks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun withoutACountItKeepsThePlainWords() {
        FormFactor.override(false)
        rule.setContent {
            TMPlayerTheme { SelectionBar(count = 2, onDownload = null, onSelectAll = {}, onCancel = {}, edge = 0.dp) }
        }
        rule.waitForIdle()
        assertTrue(selectAllNodes(L.gridSelectAll) > 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun theBarCaptionIsTwelveAndCappedAtOnePointThree() {
        assertEquals(12, BAR_CAPTION_SP)
        assertEquals(1.3f, BAR_CAPTION_MAX_SCALE, 0f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun thePageShrinksWithTheGestureUnlessMotionIsReduced() {
        val plain = Modifier
        assertSame("at rest nothing is added", plain, plain.pageBackScale(0f, reduced = false))
        assertSame("reduced motion keeps the page put", plain, plain.pageBackScale(0.8f, reduced = true))
        assertNotSame(plain, plain.pageBackScale(0.5f, reduced = false))
    }
}
