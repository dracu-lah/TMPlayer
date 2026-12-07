package com.tmplayer.data

/**
 * Home before Telegram is ready (UX2, 2026-12-06): on a start where the last run's rows are on the
 * disk ([HomeCache]), the shell draws them as soon as the window is up, instead of a spinner until
 * TDLib has opened its database (3.4 s on the Mi TV stick, with Home's first frame costing about
 * 2.5 s more after it). Nothing is asked of Telegram meanwhile (Home's fetches wait for sign in),
 * a press on a card waits for the real thing ([PendingPress]), and a quiet line says Home is being
 * brought up to date.
 */
object EarlyHome {

    /**
     * Whether the shell draws Home from the disk now. All of these must hold:
     * - [auth] is Connecting: TDLib has not answered yet. Anything else is either the real Home
     *   (Ready) or a sign in step, where the last rows are not the viewer's to see.
     * - [haveRows]: the open profile has a cache with something in it (so it was signed in here).
     * - not [safeMode]: after two crashes at start the run is the plain one (SafeMode).
     * - [rulesRead]: the kids lock, the added chats and Home's layout are read, so a locked
     *   profile never sees a locked chat's row for the first frames.
     * - not [appLocked]: the app lock's pad (ask on open) is drawn instead of the app.
     * - [firstFrameDrawn]: the first, light frame (the loader's ground) has been drawn, so the
     *   system splash leaves on it, and the heavy first frame of Home comes after it.
     */
    fun draws(
        auth: AuthState,
        haveRows: Boolean,
        safeMode: Boolean,
        rulesRead: Boolean,
        appLocked: Boolean,
        firstFrameDrawn: Boolean,
    ): Boolean = auth is AuthState.Connecting && haveRows && !safeMode && rulesRead && !appLocked && firstFrameDrawn

    /** Whether Telegram has accepted the session: what Home's fetches, and a press, wait for. */
    fun signedIn(auth: AuthState): Boolean = auth is AuthState.Ready
}

/**
 * One press on a card made before Telegram was ready, kept to run once it is: only the last press
 * counts (a second one replaces the first, so pressing twice never opens two), and one older than
 * [ttlMs] is dropped rather than opening something the viewer has long since forgotten.
 */
class PendingPress<T : Any>(private val ttlMs: Long = TTL_MS) {
    private var held: T? = null
    private var heldAt = 0L

    /** Whether a press is waiting. */
    val waiting: Boolean get() = held != null

    fun hold(press: T, nowMs: Long) {
        held = press
        heldAt = nowMs
    }

    /** The waiting press once [ready], or null (not ready yet, nothing waiting, or too old). Taking it empties the slot. */
    fun take(ready: Boolean, nowMs: Long): T? {
        if (!ready) return null
        val press = held ?: return null
        held = null
        // A clock set back counts as old: the press is dropped.
        return press.takeIf { nowMs - heldAt in 0..ttlMs }
    }

    /** Drops the waiting press if it is older than the limit, so the "Starting" pill never outlives it; true when it did. */
    fun expire(nowMs: Long): Boolean {
        if (held == null || nowMs - heldAt in 0..ttlMs) return false
        held = null
        return true
    }

    /** The viewer moved on (Back, another tab): the press is forgotten. */
    fun cancel() {
        held = null
    }

    companion object {
        /** Longer than a slow cold start's wait for Telegram, shorter than a viewer's patience. */
        const val TTL_MS = 20_000L
    }
}
