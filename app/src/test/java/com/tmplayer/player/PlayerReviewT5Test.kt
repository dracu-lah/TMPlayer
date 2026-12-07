package com.tmplayer.player

import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration

/**
 * T5 on every form factor: the answer to a press stands above the play disc, not over its glyph;
 * the resume offer is clear of the transport on a phone; "Stretched. Tap to reset" is reachable and
 * clear of the disc; the picture shape button has a place on an upright phone; long German and
 * Arabic right to left labels and a font scale of 1.3 stay inside the screen.
 */
@RunWith(RobolectricTestRunner::class)
class PlayerReviewT5Test {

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

    @After
    fun tearDown() {
        FormFactor.override(false)
        RuntimeEnvironment.setFontScale(1f)
    }

    private class Shown(
        val controls: PlayerControls,
        val feedback: PlayerFeedback,
        val root: FrameLayout,
        val width: Int,
        val height: Int,
        val density: Float,
        val shapes: IntArray,
    )

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun open(tv: Boolean = false, rtl: Boolean = false, fontScale: Float = 1f): Shown {
        RuntimeEnvironment.setFontScale(fontScale)
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
            if (rtl) layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val shapes = IntArray(2)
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
            onCycleShape = { shapes[0]++ },
            onShapes = { shapes[1]++ },
        )
        val feedback = PlayerFeedback(root, null)
        controls.show()
        idleFor(1_000)
        val metrics = activity.resources.displayMetrics
        val shown = Shown(controls, feedback, root, metrics.widthPixels, metrics.heightPixels, metrics.density, shapes)
        lay(shown)
        return shown
    }

    private fun lay(s: Shown) {
        s.root.measure(
            View.MeasureSpec.makeMeasureSpec(s.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(s.height, View.MeasureSpec.EXACTLY),
        )
        s.root.layout(0, 0, s.width, s.height)
    }

    private fun rect(view: View): Rect {
        val at = IntArray(2)
        view.getLocationInWindow(at)
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    private fun textView(group: View, text: String): TextView? {
        if (group is TextView && group.text.toString() == text) return group
        if (group is ViewGroup) {
            for (i in 0 until group.childCount) textView(group.getChildAt(i), text)?.let { return it }
        }
        return null
    }

    private fun disc(s: Shown): Rect = rect(s.root.findViewById(R.id.center_play_pause))

    private fun insideScreen(s: Shown, r: Rect) =
        r.left >= 0 && r.top >= 0 && r.right <= s.width && r.bottom <= s.height

    // ---- the text pill above the disc --------------------------------------------------------------

    private fun noteClearsTheDisc(tv: Boolean) {
        val s = open(tv = tv)
        s.feedback.message("Fill")
        lay(s)
        val note = requireNotNull(textView(s.root, "Fill"))
        val noteBox = rect(note)
        assertTrue("the note is on screen: $noteBox of ${s.width}x${s.height}", insideScreen(s, noteBox))
        if (!tv) {
            val discBox = disc(s)
            assertTrue("a disc to avoid", discBox.width() > 0)
            assertFalse("the note ($noteBox) stays off the disc ($discBox)", Rect.intersects(noteBox, discBox))
            assertTrue("and above it", noteBox.bottom <= discBox.top)
        }
        // Above the middle on every device, never on it.
        assertTrue(noteBox.bottom <= s.height / 2)
        // A side figure (a double tap's) stays beside the finger, not lifted.
        s.feedback.message("+10 seconds", PlayerGestures.SIDE_LEFT)
        lay(s)
        assertEquals(0f, requireNotNull(textView(s.root, "+10 seconds")).translationY, 0f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone upright - the note stands above the disc`() = noteClearsTheDisc(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone sideways - the note stands above the disc`() = noteClearsTheDisc(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun `tablet - the note stands above the disc`() = noteClearsTheDisc(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television - the note stands above the middle`() = noteClearsTheDisc(tv = true)

    @Test
    fun `the lift clears the largest disc and never takes more than a third of a short window`() {
        assertEquals(NoteLift.CLEAR_DP, NoteLift.dp(891f), 0f)
        assertEquals(NoteLift.CLEAR_DP, NoteLift.dp(411f), 0f)
        assertEquals(60f, NoteLift.dp(200f), 0.01f)
        assertEquals(NoteLift.CLEAR_DP, NoteLift.dp(0f), 0f)
        assertEquals(NoteLift.CLEAR_DP, NoteLift.dp(-5f), 0f)
    }

    // ---- the resume offer --------------------------------------------------------------------------

    private fun offerClearsTheTransport(tv: Boolean) {
        val s = open(tv = tv)
        s.feedback.offer("Resuming from 12:30", "Start over") {}
        lay(s)
        val offer = requireNotNull(textView(s.root, "Resuming from 12:30")?.parent as? View)
        val box = rect(offer)
        assertTrue("on screen $box", insideScreen(s, box))
        if (tv) return
        // Under the top bar, over none of the transport: the disc, the steps, the bar and the buttons.
        val parts = listOf(
            R.id.center_play_pause, R.id.center_seek_back_frame, R.id.center_seek_forward_frame,
            R.id.center_previous, R.id.center_next, R.id.controls_timebar, R.id.controls_buttons,
        )
        for (id in parts) {
            val part = s.root.findViewById<View>(id)
            if (part.visibility != View.VISIBLE || part.width == 0) continue
            assertFalse("the offer ($box) stays off ${s.root.resources.getResourceEntryName(id)} (${rect(part)})", Rect.intersects(box, rect(part)))
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone upright - the offer is clear of the transport`() = offerClearsTheTransport(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone sideways - the offer is clear of the transport`() = offerClearsTheTransport(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun `tablet - the offer is clear of the transport`() = offerClearsTheTransport(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television - the offer keeps the foot where its focused button is`() {
        val s = open(tv = true)
        s.feedback.offer("Resuming from 12:30", "Start over") {}
        lay(s)
        val box = rect(requireNotNull(textView(s.root, "Resuming from 12:30")?.parent as? View))
        assertTrue("low in the picture: $box", box.top > s.height / 2)
    }

    // ---- "Stretched. Tap to reset" -----------------------------------------------------------------

    private fun chipIsReachableAndClear(tv: Boolean, text: String = "Stretched. Tap to reset") {
        val s = open(tv = tv)
        var reset = 0
        s.controls.show()
        s.feedback.controlsShown(true)
        s.feedback.shapeDistorted(text) { reset++ }
        lay(s)
        assertTrue("the chip shows with the row up", s.feedback.shapeChipShown)
        val chip = requireNotNull(textView(s.root, text))
        val box = rect(chip)
        assertTrue("on screen $box of ${s.width}x${s.height}", insideScreen(s, box))
        assertTrue("a thumb target, 48 dp tall", box.height() >= (48 * s.density).toInt() - 1 || tv)
        if (!tv) assertFalse("clear of the disc", Rect.intersects(box, disc(s)))
        assertTrue(s.feedback.isOnShapeChip(box.centerX().toFloat(), box.centerY().toFloat()))
        chip.performClick()
        assertEquals("a tap resets the shape", 1, reset)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone upright - the stretched chip is reachable and clear`() = chipIsReachableAndClear(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone sideways - the stretched chip is reachable and clear`() = chipIsReachableAndClear(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun `tablet - the stretched chip is reachable and clear`() = chipIsReachableAndClear(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television - the stretched chip shows and takes a click`() = chipIsReachableAndClear(tv = true)

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the chip shows for a moment when the shape is chosen, then only with the row up`() {
        val s = open()
        s.controls.hideNow()
        s.feedback.controlsShown(false)
        s.feedback.shapeDistorted("Stretched. Tap to reset") {}
        assertTrue("just chosen", s.feedback.shapeChipShown)
        idleFor(PlayerFeedbackTimes.SHAPE_FLASH_MS + 500)
        assertFalse("gone with the row down", s.feedback.shapeChipShown)
        s.feedback.controlsShown(true)
        assertTrue("back with the row", s.feedback.shapeChipShown)
        s.feedback.shapeDistorted(null) {}
        assertFalse("a straight shape has no chip", s.feedback.shapeChipShown)
    }

    @Test
    fun `chip rule`() {
        assertTrue(ShapeChip.visible(distorted = true, controlsUp = true, justChosen = false))
        assertTrue(ShapeChip.visible(distorted = true, controlsUp = false, justChosen = true))
        assertFalse(ShapeChip.visible(distorted = true, controlsUp = false, justChosen = false))
        assertFalse(ShapeChip.visible(distorted = false, controlsUp = true, justChosen = true))
    }

    // ---- the shape button on an upright phone -----------------------------------------------------

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `upright, the picture shape has a button in the top bar and a tap cycles, a long press opens the page`() {
        val s = open()
        assertTrue("no room on the row upright", s.controls.shapeInTopBar)
        assertFalse(s.controls.shapeOnRow)
        val button = s.root.findViewById<View>(R.id.control_shape_top)
        val box = rect(button)
        assertTrue(insideScreen(s, box))
        assertTrue("48 dp", box.width() >= (48 * s.density).toInt() - 1 && box.height() >= (48 * s.density).toInt() - 1)
        button.performClick()
        assertEquals(1, s.shapes[0])
        button.performLongClick()
        assertEquals(1, s.shapes[1])
        assertEquals("the same place for every route", button, s.controls.shapeAnchor())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `sideways, the shape button is on the row and not in the top bar, with the same long press`() {
        val s = open()
        assertTrue(s.controls.shapeOnRow)
        assertFalse(s.controls.shapeInTopBar)
        val button = s.root.findViewById<View>(R.id.control_shape)
        button.performClick()
        button.performLongClick()
        assertEquals(1, s.shapes[0])
        assertEquals(1, s.shapes[1])
        assertEquals(button, s.controls.shapeAnchor())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television has no top bar button`() {
        val s = open(tv = true)
        assertFalse(s.controls.shapeInTopBar)
        assertTrue(s.controls.shapeOnRow)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a tap on the hidden top bar shape button presses it`() {
        val s = open()
        val box = rect(s.root.findViewById(R.id.control_shape_top))
        s.controls.hideAnimated()
        idleFor(1_000)
        assertTrue(s.controls.actOnHiddenTap(box.centerX().toFloat(), box.centerY().toFloat()))
        assertEquals(1, s.shapes[0])
    }

    // ---- font scale 1.3, long German, Arabic right to left ---------------------------------------

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `font scale 1_3 - the top bar and the chip stay on the screen`() {
        val s = open(fontScale = 1.3f)
        val chipText = "Stretched. Tap to reset"
        s.feedback.controlsShown(true)
        s.feedback.shapeDistorted(chipText) {}
        s.feedback.message("Rotation: locked upright")
        lay(s)
        for (id in listOf(R.id.control_back, R.id.control_shape_top, R.id.control_more)) {
            assertTrue("button ${s.root.resources.getResourceEntryName(id)} on screen", insideScreen(s, rect(s.root.findViewById(id))))
        }
        assertTrue(insideScreen(s, rect(requireNotNull(textView(s.root, chipText)))))
        assertTrue(insideScreen(s, rect(requireNotNull(textView(s.root, "Rotation: locked upright")))))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `long German labels wrap inside the screen and keep clear of the disc`() {
        val s = open(fontScale = 1.3f)
        val chip = "Gestreckt. Zum Zurücksetzen auf das Bildformat tippen, danach läuft es wieder im Originalformat"
        val note = "Bildformat: Original, damit das Bild nicht mehr verzerrt dargestellt wird"
        s.feedback.controlsShown(true)
        s.feedback.shapeDistorted(chip) {}
        s.feedback.message(note)
        s.controls.setCopy("12 Kopien in diesem Chat vorhanden", "1080p")
        lay(s)
        val chipBox = rect(requireNotNull(textView(s.root, chip)))
        val noteBox = rect(requireNotNull(textView(s.root, note)))
        assertTrue("chip $chipBox", insideScreen(s, chipBox))
        assertTrue("note $noteBox", insideScreen(s, noteBox))
        assertFalse(Rect.intersects(chipBox, disc(s)))
        assertFalse(Rect.intersects(noteBox, disc(s)))
        // The row still fits: the pill gives up its words before the round buttons are cut off.
        assertTrue("the row fits", s.controls.rowFits)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `Arabic right to left - the chip stands at the start, the top bar mirrors and nothing leaves the screen`() {
        val s = open(rtl = true)
        val chip = "ممدود. اضغط لإعادة الضبط"
        val note = "شكل الصورة: الأصلي"
        s.feedback.controlsShown(true)
        s.feedback.shapeDistorted(chip) {}
        s.feedback.message(note)
        lay(s)
        val chipBox = rect(requireNotNull(textView(s.root, chip)))
        assertTrue("chip $chipBox on screen", insideScreen(s, chipBox))
        assertTrue("the start of an Arabic screen is its right: $chipBox", chipBox.centerX() > s.width / 2)
        val noteBox = rect(requireNotNull(textView(s.root, note)))
        assertTrue(insideScreen(s, noteBox))
        assertFalse(Rect.intersects(noteBox, disc(s)))
        // The top bar mirrors: back is at the right, More at the left, the shape button between More and the title.
        val back = rect(s.root.findViewById(R.id.control_back))
        val more = rect(s.root.findViewById(R.id.control_more))
        val shape = rect(s.root.findViewById(R.id.control_shape_top))
        assertTrue(back.centerX() > more.centerX())
        assertTrue(shape.centerX() > more.centerX() && shape.centerX() < back.centerX())
        assertNotNull(s.controls.shapeAnchor())
    }
}

/** The chip's flash time, as the feedback holds it (private there). */
private object PlayerFeedbackTimes {
    const val SHAPE_FLASH_MS = 4_000L
}
