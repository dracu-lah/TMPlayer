package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.concurrent.atomic.AtomicInteger

/**
 * The television's carousel turns by itself, also with the remote resting on Play, except on a weak
 * device, and never under a key: OK plays the page on screen.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HeroAutoTurnTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val played = mutableListOf<String>()
    private val opened = mutableListOf<String>()

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        FormFactor.override(false)
        Motion.reduced = false
        Motion.level = com.tmplayer.data.Effects.Full
        Motion.lowEnd = false
        Motion.still = false
    }

    private val picks: List<FeaturedPick> = HomeFeatured.pick(
        SeriesShelf.arrange(
            listOf("Night.Train", "Paper.Moons", "Low.Tide", "Mountains", "Quiet.Orchard").mapIndexed { i, name ->
                val file = "$name.20${10 + i}.1080p.mkv"
                MediaItem(
                    chatId = 7, messageId = i + 1L, fileId = i + 1, title = file, sizeBytes = 900_000_000L + i, durationSec = 2_400,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - i, fileName = file,
                )
            },
        ),
    )

    private fun open() {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    TvFeaturedCarousel(
                        picks = picks,
                        height = tvFeaturedHeight(540.dp),
                        start = 48.dp,
                        end = 48.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Weekend" },
                        active = true,
                        onPlay = { item, _ -> played += item.fileName },
                        onDetails = { opened += it.item.fileName },
                    )
                }
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "ensureTouchMode", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "windowFocusChanged", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.onNodeWithText("Play").requestFocus()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun pass(ms: Long) = rule.mainClock.advanceTimeBy(ms)

    private fun assertPage(n: Int) {
        rule.onNodeWithContentDescription("Page $n of 5").assertExists()
    }

    private fun down(key: Key) = rule.onNode(isRoot()).performKeyInput { keyDown(key) }
    private fun up(key: Key) = rule.onNode(isRoot()).performKeyInput { keyUp(key) }

    @Test
    fun `a weak stick stands still, and the arrows still turn the page`() {
        Motion.lowEnd = true
        open()
        pass(Motion.HeroAdvanceMs * 2 + Motion.HeroFirstAdvanceMs)
        assertPage(1)
        rule.onNodeWithText("Play").assertIsFocused()
        down(Key.DirectionLeft)
        up(Key.DirectionLeft)
        pass(1_000)
        assertPage(5)
    }

    @Test
    fun `a strong device turns after seven seconds, the remote still on Play`() {
        open()
        pass(Motion.HeroAdvanceMs - 500)
        assertPage(1)
        pass(1_000)
        assertPage(2)
        rule.onNodeWithText("Play").assertIsFocused()
        pass(Motion.HeroAdvanceMs)
        assertPage(3)
    }

    @Test
    fun `a television that stands still never turns, also with Fast mode off for it`() {
        Motion.still = true
        open()
        pass(Motion.HeroAdvanceMs * 3)
        assertPage(1)
    }

    @Test
    fun `Reduce animations stops the turning, and the arrows still turn the page`() {
        Motion.level = com.tmplayer.data.Effects.reducing(true)
        open()
        pass(Motion.HeroAdvanceMs * 3)
        assertPage(1)
        down(Key.DirectionLeft)
        up(Key.DirectionLeft)
        pass(1_000)
        assertPage(5)
    }

    @Test
    fun `reduced motion never turns`() {
        Motion.reduced = true
        open()
        pass(Motion.HeroAdvanceMs * 3)
        assertPage(1)
    }

    @Test
    fun `spoken feedback, which a television's TalkBack is without touch exploration, holds the page`() {
        val manager = rule.activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        val shadow = org.robolectric.Shadows.shadowOf(manager)
        shadow.setEnabled(true)
        shadow.setTouchExplorationEnabled(false)
        shadow.setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        try {
            open()
            pass(Motion.HeroAdvanceMs * 3)
            assertPage(1)
        } finally {
            shadow.setEnabledAccessibilityServiceList(emptyList())
            shadow.setEnabled(false)
        }
    }

    @Test
    fun `OK on Details under the rising veil opens the page on screen`() {
        open()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Details").requestFocus()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        down(Key.DirectionRight)
        up(Key.DirectionRight)
        // The veil is rising: the page before is still the one drawn.
        rule.mainClock.advanceTimeByFrame()
        down(Key.DirectionCenter)
        up(Key.DirectionCenter)
        pass(16)
        assertEquals(listOf(picks[0].item.fileName), opened)
    }

    @Test
    fun `nothing over Home, in front and in sight, is what turns it`() {
        assertTrue(heroActive(resumed = true, windowFocused = true, onScreen = true, covered = false))
        assertTrue(!heroActive(resumed = true, windowFocused = true, onScreen = true, covered = true))
        assertTrue(!heroActive(resumed = false, windowFocused = true, onScreen = true, covered = false))
        assertTrue(!HomeCover.up)
    }

    @Test
    fun `the remote on Details holds the page`() {
        open()
        rule.onNodeWithText("Details").requestFocus()
        pass(Motion.HeroAdvanceMs * 3)
        assertPage(1)
    }

    @Test
    fun `no page turns within three seconds of a key`() {
        open()
        pass(Motion.HeroAdvanceMs - 1_000)
        down(Key.DirectionUp)
        up(Key.DirectionUp)
        pass(KEY_HOLD_MS - 500)
        assertPage(1)
        pass(1_000)
        assertPage(2)
    }

    @Test
    fun `no page turns while OK is held, and OK plays the page on screen`() {
        open()
        pass(Motion.HeroAdvanceMs + 1_000)
        assertPage(2)
        pass(Motion.HeroAdvanceMs - 2_000)
        down(Key.DirectionCenter)
        pass(Motion.HeroAdvanceMs)
        assertPage(2)
        up(Key.DirectionCenter)
        pass(100)
        assertEquals(listOf(picks[1].item.fileName), played)
    }

    @Test
    fun `a filling pill does not recompose a step`() {
        open()
        pass(1_000)
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        assertTrue("the recomposer is seen", changes() > 0)
        // The next page's answer, its picture and its colour each land when their thread is done, on
        // a busy machine in the middle of the fill, and each rightly recomposes once. So what counts
        // is a recomposition with nothing but the fill written in the frames before it.
        val fills = AtomicInteger()
        val others = AtomicInteger()
        val watch = Snapshot.registerApplyObserver { written, _ ->
            (if (written.all { it is MutableFloatState }) fills else others).incrementAndGet()
        }
        var steps = 0
        var recomposed = 0L
        try {
            var seenOthers = 0
            var quietFrames = 0
            repeat(((Motion.HeroAdvanceMs - 2_000) / 16).toInt()) {
                val fillsBefore = fills.get()
                val before = changes()
                rule.mainClock.advanceTimeByFrame()
                val written = others.get()
                quietFrames = if (written == seenOthers) quietFrames + 1 else 0
                seenOthers = written
                // A write is composed within two frames.
                if (quietFrames > 2) {
                    steps += fills.get() - fillsBefore
                    recomposed += changes() - before
                }
            }
        } finally {
            watch.dispose()
        }
        assertTrue("$steps steps of the fill seen", steps >= 20)
        assertEquals("recompositions in $steps steps", 0L, recomposed)
    }
}
