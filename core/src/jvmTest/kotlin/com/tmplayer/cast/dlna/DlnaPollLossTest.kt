package com.tmplayer.cast.dlna

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress

/** When a TV that does not answer is lost: its silence alone, over time, never an answer it gave. */
class DlnaPollLossTest {

    private var now = 0L

    private class Script : SoapTransport {
        var transport: SoapResult = SoapResult.Ok(mapOf("CurrentTransportState" to "PLAYING", "CurrentTransportStatus" to "OK"))

        override fun call(service: DlnaService, action: String, args: List<Pair<String, String>>): SoapResult = when (action) {
            "GetTransportInfo" -> transport
            else -> if (transport is SoapResult.Ok) SoapResult.Ok(emptyMap()) else transport
        }
    }

    private val script = Script()
    private var lost = 0

    private fun renderer(): DlnaRenderer {
        val device = DlnaDevice(
            DeviceDescription(
                udn = "uuid:1", friendlyName = "TV", manufacturer = null, modelName = null, iconUrl = null,
                avTransport = DlnaService("urn:schemas-upnp-org:service:AVTransport:1", "http://192.168.1.50/av"),
                renderingControl = null, connectionManager = null,
            ),
            InetAddress.getByName("192.168.1.50"), "http://192.168.1.50/d.xml",
        )
        val r = DlnaRenderer(device, script, clock = { now }, sleep = {})
        r.listen(onMedia = {}, onLost = { lost++ })
        r.pollOnce()
        return r
    }

    private fun DlnaRenderer.pollEvery(ms: Long, times: Int) = repeat(times) {
        now += ms
        pollOnce()
    }

    @Test
    fun `a fault three times in a row is not a lost TV`() {
        val r = renderer()
        script.transport = SoapResult.Fault(500, 501, "Action Failed")
        r.pollEvery(20_000, 4)
        assertEquals(0, lost)
    }

    @Test
    fun `a control port closed for 10 s and back keeps the session`() {
        val r = renderer()
        val up = script.transport
        script.transport = SoapResult.Failed("Connection refused")
        r.pollEvery(2_000, 5)
        script.transport = up
        r.pollEvery(1_000, 1)
        script.transport = SoapResult.Failed("Connection refused")
        r.pollEvery(2_000, 5)
        assertEquals(0, lost)
    }

    @Test
    fun `a TV that has not answered for 30 s is lost`() {
        val r = renderer()
        script.transport = SoapResult.Failed("Connection refused")
        r.pollEvery(5_000, 5)
        assertEquals("25 s is not yet lost", 0, lost)
        r.pollEvery(5_000, 1)
        assertEquals(1, lost)
    }
}
