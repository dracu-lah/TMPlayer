package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A video cut into byte pieces, read through Media3's interface as the one file it was. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JoinedDataSourceTest {

    private val whole = Random(3).nextBytes(250)
    private val cuts = listOf(0 until 100, 100 until 200, 200 until 250)
    private val uris = cuts.indices.map { Uri.parse("tdfile://${it + 1}") }
    private val left = mutableListOf<Uri>()

    /** One piece's bytes by its URI, the way TdDataSource answers for a Telegram file. */
    private inner class Piece : BaseDataSource(false) {
        private var inner: ByteArrayDataSource? = null
        override fun open(dataSpec: DataSpec): Long {
            val index = uris.indexOf(dataSpec.uri)
            val range = cuts[index]
            return ByteArrayDataSource(whole.copyOfRange(range.first, range.last + 1)).also { inner = it }.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner!!.read(buffer, offset, length)
        override fun getUri(): Uri? = inner?.uri
        override fun close() {
            inner?.close()
            inner = null
        }
    }

    private fun source() = JoinedDataSource(
        direct = ByteArrayDataSource(byteArrayOf(9, 9, 9)),
        pieces = DataSource.Factory { Piece() },
        onLeftPiece = { left += it },
        onNearSeam = { uri, offset, lead -> seams += Triple(uri, offset, lead) },
    )

    private val seams = mutableListOf<Triple<Uri, Long, Long>>()

    private fun joined() = joinedUri(uris.mapIndexed { i, uri -> uri to cuts[i].count().toLong() })

    private fun readAll(source: DataSource): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(37)
        while (true) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    @Test
    fun `the pieces read as one file across the seams`() {
        val source = source()
        assertEquals(250L, source.open(DataSpec(joined())))
        assertArrayEquals(whole, readAll(source))
        source.close()
    }

    @Test
    fun `an open at a position lands in the right piece and reads on to the end`() {
        val source = source()
        assertEquals(60L, source.open(DataSpec.Builder().setUri(joined()).setPosition(190).build()))
        assertArrayEquals(whole.copyOfRange(190, 250), readAll(source))
        source.close()
        // A bounded read stops where it was told to, in the middle of a piece.
        assertEquals(30L, source.open(DataSpec.Builder().setUri(joined()).setPosition(90).setLength(30).build()))
        assertArrayEquals(whole.copyOfRange(90, 120), readAll(source))
        source.close()
    }

    @Test
    fun `a seek that leaves a piece behind says which`() {
        val source = source()
        source.open(DataSpec.Builder().setUri(joined()).setPosition(10).build())
        source.read(ByteArray(5), 0, 5)
        source.close()
        source.open(DataSpec.Builder().setUri(joined()).setPosition(220).build())
        assertEquals(listOf(uris[0]), left)
        source.close()
    }

    @Test
    fun `any other uri goes straight through`() {
        val source = source()
        assertEquals(3L, source.open(DataSpec(Uri.parse("tdfile://42"))))
        assertArrayEquals(byteArrayOf(9, 9, 9), readAll(source))
        source.close()
    }

    private fun windowed(vararg windows: Pair<Long, Long>) =
        joinedUri(uris.mapIndexed { i, uri -> uri to cuts[i].count().toLong() }, windows.map { (start, length) -> com.tmplayer.data.ArchiveSlice(start, length) })

    private fun windowed(start: Long, length: Long) = windowed(start to length)

    @Test
    fun `windows one a volume show a RAR set's video end to end, seeks included`() {
        // Each piece a volume: its part of the video sits after headers and before an end block.
        val parts = listOf(10L to 80L, 105L to 90L, 207L to 30L)
        val video = parts.fold(ByteArray(0)) { out, (start, length) -> out + whole.copyOfRange(start.toInt(), (start + length).toInt()) }
        val uri = windowed(*parts.toTypedArray())
        val source = source()
        assertEquals(200L, source.open(DataSpec(uri)))
        assertArrayEquals(video, readAll(source))
        source.close()
        // A seek lands in the second window, and reading runs on into the third.
        assertEquals(130L, source.open(DataSpec.Builder().setUri(uri).setPosition(70).build()))
        assertArrayEquals(video.copyOfRange(70, 200), readAll(source))
        source.close()
        // A bounded read across a window's end.
        assertEquals(20L, source.open(DataSpec.Builder().setUri(uri).setPosition(160).setLength(20).build()))
        assertArrayEquals(video.copyOfRange(160, 180), readAll(source))
        source.close()
    }

    @Test
    fun `a window shows the bytes inside it as the whole file, across a seam`() {
        // A stored video 150 bytes long, starting 70 bytes into the archive: through the seam at 100 and 200.
        val source = source()
        assertEquals(150L, source.open(DataSpec(windowed(70, 150))))
        assertArrayEquals(whole.copyOfRange(70, 220), readAll(source))
        source.close()
        // A seek inside the window is relative to its start.
        assertEquals(40L, source.open(DataSpec.Builder().setUri(windowed(70, 150)).setPosition(110).build()))
        assertArrayEquals(whole.copyOfRange(180, 220), readAll(source))
        source.close()
        // A bounded read stops where told, and never runs past the window's end.
        assertEquals(10L, source.open(DataSpec.Builder().setUri(windowed(70, 150)).setPosition(140).setLength(500).build()))
        assertArrayEquals(whole.copyOfRange(210, 220), readAll(source))
        source.close()
    }

    @Test(expected = java.io.IOException::class)
    fun `a window that leaves the pieces is refused`() {
        source().open(DataSpec(windowed(200, 100)))
    }

    /** An MP4 box: its size, its type, its payload. */
    private fun box(type: String, payload: ByteArray): ByteArray =
        java.nio.ByteBuffer.allocate(8 + payload.size).putInt(8 + payload.size).put(type.toByteArray()).put(payload).array()

    /**
     * TMP-5XBU: an MP4 cut into parts, the last one (its moov) not in the chat. The pieces up to the
     * gap play as the whole; the reader finds a mdat running on past them and asks for the byte after
     * it, the way ProgressiveMediaPeriod reopens on a seek. That open fails the same way every time.
     */
    @Test
    fun `an MP4 whose index is in a part not in the chat asks past the joined end, and that is not retried`() {
        val ftyp = box("ftyp", "isom".toByteArray() + byteArrayOf(0, 0, 2, 0) + "isommp41".toByteArray())
        val mdatHeader = java.nio.ByteBuffer.allocate(8).putInt(8 + 400_000).put("mdat".toByteArray()).array()
        val first = ftyp + mdatHeader + ByteArray(1_000)
        val uri = joinedUri(listOf(Uri.parse("tdfile://1") to first.size.toLong()))
        val source = JoinedDataSource(
            direct = ByteArrayDataSource(byteArrayOf(9)),
            pieces = DataSource.Factory { ByteArrayDataSource(first) },
        )
        val extractor = androidx.media3.extractor.mp4.Mp4Extractor(androidx.media3.extractor.text.SubtitleParser.Factory.UNSUPPORTED)
        extractor.init(object : androidx.media3.extractor.ExtractorOutput {
            override fun track(id: Int, type: Int) = androidx.media3.extractor.DiscardingTrackOutput()
            override fun endTracks() = Unit
            override fun seekMap(seekMap: androidx.media3.extractor.SeekMap) = Unit
        })
        val holder = androidx.media3.extractor.PositionHolder()
        var position = 0L
        val failure = runCatching {
            repeat(4) {
                val length = source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
                val input = androidx.media3.extractor.DefaultExtractorInput(source, position, position + length)
                var result = androidx.media3.extractor.Extractor.RESULT_CONTINUE
                while (result == androidx.media3.extractor.Extractor.RESULT_CONTINUE) result = extractor.read(input, holder)
                source.close()
                if (result != androidx.media3.extractor.Extractor.RESULT_SEEK) return@runCatching
                position = holder.position
            }
        }.exceptionOrNull()
        assertEquals(ftyp.size + 8L + 400_000, position)
        assertTrue(failure is ReadPastEnd)
        val error = PlaybackException("Source error", failure, PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        // The code alone, the rule 1.29.2 went by, retried it: the cause says it is past our own end.
        assertTrue(EngineFailures.isRecoverable(error.errorCode))
        assertTrue(EngineFailures.isReadPastEnd(error))
        assertFalse(EngineFailures.isRecoverable(error))
    }

    @Test
    fun `a past-end from elsewhere keeps its retry, a dropped line too`() {
        // A download replaced on the disk, a proxy's 416: not TMPlayer's stream saying it ends there.
        val replaced = androidx.media3.datasource.DataSourceException("shorter now", PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        val error = PlaybackException("Source error", replaced, PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        assertFalse(EngineFailures.isReadPastEnd(error))
        assertTrue(EngineFailures.isRecoverable(error))
        assertTrue(EngineFailures.isRecoverable(PlaybackException("Source error", java.io.IOException("reset"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)))
    }

    /** TdDataSource's open runs this against the file's size from TDLib (it needs a live client itself). */
    @Test
    fun `an open past a Telegram file's size is a past-end with Media3's code, at the size is not`() {
        ReadPastEnd.check(position = 100, size = 100, what = "file 7")
        val past = runCatching { ReadPastEnd.check(position = 101, size = 100, what = "file 7") }.exceptionOrNull()
        assertTrue(past is ReadPastEnd)
        assertEquals(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, (past as ReadPastEnd).reason)
        // A size of 0 is never opened: TdByteWindow.lookUp refuses it as unknown first.
        assertTrue(runCatching { ReadPastEnd.check(position = 1, size = 0, what = "file 7") }.exceptionOrNull() is ReadPastEnd)
    }

    // From AheadFirstLoadControlTest.
    // The byte target against the time ahead, with Media3's own [DefaultLoadControl] behind it, set
    // as the player sets it: a size target that wins over time, one second to start, four to resume.

    private val playerId = PlayerId("test")
    private val target = 1024 * 1024
    private val ceiling = 4L * target

    private val default = DefaultLoadControl.Builder()
        .setBufferDurationsMs(15_000, 50_000, 1_000, 4_000)
        .setTargetBufferBytes(target)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    private val control = AheadFirstLoadControl(
        default,
        playbackUs = 1_000_000,
        rebufferUs = 4_000_000,
        ceilingBytes = ceiling,
    )

    @Before
    fun prepare() {
        control.onPrepared(playerId)
    }

    /** Takes [bytes] of the player's allocator, as samples waiting in the buffer do. */
    private fun hold(bytes: Long) {
        val allocator = control.getAllocator(playerId)
        while (allocator.totalBytesAllocated < bytes) allocator.allocate()
    }

    /** A stream, as the player has one: one period of a `tdjoin` video, not a local file. */
    private val timeline: Timeline = SinglePeriodTimeline(
        /* durationUs = */ 7_368_000_000,
        /* isSeekable = */ true,
        /* isDynamic = */ false,
        /* useLiveConfiguration = */ false,
        /* manifest = */ null,
        MediaItem.fromUri("tdjoin://pieces?p=tdfile%3A%2F%2F1&s=100"),
    )
    private val period = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))

    private fun at(bufferedUs: Long, rebuffering: Boolean = false) = LoadControl.Parameters(
        playerId,
        timeline,
        period,
        /* playbackPositionUs = */ 0,
        bufferedUs,
        /* playbackSpeed = */ 1f,
        /* playWhenReady = */ true,
        rebuffering,
        /* targetLiveOffsetUs = */ C.TIME_UNSET,
        /* lastRebufferRealtimeMs = */ C.TIME_UNSET,
    )

    @Test
    fun `a soundtrack that starts late keeps the loading going past the target`() {
        // The budget full of picture with nothing to play it against: Media3 alone stops here.
        hold(2L * target)
        assertFalse(default.shouldContinueLoading(at(0)))
        assertTrue(control.shouldContinueLoading(at(0)))
        assertTrue(control.shouldContinueLoading(at(3_900_000)))
    }

    @Test
    fun `enough ahead leaves the target in charge`() {
        hold(2L * target)
        assertFalse(control.shouldContinueLoading(at(4_000_000)))
        assertFalse(control.shouldContinueLoading(at(20_000_000)))
    }

    @Test
    fun `under the target nothing changes`() {
        assertTrue(control.shouldContinueLoading(at(0)))
        assertTrue(control.shouldContinueLoading(at(10_000_000)))
    }

    @Test
    fun `the ceiling stops it`() {
        hold(ceiling)
        assertFalse(control.shouldContinueLoading(at(0)))
    }

    @Test
    fun `playback waits for time, not the byte target, while there is room`() {
        hold(2L * target)
        // Media3 alone starts on the full budget with 0.6 s of it playable.
        assertTrue(default.shouldStartPlayback(at(600_000)))
        assertFalse(control.shouldStartPlayback(at(600_000)))
        assertTrue(control.shouldStartPlayback(at(1_000_000)))
        // After a stall it is four seconds, as Media3 asks when the budget is not full.
        assertFalse(control.shouldStartPlayback(at(2_000_000, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(at(4_000_000, rebuffering = true)))
    }

    @Test
    fun `at the ceiling playback starts on what there is`() {
        hold(ceiling)
        assertTrue(control.shouldStartPlayback(at(600_000)))
    }

    @Test
    fun `under the target the start is Media3's own`() {
        assertFalse(control.shouldStartPlayback(at(600_000)))
        assertTrue(control.shouldStartPlayback(at(1_000_000)))
    }

    @Test
    fun `after a starved stop the next start waits for more, once, and never past the ceiling`() {
        // TMP-9USY: ten seconds before playing on, where a rebuffer asks four.
        hold(2L * target)
        control.waitForMore(10_000_000)
        assertTrue(control.shouldContinueLoading(at(4_000_000)))
        assertFalse(control.shouldStartPlayback(at(4_000_000, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(at(10_000_000)))
        // Spent: the next stall is an ordinary one.
        assertTrue(control.shouldStartPlayback(at(4_000_000, rebuffering = true)))
        assertFalse(control.shouldContinueLoading(at(4_000_000)))
        // A low-RAM stick at its ceiling starts on what it holds.
        control.waitForMore(10_000_000)
        hold(ceiling)
        assertFalse(control.shouldContinueLoading(at(2_000_000)))
        assertTrue(control.shouldStartPlayback(at(2_000_000)))
    }

    @Test
    fun `only Media3 giving up on a player that would not load reads as the ceiling`() {
        fun failure(cause: Throwable) = ExoPlaybackException.createForUnexpected(RuntimeException(cause), PlaybackException.ERROR_CODE_UNSPECIFIED)
        val notLoading = StuckPlayerException(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING, 4_000)
        assertTrue(AheadFirstLoadControl.isStuckAtCeiling(failure(notLoading)))
        assertTrue(AheadFirstLoadControl.isStuckAtCeiling(notLoading))
        assertFalse(AheadFirstLoadControl.isStuckAtCeiling(failure(StuckPlayerException(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS, 10_000))))
        assertFalse(AheadFirstLoadControl.isStuckAtCeiling(failure(java.io.IOException("Telegram did not respond in time"))))
        assertFalse(AheadFirstLoadControl.isStuckAtCeiling(null))
    }

    @Test
    fun `the next piece is announced once, before the reading reaches the seam`() {
        val source = source()
        source.open(DataSpec(joined()))
        val buffer = ByteArray(10)
        // Tiny pieces are always inside the lead: piece 2 is announced on the first read, from its first byte.
        source.read(buffer, 0, 10)
        assertEquals(listOf(Triple(uris[1], 0L, 100L)), seams)
        // Reading on in piece 1 does not announce it again.
        source.read(buffer, 0, 10)
        assertEquals(1, seams.size)
        // Crossing into piece 2 announces piece 3, and the reading never reached the end of piece 1 first.
        repeat(9) { source.read(buffer, 0, 10) }
        source.read(buffer, 0, 10)
        assertEquals(listOf(uris[1], uris[2]), seams.map { it.first })
        // The last piece has no next.
        while (source.read(buffer, 0, 10) != C.RESULT_END_OF_INPUT) Unit
        assertEquals(2, seams.size)
        source.close()
    }

    @Test
    fun `a seek back and forward over a seam does not announce it twice`() {
        val source = source()
        source.open(DataSpec.Builder().setUri(joined()).setPosition(90).build())
        source.read(ByteArray(5), 0, 5)
        source.close()
        source.open(DataSpec.Builder().setUri(joined()).setPosition(95).build())
        source.read(ByteArray(5), 0, 5)
        source.close()
        assertEquals(1, seams.count { it.first == uris[1] })
    }

    @Test
    fun `a RAR volume announces the next volume at its window start, not byte 0`() {
        val parts = listOf(10L to 80L, 105L to 90L, 207L to 30L)
        val source = source()
        source.open(DataSpec(windowed(*parts.toTypedArray())))
        source.read(ByteArray(5), 0, 5)
        assertEquals(listOf(Triple(uris[1], 5L, 95L)), seams)
        source.close()
    }

    @Test
    fun `the last piece, a failing prefetch and a missing callback change nothing`() {
        val failing = JoinedDataSource(
            direct = ByteArrayDataSource(byteArrayOf(9)),
            pieces = DataSource.Factory { Piece() },
            onNearSeam = { _, _, _ -> error("prefetch failed") },
            bytesPerSecond = { error("no rate") },
        )
        failing.open(DataSpec(joined()))
        assertArrayEquals(whole, readAll(failing))
        failing.close()
        val last = source()
        last.open(DataSpec.Builder().setUri(joined()).setPosition(210).build())
        last.read(ByteArray(5), 0, 5)
        assertTrue(seams.isEmpty())
        last.close()
        val plain = JoinedDataSource(ByteArrayDataSource(byteArrayOf(9)), DataSource.Factory { Piece() })
        plain.open(DataSpec(joined()))
        assertArrayEquals(whole, readAll(plain))
    }
}
