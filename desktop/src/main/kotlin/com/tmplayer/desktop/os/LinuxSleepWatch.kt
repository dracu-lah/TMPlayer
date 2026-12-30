package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32

@Suppress("FunctionName")
@DBusInterfaceName("org.freedesktop.login1.Manager")
internal interface Login1Manager : DBusInterface {
    fun GetSession(id: String): DBusPath
    fun GetSessionByPID(pid: UInt32): DBusPath

    /** True just before the computer sleeps, false once it is awake. */
    class PrepareForSleep(path: String, val start: Boolean) : DBusSignal(path, start)
}

@DBusInterfaceName("org.freedesktop.login1.Session")
internal interface Login1Session : DBusInterface {
    class Lock(path: String) : DBusSignal(path)
    class Unlock(path: String) : DBusSignal(path)
}

/** KDE's and most others' say that the screen is locked, on the session bus. */
@DBusInterfaceName("org.freedesktop.ScreenSaver")
internal interface FdoScreenSaverSignals : DBusInterface {
    class ActiveChanged(path: String, val active: Boolean) : DBusSignal(path, active)
}

@DBusInterfaceName("org.gnome.ScreenSaver")
internal interface GnomeScreenSaverSignals : DBusInterface {
    class ActiveChanged(path: String, val active: Boolean) : DBusSignal(path, active)
}

/**
 * Sleep from logind, lock from logind's session and from the desktop's screen saver. While it
 * listens it holds a logind delay lock, so the pause and the save are done before the computer
 * sleeps; `systemd-inhibit` holds it, as the lock is a file descriptor this D-Bus transport cannot
 * be handed.
 */
internal class LinuxSleepWatch(
    private val onEvent: (PowerEvent) -> Unit,
    private val system: () -> DBusConnection = { DBusConnectionBuilder.forSystemBus().withShared(false).build() },
    private val session: () -> DBusConnection = { DBusConnectionBuilder.forSessionBus().withShared(false).build() },
    private val delayLock: () -> AutoCloseable? = ::inhibitSleep,
    private val saveMs: Long = SAVE_MS,
) : AutoCloseable {

    private val connections = mutableListOf<DBusConnection>()
    private var held: AutoCloseable? = null
    private var closed = false

    /** Set once everything that can be listened to is; for the test. */
    @Volatile
    var ready = false
        private set

    // Connecting takes a round trip or two: off the thread that opens the player.
    init {
        Thread(::listen, "tmplayer-sleep-watch").apply { isDaemon = true }.start()
    }

    private fun listen() {
        attempt("logind") {
            val bus = keep(system())
            bus.addSigHandler(Login1Manager.PrepareForSleep::class.java) { asleep(it.start) }
            attempt("the session's lock") {
                val own = ownSession(bus)
                bus.addSigHandler(Login1Session.Lock::class.java) { if (it.path == own) onEvent(PowerEvent.Lock) }
                bus.addSigHandler(Login1Session.Unlock::class.java) { if (it.path == own) onEvent(PowerEvent.Unlock) }
                bus.addSigHandler(Properties.PropertiesChanged::class.java) { signal ->
                    val hint = signal.propertiesChanged["LockedHint"]?.value as? Boolean ?: return@addSigHandler
                    if (signal.path == own) locked(hint)
                }
            }
            take()
        }
        attempt("the screen saver") {
            val bus = keep(session())
            bus.addSigHandler(FdoScreenSaverSignals.ActiveChanged::class.java) { locked(it.active) }
            bus.addSigHandler(GnomeScreenSaverSignals.ActiveChanged::class.java) { locked(it.active) }
        }
        ready = true
    }

    private fun attempt(what: String, block: () -> Unit) {
        runCatching(block).onFailure { Logger.w(TAG, "$what cannot be heard: ${it.message}") }
    }

    @Synchronized
    private fun keep(bus: DBusConnection): DBusConnection {
        if (closed) {
            bus.close()
            error("closed")
        }
        connections += bus
        return bus
    }

    private fun ownSession(bus: DBusConnection): String {
        val manager = bus.getRemoteObject(LOGIND, "/org/freedesktop/login1", Login1Manager::class.java)
        // "auto" is the caller's session, or the user's display session for an app started outside one.
        return runCatching { manager.GetSession("auto").path }
            .getOrElse { manager.GetSessionByPID(UInt32(OsInfo.pid)).path }
    }

    private fun locked(now: Boolean) = onEvent(if (now) PowerEvent.Lock else PowerEvent.Unlock)

    private fun asleep(start: Boolean) {
        if (!start) {
            take()
            onEvent(PowerEvent.Wake)
            return
        }
        onEvent(PowerEvent.Sleep)
        val _ = runCatching { Thread.sleep(saveMs) }
        letGo()
    }

    @Synchronized
    private fun take() {
        if (closed || held != null) return
        held = runCatching { delayLock() }.getOrNull()
    }

    @Synchronized
    private fun letGo() {
        val _ = runCatching { held?.close() }
        held = null
    }

    @Synchronized
    override fun close() {
        closed = true
        letGo()
        connections.forEach { val _ = runCatching { it.close() } }
        connections.clear()
    }

    private companion object {
        const val TAG = "SleepWatch"
        const val LOGIND = "org.freedesktop.login1"

        /** For the place to reach the disk; logind waits five seconds by default. */
        const val SAVE_MS = 1_000L

        /** `cat` ends, and the lock with it, when its input closes: on [AutoCloseable.close] or the app's end. */
        fun inhibitSleep(): AutoCloseable? {
            if (!OsInfo.onPath("systemd-inhibit")) return null
            val process = ProcessBuilder(
                "systemd-inhibit", "--what=sleep", "--mode=delay", "--who=TMPlayer", "--why=Pausing the video", "cat",
            ).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            return AutoCloseable { process.outputStream.close() }
        }
    }
}
