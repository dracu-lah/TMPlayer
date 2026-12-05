package com.tmplayer.player

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * The system's own MediaPlayer as an [EngineBackend] (T9, "SYS" in the engine sheet): the device
 * maker's player, in every build, with basic features only. It reads a finished download by path
 * or `content://` URI and a video still downloading from the loopback stream, plays the picture
 * through the device's decoders (so HDR and Dolby Vision go as the device's own player would),
 * lists and switches soundtracks, and changes speed. No subtitles, no offsets, no passthrough
 * choice: the sheet says so ([EngineCaps]).
 *
 * MediaPlayer is a state machine that throws [IllegalStateException] for a call in the wrong
 * state: every call here is guarded by [prepared] and wrapped, and a throw is reported as an
 * [BackendEvent.Error], never passed up. Callbacks come on the main thread, which made it.
 */
class SystemBackend(private val context: Context) : EngineBackend {

    private var media: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false
    private var startAtMs = 0L
    private var rateWanted = 1f
    private var volume = 100
    private var holder: SurfaceHolder? = null
    private var videoOn = true

    override var listener: ((BackendEvent) -> Unit)? = null

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(h: SurfaceHolder) {
            if (videoOn) guard { media?.setDisplay(h) }
        }

        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        override fun surfaceDestroyed(h: SurfaceHolder) {
            guard { media?.setDisplay(null) }
        }
    }

    override fun open(source: EngineSource, startMs: Long) {
        releasePlayer()
        startAtMs = startMs.coerceAtLeast(0L)
        val player = MediaPlayer()
        media = player
        player.setOnPreparedListener { onPrepared(it) }
        player.setOnCompletionListener { listener?.invoke(BackendEvent.Ended) }
        player.setOnErrorListener { _, what, extra ->
            Log.w(TAG, "MediaPlayer error $what/$extra")
            prepared = false
            listener?.invoke(BackendEvent.Error)
            true
        }
        player.setOnInfoListener { _, what, _ ->
            when (what) {
                MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> listener?.invoke(BackendEvent.VideoOut)
                MediaPlayer.MEDIA_INFO_BUFFERING_START -> listener?.invoke(BackendEvent.Buffering(0f))
                MediaPlayer.MEDIA_INFO_BUFFERING_END -> listener?.invoke(BackendEvent.Buffering(100f))
            }
            false
        }
        val opened = runCatching {
            when (source) {
                is EngineSource.File -> player.setDataSource(source.path)
                is EngineSource.Content -> player.setDataSource(context, Uri.parse(source.uri))
                is EngineSource.Stream -> player.setDataSource(source.url)
            }
            holder?.takeIf { videoOn && it.surface?.isValid == true }?.let(player::setDisplay)
            player.setVolume(volume / 100f, volume / 100f)
            player.prepareAsync()
        }
        listener?.invoke(BackendEvent.Opening)
        if (opened.isFailure) {
            Log.w(TAG, "MediaPlayer could not open the video: ${opened.exceptionOrNull()?.message}")
            listener?.invoke(BackendEvent.Error)
        }
    }

    private fun onPrepared(player: MediaPlayer) {
        if (player !== media) return
        prepared = true
        if (startAtMs > 0) seek(player, startAtMs)
        listener?.invoke(BackendEvent.TracksChanged)
        if (wantPlay) start(player) else listener?.invoke(BackendEvent.Paused)
    }

    private fun start(player: MediaPlayer) {
        guard {
            player.start()
            applyRate(player)
            listener?.invoke(BackendEvent.Playing)
        }
    }

    override fun play() {
        wantPlay = true
        val player = media ?: return
        if (prepared) start(player)
    }

    override fun pause() {
        wantPlay = false
        val player = media ?: return
        if (prepared) guard { player.pause() }
        listener?.invoke(BackendEvent.Paused)
    }

    override fun stop() {
        wantPlay = false
        if (prepared) guard { media?.stop() }
        prepared = false
    }

    override fun seekTo(positionMs: Long) {
        val player = media
        if (player == null || !prepared) {
            startAtMs = positionMs.coerceAtLeast(0L)
            return
        }
        seek(player, positionMs)
    }

    private fun seek(player: MediaPlayer, positionMs: Long) {
        guard {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                player.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
            } else {
                player.seekTo(positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
        }
    }

    override val timeMs: Long
        get() = if (prepared) runCatching { media?.currentPosition?.toLong() }.getOrNull() ?: -1L else -1L

    override val lengthMs: Long
        get() = if (prepared) runCatching { media?.duration?.toLong() }.getOrNull()?.coerceAtLeast(0L) ?: 0L else 0L

    override val isPlaying: Boolean get() = prepared && runCatching { media?.isPlaying }.getOrNull() == true

    override fun tracks(): List<BackendTrack> {
        if (!prepared) return emptyList()
        val info = runCatching { media?.trackInfo }.getOrNull() ?: return emptyList()
        return info.mapIndexedNotNull { index, track ->
            if (track?.trackType != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) return@mapIndexedNotNull null
            val language = runCatching { track.language }.getOrNull()?.takeIf { it.isNotBlank() && it != "und" }
            BackendTrack(index, EngineTrack.Type.Audio, language ?: "#${index + 1}", language)
        }
    }

    override val audioTrack: Int
        get() = if (prepared) runCatching { media?.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) }.getOrNull() ?: -1 else -1

    override val spuTrack: Int get() = -1

    override fun setAudioTrack(id: Int): Boolean = prepared && runCatching { media?.selectTrack(id) }.isSuccess

    override fun setSpuTrack(id: Int): Boolean = false

    override fun addSubtitle(uri: String): Boolean = false

    override var rate: Float
        get() = rateWanted
        set(value) {
            rateWanted = PlaybackSpeed.sanitise(value)
            // MediaPlayer starts a paused video when given a speed, so a paused one gets it at its next start.
            media?.takeIf { prepared && runCatching { it.isPlaying }.getOrDefault(false) }?.let(::applyRate)
        }

    private fun applyRate(player: MediaPlayer) {
        guard { player.playbackParams = PlaybackParams().setSpeed(rateWanted) }
    }

    override var volumePercent: Int
        get() = volume
        set(value) {
            volume = value.coerceIn(0, 100)
            guard { media?.setVolume(volume / 100f, volume / 100f) }
        }

    override fun setAspect(ratio: String?) = Unit

    override fun attach(view: SurfaceView?) {
        holder?.removeCallback(surfaceCallback)
        holder = view?.holder
        val h = holder
        if (h == null) {
            guard { media?.setDisplay(null) }
            return
        }
        h.addCallback(surfaceCallback)
        if (videoOn && h.surface?.isValid == true) guard { media?.setDisplay(h) }
    }

    override fun setVideoTrackEnabled(enabled: Boolean) {
        videoOn = enabled
        val h = holder
        guard { media?.setDisplay(if (enabled && h?.surface?.isValid == true) h else null) }
    }

    override fun setDelays(audioUs: Long, subtitleUs: Long) = Unit

    override val videoWidth: Int get() = if (prepared) runCatching { media?.videoWidth }.getOrNull() ?: 0 else 0
    override val videoHeight: Int get() = if (prepared) runCatching { media?.videoHeight }.getOrNull() ?: 0 else 0

    override fun release() {
        holder?.removeCallback(surfaceCallback)
        holder = null
        releasePlayer()
        listener = null
    }

    private fun releasePlayer() {
        val player = media ?: return
        media = null
        prepared = false
        val _ = runCatching { player.setOnPreparedListener(null) }
        val _ = runCatching { player.reset() }
        val _ = runCatching { player.release() }
    }

    /** One MediaPlayer call: a wrong state is logged, never thrown. */
    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "MediaPlayer refused a call: ${e.message}")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "MediaPlayer refused a value: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "TMPlayer"
    }
}
