package com.tmplayer.player

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.SkipController
import com.tmplayer.online.SkipGroup
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipMode
import com.tmplayer.online.SkipOffer
import com.tmplayer.online.SkipSegment
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * GitHub issue 19 ("Skip intro button not appearing" on an Android TV, the switch on): an episode
 * of a show with an intro the player knows of, from the file's chapters or from the online lists,
 * run through the same tick the player runs twice a second ([SkipPill.follow] over a
 * [SkipController]) with "Skip intro buttons" on, raises the pill on a television, over
 * ExoPlayer and over VLC alike. VLC is the case that was broken: the player's loop read ExoPlayer
 * alone, which is gone while VLC plays, so a video on VLC never showed the button.
 *
 * Not covered here (device checks): the pill's place over a real picture, OK on the remote
 * seeking past the intro inside PlayerActivity, and libVLC's own position reports.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SkipPillTvTest {

    @get:Rule
    val dir = TemporaryFolder()

    private var before: OnlineMetadata? = null

    @Before
    fun setUp() {
        before = OnlineMetadata.current
        FormFactor.override(true)
    }

    @After
    fun tearDown() {
        OnlineMetadata.current = before
        FormFactor.override(false)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The settings the player reads its skip modes from, as the switches in Settings leave them. */
    private fun settings(lookups: Boolean = true, skipButtons: Boolean = true): OnlineMetadata {
        val metadata = OnlineMetadata(
            buildKey = "",
            store = MetadataStore(dir.newFile()),
            cache = MetadataCache(dir.newFolder()),
            appVersion = "test",
        )
        metadata.setEnabled(lookups)
        metadata.setSkipTimes(skipButtons)
        OnlineMetadata.current = metadata
        return metadata
    }

    private val episode = MediaItem(
        chatId = 7, messageId = 3, fileId = 3, title = "Harbour.Lights.S01E03.1080p.WEB.mkv", sizeBytes = 900_000_000,
        durationSec = 3_600, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000,
        fileName = "Harbour.Lights.S01E03.1080p.WEB.mkv",
    )

    private fun pill(): SkipPill {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val below = View(activity)
        root.addView(below)
        activity.setContentView(root)
        return SkipPill(root, below, tv = true, onSkip = {})
    }

    private fun SkipPill.words(): String = (view.getChildAt(0) as TextView).text.toString()

    /** Both engines, prepared at [atMs] and playing, as the activity has them on screen. */
    private fun engines(atMs: Long): List<Pair<String, Engine>> = listOf(
        "ExoPlayer" to ExoEngine(FakeMedia3Player()),
        "VLC" to BackendEngine(FakeVlcBackend()),
    ).onEach { (_, engine) ->
        engine.prepare(EngineSource.File("/downloads/Harbour.Lights.S01E03.mkv"), atMs)
        engine.play()
        idle()
    }

    private fun tick(pill: SkipPill, skip: SkipController, engine: Engine, blocked: Boolean = false): SkipOffer? =
        pill.follow(skip, engine.player, blocked = blocked, holdCount = false, nowMs = 1_000L, skipped = emptySet(), cardCoversTheEnd = true)

    private fun chaptered(): SkipController = SkipController {}.apply {
        start(episode)
        chapters(listOf(Chapter(0L), Chapter(90_000L, "Opening"), Chapter(180_000L, "Part A"), Chapter(3_300_000L, "Ending")))
    }

    @Test
    fun `an episode's Opening chapter raises the pill on a television, on ExoPlayer and on VLC`() {
        settings()
        for ((name, engine) in engines(atMs = 100_000L)) {
            val pill = pill()
            val offer = tick(pill, chaptered(), engine)
            assertTrue(name, offer is SkipOffer.Ask)
            assertEquals(name, SkipKind.Opening, offer?.segment?.kind)
            assertTrue(name, pill.isShown)
            assertEquals(name, L.playerSkipOpening, pill.words())
            engine.release()
        }
    }

    @Test
    fun `a known intro time from the online lists raises Skip intro, on both engines`() {
        settings()
        for ((name, engine) in engines(atMs = 70_000L)) {
            val pill = pill()
            val skip = SkipController {}.apply {
                start(episode)
                online(listOf(SkipSegment(SkipKind.Intro, 60_000L, 150_000L)))
            }
            val offer = tick(pill, skip, engine)
            assertEquals(name, SkipKind.Intro, offer?.segment?.kind)
            assertTrue(name, pill.isShown)
            assertEquals(name, L.playerSkipIntro, pill.words())
            engine.release()
        }
    }

    @Test
    fun `the file's chapters need no online lookups, only the skip switch`() {
        settings(lookups = false, skipButtons = true)
        for ((name, engine) in engines(atMs = 100_000L)) {
            val pill = pill()
            tick(pill, chaptered(), engine)
            assertTrue(name, pill.isShown)
            engine.release()
        }
    }

    @Test
    fun `with Skip intro buttons off nothing is offered`() {
        settings(skipButtons = false)
        for ((name, engine) in engines(atMs = 100_000L)) {
            val pill = pill()
            assertNull(name, tick(pill, chaptered(), engine))
            assertFalse(name, pill.isShown)
            engine.release()
        }
    }

    @Test
    fun `the pill goes once the playhead is past the intro, and stays away while something covers it`() {
        settings()
        for ((name, engine) in engines(atMs = 100_000L)) {
            val pill = pill()
            val skip = chaptered()
            tick(pill, skip, engine)
            assertTrue(name, pill.isShown)
            assertNull(name, tick(pill, skip, engine, blocked = true))
            assertFalse(name, pill.isShown)
            engine.seekTo(200_000L)
            idle()
            assertNull(name, tick(pill, skip, engine))
            assertFalse(name, pill.isShown)
            engine.release()
        }
    }

    @Test
    fun `an intro set to skip by itself counts down on the pill`() {
        settings().setSkipMode(SkipGroup.Intro, SkipMode.Auto)
        for ((name, engine) in engines(atMs = 100_000L)) {
            val pill = pill()
            val offer = tick(pill, chaptered(), engine)
            assertTrue(name, offer is SkipOffer.Counting)
            assertTrue(name, pill.isShown)
            assertTrue(name, pill.isCounting)
            engine.release()
        }
    }

    /** A view cannot take focus before it has a size: measure and lay the tree out at 960 x 540. */
    private fun laidOut(root: FrameLayout) {
        root.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 960, 540)
    }

    private fun SkipPill.hintWords(): String = (view.getChildAt(1) as TextView).text.toString()

    /** WP-19: with the row down OK skips and the pill is nobody's focus; with the row up it is a button the remote can reach. */
    @Test
    fun `the pill is focusable only with the row up, says Up then OK, and OK on it skips`() {
        settings()
        var skipped = 0
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val below = View(activity)
        root.addView(below)
        activity.setContentView(root)
        val pill = SkipPill(root, below, tv = true, onSkip = { skipped++ })
        val (_, engine) = engines(atMs = 100_000L).first()
        tick(pill, chaptered(), engine)
        laidOut(root)
        assertTrue(pill.isShown)
        // Row down: not focusable, "OK to skip".
        assertFalse(pill.reachable(false))
        assertFalse(pill.view.isFocusable)
        assertEquals(L.playerSkipOkHint, pill.hintWords())
        // Row up: focusable, the hint names the way there.
        pill.reachable(true)
        assertTrue(pill.view.isFocusable)
        assertTrue(pill.view.isClickable)
        assertEquals(L.playerSkipHintRowUp, pill.hintWords())
        // The remote on it: "OK to skip", OK (a click) skips, no way out sideways or up.
        // Robolectric's window starts in touch mode; a remote's window is not, so stand in for that.
        pill.view.isFocusableInTouchMode = true
        assertTrue(pill.view.requestFocus())
        assertEquals(L.playerSkipOkHint, pill.hintWords())
        assertEquals(pill.view.id, pill.view.nextFocusLeftId)
        assertEquals(pill.view.id, pill.view.nextFocusRightId)
        assertEquals(pill.view.id, pill.view.nextFocusUpId)
        assertEquals(com.tmplayer.R.id.controls_timebar, pill.view.nextFocusDownId)
        pill.view.performClick()
        assertEquals(1, skipped)
        // The row going down takes the focus off it and says so.
        assertTrue(pill.reachable(false))
        assertFalse(pill.view.hasFocus())
        engine.release()
    }

    @Test
    fun `a pill that goes while the remote stands on it tells the activity`() {
        settings()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val below = View(activity)
        root.addView(below)
        activity.setContentView(root)
        val pill = SkipPill(root, below, tv = true, onSkip = {})
        var lost = 0
        pill.onLostFocus = { lost++ }
        val (_, engine) = engines(atMs = 100_000L).first()
        tick(pill, chaptered(), engine)
        laidOut(root)
        pill.reachable(true)
        pill.view.isFocusableInTouchMode = true
        assertTrue(pill.view.requestFocus())
        pill.hide()
        assertEquals(1, lost)
        assertFalse(pill.view.isFocusable)
        engine.release()
    }

    /** Relative luminance contrast of two opaque colours (WCAG). */
    private fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int): Double {
            fun ch(v: Int): Double {
                val x = v / 255.0
                return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
        }
        val (hi, lo) = lum(a).coerceAtLeast(lum(b)) to lum(a).coerceAtMost(lum(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    /** The focused pill is white: its words must turn dark, never white on white (4.5:1). */
    @Test
    fun `the words of the focused pill contrast with its white background`() {
        settings()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val below = View(activity)
        root.addView(below)
        activity.setContentView(root)
        val pill = SkipPill(root, below, tv = true, onSkip = {})
        val (_, engine) = engines(atMs = 100_000L).first()
        tick(pill, chaptered(), engine)
        laidOut(root)
        pill.reachable(true)
        val label = pill.view.getChildAt(0) as TextView
        val hint = pill.view.getChildAt(1) as TextView
        // Not focused: light words on the dark chip.
        val chip = 0xFF101014.toInt()
        assertTrue(contrast(label.currentTextColor, chip) >= 4.5)
        assertTrue(contrast(hint.currentTextColor, chip) >= 4.5)
        pill.view.isFocusableInTouchMode = true
        assertTrue(pill.view.requestFocus())
        val white = (pill.view.background.current as android.graphics.drawable.GradientDrawable).color?.defaultColor ?: 0
        assertEquals("the focused pill is solid white", 0xFFFFFFFF.toInt(), white)
        assertTrue("label ${Integer.toHexString(label.currentTextColor)} on white", contrast(label.currentTextColor, white) >= 4.5)
        assertTrue("hint ${Integer.toHexString(hint.currentTextColor)} on white", contrast(hint.currentTextColor, white) >= 4.5)
        engine.release()
    }

    // Merged in from SkipKeysDispatchTest (tests moved unchanged).
    // WP-19, source level (the 11,000 line activity cannot start under Robolectric): which keys the skip
    // pill takes on a television, and what the row's focus chain does with it.
    //
    // Row down: OK skips while the pill shows; Up raises the row (or takes the "Back to" chip) and never
    // skips, since an intro silently skipped by the key that raises the controls is a surprise (designer
    // 28, engineer correction 13). Row up: the pill is focusable and Up from the bar lands on it.

    private fun source(path: String): String {
        val here = File(path)
        return (if (here.exists()) here else File("app/$path")).readText()
    }

    private val activity get() = source("src/main/java/com/tmplayer/player/PlayerActivity.kt")

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `with the row down OK skips and Up raises the row without skipping`() {
        val dispatch = activity.substringAfter("override fun dispatchKeyEvent(event: KeyEvent): Boolean {").substringBefore("/** A key while the screen is locked")
        val skip = dispatch.substringAfter("if (skipHasTheRemote() &&\n            (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER").substringBefore("// A stretch set to skip by itself counts down")
        assertTrue("skipOffered()" in skip)
        assertFalse("Up never skips", "DPAD_UP" in skip)
        assertFalse("Down never skips", "DPAD_DOWN" in skip)
        // Up over the bare picture raises the row, and takes the undo chip first when one stands.
        val arrows = dispatch.substringAfter("KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {")
        assertTrue("undoSeek()" in arrows)
        assertTrue("controls?.show(focusButtons = event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)" in arrows)
        assertFalse("skipOffered()" in arrows)
        // With the row up, Up from the play disc goes to the engine chip before any offer takes it.
        val chipCheck = arrows.indexOf("controls?.upReachesEngineChip() == true")
        assertTrue(chipCheck >= 0)
        assertTrue("the chip is asked before Back to", chipCheck < arrows.indexOf("undoSeek()"))
        assertTrue("and before the subtitle offer", chipCheck < arrows.indexOf("suggestAction?.invoke()"))
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `with the row up the pill is in the focus chain above the bar, only while a skip is offered`() {
        val reach = activity.substringAfter("private fun reachSkipPill() {").substringBefore("\n    }\n")
        assertTrue("controlsUp && pill.isShown && offeredSkip != null" in reach)
        assertTrue("controls?.reachSkipPill(if (onOffer) pill.viewId else null)" in reach)
        assertTrue("if (lost) controls?.focusBar()" in reach)
        // Recomputed on every tick of the pill and whenever the row comes or goes.
        assertTrue("reachSkipPill()" in activity.substringAfter("private fun updateSkipPill(").substringBefore("/** Cancel on the countdown"))
        assertTrue("reachSkipPill()" in activity.substringAfter("fun onControlsVisibilityChanged(visible: Boolean) {").substringBefore("liftSubtitles()"))
        val controls = source("src/main/java/com/tmplayer/player/PlayerControls.kt")
        assertTrue("timeBar.nextFocusUpId = pillId ?: R.id.center_play_pause" in controls)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `the pill's words name the way to it, a phone's pill is unchanged`() {
        val pill = source("src/main/java/com/tmplayer/player/SkipPill.kt")
        val hint = pill.substringAfter("private fun renderHint() {").substringBefore("\n    }\n")
        assertTrue("rowUp && !view.hasFocus() -> L.playerSkipHintRowUp" in hint)
        assertTrue("else -> L.playerSkipOkHint" in hint)
        assertEquals("a phone shows no remote hint", 1, Regex("hint.visibility = if \\(tv\\) View.VISIBLE else View.GONE").findAll(hint).count())
    }

    // ---- behaviour: real KeyEvents through the same state the activity keeps ----

    /** OK over the bare picture, event by event: the pause (on release) or the handover (at 1.5 s). */
    private class Remote {
        val ok = PlayerRemoteKeys.OkPress()
        var pauses = 0
        var handovers = 0

        fun press(heldMs: Long, overPicture: Boolean, canceled: Boolean = false) {
            val code = KeyEvent.KEYCODE_DPAD_CENTER
            val first = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0)
            ok.onDown(first.repeatCount, 0L, overPicture)
            // Repeats every 50 ms from 500 ms, as a remote's key repeat runs.
            var at = 500L
            var repeat = 1
            while (at <= heldMs) {
                val event = KeyEvent(0L, at, KeyEvent.ACTION_DOWN, code, repeat)
                if (ok.onDown(event.repeatCount, event.eventTime - event.downTime, overPicture = false)) handovers++
                at += 50
                repeat++
            }
            val up = KeyEvent(0L, heldMs, KeyEvent.ACTION_UP, code, 0)
            if (ok.onUp(canceled || up.isCanceled)) pauses++
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `a tap on OK over the bare picture pauses once, on its release, and never hands over`() {
        val remote = Remote()
        remote.press(heldMs = 120, overPicture = true)
        assertEquals(1, remote.pauses)
        assertEquals(0, remote.handovers)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `OK held 2 s over the bare picture hands over once and does not also pause`() {
        val remote = Remote()
        remote.press(heldMs = 2_000, overPicture = true)
        assertEquals(1, remote.handovers)
        assertEquals("one press never both pauses and hands over", 0, remote.pauses)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `OK held 1 s pauses on release like a tap, the handover needs 1_5 s`() {
        val remote = Remote()
        remote.press(heldMs = 1_000, overPicture = true)
        assertEquals(0, remote.handovers)
        assertEquals(1, remote.pauses)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `OK held with the row up never hands over and never pauses by itself`() {
        val remote = Remote()
        remote.press(heldMs = 4_000, overPicture = false)
        assertEquals(0, remote.handovers)
        assertEquals(0, remote.pauses)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `a cancelled OK over the picture pauses nothing`() {
        val remote = Remote()
        remote.press(heldMs = 100, overPicture = true, canceled = true)
        assertEquals(0, remote.pauses)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `a short CC press is judged on its release, a held CC only opens the picker and never toggles`() {
        val cc = PlayerRemoteKeys.CaptionsKeyPress()
        // A tap: nothing on the way down, the release is the toggle.
        assertFalse(cc.onDown(0, longPress = false))
        assertTrue(cc.pending)
        assertTrue(cc.onUp(canceled = false))
        // A hold: the long press opens the picker once, the release then toggles nothing.
        var opens = 0
        assertFalse(cc.onDown(0, longPress = false))
        for ((repeat, long) in listOf(1 to false, 2 to false, 3 to true, 4 to false)) {
            if (cc.onDown(repeat, long)) opens++
        }
        assertEquals(1, opens)
        assertFalse(cc.pending)
        assertFalse("the release of a hold is not a toggle", cc.onUp(canceled = false))
        // A cancelled tap toggles nothing either.
        cc.onDown(0, false)
        assertFalse(cc.onUp(canceled = true))
    }
}
