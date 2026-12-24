package com.tmplayer.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Keeps a decoded-audio track of a low-memory device under what one app may hold there.
 *
 * AudioFlinger rounds a track's frames up to the next power of two, so 1.5 s of 5.1 (864,000 bytes)
 * became 1.5 MB, which the Mi TV refused at every start ("not enough memory for AudioTrack", error
 * -12) before Media3's second try with 1.0 s opened. Cut to the largest power of two of frames that
 * fits, 5.1 opens at once with 1.37 s. Never under a second of sound: a layout that would need less
 * (7.1) is left to [delegate] and Media3's own retry, since a stick can leave the track unfed for
 * that long. Passthrough and every size already fitting are left alone.
 */
@UnstableApi
internal class LowEndPcmCap(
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
    ): Int {
        val size = delegate.getBufferSizeInBytes(
            minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate, maxAudioTrackPlaybackSpeed,
        )
        if (outputMode != DefaultAudioSink.OUTPUT_MODE_PCM || pcmFrameSize <= 0) return size
        val fits = MAX_PCM_BYTES / pcmFrameSize
        // Frames rounded up to a power of two still fit: nothing to do.
        if (size / pcmFrameSize <= Integer.highestOneBit(fits)) return size
        val frames = Integer.highestOneBit(fits)
        if (frames < sampleRate) return size
        // Never below what the platform says the track needs to be created at all.
        return maxOf(frames * pcmFrameSize, minBufferSizeInBytes)
    }

    private companion object {
        /** 1 MiB less 4 KiB, for what AudioFlinger keeps beside the sound. */
        const val MAX_PCM_BYTES = 1_048_576 - 4_096
    }
}
