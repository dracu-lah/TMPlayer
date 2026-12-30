package com.tmplayer.data

/**
 * What says a device is weak before it has drawn anything: the one rule for it, in place of the
 * three that disagreed. [LowEndDevice.isLowEnd] left 2 GB televisions out, [LowEndDevice.tightMemory]
 * counted them for the player only. Core count, chip names and a 32-bit system with more memory are
 * not facts: such devices are found by measuring.
 */
data class FastFacts(
    /** Android's own low RAM flag. */
    val lowRamDevice: Boolean = false,
    val totalMemoryBytes: Long? = null,
    val tv: Boolean = false,
    val process64Bit: Boolean = true,
    /** Android's API level, or null elsewhere. */
    val sdk: Int? = null,
    /** The processor draws the window (desktop). */
    val softwareRenderer: Boolean = false,
) {
    /** Why this device is weak, the first fact that says so, or null. */
    val reason: FastReason?
        get() {
            val lowEnd = LowEndDevice.isLowEnd(lowRamDevice, totalMemoryBytes, tv)
            return when {
                LowEndDevice.tightMemory(lowEnd, process64Bit, totalMemoryBytes) -> FastReason.Memory
                sdk != null && sdk < DeviceFitRules.MIN_COMFORTABLE_SDK -> FastReason.OldSystem
                softwareRenderer -> FastReason.Renderer
                else -> null
            }
        }

    val weak: Boolean get() = reason != null
}

/** The viewer's Fast mode, per device. */
enum class FastChoice(val stored: String) {
    Automatic("automatic"),
    On("on"),
    Off("off"),
    ;

    companion object {
        /** The stored word; anything else reads as [Automatic]. */
        fun of(stored: String?): FastChoice = entries.firstOrNull { it.stored == stored } ?: Automatic
    }
}

/** Why Fast mode is on or off; [logged] is the word a report carries. */
enum class FastReason(val logged: String) {
    Hand("hand"),
    FullByHand("full-by-hand"),
    Memory("memory"),
    OldSystem("old-system"),
    Renderer("renderer"),
    SlowFrames("slow-frames"),
    None("none"),
}

data class FastVerdict(val on: Boolean, val reason: FastReason)

/**
 * Fast mode is about what the app costs to draw: no glass, a carousel that stands still, smaller
 * posters. "Animations and effects" stays what it is, taste. What keeps the player from running out
 * of memory follows the device's facts and never this.
 */
object FastMode {

    /**
     * Whether nothing moves at all: a really weak television. Fast mode being on is not enough, it
     * also counts 2 GB televisions with a 32-bit app, strong ones among them. Really weak is
     * [LowEndDevice.isLowEnd], measured slow, or Fast mode set on by hand. Fast mode Off keeps the
     * motion, and so does "Animations and effects" set to Full by hand ([effectsStored]).
     * [setupLight] is a device short of memory that still holds 1.29.11's weak pair
     * ([Effects.bySetup]) and no choice of its own: it stood still there, so it stays so.
     */
    fun still(choice: FastChoice, facts: FastFacts, slow: Boolean, effectsStored: String?, setupLight: Boolean = false): Boolean =
        facts.tv && choice != FastChoice.Off && effectsStored != Effects.Full.stored &&
            (choice == FastChoice.On || slow || setupLight ||
                LowEndDevice.isLowEnd(facts.lowRamDevice, facts.totalMemoryBytes, tv = true))

    /**
     * [slow] is the measured verdict, [effectsStored] the stored word of "Animations and effects":
     * a stored "full" was pressed by hand, so Automatic leaves that device alone.
     */
    fun resolve(choice: FastChoice, facts: FastFacts, slow: Boolean, effectsStored: String?): FastVerdict {
        val fact = facts.reason
        return when {
            choice != FastChoice.Automatic -> FastVerdict(choice == FastChoice.On, FastReason.Hand)
            effectsStored == Effects.Full.stored -> FastVerdict(false, FastReason.FullByHand)
            fact != null -> FastVerdict(true, fact)
            slow -> FastVerdict(true, FastReason.SlowFrames)
            else -> FastVerdict(false, FastReason.None)
        }
    }
}
