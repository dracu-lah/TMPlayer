package com.tmplayer.desktop.os

import com.tmplayer.desktop.cast.CastPlaybackEngine
import com.tmplayer.desktop.cast.CastTarget
import com.tmplayer.desktop.cast.CastTitle
import com.tmplayer.desktop.cast.Receiver
import com.tmplayer.desktop.cast.SwitchingEngine
import com.tmplayer.desktop.player.OpenPrefs
import com.tmplayer.desktop.player.PlayerMouseTest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.openani.mediamp.source.UriMediaData

class SleepWatchTest {

    private fun playing() = PlayerMouseTest.FakeEngine().also {
        runBlocking { it.open(UriMediaData("night-train.mkv"), 0, OpenPrefs()) }
    }

    @Test
    fun `sleep and lock pause, wake and unlock never play`() {
        for (event in PowerEvent.entries) {
            val engine = playing()
            pauseWhenAway(event, engine)
            assertEquals(event.name, event == PowerEvent.Wake || event == PowerEvent.Unlock, engine.state.value.playing)
        }
        val paused = playing().apply { pause() }
        pauseWhenAway(PowerEvent.Wake, paused)
        assertFalse(paused.state.value.playing)
    }

    @Test
    fun `this computer's engine is paused behind the switch`() {
        val local = playing()
        pauseWhenAway(PowerEvent.Sleep, SwitchingEngine(local))
        assertFalse(local.state.value.playing)
    }

    private fun open(engine: SwitchingEngine) = runBlocking { engine.open(UriMediaData("night-train.mkv"), 0, OpenPrefs()) }

    @Test
    fun `a video still opening when the screen locks opens paused, woken or not`() {
        val local = PlayerMouseTest.FakeEngine()
        val engine = SwitchingEngine(local)
        engine.openStarted()
        pauseWhenAway(PowerEvent.Lock, engine)
        pauseWhenAway(PowerEvent.Unlock, engine)
        open(engine)
        assertFalse(engine.state.value.playing)
    }

    @Test
    fun `a sleep while mpv is loading the file pauses it too`() = runBlocking {
        val local = PlayerMouseTest.FakeEngine().apply { gate = CompletableDeferred() }
        val engine = SwitchingEngine(local)
        engine.openStarted()
        val opening = launch(start = CoroutineStart.UNDISPATCHED) { engine.open(UriMediaData("night-train.mkv"), 0, OpenPrefs()) }
        pauseWhenAway(PowerEvent.Sleep, engine)
        local.gate!!.complete(Unit)
        opening.join()
        assertFalse(engine.state.value.playing)
    }

    @Test
    fun `an open started after unlock, or after an open video was paused, plays`() {
        val engine = SwitchingEngine(PlayerMouseTest.FakeEngine())
        engine.openStarted()
        pauseWhenAway(PowerEvent.Lock, engine)
        engine.openStarted()
        open(engine)
        assertTrue(engine.state.value.playing)
        pauseWhenAway(PowerEvent.Lock, engine)
        assertFalse(engine.state.value.playing)
        open(engine)
        assertTrue(engine.state.value.playing)
    }

    @Test
    fun `during a cast nothing is remembered`() {
        val target = com.tmplayer.cast.dlna.DlnaDevice(
            com.tmplayer.cast.dlna.DeviceDescription(
                "uuid:t", "Bedroom TV", "Acme", "T1000", null,
                com.tmplayer.cast.dlna.DlnaService("urn:schemas-upnp-org:service:AVTransport:1", "http://127.0.0.1/av"), null, null,
            ),
            java.net.InetAddress.getLoopbackAddress(), "http://127.0.0.1/d.xml",
        )
        val receiver = Receiver.of(CastTarget.of(target))
        val engine = SwitchingEngine(PlayerMouseTest.FakeEngine())
        engine.openStarted()
        engine.switchTo(CastPlaybackEngine(receiver) { CastTitle("Episode 4") })
        pauseWhenAway(PowerEvent.Lock, engine)
        engine.switchTo(engine.local, tellReceiver = false)
        open(engine)
        assertTrue(engine.state.value.playing)
        receiver.close()
    }

    @Test
    fun `Windows messages and Mac names mean what they say`() {
        assertEquals(PowerEvent.Sleep, WindowsSleepWatch.event(0x218, 0x4))
        assertEquals(PowerEvent.Wake, WindowsSleepWatch.event(0x218, 0x12))
        assertEquals(PowerEvent.Lock, WindowsSleepWatch.event(0x2B1, 0x7))
        assertEquals(PowerEvent.Unlock, WindowsSleepWatch.event(0x2B1, 0x8))
        assertEquals(null, WindowsSleepWatch.event(0x218, 0xA))
        assertEquals(null, WindowsSleepWatch.event(0x10, 0x4))
        assertEquals(PowerEvent.entries.toSet(), MacSleepWatch.NAMES.values.toSet())
    }

    class FakeLogind : Login1Manager {
        override fun getObjectPath() = "/org/freedesktop/login1"
        override fun GetSession(id: String) = DBusPath(SESSION)
        override fun GetSessionByPID(pid: UInt32) = DBusPath(SESSION)
    }

    /** A logind of our own on a bus of our own: nothing here reaches the computer's. */
    @Test
    fun `a fake logind on a private bus is heard, and the delay lock is let go for the sleep`() {
        assumeTrue(OsInfo.isLinux && OsInfo.onPath("dbus-daemon"))
        val daemon = ProcessBuilder("dbus-daemon", "--session", "--nofork", "--print-address").start()
        try {
            val address = daemon.inputStream.bufferedReader().readLine()
            fun connect(): DBusConnection = DBusConnectionBuilder.forAddress(address).withShared(false).build()
            connect().use { logind ->
                logind.requestBusName("org.freedesktop.login1")
                logind.exportObject("/org/freedesktop/login1", FakeLogind())
                val heard = LinkedBlockingQueue<PowerEvent>()
                val taken = AtomicInteger()
                val letGo = AtomicInteger()
                val watch = LinuxSleepWatch(
                    { heard.put(it) }, ::connect, ::connect,
                    delayLock = {
                        taken.incrementAndGet()
                        AutoCloseable { letGo.incrementAndGet() }
                    },
                    saveMs = 10,
                )
                watch.use {
                    fun next() = heard.poll(5, TimeUnit.SECONDS)
                    val until = System.nanoTime() + 5_000_000_000
                    while (!watch.ready && System.nanoTime() < until) Thread.sleep(10)
                    assertTrue(watch.ready)
                    assertEquals(1, taken.get())

                    logind.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", true))
                    assertEquals(PowerEvent.Sleep, next())
                    while (letGo.get() == 0 && System.nanoTime() < until) Thread.sleep(10)
                    assertEquals(1, letGo.get())
                    logind.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", false))
                    assertEquals(PowerEvent.Wake, next())
                    assertEquals(2, taken.get())

                    // Another user's session locking is not ours.
                    logind.sendMessage(Login1Session.Lock("/org/freedesktop/login1/session/_9"))
                    logind.sendMessage(Login1Session.Lock(SESSION))
                    assertEquals(PowerEvent.Lock, next())
                    logind.sendMessage(
                        Properties.PropertiesChanged(SESSION, "org.freedesktop.login1.Session", mapOf("LockedHint" to Variant(false)), emptyList()),
                    )
                    assertEquals(PowerEvent.Unlock, next())
                    logind.sendMessage(FdoScreenSaverSignals.ActiveChanged("/org/freedesktop/ScreenSaver", true))
                    assertEquals(PowerEvent.Lock, next())
                }
                assertEquals(2, letGo.get())
            }
        } finally {
            daemon.destroy()
        }
    }

    private companion object {
        const val SESSION = "/org/freedesktop/login1/session/_1"
    }
}
