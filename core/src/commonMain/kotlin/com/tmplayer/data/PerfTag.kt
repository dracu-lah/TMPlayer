package com.tmplayer.data

/**
 * The name of the screen on show, for the debug frame profiler. Release builds never set [sink], so
 * [screen] and [push] are one null check. The debug and preview builds' profiler (src/dev,
 * `ScreenProfiler`) installs the sink and files every frame under the last name given here.
 *
 * A screen names itself with [screen]; a page open over it (a video's page, a search, a settings
 * page) takes a name with [push] and gives it back with [pop], so closing it restores the name
 * underneath. Main thread only.
 */
object PerfTag {
    @Volatile
    var sink: ((String) -> Unit)? = null

    /**
     * Set with [sink]: handed a page's view, so a page in a window of its own (a dialog) has its
     * frames counted too. Returns what undoes that.
     */
    var window: ((Any) -> () -> Unit)? = null

    /** Set with [sink]; see [ready] and [count]. */
    var readySink: ((String) -> Unit)? = null
    var countSink: ((String, Long) -> Unit)? = null

    private var base = "launch"
    private val pages = ArrayList<Pair<Int, String>>()
    private var tokens = 0

    /** [name] is on show now: `home`, `browse.Chats`, `media`. */
    fun screen(name: String) {
        val to = sink ?: return
        base = name
        to(pages.lastOrNull()?.second ?: base)
    }

    /** The screen or page [name] has its content up: how long opening it took. */
    fun ready(name: String) {
        readySink?.invoke(name)
    }

    /**
     * Something the profiler counts in the player: `dropped` video frames, `buffering` starting (1) and
     * ending (0), a `seek`, or a new `item` opening.
     */
    fun count(key: String, value: Long) {
        countSink?.invoke(key, value)
    }

    /** [name] is open over the screen; returns what [pop] takes, 0 when nothing is profiling. */
    fun push(name: String): Int {
        val to = sink ?: return 0
        pages.add(++tokens to name)
        to(name)
        return tokens
    }

    /** The page [push] named has closed; pages may close in any order. */
    fun pop(token: Int) {
        val to = sink ?: return
        pages.removeAll { it.first == token }
        to(pages.lastOrNull()?.second ?: base)
    }
}
