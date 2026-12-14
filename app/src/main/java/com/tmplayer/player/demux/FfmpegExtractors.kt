package com.tmplayer.player.demux

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.avi.AviExtractor
import androidx.media3.extractor.flv.FlvExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.PsExtractor
import java.io.EOFException

/**
 * [delegate]'s extractors, backed by [FfmpegExtractor]:
 *
 * 1. A container none of Media3's own extractors sniffs (ASF/WMV, RealMedia, MPEG-1 system streams,
 *    Ogg with Theora) falls through to [FfmpegExtractor] at the end of the list.
 * 2. Legacy containers that Media3's built-in extractors claim (`sniff() == true`) while silently
 *    dropping unsupported video or DVD audio tracks (WMV3, Cinepak or Indeo in AVI; VP6 or Sorenson
 *    Spark H.263 in FLV; RealVideo or VFW codecs in Matroska; DVD LPCM or MLP in MPEG-PS/VOB) are
 *    staged before anything reaches Media3's [ExtractorOutput] and handed over to [FfmpegExtractor]
 *    once when a required track is missing or rejected.
 * 3. When a retry URI explicitly carries [FFMPEG_FIRST_FRAGMENT], [FfmpegExtractor] is placed first
 *    without a second fallback wrapper so a file that genuinely carries audio alone never loops.
 *
 * Without the tm4 FFmpeg extension ([available] false: nextlib's Maven Central AAR) the list is
 * [delegate]'s alone.
 */
@OptIn(UnstableApi::class)
class FfmpegExtractors(
    private val delegate: ExtractorsFactory,
    private val available: () -> Boolean = FfmpegDemuxNative::available,
    private val create: () -> Extractor = { FfmpegExtractor() },
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> =
        arrange(delegate.createExtractors(), preferFfmpegFirst = false, audioOnly = false)

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        arrange(
            extractors = delegate.createExtractors(uri, responseHeaders),
            preferFfmpegFirst = isFfmpegFirstUri(uri),
            audioOnly = isAudioOnlySource(uri, responseHeaders),
        )

    private fun arrange(
        extractors: Array<Extractor>,
        preferFfmpegFirst: Boolean,
        audioOnly: Boolean,
    ): Array<Extractor> {
        if (!available()) return extractors
        if (preferFfmpegFirst) return arrayOf(create(), *extractors)
        if (audioOnly) return extractors + create()
        val wrapped = Array(extractors.size) { index ->
            val extractor = extractors[index]
            val kind = kindOf(extractor.underlyingImplementation)
            if (kind != null) LegacyFallbackExtractor(extractor, kind, create) else extractor
        }
        return wrapped + create()
    }

    // What DefaultMediaSourceFactory sets on its extractors, passed on, as CuelessMatroskaSeek does.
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

    internal enum class LegacyKind {
        AVI,
        FLV,
        MATROSKA,
        MPEG_PS,
    }

    private fun kindOf(extractor: Extractor): LegacyKind? = when (extractor) {
        is AviExtractor -> LegacyKind.AVI
        is FlvExtractor -> LegacyKind.FLV
        is MatroskaExtractor -> LegacyKind.MATROSKA
        is PsExtractor -> LegacyKind.MPEG_PS
        else -> null
    }

    /**
     * Stages [inner]'s [ExtractorOutput] until its tracks settle. Normal files flush straight to
     * Media3's output and run on [inner] with no further buffering; a legacy file whose picture (or
     * DVD audio in MPEG-PS) was dropped or rejected rewinds to byte 0 and hands over once to
     * [createFallback]. If [createFallback] does not sniff the container, [inner]'s staged output
     * (or its original [ParserException]) is restored without a second retry.
     */
    internal class LegacyFallbackExtractor(
        private val inner: Extractor,
        private val kind: LegacyKind,
        private val createFallback: () -> Extractor,
    ) : Extractor {

        private enum class Mode {
            INSPECTING,
            FALLBACK_SNIFF,
            INNER_PASSTHROUGH,
            FALLBACK_ACTIVE,
        }

        private var mode = Mode.INSPECTING
        private var realOutput: ExtractorOutput? = null
        private var staging: StagingOutput? = null
        private var activeFallback: Extractor? = null
        private var pendingError: ParserException? = null
        private var innerResumePosition = 0L
        private var innerEnded = false

        override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)

        override fun getSniffFailureDetails() = inner.sniffFailureDetails

        override fun init(output: ExtractorOutput) {
            realOutput = output
            val staged = StagingOutput(output)
            staging = staged
            inner.init(staged)
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            when (mode) {
                Mode.FALLBACK_ACTIVE -> return activeFallback?.read(input, seekPosition) ?: Extractor.RESULT_END_OF_INPUT
                Mode.INNER_PASSTHROUGH -> return inner.read(input, seekPosition)
                Mode.FALLBACK_SNIFF -> return tryHandover(input, seekPosition)
                Mode.INSPECTING -> Unit
            }

            val staged = staging ?: return inner.read(input, seekPosition)
            val out = realOutput ?: return inner.read(input, seekPosition)
            val holder = PositionHolder()
            val result = try {
                inner.read(input, holder)
            } catch (e: ParserException) {
                pendingError = e
                innerResumePosition = input.position
                mode = Mode.FALLBACK_SNIFF
                return tryHandover(input, seekPosition)
            }

            return when (verdict(staged, result)) {
                Verdict.SATISFIED -> {
                    staged.flushTo(out)
                    mode = Mode.INNER_PASSTHROUGH
                    if (result == Extractor.RESULT_SEEK) seekPosition.position = holder.position
                    result
                }
                Verdict.NEEDS_FALLBACK -> {
                    innerEnded = result == Extractor.RESULT_END_OF_INPUT
                    innerResumePosition = if (result == Extractor.RESULT_SEEK) holder.position else input.position
                    mode = Mode.FALLBACK_SNIFF
                    tryHandover(input, seekPosition)
                }
                Verdict.WAIT -> {
                    if (result == Extractor.RESULT_SEEK) seekPosition.position = holder.position
                    result
                }
            }
        }

        private fun tryHandover(input: ExtractorInput, seekPosition: PositionHolder): Int {
            if (input.position != 0L) {
                // Unseekable stream without known length cannot rewind if position already moved;
                // seekable inputs reopen at 0 on RESULT_SEEK.
                seekPosition.position = 0L
                return Extractor.RESULT_SEEK
            }
            val out = realOutput ?: return Extractor.RESULT_END_OF_INPUT
            val candidate = createFallback()
            input.resetPeekPosition()
            val claimed = try {
                candidate.sniff(input)
            } catch (_: Throwable) {
                false
            } finally {
                input.resetPeekPosition()
            }
            if (claimed) {
                val _ = runCatching { inner.release() }
                staging?.clear()
                staging = null
                pendingError = null
                candidate.init(out)
                activeFallback = candidate
                mode = Mode.FALLBACK_ACTIVE
                return candidate.read(input, seekPosition)
            }
            val _ = runCatching { candidate.release() }
            pendingError?.let { error ->
                pendingError = null
                throw error
            }
            staging?.flushTo(out)
            mode = Mode.INNER_PASSTHROUGH
            if (innerEnded) return Extractor.RESULT_END_OF_INPUT
            if (innerResumePosition != input.position) {
                seekPosition.position = innerResumePosition
                return Extractor.RESULT_SEEK
            }
            return Extractor.RESULT_CONTINUE
        }

        private enum class Verdict {
            WAIT,
            SATISFIED,
            NEEDS_FALLBACK,
        }

        private fun verdict(staged: StagingOutput, readResult: Int): Verdict {
            val eof = readResult == Extractor.RESULT_END_OF_INPUT
            val overBudget = staged.stagedBytes > MAX_STAGED_BYTES
            return when (kind) {
                LegacyKind.AVI, LegacyKind.MATROSKA -> when {
                    staged.tracksEnded -> if (staged.hasVideoFormat()) Verdict.SATISFIED else Verdict.NEEDS_FALLBACK
                    eof || overBudget -> if (staged.hasVideoFormat()) Verdict.SATISFIED else Verdict.NEEDS_FALLBACK
                    else -> Verdict.WAIT
                }
                LegacyKind.FLV -> when {
                    staged.tracksEnded && !staged.hasVideoTrackDeclared() -> Verdict.NEEDS_FALLBACK
                    staged.tracksEnded && staged.hasVideoFormat() -> Verdict.SATISFIED
                    eof || overBudget -> if (staged.hasVideoFormat()) Verdict.SATISFIED else Verdict.NEEDS_FALLBACK
                    else -> Verdict.WAIT
                }
                LegacyKind.MPEG_PS -> when {
                    staged.tracksEnded && (!staged.hasVideoTrackDeclared() || !staged.hasAudioTrackDeclared()) -> Verdict.NEEDS_FALLBACK
                    staged.tracksEnded && staged.hasVideoFormat() && staged.hasAudioFormat() -> Verdict.SATISFIED
                    eof || overBudget -> if (staged.hasVideoFormat() && staged.hasAudioFormat()) Verdict.SATISFIED else Verdict.NEEDS_FALLBACK
                    else -> Verdict.WAIT
                }
            }
        }

        override fun seek(position: Long, timeUs: Long) {
            when (mode) {
                Mode.FALLBACK_ACTIVE -> activeFallback?.seek(position, timeUs)
                Mode.INNER_PASSTHROUGH -> inner.seek(position, timeUs)
                Mode.INSPECTING, Mode.FALLBACK_SNIFF -> {
                    if (position == 0L && timeUs == 0L) {
                        mode = Mode.INSPECTING
                        pendingError = null
                        innerEnded = false
                        staging?.resetBeforeFlush()
                    }
                    inner.seek(position, timeUs)
                }
            }
        }

        override fun release() {
            staging?.clear()
            val _ = runCatching { inner.release() }
            val _ = runCatching { activeFallback?.release() }
        }

        override fun getUnderlyingImplementation(): Extractor =
            (activeFallback ?: inner).underlyingImplementation
    }

    private class StagingOutput(private val realOutput: ExtractorOutput) : ExtractorOutput {
        private sealed class Op {
            class DeclareTrack(val track: StagedTrack) : Op()
            class TrackFormat(val track: StagedTrack, val format: Format) : Op()
            class TrackDuration(val track: StagedTrack, val durationUs: Long) : Op()
            data object EndTracks : Op()
            class SeekMapOp(val seekMap: SeekMap) : Op()
            class SampleBytes(val track: StagedTrack, val bytes: ByteArray, val part: Int) : Op()
            class SampleMeta(
                val track: StagedTrack,
                val timeUs: Long,
                val flags: Int,
                val size: Int,
                val offset: Int,
                val cryptoData: TrackOutput.CryptoData?,
            ) : Op()
        }

        private val tracks = LinkedHashMap<Int, StagedTrack>()
        private val ops = ArrayList<Op>()
        private val scratch = ByteArray(SCRATCH_BYTES)
        private var flushed = false

        var tracksEnded = false
            private set
        var stagedBytes = 0
            private set

        override fun track(id: Int, type: Int): TrackOutput {
            val existing = tracks[id]
            if (existing != null) return existing
            val created = StagedTrack(id, type)
            tracks[id] = created
            if (flushed) {
                created.realTrack = realOutput.track(id, type)
            } else {
                ops += Op.DeclareTrack(created)
            }
            return created
        }

        override fun endTracks() {
            tracksEnded = true
            if (flushed) realOutput.endTracks() else ops += Op.EndTracks
        }

        override fun seekMap(seekMap: SeekMap) {
            if (flushed) realOutput.seekMap(seekMap) else ops += Op.SeekMapOp(seekMap)
        }

        fun hasVideoTrackDeclared(): Boolean =
            tracks.values.any { it.type == C.TRACK_TYPE_VIDEO }

        fun hasAudioTrackDeclared(): Boolean =
            tracks.values.any { it.type == C.TRACK_TYPE_AUDIO }

        fun hasVideoFormat(): Boolean =
            tracks.values.any { track ->
                track.type == C.TRACK_TYPE_VIDEO &&
                    track.format != null &&
                    track.format?.sampleMimeType?.startsWith("image/") != true
            }

        fun hasAudioFormat(): Boolean =
            tracks.values.any { track -> track.type == C.TRACK_TYPE_AUDIO && track.format != null }

        fun flushTo(target: ExtractorOutput) {
            if (flushed) return
            flushed = true
            for (op in ops) {
                when (op) {
                    is Op.DeclareTrack -> op.track.realTrack = target.track(op.track.id, op.track.type)
                    is Op.TrackFormat -> op.track.realTrack?.format(op.format)
                    is Op.TrackDuration -> op.track.realTrack?.durationUs(op.durationUs)
                    Op.EndTracks -> target.endTracks()
                    is Op.SeekMapOp -> target.seekMap(op.seekMap)
                    is Op.SampleBytes -> op.track.realTrack?.sampleData(ParsableByteArray(op.bytes), op.bytes.size, op.part)
                    is Op.SampleMeta -> op.track.realTrack?.sampleMetadata(op.timeUs, op.flags, op.size, op.offset, op.cryptoData)
                }
            }
            ops.clear()
            stagedBytes = 0
        }

        fun resetBeforeFlush() {
            if (flushed) return
            tracks.clear()
            ops.clear()
            tracksEnded = false
            stagedBytes = 0
        }

        fun clear() {
            ops.clear()
            tracks.clear()
            stagedBytes = 0
        }

        private inner class StagedTrack(val id: Int, val type: Int) : TrackOutput {
            var format: Format? = null
            var realTrack: TrackOutput? = null

            override fun format(format: Format) {
                this.format = format
                if (flushed) realTrack?.format(format) else ops += Op.TrackFormat(this, format)
            }

            override fun durationUs(durationUs: Long) {
                if (flushed) realTrack?.durationUs(durationUs) else ops += Op.TrackDuration(this, durationUs)
            }

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val target = realTrack
                if (flushed && target != null) return target.sampleData(input, length, allowEndOfInput, sampleDataPart)
                if (length <= 0) return 0
                val got = input.read(scratch, 0, minOf(length, scratch.size))
                if (got == C.RESULT_END_OF_INPUT) {
                    if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                    throw EOFException()
                }
                if (got > 0) {
                    ops += Op.SampleBytes(this, scratch.copyOf(got), sampleDataPart)
                    stagedBytes += got
                }
                return got
            }

            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                if (flushed) {
                    realTrack?.sampleData(data, length, sampleDataPart)
                    return
                }
                if (length <= 0) return
                val copy = ByteArray(length)
                data.readBytes(copy, 0, length)
                ops += Op.SampleBytes(this, copy, sampleDataPart)
                stagedBytes += length
            }

            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?,
            ) {
                if (flushed) {
                    realTrack?.sampleMetadata(timeUs, flags, size, offset, cryptoData)
                } else {
                    ops += Op.SampleMeta(this, timeUs, flags, size, offset, cryptoData)
                }
            }
        }
    }

    companion object {
        /** URI fragment marking a single reopen that puts [FfmpegExtractor] ahead of Media3's extractors. */
        const val FFMPEG_FIRST_FRAGMENT = "tm-ffmpeg"

        private const val MAX_STAGED_BYTES = 512 * 1024
        private const val SCRATCH_BYTES = 32 * 1024

        private val AUDIO_ONLY_EXTENSIONS = setOf(
            "aac", "aif", "aiff", "amr", "ape", "au", "caf", "flac", "m4a", "mka",
            "mp3", "oga", "opus", "qcp", "ra", "ram", "tta", "voc", "w64", "wav", "wma", "wv",
        )

        fun isFfmpegFirstUri(uri: Uri): Boolean =
            uri.fragment == FFMPEG_FIRST_FRAGMENT

        fun isAudioOnlySource(uri: Uri, responseHeaders: Map<String, List<String>> = emptyMap()): Boolean {
            val headerMime = responseHeaders.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                .orEmpty()
            val queryMime = runCatching { uri.getQueryParameter("type").orEmpty() }.getOrDefault("")
            val mime = headerMime.ifBlank { queryMime }.trim()
            if (mime.startsWith("audio/", ignoreCase = true)) return true
            if (mime.startsWith("video/", ignoreCase = true)) return false
            val ext = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
            return ext in AUDIO_ONLY_EXTENSIONS
        }
    }
}
