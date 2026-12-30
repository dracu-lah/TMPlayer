package com.tmplayer.data

/**
 * What of TDLib's own log goes into a log the viewer sends (GitHub #71: a TV sat on Connecting and
 * no report said why). TDLib writes its warnings while the line is stuck: to logcat on Android, to
 * a file on the desktop. Both are read back through here.
 *
 * Only errors and warnings from the files that make the connection, so nothing about chats or
 * videos; the first line of each, with addresses, host names, numbers, keys, paths and anything
 * quoted taken out; and only the last [MAX_LINES].
 */
object TdlibWarnings {

    const val MAX_LINES = 60
    const val MAX_LENGTH = 300

    /** TDLib's verbosity level of a warning: 1 is an error. */
    const val WARNING = 2

    /**
     * TDLib's level in an Android build of [buildType]. The test build (com.tmplayer.test) writes
     * warnings, so its logcat says how long Telegram told a part to wait. Those lines can hold file
     * references; [inLogcat] leaves them out of what the viewer sends. Every other build: errors only.
     */
    fun levelFor(buildType: String): Int = if (buildType == "preview") WARNING else 1

    /**
     * TDLib's parts of the log raised to a warning in an Android build of [buildType]. The test
     * build writes when each part of a file starts and arrives and which connection each query went
     * to; [redacted] keeps those lines out of Send logs. Every other build: none.
     */
    fun tagsFor(buildType: String): List<String> = if (buildType == "preview") listOf("file_loader", "net_query") else emptyList()

    private const val MAX_READ = 2_000

    /** Past this a time in the file is nonsense, and no calendar takes it. */
    private const val MAX_SECONDS = 100_000_000_000L

    /**
     * A logcat dump with TDLib's lines below an error redacted or left out: it writes them there
     * as they are. Its errors, which were in logcat before, stay.
     */
    fun inLogcat(lines: List<String>): List<String> {
        val out = lines.mapNotNull { line ->
            val raw = LOGCAT.find(line) ?: return@mapNotNull line to false
            val (head, message) = raw.destructured
            redacted(message)?.let { head + it to true }
        }
        var drop = out.count { it.second } - MAX_LINES
        return out.filter { (_, warning) -> !warning || drop-- <= 0 }.map { it.first }
    }

    /**
     * The lines of TDLib's own log file, each as "time, source, reason". [clock] writes the time of
     * day of a moment in seconds since 1970, as digits the scrubber leaves alone.
     */
    fun inFile(lines: List<String>, clock: (Long) -> String): List<String> = lines.mapNotNull { line ->
        val seconds = HEADER.find(line)?.groupValues?.get(2)?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
        val at = if (seconds in 0..MAX_SECONDS) clock(seconds) else "?"
        redacted(line)?.let { "TDLib $at $it" }
    }.takeLast(MAX_LINES)

    /** What is left of one TDLib message, or null to leave it out. */
    fun redacted(message: String): String? {
        val first = message.take(MAX_READ).substringBefore('\n')
        val header = HEADER.find(first) ?: return null
        val (level, _, file, line) = header.destructured
        val severity = level.toIntOrNull() ?: return null
        if (severity > WARNING) return null
        // One line per query from the test build's net_query tag: they would push the warnings out.
        if (severity == WARNING && "[Query:" in first) return null
        if (file.substringBeforeLast('.') !in CONNECTION_FILES) return null
        val body = first.substring(header.range.last + 1).replace(CONTEXT, "")
        return "$file:$line ${clean(body)}".take(MAX_LENGTH)
    }

    private fun clean(text: String): String {
        var out = QUOTED.replace(text, "\"[...]\"")
        out = PATH.replace(out, "[path]")
        out = LogScrubber.withoutAddresses(out)
        out = HOST.replace(out, "[host]")
        out = KEY.replace(out, "[key]")
        out = PHONE.replace(out, "[phone]")
        out = NUMBER.replace(out, "[number]")
        return USERNAME.replace(out, "@[user]")
    }

    // `[ 2][t 5][1798450000.1][File.cpp:12]`, as TDLib heads each line.
    private val HEADER = Regex("""^\[ *(\d+)]\[t *-?\d+]\[([\d.]+)]\[([A-Za-z0-9_]+\.(?:cpp|h|hpp)):(\d+)]""")

    private val LOGCAT = Regex("""^(\S+ +\S+ +\d+ +\d+ +[VDIW] DLTD *: )(.*)$""")

    private val CONNECTION_FILES = setOf(
        "ConnectionCreator", "ConnectionManager", "ConfigManager", "DcAuthManager", "Handshake", "HandshakeActor",
        "HandshakeConnection", "HttpProxy", "HttpTransport", "NetQueryDispatcher", "Ping", "PingConnection",
        "RawConnection", "Session", "SessionConnection", "SessionMultiProxy", "SessionProxy", "Socks5",
        "TcpTransport", "TlsInit", "TransparentProxy",
    )

    // TDLib's "[!ConnectionCreator]" or "[&client]" before the message.
    private val CONTEXT = Regex("""^(?:\[[!#&@$][^]]*])*\s*""")
    private val QUOTED = Regex(""""[^"]*"?|'[^']{2,}'|«[^»]*»?""")

    // A path and whatever follows it: a file name may hold spaces.
    private val PATH = Regex("""(?<![\w\]])(?:/|[A-Za-z]:\\)\w.*$""")
    private val HOST = Regex("""\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b""")
    private val KEY = Regex("""\b[0-9a-fA-F]{16,}\b|[A-Za-z0-9+_=-]{24,}""")
    private val PHONE = Regex("""\+?\d[\d \-()]{5,}\d""")
    private val NUMBER = Regex("""\d{5,}""")
    private val USERNAME = Regex("""(?<!\w)@[A-Za-z]\w{3,}""")
}
