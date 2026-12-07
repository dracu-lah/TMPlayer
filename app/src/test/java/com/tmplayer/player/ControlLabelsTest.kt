package com.tmplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import com.tmplayer.i18n.L
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * R5 (Raju steps 6.2 and 6.3): the words under the six icons for the first three openings of the
 * player, back and forward ten beside play, on a phone held upright and sideways and on a television,
 * at the system font and at twice it. The pictures go to `build/device-test/review/labels-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlLabelsTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> 1_260_000L
            "getBufferedPosition" -> 1_700_000L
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

    private var seeks = mutableListOf<Boolean>()

    private class Shown(val controls: PlayerControls, val root: FrameLayout, val activity: FragmentActivity)

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private fun render(out: String, tv: Boolean, labels: Boolean, fontScale: Float = 1f): Shown {
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.rgb(0x20, 0x30, 0x40))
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
            onSeekButton = { seeks += it },
            showLabels = labels,
        )
        controls.show()
        idle()
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
        return Shown(controls, root, activity)
    }

    private fun text(shown: Shown, id: Int) = shown.root.findViewById<TextView>(id)

    /** Each visible word sits under its icon, whole (never cut to an ellipsis) and inside its slot. */
    private fun assertWordsUnderTheirIcons(shown: Shown, ids: List<Pair<Int, Int>>) {
        for ((button, label) in ids) {
            val icon = shown.root.findViewById<View>(button)
            val word = text(shown, label)
            assertEquals("the word shows", View.VISIBLE, word.visibility)
            assertTrue("${word.text} sits under its icon", word.top >= icon.bottom)
            assertTrue("${word.text} is not cut short", word.layout.getEllipsisCount(0) == 0)
            val slot = word.parent as View
            assertTrue("${word.text} fits its slot", word.left >= 0 && word.right <= slot.width)
        }
    }

    private val phoneRow = listOf(
        R.id.control_subtitles to R.id.label_subtitles,
        R.id.control_audio to R.id.label_audio,
        R.id.control_speed to R.id.label_speed,
        R.id.control_rotate to R.id.label_rotate,
    )

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone held upright at the system font`() {
        val shown = render("labels-phone-upright-1x.png", tv = false, labels = true)
        assertWordsUnderTheirIcons(shown, phoneRow)
        assertEquals("Subtitles", text(shown, R.id.label_subtitles).text.toString())
        assertEquals("Sound", text(shown, R.id.label_audio).text.toString())
        assertEquals("Speed", text(shown, R.id.label_speed).text.toString())
        assertEquals("Rotate", text(shown, R.id.label_rotate).text.toString())
        assertCentreFits(shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone held upright at twice the system font`() {
        val shown = render("labels-phone-upright-2x.png", tv = false, labels = true, fontScale = 2f)
        assertWordsUnderTheirIcons(shown, phoneRow)
        // The words stop growing at the cap, so a word under six icons never outgrows the row.
        val density = shown.activity.resources.displayMetrics.density
        assertEquals(ControlLabels.textPx(density, 2f), text(shown, R.id.label_speed).textSize, 0.5f)
        assertEquals(ControlLabels.TEXT_SP * density * ControlLabels.MAX_FONT_SCALE, text(shown, R.id.label_speed).textSize, 0.5f)
        assertCentreFits(shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `the narrowest phone keeps back, play and forward on the screen at twice the font`() {
        val shown = render("labels-phone-narrow-2x.png", tv = false, labels = true, fontScale = 2f)
        assertCentreFits(shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone held sideways carries the shape and the lock with their words`() {
        val shown = render("labels-phone-sideways-1x.png", tv = false, labels = true)
        assertWordsUnderTheirIcons(shown, phoneRow + listOf(R.id.control_shape to R.id.label_shape, R.id.control_lock to R.id.label_lock))
        // The word under the shape button is the shape in force.
        assertEquals(VideoScaleLabels.fit, text(shown, R.id.label_shape).text.toString())
        shown.controls.setShape(VideoScale.Crop)
        assertEquals(VideoScale.Crop.label, text(shown, R.id.label_shape).text.toString())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `phone held sideways at twice the font`() {
        val shown = render("labels-phone-sideways-2x.png", tv = false, labels = true, fontScale = 2f)
        assertWordsUnderTheirIcons(shown, phoneRow + listOf(R.id.control_shape to R.id.label_shape, R.id.control_lock to R.id.label_lock))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun `television shows the same words, without the rotate and the lock it does not have`() {
        val shown = render("labels-tv-1x.png", tv = true, labels = true)
        assertWordsUnderTheirIcons(
            shown,
            listOf(
                R.id.control_subtitles to R.id.label_subtitles,
                R.id.control_audio to R.id.label_audio,
                R.id.control_speed to R.id.label_speed,
                R.id.control_shape to R.id.label_shape,
            ),
        )
        assertEquals(View.GONE, (shown.root.findViewById<View>(R.id.control_rotate).parent as View).visibility)
        assertCentreFits(shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun `television at twice the font`() {
        val shown = render("labels-tv-2x.png", tv = true, labels = true, fontScale = 2f)
        assertWordsUnderTheirIcons(shown, listOf(R.id.control_subtitles to R.id.label_subtitles, R.id.control_speed to R.id.label_speed))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `after the third opening the icons are alone again, and the names stay for TalkBack and a long press`() {
        val shown = render("labels-phone-upright-off.png", tv = false, labels = false)
        for (id in listOf(R.id.label_subtitles, R.id.label_audio, R.id.label_speed, R.id.label_rotate, R.id.label_shape, R.id.label_lock)) {
            assertEquals(View.GONE, text(shown, id).visibility)
        }
        assertFalse(shown.controls.labelsShown)
        assertEquals(L.playerAudio, shown.root.findViewById<View>(R.id.control_audio).contentDescription.toString())
        shown.controls.setLabelsShown(true)
        assertEquals(View.VISIBLE, text(shown, R.id.label_subtitles).visibility)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `back and forward ten sit either side of play and each jumps once`() {
        val shown = render("labels-phone-upright-skip.png", tv = false, labels = false)
        val back = shown.root.findViewById<View>(R.id.center_seek_back)
        val play = shown.root.findViewById<View>(R.id.center_play_pause)
        val forward = shown.root.findViewById<View>(R.id.center_seek_forward)
        assertTrue(back.isShown && forward.isShown)
        assertTrue("back is left of play", leftOf(back, play))
        assertTrue("forward is right of play", leftOf(play, forward))
        assertEquals("10", text(shown, R.id.center_seek_back_text).text.toString())
        assertEquals("10", text(shown, R.id.center_seek_forward_text).text.toString())
        assertEquals("Back 10 seconds", back.contentDescription.toString())
        assertEquals("Forward 10 seconds", forward.contentDescription.toString())
        assertTrue("a thumb reaches it", back.width >= (48 * shown.activity.resources.displayMetrics.density).toInt())
        back.performClick()
        forward.performClick()
        assertEquals(listOf(false, true), seeks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun `on the television the remote walks from play to the skip buttons and back to the bar`() {
        val shown = render("labels-tv-skip.png", tv = true, labels = false)
        val back = shown.root.findViewById<View>(R.id.center_seek_back)
        val play = shown.root.findViewById<View>(R.id.center_play_pause)
        val forward = shown.root.findViewById<View>(R.id.center_seek_forward)
        assertTrue(back.isShown && forward.isShown && back.isFocusable && forward.isFocusable)
        // The remote's first key takes the window out of touch mode, as on a television.
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            shown.activity.window.decorView.parent, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        assertEquals(forward, play.focusSearch(View.FOCUS_RIGHT))
        assertEquals(back, play.focusSearch(View.FOCUS_LEFT))
        assertEquals(R.id.controls_timebar, back.nextFocusDownId)
        assertEquals(R.id.controls_timebar, forward.nextFocusDownId)
        forward.performClick()
        assertEquals(listOf(true), seeks)
    }

    @Test
    fun `the words are counted per opening of the player, three times, and remembered`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("player_control_labels", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(listOf(true, true, true, false, false), List(5) { ControlLabels.takeSession(context) })
        assertEquals(3, context.getSharedPreferences("player_control_labels", Context.MODE_PRIVATE).getInt("sessions", -1))
        // A damaged count (negative, huge) reads as something sane and never throws.
        context.getSharedPreferences("player_control_labels", Context.MODE_PRIVATE).edit().putInt("sessions", -9).commit()
        assertTrue(ControlLabels.takeSession(context))
        context.getSharedPreferences("player_control_labels", Context.MODE_PRIVATE).edit().putInt("sessions", 9_999).commit()
        assertFalse(ControlLabels.takeSession(context))
        assertFalse("no store, no words", ControlLabels.takeSession(null as android.content.SharedPreferences?))
        assertTrue(ControlLabels.shows(0) && ControlLabels.shows(2) && !ControlLabels.shows(3))
        assertEquals(3, ControlLabels.after(3))
    }

    @Test
    fun `the words follow the system font up to a cap and never shrink below the base`() {
        assertEquals(11f * 3f, ControlLabels.textPx(3f, 1f), 0.001f)
        assertEquals(11f * 3f * 1.3f, ControlLabels.textPx(3f, 2f), 0.001f)
        assertEquals(11f * 3f, ControlLabels.textPx(3f, 0.8f), 0.001f)
    }

    private fun leftOf(a: View, b: View): Boolean {
        val pa = IntArray(2)
        val pb = IntArray(2)
        a.getLocationOnScreen(pa)
        b.getLocationOnScreen(pb)
        return pa[0] + a.width <= pb[0]
    }

    /** The centre cluster, with episode steps and the two skips, is whole on the screen. */
    private fun assertCentreFits(shown: Shown) {
        val width = shown.activity.resources.displayMetrics.widthPixels
        for (id in listOf(R.id.center_seek_back, R.id.center_play_pause, R.id.center_seek_forward)) {
            val at = IntArray(2)
            val view = shown.root.findViewById<View>(id)
            view.getLocationOnScreen(at)
            assertTrue("view $id starts on the screen", at[0] >= 0)
            assertTrue("view $id ends on the screen", at[0] + view.width <= width)
        }
    }

    /** The default word for Fit, to compare against without reaching into the catalog twice. */
    private object VideoScaleLabels {
        val fit: String get() = VideoScale.Fit.label
    }

    // Merged in from SkipGlyphRenderTest (tests moved unchanged).
    // The back and forward buttons beside play (user, 2026-12-06: "the 10s forward and backward icons look
    // broken"). Measured from the pixels, not guessed, on a phone at 360 and 393 dp, a tablet and a
    // television at 720p and 1080p, at the system font and 1.3 times it, mirrored and not, for every
    // step the settings offer (5, 10, 15, 30) and one more:
    //
    // - the figure's ink is centred in the arrow's circle (the circle's centre sits a twenty-fourth
    // below the vector's middle, which a centred text box misses), and inside its inner edge;
    // - the figure is the REAL step, and the spoken name carries the same number;
    // - the glyph follows the button's focus: a focused centre button rings its dark disc in white, so
    // the arrow and the figure both stay white (the arrow was turning near-black on the dark disc);
    // - the arrows keep the timeline's direction in every language: back on the left, forward on the right.
    //
    // Pictures of every size go to `build/device-test/review/skip-*.png`, four times enlarged.

    private val steps = listOf(5, 10, 15, 30, 60)

    private class ShownSkipGlyph(val controls: PlayerControls, val root: FrameLayout, val activity: FragmentActivity, val density: Float)

    private fun idleSkipGlyph() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private fun show(tv: Boolean, fontScale: Float = 1f, rtl: Boolean = false): ShownSkipGlyph {
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.rgb(0x20, 0x30, 0x40))
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        // As PlayerActivity does: the views follow the app's language.
        activity.findViewById<View>(android.R.id.content).layoutDirection = layoutDirectionFor(rtl)
        val controls = PlayerControls(
            root = root, isTv = tv, player = { player }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {}, onSeekButton = {},
        )
        controls.show()
        idleSkipGlyph()
        return ShownSkipGlyph(controls, root, activity, activity.resources.displayMetrics.density)
    }

    private fun frame(shown: ShownSkipGlyph, forward: Boolean) =
        shown.root.findViewById<View>(if (forward) R.id.center_seek_forward_frame else R.id.center_seek_back_frame)

    private fun button(shown: ShownSkipGlyph, forward: Boolean) =
        shown.root.findViewById<ImageButton>(if (forward) R.id.center_seek_forward else R.id.center_seek_back)

    private fun figure(shown: ShownSkipGlyph, forward: Boolean) =
        shown.root.findViewById<TextView>(if (forward) R.id.center_seek_forward_text else R.id.center_seek_back_text)

    /** A bitmap of [view] alone. */
    private fun draw(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private class Ink(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val cx get() = (left + right + 1) / 2f
        val cy get() = (top + bottom + 1) / 2f
    }

    /** The box of every pixel that is clearly drawn (alpha over a quarter), or null for none. */
    private fun ink(bitmap: Bitmap, keep: (Int) -> Boolean = { true }): Ink? {
        var l = Int.MAX_VALUE
        var t = Int.MAX_VALUE
        var r = -1
        var b = -1
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            if (Color.alpha(p) > 64 && keep(p)) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > b) b = y
            }
        }
        return if (r < 0) null else Ink(l, t, r, b)
    }

    /**
     * The arrow alone and the figure alone, each on a clear ground, for one button: the disc is taken
     * off and the other layer made invisible while the first is drawn.
     */
    private class Layers(val arrow: Bitmap, val figure: Bitmap)

    private fun layers(shown: ShownSkipGlyph, forward: Boolean): Layers {
        val frame = frame(shown, forward)
        val button = button(shown, forward)
        val figure = figure(shown, forward)
        val disc = button.background
        button.background = null
        figure.visibility = View.INVISIBLE
        val arrow = draw(frame)
        figure.visibility = View.VISIBLE
        button.imageAlpha = 0
        val digits = draw(frame)
        button.imageAlpha = 255
        button.background = disc
        return Layers(arrow, digits)
    }

    /** Where the arrow's circle is, read from its own ink: the open ring's widest span and its lowest point. */
    private class Ring(val cx: Float, val cy: Float, val outer: Float) {
        val inner get() = outer * 6f / 8f
    }

    private fun ring(arrow: Bitmap): Ring {
        val box = checkNotNull(ink(arrow)) { "the arrow draws something" }
        val outer = (box.right - box.left + 1) / 2f
        return Ring(box.cx, box.bottom + 1 - outer, outer)
    }

    private fun assertFigureCentred(shown: ShownSkipGlyph, forward: Boolean, seconds: Int, what: String) {
        val layers = layers(shown, forward)
        val ring = ring(layers.arrow)
        val digits = checkNotNull(ink(layers.figure)) { "$what: the figure $seconds draws something" }
        val tolerance = 0.5f * shown.density
        val dx = digits.cx - ring.cx
        val dy = digits.cy - ring.cy
        assertTrue("$what $seconds: figure ${"%.2f".format(dx)} px sideways of the circle's centre (limit ${"%.2f".format(tolerance)})", abs(dx) <= tolerance)
        // The arrowhead stands in the ring's top, so the figure sits a little LOW of the ring's centre (SkipGlyph),
        // never above it: between half a dp above and two dp below.
        assertTrue("$what $seconds: figure ${"%.2f".format(dy)} px from the circle's centre vertically (allowed ${-tolerance} to ${4 * tolerance})", dy >= -tolerance && dy <= 4 * tolerance)
        // The figure never touches the arrow: no figure pixel within a pixel of an arrow pixel.
        var touching = 0
        for (y in 0 until layers.figure.height) for (x in 0 until layers.figure.width) {
            if (Color.alpha(layers.figure.getPixel(x, y)) <= 64) continue
            for (oy in -1..1) for (ox in -1..1) {
                val nx = x + ox
                val ny = y + oy
                if (nx in 0 until layers.arrow.width && ny in 0 until layers.arrow.height && Color.alpha(layers.arrow.getPixel(nx, ny)) > 64) touching++
            }
        }
        assertEquals("$what $seconds: the figure touches the arrow in $touching places", 0, touching)
        // Every corner of the figure's box is inside the ring's inner edge, so it never touches the stroke.
        for ((x, y) in listOf(digits.left to digits.top, digits.right to digits.top, digits.left to digits.bottom, digits.right to digits.bottom)) {
            val reach = hypot(x + 0.5f - ring.cx, y + 0.5f - ring.cy)
            assertTrue("$what $seconds: the figure's corner is ${"%.1f".format(reach)} px from the centre, the ring's inner edge is ${"%.1f".format(ring.inner)}", reach <= ring.inner)
        }
    }

    /** The picture: the cluster's two buttons for every step, enlarged, on the picture's grey. */
    private fun sheet(shown: ShownSkipGlyph, out: String) {
        val scale = 4
        val frames = steps.flatMap { n ->
            shown.controls.setSeekStep(n)
            idleSkipGlyph()
            listOf(false, true).map { draw(frame(shown, it)) }
        }
        val w = frames.first().width
        val h = frames.first().height
        val sheet = Bitmap.createBitmap(w * 2 * scale, h * steps.size * scale, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(0x70, 0x70, 0x78))
        frames.forEachIndexed { i, frame ->
            val scaled = Bitmap.createScaledBitmap(frame, w * scale, h * scale, true)
            canvas.drawBitmap(scaled, ((i % 2) * w * scale).toFloat(), ((i / 2) * h * scale).toFloat(), null)
        }
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun checkSize(shown: ShownSkipGlyph, label: String, out: String) {
        for (n in steps) {
            shown.controls.setSeekStep(n)
            idleSkipGlyph()
            for (forward in listOf(false, true)) {
                assertEquals("the figure is the step", n.toString(), figure(shown, forward).text.toString())
                assertFigureCentred(shown, forward, n, "$label ${if (forward) "forward" else "back"}")
            }
            assertEquals(L.playerSkipBackButton(n), button(shown, false).contentDescription.toString())
            assertEquals(L.playerSkipForwardButton(n), button(shown, true).contentDescription.toString())
            assertTrue("the number is in the spoken name", button(shown, false).contentDescription.contains(n.toString()))
        }
        sheet(shown, out)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xxhdpi")
    fun `phone 360 dp`() = checkSize(show(tv = false), "phone 360", "skip-phone-360.png")

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h852dp-port-night-xxhdpi")
    fun `phone 393 dp`() = checkSize(show(tv = false), "phone 393", "skip-phone-393.png")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone at font 1_3`() = checkSize(show(tv = false, fontScale = 1.3f), "phone font 1.3", "skip-phone-font13.png")

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun `tablet`() = checkSize(show(tv = false), "tablet", "skip-tablet.png")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television 1080p`() = checkSize(show(tv = true), "tv 1080p", "skip-tv-1080.png")

    @Test
    @Config(sdk = [35], qualifiers = "w640dp-h360dp-land-television-night-xhdpi")
    fun `television 720p`() = checkSize(show(tv = true), "tv 720p", "skip-tv-720.png")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `back stays on the left and forward on the right in a right to left language`() {
        for (rtl in listOf(false, true)) {
            val shown = show(tv = false, rtl = rtl)
            val back = frame(shown, false)
            val play = shown.root.findViewById<View>(R.id.center_play_pause)
            val forward = frame(shown, true)
            val at = { v: View -> IntArray(2).also { v.getLocationOnScreen(it) }[0] }
            assertTrue("rtl=$rtl: back is left of play", at(back) < at(play))
            assertTrue("rtl=$rtl: forward is right of play", at(play) < at(forward))
            checkSize(shown, "rtl=$rtl", "skip-phone-${if (rtl) "rtl" else "ltr"}.png")
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a focused button keeps its arrow and its figure white on the dark disc`() {
        val shown = show(tv = true)
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            shown.activity.window.decorView.parent, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        for (forward in listOf(false, true)) {
            val button = button(shown, forward)
            val before = layers(shown, forward)
            assertTrue(button.requestFocus())
            idleSkipGlyph()
            val after = layers(shown, forward)
            val arrowWas = checkNotNull(ink(before.arrow))
            val arrowNow = checkNotNull(ink(after.arrow))
            assertEquals("the arrow stays where it was", arrowWas.cx, arrowNow.cx, 0.01f)
            // The brightest part of what is drawn: white, not the near-black a filled focus would turn it.
            val luminance = { bitmap: Bitmap ->
                var best = 0
                for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                    val p = bitmap.getPixel(x, y)
                    if (Color.alpha(p) > 200) best = maxOf(best, (Color.red(p) + Color.green(p) + Color.blue(p)) / 3)
                }
                best
            }
            assertTrue("the focused arrow is white (${luminance(after.arrow)})", luminance(after.arrow) >= 240)
            assertTrue("the focused figure is white (${luminance(after.figure)})", luminance(after.figure) >= 240)
            val bright = { bitmap: Bitmap -> (0 until bitmap.height).sumOf { y -> (0 until bitmap.width).count { x -> Color.alpha(bitmap.getPixel(x, y)) > 200 } } }
            assertTrue("the focused arrow keeps its full ink", bright(after.arrow) > 0 && bright(after.arrow) >= bright(before.arrow) * 9 / 10)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the corner window's button carries the same arrow and figure`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        for (forward in listOf(false, true)) {
            val bitmap = checkNotNull(SkipGlyph.bitmap(context, forward, 30, 96)) { "the glyph draws" }
            val box = checkNotNull(ink(bitmap))
            assertTrue("the arrow spans most of the square", box.right - box.left >= 96 * 15 / 24)
            // The figure's place: ink in the middle of the ring, under the arrowhead.
            var inside = 0
            for (y in (96 * 12.5f / 24).toInt()..(96 * 15f / 24).toInt()) for (x in (96 * 8f / 24).toInt()..(96 * 16f / 24).toInt()) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 64) inside++
            }
            assertTrue("the figure's ink is in the ring ($inside)", inside > 20)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the step comes from the setting and a damaged value reads as ten`() {
        val shown = show(tv = false)
        shown.controls.setSeekStep(30)
        assertEquals("30", figure(shown, false).text.toString())
        assertEquals(L.playerSkipForwardButton(30), button(shown, true).contentDescription.toString())
        for (bad in listOf(0, -5, 100_000)) {
            shown.controls.setSeekStep(bad)
            assertEquals("10", figure(shown, true).text.toString())
        }
    }
}
