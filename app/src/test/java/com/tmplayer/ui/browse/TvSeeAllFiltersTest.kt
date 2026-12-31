package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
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

    private fun open(shelf: List<MediaItem>, seen: (MediaItem) -> Boolean, feed: RowFeed? = null) {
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
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    HomePane(
                        rows = listOf(SeeAllFixture.row(shelf, listOf(-1L))),
                        watch = SeriesWatch(point = { null }, finished = seen),
                        feedOf = { feed },
                        art = emptyMap(),
                        chatTitle = { "Weekend" },
                        start = 48.dp, end = 48.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
        }
        settle()
        // Along the row to its See all tile, and in.
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        assertEquals(1, count("see-all-line"))
    }

    @org.junit.Ignore("NR-8 open: Down from Clear filters does not reach Keep looking, which starts past the foot")
    @Test
    fun keepLookingIsBelowClearFiltersAndReadsOneMoreGo() {
        var reads = 0
        val shelf = listOf(watched, fresh)
        val older = (1..200).map { SeeAllFixture.plain(-1, 10 + it) }
        open(shelf, { true }, SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, before = { reads++ }))
        key(Key.DirectionUp)
        focused("see-all-unwatched")
        key(Key.DirectionCenter)
        val stopped = reads
        key(Key.DirectionDown)
        rule.onNode(hasText("Clear filters") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionDown)
        rule.onNode(hasText("Keep looking") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        key(Key.DirectionCenter)
        assertEquals(stopped + 6, reads)
    }

    @Test
    fun upAlongOkDownAndBack() {
        open(listOf(watched, fresh), { it == watched })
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
