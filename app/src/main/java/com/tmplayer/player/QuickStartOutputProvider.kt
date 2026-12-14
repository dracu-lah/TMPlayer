package com.tmplayer.player

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider

/**
 * Lets a PCM AudioTrack start playing once a tenth of a second of playing time is in it, instead
 * of only once its whole buffer is full.
 *
 * AudioFlinger holds a new or flushed track until it holds its start threshold, which is the whole
 * buffer unless the app says otherwise (Android 12 added the setter). The picture follows the
 * sound's clock, so after every seek it stood on the first frame until 1.5 s of sound
 * ([PlayerActivity]'s PCM buffer) had been decoded and written: about 200 ms on a phone
 * (2026-12-12), seconds when the buffer was 12 s ([OneSpeedTrackBuffer]). The buffer keeps its
 * size and still fills while it plays, so only the start is earlier.
 *
 * A bitstream (passthrough), offload and tunnelling keep the platform's rule: the receiver or the
 * DSP needs its own run-in. A low-end device (such as a 1 GB TV stick) keeps it too, where the
 * full buffer at a start is what a decoder that barely keeps up rides on, while modern TVs, phones
 * and tablets start early.
 */
@UnstableApi
class QuickStartOutputProvider(output: AudioOutputProvider) : ForwardingAudioOutputProvider(output) {

    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && output is AudioTrackAudioOutput) {
            val frames = startThresholdFrames(
                isPcm = Util.isEncodingLinearPcm(config.encoding),
                offloadOrTunnel = config.isOffload || config.isTunneling,
                speedOnTrack = config.usePlaybackParameters,
                sampleRate = config.sampleRate,
                bufferFrames = output.bufferSizeInFrames,
            )
            if (frames != null) setThreshold(output, frames)
        }
        return output
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun setThreshold(output: AudioTrackAudioOutput, frames: Int) {
        try {
            output.audioTrack.setStartThresholdInFrames(frames)
        } catch (e: RuntimeException) {
            // A track that refuses it starts as it always did, at a full buffer.
            Log.w(TAG, "AudioTrack refused a start threshold of $frames frames", e)
        }
    }

    companion object {
        private const val TAG = "QuickStartOutput"

        /** The sound a track needs before it starts: a few mixer periods, enough not to underrun at once. */
        const val START_US = 100_000L

        /**
         * The start threshold for a track, or null to leave the platform's full buffer. A track
         * that plays the speed itself ([AudioSpeedPath]) is fed sound at 1x and can be at the
         * [PlaybackSpeed.MAX] top when a seek lands (a held finger), so it waits for that many
         * times the sound: still [START_US] of playing time at 4x, and still well under the buffer.
         */
        fun startThresholdFrames(
            isPcm: Boolean,
            offloadOrTunnel: Boolean,
            speedOnTrack: Boolean,
            sampleRate: Int,
            bufferFrames: Long,
        ): Int? {
            if (!isPcm || offloadOrTunnel || sampleRate <= 0 || bufferFrames <= 0) return null
            val speed = if (speedOnTrack) PlaybackSpeed.MAX.toLong() else 1L
            val frames = sampleRate * START_US * speed / 1_000_000
            if (frames >= bufferFrames) return null
            return frames.toInt().coerceAtLeast(1)
        }

        fun of(output: AudioOutputProvider, lowEnd: Boolean): AudioOutputProvider =
            if (lowEnd) output else QuickStartOutputProvider(output)
    }
}
