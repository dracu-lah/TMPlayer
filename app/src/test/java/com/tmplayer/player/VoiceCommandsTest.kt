package com.tmplayer.player

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import com.tmplayer.data.MediaItem as Video

/**
 * Alexa on a Fire TV: Amazon's permission is in the manifest, and the player's media session takes
 * what a voice command becomes (pause, play, a seek to a place, and next only where there is one).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceCommandsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `Amazon's voice command permission is asked for`() {
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertTrue("com.amazon.permission.media.session.voicecommandcontrol" in asked.orEmpty())
    }

    private class FakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        var playing = true
        var at = 60_000L

        override fun getState(): State = State.Builder()
            .setAvailableCommands(
                Player.Commands.Builder().addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                ).build(),
            )
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_READY)
            .setPlaylist(listOf(MediaItemData.Builder("clip").setMediaItem(MediaItem.EMPTY).setDurationUs(3_600_000_000).build()))
            .setContentPositionMs(at)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            playing = playWhenReady
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            at = positionMs
            return Futures.immediateVoidFuture()
        }
    }

    @Test
    fun `the session takes pause, play and seeks, and offers no next without an episode`() {
        val item = Video(
            chatId = 1L, messageId = 2L, fileId = 3, title = "Clip", sizeBytes = 1_000L, durationSec = 3_600,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        val controller = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.intent(context, item)).create()
        try {
            val activity = controller.get()
            val fake = FakePlayer()
            PlayerActivity::class.java.getDeclaredMethod("attachMediaSession", Player::class.java)
                .apply { isAccessible = true }.invoke(activity, fake)
            val field = PlayerActivity::class.java.getDeclaredField("mediaSession").apply { isAccessible = true }
            val player = (field.get(activity) as MediaSession).player
            fun settle() = shadowOf(Looper.getMainLooper()).idle()

            player.pause()
            settle()
            assertFalse(fake.playing)
            player.play()
            settle()
            assertTrue(fake.playing)
            // "Rewind 30 seconds" and "restart" both arrive as a place to seek to.
            player.seekTo(30_000)
            settle()
            assertEquals(30_000, fake.at)
            player.seekTo(0)
            settle()
            assertEquals(0, fake.at)
            assertTrue(player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
            assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
            assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        } finally {
            controller.destroy()
        }
    }
}
