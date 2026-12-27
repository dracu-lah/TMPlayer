package com.tmplayer.player

import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The recorder's side of the `Wait:` and end lines: what the player screen calls, in its order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlaybackRecorderEndLineTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val lines = mutableListOf<String>()
    private var sink = Logger.sink
    private var now = 0L

    @Before
    fun listen() {
        sink = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) {
                if (tag == VideoRun.LOG_TAG) lines.add(message)
            }

            override fun w(tag: String, message: String, error: Throwable?) = Unit
        }
        TdReadCounters.reset()
    }

    @After
    fun restore() {
        Logger.sink = sink
    }

    private fun recorder() = PlaybackRecorder(
        context = ApplicationProvider.getApplicationContext(),
        file = TraceFile(File(folder.root, TraceFile.NAME)),
        handler = Handler(Looper.getMainLooper()),
        intervalMs = 5_000,
        elapsedClock = { now },
    )

    private fun ends() = lines.filter { it.startsWith("Video end:") }

    @Test
    fun aSheetWritesTheLineAtOnceAndLeavingWritesOneFinalLine() {
        val recorder = recorder()
        recorder.video("a")
        recorder.failed(EndFailure.Decoder)
        now = 2_000
        recorder.shown("playerCantPlay")
        assertTrue(lines.toString(), lines.last().startsWith("Video so far:") && "cause=decoder-error" in lines.last())
        assertEquals(0, ends().size)
        recorder.endVideo()
        recorder.endVideo()
        assertEquals(1, ends().size)
    }

    @Test
    fun theSameVideoGoesOnAndTheNextOneEndsIt() {
        val recorder = recorder()
        recorder.video("a")
        recorder.video("a")
        assertEquals(0, ends().size)
        now = 700_000
        recorder.elsewhere("cast")
        recorder.video("b")
        assertTrue(lines.toString(), "cause=none" in ends().single() && "on=cast" in ends().single())
    }

    @Test
    fun aWaitAfterThePictureIsARebuffer() {
        val recorder = recorder()
        recorder.video("a")
        now = 1_000
        recorder.frameShown()
        recorder.seeked()
        recorder.buffering(true, 0)
        now = 3_000
        recorder.buffering(false, 5_000)
        recorder.buffering(true, 0)
        now = 6_000
        recorder.buffering(false, 5_000)
        assertEquals(listOf("at=seek", "at=playing"), lines.map { it.substringAfter("for=").substringAfter(' ').substringBefore(' ') })
    }
}
