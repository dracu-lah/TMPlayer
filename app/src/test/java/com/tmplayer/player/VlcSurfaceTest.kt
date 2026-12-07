package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The video's thumbnail over a video playing in VLC (user report, 2026-12-07).
 *
 * [BackendPlayer] lists no picture track, so a bare PlayerView takes every VLC video for a sound file:
 * once the soundtracks are listed it closes its black shutter over the picture and draws the
 * session's artwork, which is the video's own thumbnail, on top. ExoPlayer lists its picture
 * track and keeps PlayerView's defaults.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class VlcSurfaceTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The item as the activity hands it to an engine: the session's thumbnail in its metadata. */
    private fun itemWithThumbnail(): MediaItem {
        val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        val metadata = MediaMetadata.Builder()
            .setTitle("video")
            .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
            .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()
        return MediaItem.Builder().setMediaMetadata(metadata).build()
    }

    private fun surfaceFor(engine: Engine): PlayerView {
        val view = PlayerView(ApplicationProvider.getApplicationContext())
        view.drawFor(engine.player)
        view.player = engine.player
        return view
    }

    private val PlayerView.artwork: View get() = findViewById(androidx.media3.ui.R.id.exo_artwork)
    private val PlayerView.shutter: View get() = findViewById(androidx.media3.ui.R.id.exo_shutter)

    @Test
    fun `no thumbnail and no shutter over VLC's picture, after a switch and after its tracks change`() {
        val backend = FakeVlcBackend(tracksAtOpen = false)
        val vlc = BackendEngine(backend)
        vlc.mediaItem = itemWithThumbnail()
        val view = surfaceFor(vlc)
        vlc.play()
        // At the place the engine before it reached, as the in-player switch and the fallback do.
        vlc.prepare(EngineSource.File("/downloads/video.mkv"), 42_000L)
        idle()
        backend.listTracks()
        idle()
        assertTrue("VLC lists its soundtracks", !vlc.player.currentTracks.isEmpty)
        assertNotEquals("the thumbnail is not drawn over VLC's picture", View.VISIBLE, view.artwork.visibility)
        val shutter = view.shutter
        assertTrue(
            "a closed shutter does not hide VLC's picture",
            shutter.visibility != View.VISIBLE || (shutter.background as? ColorDrawable)?.color == Color.TRANSPARENT,
        )
        // The session's artwork arriving later (the full thumbnail, a hidden profile's icon).
        vlc.mediaItem = itemWithThumbnail()
        vlc.metadataChanged()
        idle()
        assertNotEquals("nor once the metadata changes", View.VISIBLE, view.artwork.visibility)
        vlc.release()
    }

    @Test
    fun `ExoPlayer keeps PlayerView's own artwork and shutter`() {
        val exo = ExoEngine(FakeMedia3Player())
        val view = surfaceFor(exo)
        assertEquals(PlayerView.ARTWORK_DISPLAY_MODE_FIT, view.artworkDisplayMode)
        assertEquals(Color.BLACK, (view.shutter.background as? ColorDrawable)?.color)
        exo.release()
    }
}
