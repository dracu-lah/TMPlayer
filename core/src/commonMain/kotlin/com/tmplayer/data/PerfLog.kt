package com.tmplayer.data

/**
 * Timings for the moments that make the app feel fast or slow: Home's first rows after a cold
 * start, a poster's small copy and its sharp one. One line each, tagged `tm-perf`, through
 * [com.tmplayer.platform.Logger] (logcat on Android, standard error on the desktop), so a device
 * pass can read them with `adb logcat -s tm-perf`. Nothing is sent anywhere.
 */
object PerfLog {

    /** When the process started, as near as this object can tell: the first touch of it. */
    @Volatile
    var processStart: Long = System.nanoTime()
        private set

    /**
     * Where the clock starts, given the process's real start. [startElapsedMs] and [nowElapsedMs]
     * are on the same millisecond clock (SystemClock.elapsedRealtime); [nowNanos] is a
     * [System.nanoTime] reading taken with [nowElapsedMs]. A start in the future or missing
     * (not above 0) keeps [nowNanos].
     */
    fun originFor(nowNanos: Long, nowElapsedMs: Long, startElapsedMs: Long): Long {
        if (startElapsedMs <= 0L || startElapsedMs > nowElapsedMs) return nowNanos
        return nowNanos - (nowElapsedMs - startElapsedMs) * 1_000_000L
    }

    /** Moves the clock back to the process's real start, so the time before the app's own code counts. */
    fun startedAt(startElapsedMs: Long, nowElapsedMs: Long) {
        processStart = originFor(System.nanoTime(), nowElapsedMs, startElapsedMs)
    }

    /** A few lines an app start; on by default, as the app's other log lines are. */
    @Volatile
    var enabled: Boolean = true

    /** "[what] in N ms" since [since], a [System.nanoTime] reading. */
    fun mark(what: String, since: Long) {
        if (!enabled) return
        com.tmplayer.platform.Logger.i("tm-perf", "$what in ${(System.nanoTime() - since) / 1_000_000} ms")
    }

    /** "[what] at N ms" after the process started. */
    fun sinceStart(what: String) = mark("$what (since start)", processStart)

    /** "[what] at N ms" after the process started, for a fact about the start rather than a timing (what Home's snapshot held). */
    fun note(what: String) {
        if (!enabled) return
        com.tmplayer.platform.Logger.i("tm-perf", "$what at ${(System.nanoTime() - processStart) / 1_000_000} ms")
    }
}
