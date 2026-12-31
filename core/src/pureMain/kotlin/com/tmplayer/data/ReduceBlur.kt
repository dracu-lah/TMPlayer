package com.tmplayer.data

/** The viewer's "Reduce blur", per device. */
enum class BlurChoice(val stored: String) {
    Automatic("automatic"),
    On("on"),
    Off("off"),
    ;

    companion object {
        /** The stored word; anything else reads as [Automatic]. */
        fun of(stored: String?): BlurChoice = entries.firstOrNull { it.stored == stored } ?: Automatic
    }
}

/**
 * Whether decorative blur is left out: the glass of bars, sheets and the player, and the blurred
 * backdrops. Never the privacy blur over an 18+ picture, which asks nothing here. A choice made by
 * hand beats the device. Fast mode, a television and high contrast still take the glass away
 * whatever is chosen here.
 */
object ReduceBlur {
    /**
     * No glass. Under Automatic a device with blur switched off, or animations reduced
     * ([effectsFull] false, which is what took the glass away before this setting existed).
     */
    fun glass(choice: BlurChoice, deviceOff: Boolean, effectsFull: Boolean): Boolean =
        when (choice) {
            BlurChoice.On -> true
            BlurChoice.Off -> false
            BlurChoice.Automatic -> deviceOff || !effectsFull
        }

    /** No blurred backdrops. Reducing animations never took these away, so it still does not. */
    fun pictures(choice: BlurChoice, deviceOff: Boolean): Boolean =
        choice == BlurChoice.On || (choice == BlurChoice.Automatic && deviceOff)

    /**
     * Whether an Android 12 device has blur switched off. [crossWindow] false alone does not say so:
     * a phone whose maker did not declare window blur answers false for ever, while blur inside an
     * app works there. So it counts only with the developer switch ([switchedOff]) or battery saver
     * beside it; unknown keeps today's look.
     */
    fun androidDeviceOff(crossWindow: Boolean, switchedOff: Boolean, powerSave: Boolean): Boolean =
        !crossWindow && (switchedOff || powerSave)
}
