package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.browse.rememberKeepPlaceCardState
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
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
 * The end of Home on a television (1.29.12): the lines under the last row are shown by as little
 * movement as shows them whole, and Down on the last of them moves nothing into the empty room.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeEndTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @OptIn(androidx.compose.runtime.InternalComposeTracingApi::class)
    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
        // The tracer is the process's, not the test's: left set, the next class would be counted too.
        androidx.compose.runtime.Composer.setTracer(
            object : androidx.compose.runtime.CompositionTracer {
                override fun isTraceInProgress() = false

                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit

                override fun traceEventEnd() = Unit
            },
        )
    }

    private fun shelf(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = "Clip $n", sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
        ),
    )

    private val rows = listOf(
        // A downloaded video, so the offline banner has something to lead with.
        HomeRow.Chat(-5L, "Clips", (1..6).map(::shelf), loaded = true),
        HomeRow.Chat(-6L, "More", (11..16).map(::shelf), loaded = true),
        HomeRow.Chat(-7L, "Last", (21..26).map(::shelf), loaded = true),
    )

    private val record = ResumeRecord(
        chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Films",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
    )

    /** [found]: another device already syncs, as the one look for its file left it. */
    private fun show(hint: Boolean = false, card: Boolean = false, font: Float = 1f, found: Boolean = false) {
        FormFactor.override(true)
        Motion.reduced = true
        val settings = com.tmplayer.data.SettingsStore(rule.activity.applicationContext)
        if (!card && !found) kotlinx.coroutines.runBlocking { settings.setKeepPlaceCardSeen() }
        if (found) {
            kotlinx.coroutines.runBlocking { settings.setKeepPlaceLooked(com.tmplayer.data.ResumeSync.SyncPeek(found = true, chats = null).encoded()) }
        }
        val root = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        // The carousel's hero is a downloaded video (offline Home), which needs no online metadata.
        rule.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                // An offline Home makes a Continue watching row of its downloads: a new device has none.
                LocalOfflineHome provides if (found) OfflineHome(false) else OfflineHome(true, downloads = listOf(record)),
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, font),
            ) {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    // The keep my place card stands under Continue watching: here that row is the last one,
                    // so the card is part of Home's foot.
                    OfflineHomeScope(if (card) rows + HomeRow.Continue(listOf(record)) else rows) { shown ->
                    HomePane(
                        rows = shown,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        art = emptyMap(),
                        chatTitle = { "Films" },
                        start = 48.dp, end = 48.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = true,
                        tvHeader = { _ -> androidx.compose.material3.Text("Page heading") },
                        noFavourites = hint,
                        keepPlace = if (card || found) rememberKeepPlaceCardState(settings, eligible = true, say = {}) else null,
                    )
                    }
                }
            }
            }
        }
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun focused(text: String): Boolean =
        rule.onAllNodes(isFocused() and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** The lowest line a button may stand on: Home's list runs to the screen's foot, less the safe area. */
    private fun listBottom(): Float = rule.onAllNodes(
        androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange),
    ).fetchSemanticsNodes().first().boundsInRoot.bottom - with(rule.density) { com.tmplayer.ui.theme.Tv.SafeV.toPx() }

    private fun headingTop(): Float = (rule.onAllNodes(hasText("Last")).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y ?: Float.NaN)

    private fun edit() = rule.onNodeWithText(L.homeEdit).fetchSemanticsNode().boundsInRoot

    private fun end(hint: Boolean = false, card: Boolean = false) {
        show(hint, card)
        var downs = 0
        while (!focused("Clip 21") && downs++ < 8) press(Key.DirectionDown)
        assertTrue("on the last row", focused("Clip 21"))
        val onRow = headingTop()
        downs = 0
        while (!focused(L.homeEdit) && downs++ < 6) press(Key.DirectionDown)
        assertTrue("on Edit Home", focused(L.homeEdit))
        val window = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val button = edit()
        assertTrue("Edit Home is whole and in the safe area, got $button in $window", button.bottom <= listBottom() + 1 && button.height > 0f)
        val moved = onRow - headingTop()
        // Either nothing moved, or just far enough: the button then stands at the window's foot.
        assertTrue(
            "the page moved $moved, leaving the button at $button in $window",
            // A row taller than the window has left it: then the button stands at the foot.
            moved == 0f || ((moved.isNaN() || moved > 0f) && listBottom() - button.bottom <= 64f),
        )
        val settled = headingTop() to edit()
        repeat(2) { press(Key.DirectionDown) }
        assertEquals("Down on Edit Home moves nothing", settled, headingTop() to edit())
        assertTrue(focused(L.homeEdit))
        downs = 0
        while (!focused("Clip 2") && downs++ < 6) press(Key.DirectionUp)
        assertTrue("Up returns to the last row", focused("Clip 2"))
    }

    @OptIn(androidx.compose.runtime.InternalComposeTracingApi::class)
    @Test
    fun `the carousel leaving the screen does not compose Home again`() {
        var home = 0
        var other = 0
        androidx.compose.runtime.Composer.setTracer(
            object : androidx.compose.runtime.CompositionTracer {
                override fun isTraceInProgress() = true

                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    if (info.startsWith("com.tmplayer.ui.browse.HomePane (")) home++ else other++
                }

                override fun traceEventEnd() = Unit
            },
        )
        show()
        assertTrue("the tracer hears Home composing", home > 0)
        home = 0
        other = 0
        var downs = 0
        while (!focused("Clip 21") && downs++ < 5) press(Key.DirectionDown)
        assertTrue("on the last row, the carousel gone", focused("Clip 21"))
        assertTrue(rule.onAllNodes(hasText("Page heading")).fetchSemanticsNodes().none { it.boundsInRoot.bottom > 0f })
        assertTrue("something was composed", other > 0)
        assertEquals("Home composed again", 0, home)
    }

    @Test
    fun `Down to Edit Home moves Home no further than it must`() = end()

    @Test
    fun `the same with the favourites hint`() = end(hint = true)

    @Test
    fun `the same with the keep my place card`() = end(card = true)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h320dp-land-television-night-xhdpi")
    fun `the same with rows taller than the window`() = end(card = true, hint = true)

    @Test
    fun `with no Continue watching row, another device's sync is still offered, at the foot and without the remote`() {
        show(found = true)
        assertTrue("the remote stays where Home opened", !focused(L.syncplaceCardYes))
        var downs = 0
        while (rule.onAllNodes(hasText(L.syncplaceCardFoundTitle)).fetchSemanticsNodes().isEmpty() && downs++ < 8) press(Key.DirectionDown)
        val card = rule.onNodeWithText(L.syncplaceCardFoundTitle).fetchSemanticsNode().positionInRoot.y
        assertTrue("under the last row, got $card under ${headingTop()}", !(card <= headingTop()))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h360dp-land-television-night-xhdpi")
    fun `Edit Home stands at the foot with the last row scrolled out of the window`() {
        // No Continue watching here: the card another device earns stands at the foot.
        show(hint = true, found = true, font = 2f)
        var downs = 0
        while (!focused(L.homeEdit) && downs++ < 14) press(Key.DirectionDown)
        assertTrue("on Edit Home", focused(L.homeEdit))
        assertTrue(
            "the last row is out of sight",
            rule.onAllNodes(hasText("Clip 2", substring = true)).fetchSemanticsNodes().none { it.boundsInRoot.height > 0f },
        )
        val window = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val button = edit()
        assertTrue("Edit Home is whole and in the safe area, got $button in $window", button.bottom <= listBottom() + 1 && button.height > 0f)
        assertTrue("Edit Home is at the foot, not thrown up: $button in $window", listBottom() - button.bottom <= 64f)
    }
}
