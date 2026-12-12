package com.tmplayer.demo

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.sun.net.httpserver.HttpServer
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.player.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

/** The demo's player (CP35): where a clip is read from, the failure card, leaving, the remote and the sound out of sight. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoPlayerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clip = DemoClips.sintel

    @Before
    fun open() {
        assertTrue(runBlocking { DemoSession.enter(context) })
    }

    private val launched = mutableListOf<ActivityController<TestDemoPlayerActivity>>()

    @After
    fun close() {
        launched.forEach { runCatching { it.pause().stop().destroy() } }
        PlaybackService.stop(context)
        DemoSession.leave(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    @Test
    fun `a clip not downloaded is read over https through DefaultHttpDataSource`() {
        val source = DemoPlayback.sourceFor(context, clip)
        assertEquals(DemoPlayback.Source.Remote(clip.url), source)
        assertEquals("https", source!!.uri.scheme)
        assertTrue(DemoPlayback.dataSourceFactory(context, source).createDataSource() is DefaultHttpDataSource)
    }

    @Test
    fun `an address that is not https is refused`() {
        assertNull(DemoPlayback.sourceFor(context, clip.copy(url = clip.url.replaceFirst("https://", "http://"))))
    }

    @Test
    fun `a downloaded clip is read from its file`() {
        val file = File(DemoDownloads.dir(context), "${clip.slug}.mp4").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val source = DemoPlayback.sourceFor(context, clip)
        assertEquals(DemoPlayback.Source.Local(file), source)
        val reader = DemoPlayback.dataSourceFactory(context, source!!).createDataSource()
        assertTrue(reader is FileDataSource)
        reader.open(DataSpec(source.uri))
        val bytes = ByteArray(4)
        assertEquals(4, reader.read(bytes, 0, 4))
        reader.close()
        assertEquals(listOf<Byte>(1, 2, 3, 4), bytes.toList())
    }

    @Test
    fun `a 404 from the server is an error, and the player shows the card with Try again and Back`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
            }
            start()
        }
        val refused = try {
            val reader = DemoPlayback.http(context).createDataSource()
            runCatching { reader.open(DataSpec(Uri.parse("http://127.0.0.1:${server.address.port}/demo/v1/sintel-60s-720p.mp4"))) }
                .exceptionOrNull()
        } finally {
            server.stop(0)
        }
        assertTrue(refused is HttpDataSource.InvalidResponseCodeException)
        assertEquals(404, (refused as HttpDataSource.InvalidResponseCodeException).responseCode)

        val activity = launch().get()
        activity.standIn.fail(PlaybackException("not found", refused, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        idle()
        assertTrue(activity.failed)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.status_overlay).visibility)
        assertEquals(L.demoPlayFailed, activity.findViewById<TextView>(R.id.status_text).text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.status_retry).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.status_back).visibility)

        // Try again prepares the same clip once more, with the loading card up.
        activity.findViewById<View>(R.id.status_retry).performClick()
        idle()
        assertFalse(activity.failed)
        assertEquals(2, activity.standIn.prepared)
    }

    @Test
    fun `the clip's credit is shown while it loads and on the controls`() {
        val activity = launch(ready = false).get()
        assertEquals(clip.credit, activity.findViewById<TextView>(R.id.status_text).text.toString())
        assertEquals(clip.credit, activity.findViewById<TextView>(R.id.controls_subtitle).text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.controls_subtitle).visibility)
    }

    @Test
    fun `the player goes once the clip is ready`() {
        val activity = launch().get()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.status_overlay).visibility)
    }

    @Test
    fun `Back on a phone leaves the player`() {
        val activity = launch().get()
        press(activity, KeyEvent.KEYCODE_BACK)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `leaving with background audio on hands the session to the playback service and takes it back`() {
        val controller = launch()
        val activity = controller.get()
        waitFor { activity.backgroundAudio }
        controller.pause().stop()
        assertTrue(PlaybackService.running)
        assertTrue(activity.standIn.playWhenReady)
        controller.start()
        assertFalse(PlaybackService.running)
    }

    @Test
    fun `leaving with nothing playing pauses and starts no service`() {
        val controller = launch()
        val activity = controller.get()
        waitFor { activity.backgroundAudio }
        activity.standIn.pause()
        idle()
        controller.pause().stop()
        assertFalse(PlaybackService.running)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the remote jumps, raises and lowers the row, toggles and Stop leaves`() {
        FormFactor.override(true)
        try {
            onTelevision()
        } finally {
            FormFactor.override(false)
        }
    }

    private fun onTelevision() {
        val activity = launch().get()
        val player = activity.standIn
        // Up once with the name and the credit, and Back puts it down without leaving.
        assertTrue(activity.rowUp)
        press(activity, KeyEvent.KEYCODE_BACK)
        assertFalse(activity.rowUp)
        assertFalse(activity.isFinishing)

        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(TestDemoPlayerActivity.START_MS + 10_000L, player.currentPosition)
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(TestDemoPlayerActivity.START_MS, player.currentPosition)

        press(activity, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(activity.rowUp)
        press(activity, KeyEvent.KEYCODE_BACK)
        assertFalse(activity.rowUp)
        assertFalse(activity.isFinishing)

        // OK over the bare picture pauses, and the row comes up with the play disc.
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(player.playWhenReady)
        assertTrue(activity.rowUp)
        press(activity, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertTrue(player.playWhenReady)

        press(activity, KeyEvent.KEYCODE_MEDIA_STOP)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `the key map follows the player columns of tv-keys`() {
        fun action(key: Int, tv: Boolean = true, rowUp: Boolean = false, cardUp: Boolean = false) =
            DemoPlayback.keyAction(key, tv, rowUp, cardUp)
        assertEquals(DemoPlayback.KeyAction.Toggle, action(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(DemoPlayback.KeyAction.Pass, action(KeyEvent.KEYCODE_DPAD_CENTER, rowUp = true))
        assertEquals(DemoPlayback.KeyAction.JumpForward, action(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(DemoPlayback.KeyAction.Pass, action(KeyEvent.KEYCODE_DPAD_RIGHT, rowUp = true))
        assertEquals(DemoPlayback.KeyAction.ShowRowOnButtons, action(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(DemoPlayback.KeyAction.HideRow, action(KeyEvent.KEYCODE_BACK, rowUp = true))
        assertEquals(DemoPlayback.KeyAction.Pass, action(KeyEvent.KEYCODE_BACK))
        assertEquals(DemoPlayback.KeyAction.Leave, action(KeyEvent.KEYCODE_MEDIA_STOP, cardUp = true))
        // The card's buttons take the arrows and OK; a phone's arrows are the focused view's.
        assertEquals(DemoPlayback.KeyAction.Pass, action(KeyEvent.KEYCODE_DPAD_CENTER, cardUp = true))
        assertEquals(DemoPlayback.KeyAction.Pass, action(KeyEvent.KEYCODE_DPAD_RIGHT, tv = false))
        assertEquals(DemoPlayback.KeyAction.Toggle, action(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, tv = false))
    }

    @Test
    fun `the player closes when the demo is not open`() {
        DemoSession.leave(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
        val activity = launch().get()
        assertTrue(activity.isFinishing)
    }

    private fun launch(ready: Boolean = true): ActivityController<TestDemoPlayerActivity> {
        TestDemoPlayerActivity.ready = ready
        val intent = DemoPlayerActivity.intent(context, clip).setClass(context, TestDemoPlayerActivity::class.java)
        return Robolectric.buildActivity(TestDemoPlayerActivity::class.java, intent).setup().also {
            launched += it
            idle()
        }
    }

    private fun press(activity: DemoPlayerActivity, key: Int) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The settings arrive from the demo's copy through a coroutine: a moment, not a fixed wait. */
    private fun waitFor(condition: () -> Boolean) {
        repeat(200) {
            idle()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met", condition())
    }
}

/** The demo player over [StandIn], which plays nothing and answers at once. */
@UnstableApi
class TestDemoPlayerActivity : DemoPlayerActivity() {
    lateinit var standIn: StandIn

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_TMPlayer_Player)
        super.onCreate(savedInstanceState)
    }

    override fun createPlayer(source: DemoPlayback.Source): Player = StandIn(ready).also { standIn = it }

    companion object {
        const val START_MS = 20_000L
        var ready = true
    }
}

/** A 60 s clip [START_MS][TestDemoPlayerActivity.START_MS] in, playing once prepared, that can be told to fail. */
@UnstableApi
class StandIn(private val ready: Boolean) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var playing = false
    private var positionMs = TestDemoPlayerActivity.START_MS
    private var error: PlaybackException? = null
    private var params = TrackSelectionParameters.DEFAULT
    private var items = listOf<MediaItemData>()
    var prepared = 0
        private set

    fun fail(cause: PlaybackException) {
        error = cause
        invalidateState()
    }

    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setTrackSelectionParameters(params)
        .setPlaylist(items)
        .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackState(
            when {
                error != null || prepared == 0 -> Player.STATE_IDLE
                ready -> Player.STATE_READY
                else -> Player.STATE_BUFFERING
            },
        )
        .setPlayerError(error)
        .apply { if (items.isNotEmpty()) setContentPositionMs(PositionSupplier.getConstant(positionMs)) }
        .build()

    override fun handleSetMediaItems(mediaItems: MutableList<androidx.media3.common.MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        items = mediaItems.map { MediaItemData.Builder(it.mediaId.ifEmpty { "clip" }).setMediaItem(it).setDurationUs(60_000_000L).build() }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        prepared++
        error = null
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        playing = playWhenReady
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (positionMs != C.TIME_UNSET) this.positionMs = positionMs
        return Futures.immediateVoidFuture()
    }

    override fun handleSetTrackSelectionParameters(parameters: TrackSelectionParameters): ListenableFuture<*> {
        params = parameters
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> = Futures.immediateVoidFuture()
}
