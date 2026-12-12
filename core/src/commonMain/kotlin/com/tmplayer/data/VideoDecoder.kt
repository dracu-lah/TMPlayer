package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * Which decoder draws the picture on Android, from Settings, Playback.
 *
 * [Automatic] (Auto) starts on the device's own decoder (hardware first), with the app's FFmpeg
 * decoder taking a format the device has none for, and the remedy ladder moves a failing picture to
 * the device's other decoder and then to software by itself. [Hardware] (HW) keeps the device's
 * decoder and never switches by itself. [Software] (SW) asks for the app's own FFmpeg decoder for
 * every format it has, and the device's software decoder for the rest: slower and warmer, but the
 * cure for a hardware decoder that shows green, blocky or frozen frames. The player's engine chip
 * picks one of the same three for a single video. The desktop has its own switch for the same thing
 * (Force software decoding).
 */
enum class VideoDecoder(private val labelText: () -> String, private val detailText: () -> String) {
    Automatic({ L.settingsDecoderAuto }, { L.settingsDecoderAutoDetail }),
    Hardware({ L.settingsDecoderHardware }, { L.settingsDecoderHardwareDetail }),
    Software({ L.settingsDecoderSoftware }, { L.settingsDecoderSoftwareDetail }),
    ;

    val label: String get() = labelText()
    val detail: String get() = detailText()

    /** The other one: what "Try the other decoder" on a decoding error switches to. */
    val other: VideoDecoder get() = if (this == Software) Automatic else Software

    /** The decoder forced for every video: true software, false the device's, null for Auto. */
    val forcesSoftware: Boolean? get() = when (this) {
        Automatic -> null
        Hardware -> false
        Software -> true
    }

    companion object {
        fun from(stored: String?): VideoDecoder = entries.firstOrNull { it.name == stored } ?: Automatic
    }
}
