package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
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
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import com.tmplayer.player.demux.FfmpegExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

/**
 * Matroska files broken the ways TMP-CM73 and TMP-WFUE were: no TimecodeScale before the first
 * time value, and an index (Cues) that is cut off or points at a cut place. The files are built
 * here, one MP3 track and a block per Cluster.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MatroskaRepairTest {

    private fun id(id: Long): ByteArray {
        val bytes = (3 downTo 0).map { (id shr (8 * it)).toByte() }
        return bytes.dropWhile { it == 0.toByte() }.toByteArray()
    }

    /** An element with a size of 8 bytes, so a size never changes where later elements start. */
    private fun element(id: Long, vararg content: ByteArray): ByteArray {
        val body = content.fold(ByteArray(0)) { a, b -> a + b }
        val size = ByteArray(8) { ((body.size.toLong() shr (8 * (7 - it))) and 0xFF).toByte() }
        size[0] = 1
        return id(id) + size + body
    }

    private fun uint(id: Long, value: Long) = element(id, ByteArray(8) { (value shr (8 * (7 - it))).toByte() })
    private fun text(id: Long, value: String) = element(id, value.toByteArray())

    private val header = element(0x1A45DFA3, text(0x4282, "matroska"))
    private fun info(scale: Long?) = element(
        0x1549A966,
        *listOfNotNull(scale?.let { uint(0x2AD7B1, it) }, element(0x4489, floatBytes(5000f))).toTypedArray(),
    )

    private fun floatBytes(value: Float): ByteArray {
        val bits = value.toRawBits()
        return ByteArray(4) { (bits shr (8 * (3 - it))).toByte() }
    }

    private val tracks = element(
        0x1654AE6B,
        element(
            0xAE,
            uint(0xD7, 1),
            uint(0x73C5, 1),
            uint(0x83, 2),
            text(0x86, "A_MPEG/L3"),
            element(0xE1, element(0xB5, floatBytes(44100f)), uint(0x9F, 2)),
        ),
    )

    private fun payload(n: Int) = ByteArray(200) { (n * 31 + it).toByte() }

    private fun cluster(n: Int) = element(
        0x1F43B675,
        uint(0xE7, n * 1000L),
        element(0xA3, byteArrayOf(0x81.toByte(), 0, 0, 0x80.toByte()) + payload(n)),
    )

    private val clusters = (0 until 5).map(::cluster)

    private fun seekHead(cuesAt: Long) = element(
        0x114D9B74,
        element(0x4DBB, element(0x53AB, id(0x1C53BB6B)), uint(0x53AC, cuesAt)),
    )

    private class File(val bytes: ByteArray, val cuesAt: Int)

    /** SeekHead, Info, Tracks, Clusters, then Cues: the layout ffmpeg and mkvmerge write. */
    private fun withCues(info: ByteArray?): File {
        val head = listOfNotNull(info, tracks)
        val before = seekHead(0).size + head.sumOf { it.size }
        val clusterAt = clusters.runningFold(before) { at, c -> at + c.size }
        val cuesAt = clusterAt.last()
        val cues = element(
            0x1C53BB6B,
            *(0 until 5).map { n ->
                element(0xBB, uint(0xB3, n * 1000L), element(0xB7, uint(0xF7, 1), uint(0xF1, clusterAt[n].toLong())))
            }.toTypedArray(),
        )
        val body = listOf(seekHead(cuesAt.toLong())) + head + clusters + cues
        val segment = element(0x18538067, *body.toTypedArray())
        val bytes = header + segment
        return File(bytes, header.size + 12 + cuesAt)
    }

    private fun plain(vararg parts: ByteArray) = header + element(0x18538067, *parts)

    private class Sample(val timeUs: Long, val bytes: ByteArray)

    private class Output : ExtractorOutput {
        val samples = mutableListOf<Sample>()
        val seekMaps = mutableListOf<SeekMap>()
        var ended = false
        override fun track(id: Int, type: Int): TrackOutput = Track()
        override fun endTracks() {
            ended = true
        }
        override fun seekMap(seekMap: SeekMap) {
            seekMaps += seekMap
        }

        private inner class Track : TrackOutput {
            private val pending = ByteArrayOutputStream()
            override fun format(format: Format) = Unit
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val bytes = ByteArray(length)
                val got = input.read(bytes, 0, length)
                if (got == C.RESULT_END_OF_INPUT) {
                    if (!allowEndOfInput) throw java.io.EOFException()
                    return got
                }
                pending.write(bytes, 0, got)
                return got
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                val bytes = ByteArray(length)
                data.readBytes(bytes, 0, length)
                pending.write(bytes)
            }
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                val all = pending.toByteArray()
                val end = all.size - offset
                samples += Sample(timeUs, all.copyOfRange(end - size, end))
                pending.reset()
                pending.write(all, end, offset)
            }
        }
    }

    private fun appChain(): ExtractorsFactory =
        CuelessMatroskaSeek(FfmpegExtractors(MatroskaWebVtt(DefaultExtractorsFactory()), available = { false }))

    private fun matroska(factory: ExtractorsFactory): Extractor =
        factory.createExtractors().single { it.underlyingImplementation is MatroskaExtractor }

    /** Reads [file] to its end the way Media3's loader does, following every jump. */
    private fun extract(file: ByteArray, factory: ExtractorsFactory = appChain(), output: Output = Output()): Output {
        val extractor = matroska(factory)
        extractor.init(output)
        val holder = PositionHolder()
        var position = 0L
        var opens = 0
        while (opens++ < 100) {
            val source = ByteArrayDataSource(file)
            val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).setPosition(position).build())
            val input = DefaultExtractorInput(source, position, position + length)
            if (position == 0L) {
                if (!extractor.sniff(input)) return output
                input.resetPeekPosition()
            }
            var reads = 0
            while (true) {
                if (reads++ > 100_000) fail("the extractor kept reading")
                when (extractor.read(input, holder)) {
                    Extractor.RESULT_SEEK -> {
                        position = holder.position
                        break
                    }
                    Extractor.RESULT_END_OF_INPUT -> return output
                }
            }
            source.close()
        }
        fail("the extractor kept jumping")
        error("unreachable")
    }

    private fun assertSamples(output: Output, times: List<Long>) {
        assertEquals(times, output.samples.map { it.timeUs })
        output.samples.forEachIndexed { n, sample -> assertEquals(payload(n).toList(), sample.bytes.toList()) }
    }

    private val milliseconds = listOf(0L, 1_000_000L, 2_000_000L, 3_000_000L, 4_000_000L)

    @Test
    fun `a Cluster before any Info is read at millisecond times`() {
        val output = extract(plain(tracks, *clusters.toTypedArray()))
        assertSamples(output, milliseconds)
    }

    @Test
    fun `an index without a time scale is read at millisecond times`() {
        val output = extract(withCues(info = null).bytes)
        assertSamples(output, milliseconds)
        // No Info, so no duration to seek by.
        assertFalse(output.seekMaps.single().isSeekable)
    }

    @Test
    fun `an Info with another scale is left alone`() {
        val file = withCues(info(scale = 100_000)).bytes
        assertSamples(extract(file), milliseconds.map { it / 10 })
    }

    @Test
    fun `an Info after the first Cluster keeps the timeline it started on`() {
        val output = extract(plain(tracks, clusters[0], clusters[1], info(1_000_000), clusters[2], clusters[3], clusters[4]))
        assertSamples(output, milliseconds)
        // A late Info with another scale must not make the clock jump.
        val other = extract(plain(tracks, clusters[0], clusters[1], info(100_000), clusters[2], clusters[3], clusters[4]))
        assertSamples(other, milliseconds)
    }

    @Test
    fun `a healthy file comes out as Media3 alone reads it`() {
        for (file in listOf(withCues(info(1_000_000)).bytes, plain(info(1_000_000), tracks, *clusters.toTypedArray()))) {
            val ours = extract(file)
            val media3 = extract(file, DefaultExtractorsFactory())
            assertEquals(media3.samples.map { it.timeUs to it.bytes.toList() }, ours.samples.map { it.timeUs to it.bytes.toList() })
            // With an index the seek points are Media3's own. Without one the app estimates.
            if (media3.seekMaps.single().isSeekable) {
                for (timeUs in milliseconds) {
                    assertEquals(
                        media3.seekMaps.single().getSeekPoints(timeUs).first.position,
                        ours.seekMaps.single().getSeekPoints(timeUs).first.position,
                    )
                }
            }
        }
    }

    @Test
    fun `a cut index plays from the start`() {
        val file = withCues(info(1_000_000))
        val whole = file.bytes.size
        // Nothing of the index, its first byte, part of its ID, half of it, all but the last byte.
        for (length in listOf(file.cuesAt, file.cuesAt + 1, file.cuesAt + 3, (file.cuesAt + whole) / 2, whole - 1)) {
            val output = extract(file.bytes.copyOf(length))
            assertEquals("cut at $length", milliseconds, output.samples.map { it.timeUs })
            assertNotNull("cut at $length", output.seekMaps.singleOrNull())
        }
    }

    @Test
    fun `an index cut near its start leaves no few points to seek by`() {
        val file = withCues(info(1_000_000))
        // Past two of its five points.
        val output = extract(file.bytes.copyOf(file.cuesAt + (file.bytes.size - file.cuesAt) / 2))
        val map = output.seekMaps.single()
        // The estimate answers with the time asked for, a partial index with its last point's.
        assertTrue(map.isSeekable)
        assertEquals(4_000_000L, map.getSeekPoints(4_000_000).first.timeUs)
    }

    @Test
    fun `an index past the end of the file plays what is there`() {
        val file = withCues(info(1_000_000))
        val (output, end) = extractUntilEnd(file.bytes.copyOf(file.cuesAt - 50), appChain())
        // The last Cluster is cut, so the read ends on it as before.
        assertEquals(java.io.EOFException::class.java, end)
        assertEquals(milliseconds.dropLast(1), output.samples.map { it.timeUs })
    }

    private fun extractUntilEnd(file: ByteArray, factory: ExtractorsFactory): Pair<Output, Class<out Throwable>?> {
        val output = Output()
        return try {
            extract(file, factory, output)
            output to null
        } catch (e: Exception) {
            output to e.javaClass
        }
    }

    @Test
    fun `a file cut inside a Cluster ends as before`() {
        val file = plain(info(1_000_000), tracks, *clusters.toTypedArray())
        for (cut in listOf(1, 50, 150)) {
            val bytes = file.copyOf(file.size - cut)
            val ours = extractUntilEnd(bytes, appChain())
            val media3 = extractUntilEnd(bytes, DefaultExtractorsFactory())
            assertEquals(media3.second, ours.second)
            assertEquals(media3.first.samples.map { it.timeUs }, ours.first.samples.map { it.timeUs })
        }
    }

    @Test
    fun `garbage and random cuts never loop and fail no worse`() {
        val random = Random(1228)
        val files = listOf(withCues(info(1_000_000)).bytes, withCues(info = null).bytes)
        val inputs = buildList {
            for (file in files) {
                repeat(150) { add(file.copyOf(random.nextInt(1, file.size))) }
                repeat(150) {
                    val bytes = file.copyOf()
                    repeat(random.nextInt(1, 6)) { bytes[random.nextInt(header.size, bytes.size)] = random.nextInt(256).toByte() }
                    add(if (random.nextBoolean()) bytes else bytes.copyOf(random.nextInt(header.size, bytes.size)))
                }
            }
            repeat(50) { add(header + random.nextBytes(random.nextInt(1, 2048))) }
        }
        for ((n, bytes) in inputs.withIndex()) {
            val ours = extractUntilEnd(bytes, appChain()).second ?: continue
            if (ParserException::class.java.isAssignableFrom(ours) || IOException::class.java.isAssignableFrom(ours)) continue
            // Media3's own failure on the same bytes: with its jump to the index, or without it, as
            // when the app gives an index up and reads on.
            val linear = DefaultExtractorsFactory().setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            val media3 = listOf(DefaultExtractorsFactory(), linear).map { extractUntilEnd(bytes, it).second }
            assertTrue("input $n: ours $ours, Media3 $media3", ours in media3)
        }
        assertFalse(inputs.isEmpty())
    }
}
