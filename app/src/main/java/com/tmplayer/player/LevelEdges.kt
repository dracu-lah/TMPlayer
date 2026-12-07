package com.tmplayer.player

/** Which stop of a brightness or volume drag the finger has just reached. */
enum class LevelEdge {
    /** The bottom: silent, or the dimmest the drag allows. */
    Floor,

    /** The top of the drag's scale: 100 per cent, or 200 where the volume boost is in play. */
    Ceiling,

    /** The volume went past 100 per cent into the boost. */
    BoostEntry,
}

/**
 * Says once per drag when a brightness or volume level reaches a stop, so each stop gets one tick
 * and a finger held at it, or a thumb that wobbles on it, stays quiet. One instance per gesture
 * class: [reset] at the start of each drag. Pure, so every case is tested without a device.
 */
class LevelEdges {
    private var floor = false
    private var ceiling = false
    private var boost = false

    fun reset() {
        floor = false
        ceiling = false
        boost = false
    }

    /**
     * The drag is at [level] (a fraction; for volume 0 to 2). [top] is the scale's end; [floorAt] is
     * the lowest the drag can reach (brightness never goes fully dark). [boostFrom] is the level a
     * volume drag goes past into the boost, or null for brightness. Garbage reads as no stop.
     */
    fun observe(level: Float, top: Float, floorAt: Float = 0f, boostFrom: Float? = null): LevelEdge? {
        if (level.isNaN() || top.isNaN() || top <= floorAt) return null
        return when {
            level <= floorAt -> LevelEdge.Floor.takeUnless { floor }?.also { floor = true }
            level >= top -> LevelEdge.Ceiling.takeUnless { ceiling }?.also { ceiling = true }
            boostFrom != null && level > boostFrom -> LevelEdge.BoostEntry.takeUnless { boost }?.also { boost = true }
            else -> null
        }
    }
}
