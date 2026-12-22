package com.tmplayer.player

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.online.SubtitleTarget
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration

/**
 * The player's sound panel on a television: under Earlier, Later and Reset sits "Use for every video
 * on this device", reached with Down, switched with OK, and keeping the remote where it was.
 */
@OptIn(ExperimentalTestApi::class, UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SoundEverywhereFocusTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    class Host : FragmentActivity(), TrackPickerHost {
        var everywhere = false
        private val stand = StandIn()
        override val player: Player get() = stand
        override fun syncDelaysNow() = SyncDelays(audioMs = 200)
        override fun stepDelay(trackType: Int, direction: Int) = Unit
        override val soundEverywhere: Boolean get() = everywhere
        override fun setSoundEverywhere(on: Boolean) {
            everywhere = on
        }
        override fun subtitleStyleNow() = SubtitleStyle()
        override fun changeSubtitleStyle(style: SubtitleStyle) = Unit
        override suspend fun onlineTarget(): SubtitleTarget? = null
        override fun attachOnlineSubtitle(file: File, label: String) = Unit
    }

    private class StandIn : SimpleBasePlayer(Looper.getMainLooper()) {
        // One soundtrack: the timing lines are drawn only where there is sound to move.
        private val sound = Tracks.Group(
            TrackGroup("sound", Format.Builder().setId("a1").setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage("en").build()),
            false,
            intArrayOf(C.FORMAT_HANDLED),
            booleanArrayOf(true),
        )

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(MediaItemData.Builder("v").setDurationUs(60_000_000L).setTracks(Tracks(listOf(sound))).build()))
            .setPlaybackState(Player.STATE_READY)
            .build()
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25)) }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    @Test
    fun `Down from Reset reaches the switch and OK keeps the remote on it`() {
        FormFactor.override(true)
        val controller = Robolectric.buildActivity(Host::class.java).create()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        activity.setContentView(R.layout.activity_player)
        controller.start().resume().visible()
        leaveTouchMode(activity.window.decorView.parent)
        TrackPickerFragment.show(activity.supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_AUDIO)
        idle()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { leaveTouchMode(it) }
        idle()

        rule.onNodeWithText(L.tracksResetTiming).requestFocus()
        idle()
        rule.onNodeWithText(L.tracksResetTiming).performKeyInput { pressKey(Key.DirectionDown) }
        idle()
        rule.onNodeWithText(L.playerSoundDelayEveryVideo).assertIsFocused()
        rule.onNodeWithText(L.playerSoundDelayEveryVideo).performKeyInput { pressKey(Key.DirectionCenter) }
        idle()
        assertEquals(true, activity.everywhere)
        rule.onNodeWithText(L.playerSoundDelayEveryVideo).assertIsFocused()
    }
}
