package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.VideoGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.time.Duration

/**
 * The player's glass (design/player-glass): one set of figures for every platform, the row with the
 * card of round buttons first and the worded pills after it, and on a phone a top bar of back, the
 * name of the video and the top actions in one card at the end.
 */
@RunWith(RobolectricTestRunner::class)
class PlayerGlassTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> 1_260_000L
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private fun open(tv: Boolean): Pair<FrameLayout, PlayerControls> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root, isTv = tv, player = { player }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {},
        )
        controls.setEpisodesAvailable(true)
        controls.setCopy("1080p")
        controls.show()
        // Two passes: the phone's row fits itself to the first and lays out again.
        repeat(2) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        return root to controls
    }

    private fun left(view: View): Int = IntArray(2).also { view.getLocationOnScreen(it) }[0]

    @Test
    fun `the drawables carry VideoGlass's figures`() {
        val context = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        assertEquals(VideoGlass.Fill.toArgb(), ContextCompat.getColor(context, R.color.player_glass_fill))
        assertEquals(VideoGlass.Edge.toArgb(), ContextCompat.getColor(context, R.color.player_glass_edge))
    }

    @Test
    @Config(qualifiers = "television")
    fun `a television's glass has the sheet's fill and, like its sheets, no hairline`() {
        val context = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        assertEquals(VideoGlass.Fill.toArgb(), ContextCompat.getColor(context, R.color.player_glass_fill))
        assertEquals(Color.TRANSPARENT, ContextCompat.getColor(context, R.color.player_glass_edge))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `a phone puts the card of round buttons on the left and the worded pills on the right`() {
        val (root, _) = open(tv = false)
        val copy = root.findViewById<View>(R.id.control_copy)
        val episodes = root.findViewById<View>(R.id.control_episodes)
        val card = root.findViewById<View>(R.id.controls_buttons)
        val cluster = root.findViewById<View>(R.id.controls_cluster)
        assertEquals("the card starts the row", left(cluster) + cluster.paddingLeft, left(card))
        assertTrue("the card before the pills", left(card) + card.width <= left(copy))
        assertTrue("copy before Episodes", left(copy) < left(episodes))
        // Episodes ends at the row's end, inside the cluster's padding.
        val end = left(cluster) + cluster.width - cluster.paddingRight
        assertEquals("Episodes ends at the row's end", end.toFloat(), (left(episodes) + episodes.width).toFloat(), 2f)
        val gap = left(episodes) - (left(copy) + copy.width)
        assertEquals(root.resources.getDimensionPixelSize(R.dimen.player_pill_gap), gap)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television keeps the card first, where Down from the bar lands`() {
        val (root, _) = open(tv = true)
        val card = root.findViewById<View>(R.id.controls_buttons)
        val episodes = root.findViewById<View>(R.id.control_episodes)
        assertTrue(left(card) < left(episodes))
        assertEquals(R.id.control_subtitles, root.findViewById<View>(R.id.controls_timebar).nextFocusDownId)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `back, then the name with its line under it, then the top actions in one card at the end`() {
        val (root, controls) = open(tv = false)
        controls.setTitle("A long walk by the sea", "Holiday clips")
        shadowOf(Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        val bar = root.findViewById<View>(R.id.controls_topbar)
        val group = root.findViewById<ViewGroup>(R.id.controls_top_group)
        val back = root.findViewById<View>(R.id.control_back)
        val titles = root.findViewById<View>(R.id.controls_top_titles)
        val title = root.findViewById<View>(R.id.controls_title)
        val detail = root.findViewById<View>(R.id.controls_subtitle)
        assertEquals(R.id.controls_topbar, (back.parent as View).id)
        assertEquals(group, root.findViewById<View>(R.id.control_more).parent)
        assertEquals(group, root.findViewById<View>(R.id.control_cast).parent)
        assertEquals(group, root.findViewById<View>(R.id.control_engine).parent)
        val gap = root.resources.getDimensionPixelSize(R.dimen.player_top_gap)
        assertEquals("the name starts a gap after back", gap, left(titles) - (left(back) + back.width))
        assertEquals("the card a gap after the name", gap, left(group) - (left(titles) + titles.width))
        assertEquals("the card ends the bar", left(bar) + bar.width - bar.paddingRight, left(group) + group.width)
        // The name and its line are the top bar's on a phone, the line under the name.
        assertEquals(titles, title.parent)
        assertEquals(titles, detail.parent)
        assertTrue("the line under the name", rect(title).bottom <= rect(detail).top)
        assertTrue("the two lines inside the bar", rect(detail).bottom <= rect(bar).bottom)
        assertEquals("the name reads from back's side in every language", View.TEXT_ALIGNMENT_VIEW_START, title.textAlignment)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television keeps the name over the bar with its line above it`() {
        val (root, controls) = open(tv = true)
        controls.setTitle("A long walk by the sea", "Holiday clips")
        val title = root.findViewById<View>(R.id.controls_title)
        assertEquals(R.id.controls_cluster, (title.parent as View).id)
        assertEquals(0, root.findViewById<ViewGroup>(R.id.controls_top_titles).childCount)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the top button is a back arrow named Back, mirrored right to left`() {
        val (root, _) = open(tv = false)
        val back = root.findViewById<ImageButton>(R.id.control_back)
        assertEquals(R.drawable.ic_arrow_back, shadowOf(back.drawable).createdFromResId)
        assertTrue("the arrow turns round right to left", back.drawable.isAutoMirrored)
        assertEquals(L.commonBack, back.contentDescription.toString())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `a turn sizes the centre discs from the resources of the screen as it is now`() {
        // The activity handles a turn itself and keeps the views it inflated, so the sizes left from the
        // other orientation (here a stand-in 1 px) must give way to this one's on sizeTransport().
        val (root, controls) = open(tv = false)
        val res = root.resources
        val play = root.findViewById<View>(R.id.center_play_pause)
        val jump = root.findViewById<View>(R.id.center_seek_back_frame)
        for (view in listOf(play, jump)) view.layoutParams = view.layoutParams.apply { width = 1; height = 1 }
        (play.layoutParams as ViewGroup.MarginLayoutParams).marginStart = 1
        controls.sizeTransport()
        val side = res.getDimensionPixelSize(R.dimen.player_play_size)
        assertEquals(side, play.layoutParams.width)
        assertEquals(side, play.layoutParams.height)
        assertEquals(res.getDimensionPixelSize(R.dimen.player_seek_size), jump.layoutParams.width)
        assertEquals(res.getDimensionPixelSize(R.dimen.player_center_gap), (play.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
        // The sideways set, not the upright one: play 90dp at xhdpi.
        assertEquals(180, side)
        // One gap along the cluster: a step's disc as far from its jump as the jump from play.
        val column = res.getDimensionPixelSize(R.dimen.player_step_column)
        val step = res.getDimensionPixelSize(R.dimen.player_step_size)
        val stepToJump = (column - step) / 2 + (jump.layoutParams as ViewGroup.MarginLayoutParams).marginStart
        assertEquals(res.getDimensionPixelSize(R.dimen.player_center_gap), stepToJump)
    }

    /** Draws the foot cluster with the bar's dot at [position] of a 1000 ms video. */
    private fun drawFoot(root: View, position: Long): Bitmap {
        val bar = root.findViewById<FineTimeBar>(R.id.controls_timebar)
        bar.isEnabled = true
        bar.setDuration(1_000L)
        bar.setPosition(position)
        val cluster = root.findViewById<View>(R.id.controls_cluster)
        return Bitmap.createBitmap(cluster.width, cluster.height, Bitmap.Config.ARGB_8888).also { cluster.draw(Canvas(it)) }
    }

    /** The dot is whole at the very start and the very end: its outer half lies in the cluster's side padding. */
    private fun dotWholeAtTheEnds() {
        val (root, _) = open(tv = false)
        val cluster = root.findViewById<View>(R.id.controls_cluster)
        val bar = root.findViewById<View>(R.id.controls_timebar)
        val res = root.resources
        val y = bar.top + bar.height / 2
        // Where Media3 puts the track's ends: in from the bar's sides by half the largest dot.
        val reach = (res.getDimensionPixelSize(R.dimen.player_scrubber_dragged) + 1) / 2
        val startX = bar.left + bar.paddingLeft + reach
        val endX = bar.right - bar.paddingRight - reach
        // Half the resting dot's radius out from its centre: inside the dot, past the track's end.
        val out = res.getDimensionPixelSize(R.dimen.player_scrubber) / 4
        // The point this is about: past the cluster's padding edge, where a clip to the padding cuts.
        assertTrue(startX - out < cluster.paddingLeft)
        assertTrue(endX + out >= cluster.width - cluster.paddingRight)
        val start = drawFoot(root, 0L)
        assertTrue("the dot's outer half at the start", Color.alpha(start.getPixel(startX - out, y)) > 200)
        val end = drawFoot(root, 1_000L)
        assertTrue("the dot's outer half at the end", Color.alpha(end.getPixel(endX + out, y)) > 200)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `upright, the drag dot is whole at the very start and the very end`() = dotWholeAtTheEnds()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `sideways, the drag dot is whole at the very start and the very end`() = dotWholeAtTheEnds()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `on a tablet, the drag dot is whole at the very start and the very end`() = dotWholeAtTheEnds()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "ar-w411dp-h891dp-port-night-xhdpi")
    fun `right to left, the drag dot is whole at the very start and the very end`() = dotWholeAtTheEnds()

    /** Only the pieces are the row's: the free picture between them takes the tap that hides the row. */
    private fun freeSpaceIsPicture() {
        val (root, controls) = open(tv = false)
        fun middle(view: View) = rect(view).let { it.exactCenterX() to it.exactCenterY() }
        fun chrome(at: Pair<Float, Float>) = controls.isOnChrome(at.first, at.second)
        val back = root.findViewById<View>(R.id.control_back)
        val play = root.findViewById<View>(R.id.center_play_pause)
        for (id in listOf(R.id.control_back, R.id.control_more, R.id.center_play_pause, R.id.controls_timebar, R.id.controls_buttons, R.id.control_episodes)) {
            assertTrue("${root.resources.getResourceEntryName(id)} is the row's", chrome(middle(root.findViewById(id))))
        }
        // The top bar's far end, past the card of top actions (the start, right to left).
        val bar = rect(root.findViewById(R.id.controls_topbar))
        val farEnd = if (rect(back).centerX() < bar.centerX()) bar.right - 4f * root.resources.displayMetrics.density else bar.left + 4f * root.resources.displayMetrics.density
        assertFalse("the top bar's free end", chrome(farEnd to middle(back).second))
        // Between the play disc and the jump beside it.
        val gap = root.resources.getDimensionPixelSize(R.dimen.player_center_gap)
        assertTrue(gap > 2)
        assertFalse("beside the play disc", chrome(rect(play).left - gap / 2f to middle(play).second))
        // Over the bar, where the name and the times are words, not buttons.
        val timeBar = rect(root.findViewById(R.id.controls_timebar))
        assertFalse("over the bar", chrome(timeBar.exactCenterX() to timeBar.top - 4f))
        // Hidden, nothing is the row's.
        controls.hideNow()
        assertFalse(chrome(middle(back)))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `upright, a tap on the free picture between the pieces is not the row's`() = freeSpaceIsPicture()

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `sideways, a tap on the free picture between the pieces is not the row's`() = freeSpaceIsPicture()

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `on a tablet, a tap on the free picture between the pieces is not the row's`() = freeSpaceIsPicture()

    @Test
    @Config(sdk = [35], qualifiers = "ar-w411dp-h891dp-port-night-xhdpi")
    fun `right to left, a tap on the free picture between the pieces is not the row's`() = freeSpaceIsPicture()

    /** The play disc's buffering spinner, and the bare one that stands in for it with the row down. */
    private fun spinnersMeet() {
        val (root, controls) = open(tv = false)
        val feedback = PlayerFeedback(root, null)
        controls.setBuffering(true)
        feedback.buffering(true)
        feedback.controlsShown(true)
        val bare = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<ProgressBar>().single()
        assertEquals("the row up: only the disc's spinner", View.GONE, bare.visibility)
        // The row going: the bare spinner shows at once, with no beat of nothing between the two.
        controls.hideNow()
        feedback.controlsShown(false)
        assertEquals(View.VISIBLE, bare.visibility)
        // A frame of layout, with the row still laid out under it for the comparison.
        root.findViewById<View>(R.id.player_controls).visibility = View.VISIBLE
        repeat(2) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }
        val disc = root.findViewById<View>(R.id.center_play_pause)
        val ring = root.findViewById<View>(R.id.center_buffering)
        assertEquals("the same disc", rect(disc), rect(bare))
        val inner = rect(bare).let { Rect(it.left + bare.paddingLeft, it.top + bare.paddingTop, it.right - bare.paddingRight, it.bottom - bare.paddingBottom) }
        assertEquals("the same ring", rect(ring), inner)
        // The row coming back: the bare one stays over the disc until the row has faded in.
        feedback.controlsShown(true)
        assertEquals(View.VISIBLE, bare.visibility)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerControls.FADE_IN_MS))
        assertEquals(View.GONE, bare.visibility)
    }

    private fun rect(view: View): Rect = IntArray(2).also { view.getLocationOnScreen(it) }.let { Rect(it[0], it[1], it[0] + view.width, it[1] + view.height) }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `upright, the buffering spinner keeps its size and place as the row goes and comes`() = spinnersMeet()

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `sideways, the buffering spinner keeps its size and place as the row goes and comes`() = spinnersMeet()

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun `on a tablet, the buffering spinner keeps its size and place as the row goes and comes`() = spinnersMeet()

    @Test
    @Config(sdk = [35], qualifiers = "ar-w411dp-h891dp-port-night-xhdpi")
    fun `right to left, the buffering spinner keeps its size and place as the row goes and comes`() = spinnersMeet()

    @Test
    fun `copies run at 15 fps on phones and half that pace on televisions`() {
        assertEquals(66L, PlayerGlass.FRAME_MS)
        assertEquals(PlayerGlass.FRAME_MS, PlayerGlass.restMs(television = false))
        assertEquals(2 * PlayerGlass.FRAME_MS, PlayerGlass.restMs(television = true))
    }

    @Test
    @Config(sdk = [35])
    fun `shared RenderNode blurs once per frame across all glass pieces and cleans up on release`() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val glass = PlayerGlass(root) { true }
        val firstShot = Bitmap.createBitmap(120, 68, Bitmap.Config.ARGB_8888)
        glass.setShotForTest(firstShot)
        val node1 = glass.sharedNode(48f)
        val node2 = glass.sharedNode(48f)
        val node3 = glass.sharedNode(48f)
        assertTrue("shared node created", node1 != null)
        assertTrue("all views share the same RenderNode instance", node1 === node2 && node2 === node3)
        assertEquals("recorded once for one frame", 1, glass.blurRecordings)

        val secondShot = Bitmap.createBitmap(120, 68, Bitmap.Config.ARGB_8888)
        glass.setShotForTest(secondShot)
        val node4 = glass.sharedNode(48f)
        assertTrue("reuses the same RenderNode across frames", node4 === node1)
        assertEquals("re-recorded once when a new copy lands", 2, glass.blurRecordings)

        glass.release()
        assertEquals("cleared on release", null, glass.shot)
        assertEquals("no node returned after release", null, glass.sharedNode(48f))
    }

    @Test
    fun `a copy that never answers is given up, and its late answer is dropped`() {
        var givenUp = 0
        val turn = CopyTurn(Handler(Looper.getMainLooper())) { givenUp++ }
        val stuck = turn.begin()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerGlass.STUCK_MS - 1))
        assertTrue(turn.pending)
        assertEquals(0, givenUp)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1))
        assertFalse(turn.pending)
        assertEquals(1, givenUp)
        // The next copy goes ahead; the stuck one answering late does not end it.
        val next = turn.begin()
        assertFalse(turn.end(stuck))
        assertTrue(turn.pending)
        assertTrue(turn.end(next))
        // Answered in time: nothing is given up.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(1, givenUp)
        // Stopped mid copy: its answer is dropped too.
        val stopped = turn.begin()
        turn.cancel()
        assertFalse(turn.end(stopped))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `the glass let go stays safe through a pause, a show and a second release`() {
        val (root, controls) = open(tv = false)
        controls.release()
        controls.onPlayingChanged()
        controls.setInForeground(false)
        controls.setInForeground(true)
        controls.show()
        controls.release()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        // The pieces keep their glass fill after the blur is let go.
        assertTrue(root.findViewById<View>(R.id.center_play_pause).background != null)
    }
}
