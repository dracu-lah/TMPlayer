package com.tmplayer.cast

import android.content.Context
import android.util.Log
import com.tmplayer.data.startForegroundServiceCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What keeps the phone serving a cast with the screen off ([CastKeepAliveService]). */
interface KeepAlive {
    fun hold(title: String, device: String)
    fun release()
}

/**
 * The one [CastKeepAliveService] both kinds of cast share. Each kind holds and lets go on its own,
 * and the service stops only once neither holds it: Google Cast's side ending a stale session must
 * not stop the service a DLNA cast is running on, and the reverse.
 */
class KeepAliveHolders(
    private val start: (kind: CastKind, title: String, device: String) -> Unit,
    private val stop: () -> Unit,
) {
    private val holding = HashSet<CastKind>()

    @Synchronized
    fun hold(kind: CastKind, title: String, device: String) {
        holding += kind
        start(kind, title, device)
    }

    @Synchronized
    fun release(kind: CastKind) {
        if (holding.remove(kind) && holding.isEmpty()) stop()
    }
}

/** [KeepAlive] for one kind of cast on Android, through the shared [KeepAliveHolders]. */
class AndroidKeepAlive(context: Context, private val kind: CastKind) : KeepAlive {
    private val app = context.applicationContext

    override fun hold(title: String, device: String) = holders(app).hold(kind, title, device)

    override fun release() = holders(app).release(kind)

    companion object {
        private const val TAG = "TMPlayerCast"

        @Volatile
        private var shared: KeepAliveHolders? = null

        private fun holders(app: Context): KeepAliveHolders = shared ?: synchronized(this) {
            shared ?: KeepAliveHolders(
                start = { kind, title, device ->
                    val intent = CastKeepAliveService.intent(app, title, device, ownSession = kind == CastKind.Dlna)
                    runCatching { app.startForegroundServiceCompat(intent) }
                        .onFailure { Log.w(TAG, "The cast service could not start; the cast lives while the screen is on", it) }
                },
                stop = { val _ = runCatching { app.stopService(CastKeepAliveService.intent(app, "", "", ownSession = false)) } },
            ).also { shared = it }
        }
    }
}

/**
 * Google Cast's side with the phone kept awake while a video it serves is on the TV (Q4,
 * 2026-12-11). The Cast framework (22.x) runs no foreground service of its own, so with the screen
 * off or the app in the background nothing held the CPU, the Wi-Fi or the process: the cast server
 * and TDLib's download slept, the TV played what it had buffered and then stopped, and the
 * framework's heartbeat timed out.
 *
 * Held from a load the receiver took until the video is stopped, the session ends, is lost or
 * fails. A suspended session keeps it: the framework is reconnecting, and the reconnection needs
 * the Wi-Fi awake.
 */
class KeepAliveCastSupport(
    private val inner: CastSupport,
    private val keepAlive: KeepAlive,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : CastSupport by inner {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    @Volatile
    private var held = false

    init {
        scope.launch {
            inner.session.collect { state ->
                when (state) {
                    CastSessionState.Idle, is CastSessionState.Lost, is CastSessionState.Failed -> letGo()
                    is CastSessionState.Connected, is CastSessionState.Connecting, is CastSessionState.Suspended -> Unit
                }
            }
        }
    }

    override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) = inner.load(request) { ok ->
        if (ok) {
            held = true
            keepAlive.hold(request.title, (inner.session.value as? CastSessionState.Connected)?.name.orEmpty())
        }
        onResult(ok)
    }

    override fun stopMedia() {
        letGo()
        inner.stopMedia()
    }

    override fun endSession() {
        letGo()
        inner.endSession()
    }

    private fun letGo() {
        if (!held) return
        held = false
        keepAlive.release()
    }
}
