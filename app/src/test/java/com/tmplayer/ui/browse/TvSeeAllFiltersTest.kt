package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The remote on Recently added's See all: up to the pills, along, OK, down, and Back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSeeAllFiltersTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private fun video(n: Int, name: String) = MediaItem(
        chatId = -1L, messageId = (100 - n).toLong() * 16, fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000 - n, fileName = name,
    )

    private val watched = video(1, "Harbour walk.mp4")
    private val fresh = video(2, "Harbour talk.mp4")

    private fun settle() {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun key(key: Key) {
        rule.onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(key) }
        settle()
    }

    private fun back() {
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun count(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun focused(tag: String) = rule.onNode(hasTestTag(tag)).assertIsFocused()

    private fun remote() {
        FormFactor.override(true)
        Motion.reduced = true
        val root = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun open(
        shelf: List<MediaItem>,
        seen: (MediaItem) -> Boolean,
        feed: RowFeed? = null,
        chats: List<Long> = listOf(-1L),
        font: Float = 1f,
    ) {
        remote()
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    HomePane(
                        rows = listOf(SeeAllFixture.row(shelf, chats)),
                        watch = SeriesWatch(point = { null }, finished = seen),
                        feedOf = { feed },
                        art = emptyMap(),
                        chatTitle = { if (it == -1L) "Weekend" else "Garden club" },
                        start = 48.dp, end = 48.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
            }
        }
        settle()
        // Along the row to its See all tile, and in.
        var steps = 0
        while (steps++ < 14 && count("see-all-line") == 0) {
            val onTile = rule.onAllNodes(isFocused() and (hasText("See all") or hasAnyDescendant(hasText("See all")))).fetchSemanticsNodes().isNotEmpty()
            key(if (onTile) Key.DirectionCenter else Key.DirectionRight)
        }
        assertEquals(1, count("see-all-line"))
    }

    @Test
    fun keepLookingIsReachedFromClearFiltersAndReadsOneMoreGo() {
        var reads = 0
        val shelf = listOf(watched, fresh)
        val older = (1..200).map { SeeAllFixture.plain(-1, 10 + it) }
        open(shelf, { true }, SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, before = { reads++ }))
        key(Key.DirectionUp)
        focused("see-all-fresh")
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        val stopped = reads
        key(Key.DirectionDown)
        rule.onNode(hasText("Clear filters") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionRight)
        rule.onNode(hasText("Keep looking") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionCenter)
        assertEquals(stopped + 6, reads)
    }

    /** The panel is a window of its own, opened in touch mode where nothing takes focus. */
    private fun panel() {
        val window = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window).decorView.parent
        rule.runOnUiThread {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                window, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                window, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
        }
        settle()
    }

    private fun panelOpen() = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true

    /** The remote's line in the panel: the focused node of the last window. */
    private fun inPanel(key: Key) {
        rule.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        settle()
    }

    private fun panelLine(text: String) =
        rule.onAllNodes(isFocused() and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun panelBack() {
        rule.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun openPanel() {
        key(Key.DirectionUp)
        repeat(3) { key(Key.DirectionRight) }
        focused("see-all-sort")
        key(Key.DirectionCenter)
        panel()
    }

    @Test
    fun thePanelOpensOnTheOrderInForceAndGivesTheRemoteBackToItsPill() {
        open(listOf(watched, fresh), { false })
        openPanel()
        assertEquals(true, panelLine("Newest added"))
        panelBack()
        assertEquals(false, panelOpen())
        focused("see-all-sort")
    }

    @Test
    fun aChatIsPickedByRemoteAndBackClosesThenClearsThenLeaves() {
        open(listOf(watched, fresh), { false }, chats = listOf(-1L, -2L))
        openPanel()
        var steps = 0
        while (!panelLine("Garden club") && steps++ < 30) inPanel(Key.DirectionDown)
        assertEquals(true, panelLine("Garden club"))
        inPanel(Key.DirectionCenter)
        assertEquals(false, panelOpen())
        focused("see-all-sort")
        assertEquals(1, count("see-all-chip"))
        key(Key.DirectionCenter)
        panel()
        panelBack()
        assertEquals(false, panelOpen())
        assertEquals(1, count("see-all-chip"))
        focused("see-all-sort")
        back()
        assertEquals(0, count("see-all-chip"))
        focused("see-all-fresh")
        back()
        assertEquals(0, count("see-all-line"))
        rule.onNode(isFocused() and (hasText("See all") or hasAnyDescendant(hasText("See all")))).assertExists()
    }

    /** By release date no page joins under the remote: more is read only when asked. */
    @Test
    fun inReleaseDateOrderWalkingDownReadsNothingMore() {
        val settings = com.tmplayer.data.SettingsStore(rule.activity)
        kotlinx.coroutines.runBlocking { settings.setRecentSort(com.tmplayer.data.VideoSort.Released) }
        try {
            var reads = 0
            val shelf = (1..8).map { SeeAllFixture.plain(-1, it) }
            val older = (1..200).map { SeeAllFixture.plain(-1, 20 + it) }
            open(shelf, { false }, SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, before = { reads++ }))
            rule.waitUntil(5_000) { reads == 6 }
            settle()
            val keep = hasText("Keep looking") and hasClickAction()
            var steps = 0
            while (steps++ < 20 && rule.onAllNodes(isFocused() and keep).fetchSemanticsNodes().isEmpty()) key(Key.DirectionDown)
            rule.onNode(keep).assertIsFocused().assertIsDisplayed()
            assertEquals(6, reads)
        } finally {
            kotlinx.coroutines.runBlocking { settings.setRecentSort(com.tmplayer.data.VideoSort.Newest) }
        }
    }

    /** The chat page draws the same empty state, so the remote walks it the same way. */
    @Test
    fun keepLookingStandsBesideClearFiltersOnTheChatPageToo() {
        var kept = 0
        remote()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    FilterHidesAll("All 24 videos here are hidden.", onClear = {}, onKeepLooking = { kept++ }, takeFocus = true)
                }
            }
        }
        settle()
        rule.onNode(hasText("Clear filters") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionRight)
        rule.onNode(hasText("Keep looking") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionCenter)
        assertEquals(1, kept)
    }

    /** At font 2.0 the page opens with the pills in view if they and the first card fit, else on the card. */
    @Test
    fun atTheLargestFontThePageOpensOnThePillsOrOnTheCardUnderThem() {
        open(listOf(watched, fresh), { false }, font = 2f)
        val pill = rule.onNode(hasTestTag("see-all-fresh"))
        val card = rule.onAllNodes(isFocused()).onFirst().fetchSemanticsNode()
        val screen = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size.height
        assertTrue("the first card is whole: ${card.boundsInRoot}", card.boundsInRoot.bottom <= screen && card.boundsInRoot.height == card.size.height.toFloat())
                key(Key.DirectionUp)
        focused("see-all-fresh")
        pill.assertIsDisplayed()
    }

    /** The first OK on New releases waits for the video index; the remote does not move for it. */
    @Test
    fun theRemoteStaysOnTheNewReleasesPillWhileTheIndexAnswers() {
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val shelf = listOf(watched, video(3, "Harbour news $year.mp4"))
        com.tmplayer.data.ChatGate.set(setOf(-1L))
        com.tmplayer.data.AddedChats.set(com.tmplayer.data.AddedChoice(com.tmplayer.data.AddedMode.All))
        com.tmplayer.data.LibraryIndex.note(shelf)
        try {
            open(shelf, { false })
            key(Key.DirectionUp)
            focused("see-all-fresh")
            key(Key.DirectionCenter)
            // The row under the page holds it once; the page's grid adds its own once the index has answered.
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("Harbour news", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
            settle()
            focused("see-all-fresh")
        } finally {
            com.tmplayer.data.ChatGate.set(null)
        }
    }

    @Test
    fun upAlongOkDownAndBack() {
        open(listOf(watched, fresh), { it == watched })
        // At the usual size the pills and the first card both fit.
        rule.onNode(hasTestTag("see-all-fresh")).assertIsDisplayed()
        key(Key.DirectionUp)
        focused("see-all-fresh")
        key(Key.DirectionRight)
        focused("see-all-unwatched")
        key(Key.DirectionRight)
        focused("see-all-type")
        key(Key.DirectionLeft)
        key(Key.DirectionCenter)
        assertEquals(1, count("see-all-clear"))
        focused("see-all-unwatched")
        back()
        assertEquals(0, count("see-all-clear"))
        assertEquals(1, count("see-all-line"))
        focused("see-all-fresh")
        back()
        assertEquals(0, count("see-all-line"))
    }
}
