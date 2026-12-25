package com.tmplayer.player

import org.junit.Assert.assertFalse
import com.tmplayer.ui.components.CLOSE_BUTTON_TAG
import androidx.compose.ui.test.onNodeWithTag
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.online.SubtitleTarget
import com.tmplayer.ui.DrainMainLooperRule
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * The television's More menu in groups (WP-20), through the real panel and the remote: the headers
 * carry heading semantics and are never a focus stop, Page Down from Lock lands on Picture's first
 * line and on again to Sound's, Page Up goes back to the first line of the group and then the
 * one before, and Remote keys is the last line, under Help.
 */
@OptIn(ExperimentalTestApi::class, UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class PlayerMoreGroupsFocusTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    private lateinit var root: FrameLayout

    private fun open(): PlayerMorePanel {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        root = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        val panel = PlayerMorePanel(activity, root, PlayerMoreRenderTest.FakeHost(true, true))
        panel.open()
        activity.setContentView(root)
        leaveTouchMode(activity.window.decorView.parent)
        idle()
        return panel
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun waitFocused(text: String) {
        repeat(100) {
            idle()
            if (runCatching { rule.onNodeWithText(text).assertIsFocused() }.isSuccess) return
        }
        rule.onNodeWithText(text).assertIsFocused()
    }

    @Test
    fun `Down walks the whole panel onto Close and OK closes`() {
        val panel = open()
        waitFocused(L.playerLockScreen)
        val close = { rule.onNodeWithTag(CLOSE_BUTTON_TAG).assertIsFocused() }
        for (step in 1..60) {
            if (runCatching(close).isSuccess) break
            press(Key.DirectionDown)
        }
        close()
        press(Key.DirectionCenter)
        assertFalse(panel.isOpen)
    }

    @Test
    fun `the headers are headings and no focus stop, and Page keys jump from group to group`() {
        val panel = open()
        // The panel opens on Lock; the headed groups are there as headings, not as focus stops.
        waitFocused(L.playerLockScreen)
        for (title in listOf(L.playerMenuGroupPicture, L.playerMenuGroupSound, L.playerMenuGroupHelp)) {
            rule.onNode(hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
            // Not focusable at all: the node has no focus property.
            rule.onNode(hasText(title) and SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused)).assertExists()
        }

        // Page Down from Lock: Picture's first line; again: Sound's first line.
        press(Key.PageDown)
        rule.onNodeWithText(L.playerPictureShape).assertIsFocused()
        press(Key.PageDown)
        rule.onNodeWithText(L.playerVolumeLevel).assertIsFocused()

        // Page Up from the first line of a group: the first line of the one before.
        press(Key.PageUp)
        rule.onNodeWithText(L.playerPictureShape).assertIsFocused()
        // From the middle of a group: this group's first line.
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.PageUp)
        rule.onNodeWithText(L.playerPictureShape).assertIsFocused()
        // And up again to the top group's first line, Lock.
        press(Key.PageUp)
        rule.onNodeWithText(L.playerLockScreen).assertIsFocused()

        // The last group is Help, and Remote keys its last line.
        rule.onNodeWithText(L.playerRemoteKeys).requestFocus()
        idle()
        rule.onNodeWithText(L.playerRemoteKeys).assertIsFocused()
        panel.closeNow()
        // Shut, nothing of it is laid out over the player (moved from PlayerMoreRenderTest, HX16).
        assertTrue((0 until root.childCount).map { root.getChildAt(it) }.none { it is androidx.compose.ui.platform.ComposeView && it.visibility == View.VISIBLE && it.width == root.width })
    }

    // From AudioButtonAnswerTest.
    // Raju step 6.3: the audio button never looks unanswered. On a video with one sound track the real
    // [TrackPickerFragment] opens with the plain line "Only one audio track" (and the delay lines under
    // it), not a bare "No other audio" that reads as a fault; with two tracks both are listed and the
    // line is absent.

    /** A state write left on the looper must not silence Compose for the next test (HX92). */

    class Host : FragmentActivity(), TrackPickerHost {
        var audioTracks = 1
        private val stand by lazy { StandIn(audioTracks) }

        override val player: Player get() = stand
        override fun syncDelaysNow() = SyncDelays()
        override fun stepDelay(trackType: Int, direction: Int) = Unit
        override fun subtitleStyleNow() = SubtitleStyle()
        override fun changeSubtitleStyle(style: SubtitleStyle) = Unit
        override suspend fun onlineTarget(): SubtitleTarget? = null
        override fun attachOnlineSubtitle(file: File, label: String) = Unit
    }

    private class StandIn(private val count: Int) : SimpleBasePlayer(Looper.getMainLooper()) {
        private val group = TrackGroup(
            "audio",
            *Array(count) { i ->
                Format.Builder().setId("a$i").setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(if (i == 0) "en" else "hi").build()
            },
        )

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(
                listOf(
                    MediaItemData.Builder("v").setDurationUs(60_000_000L)
                        .setTracks(
                            Tracks(
                                listOf(
                                    Tracks.Group(
                                        group, false, IntArray(count) { C.FORMAT_HANDLED },
                                        BooleanArray(count) { it == 0 },
                                    ),
                                ),
                            ),
                        )
                        .build(),
                ),
            )
            .setPlaybackState(Player.STATE_READY)
            .build()
    }

    private fun idleAudioButtonAnswer() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25)) }
        rule.waitForIdle()
    }

    private fun open(audioTracks: Int) {
        val controller = Robolectric.buildActivity(Host::class.java).create()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        activity.audioTracks = audioTracks
        activity.setContentView(R.layout.activity_player)
        controller.start().resume().visible()
        TrackPickerFragment.show(activity.supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_AUDIO)
        idleAudioButtonAnswer()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `one sound track says so in plain words`() {
        open(audioTracks = 1)
        rule.onNodeWithText("Only one audio track").assertExists()
        assertEquals("Only one audio track", L.playerOnlyOneAudio)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `two sound tracks are listed and the line is absent`() {
        open(audioTracks = 2)
        rule.onNodeWithText("English").assertExists()
        rule.onNodeWithText("Only one audio track").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the answer by number of tracks`() {
        assertEquals(L.commonLoading, AudioButtonAnswer.unknown(androidx.media3.common.Tracks.EMPTY))
        assertEquals(L.playerNoAudioTracks, AudioButtonAnswer.line(0))
        assertEquals(L.playerOnlyOneAudio, AudioButtonAnswer.line(1))
        assertNull(AudioButtonAnswer.line(2))
    }
}
