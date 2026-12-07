package com.tmplayer.player.demux

import android.net.Uri
import androidx.media3.common.C
import com.tmplayer.player.CuelessMatroskaSeek
import com.tmplayer.player.MkvCuelessSeek
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.ts.PsExtractor
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [FfmpegExtractor]'s hand-over between the demux thread and Media3's loading thread, with a fake
 * reader that asks for bytes the way libavformat does (a header, the index at the end of the file,
 * then the packets, and an index seek): the bytes it gets are the right ones, a read elsewhere is a
 * reopen at that byte (RESULT_SEEK), a seek drops the packets from before it, the whole file is
 * never read to open or seek, a refused file is a ParserException, and release ends the thread.
 * libavformat itself is tested on the host by scripts/media3ext/bench/run-demux-tests.sh.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FfmpegExtractorTest {

    private val size = 1_000_000
    private val file = ByteArray(size) { (it % 251).toByte() }
    private val headerSize = 4096L
    private val indexSize = 2000
    private val durationUs = 10_000_000L
    private val packetSize = 1000

    /** Reads like libavformat's ASF demuxer: header, the index at the end, then packets in order. */
    private inner class FakeReader(
        private val refuse: Boolean = false,
        private val garbage: Boolean = false,
        /** A demuxer that cannot go back to the start: reads fail after such a seek until it is opened again. */
        private val stuckOnRestart: Boolean = false,
        /** The same, and opening again does not help. */
        private val stuckForever: Boolean = false,
    ) : ContainerReader {
        lateinit var io: ReaderIo
        var position = 0L
        var wrongBytes = 0
        var closed = false
        var seeks = 0
        var opened = 0
        private var stuck = false
        private var packet = 0

        private fun readFully(length: Int): Boolean {
            var left = length
            while (left > 0) {
                val n = io.read(minOf(left, io.buffer.size))
                if (n <= 0) return false
                for (i in 0 until n) if (io.buffer[i] != ((position + i) % 251).toByte()) wrongBytes++
                position += n
                left -= n
            }
            return true
        }

        private fun seekTo(at: Long) {
            position = io.seek(at)
        }

        override fun open(format: String, io: ReaderIo, size: Long): ContainerInfo? {
            this.io = io
            opened++
            position = 0
            stuck = stuckForever && opened > 1 && stuck
            packet = 0
            if (!readFully(headerSize.toInt())) return null
            if (refuse) return null
            seekTo(size - indexSize)
            if (!readFully(indexSize)) return null
            seekTo(headerSize)
            val times = LongArray(5) { it * 2_000_000L }
            val positions = LongArray(5) { headerSize + it * ((size - indexSize - headerSize) / 5) }
            return ContainerInfo(
                format = format, formatLongName = null, durationUs = durationUs, dataStart = headerSize,
                seekable = true, mainStream = 0,
                streams = listOf(
                    StreamInfo(0, StreamInfo.TYPE_VIDEO, "wmv2", "wmv2", null, width = 320, height = 240, codecTag = 0x32564D57),
                    StreamInfo(1, StreamInfo.TYPE_AUDIO, "wmav2", "wmav2", "eng", sampleRate = 44100, channels = 2, blockAlign = 743, extraData = byteArrayOf(0, 0, 1, 0, 0, 0)),
                    StreamInfo(2, StreamInfo.TYPE_OTHER, null, "bin_data", null),
                ),
                indexTimesUs = times, indexPositions = positions,
            )
        }

        private fun timeAt(at: Long) = (at - headerSize) * durationUs / (size - indexSize - headerSize)

        override fun read(meta: LongArray): Int {
            if (stuck) return -3
            if (position + packetSize > size - indexSize) return ReaderIo.END
            val at = position
            if (!readFully(packetSize)) return ReaderIo.END
            val stream = if (garbage) listOf(0, 1, 7, -3, 2)[packet % 5] else packet % 2
            meta[0] = stream.toLong()
            meta[1] = if (garbage && packet % 7 == 0) Long.MIN_VALUE else timeAt(at)
            meta[2] = 0
            meta[3] = if (stream == 0 && packet % 20 == 0) 1 else 0
            meta[4] = at
            packet++
            return if (garbage && packet % 11 == 0) 0 else packetSize
        }

        override fun copy(out: ByteArray): Int {
            out.fill(1, 0, packetSize)
            return packetSize
        }

        override fun seek(timeUs: Long, bytePosition: Long): Boolean {
            seeks++
            if ((stuckOnRestart || stuckForever) && timeUs <= 0) stuck = true
            val index = (timeUs / 2_000_000L).toInt().coerceIn(0, 4)
            seekTo(headerSize + index * ((size - indexSize - headerSize) / 5))
            packet = 0
            return true
        }

        override fun close() {
            closed = true
        }
    }

    private class Sample(val track: Int, val timeUs: Long, val key: Boolean)

    private class Output : ExtractorOutput {
        var seekMap: SeekMap? = null
        val samples = mutableListOf<Sample>()
        val formats = mutableMapOf<Int, Format>()
        var ended = false
        override fun track(id: Int, type: Int): TrackOutput = Track(id)
        override fun endTracks() {
            ended = true
        }
        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }

        private inner class Track(private val id: Int) : TrackOutput {
            override fun format(format: Format) {
                formats[id] = format
            }
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int = error("not used")
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                samples += Sample(id, timeUs, flags and C.BUFFER_FLAG_KEY_FRAME != 0)
            }
        }
    }

    private var opens = 0
    private var bytesRead = 0L

    /** Media3's loader: reads from [from], reopening at every RESULT_SEEK, until [enough]. */
    private fun load(extractor: Extractor, from: Long, enough: () -> Boolean): Int {
        var position = from
        val holder = PositionHolder()
        for (open in 0 until 200) {
            opens++
            val source = ByteArrayDataSource(file)
            val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).setPosition(position).build())
            val input = DefaultExtractorInput(source, position, position + length)
            try {
                var reads = 0
                while (true) {
                    if (++reads > 100_000) fail("no progress")
                    val result = extractor.read(input, holder)
                    if (result == Extractor.RESULT_SEEK) {
                        bytesRead += input.position - position
                        position = holder.position
                        break
                    }
                    if (result == Extractor.RESULT_END_OF_INPUT || enough()) {
                        bytesRead += input.position - position
                        return result
                    }
                }
            } finally {
                source.close()
            }
        }
        fail("too many reopens")
        return -1
    }

    private fun extractor(reader: FakeReader, probe: String? = "asf") = FfmpegExtractor({ reader }, { _, _ -> probe })

    private fun sniffed(extractor: FfmpegExtractor): Boolean {
        val source = ByteArrayDataSource(file)
        val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).build())
        return extractor.sniff(DefaultExtractorInput(source, 0, length)).also { source.close() }
    }

    @Test
    fun opensReadsAndPublishesTracksWithTheIndex() {
        val reader = FakeReader()
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 40 }
        assertEquals("bytes handed to the reader are the file's own at that place", 0, reader.wrongBytes)
        assertTrue(output.ended)
        assertEquals("asf", extractor.demuxer)
        // The data stream is left out, the picture and the sound are named by their decoders.
        assertEquals(setOf(0, 1), output.formats.keys)
        assertEquals("video/x-ffmpeg-wmv2", output.formats[0]!!.sampleMimeType)
        assertEquals("audio/x-ffmpeg-wmav2", output.formats[1]!!.sampleMimeType)
        assertEquals("video/x-ffmpeg-container-asf", output.formats[0]!!.containerMimeType)
        assertNotNull(output.seekMap)
        val map = output.seekMap!!
        assertTrue(map.isSeekable)
        assertEquals(durationUs, map.durationUs)
        val points = map.getSeekPoints(5_000_000L)
        assertEquals(4_000_000L, points.first.timeUs)
        assertEquals(6_000_000L, points.second.timeUs)
        // Header, the tail (the index) and back: three opens, a small part of the file.
        assertTrue("opens $opens", opens <= 4)
        assertTrue("read $bytesRead bytes to open", bytesRead < size / 10)
        // Sound is a key frame always.
        assertTrue(output.samples.filter { it.track == 1 }.all { it.key })
        extractor.release()
    }

    @Test
    fun aSeekReopensAtTheIndexAndDropsTheOldPackets() {
        val reader = FakeReader()
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 10 }
        val map = output.seekMap!!
        val point = map.getSeekPoints(6_500_000L).first
        output.samples.clear()
        opens = 0
        bytesRead = 0
        extractor.seek(point.position, point.timeUs)
        load(extractor, point.position) { output.samples.size >= 20 }
        assertEquals(1, reader.seeks)
        assertEquals(0, reader.wrongBytes)
        val first = output.samples.first()
        assertTrue("first sample after the seek at ${first.timeUs}", first.timeUs in 5_900_000L..6_200_000L)
        assertTrue("read $bytesRead bytes to seek", bytesRead < 64 * 1024)
        assertTrue("opens $opens", opens <= 2)
        extractor.release()
    }

    @Test
    fun theEndIsTheEndOfInputAndASeekBackPlaysAgain() {
        val reader = FakeReader()
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        assertEquals(Extractor.RESULT_END_OF_INPUT, load(extractor, 0) { false })
        assertTrue(output.samples.size > 900)
        output.samples.clear()
        extractor.seek(headerSize, 0)
        load(extractor, headerSize) { output.samples.size >= 5 }
        assertEquals(0L, output.samples.first().timeUs)
        extractor.release()
    }

    @Test
    fun aDemuxerThatCannotRewindIsOpenedAgainForASeekToTheStart() {
        val reader = FakeReader(stuckOnRestart = true)
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 10 }
        assertEquals(1, reader.opened)
        output.samples.clear()
        extractor.seek(headerSize, 0)
        load(extractor, headerSize) { output.samples.size >= 5 }
        assertEquals("the file is opened once more", 2, reader.opened)
        assertEquals(0, reader.wrongBytes)
        assertEquals(0L, output.samples.first().timeUs)
        // A seek elsewhere never opens it again.
        extractor.seek(headerSize, 4_000_000L)
        output.samples.clear()
        load(extractor, headerSize) { output.samples.size >= 5 }
        assertEquals(2, reader.opened)
        extractor.release()
    }

    @Test
    fun aFileThatFailsAfterBeingOpenedAgainEndsInsteadOfLooping() {
        val reader = FakeReader(stuckForever = true)
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 10 }
        extractor.seek(headerSize, 0)
        assertEquals(Extractor.RESULT_END_OF_INPUT, load(extractor, headerSize) { false })
        assertEquals("one more open, no more", 2, reader.opened)
        extractor.release()
    }

    @Test
    fun aVivoFileIsShownAsUnseekable() {
        val vivo = FakeReader()
        val extractor = extractor(vivo, probe = "vivo")
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 3 }
        assertFalse(output.seekMap!!.isSeekable)
        extractor.release()
        val asf = FakeReader()
        val other = extractor(asf, probe = "asf")
        assertTrue(sniffed(other))
        val out2 = Output()
        other.init(out2)
        load(other, 0) { out2.samples.size >= 3 }
        assertTrue(out2.seekMap!!.isSeekable)
        other.release()
    }

    @Test
    fun aRefusedFileIsAParserException() {
        val reader = FakeReader(refuse = true)
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        extractor.init(Output())
        try {
            load(extractor, 0) { false }
            fail("no exception")
        } catch (expected: ParserException) {
        }
        extractor.release()
        waitFor { reader.closed }
    }

    @Test
    fun aFileTheProbeDoesNotKnowIsNotSniffed() {
        assertFalse(sniffed(extractor(FakeReader(), probe = null)))
        assertFalse(sniffed(FfmpegExtractor({ FakeReader() }, { _, _ -> error("native failure") })))
    }

    @Test
    fun outOfRangeStreamsEmptyPacketsAndMissingTimesAreSkipped() {
        val reader = FakeReader(garbage = true)
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 50 }
        assertTrue(output.samples.all { it.track == 0 || it.track == 1 })
        assertTrue(output.samples.all { it.timeUs >= 0 })
        extractor.release()
    }

    @Test
    fun releaseEndsTheDemuxThread() {
        val reader = FakeReader()
        val extractor = extractor(reader)
        assertTrue(sniffed(extractor))
        val output = Output()
        extractor.init(output)
        load(extractor, 0) { output.samples.size >= 3 }
        extractor.release()
        waitFor { reader.closed }
        waitFor { Thread.getAllStackTraces().keys.none { it.name == "TMPlayer demux" && it.isAlive } }
    }

    private fun waitFor(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            if (System.currentTimeMillis() > until) fail("timed out")
            Thread.sleep(10)
        }
    }

    // Merged in from CuelessMatroskaSeekTest (tests moved unchanged).
    // Media3's own Matroska extractor, wrapped by [CuelessMatroskaSeek], reading MKVs ffmpeg wrote:
    // one without Cues gets a seek map that seeks, and a seek lands on a keyframe near the time
    // asked for with the sound beside it; one with Cues keeps Media3's own seek map. The files are
    // made by ffmpeg when it is on the machine, and the tests are skipped when it is not.

    private class SampleCuelessMatroskaSeek(val track: Int, val timeUs: Long, val key: Boolean)

    private class OutputCuelessMatroskaSeek : ExtractorOutput {
        var seekMap: SeekMap? = null
        val samples = mutableListOf<SampleCuelessMatroskaSeek>()
        val types = mutableMapOf<Int, Int>()
        override fun track(id: Int, type: Int): TrackOutput {
            types[id] = type
            return Track(id)
        }
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }

        private inner class Track(private val id: Int) : TrackOutput {
            private val scratch = ByteArray(64 * 1024)
            override fun format(format: Format) = Unit
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val got = input.read(scratch, 0, minOf(length, scratch.size))
                if (got == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw java.io.EOFException()
                return got
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                samples += SampleCuelessMatroskaSeek(id, timeUs, flags and C.BUFFER_FLAG_KEY_FRAME != 0)
            }
        }
    }

    /** How many times the reader opened the file at a new place (each one a Telegram request). */
    private var opensCuelessMatroskaSeek = 0

    /** Reads [file] from [from] the way Media3's loader does, following every jump, until [enough]. */
    private fun read(extractor: Extractor, file: ByteArray, from: Long, enough: () -> Boolean) {
        var position = from
        val holder = PositionHolder()
        while (true) {
            opensCuelessMatroskaSeek++
            val source = ByteArrayDataSource(file)
            val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).setPosition(position).build())
            val input = DefaultExtractorInput(source, position, position + length)
            while (true) {
                when (extractor.read(input, holder)) {
                    Extractor.RESULT_SEEK -> {
                        position = holder.position
                        break
                    }
                    Extractor.RESULT_END_OF_INPUT -> return
                    else -> if (enough()) return
                }
            }
            source.close()
        }
    }

    private class Opened(val extractor: Extractor, val output: OutputCuelessMatroskaSeek)

    private fun open(file: ByteArray, hintUs: Long = C.TIME_UNSET): Opened {
        val factory = CuelessMatroskaSeek(DefaultExtractorsFactory(), durationHintUs = { hintUs })
        val extractor = factory.createExtractors().single { it.underlyingImplementation is MatroskaExtractor }
        val output = OutputCuelessMatroskaSeek()
        extractor.init(output)
        read(extractor, file, 0) { output.seekMap != null && output.samples.isNotEmpty() }
        assertNotNull("no seek map", output.seekMap)
        return Opened(extractor, output)
    }

    /** Seeks to [targetUs] the way the player does and returns the first samples after it. */
    private fun seek(opened: Opened, file: ByteArray, targetUs: Long): List<SampleCuelessMatroskaSeek> {
        val point = opened.output.seekMap!!.getSeekPoints(targetUs).first
        opened.output.samples.clear()
        opened.extractor.seek(point.position, targetUs)
        read(opened.extractor, file, point.position) { opened.output.samples.size >= 120 }
        return opened.output.samples.toList()
    }

    /**
     * The seek's sound starts near the target, and its picture too, on a keyframe when
     * [clustersAtKeyframes]; else (ffmpeg writing to a pipe cuts Clusters by size, not at
     * keyframes) its first keyframe is still within a GOP (2 s here) of the target.
     */
    private fun assertLandsNear(opened: Opened, file: ByteArray, targetUs: Long, video: Boolean = true, clustersAtKeyframes: Boolean = true) {
        val samples = seek(opened, file, targetUs)
        val label = "seek to ${targetUs / 1000} ms"
        val audioTrack = opened.output.types.entries.first { it.value == C.TRACK_TYPE_AUDIO }.key
        val firstAudio = samples.first { it.track == audioTrack }
        assertTrue("$label: sound from ${firstAudio.timeUs / 1000} ms", firstAudio.timeUs in targetUs - 6_000_000..targetUs + 1_000_000)
        if (video) {
            val videoTrack = opened.output.types.entries.first { it.value == C.TRACK_TYPE_VIDEO }.key
            val firstVideo = samples.first { it.track == videoTrack }
            assertTrue("$label: picture from ${firstVideo.timeUs / 1000} ms", firstVideo.timeUs in targetUs - 6_000_000..targetUs + 1_000_000)
            if (clustersAtKeyframes) assertTrue("$label: picture starts on a keyframe", firstVideo.key)
            val key = samples.firstOrNull { it.track == videoTrack && it.key }
            assertNotNull("$label: no keyframe", key)
            assertTrue("$label: first keyframe at ${key!!.timeUs / 1000} ms", key.timeUs in targetUs - 6_000_000..targetUs + 3_000_000)
        }
    }

    // ---- the files ---------------------------------------------------------------------------------

    private val ffmpeg = listOf("/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/opt/homebrew/bin/ffmpeg").map(::File).firstOrNull { it.canExecute() }

    private fun ffmpeg(vararg args: String, toPipe: Boolean): ByteArray {
        assumeTrue("ffmpeg is not installed", ffmpeg != null)
        val out = File.createTempFile("mkv", ".mkv")
        try {
            val command = listOf(ffmpeg!!.path, "-y", "-hide_banner", "-loglevel", "error") + args +
                if (toPipe) listOf("-f", "matroska", "pipe:1") else listOf("-f", "matroska", out.path)
            // "-loglevel error" keeps its error stream too short to fill a pipe nobody reads.
            val builder = ProcessBuilder(command)
            if (toPipe) builder.redirectOutput(out)
            val process = builder.start()
            assumeTrue("ffmpeg did not finish", process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0)
            return out.readBytes()
        } finally {
            out.delete()
        }
    }

    private val videoArgs = arrayOf(
        "-f", "lavfi", "-i", "testsrc2=size=160x90:rate=25:duration=$SECONDS",
        "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=22050:duration=$SECONDS",
        "-c:v", "libx264", "-preset", "veryfast", "-g", "50", "-crf", "30", "-c:a", "aac", "-b:a", "24k", "-shortest",
    )

    private fun indexOf(bytes: ByteArray, pattern: ByteArray, from: Int = 0): Int =
        (from..bytes.size - pattern.size).firstOrNull { i -> pattern.indices.all { bytes[i + it] == pattern[it] } } ?: -1

    /**
     * [file] with its Cues turned into a Void of the same length and its SeekHead's entry for them
     * pointed at Tags: a file with a Duration and no Cues, as cam rips come.
     */
    private fun withoutCues(file: ByteArray): ByteArray {
        val bytes = file.copyOf()
        fun vint(at: Int): Pair<Long, Int> {
            val first = bytes[at].toInt() and 0xFF
            var length = 1
            while (first and (0x80 shr (length - 1)) == 0) length++
            var value = (first and (0xFF shr length)).toLong()
            for (k in 1 until length) value = (value shl 8) or (bytes[at + k].toLong() and 0xFF)
            return value to length
        }
        val cuesId = byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)
        val segment = indexOf(bytes, byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67))
        val segmentData = segment + 4 + vint(segment + 4).second
        val seekEntry = indexOf(bytes, byteArrayOf(0x53, 0xAB.toByte(), 0x84.toByte()) + cuesId)
        assertTrue(seekEntry > 0)
        byteArrayOf(0x12, 0x54, 0xC3.toByte(), 0x67).copyInto(bytes, seekEntry + 3)
        // SeekPosition, right after: where the Cues are, counted from the Segment's data.
        val position = seekEntry + 7
        assertEquals(0x53, bytes[position].toInt())
        assertEquals(0xAC, bytes[position + 1].toInt() and 0xFF)
        val (positionSize, positionSizeLength) = vint(position + 2)
        var offset = 0L
        for (k in 0 until positionSize.toInt()) offset = (offset shl 8) or (bytes[position + 2 + positionSizeLength + k].toLong() and 0xFF)
        val cues = (segmentData + offset).toInt()
        assertTrue(cuesId.indices.all { bytes[cues + it] == cuesId[it] })
        val (size, sizeLength) = vint(cues + 4)
        val total = 4 + sizeLength + size
        assertTrue(total >= 9)
        bytes[cues] = 0xEC.toByte()
        val voidSize = total - 9
        bytes[cues + 1] = 0x01
        for (k in 0 until 7) bytes[cues + 2 + k] = (voidSize shr (8 * (6 - k))).toByte()
        return bytes
    }

    // ---- the tests ---------------------------------------------------------------------------------

    @Test
    fun aFileWithoutCuesSeeks() {
        val file = withoutCues(ffmpeg(*videoArgs, toPipe = false))
        val opened = open(file)
        val map = opened.output.seekMap!!
        assertTrue("seekable", map.isSeekable)
        assertEquals(SECONDS * 1_000_000.0, map.durationUs.toDouble(), 100_000.0)
        for (target in listOf(SECONDS / 2, SECONDS * 9 / 10, 1, 0, SECONDS / 4, SECONDS - 2, SECONDS * 3 / 4).map { it * 1_000_000L + 370_000L }) {
            opensCuelessMatroskaSeek = 0
            assertLandsNear(opened, file, target)
            assertTrue("${opensCuelessMatroskaSeek} opens for one seek", opensCuelessMatroskaSeek <= MkvCuelessSeek.MAX_STEPS + 1)
        }
    }

    @Test
    fun ffmpegPipeOutputSeeksWithTelegramsDuration() {
        val file = ffmpeg(*videoArgs, toPipe = true)
        // No Duration and no Cues: without a duration from Telegram nothing changes.
        assertFalse(open(file).output.seekMap!!.isSeekable)
        val opened = open(file, hintUs = SECONDS * 1_000_000L)
        assertTrue(opened.output.seekMap!!.isSeekable)
        assertEquals(SECONDS * 1_000_000L, opened.output.seekMap!!.durationUs)
        for (target in listOf(SECONDS / 2, SECONDS * 9 / 10, 3).map { it * 1_000_000L }) {
            assertLandsNear(opened, file, target, clustersAtKeyframes = false)
        }
    }

    @Test
    fun audioOnlyWithoutCuesSeeks() {
        val file = ffmpeg(
            "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=22050:duration=$SECONDS", "-c:a", "aac", "-b:a", "32k",
            toPipe = true,
        )
        val opened = open(file, hintUs = SECONDS * 1_000_000L)
        assertTrue(opened.output.seekMap!!.isSeekable)
        for (target in listOf(SECONDS / 2, SECONDS * 9 / 10).map { it * 1_000_000L }) assertLandsNear(opened, file, target, video = false)
    }

    @Test
    fun aFileWithCuesKeepsMediasOwnSeekMap() {
        val file = ffmpeg(*videoArgs, toPipe = false)
        val wrapped = open(file).output.seekMap!!
        val plain = MatroskaExtractor().let { extractor ->
            val output = OutputCuelessMatroskaSeek()
            extractor.init(output)
            read(extractor, file, 0) { output.seekMap != null && output.samples.isNotEmpty() }
            output.seekMap!!
        }
        assertEquals(plain.javaClass, wrapped.javaClass)
        for (t in listOf(0L, 30_000_000L, 61_000_000L, 110_000_000L)) {
            assertEquals(plain.getSeekPoints(t).first, wrapped.getSeekPoints(t).first)
        }
    }

    private companion object {
        const val SECONDS = 120
    }

    // Merged in from ContainerCoverageTest (tests moved unchanged).
    // Which files reach [FfmpegExtractor]: the ones none of Media3's own extractors sniffs. An MPEG-2
    // program stream (VOB) stays with Media3's PsExtractor, which reads its MPEG-2 picture and AC-3
    // sound and seeks; ASF/WMV, RealMedia, an MPEG-1 system stream and an Ogg with Theora are sniffed by
    // none of them, so the FFmpeg extractor takes them, and [FfmpegExtractors] adds it after the rest
    // (only where the native reader is there). The files are made by ffmpeg when it is on the machine,
    // and the tests are skipped when it is not.

    private fun make(extension: String, vararg args: String): ByteArray {
        assumeTrue("ffmpeg is not installed", ffmpeg != null)
        val out = File.createTempFile("clip", ".$extension")
        try {
            val command = listOf(ffmpeg!!.path, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "testsrc2=size=160x120:rate=25:duration=4",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=4") + args + out.path
            val process = ProcessBuilder(command).start()
            assumeTrue("ffmpeg did not finish", process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0)
            return out.readBytes()
        } finally {
            out.delete()
        }
    }

    private fun input(file: ByteArray, position: Long = 0): DefaultExtractorInput {
        val source = ByteArrayDataSource(file)
        val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).setPosition(position).build())
        return DefaultExtractorInput(source, position, position + length)
    }

    /** The first of Media3's extractors that sniffs [file], the way BundledExtractorsAdapter asks them. */
    private fun claimedBy(file: ByteArray): Extractor? {
        for (extractor in DefaultExtractorsFactory().createExtractors()) {
            val input = input(file)
            val sniffed = try {
                extractor.sniff(input)
            } catch (_: java.io.EOFException) {
                false
            }
            if (sniffed) return extractor
        }
        return null
    }

    private class OutputContainerCoverage : ExtractorOutput {
        val formats = mutableMapOf<Int, Format>()
        val types = mutableMapOf<Int, Int>()
        val samples = mutableMapOf<Int, Int>()
        var seekMap: SeekMap? = null
        override fun track(id: Int, type: Int): TrackOutput {
            types[id] = type
            return object : TrackOutput {
                override fun format(format: Format) {
                    formats[id] = format
                }
                override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                    val scratch = ByteArray(length)
                    return input.read(scratch, 0, length)
                }
                override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
                override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                    samples[id] = (samples[id] ?: 0) + 1
                }
            }
        }
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    @Test
    fun aVobStaysWithMedia3sPsExtractorAndPlaysPictureAndSound() {
        val vob = make("vob", "-f", "vob", "-c:v", "mpeg2video", "-g", "12", "-b:v", "800k", "-c:a", "ac3", "-b:a", "128k")
        val extractor = claimedBy(vob)
        assertTrue("claimed by ${extractor?.javaClass?.simpleName}", extractor?.underlyingImplementation is PsExtractor)
        val output = OutputContainerCoverage()
        extractor!!.init(output)
        // Media3's loader: a RESULT_SEEK (PsExtractor reads the end for the duration) reopens there.
        var input = input(vob)
        val holder = PositionHolder()
        var reads = 0
        while (reads++ < 200_000) {
            val result = extractor.read(input, holder)
            if (result == Extractor.RESULT_END_OF_INPUT) break
            if (result == Extractor.RESULT_SEEK) input = input(vob, holder.position)
        }
        val mimes = output.formats.values.map { it.sampleMimeType }.toSet()
        assertTrue("tracks $mimes", "video/mpeg2" in mimes && "audio/ac3" in mimes)
        assertTrue("samples ${output.samples}", output.samples.values.all { it > 10 })
        assertTrue("seekable", output.seekMap?.isSeekable == true)
    }

    @Test
    fun filesMedia3CannotReadAreSniffedByNoneOfItsExtractors() {
        val files = mapOf(
            "asf" to make("wmv", "-c:v", "wmv2", "-c:a", "wmav2", "-b:a", "64k"),
            "rm" to make("rm", "-c:v", "rv20", "-c:a", "ac3"),
            "mpeg1" to make("mpg", "-f", "mpeg", "-c:v", "mpeg1video", "-c:a", "mp2"),
            "ogg" to make("ogv", "-c:v", "libtheora", "-c:a", "libvorbis"),
        )
        for ((name, bytes) in files) {
            assertNull("$name is claimed by ${claimedBy(bytes)?.javaClass?.simpleName}", claimedBy(bytes))
        }
    }

    @Test
    fun theFfmpegExtractorComesLastAndOnlyWithTheNativeReader() {
        val media3 = DefaultExtractorsFactory().createExtractors().size
        val with = FfmpegExtractors(DefaultExtractorsFactory(), available = { true }).createExtractors()
        assertEquals(media3 + 1, with.size)
        assertTrue(with.last() is FfmpegExtractor)
        assertEquals(media3, FfmpegExtractors(DefaultExtractorsFactory(), available = { false }).createExtractors().size)
        // On the JVM there is no native library: the real check says so instead of throwing.
        assertEquals(false, FfmpegDemuxNative.available())
    }
}
