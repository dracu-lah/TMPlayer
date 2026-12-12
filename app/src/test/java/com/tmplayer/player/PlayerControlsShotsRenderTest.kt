package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review pictures of the player's controls over a bright frame, so a bare white icon can be judged
 * for legibility: phone landscape and portrait, tablet, television at 1080p and a right-to-left
 * phone. Written to `build/device-test/review/player-controls-*.png`; only run with `-Pshots=true`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerControlsShotsRenderTest {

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

    private fun item(id: Long) = MediaItem(1L, id, id.toInt(), "Episode", 1L, 2634, "video/mp4", 0, null, 0)

    @After
    fun tearDown() {
        FormFactor.override(false)
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
    }

    private fun shot(name: String, tv: Boolean, rtl: Boolean = false, font: Float = 1f, labels: Boolean = false) {
        FormFactor.override(tv)
        org.robolectric.RuntimeEnvironment.setFontScale(font)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            // A bright frame: the worst case for white glyphs.
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFEAF1F8.toInt(), 0xFFB9D3A8.toInt()))
            if (rtl) layoutDirection = View.LAYOUT_DIRECTION_RTL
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
        controls.setTitle("Season 5, Episode 7", "S05E07")
        controls.setEpisodesAvailable(true)
        controls.setEpisodes(item(1), item(2), "Previous", "Next", "S05E06", "S05E08")
        if (labels) controls.setLabelsShown(true)
        controls.show()
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        root.findViewById<View>(R.id.player_controls).alpha = 1f
        // The bottom block: the top of the times line to the bottom of the button row, in dp.
        val times = root.findViewById<View>(R.id.controls_times)
        val rowView = root.findViewById<View>(R.id.controls_buttons).parent.parent as View
        val topAt = IntArray(2).also { (if (tv) root.findViewById<View>(R.id.controls_timebar) else times).getLocationInWindow(it) }
        val bottomAt = IntArray(2).also { rowView.getLocationInWindow(it) }
        val dp = (bottomAt[1] + rowView.height - topAt[1]) / root.resources.displayMetrics.density
        File("../build/device-test/review").absoluteFile.apply { mkdirs() }.resolve(name.removeSuffix(".png") + "-bottom-dp.txt").writeText("$dp")
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        activity.window.decorView.draw(Canvas(bitmap))
        val dirs = listOfNotNull(
            File("../build/device-test/review").absoluteFile,
            System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File),
        )
        for (dir in dirs) {
            val file = dir.apply { mkdirs() }.resolve(name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(file.length() > 0)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneLand() = shot("player-controls-phone-land.png", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phonePort() = shot("player-controls-phone-port.png", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tablet() = shot("player-controls-tablet.png", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun tv1080() = shot("player-controls-tv.png", tv = true)

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneRtl() = shot("player-controls-phone-rtl.png", tv = false, rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun phonePortFont13() = shot("player-controls-phone-port-font13.png", tv = false, font = 1.3f, labels = true)

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneLandFont13() = shot("player-controls-phone-land-font13.png", tv = false, font = 1.3f, labels = true)
}
