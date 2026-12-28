package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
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
import java.io.EOFException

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
 *
 * The same extractor also reads two kinds of broken file: one with a time value before any
 * TimecodeScale (TMP-CM73, see [WebVttMatroskaExtractor]), and one whose index is cut off
 * (TMP-WFUE, see [Reading]). A healthy file comes out as Media3 alone reads it.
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
     *
     * An index (Cues) that Media3 jumps to and cannot read to its end is given up whole, and
     * reading goes on from the byte it jumped from. Media3's loader would
     * otherwise repeat the same read and fail the video.
     */
    internal class Reading(
        private val inner: WebVttMatroskaExtractor,
        private val parsers: SubtitleParser.Factory?,
    ) : Extractor {
        private var cues: Cues? = null

        /** Where Media3 left the file to read its index, or -1 when it is not doing that. */
        private var indexFrom = -1L
        private var indexAt = -1L

        /** Where an index that was given up lies, after the Clusters: reading gets there again at the end. */
        private var brokenIndexAt = -1L

        private var indexSkipped = false

        /** After an index was given up: Media3's own jump back, which must not be followed twice. */
        private var doneJump = -1L

        override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)
        override fun getSniffFailureDetails() = inner.sniffFailureDetails
        override fun init(output: ExtractorOutput) {
            val parsed = parsers?.let { SubtitleTranscodingExtractorOutput(output, it) } ?: output
            inner.init(Cues(parsed, inner).also { cues = it })
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            inner.clusterStarted = false
            val result = try {
                inner.read(input, seekPosition)
            } catch (e: EOFException) {
                if (readingIndex()) return giveUpIndex(seekPosition)
                // Reading on from the last Cluster into the cut index: that is the end of the video.
                if (brokenIndexAt >= 0 && input.position >= brokenIndexAt) return Extractor.RESULT_END_OF_INPUT
                throw e
            } catch (e: IllegalStateException) {
                // Media3's own answer to some broken bytes. A file already found broken says so.
                if (!indexSkipped && !inner.scaleAssumed) throw e
                throw ParserException.createForMalformedContainer("Broken file, read past its first fault", e)
            }
            if (result == Extractor.RESULT_END_OF_INPUT && readingIndex()) return giveUpIndex(seekPosition)
            if (result != Extractor.RESULT_SEEK) return result
            if (seekPosition.position == doneJump) {
                doneJump = -1
                return Extractor.RESULT_CONTINUE
            }
            val seen = cues ?: return result
            // Media3 leaves for the index as it meets the first Cluster, the tracks already known.
            if (!inner.clusterStarted || !seen.tracksSeen || seen.seekMapSent) return result
            val length = input.length
            if (length != C.LENGTH_UNSET.toLong() && seekPosition.position >= length) {
                // The index lies past the end of the file: nothing to open there.
                doneJump = input.position
                indexSkipped = true
                inner.closeIndex()
                return Extractor.RESULT_CONTINUE
            }
            indexFrom = input.position
            indexAt = seekPosition.position
            return result
        }

        private fun readingIndex() = indexFrom >= 0 && cues?.seekMapSent == false

        private fun giveUpIndex(seekPosition: PositionHolder): Int {
            val back = indexFrom
            indexFrom = -1
            if (indexAt > back) brokenIndexAt = indexAt
            indexSkipped = true
            // Forgets the half read index, its points too: a few of them would make a seek past the
            // last one read everything after it. None at all leaves the seek by estimate.
            inner.seek(back, 0)
            inner.closeIndex()
            doneJump = back
            seekPosition.position = back
            return Extractor.RESULT_SEEK
        }

        override fun seek(position: Long, timeUs: Long) {
            indexFrom = -1
            inner.seek(position, timeUs)
        }
        override fun release() = inner.release()
        override fun getUnderlyingImplementation(): Extractor = inner
    }

    private class Cues(private val output: ExtractorOutput, private val extractor: WebVttMatroskaExtractor) : ExtractorOutput {
        var tracksSeen = false
            private set
        var seekMapSent = false
            private set

        override fun track(id: Int, type: Int): TrackOutput {
            tracksSeen = true
            val track = output.track(id, type)
            return if (id in extractor.webmTracks) WebmCueOutput(track) else track
        }
        override fun endTracks() = output.endTracks()
        override fun seekMap(seekMap: SeekMap) {
            seekMapSent = true
            output.seekMap(seekMap)
        }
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
        /**
         * One cue of a WebM WebVTT track as Media3's extractor hands it over, rebuilt as WebVTT;
         * the rule lives in core, where its garbage test is ([WebmCue.rebuild]).
         */
        fun webmCue(sample: ByteArray): ByteArray = WebmCue.rebuild(sample)
    }
}

/**
 * Media3's Matroska extractor, reading a WebM style WebVTT track (`D_WEBVTT/SUBTITLES`,
 * `D_WEBVTT/CAPTIONS`) as Matroska's `S_TEXT/WEBVTT` and noting its number in [webmTracks], so
 * [MatroskaWebVtt] can rebuild its cues. It always hands its subtitles over raw.
 *
 * A file that gives a Cluster or an index before any TimecodeScale is read at Matroska's default,
 * a millisecond, rather than refused. A scale that comes after that is passed over: the times
 * already handed out cannot be taken back.
 */
@UnstableApi
class WebVttMatroskaExtractor(flags: Int) :
    MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, flags or FLAG_EMIT_RAW_SUBTITLE_DATA) {

    /** The numbers of the WebM WebVTT tracks seen. */
    val webmTracks = mutableSetOf<Int>()

    private var entryNumber = -1
    private var entryWebm = false

    private var scaleKnown = false

    /** Set when this file had no TimecodeScale in time, so the default was taken. */
    internal var scaleAssumed = false
        private set

    /** Set when a Cluster starts; [MatroskaWebVtt.Reading] clears it before each read. */
    internal var clusterStarted = false

    /** Ends the index with whatever points are held. */
    internal fun closeIndex() = endMasterElement(ID_CUES)

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        if (id == ID_TRACK_ENTRY) {
            entryNumber = -1
            entryWebm = false
        }
        if ((id == ID_CLUSTER || id == ID_CUES) && !scaleKnown) {
            scaleKnown = true
            scaleAssumed = true
            super.integerElement(ID_TIMECODE_SCALE, DEFAULT_SCALE_NS)
        }
        super.startMasterElement(id, contentPosition, contentSize)
        if (id == ID_CLUSTER) clusterStarted = true
    }

    override fun integerElement(id: Int, value: Long) {
        if (id == ID_TIMECODE_SCALE) {
            if (scaleAssumed) return
            scaleKnown = true
        }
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
        private const val ID_TIMECODE_SCALE = 0x2AD7B1
        private const val ID_CLUSTER = 0x1F43B675
        private const val ID_CUES = 0x1C53BB6B
        private const val DEFAULT_SCALE_NS = 1_000_000L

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
