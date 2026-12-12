package com.tmplayer.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A cast keeps the phone awake while its video is on the TV (Q4, 2026-12-11: "casting starts fine,
 * then closes after a while"). The Cast framework 22.x runs no foreground service, so a Google Cast
 * session with the screen off left the cast server and TDLib's download asleep, and the TV starved.
 */
class CastKeepAliveTest {

    private class Side : CastSupport {
        val state = MutableStateFlow<CastSessionState>(CastSessionState.Idle)
        var accepts = true
        val calls = ArrayList<String>()
        override val available = true
        override val devices: StateFlow<List<CastDeviceInfo>> = MutableStateFlow(emptyList())
        override val session: StateFlow<CastSessionState> get() = state
        override val remote: StateFlow<RemoteStatus> = MutableStateFlow(RemoteStatus())
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connect(id: String) = Unit
        override fun endSession() { calls += "end"; state.value = CastSessionState.Idle }
        override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) = onResult(accepts)
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(positionMs: Long) = Unit
        override fun stopMedia() { calls += "stopMedia" }
        override fun setVolume(level: Double) = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun setActiveTracks(ids: List<Long>) = Unit
        override fun setRate(rate: Double) = Unit
    }

    private class Recorder : KeepAlive {
        val log = ArrayList<String>()
        override fun hold(title: String, device: String) { log += "hold $title on $device" }
        override fun release() { log += "release" }
    }

    private fun request(title: String = "Episode 1") = CastLoadRequest(url = "http://192.168.1.2:1/t/v.mp4", mime = "video/mp4", title = title, subtitle = "", durationMs = 0, startMs = 0)

    private fun connected(side: Side, name: String = "Living Room") {
        side.state.value = CastSessionState.Connected(name, "Chromecast", null)
    }

    private fun setUp(): Triple<Side, Recorder, CastSupport> {
        val side = Side()
        val keep = Recorder()
        return Triple(side, keep, KeepAliveCastSupport(side, keep, Dispatchers.Unconfined))
    }

    @Test
    fun `a video loaded on the TV holds the phone awake`() {
        val (side, keep, support) = setUp()
        connected(side)
        var result: Boolean? = null
        support.load(request()) { result = it }
        assertEquals(true, result)
        assertEquals(listOf("hold Episode 1 on Living Room"), keep.log)
    }

    @Test
    fun `the hold is made as the load is sent, while the player is in view`() {
        val (side, keep, _) = setUp()
        connected(side)
        var seenAtLoad: List<String>? = null
        val asking = object : CastSupport by side {
            override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) { seenAtLoad = keep.log.toList(); onResult(true) }
        }
        KeepAliveCastSupport(asking, keep, Dispatchers.Unconfined).load(request()) {}
        assertEquals(listOf("hold Episode 1 on Living Room"), seenAtLoad)
    }

    @Test
    fun `a refused load lets go of the hold it made, and only that`() {
        val (side, keep, support) = setUp()
        connected(side)
        side.accepts = false
        support.load(request()) {}
        assertEquals(listOf("hold Episode 1 on Living Room", "release"), keep.log)
        side.state.value = CastSessionState.Idle
        // Nothing held, so nothing let go: a stale Google session must not stop a DLNA cast's service.
        assertEquals(listOf("hold Episode 1 on Living Room", "release"), keep.log)
        connected(side)
        side.accepts = true
        support.load(request()) {}
        keep.log.clear()
        // A reload the TV refuses while the first video is still on it keeps the hold.
        side.accepts = false
        support.load(request()) {}
        assertEquals(listOf("hold Episode 1 on Living Room"), keep.log)
    }

    @Test
    fun `a suspended session keeps the hold, a lost one lets it go`() {
        val (side, keep, support) = setUp()
        connected(side)
        support.load(request()) {}
        keep.log.clear()
        side.state.value = CastSessionState.Suspended("Living Room")
        assertEquals(emptyList<String>(), keep.log)
        connected(side)
        assertEquals(emptyList<String>(), keep.log)
        side.state.value = CastSessionState.Lost("Living Room")
        assertEquals(listOf("release"), keep.log)
    }

    @Test
    fun `a session ended from outside lets go`() {
        val (side, keep, support) = setUp()
        connected(side)
        support.load(request()) {}
        keep.log.clear()
        side.state.value = CastSessionState.Idle
        assertEquals(listOf("release"), keep.log)
    }

    @Test
    fun `stopping the video or the session lets go before the TV is told`() {
        val (side, keep, support) = setUp()
        connected(side)
        support.load(request()) {}
        keep.log.clear()
        support.stopMedia()
        assertEquals(listOf("release"), keep.log)
        assertEquals(listOf("stopMedia"), side.calls)
        support.load(request("Episode 2")) {}
        keep.log.clear()
        support.endSession()
        assertEquals("release", keep.log.first())
        assertEquals(listOf("stopMedia", "end"), side.calls)
    }

    @Test
    fun `a DLNA hold outlives Google Cast holding and letting go`() {
        var starts = 0
        val holders = KeepAliveHolders(start = { starts++; true })
        holders.hold(CastKind.Dlna, "A", "Attic TV")
        // Google Cast's side reports Idle at start and on every stale session: it held nothing.
        holders.release(CastKind.GoogleCast)
        holders.hold(CastKind.GoogleCast, "B", "Chromecast")
        assertEquals(CastKind.Dlna to KeepAliveHold("A", "Attic TV"), KeepAliveHolders.shown(holders.holds.value))
        holders.release(CastKind.GoogleCast)
        assertEquals(mapOf(CastKind.Dlna to KeepAliveHold("A", "Attic TV")), holders.holds.value)
        assertEquals(CastKind.Dlna to KeepAliveHold("A", "Attic TV"), KeepAliveHolders.shown(holders.holds.value))
        holders.hold(CastKind.GoogleCast, "B", "Chromecast")
        holders.release(CastKind.Dlna)
        assertEquals(CastKind.GoogleCast to KeepAliveHold("B", "Chromecast"), KeepAliveHolders.shown(holders.holds.value))
        holders.releaseAll()
        assertEquals(emptyMap<CastKind, KeepAliveHold>(), holders.holds.value)
        assertEquals(null, KeepAliveHolders.shown(holders.holds.value))
        assertEquals(3, starts)
    }

    @Test
    fun `a start Android refused is tried again when the app is in view`() {
        var allowed = false
        var starts = 0
        val holders = KeepAliveHolders(start = { starts++; allowed })
        holders.hold(CastKind.GoogleCast, "B", "Chromecast")
        holders.onForeground()
        assertEquals(2, starts)
        allowed = true
        holders.onForeground()
        assertEquals(3, starts)
        // Running now: coming back to the app starts nothing more.
        holders.onForeground()
        assertEquals(3, starts)
        // Ended by the system while still held: started again, and nothing once all is let go.
        holders.serviceStopped()
        assertEquals(4, starts)
        holders.releaseAll()
        holders.serviceStopped()
        holders.onForeground()
        assertEquals(4, starts)
    }
}
