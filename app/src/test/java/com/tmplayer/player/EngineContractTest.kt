package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.tmplayer.data.PlayerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/**
 * One contract for both engines (PR2): every test runs against [ExoEngine] and [BackendEngine] alike.
 *
 * ExoEngine runs over [FakeMedia3Player], a Media3 player that keeps its state and its tracks the
 * way ExoPlayer reports them (two letter languages, an override per group). BackendEngine runs over
 * [FakeVlcBackend], which answers as libVLC's Java binding does (three letter and bibliographic
 * languages, ids, the Disable entry left out). Not covered here, since neither libVLC nor a decoder
 * runs on the JVM: real decoding, the surface, libVLC's own event timing, HDR, passthrough, and
 * memory and CPU on a television. Those are the device checks listed in the PR notes.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class EngineContractTest {

    private class Subject(val name: String, val make: () -> Engine)

    private val subjects = listOf(
        Subject("ExoPlayer") { ExoEngine(FakeMedia3Player()) },
        Subject("VLC") { BackendEngine(FakeVlcBackend()) },
        // The engine sheet's system player (T9) is the same wrapper over another backend: the
        // switch's carry has to hold through it too.
        Subject("System") { BackendEngine(FakeVlcBackend(), kind = PlayerEngine.System, decoderName = "MediaPlayer") },
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun each(body: (String, Engine) -> Unit) {
        for (subject in subjects) {
            val engine = subject.make()
            try {
                body(subject.name, engine)
            } finally {
                engine.release()
            }
        }
    }

    private fun Engine.prepared(startMs: Long = 0L): Engine {
        prepare(EngineSource.File("/downloads/video.mkv"), startMs)
        idle()
        return this
    }

    @Test
    fun `prepare starts at the place asked, play plays and pause pauses`() = each { name, engine ->
        engine.prepared(startMs = 5_000L)
        assertEquals(name, 5_000L, engine.positionMs)
        engine.play()
        idle()
        assertTrue(name, engine.isPlaying)
        assertTrue(name, engine.player.playWhenReady)
        engine.pause()
        idle()
        assertFalse(name, engine.isPlaying)
        assertFalse(name, engine.player.playWhenReady)
    }

    @Test
    fun `a seek moves the place and never before the start`() = each { name, engine ->
        engine.prepared()
        engine.seekTo(42_000L)
        idle()
        assertEquals(name, 42_000L, engine.positionMs)
        engine.seekTo(-10L)
        idle()
        assertEquals(name, 0L, engine.positionMs)
    }

    @Test
    fun `speed is kept and volume stays between silent and the file's own`() = each { name, engine ->
        engine.prepared()
        engine.speed = 1.5f
        idle()
        assertEquals(name, 1.5f, engine.speed, 0.001f)
        engine.volume = 2f
        assertEquals(name, 1f, engine.volume, 0.01f)
        engine.volume = -1f
        assertEquals(name, 0f, engine.volume, 0.01f)
        engine.volume = 0.5f
        assertEquals(name, 0.5f, engine.volume, 0.01f)
    }

    @Test
    fun `tracks are listed with their languages and picked by id`() = each { name, engine ->
        engine.prepared()
        val tracks = engine.tracks()
        val audio = tracks.filter { it.type == EngineTrack.Type.Audio }
        val text = tracks.filter { it.type == EngineTrack.Type.Subtitle }
        assertEquals(name, 2, audio.size)
        assertEquals(name, 2, text.size)
        val french = audio.first { EngineCarry.sameLanguage("fr", it.language) }
        engine.selectAudio(french.id)
        idle()
        assertTrue(name, engine.tracks().first { it.id == french.id }.selected)
        val arabic = text.first { EngineCarry.sameLanguage("ar", it.language) }
        engine.selectSubtitle(arabic.id)
        idle()
        assertTrue(name, engine.tracks().first { it.id == arabic.id }.selected)
        engine.selectSubtitle(null)
        idle()
        assertTrue(name, engine.tracks().none { it.type == EngineTrack.Type.Subtitle && it.selected })
    }

    @Test
    fun `what one engine carries the other puts back`() {
        for (from in subjects) {
            for (to in subjects) {
                val a = from.make().prepared()
                a.selectAudio(a.tracks().first { it.type == EngineTrack.Type.Audio && EngineCarry.sameLanguage("fr", it.language) }.id)
                a.selectSubtitle(a.tracks().first { it.type == EngineTrack.Type.Subtitle && EngineCarry.sameLanguage("ar", it.language) }.id)
                a.speed = 1.25f
                a.volume = 0.6f
                a.seekTo(42_000L)
                idle()
                val carry = a.carry()
                a.release()
                val label = "${from.name} to ${to.name}"
                assertEquals(label, 42_000L, carry.positionMs)
                val b = to.make().prepared(carry.positionMs)
                assertTrue(label, b.restore(carry))
                idle()
                assertEquals(label, 42_000L, b.positionMs)
                assertEquals(label, 1.25f, b.speed, 0.001f)
                assertEquals(label, 0.6f, b.volume, 0.01f)
                val audio = b.tracks().first { it.type == EngineTrack.Type.Audio && it.selected }
                assertTrue("$label: ${audio.language}", EngineCarry.sameLanguage("fr", audio.language))
                val text = b.tracks().first { it.type == EngineTrack.Type.Subtitle && it.selected }
                assertTrue("$label: ${text.language}", EngineCarry.sameLanguage("ar", text.language))
                b.release()
            }
        }
    }

    @Test
    fun `subtitles off are carried as off`() = each { name, engine ->
        engine.prepared()
        engine.selectSubtitle(null)
        idle()
        val carry = engine.carry()
        assertTrue(name, carry.subtitlesOff)
        assertNull(name, carry.subtitleLanguage)
    }

    @Test
    fun `release twice is harmless and leaves nothing playing`() = each { name, engine ->
        engine.prepared()
        engine.play()
        idle()
        engine.release()
        engine.release()
        idle()
        assertFalse(name, engine.isPlaying)
    }

    @Test
    fun `the engine says which it is`() {
        assertEquals(PlayerEngine.ExoPlayer, ExoEngine(FakeMedia3Player()).kind)
        assertEquals(PlayerEngine.Vlc, BackendEngine(FakeVlcBackend()).kind)
        val system = BackendEngine(FakeVlcBackend(), kind = PlayerEngine.System, decoderName = "MediaPlayer")
        assertEquals(PlayerEngine.System, system.kind)
        assertEquals("MediaPlayer", system.stats().decoder)
    }

    // ---- VLC only: what libVLC does that ExoPlayer does not -------------------------------------

    @Test
    fun `VLC put back after a switch waits for the file's tracks`() {
        val backend = FakeVlcBackend(tracksAtOpen = false)
        val vlc = BackendEngine(backend)
        vlc.prepare(EngineSource.Stream("http://127.0.0.1:1/t/video"), 10_000L)
        val carry = EngineCarry(positionMs = 10_000L, audioLanguage = "fr", subtitleLanguage = "ar", speed = 1.25f)
        assertFalse(vlc.restore(carry))
        backend.listTracks()
        idle()
        assertTrue(vlc.tracks().first { it.selected && it.type == EngineTrack.Type.Audio }.language == "fre")
        assertEquals("ara", vlc.tracks().first { it.selected && it.type == EngineTrack.Type.Subtitle }.language)
        vlc.release()
    }

    @Test
    fun `VLC switched to mid video stands at the carried place before it says Ready`() {
        // The start option dropped (a stream): the engine is sent to the place as it turns Ready.
        val dropped = FakeVlcBackend(ignoresStart = true)
        val vlc = BackendEngine(dropped)
        vlc.play()
        vlc.prepare(EngineSource.Stream("http://127.0.0.1:1/t/video"), 600_000L)
        idle()
        assertEquals(Player.STATE_READY, vlc.player.playbackState)
        assertEquals(600_000L, dropped.timeMs)
        assertEquals(600_000L, vlc.positionMs)
        assertEquals(600_000L, vlc.carry().positionMs)
        vlc.release()

        // Still opening: the place reads as the one asked, never 0, so a way back keeps it.
        val slow = FakeVlcBackend(ignoresStart = true, slowOpen = true)
        val opening = BackendEngine(slow)
        opening.play()
        opening.prepare(EngineSource.Stream("http://127.0.0.1:1/t/video"), 600_000L)
        idle()
        assertEquals(Player.STATE_BUFFERING, opening.player.playbackState)
        assertEquals(0L, slow.timeMs)
        assertEquals(600_000L, opening.positionMs)
        assertEquals(600_000L, opening.carry().positionMs)
        // A seek while opening moves the place it will stand at.
        opening.seekTo(650_000L)
        slow.opened()
        idle()
        assertEquals(Player.STATE_READY, opening.player.playbackState)
        assertEquals(650_000L, opening.positionMs)
        opening.release()

        // A start option honoured is not sought again, and a fresh start at 0 is never sought.
        val honoured = FakeVlcBackend()
        val fine = BackendEngine(honoured)
        fine.prepare(EngineSource.File("/downloads/video.mkv"), 30_000L)
        idle()
        assertEquals(30_000L, fine.positionMs)
        fine.release()
        val fresh = BackendEngine(FakeVlcBackend(ignoresStart = true))
        fresh.prepare(EngineSource.File("/downloads/video.mkv"), 0L)
        idle()
        assertEquals(0L, fresh.positionMs)
        fresh.release()
    }

    @Test
    fun `VLC opens a paused video paused`() {
        val backend = FakeVlcBackend()
        val vlc = BackendEngine(backend)
        vlc.prepare(EngineSource.File("/downloads/video.mkv"), 0L)
        idle()
        // libVLC reads only while it plays, so it was started to open and paused as it began.
        assertTrue(backend.played)
        assertFalse(backend.playing)
        assertEquals(Player.STATE_READY, vlc.player.playbackState)
        vlc.release()
    }

    @Test
    fun `a VLC error reaches the player's listener as a decoding failure`() {
        val backend = FakeVlcBackend()
        val vlc = BackendEngine(backend)
        vlc.prepared()
        var heard: androidx.media3.common.PlaybackException? = null
        vlc.player.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                heard = error
            }
        })
        backend.fail()
        idle()
        assertEquals(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED, heard?.errorCode)
        assertEquals(BackendEngine.VLC_ERROR, heard?.message)
        vlc.release()
    }

    @Test
    fun `the track picker's override picks the VLC track`() {
        val vlc = BackendEngine(FakeVlcBackend()).prepared() as BackendEngine
        val group = vlc.player.currentTracks.groups.first { it.type == C.TRACK_TYPE_AUDIO && !it.isSelected }
        vlc.player.trackSelectionParameters = vlc.player.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
        idle()
        assertTrue(vlc.player.currentTracks.groups.first { it.mediaTrackGroup.id == group.mediaTrackGroup.id }.isSelected)
        vlc.player.trackSelectionParameters = vlc.player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        idle()
        assertTrue(vlc.player.currentTracks.groups.none { it.type == C.TRACK_TYPE_TEXT && it.isSelected })
        vlc.release()
    }

    @Test
    fun `shapes reach libVLC as ratios it reads`() {
        assertNull(BackendEngine.aspectText(null))
        assertNull(BackendEngine.aspectText(0.0))
        assertNull(BackendEngine.aspectText(Double.NaN))
        assertEquals("16:9", BackendEngine.aspectText(16.0 / 9.0))
        assertEquals("4:3", BackendEngine.aspectText(4.0 / 3.0))
        assertEquals("47:20", BackendEngine.aspectText(2.35))
        assertEquals("1:1", BackendEngine.aspectText(1.0))
    }

    // Merged in from VlcSurfaceTest (tests moved unchanged).
    // The video's thumbnail over a video playing in VLC (user report, 2026-12-07).
    //
    // [BackendPlayer] lists no picture track, so a bare PlayerView takes every VLC video for a sound file:
    // once the soundtracks are listed it closes its black shutter over the picture and draws the
    // session's artwork, which is the video's own thumbnail, on top. ExoPlayer lists its picture
    // track and keeps PlayerView's defaults.

    private fun idleVlcSurface() = shadowOf(Looper.getMainLooper()).idle()

    /** The item as the activity hands it to an engine: the session's thumbnail in its metadata. */
    private fun itemWithThumbnail(): MediaItem {
        val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        val metadata = MediaMetadata.Builder()
            .setTitle("video")
            .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
            .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()
        return MediaItem.Builder().setMediaMetadata(metadata).build()
    }

    private fun surfaceFor(engine: Engine): PlayerView {
        val view = PlayerView(ApplicationProvider.getApplicationContext())
        view.drawFor(engine.player)
        view.player = engine.player
        return view
    }

    private val PlayerView.artwork: View get() = findViewById(androidx.media3.ui.R.id.exo_artwork)
    private val PlayerView.shutter: View get() = findViewById(androidx.media3.ui.R.id.exo_shutter)

    @Test
    fun `no thumbnail and no shutter over VLC's picture, after a switch and after its tracks change`() {
        val backend = FakeVlcBackend(tracksAtOpen = false)
        val vlc = BackendEngine(backend)
        vlc.mediaItem = itemWithThumbnail()
        val view = surfaceFor(vlc)
        vlc.play()
        // At the place the engine before it reached, as the in-player switch and the fallback do.
        vlc.prepare(EngineSource.File("/downloads/video.mkv"), 42_000L)
        idleVlcSurface()
        backend.listTracks()
        idleVlcSurface()
        assertTrue("VLC lists its soundtracks", !vlc.player.currentTracks.isEmpty)
        assertNotEquals("the thumbnail is not drawn over VLC's picture", View.VISIBLE, view.artwork.visibility)
        val shutter = view.shutter
        assertTrue(
            "a closed shutter does not hide VLC's picture",
            shutter.visibility != View.VISIBLE || (shutter.background as? ColorDrawable)?.color == Color.TRANSPARENT,
        )
        // The session's artwork arriving later (the full thumbnail, a hidden profile's icon).
        vlc.mediaItem = itemWithThumbnail()
        vlc.metadataChanged()
        idleVlcSurface()
        assertNotEquals("nor once the metadata changes", View.VISIBLE, view.artwork.visibility)
        vlc.release()
    }

    @Test
    fun `ExoPlayer keeps PlayerView's own artwork and shutter`() {
        val exo = ExoEngine(FakeMedia3Player())
        val view = surfaceFor(exo)
        assertEquals(PlayerView.ARTWORK_DISPLAY_MODE_FIT, view.artworkDisplayMode)
        assertEquals(Color.BLACK, (view.shutter.background as? ColorDrawable)?.color)
        exo.release()
    }

    // Merged in from StateChangeOnlyPlayerTest (tests moved unchanged).
    // HX74: the session hears state changes only, not each chunk's "is loading" flip.

    private fun events(vararg flags: Int): Player.Events {
        val set = FlagSet.Builder()
        flags.forEach { set.add(it) }
        return Player.Events(set.build())
    }

    @Test
    fun loadingAloneIsDropped() {
        assertNull(StateChangeOnlyPlayer.withoutNoise(events(Player.EVENT_IS_LOADING_CHANGED)))
    }

    @Test
    fun loadingNextToAStateChangeKeepsTheStateChange() {
        val kept = StateChangeOnlyPlayer.withoutNoise(
            events(Player.EVENT_IS_LOADING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED),
        )
        assertNotNull(kept)
        assertEquals(1, kept!!.size())
        assertEquals(Player.EVENT_PLAYBACK_STATE_CHANGED, kept.get(0))
    }

    @Test
    fun stateChangesPassUntouched() {
        val e = events(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)
        assertSame(e, StateChangeOnlyPlayer.withoutNoise(e))
    }

    // Merged in from SystemBackendTest (tests moved unchanged).
    // The system player engine (T9) over Robolectric's MediaPlayer: it opens at the place asked, plays,
    // seeks, pauses, and a source the platform cannot open ends as a decoding failure on the player
    // (the status sheet then offers HW), never a crash. Real decoding is a device check.

    private fun idleSystemBackend() = shadowOf(Looper.getMainLooper()).idle()

    private fun engine(): BackendEngine =
        BackendEngine(SystemBackend(ApplicationProvider.getApplicationContext()), kind = PlayerEngine.System, decoderName = "MediaPlayer")

    @Test
    fun `opens at the place asked, plays, seeks and pauses`() {
        val path = "/downloads/system-video.mp4"
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(path), ShadowMediaPlayer.MediaInfo(120_000, 0))
        val engine = engine()
        engine.play()
        engine.prepare(EngineSource.File(path), 30_000L)
        idleSystemBackend()
        assertEquals(Player.STATE_READY, engine.player.playbackState)
        assertTrue(engine.isPlaying)
        assertEquals(120_000L, engine.durationMs)
        assertTrue("started near 30 s: ${engine.positionMs}", engine.positionMs >= 30_000L)
        engine.seekTo(60_000L)
        idleSystemBackend()
        assertTrue("moved to 60 s: ${engine.positionMs}", engine.positionMs >= 60_000L)
        engine.speed = 1.5f
        assertEquals(1.5f, engine.speed, 0.001f)
        engine.pause()
        idleSystemBackend()
        assertFalse(engine.isPlaying)
        engine.release()
        engine.release()
    }

    @Test
    fun `a source the platform cannot open is a decoding failure, not a crash`() {
        val engine = engine()
        engine.play()
        engine.prepare(EngineSource.Stream("http://127.0.0.1:1/nothing-registered"), 0L)
        idleSystemBackend()
        val error = engine.player.playerError
        assertNotNull(error)
        assertEquals(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED, error!!.errorCode)
        assertFalse(engine.isPlaying)
        engine.release()
    }

    @Test
    fun `calls before the video is open are kept, never thrown`() {
        val backend = SystemBackend(ApplicationProvider.getApplicationContext())
        backend.seekTo(5_000L)
        backend.pause()
        backend.rate = 2f
        backend.volumePercent = 250
        assertEquals(100, backend.volumePercent)
        assertEquals(-1L, backend.timeMs)
        assertEquals(0L, backend.lengthMs)
        assertTrue(backend.tracks().isEmpty())
        assertFalse(backend.setSpuTrack(1))
        backend.attach(null)
        backend.setVideoTrackEnabled(false)
        backend.release()
    }
}

/** libVLC as its Java binding answers, for [EngineContractTest]. */
class FakeVlcBackend(
    private val tracksAtOpen: Boolean = true,
    /** libVLC on a stream that drops its start option: it opens at 0 whatever was asked. */
    private val ignoresStart: Boolean = false,
    /** Opening takes a while: play() says nothing until [open] is called on the test's side. */
    private val slowOpen: Boolean = false,
) : EngineBackend {
    var played = false
    var playing = false
    private var opened: EngineSource? = null
    private var time = 0L
    private var listed = false
    private val all = listOf(
        BackendTrack(1, EngineTrack.Type.Audio, "Track 1 - [English]", "eng"),
        BackendTrack(2, EngineTrack.Type.Audio, "Track 2 - [French]", "fre"),
        BackendTrack(3, EngineTrack.Type.Subtitle, "Track 1 - [English]", "eng"),
        BackendTrack(4, EngineTrack.Type.Subtitle, "Track 2 - [Arabic]", "ara"),
    )
    override var audioTrack = -1
        private set
    override var spuTrack = -1
        private set
    override var rate = 1f
    override var volumePercent = 100
    override var listener: ((BackendEvent) -> Unit)? = null

    override fun open(source: EngineSource, startMs: Long) {
        opened = source
        time = if (ignoresStart) 0L else startMs
        listed = tracksAtOpen
        if (listed) {
            audioTrack = 1
            spuTrack = 3
        }
    }

    fun listTracks() {
        listed = true
        audioTrack = 1
        spuTrack = 3
        listener?.invoke(BackendEvent.TracksChanged)
    }

    fun fail() = listener?.invoke(BackendEvent.Error) ?: Unit

    /** A slow open comes through: the engine says it is playing. */
    fun opened() {
        listener?.invoke(BackendEvent.Buffering(100f))
        listener?.invoke(BackendEvent.Playing)
    }

    override fun play() {
        played = true
        playing = true
        if (slowOpen) return listener?.invoke(BackendEvent.Opening) ?: Unit
        listener?.invoke(BackendEvent.Opening)
        listener?.invoke(BackendEvent.Buffering(100f))
        listener?.invoke(BackendEvent.Playing)
    }

    override fun pause() {
        playing = false
        listener?.invoke(BackendEvent.Paused)
    }

    override fun stop() {
        playing = false
    }

    override fun seekTo(positionMs: Long) {
        time = positionMs
    }

    override val timeMs: Long get() = time
    override val lengthMs: Long get() = if (opened != null) 3_600_000L else -1L
    override val isPlaying: Boolean get() = playing
    override fun tracks(): List<BackendTrack> = if (listed) all else emptyList()

    override fun setAudioTrack(id: Int): Boolean {
        if (all.none { it.id == id && it.type == EngineTrack.Type.Audio }) return false
        audioTrack = id
        return true
    }

    override fun setSpuTrack(id: Int): Boolean {
        if (id != -1 && all.none { it.id == id && it.type == EngineTrack.Type.Subtitle }) return false
        spuTrack = id
        return true
    }

    override fun addSubtitle(uri: String) = true
    override fun setAspect(ratio: String?) = Unit
    override fun attach(view: android.view.SurfaceView?) = Unit
    override fun setVideoTrackEnabled(enabled: Boolean) = Unit
    var delays = 0L to 0L
    override fun setDelays(audioUs: Long, subtitleUs: Long) {
        delays = audioUs to subtitleUs
    }
    override val videoWidth: Int get() = 1920
    override val videoHeight: Int get() = 1080

    override fun release() {
        playing = false
    }
}

/** ExoPlayer as the overlay sees it, for [EngineContractTest]: state, tracks and overrides. */
@androidx.annotation.OptIn(UnstableApi::class)
class FakeMedia3Player : SimpleBasePlayer(Looper.getMainLooper()) {
    private var item: MediaItem? = null
    private var state = Player.STATE_IDLE
    private var playWhenReady = false
    private var position = 0L
    private var speed = 1f
    private var volume = 1f
    private var parameters = TrackSelectionParameters.DEFAULT

    private val groups = listOf(
        group("a-en", MimeTypes.AUDIO_AAC, "en"),
        group("a-fr", MimeTypes.AUDIO_AAC, "fr"),
        group("t-en", MimeTypes.TEXT_VTT, "en"),
        group("t-ar", MimeTypes.TEXT_VTT, "ar"),
    )

    private fun group(id: String, mime: String, language: String) =
        TrackGroup(id, Format.Builder().setId(id).setSampleMimeType(mime).setLanguage(language).build())

    private fun tracks(): Tracks {
        if (state == Player.STATE_IDLE) return Tracks.EMPTY
        val chosen = parameters.overrides.keys.map { it.id }.toSet()
        return Tracks(
            groups.map { g ->
                val type = g.type
                val off = type in parameters.disabledTrackTypes
                val overridden = groups.any { it.type == type && it.id in chosen }
                val selected = !off && if (overridden) g.id in chosen else g.id == groups.first { it.type == type }.id
                Tracks.Group(g, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
            },
        )
    }

    override fun getState(): State {
        val builder = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (item == null) Player.STATE_IDLE else state)
            .setPlaybackParameters(PlaybackParameters(speed))
            .setVolume(volume)
            .setTrackSelectionParameters(parameters)
        item?.let {
            builder.setPlaylist(listOf(MediaItemData.Builder("fake").setMediaItem(it).setDurationUs(3_600_000_000L).setTracks(tracks()).build()))
                .setCurrentMediaItemIndex(0)
                .setContentPositionMs(position)
        }
        return builder.build()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        item = mediaItems.firstOrNull()
        if (startPositionMs != C.TIME_UNSET) position = startPositionMs
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        state = Player.STATE_READY
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.playWhenReady = playWhenReady
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        position = positionMs.coerceAtLeast(0L)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVolume(volume: Float, volumeOperationType: Int): ListenableFuture<*> {
        this.volume = volume
        return Futures.immediateVoidFuture()
    }

    override fun handleSetTrackSelectionParameters(trackSelectionParameters: TrackSelectionParameters): ListenableFuture<*> {
        parameters = trackSelectionParameters
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        state = Player.STATE_IDLE
        playWhenReady = false
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> = Futures.immediateVoidFuture()
}
