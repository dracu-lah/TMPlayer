package com.tmplayer.player

import android.content.Context
import android.view.SurfaceView

// The system's MediaPlayer and libmpv on Android, in place of upstream's SystemBackend.kt (android.media.MediaPlayer)
// and MpvRuntime.kt (android.os.Build's ABIs). iOS plays on AVPlayer and mpv through the app's own engines
// (docs/IOS.md, "Player: libmpv through MPVKit"), not through the activity's side engine, so neither exists here:
// the names are upstream's so PlayerActivity compiles unchanged, and neither is ever asked to play.

/** libmpv as Android's side engine: not a thing on iOS, where mpv is one of the app's own two engines. */
object MpvRuntime {
    const val BUNDLED: Boolean = false

    fun onDevice(): Boolean = false
}

/** The system's MediaPlayer as a side engine: there is none on iOS, so every call is a no-op. */
@Suppress("UNUSED_PARAMETER")
class SystemBackend(context: Context) : EngineBackend {
    override fun open(source: EngineSource, startMs: Long) = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun stop() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override val timeMs: Long get() = 0L
    override val lengthMs: Long get() = 0L
    override val isPlaying: Boolean get() = false
    override fun tracks(): List<BackendTrack> = emptyList()
    override val audioTrack: Int get() = -1
    override val spuTrack: Int get() = -1
    override fun setAudioTrack(id: Int): Boolean = false
    override fun setSpuTrack(id: Int): Boolean = false
    override fun addSubtitle(uri: String): Boolean = false
    override var rate: Float = 1f
    override var volumePercent: Int = 100
    override fun setAspect(ratio: String?) = Unit
    override fun attach(view: SurfaceView?) = Unit
    override fun setVideoTrackEnabled(enabled: Boolean) = Unit
    override fun setDelays(audioUs: Long, subtitleUs: Long) = Unit
    override val videoWidth: Int get() = 0
    override val videoHeight: Int get() = 0
    override var listener: ((BackendEvent) -> Unit)? = null
    override fun release() = Unit
}
