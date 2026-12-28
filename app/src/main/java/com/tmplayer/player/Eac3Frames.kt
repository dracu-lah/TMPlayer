package com.tmplayer.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import com.tmplayer.cast.AudioFrames

/**
 * Hands E-AC3 to the player one Dolby frame a sample, as Media3's TS reader already does.
 *
 * Short frames (1, 2 or 3 blocks) can be packed several to one MP4 sample. Media3's sink counts
 * only the first of them when it passes the sound through, and some Dolby decoders (Fire TV) play
 * only the first: the sound runs fast and the picture stutters. Dependent frames (7.1) and further
 * programmes stay with their independent frame. A sample that is one frame, is encrypted or does
 * not read as a whole number of frames goes on exactly as it came.
 */
@UnstableApi
class Eac3Frames(private val delegate: ExtractorsFactory) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> = delegate.createExtractors().map(::wrap).toTypedArray()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        delegate.createExtractors(uri, responseHeaders).map(::wrap).toTypedArray()

    // What DefaultMediaSourceFactory sets on its extractors, passed on as DolbyVisionBaseLayer does.
    @Deprecated("Media3's own deprecation, passed through")
    @Suppress("DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
        delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies: Int): ExtractorsFactory {
        delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies)
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        delegate.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    private fun wrap(extractor: Extractor): Extractor = Wrapped(extractor)

    private class Wrapped(private val inner: Extractor) : Extractor {
        override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)
        override fun getSniffFailureDetails() = inner.sniffFailureDetails
        override fun init(output: ExtractorOutput) = inner.init(SplitOutput(output))
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(input, seekPosition)
        override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)
        override fun release() = inner.release()
        override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
    }

    private class SplitOutput(private val inner: ExtractorOutput) : ExtractorOutput {
        // One wrapper a track, however often it is asked for: it counts the track's bytes.
        private val tracks = HashMap<TrackOutput, TrackOutput>()

        override fun track(id: Int, type: Int): TrackOutput {
            val track = inner.track(id, type)
            return if (type == C.TRACK_TYPE_AUDIO) tracks.getOrPut(track) { split(track) } else track
        }

        override fun endTracks() = inner.endTracks()
        override fun seekMap(seekMap: SeekMap) = inner.seekMap(seekMap)
    }

    /** One audio track. For E-AC3 it keeps the last bytes written, to read the frame headers back. */
    private class SplitTrack(private val inner: TrackOutput) : TrackOutput {
        /** The last [CAPACITY] bytes written, a ring; null while the track is not E-AC3. */
        private var ring: ByteArray? = null
        private var written = 0L
        private var sample = ByteArray(0)
        private val starts = IntArray(MAX_PARTS + 1)
        private val blocksBefore = IntArray(MAX_PARTS)
        private var sampleRate = 0
        private var blocksEach = 0
        private var logged = false
        private val tap = Tap()

        override fun format(format: Format) {
            val eac3 = format.sampleMimeType == MimeTypes.AUDIO_E_AC3 || format.sampleMimeType == MimeTypes.AUDIO_E_AC3_JOC
            if (!eac3) {
                ring = null
            } else if (ring == null) {
                ring = ByteArray(CAPACITY)
                sample = ByteArray(CAPACITY)
                written = 0
            }
            inner.format(format)
        }

        override fun durationUs(durationUs: Long) = inner.durationUs(durationUs)

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            if (ring == null) return inner.sampleData(input, length, allowEndOfInput, sampleDataPart)
            tap.source = input
            return inner.sampleData(tap, length, allowEndOfInput, sampleDataPart)
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (ring != null && length >= 0 && length <= data.bytesLeft()) keep(data.data, data.position, length)
            inner.sampleData(data, length, sampleDataPart)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val parts = if (cryptoData == null && flags and NOT_PLAIN == 0) parts(size, offset) else 1
            if (parts < 2) {
                inner.sampleMetadata(timeUs, flags, size, offset, cryptoData)
                return
            }
            if (!logged) {
                logged = true
                Log.i("TMPlayer", "E-AC3 sample: $parts frames of $blocksEach blocks, split")
            }
            for (i in 0 until parts) {
                inner.sampleMetadata(
                    timeUs + blocksBefore[i] * SAMPLES_PER_BLOCK * C.MICROS_PER_SECOND / sampleRate,
                    if (i == parts - 1) flags else flags and C.BUFFER_FLAG_LAST_SAMPLE.inv(),
                    starts[i + 1] - starts[i],
                    offset + size - starts[i + 1],
                    null,
                )
            }
        }

        /** How many samples this one is, with [starts] and [blocksBefore] filled; 1 leaves it whole. */
        private fun parts(size: Int, offset: Int): Int {
            val ring = ring ?: return 1
            if (size <= 0 || offset < 0 || size.toLong() + offset > minOf(written, CAPACITY.toLong())) return 1
            val from = ((written - offset - size) % CAPACITY).toInt()
            val first = minOf(size, CAPACITY - from)
            ring.copyInto(sample, 0, from, from + first)
            ring.copyInto(sample, first, 0, size - first)
            var at = 0
            var count = 0
            var blocks = 0
            while (at < size) {
                if (at + HEADER_BYTES > size) return 1
                val header = AudioFrames.eac3Header(sample, at) ?: return 1
                // bsid 11 to 16 is E-AC3, 10 and under is AC-3 with another header; type 3 is reserved.
                if (header.bsid !in 11..16 || header.strmtyp == 3 || header.sampleRate <= 0) return 1
                if (header.frameBytes < HEADER_BYTES || header.frameBytes > size - at) return 1
                if (header.strmtyp != 1 && header.substreamId == 0) {
                    if (count == MAX_PARTS) return 1
                    if (count == 0) {
                        sampleRate = header.sampleRate
                        blocksEach = header.blocks
                    } else if (header.sampleRate != sampleRate) {
                        return 1
                    }
                    starts[count] = at
                    blocksBefore[count] = blocks
                    blocks += header.blocks
                    count++
                } else if (count == 0) {
                    return 1
                }
                at += header.frameBytes
            }
            starts[count] = size
            return count
        }

        private fun keep(from: ByteArray, at: Int, length: Int) {
            val ring = ring ?: return
            // Only the newest CAPACITY bytes can ever be read back.
            val skipped = maxOf(0, length - CAPACITY)
            val count = length - skipped
            val to = ((written + skipped) % CAPACITY).toInt()
            val first = minOf(count, CAPACITY - to)
            from.copyInto(ring, to, at + skipped, at + skipped + first)
            from.copyInto(ring, 0, at + skipped + first, at + length)
            written += length
        }

        /** The extractor's reader, keeping a copy of what the sample queue takes from it. */
        private inner class Tap : DataReader {
            var source: DataReader? = null
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val read = source?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
                if (read > 0) keep(buffer, offset, read)
                return read
            }
        }
    }

    companion object {
        /** Far more than one sample of packed frames: six frames of 4 KB each and their dependents. */
        private const val CAPACITY = 64 * 1024

        /** A sample is normally six blocks; past this many frames it is not one. */
        private const val MAX_PARTS = 64
        private const val HEADER_BYTES = 6
        private const val SAMPLES_PER_BLOCK = 256L
        private const val NOT_PLAIN = C.BUFFER_FLAG_ENCRYPTED or C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA

        /** [track] with its E-AC3 samples split. */
        fun split(track: TrackOutput): TrackOutput = SplitTrack(track)
    }
}

/**
 * Media3's "unexpected audio track timestamp discontinuity", counted and logged in milliseconds:
 * Send logs keeps those readable and scrubs the microsecond times of Media3's own line.
 */
@UnstableApi
class SoundClockJumps {
    private var count = 0

    fun line(error: Exception): String? {
        if (error !is AudioSink.UnexpectedDiscontinuityException) return null
        count++
        if (count != 1 && count % EVERY != 0) return null
        val ms = (error.actualPresentationTimeUs - error.expectedPresentationTimeUs) / 1000
        return "Sound clock jump: ${if (ms > 0) "+" else ""}$ms ms ($count)"
    }

    fun heard(error: Exception) {
        line(error)?.let { Log.w("TMPlayer", it) }
    }

    private companion object {
        const val EVERY = 50
    }
}
