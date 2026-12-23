package com.tmplayer.data

import kotlin.concurrent.Volatile

/**
 * "Animations and effects", the one setting for how much the app moves and draws: [Full] (the
 * default on every device, glass included where it can be drawn), [Subtle] (small motion, no glass,
 * no costly effects on a weak device) and [Off] (nothing moves, no glass). It replaced the rows
 * Reduce motion, Heavy effects, Frosted glass and Lighter pictures (1.29.12).
 */
enum class Effects(val stored: String) {
    Full("full"),
    Subtle("subtle"),
    Off("off"),
    ;

    companion object {
        /** The stored word; anything else reads as [Full]. */
        fun of(stored: String?): Effects = entries.firstOrNull { it.stored == stored } ?: Full

        /**
         * The setting in force. [stored] is the new key; while it is absent, a profile from an older
         * version is read from its "Reduce motion": only a stored true, which was a press, becomes
         * [Off]. Every other old choice, the setup's "Lighter" too, is [Full].
         */
        fun resolve(stored: String?, reduceMotionPressed: Boolean?): Effects =
            if (stored != null) of(stored) else if (reduceMotionPressed == true) Off else Full
    }
}

/**
 * Whether this device is short of memory, set by the app at start. It makes pictures smaller unless
 * [Effects.Full] was chosen by hand.
 */
object DeviceMemory {
    @Volatile
    var short: Boolean = false
}
