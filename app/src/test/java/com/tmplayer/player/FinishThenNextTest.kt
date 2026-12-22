package com.tmplayer.player

import android.content.Context
import android.os.Looper
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** The player's own order of calls at timed credits: the finish noted, then the hand over to the next episode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FinishThenNextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun item(message: Long) = MediaItem(
        chatId = 41L, messageId = message, fileId = message.toInt(), title = "Harbour.Notes.S01E0$message.mkv",
        sizeBytes = 1_000_000L + message, durationSec = 2_700, mimeType = "video/mp4", thumbnailFileId = 0,
        miniThumbnail = null, date = 0, fileName = "Harbour.Notes.S01E0$message.mkv",
    )

    private var position = 2_365_000L

    private fun playerAt(): ExoPlayer = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, _ ->
        when (method.name) {
            "getCurrentPosition" -> position
            "getDuration" -> 2_700_000L
            "getCurrentTracks" -> Tracks.EMPTY
            "getTrackSelectionParameters" -> TrackSelectionParameters.DEFAULT
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            "hashCode" -> 1
            "equals" -> false
            "toString" -> "player at $position"
            else -> when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                Float::class.javaPrimitiveType -> 0f
                else -> null
            }
        }
    } as ExoPlayer

    private fun <T> PlayerActivity.field(name: String): T {
        val field = PlayerActivity::class.java.getDeclaredField(name)
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return field.get(this) as T
    }

    private fun settle() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(25)
    }

    @Test
    fun `the hand over after timed credits does not bring the finished episode back`() {
        val activity = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.intent(context, item(5))).create().get()
        PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.set(activity, playerAt())
        val settings: SettingsStore = activity.field("settings")
        PlayerActivity::class.java.getDeclaredMethod("onVideoEnded").apply { isAccessible = true }.invoke(activity)
        settle()
        val _ = runCatching { activity.playEpisode(item(6)) }
        settle()
        val kept = runBlocking { settings.continueWatching.first() }.filter { it.chatId == 41L }
        assertEquals(emptyList<Long>(), kept.map { it.messageId })
    }
}
