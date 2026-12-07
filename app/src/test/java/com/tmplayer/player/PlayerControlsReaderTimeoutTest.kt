package com.tmplayer.player

import android.graphics.Color
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.i18n.L
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * WP-34: the phone's row waits longer while TalkBack or Switch Access is on, stays while the
 * reader's focus is on it, and the total's tap target is 48 dp tall.
 */
@RunWith(RobolectricTestRunner::class)
class PlayerControlsReaderTimeoutTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> 1_260_000L
            "isPlaying", "getPlayWhenReady" -> true
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private class Shown(val controls: PlayerControls, val root: FrameLayout)

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun open(touchExploration: Boolean, fontScale: Float = 1f): Shown {
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val manager = activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(touchExploration)
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = false,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        controls.show()
        idleFor(1_000)
        return Shown(controls, root)
    }

    private fun focusEvent(shown: Shown, type: Int) {
        val container = shown.root.findViewById<android.view.ViewGroup>(R.id.player_controls)
        val child = shown.root.findViewById<View>(R.id.control_audio)
        container.requestSendAccessibilityEvent(child, AccessibilityEvent(type))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `without a reader the row goes after its usual time`() {
        val shown = open(touchExploration = false)
        idleFor(5_000L + 1_500)
        assertFalse(shown.controls.visible)
    }

    @Test
    @Config(sdk = [28], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `touch exploration on Android 9 gives the row three times the usual`() {
        val shown = open(touchExploration = true)
        idleFor(5_000L + 1_500)
        assertTrue("still up past the usual time", shown.controls.visible)
        idleFor(5_000L * 3)
        assertFalse(shown.controls.visible)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the row stays while the reader's focus is on it, and goes after the focus leaves`() {
        val shown = open(touchExploration = true)
        focusEvent(shown, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        idleFor(60_000)
        assertTrue("held while the reader is on a button", shown.controls.visible)
        focusEvent(shown, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
        idleFor(5_000L * 3 + 1_500)
        assertFalse(shown.controls.visible)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a row put away with the reader on it goes by itself again the next time it shows (PB-11)`() {
        val shown = open(touchExploration = true)
        focusEvent(shown, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        // Back puts the row away; no focus cleared event comes from the gone view.
        shown.controls.hideAnimated()
        idleFor(1_000)
        shown.controls.show()
        idleFor(5_000L * 3 + 1_500)
        assertFalse("the row goes after its time again", shown.controls.visible)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `the total is 48 dp tall at the system font and at twice it`() {
        for (scale in listOf(1f, 2f)) {
            val shown = open(touchExploration = false, fontScale = scale)
            val total = shown.root.findViewById<TextView>(R.id.times_duration)
            val dp = shown.root.resources.displayMetrics.density
            assertTrue("total is ${total.height} px at $scale", total.height >= (48 * dp).toInt())
        }
    }

    // Merged in from PlayerControlsHiddenTapTest (tests moved unchanged).
    // T5: the row waits 5 s, and a tap on the hidden place of a safe button brings the row back and
    // presses it, while seek, play, lock, rotate and leave buttons only raise the row. The clock is
    // Robolectric's looper, so the timing is exact.

    private class Counts {
        var subtitles = 0
        var audio = 0
        var speed = 0
        var seeks = 0
        var back = 0
        var plays = 0
        var rotations = 0
        var lock = 0
    }

    private class ShownPlayerControlsHiddenTap(val controls: PlayerControls, val root: FrameLayout, val counts: Counts)

    private fun idleForPlayerControlsHiddenTap(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun open(): ShownPlayerControlsHiddenTap {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val counts = Counts()
        val controls = PlayerControls(
            root = root,
            isTv = false,
            player = { player },
            onVisibility = {},
            onTogglePlay = { counts.plays++ },
            onPickSubtitles = { counts.subtitles++ },
            onPickAudio = { counts.audio++ },
            onPickSpeed = { counts.speed++ },
            onCycleOrientation = { counts.rotations++ },
            onPlayEpisode = {},
            onBack = { counts.back++ },
            onLock = { counts.lock++ },
            onSeekButton = { counts.seeks++ },
        )
        controls.show()
        idleForPlayerControlsHiddenTap(1_000)
        return ShownPlayerControlsHiddenTap(controls, root, counts)
    }

    /** The middle of a button, in window pixels, while the row is up. */
    private fun centreOf(shown: ShownPlayerControlsHiddenTap, id: Int): Pair<Float, Float> {
        val view = shown.root.findViewById<View>(id)
        val at = IntArray(2)
        view.getLocationInWindow(at)
        return (at[0] + view.width / 2f) to (at[1] + view.height / 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the row waits five seconds, not three and a half`() {
        val shown = open()
        // open() has run 1 s of the 5.
        idleForPlayerControlsHiddenTap(3_500)
        assertTrue("still up at 4.5 s", shown.controls.visible)
        idleForPlayerControlsHiddenTap(400)
        assertTrue("still up at 4.9 s", shown.controls.visible)
        idleForPlayerControlsHiddenTap(700)
        assertFalse("gone after 5 s", shown.controls.visible)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a press buys the row its five seconds again`() {
        val shown = open()
        idleForPlayerControlsHiddenTap(3_000)
        shown.root.findViewById<View>(R.id.control_audio).performClick()
        idleForPlayerControlsHiddenTap(4_500)
        assertTrue("the press restarted the clock", shown.controls.visible)
        idleForPlayerControlsHiddenTap(1_000)
        assertFalse(shown.controls.visible)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a tap where subtitles stood brings the row back and opens them`() {
        val shown = open()
        val (x, y) = centreOf(shown, R.id.control_subtitles)
        shown.controls.hideAnimated()
        idleForPlayerControlsHiddenTap(1_000)
        assertFalse(shown.controls.visible)
        assertTrue(shown.controls.actOnHiddenTap(x, y))
        assertEquals(1, shown.counts.subtitles)
        assertTrue("the row is back", shown.controls.visible)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a tap where audio or speed stood presses that button`() {
        val shown = open()
        val audio = centreOf(shown, R.id.control_audio)
        val speed = centreOf(shown, R.id.control_speed)
        shown.controls.hideAnimated()
        idleForPlayerControlsHiddenTap(1_000)
        assertTrue(shown.controls.actOnHiddenTap(audio.first, audio.second))
        assertEquals(1, shown.counts.audio)
        shown.controls.hideAnimated()
        idleForPlayerControlsHiddenTap(1_000)
        assertTrue(shown.controls.actOnHiddenTap(speed.first, speed.second))
        assertEquals(1, shown.counts.speed)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a tap where a seek, play, lock, rotate or back button stood presses nothing`() {
        val shown = open()
        val places = listOf(
            R.id.center_seek_back, R.id.center_seek_forward, R.id.center_play_pause,
            R.id.control_rotate, R.id.control_back, R.id.control_lock_top,
        ).associateWith { centreOf(shown, it) }
        shown.controls.hideAnimated()
        idleForPlayerControlsHiddenTap(1_000)
        for ((id, at) in places) {
            assertFalse("button $id must only raise the row", shown.controls.actOnHiddenTap(at.first, at.second))
        }
        val c = shown.counts
        assertEquals(0, c.seeks + c.plays + c.rotations + c.back + c.lock)
        assertFalse("and the row was left for the usual tap", shown.controls.visible)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a tap on the bare picture presses nothing`() {
        val shown = open()
        shown.controls.hideAnimated()
        idleForPlayerControlsHiddenTap(1_000)
        assertFalse(shown.controls.actOnHiddenTap(205f, 450f))
        assertEquals(0, shown.counts.subtitles + shown.counts.audio + shown.counts.speed)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `with the row up the tap is the picture's, not a button's`() {
        val shown = open()
        val (x, y) = centreOf(shown, R.id.control_subtitles)
        assertFalse(shown.controls.actOnHiddenTap(x, y))
        assertEquals(0, shown.counts.subtitles)
    }

    // Merged in from PlayerControlsTalkBackTest (tests moved unchanged).
    // WP-17: what TalkBack reads on the player's row. The television's time readout is a named button
    // with the figures as its state, and a stall is spoken once, after half a second, on every form
    // factor.

    private class ShownPlayerControlsTalkBack(val controls: PlayerControls, val root: FrameLayout)

    private fun idleForPlayerControlsTalkBack(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun open(isTv: Boolean): ShownPlayerControlsTalkBack {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = isTv,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        controls.show()
        idleForPlayerControlsTalkBack(1_000)
        return ShownPlayerControlsTalkBack(controls, root)
    }

    @Test
    fun `the television's time readout is a button that names what OK does and states where the video stands`() {
        val shown = open(isTv = true)
        val readout = shown.root.findViewById<View>(R.id.controls_time)
        assertEquals(L.playerShowTimeRemaining, readout.contentDescription)
        val info = readout.createAccessibilityNodeInfo()
        assertEquals("android.widget.Button", info.className)
        assertEquals(L.playerPositionOf("21:00", "43:54"), info.stateDescription)
        assertTrue(info.isClickable)
        assertTrue(info.isFocusable)
    }

    @Test
    fun `the readout names the other figure once OK has flipped it`() {
        val shown = open(isTv = true)
        val readout = shown.root.findViewById<View>(R.id.controls_time)
        shown.controls.showRemaining = true
        idleForPlayerControlsTalkBack(1_000)
        assertEquals(L.playerShowTotalLength, readout.contentDescription)
    }

    @Test
    fun `a stall is spoken once after half a second, through the disc's live region, and the disc says Playing again after it`() {
        for (tv in listOf(false, true)) {
            val shown = open(isTv = tv)
            val disc = shown.root.findViewById<View>(R.id.center_play_pause)
            assertEquals(L.playerPlaying, ViewCompat.getStateDescription(disc))
            shown.controls.setBuffering(true)
            idleForPlayerControlsTalkBack(400)
            assertNotEquals("tv=$tv: a short stall stays silent", L.playerBuffering, ViewCompat.getStateDescription(disc))
            idleForPlayerControlsTalkBack(200)
            assertEquals("tv=$tv", L.playerBuffering, ViewCompat.getStateDescription(disc))
            shown.controls.setBuffering(false)
            idleForPlayerControlsTalkBack(100)
            assertEquals("tv=$tv", L.playerPlaying, ViewCompat.getStateDescription(disc))
            assertEquals("tv=$tv: the disc stays a polite live region", View.ACCESSIBILITY_LIVE_REGION_POLITE, disc.accessibilityLiveRegion)
        }
    }

    @Test
    fun `a stall that ends within half a second is never spoken`() {
        val shown = open(isTv = false)
        val disc = shown.root.findViewById<View>(R.id.center_play_pause)
        shown.controls.setBuffering(true)
        idleForPlayerControlsTalkBack(300)
        shown.controls.setBuffering(false)
        idleForPlayerControlsTalkBack(1_000)
        assertEquals(L.playerPlaying, ViewCompat.getStateDescription(disc))
    }

    // Merged in from PlayerControlsHapticTest (tests moved unchanged).
    // WP-35: a press on the row, the seek buttons and play ticks once on a phone and never on a television.

    private fun open(tv: Boolean, ticks: MutableList<View>): FrameLayout {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = tv,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        controls.onTick = { ticks += it }
        controls.show()
        return root
    }

    @Test
    fun aPhonePressTicksOnceEach() {
        val ticks = mutableListOf<View>()
        val root = open(tv = false, ticks = ticks)
        listOf(R.id.center_seek_back, R.id.center_seek_forward, R.id.control_audio, R.id.control_subtitles).forEach {
            root.findViewById<View>(it).performClick()
        }
        assertEquals(4, ticks.size)
    }

    @Test
    fun aTelevisionNeverTicks() {
        val ticks = mutableListOf<View>()
        val root = open(tv = true, ticks = ticks)
        listOf(R.id.center_seek_back, R.id.center_seek_forward, R.id.control_audio).forEach {
            root.findViewById<View>(it).performClick()
        }
        assertEquals(0, ticks.size)
    }

    // Merged in from PlayerControlsTickTest (tests moved unchanged).
    // TMPLAYER-ANDROID-4Z and -55: the main thread of a Mi Box 4 was caught in the row's half second
    // tick. A tick whose readouts did not change sets no text, so it asks the row for no layout pass,
    // and the TV's clock is formatted once a minute, not twice a second.

    @Volatile private var position = 1_260_000L

    private val playerPlayerControlsTick = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> position
            "isPlaying", "getPlayWhenReady" -> true
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private fun idleForPlayerControlsTick(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun counting(view: TextView): IntArray {
        val sets = IntArray(1)
        view.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                sets[0]++
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        return sets
    }

    @Test
    fun `a paused readout and the clock are not set again on every tick`() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = true,
            playerPlayerControlsTick = { playerPlayerControlsTick },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        val time = counting(root.findViewById(R.id.controls_time))
        val clock = counting(root.findViewById(R.id.controls_clock))
        controls.show()
        // A remote held on the row keeps it up while the ticks run.
        controls.poke()
        idleForPlayerControlsTick(1_000)
        val timeSets = time[0]
        val clockSets = clock[0]
        assertTrue("the readout was drawn once", timeSets >= 1)
        // Twenty ticks with the position still: nothing set again.
        repeat(5) {
            controls.poke()
            idleForPlayerControlsTick(2_000)
        }
        assertEquals("the readout set again while it said the same", timeSets, time[0])
        assertTrue("the clock set at most once more (a minute may turn)", clock[0] - clockSets <= 1)
        // The position moves: the readout follows on the next tick.
        position += 1_000
        controls.poke()
        idleForPlayerControlsTick(600)
        assertTrue("the readout follows the position", time[0] > timeSets)
    }

    // Merged in from IconNamesTest (tests moved unchanged).
    // The names of the player row's icons (user, 2026-12-06: "add meaning to icons"): every image button of
    // the controls has a spoken name from the catalog, a long press tip on a phone, the focus tip on a
    // television, and the Subtitles button says its state. The sources are scanned for the rest by
    // `IconLabelsSourceTest` (core).

    private val playerIconNames = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            else -> null
        }
    } as Player

    private class ShownIconNames(val controls: PlayerControls, val root: FrameLayout)

    private fun show(tv: Boolean): ShownIconNames {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root, isTv = tv, playerIconNames = { playerIconNames }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {}, onSeekButton = {},
        )
        controls.show()
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        return ShownIconNames(controls, root)
    }

    private fun imageButtons(view: View): List<ImageButton> =
        if (view is ImageButton) listOf(view)
        else if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { imageButtons(view.getChildAt(it)) }
        else emptyList()

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `every image button of the row has a name and a long press tip on a phone`() {
        val shown = show(tv = false)
        val buttons = imageButtons(shown.root)
        assertTrue("the row has its buttons (${buttons.size})", buttons.size >= 15)
        for (button in buttons) {
            val name = button.contentDescription?.toString().orEmpty()
            val id = shown.root.resources.getResourceEntryName(button.id)
            assertTrue("$id has a name", name.isNotBlank())
            assertEquals("$id: a long press says the name", name, button.tooltipText?.toString())
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the names come from the catalog not from the layout's English`() {
        val shown = show(tv = false)
        // The layout keeps English for its preview ("Back 10 seconds"); the catalog's wording replaces it at the first draw.
        // An English default left in place would read the same in this test, so the catalog's own strings are compared.
        val expected = mapOf(
            R.id.control_back to L.commonBack,
            R.id.control_more to L.playerMoreOptions,
            R.id.control_cast to L.castButton,
            R.id.control_subtitles to L.tracksSubtitles,
            R.id.control_audio to L.playerAudio,
            R.id.control_rotate to L.playerScreenOrientation,
            R.id.control_lock to L.playerLockScreen,
            R.id.center_seek_back to L.playerSkipBackButton(10),
            R.id.center_seek_forward to L.playerSkipForwardButton(10),
        )
        for ((id, name) in expected) assertEquals(name, shown.root.findViewById<View>(id).contentDescription.toString())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the Subtitles button says on or off as its state`() {
        val shown = show(tv = false)
        val button = shown.root.findViewById<View>(R.id.control_subtitles)
        shown.controls.setSubtitlesOn(false)
        assertEquals(L.commonOff, ViewCompat.getStateDescription(button)?.toString())
        shown.controls.setSubtitlesOn(true)
        assertEquals(L.commonOn, ViewCompat.getStateDescription(button)?.toString())
        assertEquals("the name does not change with the state", L.tracksSubtitles, button.contentDescription.toString())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the remote on a skip button names it, and no long press tip pops`() {
        val shown = show(tv = true)
        for (id in listOf(R.id.center_seek_back, R.id.center_seek_forward, R.id.center_play_pause, R.id.control_subtitles)) {
            val view = shown.root.findViewById<View>(id)
            assertNotNull("${shown.root.resources.getResourceEntryName(id)} shows its name under the remote", view.onFocusChangeListener)
            assertFalse("a held OK must not pop a phone tooltip", !view.tooltipText.isNullOrEmpty())
        }
    }
}
