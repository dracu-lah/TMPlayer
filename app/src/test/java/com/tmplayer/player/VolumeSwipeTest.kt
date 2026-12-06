package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The volume swipe's one scale: the device's volume, then Volume boost 100 to 200 per cent. */
class VolumeSwipeTest {

    @Test
    fun `below the top the swipe is the device's volume and the boost is off`() {
        for (p in listOf(0f, 0.25f, 0.5f, 0.99f, 1f)) {
            val spot = VolumeSwipe.spotAt(p, boostAllowed = true)
            assertEquals(p, spot.system, 0f)
            assertEquals(VolumeSwipe.BOOST_OFF, spot.boostPercent)
            assertEquals(p, spot.level, 0.0001f)
        }
    }

    @Test
    fun `past the top the device stays at its maximum and the boost climbs to 200`() {
        assertEquals(VolumeSwipe.Spot(1f, 150), VolumeSwipe.spotAt(1.25f, true))
        assertEquals(1.5f, VolumeSwipe.spotAt(1.25f, true).level, 0.0001f)
        assertEquals(VolumeSwipe.Spot(1f, 200), VolumeSwipe.spotAt(VolumeSwipe.POSITION_MAX, true))
        assertEquals(2f, VolumeSwipe.spotAt(VolumeSwipe.POSITION_MAX, true).level, 0.0001f)
        // A finger that goes on is held at 200.
        assertEquals(VolumeSwipe.Spot(1f, 200), VolumeSwipe.spotAt(9f, true))
    }

    @Test
    fun `exactly at 100 is the top of the device with no boost, and below 0 is silent`() {
        assertEquals(VolumeSwipe.Spot(1f, 100), VolumeSwipe.spotAt(1f, true))
        assertEquals(VolumeSwipe.Spot(0f, 100), VolumeSwipe.spotAt(-3f, true))
        assertEquals(VolumeSwipe.Spot(0f, 100), VolumeSwipe.spotAt(Float.NaN, true))
    }

    @Test
    fun `without the boost the scale ends at the device's maximum`() {
        assertEquals(VolumeSwipe.Spot(1f, 100), VolumeSwipe.spotAt(1.4f, boostAllowed = false))
        assertEquals(VolumeSwipe.Spot(0.4f, 100), VolumeSwipe.spotAt(0.4f, boostAllowed = false))
    }

    @Test
    fun `dragging back down leaves the boost first and only then lowers the device`() {
        // The same line walked back: 200, 150, 100, then the device's own steps.
        val walk = listOf(1.5f, 1.25f, 1f, 0.8f, 0.4f).map { VolumeSwipe.spotAt(it, true) }
        assertEquals(listOf(200, 150, 100, 100, 100), walk.map { it.boostPercent })
        assertEquals(listOf(1f, 1f, 1f, 0.8f, 0.4f), walk.map { it.system })
        assertEquals(walk.map { it.level }.sortedDescending(), walk.map { it.level })
    }

    @Test
    fun `a drag starts where the sound is`() {
        assertEquals(0.6f, VolumeSwipe.positionOf(0.6f, 100), 0f)
        assertEquals(1f, VolumeSwipe.positionOf(1f, 100), 0f)
        assertEquals(1.25f, VolumeSwipe.positionOf(1f, 150), 0f)
        assertEquals(1.5f, VolumeSwipe.positionOf(1f, 200), 0f)
        // The boost is parked above a device the keys lowered: the drag starts on the device's range.
        assertEquals(0.6f, VolumeSwipe.positionOf(0.6f, 150), 0f)
        // And the swipe's own answer round trips.
        for (boost in 100..200 step 5) {
            val spot = VolumeSwipe.spotAt(VolumeSwipe.positionOf(1f, boost), true)
            assertEquals(boost, spot.boostPercent)
        }
    }

    @Test
    fun `garbage stored or reported boost lands in 100 to 200`() {
        assertEquals(100, VolumeSwipe.sanitise(null as Int?))
        assertEquals(100, VolumeSwipe.sanitise(-40))
        assertEquals(200, VolumeSwipe.sanitise(Int.MAX_VALUE))
        assertEquals(100, VolumeSwipe.sanitise(Float.NaN))
        assertEquals(200, VolumeSwipe.sanitise(Float.POSITIVE_INFINITY))
        assertEquals(100, VolumeSwipe.sanitise(Float.NEGATIVE_INFINITY))
        assertEquals(1f, VolumeSwipe.positionOf(Float.NaN, 100) + 1f, 0f)
        assertTrue(VolumeSwipe.positionOf(7f, 999) <= VolumeSwipe.POSITION_MAX)
    }
}
