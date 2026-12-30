package com.tmplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipSegment
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The text pill and the offer, which replaced the old gesture text view and the overflow's
 * "Start over" line. Both serve the phone and the television.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerFeedbackTest {

    private lateinit var root: FrameLayout
    private lateinit var feedback: PlayerFeedback

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        root = FrameLayout(activity)
        activity.setContentView(root)
        feedback = PlayerFeedback(root, null)
    }

    private fun visibleTexts(): List<String> {
        val found = mutableListOf<String>()
        fun walk(view: View) {
            if (view.visibility != View.VISIBLE) return
            if (view is TextView && view.text.isNotBlank()) found += view.text.toString()
            (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).forEach { walk(group.getChildAt(it)) } }
        }
        walk(root)
        return found
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun `an offer is withdrawn by its own words only`() {
        feedback.offer("Playing the 720p copy", "Change") {}
        idle(100)
        feedback.dismissOffer("Another line")
        idle(1_000)
        assertTrue("Playing the 720p copy" in visibleTexts())
        feedback.dismissOffer("Playing the 720p copy")
        idle(1_000)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    fun `a message shows its text and goes away by itself`() {
        feedback.message("1.5x")
        idle(100)
        assertEquals(listOf("1.5x"), visibleTexts())
        idle(3_000)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    fun `a hint stays as long as it was asked to`() {
        feedback.message("Double tap to jump", holdMs = 5_000L)
        idle(3_000)
        assertEquals(listOf("Double tap to jump"), visibleTexts())
        idle(3_000)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    fun `the offer carries its button, which runs the action and puts the offer away`() {
        var started = 0
        feedback.offer("Resuming from 12:30", "Start over") { started++ }
        idle(100)
        assertEquals(listOf("Resuming from 12:30", "Start over"), visibleTexts())
        val button = findText(root, "Start over")!!
        button.performClick()
        idle(1_000)
        assertEquals(1, started)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    @Config(qualifiers = "+television")
    fun `a television offer takes neither OK nor the focus in its first second`() {
        feedback.offer("Playback is stuttering", "Switch", focus = true) {}
        idle(100)
        val button = findText(root, "Switch")!!
        assertTrue(feedback.offerUp)
        assertFalse(feedback.offerTakesOk)
        assertFalse(button.isFocused)
        idle(1_000)
        assertTrue(feedback.offerTakesOk)
        assertTrue(button.isFocused)
    }

    @Test
    fun `a finger does not press an offer that has only just come`() {
        var started = 0
        feedback.offer("Resuming from 12:30", "Start over") { started++ }
        idle(100)
        val button = findText(root, "Start over")!!
        tap(button)
        assertEquals(0, started)
        idle(500)
        tap(button)
        idle(1_000)
        assertEquals(1, started)
    }

    private fun tap(view: View) {
        val at = android.os.SystemClock.uptimeMillis()
        for (action in intArrayOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(at, at, action, 1f, 1f, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `an offer left alone goes away on its own`() {
        feedback.offer("Resuming from 12:30", "Start over") {}
        idle(10_000)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    fun `with a screen reader on the offer outlasts its usual time, and waits while the reader is on the button`() {
        val manager = root.context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        feedback.offer("Resuming from 12:30", "Start over") {}
        idle(100)
        val button = findText(root, "Start over")!!
        assertTrue(button.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        idle(60_000)
        assertTrue("Start over" in visibleTexts())
        button.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
        idle(60_000)
        assertTrue(visibleTexts().isEmpty())
    }

    @Test
    @org.robolectric.annotation.Config(sdk = [28])
    fun `below Android 10 a reader gets three times as long`() {
        val manager = root.context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        feedback.offer("Resuming from 12:30", "Start over") {}
        idle(12_000)
        assertTrue("Start over" in visibleTexts())
        idle(15_000)
        assertTrue(visibleTexts().isEmpty())
    }

    private fun findText(view: View, text: String): TextView? {
        if (view is TextView && view.text.toString() == text) return view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) findText(view.getChildAt(i), text)?.let { return it }
        }
        return null
    }

    // From SeekPreviewCardTest.
    // The scrub card over the bar (HX3): the picture with its time under it, or the time alone, at
    // both ends of the bar and in the middle, on a phone upright and sideways and on a television. It
    // must stay whole on the screen and clear of the times (phone) or the title (television). Drawn to
    // `build/device-test/review/seek-card-*.png`.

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

    private val frame: Bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(Color.rgb(0x2E, 0x6F, 0x95))
            drawLine(0f, 180f, 320f, 0f, android.graphics.Paint().apply { color = Color.rgb(0xF2, 0xD1, 0x6B); strokeWidth = 14f })
        }
    }

    private val pictures = object : ScrubThumbnails {
        override fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit) = onFrame(ScrubFrame(frame, positionMs, exact = true))
        override fun release() {}
    }

    /** Only a frame from 1:00 in, as our own storyboard holds after a minute of playing (TP1). */
    private val nearest = object : ScrubThumbnails {
        override fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit) =
            onFrame(ScrubFrame(frame, 60_000, exact = com.tmplayer.data.PreviewFrames.pick(positionMs, listOf(60_000L))?.exact == true))
        override fun release() {}
    }

    private val none = object : ScrubThumbnails {
        override fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit) = onFrame(null)
        override fun release() {}
    }

    private var lastFace: com.tmplayer.data.PreviewFace? = null
    private var lastHint: String? = null

    private fun render(out: String, tv: Boolean, at: Long, source: ScrubThumbnails?): Pair<View, View> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.rgb(0x20, 0x30, 0x40))
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        root.addView(View(activity).apply { id = R.id.overlay_container }, FrameLayout.LayoutParams(-1, -1))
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
        controls.setTitle("The Coast", "S01E04 · Nature Channel")
        controls.thumbnails = source
        // The card itself, as it shows once Trickplay.PICTURES_SHOWN is back on.
        controls.previewsOff = false
        controls.previewPinned = true
        controls.show()
        idle()
        controls.preview(at)
        idle()
        lastFace = controls.previewFace
        lastHint = controls.previewHint
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
        return root to controls.previewCard
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    /** The card is shown, inside the screen on both sides, and above [clear]'s top. */
    private fun check(root: View, card: View, clear: View) {
        assertTrue("card shown", card.visibility == View.VISIBLE)
        val left = card.translationX
        val right = left + card.width
        assertTrue("left edge $left", left >= 0f)
        assertTrue("right edge $right of ${root.width}", right <= root.width)
        val bottom = card.translationY + card.height
        val clearTop = IntArray(2).also { clear.getLocationInWindow(it) }[1]
        assertTrue("card bottom $bottom clears $clearTop", bottom <= clearTop)
    }

    private fun suite(prefix: String, tv: Boolean, source: ScrubThumbnails?, clearId: Int) {
        for ((label, at) in listOf("start" to 0L, "mid" to 1_300_000L, "end" to 2_630_000L)) {
            val (root, card) = render("seek-card-$prefix-$label.png", tv, at, source)
            check(root, card, root.findViewById(clearId))
            // Never a poster: a real frame, the nearest one dimmed with its hint, or the time alone (TP1).
            val face = lastFace
            when (source) {
                pictures -> assertEquals(com.tmplayer.data.PreviewFace.Exact, face)
                nearest -> {
                    // 1:00 is the nearest frame to the start, the middle and the end; none of them its own.
                    assertEquals(com.tmplayer.data.PreviewFace.Nearest, face)
                    assertTrue("hint $lastHint", lastHint?.startsWith("≈ ") == true && lastHint?.endsWith("1:00") == true)
                }
                else -> assertEquals(com.tmplayer.data.PreviewFace.TimeOnly, face)
            }
            if (face != com.tmplayer.data.PreviewFace.Nearest) assertNull(lastHint)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun phoneUpright() = suite("phone-port", tv = false, pictures, R.id.controls_times)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneSideways() = suite("phone-land", tv = false, pictures, R.id.controls_times)

    /** No real frame at all: the time alone on a plain cover, never a poster, never nothing. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun phoneTimeOnly() = suite("phone-time", tv = false, none, R.id.controls_times)

    /** No frame of the moment: the nearest real one, dimmed, with its time in a small hint (TP1). */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
    fun phoneNearest() = suite("phone-nearest", tv = false, nearest, R.id.controls_times)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun televisionNearest() = suite("tv-nearest", tv = true, nearest, R.id.controls_title)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun televisionWithPictures() = suite("tv-frames", tv = true, pictures, R.id.controls_title)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun televisionTimeOnly() = suite("tv-time", tv = true, none, R.id.controls_title)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-night-xhdpi")
    fun televisionPicturesOff() = suite("tv-off", tv = true, null, R.id.controls_title)

    // From PlaybackStatsOverlayTest.
    // The playback stats readout (PR5): never takes focus or a press, costs nothing off, goes away clean.

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun built(tv: Boolean): Triple<FrameLayout, View, PlaybackStatsOverlay> {
        val root = FrameLayout(context)
        val controls = View(context)
        root.addView(controls)
        return Triple(root, controls, PlaybackStatsOverlay(root, controls, tv))
    }

    @Test
    fun `it is off by default and the switch remembers`() = runBlocking {
        val store = SettingsStore(context)
        assertFalse(store.playbackStatsNow())
        store.setPlaybackStats(true)
        assertTrue(store.playbackStatsNow())
        store.setPlaybackStats(false)
        assertFalse(store.playbackStatsNow())
    }

    @Test
    fun `on a phone and a television the box cannot take focus or a press, and sits under the controls`() {
        for (tv in listOf(false, true)) {
            val (root, controls, overlay) = built(tv)
            assertFalse(overlay.view.isFocusable)
            assertFalse(overlay.view.isClickable)
            assertEquals(View.GONE, overlay.view.visibility)
            assertTrue("under the controls", root.indexOfChild(overlay.view) < root.indexOfChild(controls))
        }
    }

    @Test
    fun `it shows its lines, hides on none and lets go of the view`() {
        val (root, _, overlay) = built(tv = false)
        overlay.show(listOf("ExoPlayer", "Dropped 0"))
        assertEquals(View.VISIBLE, overlay.view.visibility)
        assertEquals("ExoPlayer\nDropped 0", overlay.view.text.toString())
        overlay.show(emptyList())
        assertEquals(View.GONE, overlay.view.visibility)
        overlay.release()
        assertNull(overlay.view.parent)
        assertEquals(1, root.childCount)
        // A second release does nothing.
        overlay.release()
    }

    // From SubtitleOfferChipTest.
    // The "subtitles found for you" offer (U5) on the phone and the television.

    private class Built(val root: FrameLayout, val controls: View, val chip: SubtitleOfferChip, val taps: IntArray)

    private fun builtSubtitleOfferChip(tv: Boolean): Built {
        val root = FrameLayout(context)
        val controls = View(context)
        root.addView(controls)
        val taps = IntArray(1)
        return Built(root, controls, SubtitleOfferChip(root, controls, tv) { taps[0]++ }, taps)
    }

    private fun texts(chip: SubtitleOfferChip): List<String> =
        (chip.view as LinearLayout).let { box -> (0 until box.childCount).map { (box.getChildAt(it) as TextView).text.toString() } }

    @Test
    fun `a phone shows the message over the action and a tap takes it`() {
        val b = builtSubtitleOfferChip(tv = false)
        assertFalse(b.chip.isShown)
        b.chip.show("English subtitles from OpenSubtitles", "Not this one, try the next")
        assertTrue(b.chip.isShown)
        assertEquals(listOf("English subtitles from OpenSubtitles", "Not this one, try the next"), texts(b.chip))
        assertTrue(b.chip.view.isClickable)
        b.chip.view.performClick()
        assertEquals(1, b.taps[0])
    }

    @Test
    fun `a television never focuses it and its second line names the key`() {
        val b = builtSubtitleOfferChip(tv = true)
        b.chip.show("Find subtitles over mobile data?", "Find them")
        assertFalse(b.chip.view.isFocusable)
        assertFalse(b.chip.view.isClickable)
        assertEquals("Up: Find them", texts(b.chip)[1])
    }

    @Test
    fun `it sits under the controls, hides, and lets go of the view`() {
        for (tv in listOf(false, true)) {
            val b = builtSubtitleOfferChip(tv)
            assertTrue(b.root.indexOfChild(b.chip.view) < b.root.indexOfChild(b.controls))
            b.chip.show("a", "b")
            // Showing again changes the words and does not stack a second one.
            b.chip.show("c", "d")
            assertEquals(2, b.root.childCount)
            assertEquals("c", texts(b.chip)[0])
            b.chip.hide()
            b.chip.release()
            assertNull(b.chip.view.parent)
            b.chip.release()
        }
    }

    // From ChipSidesRtlTest.
    // The end side chips (Next up, Skip intro) stand clear of the screen's edge both ways round: right
    // to left the end is the left, where a bare right margin left them flush against the edge (R8).
    // The inset split names the side each edge is on.

    private fun root(rtl: Boolean): Pair<FrameLayout, View> {
        val root = FrameLayout(context)
        root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val below = View(context)
        root.addView(below)
        return root to below
    }

    private fun lay(root: FrameLayout) {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 800, 400)
    }

    /** The gap between [view] and the edge it stands at: the left one right to left. */
    private fun endGap(root: FrameLayout, view: View, rtl: Boolean): Int =
        if (rtl) view.left else root.width - view.right

    @Test
    @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    fun `the next up card keeps its margin from the end edge both ways round`() {
        for (rtl in listOf(false, true)) {
            val (root, below) = root(rtl)
            val card = NextUpCard(root, below, tv = false, onHide = {}, onPlay = {})
            card.show("S01E05", 12)
            lay(root)
            assertEquals("rtl=$rtl", NextUpCard.marginPx(root), endGap(root, card.view, rtl))
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    fun `the skip pill keeps its margin from the end edge both ways round`() {
        for (rtl in listOf(false, true)) {
            val (root, below) = root(rtl)
            val pill = SkipPill(root, below, tv = false, onSkip = {})
            pill.show(SkipSegment(SkipKind.entries.first(), 0, 60_000))
            lay(root)
            assertEquals("rtl=$rtl", NextUpCard.marginPx(root), endGap(root, pill.view, rtl))
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    fun `an inset counts at the start or the end by the reading direction`() {
        assertEquals(SideInsets(start = 10, end = 40), SideInsets.of(left = 10, right = 40, rtl = false))
        assertEquals(SideInsets(start = 40, end = 10), SideInsets.of(left = 10, right = 40, rtl = true))
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    fun `a margin set at the end or the start is read by the layout`() {
        val (root, below) = root(rtl = true)
        val card = NextUpCard(root, below, tv = false, onHide = {}, onPlay = {})
        card.show("S01E05", 12)
        (card.view.layoutParams as FrameLayout.LayoutParams).let { SideInsets.atEnd(it, 70) }
        card.view.requestLayout()
        lay(root)
        assertEquals(70, card.view.left)
    }
}
