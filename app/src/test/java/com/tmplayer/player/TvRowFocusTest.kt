package com.tmplayer.player

import android.graphics.Rect
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipSegment
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 * The television's row and its remote: where focus lands when the row comes up with Down, where it
 * returns after a sheet closes, and the Next episode button.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TvRowFocusTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            else -> null
        }
    } as Player

    private var played: MediaItem? = null

    private fun row(): Pair<PlayerControls, View> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = true,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = { played = it },
        )
        return controls to root
    }

    private fun episode(id: Long) = MediaItem(
        chatId = 1L, messageId = id, fileId = id.toInt(), title = "Show S01E0$id", sizeBytes = 1L,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    @Test
    fun `the row raised by the bar key keeps the focus on the scrub bar`() {
        val (controls, root) = row()
        controls.show()
        assertTrue(root.findViewById<View>(R.id.controls_timebar).isFocused)
    }

    @Test
    fun `Down over the bare picture raises the row with the first button focused`() {
        val (controls, root) = row()
        controls.show(focusButtons = true)
        assertTrue(root.findViewById<View>(R.id.control_subtitles).isFocused)
        assertFalse(root.findViewById<View>(R.id.controls_timebar).isFocused)
    }

    @Test
    fun `a picker closing puts the remote back on the button that opened it`() {
        val (controls, root) = row()
        controls.show()
        val speed = root.findViewById<View>(R.id.control_speed)
        assertTrue(speed.requestFocus())
        // The picker takes the focus away, as a sheet over the row does.
        root.findViewById<View>(R.id.control_subtitles).requestFocus()
        speed.requestFocus()
        root.findViewById<View>(R.id.controls_timebar).requestFocus()
        // The last row button the remote stood on was the speed button.
        controls.focusRow()
        assertTrue("back on the speed button", speed.isFocused)
    }

    @Test
    fun `every button of the row, words under it or not, is the one the remote returns to`() {
        // PL-8 with the words under the icons: the labelled buttons sit in slots, so the row's own
        // test for "a button of mine" has to see through them.
        for (id in listOf(R.id.control_subtitles, R.id.control_audio, R.id.control_speed, R.id.control_shape, R.id.control_tv_more)) {
            val (controls, root) = row()
            controls.setLabelsShown(true)
            controls.show()
            val button = root.findViewById<View>(id)
            assertTrue("button $id can take the focus", button.requestFocus())
            root.findViewById<View>(R.id.controls_timebar).requestFocus()
            controls.focusRow()
            assertTrue("back on button $id", button.isFocused)
        }
    }

    @Test
    fun `with no button visited the first one gets the focus`() {
        val (controls, root) = row()
        controls.show()
        controls.focusRow()
        assertTrue(root.findViewById<View>(R.id.control_subtitles).isFocused)
    }

    @Test
    fun `a fresh appearance of the row forgets the old button`() {
        val (controls, root) = row()
        controls.show()
        root.findViewById<View>(R.id.control_speed).requestFocus()
        controls.hideAnimated()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        controls.show()
        controls.focusRow()
        assertTrue(root.findViewById<View>(R.id.control_subtitles).isFocused)
    }

    @Test
    fun `Next episode shows with a next episode, plays it and goes without one`() {
        val (controls, root) = row()
        controls.show()
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        assertEquals(View.GONE, next.visibility)
        controls.setEpisodes(null, episode(2), "", "Next: S01E02", "", "S01E02")
        assertEquals(View.VISIBLE, next.visibility)
        assertEquals("Next: S01E02", next.contentDescription)
        assertTrue(next.isFocusable)
        next.performClick()
        assertEquals(2L, played?.messageId)
        // A single episode, or the last one: no button.
        controls.setEpisodes(null, null, "", "", "", "")
        assertEquals(View.GONE, next.visibility)
    }

    @Test
    fun `Previous episode shows left of Next with an earlier episode, plays it and goes on the first one`() {
        val (controls, root) = row()
        controls.show()
        val previous = root.findViewById<View>(R.id.control_tv_previous_episode)
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        assertEquals(View.GONE, previous.visibility)
        controls.setEpisodes(episode(1), episode(3), "Previous: S01E01", "Next: S01E03", "S01E01", "S01E03")
        assertEquals(View.VISIBLE, previous.visibility)
        assertEquals("Previous: S01E01", previous.contentDescription)
        assertTrue(previous.isFocusable)
        val row = previous.parent as android.view.ViewGroup
        assertEquals("Previous sits just before Next", row.indexOfChild(next) - 1, row.indexOfChild(previous))
        previous.performClick()
        assertEquals(1L, played?.messageId)
        // The first episode: no Previous, Next stays.
        controls.setEpisodes(null, episode(2), "", "Next", "", "")
        assertEquals(View.GONE, previous.visibility)
        assertEquals(View.VISIBLE, next.visibility)
    }

    @Test
    fun `the television row reads Previous, Next, Subtitles, Audio, Speed, Shape, More`() {
        val (controls, root) = row()
        controls.show()
        controls.setEpisodes(episode(1), episode(3), "Previous: S01E01", "Next: S01E03", "S01E01", "S01E03")
        val buttons = root.findViewById<ViewGroup>(R.id.controls_buttons)
        val wanted = listOf(
            R.id.control_tv_previous_episode, R.id.control_tv_next_episode, R.id.control_subtitles,
            R.id.control_audio, R.id.control_speed, R.id.control_shape, R.id.control_tv_more,
        )
        val shown = mutableListOf<Int>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v.id in wanted) shown.add(v.id)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(buttons)
        assertEquals(wanted, shown)
    }

    @Test
    fun `Right from Previous lands on Next and Left from Next on Previous`() {
        val (controls, root) = row()
        controls.show()
        val previous = root.findViewById<View>(R.id.control_tv_previous_episode)
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        controls.setEpisodes(episode(1), episode(3), "Previous", "Next", "", "")
        repeat(5) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        assertTrue(previous.requestFocus())
        assertTrue(previous.focusSearch(View.FOCUS_RIGHT) === next)
        assertTrue(next.focusSearch(View.FOCUS_LEFT) === previous)
    }

    @Test
    fun `with the episode buttons hidden they never show and the remote walks the rest of the row`() {
        val (controls, root) = row()
        controls.show()
        val previous = root.findViewById<View>(R.id.control_tv_previous_episode)
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        val subtitles = root.findViewById<View>(R.id.control_subtitles)
        controls.episodeButtonsShown = false
        controls.setEpisodes(episode(1), episode(3), "Previous", "Next", "", "")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(View.GONE, previous.visibility)
        assertEquals(View.GONE, next.visibility)
        controls.focusRow()
        assertTrue("first button of the row is Subtitles", subtitles.isFocused)
        val left = subtitles.focusSearch(View.FOCUS_LEFT)
        assertTrue("nothing hidden to the left", left !== previous && left !== next)
        assertTrue(subtitles.focusSearch(View.FOCUS_RIGHT) === root.findViewById<View>(R.id.control_audio))
    }

    @Test
    fun `hiding the episode buttons under the remote keeps it on the row, showing them brings them back`() {
        val (controls, root) = row()
        controls.show()
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        controls.setEpisodes(null, episode(2), "", "Next: S01E02", "", "")
        assertTrue("shown by default", controls.episodeButtonsShown && next.visibility == View.VISIBLE)
        assertTrue(next.requestFocus())
        controls.episodeButtonsShown = false
        assertEquals(View.GONE, next.visibility)
        val now = root.findFocus()
        assertTrue("focus stays on the row", now != null && now !== next)
        controls.episodeButtonsShown = true
        assertEquals(View.VISIBLE, next.visibility)
        assertEquals("Next: S01E02", next.contentDescription)
        next.performClick()
        assertEquals(2L, played?.messageId)
    }

    @Test
    fun `the remote on Next episode when it goes lands back on the row`() {
        val (controls, root) = row()
        controls.show()
        val next = root.findViewById<View>(R.id.control_tv_next_episode)
        controls.setEpisodes(null, episode(2), "", "Next", "", "")
        assertTrue(next.requestFocus())
        controls.setEpisodes(null, null, "", "", "", "")
        val now = root.findFocus()
        assertTrue("focus stays on the row", now != null && now !== next)
        assertNull(played)
    }

    /**
     * WP-04 (engineer correction 19): the type floor makes the words under the row's icons 14 sp and
     * the system font may be 1.3 on top. `fitRow` and `giveUp` drop buttons silently on a phone when
     * text grows; the television's row must give none up: the five buttons stay shown, each with
     * room, and the whole row stays inside the 960 dp screen and its 48 dp safe sides (WP-05).
     */
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `no button of the television row is given up at 960 dp and font 1_3`() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        try {
            val (controls, root) = row()
            controls.setLabelsShown(true)
            controls.show()
            repeat(10) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
            val density = root.resources.displayMetrics.density
            assertEquals(960f, root.width / density, 1f)
            for (id in listOf(R.id.control_subtitles, R.id.control_audio, R.id.control_speed, R.id.control_shape, R.id.control_tv_more)) {
                val button = root.findViewById<View>(id)
                assertTrue("button $id is shown", button.isShown)
                assertTrue("button $id has room (${button.width} x ${button.height} px)", button.width > 0 && button.height > 0)
                val at = IntArray(2).also { button.getLocationInWindow(it) }
                // WP-05: inside the 48 dp sides of the safe area, with the wider margins.
                assertTrue("button $id starts inside the 48 dp side (${at[0] / density} dp)", at[0] >= 48 * density)
                assertTrue("button $id ends inside the 48 dp side", at[0] + button.width <= root.width - 48 * density)
            }
            // The words under the icons are the floor's 14 sp, grown by the 1.3 font.
            val word = root.findViewById<android.widget.TextView>(R.id.label_speed)
            assertEquals(14f * 1.3f * density, word.textSize, 0.5f)
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(1f)
        }
    }

    // From PlayerSafeAreaRenderTest.
    // WP-05: on a television every control of the player stands inside the 5 percent title safe area,
    // 48 dp from the sides and 27 dp from the top and bottom: the row, the title and bar, the clock,
    // the corner chips, the next-up card, the skip pill and the "Back to" chip. Drawn at 960 x 540 dp
    // (1080p at density 2) and at 1920 x 1080 dp (density 1), the row up with every button and its
    // words. A phone keeps the figures it always had.

    private val playerPlayerSafeArea = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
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

    @After
    fun tearDown() {
        RuntimeEnvironment.setFontScale(1f)
        FormFactor.override(false)
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private class Screen(val root: FrameLayout, val offers: List<View>)

    private fun screen(tv: Boolean): Screen {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setContentView(R.layout.activity_player)
        val root = activity.findViewById<FrameLayout>(R.id.player_root)
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        val controls = PlayerControls(
            root = root, isTv = tv, player = { playerPlayerSafeArea }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {}, onSeekButton = {}, showLabels = true,
        )
        controls.show()
        val below = root.getChildAt(0)
        val next = NextUpCard(root, below, tv, onHide = {}, onPlay = {})
        next.show("S01E02", 8)
        val skip = SkipPill(root, below, tv, onSkip = {})
        skip.show(SkipSegment(SkipKind.Intro, 0, 60_000))
        val undo = UndoSeekChip(root, below).takeIf { tv }
        undo?.show(300_000L)
        // The corner column's chips (the download figure and the rebuffer chip) as they appear.
        (root.findViewById<View>(R.id.top_right_stack) as ViewGroup).let { g ->
            for (i in 0 until g.childCount) g.getChildAt(i).visibility = View.VISIBLE
        }
        // Lay it out at the screen's size, the way the window does.
        val dm = root.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, dm.widthPixels, dm.heightPixels)
        idle()
        return Screen(root, listOfNotNull(next.view, skip.view, undo?.view))
    }

    /** Every drawn control: a leaf view that is shown, has size and is no full-screen scrim, tint or surface. */
    private fun controlsOf(root: View): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            // The subtitles draw over the whole picture and keep their own bottom clearance.
            if (v is androidx.media3.ui.SubtitleView) return
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
                return
            }
            val name = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull().orEmpty()
            val wide = v.width >= root.width - 2 && v.height >= root.height - 2
            val scrim = name.startsWith("controls_scrim") || name == "controls_tint"
            if (v.isShown && v.width > 0 && v.height > 0 && !wide && !scrim) out += v
        }
        walk(root)
        return out
    }

    private fun boundsDp(v: View): Rect {
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        val d = v.resources.displayMetrics.density
        // Media3's time bar draws its track half a dragged dot in from each end of the view, and the
        // television's view is that much wider so the track begins on the title's margin.
        val end = if (v is androidx.media3.ui.TimeBar) v.resources.getDimensionPixelSize(R.dimen.player_scrubber_dragged) / 2 else 0
        return Rect(
            ((at[0] + end) / d).toInt(), (at[1] / d).toInt(),
            Math.ceil(((at[0] + v.width - end) / d).toDouble()).toInt(), Math.ceil(((at[1] + v.height) / d).toDouble()).toInt(),
        )
    }

    private fun assertInside(s: Screen, widthDp: Int, heightDp: Int) {
        val density = s.root.resources.displayMetrics.density
        assertEquals(widthDp.toFloat(), s.root.width / density, 1f)
        val shown = controlsOf(s.root)
        assertTrue("the row has its controls (${shown.size})", shown.size > 8)
        for (id in listOf(R.id.control_subtitles, R.id.control_audio, R.id.control_speed, R.id.control_shape, R.id.control_tv_more, R.id.controls_clock, R.id.controls_timebar)) {
            assertTrue("view $id is drawn", s.root.findViewById<View>(id).isShown)
        }
        for (offer in s.offers) assertTrue("an offer is drawn", offer.isShown && offer.width > 0)
        val bad = shown.map { it to boundsDp(it) }.filter { (_, b) ->
            b.left < 48 || b.top < 27 || b.right > widthDp - 48 || b.bottom > heightDp - 27
        }.map { (v, b) ->
            val n = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() ?: v.javaClass.simpleName
            "$n at ${b.left},${b.top} to ${b.right},${b.bottom} dp"
        }
        assertTrue("outside the 48 x 27 dp safe area of $widthDp x $heightDp dp: $bad", bad.isEmpty())
        for (offer in s.offers) {
            val b = boundsDp(offer)
            assertTrue("an offer at $b is inside", b.left >= 48 && b.right <= widthDp - 48 && b.bottom <= heightDp - 27 && b.top >= 27)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's controls stand inside 48 and 27 dp at 960 x 540 dp`() {
        assertInside(screen(tv = true), 960, 540)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun `the television's controls stand inside 48 and 27 dp at 1920 x 1080 dp`() {
        assertInside(screen(tv = true), 1920, 1080)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `at font 1_3 the cluster grows upward and still stands inside the safe area`() {
        RuntimeEnvironment.setFontScale(1.3f)
        assertInside(screen(tv = true), 960, 540)
    }

    private fun assertOffersClearTheRow(widthDp: Int, heightDp: Int, font: Float) {
        RuntimeEnvironment.setFontScale(font)
        val s = screen(tv = true)
        val cluster = s.root.findViewById<ViewGroup>(R.id.controls_cluster)
        assertTrue("the row is up", cluster.isShown && cluster.height > 0)
        for (offer in s.offers) {
            // What PlayerActivity.liftCornerOffers does once the offer has a height.
            offer.translationY = -NextUpCard.liftOverRow(s.root, cluster, offer, controlsUp = true).toFloat()
            val at = IntArray(2).also { offer.getLocationInWindow(it) }
            val offerRect = Rect(at[0], at[1], at[0] + offer.width, at[1] + offer.height)
            // The drawn children of the row, the cluster's own padding aside.
            for (i in 0 until cluster.childCount) {
                val child = cluster.getChildAt(i)
                if (child.visibility != View.VISIBLE || child.height == 0) continue
                val c = IntArray(2).also { child.getLocationInWindow(it) }
                val childRect = Rect(c[0], c[1], c[0] + child.width, c[1] + child.height)
                assertTrue("an offer $offerRect overlaps row child $childRect at font $font, $widthDp x $heightDp dp", !Rect.intersects(offerRect, childRect))
            }
            val d = s.root.resources.displayMetrics.density
            assertTrue("the lifted offer keeps its 27 dp top margin (${offerRect.top / d} dp)", offerRect.top >= 27 * d - 1)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `no offer overlaps the row at font 1_3, 960 x 540 dp`() = assertOffersClearTheRow(960, 540, 1.3f)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun `no offer overlaps the row at font 1_3, 1920 x 1080 dp`() = assertOffersClearTheRow(1920, 1080, 1.3f)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's dimens are the 5 percent margins`() {
        val r = RuntimeEnvironment.getApplication().resources
        val d = r.displayMetrics.density
        fun dp(id: Int) = r.getDimensionPixelSize(id) / d
        assertEquals(48f, dp(R.dimen.player_safe_h), 0.1f)
        assertEquals(27f, dp(R.dimen.player_safe_v), 0.1f)
        assertEquals(27f, dp(R.dimen.player_clock_top), 0.1f)
        assertEquals(48f, dp(R.dimen.player_chip_margin_h), 0.1f)
        assertEquals(27f, dp(R.dimen.player_chip_margin_v), 0.1f)
        assertEquals(48f, dp(R.dimen.player_offer_margin), 0.1f)
        // The subtitles keep their 48 dp, above the 27 dp the raised row stands on.
        assertTrue(dp(R.dimen.player_subtitle_bottom) >= dp(R.dimen.player_safe_v))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `a phone keeps the figures it always had`() {
        val s = screen(tv = false)
        val d = s.root.resources.displayMetrics.density
        val cluster = s.root.findViewById<View>(R.id.controls_cluster)
        assertEquals(24f, cluster.paddingLeft / d, 0.1f)
        assertEquals(24f, cluster.paddingRight / d, 0.1f)
        assertEquals(8f, cluster.paddingBottom / d, 0.1f)
        val clock = s.root.findViewById<View>(R.id.controls_clock).layoutParams as FrameLayout.LayoutParams
        assertEquals(24f, clock.marginStart / d, 0.1f)
        assertEquals(16f, clock.topMargin / d, 0.1f)
        val stack = s.root.findViewById<View>(R.id.top_right_stack).layoutParams as FrameLayout.LayoutParams
        assertEquals(16f, stack.leftMargin / d, 0.1f)
        assertEquals(16f, stack.topMargin / d, 0.1f)
        assertEquals(24, (NextUpCard.marginPx(s.root) / d).toInt())
        assertEquals(110, (NextUpCard.bottomPx(s.root) / d).toInt())
    }

    // From SpeedButtonTest.
    // The speed button: the figure on its face, a tap that swaps, a long press that opens the list.

    private var lists = 0
    private var swaps = 0
    private var canSwap = false

    private fun row(tv: Boolean): Pair<PlayerControls, ImageButton> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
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
            onPickSpeed = { lists++ },
            onCycleOrientation = {},
            onPlayEpisode = {},
            onQuickSpeed = {
                swaps++
                canSwap
            },
        )
        return controls to root.findViewById<View>(R.id.control_speed) as ImageButton
    }

    @Test
    fun `the face shows the figure off 1x and the icon at 1x`() {
        val (controls, button) = row(tv = false)
        val icon = button.drawable
        controls.showSpeed(1.25f)
        assertTrue(button.drawable is SpeedLabelDrawable)
        assertTrue(button.contentDescription.toString().contains("1.25"))
        controls.showSpeed(1f)
        assertEquals(icon, button.drawable)
        assertFalse(button.contentDescription.toString().contains("1x"))
    }

    @Test
    fun `on a phone a tap swaps when there is another speed and opens the list when there is not`() {
        val (_, button) = row(tv = false)
        canSwap = true
        button.performClick()
        assertEquals(1, swaps)
        assertEquals(0, lists)
        canSwap = false
        button.performClick()
        assertEquals(1, lists)
    }

    @Test
    fun `on a phone a long press opens the list`() {
        val (_, button) = row(tv = false)
        canSwap = true
        assertTrue(button.performLongClick())
        assertEquals(1, lists)
        assertEquals(0, swaps)
    }

    @Test
    fun `on a television OK always opens the list`() {
        val (_, button) = row(tv = true)
        canSwap = true
        button.performClick()
        assertEquals(1, lists)
        assertEquals(0, swaps)
    }
}
