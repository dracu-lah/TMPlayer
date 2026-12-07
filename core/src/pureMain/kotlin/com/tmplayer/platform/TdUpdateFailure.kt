package com.tmplayer.platform

import kotlin.concurrent.Volatile

/**
 * The one failure of TDLib's Kotlin wrapper the app lives through (issue 29, HX34).
 *
 * tdl-coroutines decodes each update on its own receive loop (`TdlEngine`, a scope with a plain
 * `Job` and no handler), and a field it requires but TDLib left out (a gift with no background, a
 * message with no photo) throws `NoSuchElementException: Key background is missing in the map`
 * there, on a worker thread, where no code of ours can catch it. Left to the thread's uncaught
 * handler that ended the process on every start, safe mode included, because TDLib starts in safe
 * mode too. 17.0.0 makes the gift's background nullable (its #162), which was the reported case,
 * but the loop still has no handler, so any other field TDLib leaves out would end it the same way.
 * The handler asks [contain] first: this one error, off the main thread, a few times a run, is
 * logged and dropped and the app stays open, so the user can still reach Settings and Send logs.
 * TDLib then stays silent until the process ends (the wrapper's loop and scope are gone, and its
 * update flows never end, so nothing restarts the client). Anything else, or the same error again
 * and again, is a crash as before.
 */
object TdUpdateFailure {

    /** How many of these one run lives through before the next one is allowed to crash it. */
    const val LIMIT = 5

    @Volatile
    private var seen = 0

    /** Whether [error] has the shape of the wrapper's missing-field failure. Pure. */
    fun matches(error: Throwable?): Boolean {
        var e = error
        var depth = 0
        while (e != null && depth < 6) {
            if (e is NoSuchElementException && isMissingKey(e.message)) return true
            e = e.cause
            depth++
        }
        return false
    }

    /**
     * True when the uncaught [error] should be dropped: it [matches], it is not on the [onMainThread]
     * (a throw there is ours and a real crash), and fewer than [LIMIT] came before it this run.
     * Counts the ones it contains.
     */
    fun contain(error: Throwable?, onMainThread: Boolean): Boolean {
        if (onMainThread || !matches(error)) return false
        // A race can let one more through, which only means one more contained error: no lock in shared code.
        val n = seen + 1
        seen = n
        return n <= LIMIT
    }

    /** Forgets the count; for the tests. */
    internal fun reset() {
        seen = 0
    }

    private fun isMissingKey(message: String?): Boolean {
        if (message == null) return false
        val m = message.trim()
        if (!m.startsWith("Key ") || !m.endsWith(" is missing in the map.")) return false
        return m.length > "Key  is missing in the map.".length
    }
}
