package com.tmplayer.desktop.os

import com.tmplayer.data.FastChoice
import com.tmplayer.data.FastReason
import com.tmplayer.data.FastVerdict
import com.tmplayer.data.FrameVerdict
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/** Fast mode on a computer: what counts as weak, which frames are judged, and that a hand choice wins. */
class DesktopFastModeTest {

    private val scope = CoroutineScope(Dispatchers.Default)
    private val lowEnd = Motion.lowEnd

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-fast-desktop").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @After
    fun tearDown() {
        scope.cancel()
        Motion.lowEnd = lowEnd
    }

    private fun reason(memoryMb: Long?, software: Boolean, remote: Boolean = false) =
        DesktopMachine(memoryMb, software, remote).facts.reason

    @Test
    fun `a small computer or one that draws with the processor is weak, a remote session is not`() {
        assertEquals(FastReason.Memory, reason(1_900, software = false))
        assertEquals(FastReason.Renderer, reason(16_000, software = true))
        assertNull(reason(3_900, software = false))
        assertNull(reason(null, software = false))
        assertNull(reason(0, software = false))
        assertNull(reason(-5, software = false))
        assertNull(reason(16_000, software = true, remote = true))
    }

    @Test
    fun `remote desktop is told from what the system says`() {
        assertTrue(remoteSession(mapOf("SESSIONNAME" to "RDP-Tcp#3")::get, remoteMetric = null))
        assertTrue(remoteSession(mapOf("SESSIONNAME" to "Console")::get, remoteMetric = true))
        assertTrue(remoteSession(mapOf("XRDP_SESSION" to "1")::get, remoteMetric = null))
        assertFalse(remoteSession(mapOf("SESSIONNAME" to "Console")::get, remoteMetric = false))
        assertFalse(remoteSession({ null }, remoteMetric = null))
    }

    /** A feed past the app's start and the page's first visit, and the clock it was fed with. */
    private class Run(start: Long = 0, figures: FrameVerdict.Figures = FrameVerdict.Figures()) {
        val meter = FrameVerdict.Meter(false, start, figures)
        val feed = DesktopFrames(start).also { it.meter = meter }
        var now = start

        init {
            feed.frame("home", now, 1, shown)
            now += 60_000
        }

        /** [count] frames [gap] ms apart that each took [cost], a key or wheel every [input] ms. */
        fun frames(count: Int, gap: Long, cost: Long, input: Long = 200, how: Conditions = shown, page: String = "home") {
            var pressed = Long.MIN_VALUE / 2
            repeat(count) {
                now += gap
                if (now - pressed >= input) {
                    pressed = now - cost
                    feed.input(pressed)
                }
                feed.frame(page, now, cost, how)
            }
        }

        val slowWindows get() = meter.figures.windows.count { it.slow }

        companion object {
            val shown = Conditions(shown = true, hz = 60.0, remote = false, saving = false)
        }
    }

    @Test
    fun `a slow computer is slow once two starts have said so`() {
        val first = Run()
        first.frames(600, gap = 60, cost = 55)
        assertEquals(2, first.slowWindows)
        assertEquals(FrameVerdict.Verdict.Measuring, first.meter.figures.verdict)
        val second = Run(start = 1_000_000, figures = first.meter.figures)
        second.frames(300, gap = 60, cost = 55)
        assertEquals(FrameVerdict.Verdict.Slow, second.meter.figures.verdict)
    }

    @Test
    fun `a fast computer is not slow, however rarely the screen changes`() {
        for ((gap, cost) in listOf(16L to 3L, 7L to 3L, 87L to 3L, 87L to 16L, 190L to 4L)) {
            val run = Run()
            run.frames(600, gap, cost)
            assertEquals("$gap $cost", 0, run.slowWindows)
            assertEquals("$gap $cost", 2, run.meter.figures.windows.size)
        }
    }

    @Test
    fun `a high rate screen asks for no more than sixty a second`() {
        val run = Run()
        run.frames(600, gap = 17, cost = 12, how = Run.shown.copy(hz = 165.0))
        assertEquals(0, run.slowWindows)
    }

    @Test
    fun `nothing counts in the background, on a slow screen, over remote desktop, saving power or in a video`() {
        val left = listOf(
            Run.shown.copy(shown = false),
            Run.shown.copy(hz = 30.0),
            Run.shown.copy(hz = 24.0),
            Run.shown.copy(hz = null),
            Run.shown.copy(remote = true),
            Run.shown.copy(saving = true),
        )
        for (how in left) {
            val run = Run()
            run.frames(600, gap = 60, cost = 55, how = how)
            assertTrue("$how", run.meter.figures.windows.isEmpty())
        }
        val video = Run()
        video.frames(600, gap = 60, cost = 55, page = WindowMeter.PLAYER)
        assertTrue(video.meter.figures.windows.isEmpty())
    }

    @Test
    fun `not the start, not a page's first seconds, not at rest and not just after coming back`() {
        val meter = FrameVerdict.Meter(false, 0, FrameVerdict.Figures())
        val feed = DesktopFrames(0).also { it.meter = meter }
        // The start: 30 s of slow frames under a held key.
        for (now in 0L until 30_000L step 60) {
            feed.input(now)
            feed.frame("home", now, 55, Run.shown)
        }
        assertTrue(meter.figures.windows.isEmpty())
        val run = Run()
        // At rest: no key, no wheel for minutes.
        run.frames(600, gap = 60, cost = 55, input = Long.MAX_VALUE / 4)
        assertTrue(run.meter.figures.windows.isEmpty())
        // A page's first seconds.
        run.frames(100, gap = 60, cost = 55, page = "chats")
        assertTrue(run.meter.figures.windows.isEmpty())
        // Back from behind another window: a few seconds are left out.
        val back = Run()
        back.feed.away(back.now)
        back.frames(70, gap = 60, cost = 55)
        assertTrue(back.meter.figures.windows.isEmpty())
    }

    private suspend fun until(check: () -> Boolean) = withTimeout(10_000) { while (!check()) delay(20) }

    @Test
    fun `a fallback to the processor after the first frame switches it on, and Off by hand wins`() = runBlocking {
        val settings = store()
        val fast = DesktopFastMode(memoryMb = { 16_000 }, remote = { false })
        fast.follow(scope, settings)
        fast.renderer(software = false)
        until { !Motion.lowEnd }
        fast.renderer(software = true)
        until { Motion.lowEnd }
        assertEquals(FastVerdict(true, FastReason.Renderer), settings.fastMode(fast.machine.value.facts).first())
        settings.setFastChoice(FastChoice.Off)
        until { !Motion.lowEnd }
    }

    @Test
    fun `the frame watch hears of a renderer that falls back mid-run`() = runBlocking {
        val settings = store()
        val machine = MutableStateFlow(DesktopMachine(16_000, software = false))
        val seen = MutableStateFlow<Pair<FastChoice, Boolean>?>(null)
        scope.launch { fastInForce(settings, machine).collect { seen.value = it } }
        until { seen.value == FastChoice.Automatic to false }
        machine.value = machine.value.copy(software = true)
        until { seen.value == FastChoice.Automatic to true }
    }

    @Test
    fun `an unknown display rate takes the last screen's away`() {
        val before = System.getProperty("tmplayer.display.hz")
        try {
            LinuxDisplayRate.note(60.0)
            assertEquals(60.0, RenderCheck.displayHz()!!, 0.01)
            LinuxDisplayRate.note(null)
            assertNull(System.getProperty("tmplayer.display.hz"))
        } finally {
            before?.let { System.setProperty("tmplayer.display.hz", it) }
        }
    }

    @Test
    fun `power saving is read on Linux and asked only of a Mac that knows it`() {
        assertTrue(MachineFacts.linuxSaving("low-power\n", "balance_performance"))
        assertTrue(MachineFacts.linuxSaving(null, "power\n"))
        assertFalse(MachineFacts.linuxSaving("balanced", "balance_power"))
        assertFalse(MachineFacts.linuxSaving(null, null))
        assertTrue(MachineFacts.hasLowPowerMode("12.6"))
        assertTrue(MachineFacts.hasLowPowerMode("15"))
        assertFalse(MachineFacts.hasLowPowerMode("11.7"))
        assertFalse(MachineFacts.hasLowPowerMode("10.15.7"))
        assertFalse(MachineFacts.hasLowPowerMode(null))
    }

    @Test
    fun `the screen is polled only while the watch listens`() = runBlocking {
        val reads = AtomicInteger()
        val poll = Poll(scope, 10) { reads.incrementAndGet() }
        delay(50)
        assertEquals(0, reads.get())
        poll.set(true)
        until { reads.get() >= 3 }
        poll.set(false)
        delay(50)
        val after = reads.get()
        delay(100)
        assertEquals(after, reads.get())
    }

    @Test
    fun `where the swap waits for the screen on the event thread only our own drawing is timed`() {
        assertTrue(ownDrawingOnly("OPENGL", linux = true))
        assertTrue(ownDrawingOnly(null, linux = true))
        assertFalse(ownDrawingOnly("SOFTWARE_FAST", linux = true))
        assertFalse(ownDrawingOnly("OPENGL", linux = false))
        assertFalse(ownDrawingOnly("DIRECT3D", linux = false))
        assertFalse(ownDrawingOnly("METAL", linux = false))
    }

    @Test
    fun `the log says it in the same two lines as a phone's, on every system`() = runBlocking {
        val settings = store()
        val lines = fastModeLogLines(settings, DesktopMachine(1_900, software = false, remote = false))
        assertEquals("Fast mode: on, chosen=automatic, reason=memory, facts=1900MB/64bit/graphics, animations=full", lines[0])
        assertEquals("Late frames while moving: not measured (not enough counted frames)", lines[1])
        val remote = fastModeLogLines(settings, DesktopMachine(8_000, software = true, remote = true))
        assertEquals("Fast mode: off, chosen=automatic, reason=none, facts=8000MB/64bit/processor/remote, animations=full", remote[0])
        assertEquals("Late frames while moving: not measured (remote desktop)", remote[1])
    }
}
