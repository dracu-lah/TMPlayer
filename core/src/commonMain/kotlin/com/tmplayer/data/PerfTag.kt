package com.tmplayer.data

/**
 * The name of the screen on show, for the debug frame profiler. Release builds never set [sink], so
 * [screen] is one null check. The debug build's profiler (src/dev, `ScreenProfiler`) installs the sink
 * and files every frame under the last name given here.
 */
object PerfTag {
    @Volatile
    var sink: ((String) -> Unit)? = null

    /** [name] is on show now: `home`, `browse.Chats`, `media`, `player`. */
    fun screen(name: String) {
        sink?.invoke(name)
    }
}
