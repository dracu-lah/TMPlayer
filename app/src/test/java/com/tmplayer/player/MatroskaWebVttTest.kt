package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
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
import androidx.media3.extractor.text.CueDecoder
import com.tmplayer.player.demux.FfmpegExtractors
import org.junit.Assert.assertEquals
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
 * HX95: an MKV whose WebVTT track ffmpeg wrote (`ffmpeg -i v.mp4 -i s.vtt -c:s webvtt out.mkv`,
 * codec id `D_WEBVTT/SUBTITLES`) reaches the player with its subtitle track, through the same
 * chain of extractor factories as PlayerActivity. The fixture `mkv/webvtt-ffmpeg.mkv` is that
 * file made small (ffmpeg 7.1, 5 s of 16x16 H.264 at 1 fps, `-bitexact`, subtitles in language
 * und), 1629 bytes: cues 0.5 to 2.0 s "Hello first cue" and 3.0 to 4.5 s "Second <b>cue</b>".
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MatroskaWebVttTest {

    private val fixture: ByteArray =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("mkv/webvtt-ffmpeg.mkv")) { "fixture missing" }.use { it.readBytes() }

    private class Sample(val timeUs: Long, val bytes: ByteArray)

    private class Output : ExtractorOutput {
        val types = mutableMapOf<Int, Int>()
        val formats = mutableMapOf<Int, Format>()
        val samples = mutableMapOf<Int, MutableList<Sample>>()
        override fun track(id: Int, type: Int): TrackOutput {
            types[id] = type
            return Track(id)
        }
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit

        private inner class Track(private val id: Int) : TrackOutput {
            private val pending = ByteArrayOutputStream()
            override fun format(format: Format) {
                formats[id] = format
            }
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
                samples.getOrPut(id) { mutableListOf() } += Sample(timeUs, all.copyOfRange(end - size, end))
                pending.reset()
                pending.write(all, end, offset)
            }
        }
    }

    /** The factories PlayerActivity builds around Media3's, without the Dolby Vision one (it needs a Context). */
    private fun appChain(media3: DefaultExtractorsFactory = DefaultExtractorsFactory()): ExtractorsFactory =
        CuelessMatroskaSeek(FfmpegExtractors(MatroskaWebVtt(media3), available = { false }))

    private fun matroska(factory: ExtractorsFactory): Extractor =
        factory.createExtractors().single { it.underlyingImplementation is MatroskaExtractor }

    /** Reads [file] to its end the way Media3's loader does, following every jump. */
    private fun extract(extractor: Extractor, file: ByteArray): Output {
        val output = Output()
        extractor.init(output)
        val holder = PositionHolder()
        var position = 0L
        var opens = 0
        while (opens++ < 100) {
            val source = ByteArrayDataSource(file)
            val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).setPosition(position).build())
            val input = DefaultExtractorInput(source, position, position + length)
            if (position == 0L) {
                assertTrue("not taken as Matroska", extractor.sniff(input))
                input.resetPeekPosition()
            }
            while (true) {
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

    private fun textTracks(output: Output) = output.types.filterValues { it == C.TRACK_TYPE_TEXT }.keys

    @Test
    fun `an ffmpeg WebVTT track in an MKV is listed and its cues read`() {
        val output = extract(matroska(appChain()), fixture)
        val text = textTracks(output).single()
        val format = output.formats.getValue(text)
        // Parsed while extracting, as the player does: cues, made from WebVTT.
        assertEquals(MimeTypes.APPLICATION_MEDIA3_CUES, format.sampleMimeType)
        assertEquals(MimeTypes.TEXT_VTT, format.codecs)
        assertEquals("und", format.language)
        val cues = output.samples.getValue(text).map { CueDecoder().decode(it.timeUs, it.bytes, 0, it.bytes.size) }
        assertEquals(listOf("Hello first cue", "Second cue"), cues.map { c -> c.cues.joinToString("\n") { it.text.toString() } })
        assertEquals(listOf(500_000L, 3_000_000L), cues.map { it.startTimeUs })
        assertEquals(listOf(1_500_000L, 1_500_000L), cues.map { it.durationUs })
    }

    @Test
    fun `Media3 alone drops the track, the cause of HX95`() {
        // When this fails, Media3 reads D_WEBVTT itself and MatroskaWebVtt can go.
        val output = extract(matroska(DefaultExtractorsFactory()), fixture)
        assertTrue(textTracks(output).isEmpty())
    }

    @Test
    fun `the settings DefaultMediaSourceFactory makes reach the swapped extractor`() {
        val factory = appChain()
        @Suppress("DEPRECATION")
        factory.experimentalSetTextTrackTranscodingEnabled(false)
        val output = extract(matroska(factory), fixture)
        val text = textTracks(output).single()
        assertEquals(MimeTypes.TEXT_VTT, output.formats.getValue(text).sampleMimeType)
        // Raw, each sample is a WebVTT file of one cue, timed from the sample's own time.
        val samples = output.samples.getValue(text)
        assertEquals(
            listOf(
                "WEBVTT\n\n00:00:00.000 --> 00:00:01.500\nHello first cue",
                "WEBVTT\n\n00:00:00.000 --> 00:00:01.500\nSecond <b>cue</b>",
            ),
            samples.map { String(it.bytes) },
        )
        assertEquals(listOf(500_000L, 3_000_000L), samples.map { it.timeUs })
    }

    @Test
    fun `captions are read too, metadata is not`() {
        fun withCodec(id: String): ByteArray {
            val from = "D_WEBVTT/SUBTITLES".toByteArray()
            val at = indexOf(fixture, from)
            assertTrue(at >= 0)
            val to = id.toByteArray().copyOf(from.size) // zero padded, as Matroska allows
            return fixture.copyOf().also { to.copyInto(it, at) }
        }
        assertEquals(1, textTracks(extract(matroska(appChain()), withCodec("D_WEBVTT/CAPTIONS"))).size)
        val metadata = extract(matroska(appChain()), withCodec("D_WEBVTT/METADATA"))
        assertTrue(textTracks(metadata).isEmpty())
        assertEquals(listOf(C.TRACK_TYPE_VIDEO), metadata.types.values.toList())
    }

    @Test
    fun `codec ids other than the WebM WebVTT ones pass unchanged`() {
        assertEquals("S_TEXT/WEBVTT", WebVttMatroskaExtractor.codecId("D_WEBVTT/SUBTITLES"))
        assertEquals("S_TEXT/WEBVTT", WebVttMatroskaExtractor.codecId("D_WEBVTT/CAPTIONS"))
        for (id in listOf("", "D_WEBVTT/DESCRIPTIONS", "D_WEBVTT/METADATA", "d_webvtt/subtitles", "D_WEBVTT/SUBTITLES ", "S_TEXT/UTF8", "S_TEXT/ASS", "S_HDMV/PGS", "V_MPEG4/ISO/AVC", "x".repeat(100_000), "\u0000￿")) {
            assertEquals(id, WebVttMatroskaExtractor.codecId(id))
        }
    }

    /** How reading [bytes] to its end with [extractor] ends: null when it ends well, else the exception's class. */
    private fun outcome(extractor: Extractor, bytes: ByteArray): Class<out Throwable>? {
        extractor.init(Output())
        val source = ByteArrayDataSource(bytes)
        val length = source.open(DataSpec.Builder().setUri(Uri.parse("tdfile://1")).build())
        val input = DefaultExtractorInput(source, 0, length)
        return try {
            if (!extractor.sniff(input)) return null
            input.resetPeekPosition()
            val holder = PositionHolder()
            var reads = 0
            // A jump ends the run: this is about how reading fails, not where it goes.
            while (reads++ < 10_000 && extractor.read(input, holder) == Extractor.RESULT_CONTINUE) Unit
            null
        } catch (e: Exception) {
            e.javaClass
        }
    }

    @Test
    fun `garbage and cut short files fail no worse than with Media3 alone`() {
        val random = Random(95)
        val inputs = buildList {
            for (cut in 1 until fixture.size) add(fixture.copyOf(cut))
            repeat(50) { add(random.nextBytes(random.nextInt(1, 4096))) }
            // The fixture with a few random bytes changed after its EBML header.
            repeat(300) {
                val bytes = fixture.copyOf()
                repeat(random.nextInt(1, 8)) { bytes[random.nextInt(40, bytes.size)] = random.nextInt(256).toByte() }
                add(bytes)
            }
        }
        for ((n, bytes) in inputs.withIndex()) {
            val ours = outcome(matroska(appChain()), bytes) ?: continue
            if (ParserException::class.java.isAssignableFrom(ours) || IOException::class.java.isAssignableFrom(ours)) continue
            // Anything else (Media3 throws IllegalStateException on some broken EBML) must be
            // Media3's own failure on the same bytes, not one the WebVTT rebuilding added.
            assertEquals("input $n", outcome(matroska(DefaultExtractorsFactory()), bytes), ours)
        }
    }

    private val prefix = "WEBVTT\n\n00:00:00.000 --> 00:00:01.500\n"

    private fun cue(block: String) = String(MatroskaWebVtt.webmCue((prefix + block).toByteArray()))

    @Test
    fun `a WebM cue's id and settings lines go where WebVTT has them`() {
        assertEquals(prefix + "Hello", cue("\n\nHello"))
        assertEquals("WEBVTT\n\nintro\n00:00:00.000 --> 00:00:01.500 line:10% align:start\nTwo\nlines", cue("intro\nline:10% align:start\nTwo\nlines"))
        assertEquals("WEBVTT\n\n00:00:00.000 --> 00:00:01.500 line:0\nCRLF", cue("\r\nline:0\r\nCRLF"))
        // Text with an arrow of its own is still text; an id holding one is dropped.
        assertEquals(prefix + "a --> b", cue("\n\na --> b"))
        assertEquals(prefix + "t", cue("x --> y\n\nt"))
        assertEquals(prefix, cue("\n\n"))
        assertEquals("WEBVTT\n\nü\n00:00:00.000 --> 00:00:01.500\nÄ", cue("ü\n\nÄ"))
    }

    @Test
    fun `a cue not laid out the WebM way is left as it came`() {
        for (block in listOf("", "Hello", "one line\n", "x".repeat(70_000))) {
            val sample = (prefix + block).toByteArray()
            assertTrue(block.take(20), MatroskaWebVtt.webmCue(sample) === sample)
        }
        val noArrow = "WEBVTT\n\nno timing\n\n\ntext".toByteArray()
        assertTrue(MatroskaWebVtt.webmCue(noArrow) === noArrow)
    }

    @Test
    fun `webmCue never throws on garbage`() {
        val random = Random(9595)
        val samples = buildList {
            add(ByteArray(0))
            add("-->".toByteArray())
            add("\n-->".toByteArray())
            add("\n-->\n".toByteArray())
            add("\n-->\n\n".toByteArray())
            add(ByteArray(200_000) { '\n'.code.toByte() })
            add(("\n-->" + "\n".repeat(3) + "\u0000￿").toByteArray())
            val whole = (prefix + "id\nline:5\ntext").toByteArray()
            for (cut in 0..whole.size) add(whole.copyOf(cut))
            repeat(500) { add(random.nextBytes(random.nextInt(0, 512))) }
            repeat(500) { add((prefix + String(random.nextBytes(random.nextInt(0, 64)), Charsets.ISO_8859_1)).toByteArray(Charsets.ISO_8859_1)) }
        }
        for (sample in samples) {
            val out = MatroskaWebVtt.webmCue(sample)
            assertTrue(out.size <= sample.size + 2)
        }
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int =
        (0..haystack.size - needle.size).firstOrNull { i -> needle.indices.all { haystack[i + it] == needle[it] } } ?: -1
}
