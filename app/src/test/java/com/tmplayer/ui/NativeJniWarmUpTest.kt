package com.tmplayer.ui

import android.graphics.ImageDecoder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * The picture decode the app starts from many threads at once ([NativeJniWarmUp]): 32 threads
 * decode a file together. Without the warm-up this is the first use of a file descriptor in the
 * JVM (`forkEvery = 1`) and the native library aborts it ("Class not found:
 * java/nio/ShortBuffer", exit value 134) in most runs. SDK 34 on purpose: there a `decodeFile`
 * warm-up does not help and this test aborts with one; at SDK 36 it passes, which hid that.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NativeJniWarmUpTest {

    @Test
    fun `the warm up has run on the test thread before the test body`() {
        assertEquals(Thread.currentThread().name, System.getProperty(NativeJniWarmUp.RAN_ON))
    }

    @Test
    fun `many threads decoding a picture at once all get it`() {
        val png = Base64.getDecoder().decode(NativeJniWarmUp.ONE_PIXEL_PNG)
        val file = File.createTempFile("pix", ".png").apply { writeBytes(png); deleteOnExit() }
        val start = CountDownLatch(1)
        val widths = ConcurrentLinkedQueue<Int>()
        val threads = List(32) {
            thread {
                start.await()
                widths += ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).width
            }
        }
        start.countDown()
        threads.forEach { it.join(30_000) }
        assertEquals(List(32) { 1 }, widths.toList())
    }
}
