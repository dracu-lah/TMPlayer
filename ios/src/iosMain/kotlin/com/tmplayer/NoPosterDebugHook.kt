package com.tmplayer

/** Android's debug builds load a debug-only class by name here; iOS has none. */
internal object NoPosterDebugHook {
    fun install() = Unit

    /** The frame profiler is Android's debug tool; iOS has none. */
    fun installProfiler(app: Any) = Unit
}
