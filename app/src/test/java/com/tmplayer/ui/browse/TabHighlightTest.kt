package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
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

/** The television bar's travelling tab pill: both edges, retargets, its fades and the ink on it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class TabHighlightTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val level = Motion.level

    @After
    fun back() {
        Motion.level = level
    }

    private val home = Rect(0f, 0f, 100f, 40f)
    private val chats = Rect(112f, 0f, 200f, 40f)

    @Test
    fun midTravelTheEdgeAheadIsFurtherThanTheOneBehind() {
        val mid = TabHighlight.travel(home, chats, 50f)
        val ahead = (mid.right - home.right) / (chats.right - home.right)
        val behind = (mid.left - home.left) / (chats.left - home.left)
        assertTrue("both under way: $ahead $behind", behind > 0.1f && ahead < 0.95f)
        assertTrue("the edge ahead leads: $ahead $behind", ahead > behind + 0.2f)
    }

    @Test
    fun theEdgeAheadArrivesAt100AndTheOneBehindAt220() {
        assertEquals(chats.right, TabHighlight.travel(home, chats, 100f).right, 0.01f)
        assertTrue(TabHighlight.travel(home, chats, 100f).left < chats.left - 1f)
        assertEquals(chats, TabHighlight.travel(home, chats, 220f))
    }

    @Test
    fun goingTheOtherWayTheLeftEdgeLeads() {
        val mid = TabHighlight.travel(chats, home, 50f)
        assertTrue((chats.left - mid.left) / chats.left > (chats.right - mid.right) / (chats.right - home.right) + 0.2f)
        assertEquals(home, TabHighlight.travel(chats, home, 220f))
    }

    private val highlight = TabHighlight()
    private val names = listOf("a", "b", "c")
    private val focus = names.associateWith { FocusRequester() }
    private val outside = FocusRequester()
    private var wide by mutableStateOf(100)
    private var page by mutableStateOf(0)

    private fun open(effects: Effects, direction: LayoutDirection = LayoutDirection.Ltr) {
        Motion.level = effects
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction, LocalDensity provides Density(1f)) {
                Box(Modifier.size(400.dp, 80.dp).background(Color.Black).testTag("bar")) {
                    Box(Modifier.focusRequester(outside).focusable().size(1.dp))
                    // A page with a bar of its own composes the row anew.
                    key(page) {
                        Row(Modifier.tabHighlight(highlight, Color.White)) {
                            for (name in names) {
                                Box(
                                    Modifier.focusRequester(focus.getValue(name))
                                        .onFocusChanged { highlight.focus(name, it.isFocused) }
                                        .focusable()
                                        .width(if (name == "a") wide.dp else 100.dp)
                                        .height(40.dp)
                                        .onGloballyPositioned { highlight.place(name, it) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    // A glyph: light off the pill, dark under it.
                                    Box(Modifier.tabInk(highlight, Color.Black).size(80.dp, 10.dp).background(Color.Gray))
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun go(to: String?, ms: Long = 0) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            (if (to == null) outside else focus.getValue(to)).requestFocus()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun rect(): Rect = compose.runOnUiThread { highlight.rect()!! }

    private fun settle(to: String?) = go(to, 1_000)

    /** With WRITE_SHOTS=1 the travel's frames, and the rest after it, go to `design/motion-2026-12-24/tabs/`. */
    private fun film(name: String, effects: Effects) {
        open(effects)
        settle("a")
        var at = 0L
        val times = listOf(0L, 32, 64, 96, 128, 160, 224, 400)
        go("c")
        val frames = times.map { time ->
            compose.mainClock.advanceTimeBy(time - at)
            at = time
            compose.onNodeWithTag("bar").captureToImage().asAndroidBitmap()
        }
        assertEquals(Rect(200f, 0f, 300f, 40f), rect())
        if (System.getenv("WRITE_SHOTS") != "1") return
        val width = frames.first().width
        val height = frames.first().height
        val strip = android.graphics.Bitmap.createBitmap(width, height * frames.size + 4 * (frames.size - 1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(strip)
        frames.forEachIndexed { i, frame -> canvas.drawBitmap(frame, 0f, i * (height + 4f), null) }
        val dir = java.io.File("../design/motion-2026-12-24/tabs").apply { mkdirs() }
        java.io.File(dir, "$name.png").outputStream().use { strip.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun filmAtFull() = film("tv-full-0-32-64-96-128-160-224-400ms", Effects.Full)

    @Test
    fun filmAtSubtle() = film("tv-subtle-0-32-64-96-128-160-224-400ms", Effects.Subtle)

    @Test
    fun atFullThePillTravels() {
        open(Effects.Full)
        settle("a")
        go("b", 64)
        val mid = rect()
        assertTrue("$mid", mid.left > 1f && mid.left < 99f && mid.right > mid.left + 100f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
    }

    @Test
    fun atSubtleThePillTravelsToo() {
        open(Effects.Subtle)
        settle("a")
        go("b", 48)
        val mid = rect()
        assertTrue("$mid", mid.left > 1f && mid.left < 99f)
    }

    @Test
    fun atOffThePillIsThereAtOnce() {
        open(Effects.Off)
        go("a", 0)
        go("b", 0)
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
        assertEquals(1f, highlight.alpha, 0f)
    }

    @Test
    fun rightToLeftTheSameEdgeLeads() {
        open(Effects.Full, LayoutDirection.Rtl)
        settle("a")
        val from = rect()
        go("b", 64)
        val mid = rect()
        assertTrue("$from $mid", from.left - mid.left > from.right - mid.right + 10f && mid.right < from.right)
    }

    @Test
    fun aKeyMidTravelStartsFromWhereThePillIs() {
        open(Effects.Full)
        settle("a")
        go("b", 64)
        val before = rect()
        go("c")
        assertEquals("no jump back or ahead", before, rect())
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Rect(200f, 0f, 300f, 40f), rect())
    }

    @Test
    fun comingIntoTheTabsFadesInOnTheTabWithoutFlying() {
        open(Effects.Full)
        settle("a")
        settle(null)
        assertEquals(0f, highlight.alpha, 0f)
        go("c", 48)
        assertEquals(Rect(200f, 0f, 300f, 40f), rect())
        assertTrue("${highlight.alpha}", highlight.alpha > 0f && highlight.alpha < 1f)
    }

    @Test
    fun leavingTheTabsFadesOutOnTheTab() {
        open(Effects.Full)
        settle("b")
        go(null, 48)
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
        assertTrue("${highlight.alpha}", highlight.alpha > 0f && highlight.alpha < 1f)
    }

    @Test
    fun aTabThatChangesWidthUnderThePillIsFollowedSoftly() {
        open(Effects.Full)
        settle("b")
        compose.runOnUiThread {
            wide = 160
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(96)
        val mid = rect()
        assertTrue("$mid", mid.left > 100f && mid.left < 160f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Rect(160f, 0f, 260f, 40f), rect())
    }

    @Test
    fun theGlyphIsDarkWhereThePillCoversItAndLightWhereItDoesNot() {
        open(Effects.Full)
        settle("a")
        go("b", 48)
        val pill = rect()
        val image = compose.onNodeWithTag("bar").captureToImage().toPixelMap()
        var dark = 0
        var light = 0
        // The line through the glyphs; the one dp box for focus stands before the row's start.
        for (name in 0..1) {
            for (x in name * 100 + 12 until name * 100 + 88) {
                val value = image[x, 20].red
                if (x > pill.left + 2 && x < pill.right - 2) {
                    assertTrue("dark on the pill at $x: $value $pill", value < 0.2f)
                    dark++
                } else if (x < pill.left - 2 || x > pill.right + 2) {
                    assertTrue("light off the pill at $x: $value $pill", value > 0.3f)
                    light++
                }
            }
        }
        assertTrue("both kinds seen: $dark $light", dark > 10 && light > 10)
    }

    private fun anotherBar(ms: Long) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            page++
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(ms)
    }

    @Test
    fun aNewBarTakesThePillOverAndFadesItOutWhereItStood() {
        open(Effects.Full)
        settle("b")
        anotherBar(64)
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
        assertTrue("${highlight.alpha}", highlight.alpha > 0f && highlight.alpha < 1f)
    }

    @Test
    fun aNewBarWithTheRemoteOnTheSameTabDoesNotMoveThePill() {
        open(Effects.Full)
        settle("b")
        anotherBar(32)
        go("b")
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Rect(100f, 0f, 200f, 40f), rect())
        assertEquals(1f, highlight.alpha, 0f)
    }

    @Test
    fun aBarGoneLongAgoLeavesNoPillBehind() {
        var time = 0L
        val pill = TabHighlight { time }
        pill.focus("a", true)
        pill.gone()
        time = 10_000
        pill.came()
        assertNull(pill.rect())
        assertEquals(0f, pill.alpha, 0f)
    }
}
