package com.tmplayer.desktop.os

import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Function
import com.tmplayer.data.DeviceMemory
import com.tmplayer.data.FastChoice
import com.tmplayer.data.FastFacts
import com.tmplayer.data.FastModeLines
import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameVerdict
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Thumbnails
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.theme.FastNotice
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent

/**
 * What Fast mode knows of this computer. [software] is null until the window has said what draws it.
 */
internal data class DesktopMachine(
    val memoryMb: Long? = null,
    val software: Boolean? = null,
    val remote: Boolean = false,
    /** The memory was asked for, whether or not the system told. */
    val memoryRead: Boolean = memoryMb != null,
) {
    val known: Boolean get() = software != null && memoryRead

    /**
     * A remote session's window may be drawn by the processor on any computer, however fast, so it
     * is no fact there.
     */
    val facts: FastFacts
        get() = FastFacts(totalMemoryBytes = memoryMb?.takeIf { it > 0 }?.times(MB), softwareRenderer = software == true && !remote)

    private companion object {
        const val MB = 1024L * 1024
    }
}

/** Whether the screen is someone else's: Windows says so itself, Linux by what xrdp and VNC set. */
internal fun remoteSession(env: (String) -> String?, remoteMetric: Boolean?): Boolean =
    remoteMetric == true ||
        env("SESSIONNAME").orEmpty().startsWith("RDP-", ignoreCase = true) ||
        !env("XRDP_SESSION").isNullOrEmpty() ||
        !env("VNCDESKTOP").isNullOrEmpty()

private fun remoteNow(): Boolean = runCatching {
    val metric = if (OsInfo.osTag == "windows") {
        // SM_REMOTESESSION.
        Function.getFunction("user32", "GetSystemMetrics").invokeInt(arrayOf<Any>(0x1000)) != 0
    } else {
        null
    }
    remoteSession(System::getenv, metric)
}.getOrDefault(false)

/** Fast mode on a computer: the facts, and the mode in force written where the screens read it. */
internal class DesktopFastMode(
    private val memoryMb: () -> Long? = MachineFacts::totalMemoryMb,
    private val remote: () -> Boolean = ::remoteNow,
) {
    val machine = MutableStateFlow(DesktopMachine())

    /** What draws the window, after its first frames and after every change. */
    fun renderer(software: Boolean) {
        val away = runCatching(remote).getOrDefault(false)
        machine.update { it.copy(software = software, remote = away) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun follow(scope: CoroutineScope, settings: SettingsStore) {
        // Off the caller's thread: a Mac asks another program for its memory.
        scope.launch(Dispatchers.IO) {
            val memory = runCatching(memoryMb).getOrNull()
            machine.update { it.copy(memoryMb = memory, memoryRead = true) }
        }
        // Last run's measured verdict, before the mode is read: never under the viewer.
        val measured = scope.launch { val _ = runCatchingCancellable { settings.applyFrameVerdict() } }
        scope.launch {
            measured.join()
            val verdicts = machine.map { it.facts }.distinctUntilChanged().flatMapLatest { settings.fastMode(it) }
            combine(verdicts, settings.storedShortOfMemory) { verdict, short -> verdict to short }
                .distinctUntilChanged()
                .collect { (verdict, short) ->
                    // Short first, so the cache made for the new size takes it.
                    DeviceMemory.short = short
                    Thumbnails.light = verdict.on || short
                    Motion.lowEnd = verdict.on
                    com.tmplayer.platform.Logger.i(
                        "Window",
                        "Fast mode: ${if (verdict.on) "on" else "off"}, reason=${verdict.reason.logged}",
                    )
                }
        }
        scope.launch {
            measured.join()
            // The card is decided once, so not before the renderer and the memory are known.
            val known = machine.first { it.known }
            com.tmplayer.ui.theme.followFastNotice(settings, known.facts)
        }
    }

    companion object {
        val shared = DesktopFastMode()
    }
}

/** The two lines of a report, the same words as a phone's ([FastModeLines]). */
internal suspend fun fastModeLogLines(settings: SettingsStore, machine: DesktopMachine): List<String> = runCatchingCancellable {
    val verdict = settings.fastMode(machine.facts).first()
    val facts = listOf(
        machine.memoryMb?.let { "${it}MB" }.orEmpty(),
        "64bit",
        machine.software?.let { if (it) "processor" else "graphics" }.orEmpty(),
        if (machine.remote) "remote" else "",
    )
    val figures = FrameVerdict.decode(settings.frameFigures.first())
    listOf(
        FastModeLines.mode(verdict.on, settings.fastChoice.first().stored, verdict.reason.logged, facts, settings.effects.first().stored),
        FastModeLines.frames(figures, if (machine.remote) "remote desktop" else "not enough counted frames"),
    )
}.getOrDefault(emptyList())

/** The choice and whether Fast mode is in force, again whenever either or the computer's facts change. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun fastInForce(settings: SettingsStore, machine: Flow<DesktopMachine>): Flow<Pair<FastChoice, Boolean>> = combine(
    settings.fastChoice,
    machine.map { it.facts }.distinctUntilChanged().flatMapLatest { settings.fastMode(it) },
) { choice, verdict -> choice to verdict.on }.distinctUntilChanged()

/**
 * Whether drawing is timed only up to the end of our own part of it. Skiko 0.150.2 swaps with vsync
 * on the event thread for OpenGL on Linux (LinuxOpenGLRedrawer), so waiting for that thread would
 * count the wait for the screen. Direct3D and Metal wait on another thread, and OpenGL on Windows
 * swaps without vsync and waits for it (dwmFlush) on another thread too.
 */
internal fun ownDrawingOnly(api: String?, linux: Boolean): Boolean = linux && (api == null || api == "OPENGL")

/** [read] every [everyMs] while switched on, the first time at once. */
internal class Poll(private val scope: CoroutineScope, private val everyMs: Long, private val read: () -> Unit) {
    private var job: Job? = null

    fun set(on: Boolean) {
        if (on == (job != null)) return
        job?.cancel()
        job = if (!on) {
            null
        } else {
            scope.launch(Dispatchers.IO) {
                while (true) {
                    val _ = runCatching(read)
                    delay(everyMs)
                }
            }
        }
    }
}

/** How things stand while a frame is drawn. */
internal data class Conditions(
    val shown: Boolean,
    /** The display's rate, or null when the system does not say. */
    val hz: Double?,
    val remote: Boolean,
    val saving: Boolean,
)

/**
 * Which of the window's frames Fast mode may judge, and which of those were late. Pure: times are
 * passed in, in milliseconds, and it is used from one thread.
 *
 * A computer draws only when something changes, so the gap between two frames says little by
 * itself: a slowly filling dot or a picture arriving leaves long gaps on the fastest machine. A
 * frame is late when drawing it took over two sixtieths of a second, or when it came that long
 * after the one before and took over one and a quarter.
 */
internal class DesktopFrames(private val startedAt: Long) {
    var meter: FrameVerdict.Meter? = null

    private var lastInput: Long? = null
    private var lastFrame: Long? = null
    private var page = ""
    private var settleUntil = startedAt + START_MS
    private val seen = HashMap<String, Long>()

    fun input(at: Long) {
        lastInput = at
    }

    /** The window is minimised, hidden or behind another: the next seconds after it say nothing. */
    fun away(at: Long) {
        settleUntil = maxOf(settleUntil, at + BACK_MS)
        lastFrame = null
    }

    /**
     * A frame on page [name] whose drawing began at [at] and took [cost] ms. True when it closed a
     * window: time to store the figures.
     */
    fun frame(name: String, at: Long, cost: Long, how: Conditions): Boolean {
        val meter = meter ?: return false
        if (name != page) {
            page = name
            lastFrame = null
        }
        val visited = seen.getOrPut(name) { at }
        val gap = lastFrame?.let { at - it }
        lastFrame = at
        if (!how.shown) {
            away(at)
            return false
        }
        if (cost < 0 || cost > LONGEST_BELIEVED) return false
        val hz = how.hz?.takeIf { it.isFinite() && it in 1.0..1000.0 }
        // Never more than sixty a second asked of a computer, whatever its screen can do.
        val budget = 1000.0 / minOf(hz ?: 60.0, 60.0)
        val allowed = FrameStats.allowedMs(0.0, budget)
        val late = cost > allowed || (gap != null && gap > allowed && gap < IDLE_GAP && cost > budget * BUSY)
        val phase = when {
            name == WindowMeter.PLAYER -> FrameVerdict.Phase.Video
            at < settleUntil -> FrameVerdict.Phase.Start
            at - visited < FIRST_VISIT_MS -> FrameVerdict.Phase.FirstVisit
            // A 24 to 30 Hz screen, or one that does not say its rate.
            how.saving || hz == null || hz < MIN_HZ -> FrameVerdict.Phase.PowerSaver
            how.remote -> FrameVerdict.Phase.Remote
            else -> FrameVerdict.Phase.Counting
        }
        val since = lastInput?.let { at - it } ?: Long.MAX_VALUE
        // The time the meter keeps is the longer of the two that made the frame late.
        val took = if (late) maxOf(cost, gap?.takeIf { it < IDLE_GAP } ?: 0L) else cost
        return meter.frame(name, took.toDouble(), late, since.coerceAtLeast(0), phase)
    }

    private companion object {
        /** Longer than a phone's: a computer compiles the app's code again at every start. */
        const val START_MS = 30_000L
        const val BACK_MS = 5_000L
        const val FIRST_VISIT_MS = 10_000L
        const val MIN_HZ = 49.0
        const val IDLE_GAP = 250L
        const val BUSY = 1.25
        const val LONGEST_BELIEVED = 10_000L
    }
}

/**
 * [DesktopFrames] on [window]: told of each frame by the window meter and of keys, buttons and the
 * wheel by AWT. A frame's cost runs from the start of its drawing until the event thread is free
 * again, which is where OpenGL on Windows does its work ([ownDrawingOnly] elsewhere). It lets go
 * once there is a verdict.
 */
internal class DesktopFrameWatch(
    private val window: ComposeWindow,
    private val settings: SettingsStore,
    private val version: String,
) : AutoCloseable {
    private val frames = DesktopFrames(now())

    @Volatile
    var page = "unknown"

    @Volatile
    private var how = Conditions(shown = false, hz = null, remote = false, saving = false)

    @Volatile
    private var listening = false

    private var drawing = 0L
    private var pending = false

    private val input = AWTEventListener { event ->
        val used = when (event.id) {
            KeyEvent.KEY_PRESSED, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
            MouseEvent.MOUSE_WHEEL, MouseEvent.MOUSE_DRAGGED,
            -> true
            else -> false
        }
        if (used) {
            val age = (event as? InputEvent)?.let { System.currentTimeMillis() - it.`when` }?.takeIf { it in 0..5_000 } ?: 0
            frames.input(now() - age)
        }
    }

    /** Runs after the frame's painting has left the event thread. */
    private val painted = Runnable {
        pending = false
        val _ = runCatching {
            if (frames.frame(page, drawing, now() - drawing, how)) store()
        }
    }

    private var scope: CoroutineScope? = null
    private var poll: Poll? = null

    private var renderer = RendererChanges.count

    fun drawn(startedMs: Long) {
        // The frames around a change of renderer say nothing of how this computer draws.
        if (renderer != RendererChanges.count) {
            renderer = RendererChanges.count
            frames.away(now())
        }
        if (!listening || pending) return
        pending = true
        drawing = startedMs
        if (ownDrawingOnly(RenderCheck.api, OsInfo.isLinux)) painted.run() else javax.swing.SwingUtilities.invokeLater(painted)
    }

    fun start(scope: CoroutineScope) {
        this.scope = scope
        poll = Poll(scope, 1_000) {
            val shown = window.isShowing && window.isActive && window.extendedState and java.awt.Frame.ICONIFIED == 0
            how = Conditions(shown, RenderCheck.displayHz(), remoteNow(), MachineFacts.saving())
            if (!shown) javax.swing.SwingUtilities.invokeLater { frames.away(now()) }
        }
        // A choice or a Fast mode that changed: an empty sheet, unless it was found slow.
        scope.launch {
            val machine = DesktopFastMode.shared.machine
            machine.first { it.known }
            fastInForce(settings, machine)
                .collect { (_, fast) ->
                    val figures = FrameVerdict.decode(settings.frameFigures.first()).measuring(version, fast)
                    frames.meter = FrameVerdict.Meter(false, System.currentTimeMillis(), figures)
                    listen(!figures.done)
                }
        }
    }

    private fun store() {
        val figures = frames.meter?.figures ?: return
        scope?.launch { val _ = runCatchingCancellable { settings.setFrameFigures(FrameVerdict.encode(figures)) } }
        if (figures.done) listen(false)
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        poll?.set(on)
        val _ = runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            if (on) {
                toolkit.addAWTEventListener(input, AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK)
            } else {
                toolkit.removeAWTEventListener(input)
            }
        }
    }

    override fun close() = listen(false)

    private fun now(): Long = System.nanoTime() / 1_000_000
}
