package com.tmplayer.data

import com.tmplayer.data.MeteredStep.Ask
import com.tmplayer.data.MeteredStep.GoOn
import com.tmplayer.data.MeteredStep.Hold
import com.tmplayer.data.MeteredStep.Nothing
import org.junit.Assert.assertEquals
import org.junit.Test

class MeteredWatchTest {

    private val small = 200L * 1024 * 1024
    private val large = 900L * 1024 * 1024

    private fun step(
        setting: MobileData = MobileData.Ask,
        size: Long = large,
        metered: Boolean = true,
        online: Boolean = true,
        whole: Boolean = false,
        agreed: Boolean = false,
        casting: Boolean = false,
        television: Boolean = false,
        forMs: Long = MeteredWatch.SETTLE_MS,
        held: Boolean = false,
    ) = MeteredWatch.step(metered, online, setting, whole, agreed, size, casting, television, forMs, held)

    @Test
    fun `each setting on a small and a large video`() {
        assertEquals(Hold, step(MobileData.Never, small))
        assertEquals(Hold, step(MobileData.Never, large))
        // A yes given under Ask does not undo Never.
        assertEquals(Hold, step(MobileData.Never, agreed = true))
        assertEquals(Nothing, step(MobileData.Ask, small))
        assertEquals(Ask, step(MobileData.Ask, large))
        assertEquals(Nothing, step(MobileData.Ask, agreed = true))
        assertEquals(Nothing, step(MobileData.Allow, small))
        assertEquals(Nothing, step(MobileData.Allow, large))
    }

    @Test
    fun `nothing for a whole file, a cast or a television`() {
        assertEquals(Nothing, step(MobileData.Never, whole = true))
        assertEquals(Nothing, step(MobileData.Never, casting = true))
        assertEquals(Nothing, step(MobileData.Never, television = true))
    }

    @Test
    fun `a short handover asks nothing`() {
        assertEquals(Nothing, step(forMs = 0))
        assertEquals(Nothing, step(MobileData.Never, forMs = MeteredWatch.SETTLE_MS - 1))
        assertEquals(Nothing, step(metered = false, forMs = 0))
    }

    @Test
    fun `an unmetered or unknown network leaves a playing video alone`() {
        // NetworkMonitor reads an unknown network as unmetered.
        assertEquals(Nothing, step(MobileData.Never, metered = false, forMs = 0))
    }

    @Test
    fun `back on wi-fi what was held goes on, and no network is not wi-fi`() {
        assertEquals(GoOn, step(MobileData.Never, metered = false, forMs = 0, held = true))
        assertEquals(Nothing, step(MobileData.Never, metered = false, online = false, forMs = 0, held = true))
        // A flapping line: metered again while held stays held at once.
        assertEquals(Hold, step(MobileData.Never, forMs = 0, held = true))
        assertEquals(Ask, step(forMs = 0, held = true))
    }

    @Test
    fun `held goes on once nothing stops it any more`() {
        assertEquals(GoOn, step(agreed = true, held = true))
        assertEquals(GoOn, step(MobileData.Allow, held = true))
        assertEquals(GoOn, step(MobileData.Never, whole = true, held = true))
    }

    @Test
    fun `a video the viewer paused is never told to go on`() {
        // GoOn is only ever said to the watch's own hold.
        for (setting in MobileData.entries) {
            assert(step(setting, metered = false, held = false) != GoOn)
            assert(step(setting, agreed = true, held = false) != GoOn)
        }
    }
}
