package com.tmplayer.desktop.os

import com.tmplayer.desktop.cast.SwitchingEngine
import com.tmplayer.desktop.player.PlaybackEngine
import com.tmplayer.platform.Logger

/** What the system says about the computer going out of the viewer's hands, and coming back. */
enum class PowerEvent { Sleep, Wake, Lock, Unlock }

/** Told of sleep and screen lock while it is open; [close] stops listening. */
object SleepWatch {
    private val hub = SleepHub(::open)

    /** [onEvent] is called on the system's own thread. Never fatal: a system that cannot be asked says nothing. */
    fun start(onEvent: (PowerEvent) -> Unit): AutoCloseable = hub.listen(onEvent)

    private fun open(onEvent: (PowerEvent) -> Unit): AutoCloseable = runCatching {
        when {
            OsInfo.isLinux -> LinuxSleepWatch(onEvent)
            OsInfo.isWindows -> WindowsSleepWatch(onEvent)
            OsInfo.isMac -> MacSleepWatch(onEvent)
            else -> AutoCloseable { }
        }
    }.onFailure { Logger.w("SleepWatch", "not watching for sleep: ${it.message}") }.getOrDefault(AutoCloseable { })
}

/** One system watcher for all who listen: opened for the first, closed with the last. */
internal class SleepHub(private val open: ((PowerEvent) -> Unit) -> AutoCloseable) {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(PowerEvent) -> Unit>()
    private var system: AutoCloseable? = null

    @Synchronized
    fun listen(onEvent: (PowerEvent) -> Unit): AutoCloseable {
        listeners += onEvent
        if (system == null) system = open { event -> listeners.forEach { val _ = runCatching { it(event) } } }
        return AutoCloseable { drop(onEvent) }
    }

    @Synchronized
    private fun drop(onEvent: (PowerEvent) -> Unit) {
        listeners -= onEvent
        if (listeners.isNotEmpty()) return
        val _ = runCatching { system?.close() }
        system = null
    }
}

/** Asleep or locked is the app out of the viewer's hands: what a PIN opened locks again. */
internal fun lockWhenAway(event: PowerEvent) {
    if (event == PowerEvent.Sleep || event == PowerEvent.Lock) com.tmplayer.data.SettingsUnlock.appLeft()
}

/**
 * Pauses [engine] when the computer sleeps or its screen locks. A cast plays on the television and
 * is left alone, a paused video stays as it is, and nothing is ever started again on the way back.
 * The player saves the place as it sees the pause.
 */
internal fun pauseWhenAway(event: PowerEvent, engine: PlaybackEngine) {
    if (event != PowerEvent.Sleep && event != PowerEvent.Lock) return
    if (engine is SwitchingEngine) {
        if (engine.cast != null) return
        engine.heardAway()
    }
    if (engine.state.value.playing) { val _ = runCatching { engine.pause() } }
}
