package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.SubtitleTranscodingExtractorOutput
import java.io.ByteArrayOutputStream

/**
 * Lets Media3 read the WebVTT subtitles ffmpeg writes into an MKV (HX95).
 *
 * Matroska has two kinds of WebVTT track. `S_TEXT/WEBVTT` (the Matroska codec list, mkvmerge)
 * holds the cue's text in each block. `D_WEBVTT/SUBTITLES` (the WebM mapping, which ffmpeg writes
 * into every `.mkv` too, so yt-dlp's `--embed-subs` and most remuxes carry it) holds three parts:
 * the cue's id line, its settings line, then its text. Media3's extractor knows only the first
 * and drops a track with the second before the player sees it, so the picker said the video had
 * no subtitles. Here the WebM track is read as Matroska's ([WebVttMatroskaExtractor]) and each of
 * its cues is put back together as WebVTT ([webmCue]) before Media3's WebVTT parser reads it.
 *
 * Media3's [DefaultExtractorsFactory] is final and hides the flags it gives its Matroska extractor,
 * so its setters are followed here (with its defaults) to build the same extractor; every other
 * extractor, and the order, is untouched.
 */
@UnstableApi
class MatroskaWebVtt(
    private val delegate: ExtractorsFactory,
    private val matroskaFlags: Int = 0,
) : ExtractorsFactory {

    // DefaultExtractorsFactory's own defaults, until DefaultMediaSourceFactory sets them.
    private var subtitleParserFactory: SubtitleParser.Factory = DefaultSubtitleParserFactory()
    private var textTrackTranscodingEnabled = true
    private var parseHagcMetadata = true

    override fun createExtractors(): Array<Extractor> = delegate.createExtractors().map(::swap).toTypedArray()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        delegate.createExtractors(uri, responseHeaders).map(::swap).toTypedArray()

    private fun swap(extractor: Extractor): Extractor {
        // Only Media3's own, so a wrapped or already swapped one is left as it is.
        if (extractor.javaClass != MatroskaExtractor::class.java) return extractor
        val flags = matroskaFlags or (if (parseHagcMetadata) 0 else MatroskaExtractor.FLAG_DISABLE_HAGC_METADATA)
        return Reading(WebVttMatroskaExtractor(flags), subtitleParserFactory.takeIf { textTrackTranscodingEnabled })
    }

    @Deprecated("Media3's own deprecation, passed through")
    @Suppress("DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
        this.textTrackTranscodingEnabled = textTrackTranscodingEnabled
        delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        this.subtitleParserFactory = subtitleParserFactory
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies: Int): ExtractorsFactory {
        delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies)
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        this.parseHagcMetadata = parseHagcMetadata
        delegate.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    /**
     * [inner], which hands over its subtitles raw, with the WebM WebVTT cues put back together
     * on the way out and then parsed into cues by [parsers] as Media3's own extractor does
     * (its `init` is final, so the parsing is added here rather than inside it).
     */
    internal class Reading(
        private val inner: WebVttMatroskaExtractor,
        private val parsers: SubtitleParser.Factory?,
    ) : Extractor {
        override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)
        override fun getSniffFailureDetails() = inner.sniffFailureDetails
        override fun init(output: ExtractorOutput) {
            val parsed = parsers?.let { SubtitleTranscodingExtractorOutput(output, it) } ?: output
            inner.init(Cues(parsed, inner))
        }
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(input, seekPosition)
        override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)
        override fun release() = inner.release()
        override fun getUnderlyingImplementation(): Extractor = inner
    }

    private class Cues(private val output: ExtractorOutput, private val extractor: WebVttMatroskaExtractor) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput {
            val track = output.track(id, type)
            return if (id in extractor.webmTracks) WebmCueOutput(track) else track
        }
        override fun endTracks() = output.endTracks()
        override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
    }

    /** Holds each sample of a WebM WebVTT track until it is whole, then sends it on rebuilt. */
    private class WebmCueOutput(private val output: TrackOutput) : TrackOutput {
        private val pending = ByteArrayOutputStream()
        private val scratch = ByteArray(4096)

        override fun format(format: Format) = output.format(format)

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val got = input.read(scratch, 0, minOf(length, scratch.size))
            if (got == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return got
                throw java.io.EOFException()
            }
            pending.write(scratch, 0, got)
            return got
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            pending.write(data.data, data.position, length)
            data.skipBytes(length)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val all = pending.toByteArray()
            pending.reset()
            // Only a plain sample of the whole buffer is rebuilt; anything else goes on as it came.
            val plain = offset == 0 && size == all.size && flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA == 0
            val sample = if (plain) webmCue(all) else all
            output.sampleData(ParsableByteArray(sample), sample.size)
            output.sampleMetadata(timeUs, flags, if (plain) sample.size else size, offset, cryptoData)
        }
    }

    companion object {
        private val ARROW = "-->".toByteArray()
        private const val LF = '\n'.code.toByte()
        private const val CR = '\r'.code.toByte()
        private const val SPACE = ' '.code.toByte()
        private const val TAB = '\t'.code.toByte()

        /**
         * One cue of a WebM WebVTT track as Media3's extractor hands it over, the block after its
         * WebVTT header and timing line (`WEBVTT`, a blank line, `00:00:00.000 --> 00:00:01.500`),
         * rebuilt as WebVTT: the block's id line goes above the timing line and its settings line
         * after it, so Media3's parser reads the text that follows as the cue's. A sample that is
         * not laid out that way is returned unchanged (and shows as Media3 would show it).
         */
        fun webmCue(sample: ByteArray): ByteArray {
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
            // The bytes are copied, never decoded, so the text keeps its own encoding.
            return ByteArrayOutputStream(sample.size + 2).apply {
                write(sample, 0, timingStart)
                if (id != null) {
                    write(sample, id.first, id.last - id.first + 1)
                    write(LF.toInt())
                }
                write(sample, timingStart, timingEnd - timingStart)
                if (settings != null) {
                    write(' '.code)
                    write(sample, settings.first, settings.last - settings.first + 1)
                }
                write(LF.toInt())
                write(sample, settingsEnd + 1, sample.size - settingsEnd - 1)
            }.toByteArray()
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
}

/**
 * Media3's Matroska extractor, reading a WebM style WebVTT track (`D_WEBVTT/SUBTITLES`,
 * `D_WEBVTT/CAPTIONS`) as Matroska's `S_TEXT/WEBVTT` and noting its number in [webmTracks], so
 * [MatroskaWebVtt] can rebuild its cues. It always hands its subtitles over raw.
 */
@UnstableApi
class WebVttMatroskaExtractor(flags: Int) :
    MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, flags or FLAG_EMIT_RAW_SUBTITLE_DATA) {

    /** The numbers of the WebM WebVTT tracks seen. */
    val webmTracks = mutableSetOf<Int>()

    private var entryNumber = -1
    private var entryWebm = false

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        if (id == ID_TRACK_ENTRY) {
            entryNumber = -1
            entryWebm = false
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun integerElement(id: Int, value: Long) {
        if (id == ID_TRACK_NUMBER) entryNumber = value.toInt()
        super.integerElement(id, value)
    }

    override fun stringElement(id: Int, value: String) {
        if (id == ID_CODEC_ID) {
            val read = codecId(value)
            entryWebm = read != value
            super.stringElement(id, read)
        } else {
            super.stringElement(id, value)
        }
    }

    override fun endMasterElement(id: Int) {
        // Before Media3 asks the output for the track's output, so the output knows to rebuild it.
        if (id == ID_TRACK_ENTRY && entryWebm) webmTracks += entryNumber
        super.endMasterElement(id)
    }

    companion object {
        // Matroska element ids.
        private const val ID_TRACK_ENTRY = 0xAE
        private const val ID_TRACK_NUMBER = 0xD7
        private const val ID_CODEC_ID = 0x86

        /**
         * The codec id Media3 reads for [value]: the WebM names of a WebVTT track people read
         * (subtitles, captions) become Matroska's; descriptions and metadata are not for the
         * screen and stay unread, as does every other id.
         */
        fun codecId(value: String): String = when (value) {
            "D_WEBVTT/SUBTITLES", "D_WEBVTT/CAPTIONS" -> "S_TEXT/WEBVTT"
            else -> value
        }
    }
}
