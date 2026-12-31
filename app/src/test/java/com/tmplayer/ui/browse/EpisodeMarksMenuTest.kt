package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.ShowMarks
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * HX108: an episode's menu on the show's page, with the remote (a held OK, then Down and OK, no
 * touch) and with a finger (a long press). The remote's menu asks before it marks and says how many
 * episodes; the finger's marks at once and leaves the Undo line to the host.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class EpisodeMarksMenuTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var metadata: OnlineMetadata? = null

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        OnlineMetadata.current = metadata
    }

    private var nextId = 1L

    private fun video(name: String, saveable: Boolean = true): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 400_000_000,
            durationSec = 2600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name, canBeSaved = saveable,
        )
    }

    private fun show(saveable: Boolean = true): Series =
        SeriesShelf.arrange((1..6).map { video("Harbour.Notes.S01E0$it.mkv", saveable) }).filterIsInstance<ShelfEntry.Show>().single().series

    private val marked = mutableListOf<ShowMarks.Choice>()
    private val more = mutableListOf<MediaItem>()

    private val requests = mutableListOf<SeasonDownloadRequest>()

    private fun open(touch: Boolean, downloads: Boolean = false, saveable: Boolean = true) {
        FormFactor.override(!touch)
        Motion.reduced = true
        metadata = OnlineMetadata.current
        OnlineMetadata.current = null
        val series = show(saveable)
        val actions = ShowActions(onMark = { marked += it }, chatTitle = "Shows")
        rule.setContent {
            TmMaterialTheme(dark = true) {
                androidx.compose.runtime.CompositionLocalProvider(LocalMenuCardInline provides true) {
                SeriesPanel(
                    series = series,
                    watch = SeriesWatch(point = { null }, finished = { false }),
                    onPlay = {},
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 27.dp),
                    onLongClick = if (touch) ({ more += it }) else null,
                    showActions = actions,
                    onDownload = if (downloads) ({ requests += it }) else null,
                )
                }
            }
        }
        if (!touch) remoteMode()
        // The page holds its first frame up to 200 ms for the caches (rememberFirstPaint).
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    /** Every window out of touch mode, the newest one holding focus, as under a remote. */
    private fun remoteMode() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    /** The menu's first line asks for focus a few frames in ([MenuCard]); the clock is moved past them. */
    private fun settleMenu() {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun episodeThree() = rule.onAllNodes(hasText("S1 E3", substring = true))[0]

    /** The remote's way: Play first, Down to the seasons, the next Down on the up-next episode, then one episode a press. */
    private fun remoteToEpisodeThree() {
        rule.onAllNodes(hasText("Play ", substring = true) and androidx.compose.ui.test.hasClickAction())[0].requestFocus()
        rule.waitForIdle()
        // Every stop on the way is named, so a new or a dead one shows as itself and not as a wrong episode.
        for (stop in listOf("Season 1", "S1 E1", "S1 E2", "S1 E3")) {
            press(Key.DirectionDown)
            val here = focusedTexts()
            assertTrue("the remote is on $stop: $here", here.any { it.contains(stop) })
        }
    }

    private fun focusedTexts(): List<String> = generateSequence(listOf(rule.onNode(isFocused()).fetchSemanticsNode())) { level ->
        level.flatMap { it.children }.takeIf { it.isNotEmpty() }
    }.flatten().flatMap { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { t -> t.text } }.toList()

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** Holds OK: the key down, then its repeat, which the card reads as a hold (a D-pad hold has no long click). */
    private fun holdOk() {
        val code = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        val at = android.os.SystemClock.uptimeMillis()
        rule.activity.dispatchKeyEvent(android.view.KeyEvent(at, at, android.view.KeyEvent.ACTION_DOWN, code, 0))
        rule.activity.dispatchKeyEvent(android.view.KeyEvent(at, at + 600, android.view.KeyEvent.ACTION_DOWN, code, 1))
        rule.activity.dispatchKeyEvent(android.view.KeyEvent(at, at + 700, android.view.KeyEvent.ACTION_UP, code, 0))
        settleMenu()
    }

    @Test
    fun `a held OK on an episode opens its menu with the first line focused, Down reaches the second, OK asks before marking`() {
        open(touch = false)
        remoteToEpisodeThree()
        rule.waitForIdle()
        holdOk()
        rule.onNode(hasText(L.seriesMarkThrough)).assertExists()
        rule.onNode(hasText(L.seriesMarkFollowing)).assertExists()
        // Each line says how many episodes it changes.
        rule.onAllNodes(hasText(L.messages.seriesEpisodesCount(3))).assertCountEquals(2)
        // The remote lands on the first line, Down reaches the second, Up comes back.
        rule.onNode(isFocused() and hasText(L.seriesMarkThrough)).assertExists()
        press(Key.DirectionDown)
        rule.onNode(isFocused() and hasText(L.seriesMarkFollowing)).assertExists()
        press(Key.DirectionUp)
        rule.onNode(isFocused() and hasText(L.seriesMarkThrough)).assertExists()

        // OK on a line asks first, with the count, and marks nothing yet.
        press(Key.DirectionCenter)
        settleMenu()
        rule.onNode(hasText(L.messages.seriesMarkAsk(3))).assertExists()
        assertTrue("nothing marked before the answer: $marked", marked.isEmpty())
        // The first line of the question is the answer, and it takes the remote.
        rule.onNode(isFocused() and hasText(L.gridMarkWatched)).assertExists()
        press(Key.DirectionCenter)
        assertEquals(listOf(ShowMarks.Scope.Through to 3), marked.map { it.scope to it.count })
        assertEquals(3, marked.single().anchor?.episode)
        rule.onAllNodes(hasText(L.seriesMarkThrough)).assertCountEquals(0)
    }

    @Test
    fun `a held OK offers Download this episode, reachable with Down, and OK queues that one episode`() {
        open(touch = false, downloads = true)
        remoteToEpisodeThree()
        holdOk()
        rule.onNode(hasText(L.messages.seriesDownloadEpisode)).assertExists()
        // The marks come first, then the download line: Down twice reaches it, with focus on it.
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(isFocused() and hasText(L.messages.seriesDownloadEpisode)).assertExists()
        press(Key.DirectionCenter)
        settleMenu()
        val queued = requests.single().copies { false }
        assertEquals(listOf("Harbour.Notes.S01E03.mkv"), queued.map { it.fileName })
        rule.onAllNodes(hasText(L.messages.seriesDownloadEpisode)).assertCountEquals(0)
    }

    @Test
    fun `a long press on a phone offers Download this episode`() {
        open(touch = true, downloads = true)
        rule.onAllNodes(androidx.compose.ui.test.hasScrollAction())[0].performScrollToNode(hasText("S1 E3", substring = true))
        rule.waitForIdle()
        episodeThree().performTouchInput { longClick() }
        settleMenu()
        rule.onNode(hasText(L.messages.seriesDownloadEpisode)).assertExists()
        rule.onNode(hasText(L.seriesMarkThrough)).assertExists()
    }

    @Test
    fun `the episode menu has no download line when downloads are off or saving is restricted`() {
        open(touch = false, downloads = false)
        remoteToEpisodeThree()
        holdOk()
        rule.onNode(hasText(L.seriesMarkThrough)).assertExists()
        rule.onAllNodes(hasText(L.messages.seriesDownloadEpisode)).assertCountEquals(0)
    }

    @Test
    fun `a chat that restricts saving leaves Download this episode out`() {
        open(touch = false, downloads = true, saveable = false)
        remoteToEpisodeThree()
        holdOk()
        rule.onNode(hasText(L.seriesMarkThrough)).assertExists()
        rule.onAllNodes(hasText(L.messages.seriesDownloadEpisode)).assertCountEquals(0)
    }

    @Test
    fun `Cancel download is a card of its own, under the others`() {
        FormFactor.override(false)
        Motion.reduced = true
        metadata = OnlineMetadata.current
        val series = show()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                androidx.compose.runtime.CompositionLocalProvider(LocalMenuCardInline provides true) {
                    EpisodeMarksMenu(
                        series = series,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        episode = series.seasons.single().episodes[2],
                        actions = ShowActions(onMark = {}, chatTitle = "Shows"),
                        onDismiss = {},
                        onMore = {},
                        download = EpisodeDownload(running = true, onDownload = {}, onCancel = {}),
                    )
                }
            }
        }
        rule.waitForIdle()
        fun bounds(text: String) = rule.onNode(hasText(text)).fetchSemanticsNode().boundsInRoot
        val within = bounds(L.seriesMarkFollowing).top - bounds(L.seriesMarkThrough).bottom
        val above = bounds(L.seriesCancelDownload).top - bounds(L.commonMoreOptions).bottom
        assertTrue("a group's gap above Cancel download: $above, $within", above > within)
    }

    @Test
    fun `Cancel closes the episode menu and marks nothing`() {
        open(touch = false)
        remoteToEpisodeThree()
        rule.waitForIdle()
        holdOk()
        rule.onNode(hasText(L.seriesMarkThrough)).assertExists()
        // Down past both lines to Cancel, and OK.
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(isFocused() and hasText(L.commonCancel)).assertExists()
        press(Key.DirectionCenter)
        rule.onAllNodes(hasText(L.seriesMarkThrough)).assertCountEquals(0)
        assertTrue(marked.isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun `a long press on a phone opens the menu, a pick marks at once, and More options keeps the video's own menu`() {
        open(touch = true)
        episodeThree().performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNode(hasText(L.seriesMarkFollowing)).assertExists()
        rule.onNode(hasText(L.seriesMarkFollowing)).performClickLine()
        assertEquals(listOf(ShowMarks.Scope.Following to 3), marked.map { it.scope to it.count })
        marked.clear()

        episodeThree().performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNode(hasText(L.commonMoreOptions)).performClickLine()
        assertEquals(1, more.size)
        assertTrue(marked.isEmpty())
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickLine() {
        performTouchInput { click() }
        rule.waitForIdle()
    }
}
