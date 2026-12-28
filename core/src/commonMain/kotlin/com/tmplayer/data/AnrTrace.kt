package com.tmplayer.data

/**
 * The main thread of Android's trace of an app that was not responding, cut down for the log a
 * viewer sends: class, method and line names, the thread's state and the type of a lock it waits
 * for. Each line is rebuilt from a strict match, so nothing else in the trace can pass: no other
 * thread, no file name, message, argument or lock owner.
 */
object AnrTrace {

    /** As much of a trace as is read: the main thread comes first in it. */
    const val MAX_CHARS = 1 shl 20

    private const val MAX_FRAMES = 40
    private const val MAX_LINE = 300

    private val state = Regex("""\btid=\d+ ([A-Za-z]{1,24})$""")
    private val frame = Regex("""at ((?:[A-Za-z_$][\w$\-]*\.)+(?:<init>|<clinit>|[A-Za-z_$][\w$\-]*))\(([^()]*)\)""")
    private val lineNumber = Regex("""[\w$.\- ]{0,80}:(\d{1,7})""")
    private val lock = Regex("""- waiting (to lock|on) <0x[0-9a-fA-F]+> \(a ([\w$.\[\]]{1,200})\)(?: held by thread \d+)?""")

    /** The lines to print, empty when [text] holds no frame of a main thread. */
    fun mainThread(text: String): List<String> {
        val lines = text.take(MAX_CHARS).lineSequence().iterator()
        var header: String? = null
        while (header == null && lines.hasNext()) {
            val line = lines.next()
            if (line.startsWith("\"main\" ") && line.length <= MAX_LINE) header = line.trimEnd()
        }
        if (header == null) return emptyList()
        val out = mutableListOf<String>()
        state.find(header)?.let { out += "state: ${it.groupValues[1]}" }
        var frames = 0
        var locked = false
        while (frames < MAX_FRAMES && lines.hasNext()) {
            val raw = lines.next()
            if (raw.isBlank() || raw.startsWith("\"")) break
            if (raw.length > MAX_LINE) continue
            val line = raw.trim()
            val at = frame.matchEntire(line)
            if (at != null) {
                val (method, source) = at.destructured
                val place = when {
                    source == "Native method" -> "native"
                    else -> lineNumber.matchEntire(source)?.let { "SourceFile:${it.groupValues[1]}" } ?: "SourceFile"
                }
                out += "at $method($place)"
                frames++
            } else if (!locked) {
                lock.matchEntire(line)?.let {
                    out += "- waiting ${it.groupValues[1]} a ${it.groupValues[2]}"
                    locked = true
                }
            }
        }
        return if (frames == 0) emptyList() else out
    }
}
