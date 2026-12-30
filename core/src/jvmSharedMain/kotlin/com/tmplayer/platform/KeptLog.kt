package com.tmplayer.platform

/**
 * The log a platform keeps for "Save logs" when it has no system log the app can read back. Android
 * reads its own logcat, where TDLib writes too, and the desktop has its log file, so nothing is
 * kept here: iOS's KeptLog (src/iosMain) is the one that keeps lines.
 */
object KeptLog {
    /**
     * TDLib's level, into logcat: errors only, except in the test build, which raises it before
     * TDLib starts ([com.tmplayer.data.TdlibWarnings.levelFor]).
     */
    @Volatile
    var tdlibVerbosity: Int = 1

    /** TDLib's log tags raised to a warning, set beside [tdlibVerbosity]; none but in the test build. */
    @Volatile
    var tdlibTags: List<String> = emptyList()

    /**
     * Where TDLib writes its log: nowhere on Android, where it goes to logcat by itself. The
     * desktop has no logcat and names a file beside its own log, before TDLib starts.
     */
    @Volatile
    var tdlibLogPath: String? = null

    /** The size TDLib's file grows to before it starts a new one; unused without a file. */
    val tdlibMaxBytes: Long get() = 1L shl 20

    /** Set by the desktop, which keeps TDLib's log in a file of its own. */
    @Volatile
    var onSignOut: () -> Unit = {}

    /** A session is ending: what TDLib wrote about it goes. Never throws into the sign out. */
    fun signedOut() {
        val _ = runCatching { onSignOut() }
    }

    /** The kept lines, or null where the platform's own log is read instead. */
    fun lines(max: Int): List<String>? = null
}
