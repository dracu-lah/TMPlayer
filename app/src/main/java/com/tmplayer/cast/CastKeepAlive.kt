package com.tmplayer.cast

import android.content.Context
import android.util.Log
import com.tmplayer.data.startForegroundServiceCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What keeps the phone serving a cast with the screen off ([CastKeepAliveService]). */
interface KeepAlive {
    fun hold(title: String, device: String)
    fun release()
}

/** One kind of cast's hold: what its notification names. */
data class KeepAliveHold(val title: String, val device: String)

/**
 * The holds on the one [CastKeepAliveService] both kinds of cast share. Each kind holds and lets
 * go on its own; the service shows what the holds say ([shown]) and stops itself once none is
 * left, so Google Cast letting go never takes down a DLNA cast's media session, and the reverse.
 *
 * [start] asks Android for the service and says whether it agreed. Android 12 and later refuse a
 * foreground start from the background (a load answered after the viewer left), so a refused start
 * is tried again when the app is next in view ([onForeground]).
 */
class KeepAliveHolders(private val start: () -> Boolean) {
    private val _holds = MutableStateFlow<Map<CastKind, KeepAliveHold>>(emptyMap())
    val holds: StateFlow<Map<CastKind, KeepAliveHold>> = _holds.asStateFlow()

    /** The service was started and has not ended since. */
    private var running = false

    @Synchronized
    fun hold(kind: CastKind, title: String, device: String) {
        _holds.value = _holds.value + (kind to KeepAliveHold(title, device))
        // Started again even while running: each start brings its foreground notification up to date.
        if (start()) running = true
    }

    @Synchronized
    fun release(kind: CastKind) {
        _holds.value = _holds.value - kind
    }

    /** Stop casting from the notification, or a profile switch: nothing is held any more. */
    @Synchronized
    fun releaseAll() {
        _holds.value = emptyMap()
    }

    @Synchronized
    fun onForeground() {
        if (!running && _holds.value.isNotEmpty() && start()) running = true
    }

    /** The service ended; a hold that came in as it was stopping starts it again. */
    @Synchronized
    fun serviceStopped() {
        running = false
        if (_holds.value.isNotEmpty() && start()) running = true
    }

    companion object {
        /** What the service shows: a DLNA cast first, as only it has the service's own controls and session. */
        fun shown(holds: Map<CastKind, KeepAliveHold>): Pair<CastKind, KeepAliveHold>? =
            (holds[CastKind.Dlna]?.let { CastKind.Dlna to it }) ?: holds[CastKind.GoogleCast]?.let { CastKind.GoogleCast to it }
    }
}

/** [KeepAlive] for one kind of cast on Android, through the shared [holders]. */
class AndroidKeepAlive(context: Context, private val kind: CastKind) : KeepAlive {

    init {
        if (app == null) app = context.applicationContext
    }

    override fun hold(title: String, device: String) = holders.hold(kind, title, device)

    override fun release() = holders.release(kind)

    companion object {
        private const val TAG = "TMPlayerCast"

        @Volatile
        private var app: Context? = null

        val holders = KeepAliveHolders(start = {
            val context = app
            context != null && runCatching { context.startForegroundServiceCompat(CastKeepAliveService.intent(context)) }
                .onFailure { Log.w(TAG, "The cast service could not start now; tried again when the app is in view", it) }
                .isSuccess
        })
    }
}

/**
 * Google Cast's side with the phone kept awake while a video it serves is on the TV (Q4,
 * 2026-12-11). The Cast framework (22.x) runs no foreground service of its own, so with the screen
 * off or the app in the background nothing held the CPU, the Wi-Fi or the process: the cast server
 * and TDLib's download slept, the TV played what it had buffered and then stopped, and the
 * framework's heartbeat timed out.
 *
 * Held as a load is sent (the player is in view then, so Android allows the start) and kept while
 * the TV has it, until the video is stopped, the session ends, is lost or fails. A refused load
 * lets go of a hold it made. A suspended session keeps it: the framework is reconnecting, and the
 * reconnection needs the Wi-Fi awake.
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

    override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) {
        val wasHeld = held
        held = true
        keepAlive.hold(request.title, (inner.session.value as? CastSessionState.Connected)?.name.orEmpty())
        inner.load(request) { ok ->
            if (!ok && !wasHeld) letGo()
            onResult(ok)
        }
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
