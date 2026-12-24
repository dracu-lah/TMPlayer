package com.tmplayer.ui.browse

import kotlin.math.abs
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatKind
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.hasText
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.online.KnownMedia
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The television's search at its edges, hosted as BrowseScreen hosts it (under the top bar, clipped at
 * the end margin): a focused card in the right part is drawn whole, and the results' foot fades only
 * while more follows (user, Mi TV, 2026-12-23). Pictures go to `build/device-test/review/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSearchEdgesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var focused: LayoutCoordinates? = null
    private var pageColour = Color.Unspecified

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        KnownMedia.clear()
    }

    private fun video(id: Long, name: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1000 - id).toInt(), fileName = name,
    )

    private val groups = WORDS.mapIndexed { i, word -> ResultGroup("g$i", listOf(video(i + 1L, "Night.Harbour.$word.mkv"))) }

    @OptIn(ExperimentalFoundationApi::class)
    private fun open(text: String, state: GlobalSearchState, fontScale: Float = 1f, rtl: Boolean = false, chats: List<ChatSummary> = emptyList()) {
        FormFactor.override(true)
        // The grown size stands at once: what is measured is where it ends.
        rule.setContent {
            TMPlayerTheme {
                pageColour = Tone.background
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background).onFocusedBoundsChanged { focused = it }) {
                        Column(Modifier.fillMaxSize().padding(top = TV_BAR_HEIGHT, end = Tv.SafeH).clipToBounds()) {
                            TvSearchScreen(
                                state = state, text = text, onText = {}, onSubmit = {}, chats = chats,
                                favourites = emptySet(), recentSearches = emptyList(), suggestions = emptyList(),
                                progress = { null }, onOpenChat = {}, onOpenGroup = {}, onFilters = {}, onSort = {},
                                onLoadMore = {}, onRetry = {},
                            )
                        }
                    }
                }
            }
        }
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

    private fun card(index: Int) = SemanticsMatcher("card $index") { node ->
        val title = GlobalSearch.titleOf(groups[index])
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == title || it.startsWith("$title, ") }
    }

    private fun focus(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
    }

    private fun save(name: String) {
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun drawnAndShown(): Pair<Rect, Rect> {
        val at = checkNotNull(focused?.takeIf { it.isAttached }) { "something holds the remote" }
        val root = at.findRootCoordinates()
        return root.localBoundingBoxOf(at, clipBounds = false) to root.localBoundingBoxOf(at, clipBounds = true)
    }

    private fun assertDrawnWhole(what: String) {
        val (drawn, shown) = drawnAndShown()
        assertTrue(
            "$what is cut: drawn $drawn, shown $shown",
            shown.left - drawn.left < 0.5f && shown.top - drawn.top < 0.5f &&
                drawn.right - shown.right < 0.5f && drawn.bottom - shown.bottom < 0.5f,
        )
    }

    private fun resultsState() = GlobalSearchState(query = GlobalSearch.parse("harbour"), groups = groups, endReached = true)

    private fun walk(prefix: String, fontScale: Float = 1f, rtl: Boolean = false) {
        open("harbour", resultsState(), fontScale, rtl)
        save("$prefix-results.png")
        // The right column of the second row, then of the last.
        rule.onNodeWithTag("search-results").performScrollToIndex(3)
        rule.waitForIdle()
        focus(card(3))
        save("$prefix-right.png")
        assertDrawnWhole("a right column card")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun results() = walk("search-edges-1080")

    private fun idleRows(rtl: Boolean = false, chats: List<ChatSummary> = emptyList()) {
        KnownMedia.clear()
        KnownMedia.note(groups.map { it.lead })
        open("", GlobalSearchState(), rtl = rtl, chats = chats)
        save("search-edges-idle.png")
        val first = rule.onAllNodes(card(0))[0]
        first.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        save("search-edges-idle-first.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun idle() {
        idleRows()
        assertDrawnWhole("the first card of an idle row")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun resultsRightToLeft() = walk("search-edges-rtl", rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun resultsLargeFont() = walk("search-edges-large", fontScale = 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun idleRightToLeft() {
        idleRows(rtl = true)
        assertDrawnWhole("the first card of an idle row, right to left")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun firstChatCard() {
        val chats = listOf(ChatSummary(id = 7L, title = "Film Club", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel))
        idleRows(chats = chats)
        focus(hasText("Film Club"))
        save("search-edges-chat.png")
        assertDrawnWhole("the first chat card")
    }

    private fun toTheLastRow() {
        open("harbour", resultsState())
        rule.onNodeWithTag("search-results").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        rule.waitForIdle()
        focus(card(groups.lastIndex))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun downOnTheLastRowStays() {
        toTheLastRow()
        rule.onNode(card(groups.lastIndex)).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNode(card(groups.lastIndex)).assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theLastRowsGrownCardStandsOverTheStrip() {
        toTheLastRow()
        save("search-strip-last-row.png")
        val strip = rule.onNodeWithTag(SEARCH_STRIP_TAG).fetchSemanticsNode().boundsInRoot
        val drawn = drawnAndShown().first
        assertTrue("the grown card ($drawn) runs under the strip ($strip)", drawn.bottom <= strip.top + 0.5f)
    }

    /** The last line of the results' list, as the page's colour is off it. */
    private fun footOff(): Float = lineOff(foot = true)

    /** The first or last line of the results' list, as the page's colour is off it. */
    private fun lineOff(foot: Boolean): Float {
        val pixels = rule.onNodeWithTag("search-results").captureToImage().toPixelMap()
        val ground = pageColour
        var worst = 0f
        for (x in 0 until pixels.width) {
            val at = pixels[x, if (foot) pixels.height - 1 else 0]
            worst = maxOf(worst, abs(at.red - ground.red), abs(at.green - ground.green), abs(at.blue - ground.blue))
        }
        return worst
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theFootFadesWhileMoreFollows() {
        open("harbour", resultsState())
        save("search-edges-foot.png")
        assertTrue("the foot is cut hard, off the page's colour by ${footOff()}", footOff() < 0.04f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theTopFadesOnceScrolled_andTheFocusedItemStandsUnderTheFade() {
        open("harbour", resultsState())
        // Far enough that something is cut by the list's top edge.
        rule.onNodeWithTag("search-results").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 150f) }
        rule.waitForIdle()
        save("search-edges-top.png")
        assertTrue("the top is cut hard, off the page's colour by ${lineOff(foot = false)}", lineOff(foot = false) < 0.04f)
        focus(card(1))
        save("search-edges-top-focus.png")
        assertDrawnWhole("the focused card")
        val list = rule.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
        val clear = drawnAndShown().first.top - list.top
        val fade = with(rule.density) { 16.dp.toPx() }
        assertTrue("the focused card is $clear px under the list's top, the fade is $fade", clear >= fade - 0.5f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theResultsRunToTheSafeEdge_andTheStripComesOnlyWithAFocusedCard() {
        open("harbour", resultsState())
        fun list() = rule.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
        fun strips() = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(SEARCH_STRIP_TAG)).fetchSemanticsNodes()
        val root = rule.onAllNodes(isRoot())[0].fetchSemanticsNode().boundsInRoot
        val resting = list()
        save("search-strip-none.png")
        assertTrue("no strip with no card focused", strips().isEmpty())
        assertEquals("the results run to the safe edge", root.bottom - with(rule.density) { Tv.SafeV.toPx() }, resting.bottom, 1.5f)
        rule.onNodeWithTag("search-results").performScrollToIndex(3)
        rule.waitForIdle()
        focus(card(3))
        save("search-strip-focused.png")
        assertEquals("the list did not change size", resting, list())
        val strip = strips().single().boundsInRoot
        val drawn = drawnAndShown().first
        assertTrue("the card ($drawn) stands above the strip ($strip)", drawn.bottom <= strip.top + 0.5f)
        rule.onNodeWithTag("search-results").performScrollToIndex(0)
        rule.waitForIdle()
        focus(androidx.compose.ui.test.hasTestTag("search-kind-All"))
        assertTrue("the strip goes with the focus", strips().isEmpty())
    }
}

private val WORDS = listOf(
    "Amber", "Bridge", "Cedar", "Delta", "Ember", "Falcon", "Garnet", "Hazel", "Indigo", "Juniper", "Kestrel", "Lantern",
    "Meadow", "Nickel",
)
