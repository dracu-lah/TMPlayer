package com.tmplayer.player

import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.view.ViewCompat
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration

/**
 * The names of the player row's icons (user, 2026-12-06: "add meaning to icons"): every image button of
 * the controls has a spoken name from the catalog, a long press tip on a phone, the focus tip on a
 * television, and the Subtitles button says its state. The sources are scanned for the rest by
 * `IconLabelsSourceTest` (core).
 */
@RunWith(RobolectricTestRunner::class)
class IconNamesTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            else -> null
        }
    } as Player

    private class Shown(val controls: PlayerControls, val root: FrameLayout)

    private fun show(tv: Boolean): Shown {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root, isTv = tv, player = { player }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {}, onSeekButton = {},
        )
        controls.show()
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        return Shown(controls, root)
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
