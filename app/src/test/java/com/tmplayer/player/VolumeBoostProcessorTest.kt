package com.tmplayer.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class VolumeBoostProcessorTest {

    /** 48 kHz mono 16 bit. */
    private val format = AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT)

    private fun processor(on: Boolean, night: Boolean = false, level: Boolean = false) = VolumeBoostProcessor().apply {
        configure(format)
        flush()
        enabled = on
        this.night = night
        this.level = level
    }

    /** A steady square wave at [level] of full scale, which keeps the peak follower simple. */
    private fun square(level: Float, frames: Int) =
        ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.nativeOrder()).apply {
            repeat(frames) { putShort(((if (it % 2 == 0) level else -level) * 32767).toInt().toShort()) }
            flip()
        }

    private fun run(processor: VolumeBoostProcessor, input: ByteBuffer): List<Float> {
        processor.queueInput(input)
        val out = processor.output
        return buildList { while (out.hasRemaining()) add(out.short / 32768f) }
    }

    @Test
    fun `off passes the sound through untouched`() {
        val out = run(processor(false), square(0.5f, 4800))
        assertEquals(4800, out.size)
        assertEquals(0.5f, abs(out.last()), 0.001f)
    }

    @Test
    fun `quiet sound is lifted by the whole boost`() {
        val out = run(processor(true), square(0.05f, 48_000))
        assertEquals(0.05f * VolumeBoostProcessor.BOOST, abs(out.last()), 0.005f)
    }

    @Test
    fun `loud sound is squeezed well below full scale once the follower has caught it`() {
        val out = run(processor(true), square(1f, 48_000))
        val settled = abs(out.last())
        assertTrue("settled at $settled", settled in 0.5f..0.7f)
        assertTrue(out.all { abs(it) <= 1f })
    }

    @Test
    fun `switching on ramps the gain instead of jumping`() {
        val out = run(processor(true), square(0.05f, 48_000))
        assertTrue(abs(out.first()) < 0.06f)
    }

    @Test
    fun `night mode makes the loudest scenes quieter than they were`() {
        val out = run(processor(false, night = true), square(1f, 48_000))
        val settled = abs(out.last())
        // A full scale peak lands near -11 dBFS: well under where it started.
        assertTrue("settled at $settled", settled in 0.2f..0.35f)
        assertEquals(VolumeBoostProcessor.settledOutput(1f, boost = false, night = true), settled, 0.03f)
    }

    @Test
    fun `night mode lifts quiet dialogue`() {
        val out = run(processor(false, night = true), square(0.03f, 48_000))
        assertEquals(0.03f * VolumeBoostProcessor.NIGHT_GAIN, abs(out.last()), 0.004f)
    }

    @Test
    fun `night mode narrows the gap between a whisper and an explosion`() {
        val loud = VolumeBoostProcessor.settledOutput(1f, boost = false, night = true)
        val quiet = VolumeBoostProcessor.settledOutput(0.03f, boost = false, night = true)
        // From 30 dB apart to under 15.
        assertTrue(20 * kotlin.math.log10(loud / quiet) < 15f)
    }

    @Test
    fun `quiet loud scenes switched off again settles back to a plain copy, so idle costs nothing`() {
        val p = processor(false, night = true)
        run(p, square(0.5f, 48_000))
        p.night = false
        // The gain walks back to 1 within the ramp, and from then on the bytes are copied as they came.
        run(p, square(0.5f, 96_000))
        val input = square(0.4f, 4_800)
        val expected = ByteBuffer.allocate(input.remaining()).also { it.put(input.duplicate()); it.flip() }
        p.queueInput(input)
        val out = p.output
        assertEquals(expected.remaining(), out.remaining())
        while (out.hasRemaining()) assertEquals(expected.get(), out.get())
    }

    @Test
    fun `quiet loud scenes is off by default and the processor never starts a timer or a thread`() {
        val p = VolumeBoostProcessor()
        assertTrue(!p.enabled && !p.night)
        assertTrue(VolumeBoostProcessor::class.java.declaredFields.none { Thread::class.java.isAssignableFrom(it.type) || it.type.name.contains("Timer") || it.type.name.contains("Handler") })
    }

    @Test
    fun `boost and night mode together never clip`() {
        val out = run(processor(true, night = true), square(1f, 48_000))
        assertTrue(out.all { abs(it) <= 1f })
    }

    @Test
    fun `even out volume lifts a quiet track towards its target without clipping`() {
        // Twenty seconds at about -30 dBFS: many of the leveller's time constants.
        val out = run(processor(false, level = true), square(0.03f, 960_000))
        val settled = abs(out.last())
        assertEquals(0.03f * VolumeBoostProcessor.levelFor(0.03f * 0.03f), settled, 0.006f)
        assertTrue(out.all { abs(it) <= 1f })
    }

    @Test
    fun `even out volume sounds the same however the sound is cut into buffers`() {
        // The leveller's aim is worked out once a block of frames, counted across buffers, so a
        // buffer size that does not divide the block changes nothing.
        val whole = run(processor(false, level = true), square(0.03f, 48_000))
        val cut = processor(false, level = true)
        val source = square(0.03f, 48_000)
        val pieces = ArrayList<Float>()
        while (source.hasRemaining()) {
            val size = minOf(source.remaining(), 2 * 997)
            val piece = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            repeat(size) { piece.put(source.get()) }
            piece.flip()
            pieces += run(cut, piece)
        }
        assertEquals(whole, pieces)
    }

    // ---- the volume swipe's boost zone (amount: 0 is 100 per cent, 1 is 200) ---------------------

    @Test
    fun `half the boost lifts half the decibels and 200 per cent is the whole boost`() {
        val half = run(processor(true).apply { amount = VolumeBoostProcessor.amountOf(150) }, square(0.05f, 48_000))
        assertEquals(0.05f * Math.pow(VolumeBoostProcessor.BOOST.toDouble(), 0.5).toFloat(), abs(half.last()), 0.005f)
        val full = run(processor(true).apply { amount = VolumeBoostProcessor.amountOf(200) }, square(0.05f, 48_000))
        assertEquals(0.05f * VolumeBoostProcessor.BOOST, abs(full.last()), 0.005f)
    }

    @Test
    fun `a little boost is a little louder and never quieter on a part at a third of full scale`() {
        for (percent in listOf(101, 120, 150, 180, 200)) {
            val loud = abs(run(processor(true).apply { amount = VolumeBoostProcessor.amountOf(percent) }, square(0.3f, 48_000)).last())
            assertTrue("$percent per cent: $loud is not under the file's 0.3", loud >= 0.3f - 0.01f)
            assertTrue(loud <= 1f)
        }
    }

    @Test
    fun `the lift grows with every step of the swipe`() {
        val levels = (100..200 step 10).map {
            val on = it > 100
            abs(run(processor(on).apply { amount = VolumeBoostProcessor.amountOf(it) }, square(0.05f, 48_000)).last())
        }
        assertEquals(levels.sorted(), levels)
    }

    @Test
    fun `a garbage amount or percent is held to 0 and 1 and 100 to 200`() {
        assertEquals(1f, VolumeBoostProcessor.boostGain(0f), 0f)
        assertEquals(VolumeBoostProcessor.BOOST, VolumeBoostProcessor.boostGain(7f), 0.0001f)
        assertEquals(VolumeBoostProcessor.BOOST, VolumeBoostProcessor.boostGain(Float.NaN), 0.0001f)
        assertEquals(1f, VolumeBoostProcessor.boostRatio(-3f), 0f)
        assertEquals(0f, VolumeBoostProcessor.amountOf(-50), 0f)
        assertEquals(1f, VolumeBoostProcessor.amountOf(Int.MAX_VALUE), 0f)
        assertEquals(1f, VolumeBoostProcessor.amountOf(200), 0f)
    }
}
