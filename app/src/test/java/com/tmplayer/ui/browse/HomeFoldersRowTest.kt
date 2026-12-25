package com.tmplayer.ui.browse

import com.tmplayer.i18n.L
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.data.Effects
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A television's My channels and Folders tiles: they grow with no outline and are never cut at a row's end. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeFoldersRowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        HomeFolderReturn.opened = null
        HomeFolderReturn.landing = null
        HomeChannelReturn.landing = null
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun channel(n: Int) = ChatSummary(n.toLong(), "Channel $n", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    private val folders = listOf(ChatFolderSummary(1, "🎬 Clips"), ChatFolderSummary(2, "Work")) +
        (3..14).map { ChatFolderSummary(it, "Folder $it") }

    private val opened = ArrayList<Int>()

    private var homeUp by mutableStateOf(true)

    private fun show(rtl: Boolean = false, rows: List<HomeRow> = listOf(HomeRow.MyChannels((1..3).map(::channel)), HomeRow.Folders(folders))) {
        FormFactor.override(true)
        val root = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        if (homeUp) HomePane(
                            rows = rows,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            art = emptyMap(),
                            chatTitle = { "" },
                            start = 48.dp, end = 48.dp, bottom = 0.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = { homeUp = false },
                            onOpenFolder = { opened.add(it) },
                            carouselOn = false,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(800)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    /** Home opens with the remote already on its first tile: no key is spent waking it. */
    private fun wake() = assertFocused("Channel 1")

    private fun tile(name: String): SemanticsNode = rule.onNode(hasClickAction() and hasText(name)).fetchSemanticsNode()

    private fun assertFocused(name: String) {
        val focused = rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        assertTrue("expected $name focused, got $focused", rule.onAllNodes(isFocused() and hasText(name)).fetchSemanticsNodes().isNotEmpty())
    }

    /** How wide [name]'s tile is drawn, over how wide it is laid out; a cut tile reads as smaller. */
    private fun growth(name: String): Float = tile(name).let { it.boundsInRoot.width / it.size.width }

    private fun style(name: String): androidx.compose.ui.text.TextStyle {
        val out = ArrayList<TextLayoutResult>()
        val node = rule.onNode(hasText(name), useUnmergedTree = true).fetchSemanticsNode()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(out)
        return out.first().layoutInput.style
    }

    @Test
    fun theFocusedTileGrows_andItsNameAloneIsBoldAndFullInk() {
        show()
        wake()
        press(Key.DirectionDown)
        assertFocused("Clips")
        assertEquals(Motion.TileGrow, growth("Clips"), 0.01f)
        assertEquals(1f, growth("Work"), 0.001f)
        assertEquals(FontWeight.Bold, style("Clips").fontWeight)
        assertTrue(style("Work").fontWeight != FontWeight.Bold)
        assertTrue(style("Work").color != style("Clips").color)
        press(Key.DirectionCenter)
        assertEquals(listOf(1), opened)
    }

    @Test
    fun withMotionOff_theFocusedTileStandsGrown() {
        Motion.reduced = true
        show()
        wake()
        press(Key.DirectionDown)
        assertEquals(Motion.TileGrow, growth("Clips"), 0.01f)
    }

    /** SB-1: focus growth is not the press, so Subtle keeps it. */
    @Test
    fun atSubtleTheFocusedTileStillGrows() {
        Motion.level = Effects.Subtle
        show()
        wake()
        press(Key.DirectionDown)
        assertEquals(Motion.TileGrow, growth("Clips"), 0.01f)
        assertEquals(1f, growth("Work"), 0.001f)
    }

    @Test
    fun aChannelTileGrowsToo() {
        show()
        wake()
        assertEquals(Motion.TileGrow, growth("Channel 1"), 0.01f)
    }

    private fun notCutAtEitherEnd(rtl: Boolean) {
        show(rtl)
        wake()
        press(Key.DirectionDown)
        repeat(3) { press(if (rtl) Key.DirectionRight else Key.DirectionLeft) }
        assertFocused("Clips")
        assertEquals("first", Motion.TileGrow, growth("Clips"), 0.01f)
        repeat(folders.size - 1) { press(if (rtl) Key.DirectionLeft else Key.DirectionRight) }
        assertFocused("Folder 14")
        assertEquals("last", Motion.TileGrow, growth("Folder 14"), 0.01f)
        val bounds = tile("Folder 14").boundsInRoot
        val width = rule.onRoot().fetchSemanticsNode().size.width
        assertTrue("on screen: $bounds of $width", bounds.left > 0f && bounds.right < width)
    }

    @Test
    fun theGrownTileIsWholeAtBothEnds() = notCutAtEitherEnd(rtl = false)

    @Test
    fun theGrownTileIsWholeAtBothEnds_rightToLeft() = notCutAtEitherEnd(rtl = true)

    @Test
    fun backFromAFolder_theRemoteIsOnItsTile() {
        HomeFolderReturn.opened = 9
        HomeFolderReturn.back()
        show()
        assertFocused("Folder 9")
        assertNull(HomeFolderReturn.landing)
    }

    @Test
    fun aFolderGoneMeanwhile_homeOpensAtItsTop() {
        HomeFolderReturn.opened = 99
        HomeFolderReturn.back()
        show()
        assertNull(HomeFolderReturn.landing)
        assertTrue(rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun backFromAChannel_theRemoteIsOnItsTile() {
        show(rows = listOf(HomeRow.Folders(folders), HomeRow.MyChannels((1..14).map(::channel))))
        press(Key.DirectionDown)
        repeat(8) { press(Key.DirectionRight) }
        assertFocused("Channel 9")
        press(Key.DirectionCenter)
        homeUp = true
        settle()
        assertFocused("Channel 9")
        assertNull(HomeChannelReturn.landing)
    }

    @Test
    fun backFromAChatRowsSeeAll_theRemoteIsOnThatTile() {
        val entries = (1..9).map { i ->
            ShelfEntry.File(
                MediaItem(
                    chatId = 7, messageId = i.toLong(), fileId = i, title = "Clip $i", sizeBytes = 900_000_000L, durationSec = 600,
                    mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - i,
                ),
            )
        }
        show(rows = listOf(HomeRow.Folders(folders), HomeRow.Chat(7, "Family", entries, loaded = true, complete = false)))
        press(Key.DirectionDown)
        repeat(entries.size) { press(Key.DirectionRight) }
        fun onSeeAll() = rule.onAllNodes(isFocused() and hasText(L.homeSeeAll) and hasText("Family")).fetchSemanticsNodes().size
        fun held() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        assertEquals("Right past the last video, got ${held()}", 1, onSeeAll())
        press(Key.DirectionCenter)
        homeUp = true
        settle()
        assertEquals("back on See all, got ${held()}", 1, onSeeAll())
    }

    /** P7: a Home that starts with channels has its first tile under the remote with no key pressed. */
    @Test
    fun theFirstTileHasTheRemoteBeforeAnyKey() {
        show()
        assertFocused("Channel 1")
    }
}
