package com.tmplayer.ui.browse

import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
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

/**
 * The hero's motion (TH-1): reduced motion never turns by itself, a remote hurried across the pages
 * loads at most two pictures, and a hero held on Details draws nothing. When it turns is
 * [HeroAutoTurnTest]'s.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroMotionTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val asked = mutableListOf<String>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun picks(): List<FeaturedPick> = HomeFeatured.pick(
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

    private fun open(active: Boolean) {
        FormFactor.override(true)
        val all = picks()
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    TvFeaturedCarousel(
                        picks = all,
                        height = tvFeaturedHeight(540.dp),
                        start = 48.dp,
                        end = 48.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Weekend" },
                        active = active,
                        onPlay = { _, _ -> },
                        onDetails = {},
                        onPictureAsked = { asked += it },
                    )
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

    private fun staysOnPageOne() {
        rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs * 3L)
        rule.onNodeWithContentDescription("Page 1 of 5").assertExists()
    }

    @Test
    fun `reduced motion never turns by itself`() {
        Motion.reduced = true
        open(active = true)
        staysOnPageOne()
    }

    @Test
    fun `a turn taken back before the words changed leaves nothing faded`() {
        var key by androidx.compose.runtime.mutableStateOf("a")
        lateinit var turn: HeroTurn
        rule.setContent { turn = rememberHeroTurn(key, HeroTurnMotion.of(com.tmplayer.data.Effects.Full)) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            key = "b"
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        var frames = 0
        while (turn.words.value == 1f && frames++ < 20) {
            rule.mainClock.advanceTimeByFrame()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        // The picture has started, the words have not changed yet.
        assertEquals("a" to "b", turn.shownKey to turn.pictureKey)
        rule.runOnUiThread {
            key = "a"
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1f, turn.words.value, 0f)
        assertEquals("a" to "a", turn.shownKey to turn.loadKey)
        assertEquals("a", turn.pictureKey)
        assertTrue(!turn.hurrying)
    }

    @Test
    fun `off changes plainly, full brings the words after the picture`() {
        var key by androidx.compose.runtime.mutableStateOf("a")
        var motion by androidx.compose.runtime.mutableStateOf(HeroTurnMotion.of(com.tmplayer.data.Effects.Off))
        lateinit var turn: HeroTurn
        rule.setContent { turn = rememberHeroTurn(key, motion) }
        rule.waitForIdle()
        key = "b"
        rule.waitForIdle()
        assertEquals("b" to "b", turn.shownKey to turn.pictureKey)
        assertEquals(1f, turn.words.value, 0f)
        motion = HeroTurnMotion.of(com.tmplayer.data.Effects.Full)
        rule.mainClock.advanceTimeBy(2_000)
        key = "c"
        rule.waitForIdle()
        assertEquals("c" to "c", turn.shownKey to turn.pictureKey)
        assertEquals(1f, turn.words.value, 0f)
    }

    @Test
    fun `ten presses in a second load at most two pictures`() {
        open(active = false)
        rule.onNodeWithText("Details").requestFocus()
        rule.waitForIdle()
        asked.clear()
        rule.mainClock.autoAdvance = false
        repeat(10) {
            // Down and up at once: pressKey's own hold would add to the tenth of a second.
            rule.onNode(isRoot()).performKeyInput {
                keyDown(Key.DirectionRight)
                keyUp(Key.DirectionRight)
            }
            rule.mainClock.advanceTimeBy(100)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val page = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Page ", substring = true)).fetchSemanticsNodes()
            .map { it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] }
        assertEquals("$asked", listOf(listOf("Page 1 of 5")), page)
        assertTrue("loaded ${asked.size}: $asked", asked.size <= 2)
    }

    @Test
    fun `ten seconds at rest draw nothing`() {
        open(active = true)
        rule.onNodeWithText("Details").requestFocus()
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        var draws = 0
        val listener = ViewTreeObserver.OnDrawListener { draws++ }
        rule.activity.window.decorView.viewTreeObserver.addOnDrawListener(listener)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(10_000)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, draws)
    }
}
