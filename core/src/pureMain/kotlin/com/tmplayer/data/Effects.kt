package com.tmplayer.data

import kotlin.concurrent.Volatile

/**
 * How much the app moves and draws: [Full] (the default on every device, glass included where it
 * can be drawn), [Subtle] (small motion, no glass, no costly effects on a weak device) and [Off]
 * (nothing moves, no glass). The viewer has one switch for it, "Reduce animations": off writes
 * [Full], on writes [Subtle] ([reducing]). [Off] is only ever read, from a choice saved earlier.
 * It replaced the rows Reduce motion, Heavy effects, Frosted glass and Lighter pictures (1.29.12).
 */
enum class Effects(val stored: String) {
    Full("full"),
    Subtle("subtle"),
    Off("off"),
    ;

    /** Whether the switch "Reduce animations" shows on. */
    val reduced: Boolean get() = this != Full

    companion object {
        /** What the switch "Reduce animations" writes. */
        fun reducing(on: Boolean): Effects = if (on) Subtle else Full

        /** The stored word; anything else reads as [Full]. */
        fun of(stored: String?): Effects = entries.firstOrNull { it.stored == stored } ?: Full

        /**
         * The setting in force. [stored] is the new key; while it is absent, a profile from an older
         * version is read from its "Reduce motion": only a stored true the viewer pressed becomes
         * [Off]. Every other old choice, the setup's "Lighter" too, is [Full].
         */
        fun resolve(stored: String?, reduceMotion: Boolean?, lighterPictures: Boolean?): Effects = when {
            stored != null -> of(stored)
            reduceMotion == true && !bySetup(reduceMotion, lighterPictures) -> Off
            else -> Full
        }

        /**
         * 1.29.11 stored both switches on for a weak device: by its silent setup, or by a press
         * on "Lighter" or "Apply all". The two together are not read as a choice of either one.
         */
        fun bySetup(reduceMotion: Boolean?, lighterPictures: Boolean?): Boolean =
            reduceMotion == true && lighterPictures == true
    }
}

/**
 * What this device's memory is, set by the app at start. Facts only: neither follows Fast mode.
 */
object DeviceMemory {
    /** Short of memory: pictures are smaller unless [Effects.Full] was chosen by hand, and their cache takes half. */
    @Volatile
    var short: Boolean = false

    /** [LowEndDevice.isLowEnd]: no hardware bitmaps. */
    @Volatile
    var lowEnd: Boolean = false
}
