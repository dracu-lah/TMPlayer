package com.tmplayer.player

import android.util.Log
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlin.math.abs

/**
 * Where the sound's speed is applied: on the AudioTrack itself or in Media3's own processor (HX105).
 *
 * The AudioTrack path answers a held finger at once; the processor path (the old behaviour) only
 * reaches the ear after the 1.5 s of sound already in the track has played. Media3 fixes the choice
 * when the sink is built, so it cannot follow the speed (1x on the processor, anything else on the
 * track). What is decided here instead is who gets the track path at all:
 *
 *  - a television never (its held key is left as it was);
 *  - a phone whose hold is switched off never, so its normal playback is exactly what it was;
 *  - nobody once a track refused it ([rejected]), until the app restarts.
 */
object AudioSpeedPath {
    /** Set once an AudioTrack refused a speed, or did not take it. Later players use the processor. */
    @Volatile
    var rejected = false
        private set

    /** Pure rule for the sink's `enableAudioOutputPlaybackParameters`. */
    fun useAudioTrackParams(
        media3Default: Boolean,
        isTv: Boolean,
        holdSpeed: Float,
        rejected: Boolean = this.rejected,
    ): Boolean {
        if (rejected) return false
        return media3Default || (!isTv && holdSpeed > 0f)
    }

    /** Whether the track took [requested]: what it reports back is within a hair of it. */
    fun taken(requested: Float, actual: Float): Boolean =
        requested.isFinite() && actual.isFinite() && abs(requested - actual) <= TOLERANCE

    /** Marks the track path as refused; true only the first time, so the caller logs once. */
    fun noteRejected(): Boolean {
        if (rejected) return false
        rejected = true
        return true
    }

    /** For tests: starts a process over. */
    internal fun reset() {
        rejected = false
    }

    private const val TOLERANCE = 0.01f
}

/**
 * The sink with an eye on the AudioTrack's speed: a speed the track throws on, or reports back as
 * something else, switches [AudioSpeedPath] over to the processor for every later player and logs
 * it once. The current player keeps going at the speed the track really has, which Media3 reads
 * back for the picture's clock, so picture and sound stay together.
 */
@UnstableApi
class SpeedCheckedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        val refused = try {
            super.setPlaybackParameters(playbackParameters)
            !AudioSpeedPath.taken(playbackParameters.speed, getPlaybackParameters().speed)
        } catch (e: RuntimeException) {
            true
        }
        if (refused && AudioSpeedPath.noteRejected()) {
            Log.w(TAG, "The AudioTrack did not take a playback speed of ${playbackParameters.speed}; later players use Media3's processor")
        }
    }

    private companion object {
        const val TAG = "AudioSpeedPath"
    }
}

/**
 * Sizes the AudioTrack as if it played at 1x, whatever top speed the sink allows it.
 *
 * With the speed on the AudioTrack ([AudioSpeedPath]), Media3 multiplies the track's buffer by its
 * top speed, 8x, so the 1.5 s PCM buffer became 12 s (576,000 frames at 48 kHz). AudioFlinger
 * starts a flushed track only once its buffer is full or after about a second of waiting, and a
 * seek cannot gather 12 s of sound that fast: the picture showed the new place, then stood still
 * for one to two seconds after every jump while the sound's clock waited (phone, 2026-12-12).
 * At 1x size the track starts as soon as 1.5 s of sound is written, as it did before HX105, and
 * even at the 4x top ([PlaybackSpeed.MAX]) it holds over a third of a second of playing time,
 * which a phone refills many times over.
 */
@UnstableApi
internal class OneSpeedTrackBuffer(
    private val delegate: DefaultAudioSink.AudioTrackBufferSizeProvider,
) : DefaultAudioSink.AudioTrackBufferSizeProvider {

    override fun getBufferSizeInBytes(
        minBufferSizeInBytes: Int,
        encoding: Int,
        outputMode: Int,
        pcmFrameSize: Int,
        sampleRate: Int,
        bitrate: Int,
        maxAudioTrackPlaybackSpeed: Double,
    ): Int = delegate.getBufferSizeInBytes(minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate, 1.0)
}
