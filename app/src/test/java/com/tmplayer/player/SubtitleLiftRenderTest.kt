package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A phone's subtitles with the controls up, drawn with the real controls layout: they climb clear of
 * the row, and stay where they are when the viewer's position is already clear of it. The pictures
 * go to `build/device-test/review/subtitle-lift-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleLiftRenderTest {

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

    @After
    fun tearDown() = FormFactor.override(false)

    private class Shot(
        val textBottom: Int, val rowTop: Int, val lift: Int, val hidden: Boolean, val gap: Int,
        /** The foot of Pause and the 10 s buttons, and the top of the lines as written: one that wraps stands higher. */
        val discFoot: Int, val textTop: Int,
    )

    /** [bandShare]: how much of the screen's height the picture takes, centred (portrait letterbox). */
    private fun shot(
        name: String,
        bandShare: Float = 1f,
        fraction: Float = 0.0533f,
        bottomFraction: Float = 0.08f,
        lines: String = "A first line of the dialogue\nand a second one under it",
        rtl: Boolean = false,
        /** A gesture bar under the row, which lifts it, in dp. */
        bottomInset: Int = 0,
    ): Shot {
        FormFactor.override(false)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF52606D.toInt(), 0xFF2E3A2F.toInt()))
            if (rtl) layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val subtitles = SubtitleView(activity)
        root.addView(subtitles, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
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
        controls.setTitle("Season 5, Episode 7", "S05E07")
        controls.setEpisodesAvailable(true)
        controls.setEpisodes(MediaItem(1L, 1L, 1, "Episode", 1L, 2634, "video/mp4", 0, null, 0), null, "Previous", "Next", "S05E06", "S05E08")
        controls.show()
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        root.findViewById<View>(R.id.player_controls).alpha = 1f

        if (bandShare < 1f) {
            val height = (root.height * bandShare).toInt()
            subtitles.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height).apply {
                topMargin = (root.height - height) / 2
            }
        }
        // The player scales text up over a small picture ([PlayerActivity.subtitleTextScale]).
        subtitles.setFractionalTextSize(if (bandShare < 1f) 0.1f else fraction)
        subtitles.setBottomPaddingFraction(bottomFraction)
        subtitles.setStyle(CaptionStyleCompat(-1, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, -0x1000000, null))
        subtitles.setCues(listOf(Cue.Builder().setText(lines).build()))
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

        val cluster = root.findViewById<View>(R.id.controls_cluster)
        val density = root.resources.displayMetrics.density
        if (bottomInset > 0) {
            (cluster.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin += (bottomInset * density).toInt()
            cluster.requestLayout()
            repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        }
        val gap = (SubtitleLift.BAR_GAP_DP * density).toInt()
        val textBottom = SubtitleLift.textBottom(root, subtitles, bottomFraction)
        val bar = root.findViewById<View>(R.id.controls_timebar)
        val rowTop = checkNotNull(SubtitleLift.barTop(root, bar, cluster, (SubtitleLift.BAR_REACH_DP * density).toInt()))
        val centre = root.findViewById<View>(R.id.controls_center)
        val discs = listOf(R.id.center_play_pause, R.id.center_seek_back_frame, R.id.center_seek_forward_frame)
        val textSize = subtitles.height * if (bandShare < 1f) 0.1f else fraction
        val linesHeight = SubtitleLift.linesHeight(listOf(Cue.Builder().setText(lines).build()), subtitles.width, textSize, null)
        val place = SubtitleLift.place(
            true, false, textBottom, rowTop, room = null, gap = gap, tv = false,
            linesHeight = linesHeight,
            centreFoot = SubtitleLift.centreFoot(root, centre, discs.map { root.findViewById(it) }),
            maxCentreLift = (SubtitleLift.CENTRE_LIFT_DP * density).toInt(),
        )
        centre.translationY = -place.centreLift.toFloat()
        val dir = File("../build/device-test/review").absoluteFile.apply { mkdirs() }
        fun picture(file: String) {
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        activity.window.decorView.draw(Canvas(bitmap))
            dir.resolve(file).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // At rest first: the fault as it was, the row over the lines.
        picture("subtitle-lift-$name-before.png")
        subtitles.translationY = -place.lift.toFloat()
        picture("subtitle-lift-$name.png")
        val origin = IntArray(2).also(root::getLocationInWindow)
        val discFoot = discs.maxOf { id ->
            val disc = root.findViewById<View>(id)
            val at = IntArray(2).also(disc::getLocationInWindow)
            if (disc.visibility == View.VISIBLE) at[1] - origin[1] + disc.height else 0
        }
        val textTop = textBottom - place.lift - linesHeight
        return Shot(textBottom, rowTop, place.lift, place.hidden, gap, discFoot, textTop)
    }

    private fun assertClear(shot: Shot) {
        assertTrue("lines end at ${shot.textBottom - shot.lift}, row at ${shot.rowTop}", shot.textBottom - shot.lift + shot.gap <= shot.rowTop)
        assertEquals(false, shot.hidden)
    }

    private fun assertUnderTheDiscs(shot: Shot) {
        assertClear(shot)
        assertTrue("lines start at ${shot.textTop}, the buttons end at ${shot.discFoot}", shot.textTop >= shot.discFoot)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun landscapeTwoLines() = assertUnderTheDiscs(shot("land", bottomInset = 24))

    /** A phone 393 dp high held sideways with the system's text at 1.3. */
    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi", fontScale = 1.3f)
    fun landscapeTwoLinesLargeText() = assertUnderTheDiscs(shot("land-large", bottomInset = 24))

    /**
     * The system bars come back with the row and their inset reaches it afterwards: measured only
     * as the row came up, the lines stayed over the seek bar (a phone, 1.29.16).
     */
    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun theLiftFollowsARowThatMovesAfterItCameUp() {
        FormFactor.override(false)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        activity.setContentView(root)
        root.findViewById<View>(R.id.player_controls).visibility = View.VISIBLE
        val idle = { repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) } }
        idle()
        val subtitles = root.findViewById<View>(R.id.subtitles)
        val cluster = root.findViewById<View>(R.id.controls_cluster)
        val bar = root.findViewById<View>(R.id.controls_timebar)
        val density = root.resources.displayMetrics.density
        fun barTop() = checkNotNull(SubtitleLift.barTop(root, bar, cluster, (SubtitleLift.BAR_REACH_DP * density).toInt()))
        fun lift() = SubtitleLift.place(
            true, false, SubtitleLift.textBottom(root, subtitles, 0.08f), barTop(), room = null, gap = 0, tv = false,
        ).lift
        var lift = lift()
        SubtitleLift.followRow(cluster) { lift = lift() }
        val before = barTop()

        cluster.setPadding(cluster.paddingLeft, cluster.paddingTop, cluster.paddingRight, cluster.paddingBottom + (24 * density).toInt())
        idle()

        assertTrue("the bar did not move", barTop() < before)
        val foot = SubtitleLift.textBottom(root, subtitles, 0.08f) - lift
        assertTrue("lines end at $foot, the bar is at ${barTop()}", foot <= barTop())
    }

    /** The climb moves the whole view: a line at the top went off the screen with it. */
    @Test
    fun aLineAtTheTopStaysWhereItWas() {
        val bottom = Cue.Builder().setText("bottom").build()
        val low = Cue.Builder().setText("low").setLine(0.92f, Cue.LINE_TYPE_FRACTION).build()
        val top = Cue.Builder().setText("top").setLine(0.08f, Cue.LINE_TYPE_FRACTION).build()
        val first = Cue.Builder().setText("first").setLine(0f, Cue.LINE_TYPE_NUMBER).build()

        val held = SubtitleLift.holdTop(listOf(bottom, low, top, first), lift = 200f, height = 1000, textShare = 0.05f)

        assertEquals(listOf(bottom, low), held.take(2))
        // Drawn 200 px up with the view, so placed 200 px down in it.
        assertEquals(0.28f, held[2].line, 0.001f)
        assertEquals(0.2f, held[3].line, 0.001f)
        assertEquals(Cue.LINE_TYPE_FRACTION, held[3].lineType)
        val still = listOf(bottom, top)
        assertTrue(SubtitleLift.holdTop(still, lift = 0f, height = 1000, textShare = 0.05f) === still)
    }

    /** The shades of the controls lie under the lines: a line's white is as bright with them up as without. */
    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun theLayoutDrawsSubtitlesOverTheControls() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        val subtitles = root.findViewById<View>(R.id.subtitles)
        assertTrue(root.indexOfChild(subtitles) > root.indexOfChild(root.findViewById(R.id.player_controls)))
        assertTrue(root.indexOfChild(subtitles) < root.indexOfChild(root.findViewById(R.id.status_overlay)))
        assertEquals(false, subtitles.isClickable)
        assertEquals(false, subtitles.isFocusable)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun landscapeOneBigLine() = assertUnderTheDiscs(shot("land-big-one", fraction = 0.09f, lines = "One big line of the dialogue"))

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun landscapeThreeLines() = assertClear(shot("land-three", lines = THREE))

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xhdpi")
    fun uprightThreeBigLines() = assertClear(shot("port-big-three", fraction = 0.09f, lines = THREE))

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun landscapeBigLines() = assertClear(shot("land-big", fraction = 0.09f))

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-w873dp-h393dp-land-night-xhdpi")
    fun landscapeRightToLeft() = assertClear(shot("land-rtl", lines = "\u0633\u0637\u0631 \u0623\u0648\u0644\n\u0633\u0637\u0631 \u062b\u0627\u0646", rtl = true))

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xhdpi")
    fun uprightFullHeightVideo() = assertUnderTheDiscs(shot("port-full"))

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xhdpi")
    fun uprightLetterboxStaysStill() {
        val shot = shot("port-band", bandShare = 0.26f)
        assertEquals(0, shot.lift)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xhdpi")
    fun aPositionAlreadyClearStaysStill() {
        assertEquals(0, shot("land-high", bottomFraction = 0.5f).lift)
    }

    private companion object {
        const val THREE = "A first line of the dialogue\nand a second one under it\nand a third"
    }
}
