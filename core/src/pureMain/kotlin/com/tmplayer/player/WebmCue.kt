package com.tmplayer.player

/**
 * One cue of a WebM style WebVTT track in an MKV (`D_WEBVTT/SUBTITLES`, HX95), as Media3's
 * extractor hands it over: the block after its WebVTT header and timing line (`WEBVTT`, a blank
 * line, `00:00:00.000 --> 00:00:01.500`). The block holds the cue's id line, its settings line
 * and then its text, so [rebuild] puts the id above the timing line and the settings after it,
 * as WebVTT has them, and Media3's parser reads the text that follows as the cue's.
 *
 * Pure bytes in and out, never decoded: the text keeps its own encoding. Input comes from a file
 * nobody vetted, so any byte string is accepted: one that is not laid out that way comes back
 * unchanged (and shows as Media3 would show it), and nothing here throws.
 */
object WebmCue {
    private val ARROW = "-->".encodeToByteArray()
    private const val LF = '\n'.code.toByte()
    private const val CR = '\r'.code.toByte()
    private const val SPACE = ' '.code.toByte()
    private const val TAB = '\t'.code.toByte()

    fun rebuild(sample: ByteArray): ByteArray {
        val arrow = indexOf(sample, ARROW, 0)
        if (arrow < 0) return sample
        val timingStart = lastIndexOf(sample, LF, arrow) + 1
        val timingEnd = indexOf(sample, LF, arrow)
        if (timingStart <= 0 || timingEnd < 0) return sample
        val idEnd = indexOf(sample, LF, timingEnd + 1)
        if (idEnd < 0) return sample
        val settingsEnd = indexOf(sample, LF, idEnd + 1)
        if (settingsEnd < 0) return sample
        val id = line(sample, timingEnd + 1, idEnd)
        val settings = line(sample, idEnd + 1, settingsEnd)
        val text = sample.size - settingsEnd - 1
        val out = ByteArray(
            timingStart + (id?.let { it.last - it.first + 2 } ?: 0) + (timingEnd - timingStart) +
                (settings?.let { it.last - it.first + 2 } ?: 0) + 1 + text,
        )
        var at = 0
        fun put(from: Int, count: Int) {
            sample.copyInto(out, at, from, from + count)
            at += count
        }
        put(0, timingStart)
        if (id != null) {
            put(id.first, id.last - id.first + 1)
            out[at++] = LF
        }
        put(timingStart, timingEnd - timingStart)
        if (settings != null) {
            out[at++] = SPACE
            put(settings.first, settings.last - settings.first + 1)
        }
        out[at++] = LF
        put(settingsEnd + 1, text)
        return out
    }

    /**
     * The bytes of the line from [from] to [to] without its blanks and carriage return, or null
     * when it is empty or holds an arrow (it would read as a timing line).
     */
    private fun line(bytes: ByteArray, from: Int, to: Int): IntRange? {
        var start = from
        var end = to
        while (start < end && bytes[start].isBlank()) start++
        while (end > start && bytes[end - 1].isBlank()) end--
        if (start == end) return null
        for (i in start..end - ARROW.size) if (ARROW.indices.all { bytes[i + it] == ARROW[it] }) return null
        return start until end
    }

    private fun Byte.isBlank() = this == SPACE || this == TAB || this == CR

    private fun indexOf(bytes: ByteArray, byte: Byte, from: Int): Int {
        for (i in from until bytes.size) if (bytes[i] == byte) return i
        return -1
    }

    private fun lastIndexOf(bytes: ByteArray, byte: Byte, before: Int): Int {
        for (i in before - 1 downTo 0) if (bytes[i] == byte) return i
        return -1
    }

    private fun indexOf(bytes: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..bytes.size - needle.size) {
            for (j in needle.indices) if (bytes[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
