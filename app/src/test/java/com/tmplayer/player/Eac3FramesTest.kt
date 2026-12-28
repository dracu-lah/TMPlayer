package com.tmplayer.player

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import com.tmplayer.cast.AudioFrames
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** E-AC3 samples that hold more than one Dolby frame are handed on one frame a sample. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Eac3FramesTest {

    private class Sample(val timeUs: Long, val flags: Int, val data: ByteArray, val offset: Int)

    /** Keeps the bytes as a sample queue does, and cuts each sample by its size and offset. */
    private class Recorder : TrackOutput {
        val bytes = ByteArrayOutputStream()
        val samples = mutableListOf<Sample>()
        override fun format(format: Format) = Unit
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val buffer = ByteArray(length)
            val read = input.read(buffer, 0, length)
            if (read > 0) bytes.write(buffer, 0, read)
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val buffer = ByteArray(length)
            data.readBytes(buffer, 0, length)
            bytes.write(buffer)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val all = bytes.toByteArray()
            samples += Sample(timeUs, flags, all.copyOfRange(all.size - offset - size, all.size - offset), offset)
        }
    }

    private class Output(val recorder: Recorder) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = recorder
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
    }

    /** The output an extractor inside [Eac3Frames] is given, over [recorder]. */
    private fun track(recorder: Recorder, mime: String = MimeTypes.AUDIO_E_AC3, type: Int = C.TRACK_TYPE_AUDIO): TrackOutput {
        var inside: ExtractorOutput? = null
        val inner = object : Extractor {
            override fun sniff(input: ExtractorInput) = true
            override fun init(output: ExtractorOutput) {
                inside = output
            }
            override fun read(input: ExtractorInput, seekPosition: PositionHolder) = Extractor.RESULT_END_OF_INPUT
            override fun seek(position: Long, timeUs: Long) = Unit
            override fun release() = Unit
        }
        Eac3Frames(ExtractorsFactory { arrayOf<Extractor>(inner) }).createExtractors().single().init(Output(recorder))
        return inside!!.track(1, type).also { it.format(Format.Builder().setSampleMimeType(mime).build()) }
    }

    private fun TrackOutput.bytes(data: ByteArray) = sampleData(ParsableByteArray(data), data.size)

    private fun TrackOutput.done(size: Int, timeUs: Long = 0, offset: Int = 0, flags: Int = C.BUFFER_FLAG_KEY_FRAME) =
        sampleMetadata(timeUs, flags, size, offset, null)

    private fun send(sample: ByteArray, mime: String = MimeTypes.AUDIO_E_AC3, flags: Int = C.BUFFER_FLAG_KEY_FRAME): List<Sample> {
        val recorder = Recorder()
        val track = track(recorder, mime)
        track.bytes(sample)
        track.done(sample.size, flags = flags)
        return recorder.samples
    }

    private fun assertWhole(sample: ByteArray, mime: String = MimeTypes.AUDIO_E_AC3, flags: Int = C.BUFFER_FLAG_KEY_FRAME) {
        val out = send(sample, mime, flags)
        assertEquals(1, out.size)
        assertEquals(0L, out[0].timeUs)
        assertEquals(flags, out[0].flags)
        assertEquals(0, out[0].offset)
        assertArrayEquals(sample, out[0].data)
    }

    /** A syncframe's header and filler: [blocks] of 1, 2, 3 or 6. */
    private fun frame(blocks: Int, size: Int = 64, strmtyp: Int = 0, substream: Int = 0, fscod: Int = 0, bsid: Int = 16, fill: Int = 0x55): ByteArray {
        val frmsiz = size / 2 - 1
        val code = intArrayOf(1, 2, 3, 6).indexOf(blocks)
        return ByteArray(size) { fill.toByte() }.also {
            it[0] = 0x0B
            it[1] = 0x77
            it[2] = ((strmtyp shl 6) or (substream shl 3) or (frmsiz shr 8)).toByte()
            it[3] = (frmsiz and 0xFF).toByte()
            it[4] = ((fscod shl 6) or (code shl 4) or (7 shl 1) or 1).toByte()
            it[5] = (bsid shl 3).toByte()
        }
    }

    @Test
    fun `two frames of three blocks are two samples 16 ms apart`() {
        val first = frame(3, 64, fill = 1)
        val second = frame(3, 80, fill = 2)
        val out = send(first + second)
        assertEquals(listOf(0L, 16_000L), out.map { it.timeUs })
        assertArrayEquals(first, out[0].data)
        assertArrayEquals(second, out[1].data)
        assertEquals(listOf(80, 0), out.map { it.offset })
        assertTrue(out.all { it.flags == C.BUFFER_FLAG_KEY_FRAME })
    }

    @Test
    fun `the last sample flag stays on the last part only`() {
        val out = send(frame(3) + frame(3), flags = C.BUFFER_FLAG_KEY_FRAME or C.BUFFER_FLAG_LAST_SAMPLE)
        assertEquals(C.BUFFER_FLAG_KEY_FRAME, out[0].flags)
        assertEquals(C.BUFFER_FLAG_KEY_FRAME or C.BUFFER_FLAG_LAST_SAMPLE, out[1].flags)
    }

    @Test
    fun `one block frames do not drift over a thousand samples, past the scratch buffer's end`() {
        val recorder = Recorder()
        val track = track(recorder)
        val sample = (1..6).map { frame(1, 64, fill = it) }.reduce(ByteArray::plus)
        repeat(1000) { i ->
            track.bytes(sample)
            track.done(sample.size, timeUs = i * 32_000L)
        }
        assertEquals(6000, recorder.samples.size)
        val step = listOf(0L, 5_333L, 10_666L, 16_000L, 21_333L, 26_666L)
        recorder.samples.chunked(6).forEachIndexed { i, parts ->
            assertEquals(step.map { i * 32_000L + it }, parts.map { it.timeUs })
            assertArrayEquals(sample, parts.map { it.data }.reduce(ByteArray::plus))
        }
    }

    @Test
    fun `a sample read in pieces, with bytes of the next one already written, splits the same`() {
        val first = frame(3, 64, fill = 1)
        val second = frame(3, 64, fill = 2)
        val sample = first + second
        val next = frame(6, 100, fill = 3)
        val recorder = Recorder()
        val track = track(recorder)
        val source = ByteArrayInputStream(sample)
        val reader = DataReader { buffer, offset, length -> source.read(buffer, offset, minOf(length, 7)) }
        var sent = 0
        while (sent < 50) sent += track.sampleData(reader, 50 - sent, false)
        track.bytes(sample.copyOfRange(50, sample.size))
        track.bytes(next)
        track.done(sample.size, timeUs = 1_000, offset = next.size)
        track.done(next.size, timeUs = 33_000)
        assertEquals(listOf(1_000L, 17_000L, 33_000L), recorder.samples.map { it.timeUs })
        assertArrayEquals(first, recorder.samples[0].data)
        assertArrayEquals(second, recorder.samples[1].data)
        assertArrayEquals(next, recorder.samples[2].data)
        assertEquals(listOf(164, 100, 0), recorder.samples.map { it.offset })
    }

    @Test
    fun `a dependent frame and a second programme stay with their independent frame`() {
        val surround = frame(6, 64) + frame(6, 64, strmtyp = 1)
        assertWhole(surround)
        assertWhole(surround, MimeTypes.AUDIO_E_AC3_JOC)
        assertWhole(frame(6) + frame(6, substream = 1))
        val unit = frame(3, 64) + frame(3, 80, strmtyp = 1) + frame(3, 40, substream = 1)
        val out = send(unit + unit)
        assertEquals(listOf(0L, 16_000L), out.map { it.timeUs })
        out.forEach { assertArrayEquals(unit, it.data) }
    }

    @Test
    fun `what is one frame, not E-AC3, encrypted or not understood goes on whole`() {
        assertWhole(frame(6))
        assertWhole(frame(6, fscod = 3))
        val packed = frame(3) + frame(3)
        assertWhole(packed, MimeTypes.AUDIO_AC3)
        assertWhole(packed, MimeTypes.AUDIO_AAC)
        assertWhole(packed, flags = C.BUFFER_FLAG_KEY_FRAME or C.BUFFER_FLAG_ENCRYPTED)
        assertWhole(packed, flags = C.BUFFER_FLAG_KEY_FRAME or C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA)
        assertWhole(frame(6, bsid = 8) + frame(6, bsid = 8))
        assertWhole(frame(3, strmtyp = 3) + frame(3))
        assertWhole(frame(3) + frame(3, strmtyp = 3))
        assertWhole(frame(3, strmtyp = 1) + frame(3) + frame(3))
        assertWhole(frame(3, substream = 1) + frame(3) + frame(3))
        // fscod 3 with fscod2 3: no sample rate.
        assertWhole(frame(1, fscod = 3).also { it[4] = 0xF0.toByte() }.let { it + it })
        assertWhole(frame(3) + frame(3, fscod = 1))
    }

    @Test
    fun `garbage goes on whole and never throws`() {
        val random = Random(7)
        assertWhole(ByteArray(0))
        assertWhole(byteArrayOf(0x0B, 0x77, 0, 1, 0))
        assertWhole(frame(3) + byteArrayOf(0x0B, 0x77, 0, 1, 0))
        assertWhole(frame(3) + frame(3).copyOf(60))
        assertWhole(frame(3) + frame(3) + byteArrayOf(0))
        // A length too short to hold its own header.
        assertWhole(frame(3) + frame(3).also { it[3] = 0 })
        // Larger than any run of Dolby frames.
        assertWhole((1..40).map { frame(1, 4096) }.reduce(ByteArray::plus))
        // More frames than a sample is ever made of.
        assertWhole((1..100).map { frame(1) }.reduce(ByteArray::plus))
        repeat(2000) {
            val bytes = random.nextBytes(random.nextInt(0, 300))
            if (bytes.size > 1) {
                bytes[0] = 0x0B
                bytes[1] = 0x77
            }
            assertArrayEquals(bytes, send(bytes).map { it.data }.reduce(ByteArray::plus))
        }
    }

    @Test
    fun `sizes that reach before what was written go on as they were`() {
        var seen: Pair<Int, Int>? = null
        val inner = object : TrackOutput by Recorder() {
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                seen = size to offset
            }
        }
        val track = Eac3Frames.split(inner)
        track.format(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).build())
        for (odd in listOf(500 to 0, 10 to 500, -1 to 0, 10 to -1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            track.done(odd.first, offset = odd.second)
            assertEquals(odd, seen)
        }
    }

    @Test
    fun `a video track is not touched`() {
        val recorder = Recorder()
        assertTrue(track(recorder, type = C.TRACK_TYPE_VIDEO) === recorder)
    }

    @Test
    fun `an ffmpeg file with two frames a sample comes out of Media3 one frame a sample`() {
        val file = javaClass.getResourceAsStream("/eac3/two-frames.mp4")!!.readBytes()
        val plain = read(file, ExtractorsFactory { arrayOf<Extractor>(mp4()) })
        val split = read(file, Eac3Frames(ExtractorsFactory { arrayOf<Extractor>(mp4()) }))
        // The file is what the reporter's is: 32 ms a sample, two frames of 3 blocks in each.
        assertEquals(32_000L, plain[1].timeUs - plain[0].timeUs)
        assertEquals(plain.size * 2, split.size)
        assertArrayEquals(plain.map { it.data }.reduce(ByteArray::plus), split.map { it.data }.reduce(ByteArray::plus))
        split.zipWithNext { a, b ->
            val header = AudioFrames.eac3Header(a.data)!!
            assertEquals(a.data.size, header.frameBytes)
            assertEquals(header.blocks * 256 * 1_000_000L / header.sampleRate, b.timeUs - a.timeUs)
        }
    }

    private fun mp4() = Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED)

    private fun read(file: ByteArray, factory: ExtractorsFactory): List<Sample> {
        val recorder = Recorder()
        val extractor = factory.createExtractors().single()
        extractor.init(Output(recorder))
        val holder = PositionHolder()
        var position = 0L
        repeat(1000) {
            val stream = ByteArrayInputStream(file, position.toInt(), file.size - position.toInt())
            val input = DefaultExtractorInput({ b, o, l -> stream.read(b, o, l) }, position, file.size.toLong())
            var result = Extractor.RESULT_CONTINUE
            while (result == Extractor.RESULT_CONTINUE) result = extractor.read(input, holder)
            if (result == Extractor.RESULT_END_OF_INPUT) return recorder.samples
            position = holder.position
        }
        error("the file was never read to its end")
    }

    @Test
    fun `sound clock jumps are logged in milliseconds, the first and every fiftieth`() {
        val jumps = SoundClockJumps()
        val jump = AudioSink.UnexpectedDiscontinuityException(2_208_000, 2_000_000)
        val lines = (1..100).mapNotNull { jumps.line(jump) }
        assertEquals(
            listOf("Sound clock jump: +208 ms (1)", "Sound clock jump: +208 ms (50)", "Sound clock jump: +208 ms (100)"),
            lines,
        )
        assertEquals("Sound clock jump: -5 ms (1)", SoundClockJumps().line(AudioSink.UnexpectedDiscontinuityException(0, 5_000)))
        assertNull(jumps.line(RuntimeException("another sink error")))
    }
}
