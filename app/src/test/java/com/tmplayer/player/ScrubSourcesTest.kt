package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Color
import com.tmplayer.data.PreviewStore
import com.tmplayer.data.Trickplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Where the scrub card's pictures come from (TP1): a frame of the moment beats the nearest one, our
 * own storyboard's frames on the disk answer for the moment and stand in for others, and nothing
 * real means no picture at all, never a poster.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScrubSourcesTest {

    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun open() {
        dir = Files.createTempDirectory("tm-scrub").toFile()
        PreviewStore.dir = dir
        PreviewStore.resetForTest()
    }

    @After
    fun close() {
        scope.cancel()
        PreviewStore.dir = null
        PreviewStore.resetForTest()
        dir.deleteRecursively()
    }

    private fun picture(colour: Int = Color.BLUE): Bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }

    private fun jpeg(): ByteArray = ByteArrayOutputStream().use { out ->
        picture().compress(Bitmap.CompressFormat.JPEG, 80, out)
        out.toByteArray()
    }

    private class Fixed(val answer: ScrubFrame?) : ScrubThumbnails {
        var asked = 0
        override fun request(positionMs: Long, onFrame: (ScrubFrame?) -> Unit) {
            asked++
            onFrame(answer)
        }
        override fun release() = Unit
    }

    private fun ask(source: ScrubThumbnails, at: Long): ScrubFrame? {
        val done = CountDownLatch(1)
        var got: ScrubFrame? = null
        source.request(at) {
            got = it
            done.countDown()
        }
        assertTrue("an answer came", done.await(5, TimeUnit.SECONDS))
        return got
    }

    @Test
    fun `a frame of the moment from the first source is shown without asking the second`() {
        val tile = ScrubFrame(picture(), 600_000, exact = true)
        val second = Fixed(ScrubFrame(picture(), 600_000, exact = true))
        assertSame(tile, ask(LayeredThumbnails(Fixed(tile), second), 605_000))
        assertEquals(0, second.asked)
    }

    @Test
    fun `where the first has only a stand in, the second's frame of the moment wins, else the nearer stand in`() {
        val far = ScrubFrame(picture(), 0, exact = false)
        val exact = ScrubFrame(picture(), 600_000, exact = true)
        val near = ScrubFrame(picture(), 590_000, exact = false)
        assertSame(exact, ask(LayeredThumbnails(Fixed(far), Fixed(exact)), 605_000))
        assertSame(near, ask(LayeredThumbnails(Fixed(far), Fixed(near)), 605_000))
        assertSame(near, ask(LayeredThumbnails(Fixed(near), Fixed(far)), 605_000))
        assertSame(near, ask(LayeredThumbnails(Fixed(null), Fixed(near)), 605_000))
        assertNull(ask(LayeredThumbnails(Fixed(null), Fixed(null)), 605_000))
    }

    private val key = PreviewStore.videoKey(77, 5, 1_000_000)!!

    /** Frames from a video none of whose bytes are here: only our own storyboard can answer. */
    private fun frames(spans: List<Trickplay.Span> = emptyList(), durationMs: Long = 600_000) = TrickplayFrames(
        scope = scope,
        path = { null },
        spans = { spans },
        complete = { false },
        sizeBytes = { 1_000_000 },
        durationMs = { durationMs },
        videoKey = { key },
    )

    @Test
    fun `our own storyboard on the disk answers for its moment and stands in, dimmed, for the others`() {
        PreviewStore.keep(key, 120_000, jpeg())
        val source = frames()
        val own = ask(source, 125_000)!!
        assertTrue(own.exact)
        assertEquals(120_000L, own.atMs)
        val stand = ask(source, 300_000)!!
        assertFalse("not the moment's own picture", stand.exact)
        assertEquals(120_000L, stand.atMs)
        // The very end and the very start look inside the video, and the nearest frame is the one.
        assertEquals(120_000L, ask(source, 600_000)!!.atMs)
        assertEquals(120_000L, ask(source, -1)!!.atMs)
    }

    @Test
    fun `nothing real means no picture, and a frame that does not decode is dropped`() {
        assertNull(ask(frames(), 300_000))
        PreviewStore.keep(key, 120_000, ByteArray(400) { 7 })
        assertNull(ask(frames(), 300_000))
        assertTrue(PreviewStore.slots(key).isEmpty())
    }

    @Test
    fun `a live stream of no known length gets what is held and builds nothing`() {
        PreviewStore.keep(key, 40_000, jpeg())
        val source = frames(durationMs = 0)
        assertEquals(40_000L, ask(source, 45_000)!!.atMs)
        // The answer is given from inside the request's job, so the job may not have ended yet, and
        // build() says null while it runs.
        val built = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(5_000) {
                var answer = source.build(45_000)
                while (answer == null) {
                    kotlinx.coroutines.delay(1)
                    answer = source.build(45_000)
                }
                answer
            }
        }
        assertEquals(false, built)
        assertEquals(setOf(40_000L), PreviewStore.slots(key))
    }

    // ---- owner 2026-12-08: the nearest real frame, from the first second on ----------------------

    @Test
    fun `the picture on the screen at the start is the nearest frame for every place, dimmed, and exact inside its own ten seconds`() {
        val source = frames()
        // An empty ring: the time alone, the one case with no frame to show.
        assertNull(ask(source, 300_000))
        assertTrue(source.wantsScreenFrame(2_000))
        source.keepScreenFrame(2_000, picture())
        // One frame: the nearest for a far place (dimmed), the moment's own near it.
        val far = ask(source, 300_000)!!
        assertFalse(far.exact)
        assertEquals(0L, far.atMs)
        val near = ask(source, 5_000)!!
        assertTrue(near.exact)
        assertEquals(0L, near.atMs)
        // The slot has its frame: the player does not read the screen for it again.
        assertFalse(source.wantsScreenFrame(9_999))
        assertTrue(source.wantsScreenFrame(10_000))
        // Many frames: the closest wins.
        source.keepScreenFrame(125_000, picture(Color.RED))
        assertEquals(120_000L, ask(source, 200_000)!!.atMs)
        assertEquals(0L, ask(source, 40_000)!!.atMs)
    }

    @Test
    fun `a video kept in memory only still shows its screen frame as the nearest, and a slot is not read twice`() {
        val memoryOnly = TrickplayFrames(scope, { null }, { emptyList() }, { false }, { 1_000_000 }, { 600_000 }, videoKey = { null })
        memoryOnly.keepScreenFrame(0, picture())
        val stand = ask(memoryOnly, 400_000)!!
        assertFalse(stand.exact)
        assertEquals(0L, stand.atMs)
        // Nothing on the disk for a video that may not be saved.
        assertTrue(PreviewStore.slots(key).isEmpty())
        assertFalse(memoryOnly.wantsScreenFrame(3_000))
    }

    @Test
    fun `a file that will not decode still gives the nearest frame at once, never the time alone`() {
        val garbage = File(dir, "part.bin").apply { writeBytes(ByteArray(4_000_000) { 3 }) }
        val source = TrickplayFrames(
            scope = scope,
            path = { garbage.path },
            spans = { listOf(Trickplay.Span(0, 4_000_000)) },
            complete = { true },
            sizeBytes = { 4_000_000 },
            durationMs = { 600_000 },
            videoKey = { key },
        )
        source.keepScreenFrame(1_000, picture())
        val answers = java.util.concurrent.CopyOnWriteArrayList<ScrubFrame?>()
        val done = CountDownLatch(2)
        source.request(300_000) {
            answers += it
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertTrue("every answer is a real frame", answers.all { it != null && !it.exact && it.atMs == 0L })
    }
}
