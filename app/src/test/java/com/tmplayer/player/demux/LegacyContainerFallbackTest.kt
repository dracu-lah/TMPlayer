package com.tmplayer.player.demux

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.tmplayer.player.CuelessMatroskaSeek
import com.tmplayer.player.MatroskaWebVtt
import com.tmplayer.player.PlayerActivity
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LegacyContainerFallbackTest {

    private class RecordedOutput : ExtractorOutput {
        val trackTypes = LinkedHashMap<Int, Int>()
        val formats = LinkedHashMap<Int, Format>()
        val sampleCounts = LinkedHashMap<Int, Int>()
        var endTracksCount = 0
        var seekMap: SeekMap? = null

        override fun track(id: Int, type: Int): TrackOutput {
            trackTypes[id] = type
            return object : TrackOutput {
                override fun format(format: Format) {
                    formats[id] = format
                }

                override fun sampleData(
                    input: DataReader,
                    length: Int,
                    allowEndOfInput: Boolean,
                    sampleDataPart: Int,
                ): Int {
                    val buf = ByteArray(minOf(length.coerceAtLeast(1), 32 * 1024))
                    val got = input.read(buf, 0, minOf(length, buf.size))
                    if (got == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw java.io.EOFException()
                    return got
                }

                override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                    data.skipBytes(length)
                }

                override fun sampleMetadata(
                    timeUs: Long,
                    flags: Int,
                    size: Int,
                    offset: Int,
                    cryptoData: TrackOutput.CryptoData?,
                ) {
                    sampleCounts[id] = (sampleCounts[id] ?: 0) + 1
                }
            }
        }

        override fun endTracks() {
            endTracksCount++
        }

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    private fun openAt(bytes: ByteArray, position: Long): DefaultExtractorInput {
        val source = ByteArrayDataSource(bytes)
        val length = source.open(
            DataSpec.Builder()
                .setUri(Uri.parse("tdfile://1"))
                .setPosition(position)
                .build(),
        )
        return DefaultExtractorInput(source, position, position + length)
    }

    /** Runs Media3's progressive sniff-and-read loop to completion (or until [stopWhen]). */
    private fun extractAll(
        factory: ExtractorsFactory,
        bytes: ByteArray,
        uri: Uri = Uri.parse("tdfile://1"),
        headers: Map<String, List<String>> = emptyMap(),
        stopWhen: (RecordedOutput) -> Boolean = { false },
    ): RecordedOutput {
        val extractors = factory.createExtractors(uri, headers)
        val initial = openAt(bytes, 0)
        var chosen: Extractor? = null
        for (candidate in extractors) {
            initial.resetPeekPosition()
            val matched = try {
                candidate.sniff(initial)
            } catch (_: java.io.EOFException) {
                false
            }
            if (matched) {
                chosen = candidate
                break
            }
        }
        initial.resetPeekPosition()
        assertNotNull("no extractor sniffed the container", chosen)
        val output = RecordedOutput()
        val extractor = chosen!!
        try {
            extractor.init(output)
            var input = initial
            val holder = PositionHolder()
            var steps = 0
            while (true) {
                if (++steps > 200_000) fail("extractor made no progress")
                val res = extractor.read(input, holder)
                if (res == Extractor.RESULT_SEEK) {
                    input = openAt(bytes, holder.position)
                    continue
                }
                if (res == Extractor.RESULT_END_OF_INPUT || stopWhen(output)) break
            }
        } finally {
            extractor.release()
        }
        return output
    }

    private fun fakeFfmpegExtractor(
        demuxer: String,
        streams: List<StreamInfo>,
        probeMatches: Boolean = true,
    ): FfmpegExtractor {
        val reader = object : ContainerReader {
            private var emitted = 0
            override fun open(format: String, io: ReaderIo, size: Long): ContainerInfo {
                // Read the head as libavformat does.
                io.read(minOf(1024, io.buffer.size))
                return ContainerInfo(
                    format = demuxer,
                    formatLongName = null,
                    durationUs = 2_000_000L,
                    dataStart = 0L,
                    seekable = true,
                    mainStream = 0,
                    streams = streams,
                )
            }

            override fun read(meta: LongArray): Int {
                if (emitted >= streams.size * 4) return ReaderIo.END
                val stream = streams[emitted % streams.size]
                meta[0] = stream.index.toLong()
                meta[1] = (emitted / streams.size) * 40_000L
                meta[2] = 40_000L
                meta[3] = 1L
                meta[4] = 0L
                emitted++
                return 64
            }

            override fun copy(out: ByteArray): Int {
                out.fill(0x2A, 0, 64)
                return 64
            }

            override fun seek(timeUs: Long, bytePosition: Long): Boolean = true
            override fun close() = Unit
        }
        return FfmpegExtractor({ reader }, { _, _ -> if (probeMatches) demuxer else null })
    }

    private fun playerFactory(createCount: AtomicInteger, createFallback: () -> Extractor): ExtractorsFactory =
        FfmpegExtractors(
            delegate = CuelessMatroskaSeek(
                MatroskaWebVtt(DefaultExtractorsFactory()),
            ),
            available = { true },
            create = {
                createCount.incrementAndGet()
                createFallback()
            },
        )

    private val ffmpegBinary: File? =
        listOf("/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/opt/homebrew/bin/ffmpeg")
            .map(::File)
            .firstOrNull { it.canExecute() }

    private fun makeClip(extension: String, vararg args: String, audioInput: Boolean = true): ByteArray {
        assumeTrue("ffmpeg is not installed", ffmpegBinary != null)
        val out = File.createTempFile("legacy-", ".$extension")
        try {
            val inputs = mutableListOf(
                ffmpegBinary!!.path, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "testsrc2=size=160x120:rate=25:duration=2",
            )
            if (audioInput) {
                inputs += listOf("-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2")
            }
            val process = ProcessBuilder(inputs + args.toList() + out.path).start()
            assumeTrue("ffmpeg could not encode .$extension", process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0)
            return out.readBytes()
        } finally {
            out.delete()
        }
    }

    @Test
    fun aviWithDroppedCinepakVideoFallsBackOnceToFfmpegExtractor() {
        val avi = makeClip("avi", "-c:v", "cinepak", "-c:a", "libmp3lame", "-b:a", "64k")
        val fallbackReads = AtomicInteger(0)
        val factory = FfmpegExtractors(
            delegate = DefaultExtractorsFactory(),
            available = { true },
            create = {
                // createExtractors() appends one trailing FfmpegExtractor; a fallback creates a second one.
                fallbackReads.incrementAndGet()
                fakeFfmpegExtractor(
                    demuxer = "avi",
                    streams = listOf(
                        StreamInfo(0, StreamInfo.TYPE_VIDEO, "cinepak", "cinepak", null, width = 160, height = 120),
                        StreamInfo(1, StreamInfo.TYPE_AUDIO, "mp3", "mp3", "eng", sampleRate = 48000, channels = 2),
                    ),
                )
            },
        )
        val out = extractAll(factory, avi)
        assertEquals("endTracks called once on real output", 1, out.endTracksCount)
        assertEquals("1 trailing instance + 1 fallback handover", 2, fallbackReads.get())
        val mimes = out.formats.values.mapNotNull { it.sampleMimeType }.toSet()
        assertTrue("expected FFmpeg cinepak + mp3, got $mimes", "video/x-ffmpeg-cinepak" in mimes && MimeTypes.AUDIO_MPEG in mimes)
    }

    @Test
    fun flvWithUnsupportedSorensonVideoFallsBackOnceToFfmpegExtractor() {
        val flv = makeClip("flv", "-c:v", "flv", "-b:v", "200k", "-c:a", "libmp3lame", "-ar", "44100", "-b:a", "64k")
        val created = AtomicInteger(0)
        val factory = playerFactory(created) {
            fakeFfmpegExtractor(
                demuxer = "flv",
                streams = listOf(
                    StreamInfo(0, StreamInfo.TYPE_VIDEO, "flv", "flv1", null, width = 160, height = 120),
                    StreamInfo(1, StreamInfo.TYPE_AUDIO, "mp3", "mp3", null, sampleRate = 44100, channels = 2),
                ),
            )
        }
        val out = extractAll(factory, flv)
        assertEquals(1, out.endTracksCount)
        assertEquals("1 trailing + 1 fallback", 2, created.get())
        val mimes = out.formats.values.mapNotNull { it.sampleMimeType }.toSet()
        assertTrue("expected FFmpeg flv + mp3, got $mimes", "video/x-ffmpeg-flv" in mimes && MimeTypes.AUDIO_MPEG in mimes)
    }

    @Test
    fun matroskaWithDroppedLegacyVideoFallsBackOnceToFfmpegExtractor() {
        val mkv = makeClip("mkv", "-c:v", "cinepak", "-c:a", "aac", "-b:a", "64k")
        val created = AtomicInteger(0)
        val factory = playerFactory(created) {
            fakeFfmpegExtractor(
                demuxer = "matroska",
                streams = listOf(
                    StreamInfo(0, StreamInfo.TYPE_VIDEO, "cinepak", "cinepak", null, width = 160, height = 120),
                    StreamInfo(1, StreamInfo.TYPE_AUDIO, "aac", "aac", "eng", sampleRate = 48000, channels = 2),
                ),
            )
        }
        val out = extractAll(factory, mkv)
        assertEquals(1, out.endTracksCount)
        assertEquals("1 trailing + 1 fallback", 2, created.get())
        val mimes = out.formats.values.mapNotNull { it.sampleMimeType }.toSet()
        assertTrue("expected FFmpeg cinepak + aac, got $mimes", "video/x-ffmpeg-cinepak" in mimes)
    }

    @Test
    fun mpegPsVobWithDroppedDvdLpcmAudioFallsBackOnceToFfmpegExtractor() {
        val vob = makeClip("vob", "-f", "vob", "-c:v", "mpeg2video", "-b:v", "500k", "-c:a", "pcm_dvd")
        val created = AtomicInteger(0)
        val factory = playerFactory(created) {
            fakeFfmpegExtractor(
                demuxer = "mpeg",
                streams = listOf(
                    StreamInfo(0, StreamInfo.TYPE_VIDEO, "mpeg2video", "mpeg2video", null, width = 160, height = 120),
                    StreamInfo(1, StreamInfo.TYPE_AUDIO, "pcm_dvd", "pcm_dvd", "eng", sampleRate = 48000, channels = 2, bitsPerCodedSample = 16),
                ),
            )
        }
        val out = extractAll(factory, vob)
        assertEquals(1, out.endTracksCount)
        assertEquals("1 trailing + 1 fallback", 2, created.get())
        val mimes = out.formats.values.mapNotNull { it.sampleMimeType }.toSet()
        assertTrue(
            "expected mpeg2 + FFmpeg pcm_dvd, got $mimes",
            MimeTypes.VIDEO_MPEG2 in mimes && "audio/x-ffmpeg-pcm_dvd" in mimes,
        )
    }

    @Test
    fun trueAudioOnlyContainerDoesNotLoopWhenFfmpegAlsoFindsNoVideo() {
        assumeTrue("ffmpeg is not installed", ffmpegBinary != null)
        val outFile = File.createTempFile("audio-only-", ".mkv")
        val audioInMkv = try {
            val process = ProcessBuilder(
                ffmpegBinary!!.path, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2",
                "-c:a", "aac", "-b:a", "64k", outFile.path,
            ).start()
            assumeTrue("ffmpeg failed", process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0)
            outFile.readBytes()
        } finally {
            outFile.delete()
        }

        // Case 1: FfmpegExtractor claims the file and also publishes audio-only -> single handover, zero loop.
        val created = AtomicInteger(0)
        val factory = playerFactory(created) {
            fakeFfmpegExtractor(
                demuxer = "matroska",
                streams = listOf(
                    StreamInfo(0, StreamInfo.TYPE_AUDIO, "aac", "aac", "eng", sampleRate = 48000, channels = 2),
                ),
            )
        }
        val out = extractAll(factory, audioInMkv, Uri.parse("file:///storage/mislabelled.mkv"))
        assertEquals("1 trailing + 1 single fallback, never loops", 2, created.get())
        assertEquals(1, out.endTracksCount)
        assertEquals(listOf(C.TRACK_TYPE_AUDIO), out.trackTypes.values.toList())

        // Case 2: FfmpegExtractor probe declines the container -> restores Media3's staged audio track cleanly.
        val declinedCreated = AtomicInteger(0)
        val declinedFactory = playerFactory(declinedCreated) {
            fakeFfmpegExtractor(demuxer = "matroska", streams = emptyList(), probeMatches = false)
        }
        val restored = extractAll(declinedFactory, audioInMkv, Uri.parse("file:///storage/mislabelled.mkv"))
        assertEquals(2, declinedCreated.get())
        assertEquals(1, restored.endTracksCount)
        assertTrue("restored Media3 audio samples", (restored.sampleCounts.values.sum()) > 0)

        // Case 3: Known audio-only item (.mka / audio/*) never even triggers video-missing fallback.
        val audioUriCreated = AtomicInteger(0)
        val audioUriFactory = playerFactory(audioUriCreated) {
            fail("fallback must not run on known audio-only URI")
            fakeFfmpegExtractor("matroska", emptyList())
        }
        // Only the 1 trailing extractor at createExtractors() time: we use a lazy supplier check.
        val fallbackSniffed = AtomicInteger(0)
        val strictAudioFactory = FfmpegExtractors(
            delegate = DefaultExtractorsFactory(),
            available = { true },
            create = {
                object : Extractor by fakeFfmpegExtractor("matroska", emptyList(), probeMatches = false) {
                    override fun sniff(input: ExtractorInput): Boolean {
                        fallbackSniffed.incrementAndGet()
                        return false
                    }
                }
            },
        )
        val audioOut = extractAll(
            strictAudioFactory,
            audioInMkv,
            uri = Uri.parse("file:///storage/music.mka"),
            headers = mapOf("Content-Type" to listOf("audio/x-matroska")),
        )
        assertEquals("MatroskaExtractor took .mka without fallback sniff", 0, fallbackSniffed.get())
        assertEquals(listOf(C.TRACK_TYPE_AUDIO), audioOut.trackTypes.values.toList())
        assertEquals(0, audioUriCreated.get())
    }

    @Test
    fun normalSupportedVideosStayOnMedia3BuiltInExtractors() {
        val clips = listOf(
            "mkv" to makeClip("mkv", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-b:a", "64k"),
            "avi" to makeClip("avi", "-c:v", "mpeg4", "-vtag", "XVID", "-b:v", "200k", "-c:a", "libmp3lame", "-b:a", "64k"),
            "flv" to makeClip("flv", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-b:a", "64k"),
            "vob" to makeClip("vob", "-f", "vob", "-c:v", "mpeg2video", "-b:v", "600k", "-c:a", "ac3", "-b:a", "128k"),
        )
        for ((ext, bytes) in clips) {
            val fallbackSniffed = AtomicInteger(0)
            val factory = FfmpegExtractors(
                delegate = CuelessMatroskaSeek(MatroskaWebVtt(DefaultExtractorsFactory())),
                available = { true },
                create = {
                    object : Extractor by fakeFfmpegExtractor(ext, emptyList()) {
                        override fun sniff(input: ExtractorInput): Boolean {
                            fallbackSniffed.incrementAndGet()
                            return true
                        }
                    }
                },
            )
            val out = extractAll(factory, bytes) { recorded ->
                recorded.formats.size >= 2 && recorded.sampleCounts.values.sum() >= 10
            }
            assertEquals("$ext should stay on Media3 without sniffing FFmpeg", 0, fallbackSniffed.get())
            assertTrue("$ext published video track", out.trackTypes.values.contains(C.TRACK_TYPE_VIDEO))
            assertTrue("$ext published audio track", out.trackTypes.values.contains(C.TRACK_TYPE_AUDIO))
            assertTrue(
                "$ext container was not rewritten to x-ffmpeg",
                out.formats.values.none { FfmpegFormats.demuxerOf(it.containerMimeType) != null },
            )
        }
    }

    @Test
    fun playerActivityTrackRetryRulesRetryOnceForVideoItemsAndNeverLoop() {
        fun tracksOf(vararg formats: Format): Tracks {
            val groups = formats.map { format ->
                val type = when {
                    MimeTypes.isVideo(format.sampleMimeType) || format.sampleMimeType?.startsWith(FfmpegFormats.VIDEO_PREFIX) == true -> C.TRACK_TYPE_VIDEO
                    MimeTypes.isAudio(format.sampleMimeType) || format.sampleMimeType?.startsWith(FfmpegFormats.AUDIO_PREFIX) == true -> C.TRACK_TYPE_AUDIO
                    else -> C.TRACK_TYPE_UNKNOWN
                }
                Tracks.Group(
                    TrackGroup(format),
                    false,
                    intArrayOf(C.FORMAT_HANDLED),
                    booleanArrayOf(true),
                ).also { assertEquals(type, it.type) }
            }
            return Tracks(groups)
        }

        val audioOnlyTrack = tracksOf(
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setContainerMimeType(MimeTypes.VIDEO_MP4).build(),
        )
        val ffmpegAudioOnlyTrack = tracksOf(
            Format.Builder()
                .setSampleMimeType("audio/x-ffmpeg-wmav2")
                .setContainerMimeType(FfmpegFormats.CONTAINER_PREFIX + "asf")
                .build(),
        )
        val vobWithoutAudio = tracksOf(
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_MPEG2).setContainerMimeType("video/mp2p").build(),
        )
        val normalVideo = tracksOf(
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setContainerMimeType(MimeTypes.VIDEO_MATROSKA).build(),
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setContainerMimeType(MimeTypes.VIDEO_MATROSKA).build(),
        )

        // Video item whose built-in extractor dropped video -> retries once.
        assertTrue(PlayerActivity.shouldRetryWithFfmpegExtractor(audioOnlyTrack, "video/mp4", "clip.mp4", alreadyRetried = false))
        // Once retried -> never retries again (no infinite loop on audio-in-.mp4/.mkv).
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(audioOnlyTrack, "video/mp4", "clip.mp4", alreadyRetried = true))
        // Tracks already produced by FfmpegExtractor -> never retries again.
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(ffmpegAudioOnlyTrack, "video/x-ms-wmv", "clip.wmv", alreadyRetried = false))
        // VOB whose PsExtractor dropped DVD LPCM audio -> retries once.
        assertTrue(PlayerActivity.shouldRetryWithFfmpegExtractor(vobWithoutAudio, "application/octet-stream", "disc.vob", alreadyRetried = false))
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(vobWithoutAudio, "application/octet-stream", "disc.vob", alreadyRetried = true))
        // Normal video -> untouched.
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(normalVideo, "video/x-matroska", "film.mkv", alreadyRetried = false))
        // Known audio-only items -> untouched.
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(audioOnlyTrack, "audio/mp4", "song.m4a", alreadyRetried = false))
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(audioOnlyTrack, "", "song.mp3", alreadyRetried = false))
        assertFalse(PlayerActivity.shouldRetryWithFfmpegExtractor(audioOnlyTrack, "application/octet-stream", "album.mka", alreadyRetried = false))

        // Forced FFmpeg-first URI puts FfmpegExtractor at index 0 while preserving query/path.
        val original = Uri.parse("tdfile://42?type=video%2Fx-msvideo&save=1")
        val retryUri = PlayerActivity.withFfmpegExtractorFirst(original)
        assertEquals("42", retryUri.authority)
        assertEquals("video/x-msvideo", retryUri.getQueryParameter("type"))
        assertTrue(FfmpegExtractors.isFfmpegFirstUri(retryUri))
        val extractors = FfmpegExtractors(DefaultExtractorsFactory(), available = { true }) {
            fakeFfmpegExtractor("avi", emptyList())
        }.createExtractors(retryUri, emptyMap())
        assertTrue("FFmpeg extractor is placed first on retry URI", extractors.first() is FfmpegExtractor)
    }
}
