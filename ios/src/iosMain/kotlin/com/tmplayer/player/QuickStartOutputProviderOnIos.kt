package com.tmplayer.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider

/**
 * Android 12's AudioTrack start threshold wrapper (QuickStartOutputProvider.kt): iOS plays audio
 * through AVPlayer and mpv rather than Android's AudioTrack, so the output is returned unchanged.
 */
@UnstableApi
class QuickStartOutputProvider(output: AudioOutputProvider) : ForwardingAudioOutputProvider(output) {
    companion object {
        @Suppress("UNUSED_PARAMETER")
        fun of(output: AudioOutputProvider, lowEnd: Boolean): AudioOutputProvider = output
    }
}
