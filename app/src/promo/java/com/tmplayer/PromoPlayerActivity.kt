package com.tmplayer

import androidx.compose.ui.graphics.asImageBitmap
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.tmplayer.i18n.L
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.player.PlayerControls
import com.tmplayer.player.PlayerEpisodes
import com.tmplayer.player.NextUpCard
import com.tmplayer.player.PlayerFeedback
import com.tmplayer.player.label
import com.tmplayer.player.TapZone
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.TrackPickerFragment
import com.tmplayer.player.TrackPickerHost
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.SubtitleTarget
import androidx.media3.common.C

/**
 * Screenshot fixture for the player's overlay. Draws the real controls layout over a demo picture,
 * driven by a stand-in player that sits paused (or playing) at a fixed point in a 44 minute film,
 * so the transport can be captured and checked without a Telegram account or a video file.
 *
 *     adb shell am start -n com.tmplayer.promo/com.tmplayer.PromoPlayerActivity \
 *         [--ez tv true] [--ez playing true] [--es feedback ripple|level|scrub|hold|jump|offer|hint|stutter|passed|ask] [--es lighter 480p]
 *         [--ez nextup true] [--ez menu true] [--ez overflow true] [--ez trickplay true] [--el scrub_at 1265000]
 *         [--es picker subtitles|online] [--ez subtitles true]
 *         [--es online signed_out|signed_in|quota|expired|unavailable|empty|offline|subdl|none|live]
 *         [--ez episodes true] [--es playing S02E02]
 *
 * `episodes` opens the episode list (CP40) over a two season show, `playing` picks the episode it
 * opens on (S01E04 otherwise). The Episodes button is on the row either way; a hold or long press
 * on a row really marks it, in memory.
 *
 * `nextup` raises the next-up card over the bare picture, `menu` More options (the side panel),
 * `jump` the remote's side figure for a ten second jump. The stand-in player really plays and
 * pauses, so on a television OK on the focused bar and the play key show the paused cue.
 *
 * Nothing here exists in a release build.
 */
@UnstableApi
class PromoPlayerActivity : FragmentActivity(), TrackPickerHost {

    private var controls: PlayerControls? = null
    private var standIn: StandInPlayer? = null
    private var delays = SyncDelays()
    private var style = SubtitleStyle()

    override val player: Player? get() = standIn
    override fun syncDelaysNow() = delays
    override fun stepDelay(trackType: Int, direction: Int) {
        delays = delays.copy(subtitleMs = if (direction == 0) 0 else SyncDelays.step(delays.subtitleMs, direction))
    }
    override fun subtitleStyleNow() = style
    override fun changeSubtitleStyle(style: SubtitleStyle) {
        this.style = style
    }
    override suspend fun onlineTarget() = SubtitleTarget(
        fileName = "Coastal walk - Night Ferry.mp4",
        sizeBytes = 140_000_000,
        hash = "8e245d9679d31e12",
        languages = OnlineSubtitles.languagesFor(null),
    )
    override fun attachOnlineSubtitle(file: java.io.File, label: String) {
        android.widget.Toast.makeText(this, L.tracksFileLoaded(label), android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = intent.getBooleanExtra("tv", false)
        // `--ez tv false` answers "phone" even on a television, for the phone-shaped captures taken
        // on the TV emulator with `wm size`; without the extra the hardware decides.
        if (intent.hasExtra("tv")) FormFactor.override(tv)
        promoLanguage(intent.getStringExtra("lang"))
        PromoOnline.install(applicationContext, intent.getStringExtra("online"))
        setContentView(R.layout.activity_player)
        findViewById<View>(android.R.id.content).layoutDirection = com.tmplayer.player.layoutDirectionFor(com.tmplayer.i18n.Translator.messages.rtl)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())

        findViewById<View>(R.id.status_overlay).visibility = View.GONE
        findViewById<FrameLayout>(R.id.playback_container).addView(
            ImageView(this).apply {
                setImageResource(R.drawable.promo_harbour_lines_backdrop)
                scaleType = ImageView.ScaleType.CENTER_CROP
            },
        )

        val player = StandInPlayer(
            playing = intent.getBooleanExtra("playing", false),
            withSubtitles = intent.getBooleanExtra("subtitles", false),
        )
        val controls = PlayerControls(
            root = findViewById(R.id.player_root),
            isTv = tv,
            player = { player },
            onVisibility = {},
            onTogglePlay = { player.playWhenReady = !player.playWhenReady },
            onPickSubtitles = {
                TrackPickerFragment.show(supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT)
            },
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
            onEpisodes = { openPromoEpisodes() },
        )
        // The TV's wall clock reads the device's time, so a capture would carry whatever minute it
        // was taken; this pins the controls' clock to 9:30, the time the Play shots' status bars
        // show (Android's marketing time).
        findViewById<android.widget.TextView>(R.id.controls_clock)?.let { clock ->
            val pinned = "9:30"
            clock.text = pinned
            clock.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (s?.toString() != pinned) clock.text = pinned
                }
            })
        }
        controls.setEpisodesAvailable(true)
        controls.setTitle("Coastal walk", "Part 4 · Outdoor Walks")
        controls.setEpisodes(demoEpisode(3), demoEpisode(5), L.playerPreviousUp("Part 3"), L.playerNextUp("Part 5"), "Part 3", "Part 5")
        controls.timeoutMs = 0
        // `--ez trickplay true`: scrub thumbnails from a fake download of the first 1,520 seconds,
        // the same run the bar draws as buffered, so a D-pad scrub shows pictures up to there and
        // none past it. `--el scrub_at <ms>` pins one up at that point for a still.
        if (intent.getBooleanExtra("trickplay", false) &&
            com.tmplayer.data.DeviceQuirks.trickplayMemory(this)
        ) {
            controls.thumbnails = PromoThumbnails(this)
        }
        controls.show()
        // `--ez loader true`: the pre-roll loader over everything, with the sample film's art
        // standing in for the online metadata, as the desktop's PlayerLoaderRenderTest draws it.
        if (intent.getBooleanExtra("loader", false)) showPromoLoader(tv)
        this.controls = controls
        standIn = player
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = controls.onPlayingChanged()
        })

        val feedback = PlayerFeedback(findViewById(R.id.player_root), findViewById(R.id.overlay_container))
        val root = findViewById<View>(R.id.player_root)
        root.postDelayed({
            when (intent.getStringExtra("feedback")) {
                "ripple" -> {
                    controls.hideNow()
                    feedback?.seekStep(TapZone.Right, 30, root.width * 0.8f, root.height * 0.5f)
                }
                "level" -> {
                    controls.hideNow()
                    feedback?.level(left = false, fraction = 0.6f, brightness = false)
                }
                "scrub" -> {
                    controls.hideNow()
                    feedback?.scrub(95_000, 1_360_000, 2_634_000)
                }
                "hold" -> {
                    controls.hideNow()
                    feedback?.holdStarted(2f)
                }
                "jump" -> {
                    controls.hideNow()
                    feedback.jump(TapZone.Right, 10)
                }
                "offer" -> {
                    controls.hideNow()
                    feedback.offer(L.playerResumingFrom("13:54"), L.playerStartOver) {}
                }
                // HX2's lines: the watchdog's offer, the smoother copy played instead, and the
                // question before a copy too heavy for this device.
                "stutter" -> {
                    controls.hideNow()
                    feedback.offer(
                        L.playerStutterOffer(quality = "smaller copy", device = if (tv) "tv" else "phone"),
                        L.playerStutterSwitch,
                        holdMs = 60_000L,
                        focus = tv,
                    ) {}
                }
                "passed" -> {
                    controls.hideNow()
                    feedback.offer(
                        L.playerSmootherCopyPlaying(quality = "smaller copy", heavy = "original", device = if (tv) "tv" else "phone"),
                        L.commonChange,
                        holdMs = 60_000L,
                        focus = tv,
                    ) {}
                }
                "ask" -> {
                    controls.hideNow()
                    com.tmplayer.player.PlayerSheets(this, findViewById(R.id.player_root)) {}.showHeavyAsk(
                        "AV1 10-bit",
                        if (tv) "tv" else "phone",
                        intent.getStringExtra("lighter"),
                    ) { _, _ -> }
                }
                "hint" -> {
                    controls.hideNow()
                    // As the first playback says it: the remote's keys on a television, the
                    // gestures that are on (one line each) with "Got it" on a phone.
                    if (tv) {
                        feedback.message(L.playerRemoteHint, holdMs = 60_000L)
                    } else {
                        feedback.offer(
                            com.tmplayer.player.FirstRunHint.phone(com.tmplayer.player.TouchPrefs(), L).joinToString("\n"),
                            L.commonGotIt,
                            holdMs = 60_000L,
                        ) {}
                    }
                }
            }
            val pinned = intent.getLongExtra("scrub_at", -1L)
            if (pinned >= 0 && controls.thumbnails != null) {
                controls.previewPinned = true
                controls.preview(pinned)
            }
            if (intent.getBooleanExtra("nextup", false)) {
                controls.hideNow()
                val card = NextUpCard(
                    root = findViewById(R.id.player_root),
                    below = findViewById(R.id.overlay_container),
                    tv = tv,
                    onHide = {},
                    onPlay = {},
                )
                card.show("Part 5", 12)
                if (tv) card.play.requestFocus()
            }
            if (intent.getBooleanExtra("episodes", false)) openPromoEpisodes()
            // `--ez menu true` (or `overflow`, its old name on the phone): More options, the panel
            // the player's ⋮ opens, over a stand-in for the player's state.
            if (intent.getBooleanExtra("menu", false) || intent.getBooleanExtra("overflow", false)) {
                com.tmplayer.player.PlayerMorePanel(this, findViewById(R.id.player_root), PromoMoreHost(tv)).open()
            }
            // `--es picker subtitles` opens the subtitle picker, `online` its "Search online" list.
            when (intent.getStringExtra("picker")) {
                "subtitles" -> TrackPickerFragment.show(supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT)
                "online" -> TrackPickerFragment.show(supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT, online = true)
            }
        }, 600)
    }

    /** The two remote keys the paused cue answers: OK on the focused bar, and play or pause. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                    if (controls?.okOnTimeBar() == true) return true
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    standIn?.let { it.playWhenReady = !it.playWhenReady }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showPromoLoader(tv: Boolean) {
        fun art(id: Int) = android.graphics.BitmapFactory.decodeResource(resources, id).asImageBitmap()
        val content = com.tmplayer.ui.player.LoaderContent(
            words = com.tmplayer.ui.player.LoaderWords(
                title = "Trip to the coast",
                line = "27m",
                overview = com.tmplayer.promo.PromoCatalog.film("quiet_orbit").overview,
            ),
            backdrop = art(R.drawable.promo_quiet_orbit_backdrop),
            poster = art(R.drawable.promo_quiet_orbit_backdrop),
        )
        findViewById<FrameLayout>(R.id.player_root).addView(
            androidx.compose.ui.platform.ComposeView(this).apply {
                setContent {
                    com.tmplayer.ui.theme.TmMaterialTheme(dark = true) {
                        com.tmplayer.ui.player.PlayerLoader(
                            content = content,
                            progress = 0.42f,
                            status = L.playerResumingFrom("13:54"),
                            note = L.playerCachingRate("160 KB/s"),
                            tv = tv,
                        )
                    }
                }
            },
        )
    }

    // ---- the episode list (CP40) -------------------------------------------------------------

    private val promoWatched = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Unit>>(
        mapOf(key(1, 1) to Unit, key(1, 2) to Unit),
    )
    private val promoProgress = kotlinx.coroutines.flow.MutableStateFlow(
        mapOf(key(1, 3) to com.tmplayer.data.WatchPoint(1_300_000, 2_634_000)),
    )
    private var promoAutoplay = true

    private fun key(season: Int, episode: Int) = com.tmplayer.data.SettingsStore.progressKey(1, (season * 100 + episode).toLong())

    private val coastNames = listOf(
        "Low Tide", "The Lighthouse", "Fog Bank", "Night Ferry", "Salt Marsh", "Gulls", "Breakwater", "Spring Tide",
    )

    private val coast: List<MediaItem> by lazy {
        (1..8).map { coastEpisode(1, it) } + (1..4).map { coastEpisode(2, it) }
    }

    private fun coastEpisode(season: Int, number: Int) = MediaItem(
        chatId = 1, messageId = (season * 100 + number).toLong(), fileId = season * 100 + number,
        title = "Coastal walk - Part $number ${coastNames[(number - 1 + (season - 1) * 3) % coastNames.size]}",
        sizeBytes = 140_000_000, durationSec = 2634, mimeType = "video/mp4", thumbnailFileId = 0,
        miniThumbnail = null, date = season * 100 + number,
        fileName = "Coastal walk - Part $number - ${coastNames[(number - 1 + (season - 1) * 3) % coastNames.size]}.mp4",
    )

    private val promoPlaying: MediaItem by lazy {
        val part = intent.getStringExtra("playing") ?: "Part 4"
        coast.firstOrNull { part in it.fileName } ?: coast[3]
    }

    private val promoEpisodes: PlayerEpisodes by lazy {
        PlayerEpisodes(
            activity = this,
            root = findViewById(R.id.player_root),
            progress = promoProgress,
            watched = promoWatched,
            actions = com.tmplayer.ui.player.EpisodesActions(
                onPlay = { promoEpisodes.close() },
                onToggleWatched = { item ->
                    val k = com.tmplayer.data.SettingsStore.progressKey(item.chatId, item.messageId)
                    promoWatched.value = if (k in promoWatched.value) promoWatched.value - k else promoWatched.value + (k to Unit)
                },
                onAutoplay = { promoAutoplay = it; refreshPromoEpisodes() },
            ),
            onClosed = {
                controls?.show()
                controls?.focusEpisodes()
            },
        )
    }

    private fun promoEpisodesState(): com.tmplayer.ui.player.EpisodesState? {
        val steps = com.tmplayer.data.EpisodeNeighbours.around(promoPlaying, coast)
        val series = steps.series ?: return null
        return com.tmplayer.ui.player.EpisodesState(
            series = series,
            playing = promoPlaying,
            previous = steps.previous,
            previousLabel = steps.previousTag?.let { L.playerPreviousUp(it.label) },
            next = steps.next,
            nextLabel = steps.nextTag?.let { L.playerNextUp(it.label) },
            previousCode = steps.previousTag?.code,
            nextCode = steps.nextTag?.code,
            autoplay = promoAutoplay,
        )
    }

    private fun openPromoEpisodes() {
        promoEpisodesState()?.let(promoEpisodes::open)
    }

    private fun refreshPromoEpisodes() {
        promoEpisodesState()?.let(promoEpisodes::update)
    }

    private fun demoEpisode(number: Int) = MediaItem(
        chatId = 1, messageId = number.toLong(), fileId = number, title = "Coastal walk - Part $number",
        sizeBytes = 0, durationSec = 2634, mimeType = "video/mp4", thumbnailFileId = 0,
        miniThumbnail = null, date = 0, fileName = "Coastal walk - Part $number.mp4",
    )

    /**
     * Scrub thumbnails for the stand-in film: the demo pictures in turn, one per 10 second slot,
     * answered through the same [Trickplay.covered] rule the real frames use, over a fake download
     * of the first 1,520 seconds of a 1.4 GB file.
     */
    private class PromoThumbnails(private val activity: FragmentActivity) : com.tmplayer.player.ScrubThumbnails {
        private val pictures = intArrayOf(
            R.drawable.promo_harbour_lines_backdrop, R.drawable.demo_forest, R.drawable.demo_workshop,
            R.drawable.demo_kitchen, R.drawable.demo_birthday, R.drawable.demo_tutorial,
        )
        private val size = 1_400_000_000L
        private val duration = 2_634_000L
        private val spans = listOf(com.tmplayer.data.Trickplay.Span(0, size * 1_520_000 / duration))

        override fun request(positionMs: Long, onFrame: (com.tmplayer.player.ScrubFrame?) -> Unit) {
            if (!com.tmplayer.data.Trickplay.covered(positionMs, duration, size, spans, complete = false)) {
                onFrame(null)
                return
            }
            val at = com.tmplayer.data.Trickplay.bucketMs(positionMs)
            val slot = (at / com.tmplayer.data.Trickplay.STEP_MS).toInt()
            val bitmap = android.graphics.BitmapFactory.decodeResource(activity.resources, pictures[slot % pictures.size])
            onFrame(bitmap?.let { com.tmplayer.player.ScrubFrame(it, at, exact = true) })
        }

        override fun release() = Unit
    }

    /**
     * Paused 21 minutes into a 44 minute film, with a little over half of it downloaded. With
     * [withSubtitles], two subtitle tracks (English, Malayalam) that the picker really switches.
     */
    private class StandInPlayer(
        private var playing: Boolean,
        private val withSubtitles: Boolean = false,
    ) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var params: TrackSelectionParameters = TrackSelectionParameters.DEFAULT
        private val subtitleGroup = TrackGroup(
            "subtitles",
            Format.Builder().setId("en").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("en").build(),
            Format.Builder().setId("ml").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("ml").build(),
        )

        private fun tracks(): Tracks {
            if (!withSubtitles) return Tracks.EMPTY
            val off = C.TRACK_TYPE_TEXT in params.disabledTrackTypes
            val chosen = params.overrides[subtitleGroup]?.trackIndices
            val selected = BooleanArray(subtitleGroup.length) { !off && (chosen?.contains(it) ?: (it == 0)) }
            return Tracks(listOf(Tracks.Group(subtitleGroup, false, IntArray(subtitleGroup.length) { C.FORMAT_HANDLED }, selected)))
        }

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setTrackSelectionParameters(params)
            .setPlaylist(listOf(MediaItemData.Builder("demo").setDurationUs(2_634_000_000L).setTracks(tracks()).build()))
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_READY)
            .setContentPositionMs(1_265_000)
            .setContentBufferedPositionMs(PositionSupplier.getConstant(1_520_000))
            .build()

        /** A committed scrub lands nowhere: the stand-in stays where it is, and does not crash. */
        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> =
            Futures.immediateVoidFuture()

        override fun handleSetTrackSelectionParameters(parameters: TrackSelectionParameters): ListenableFuture<*> {
            params = parameters
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            playing = playWhenReady
            return Futures.immediateVoidFuture()
        }
    }
}

/** The More panel's stand-in for the player: a video playing, nothing marked yet. */
private class PromoMoreHost(override val tv: Boolean) : com.tmplayer.player.PlayerMoreHost {
    private var shape = com.tmplayer.player.VideoScale.Fit
    private var speed = 1f
    private var boost = false
    override fun title() = "Coastal walk - Part 4"
    override fun sideways() = true
    override fun phoneEntries() = com.tmplayer.player.PlayerMenu.phoneEntries(
        pictureInPicture = true,
        openInAnotherApp = true,
        saveToDownloads = true,
        markWatched = true,
        saveFrame = true,
        pictureShape = true,
    )
    override fun tvEntries() = com.tmplayer.player.PlayerMenu.tvEntries(
        pictureInPicture = true,
        saveToDownloads = true,
        markWatched = true,
        pictureShape = true,
    )
    override fun shape() = shape
    override fun speed() = speed
    override fun skipSilence() = false
    override fun stereo() = com.tmplayer.player.Stereo3d.OFF
    override fun stereoTagged(): com.tmplayer.player.Stereo3d.Layout? = null
    override fun stereoDetail(): String? = null
    override fun volumeBoost() = boost
    override fun nightMode() = false
    override fun evenVolume() = true
    override fun sleepDetail(): String? = null
    override fun sleepChoice(): Int? = null
    override fun loop(): com.tmplayer.player.AbLoop? = null
    override fun chapter(): String? = null
    override fun watched() = false
    override fun bookmarks(): com.tmplayer.player.BookmarkSheetActions? = null
    override fun playbackDetails() = "Coastal walk - Part 4" to listOf("1920 x 1080, 23.976 fps", "Video codec: avc")
    override fun onPhoneEntry(entry: com.tmplayer.player.PhoneMenuEntry) {
        if (entry == com.tmplayer.player.PhoneMenuEntry.VolumeBoost) boost = !boost
    }
    override fun onTvEntry(entry: com.tmplayer.player.PlayerMenuEntry) {
        if (entry == com.tmplayer.player.PlayerMenuEntry.VolumeBoost) boost = !boost
    }
    override fun setShape(scale: com.tmplayer.player.VideoScale) {
        shape = scale
    }
    override fun setSpeed(speed: Float) {
        this.speed = speed
    }
    override fun setSkipSilence(on: Boolean) = Unit
    override fun setStereo(next: com.tmplayer.player.Stereo3d) = null to next
    override fun setSleep(minutes: Int?) = Unit
    override fun closed() = Unit
}
