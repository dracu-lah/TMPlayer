package com.tmplayer.demo

import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.hasPictureInPicture
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.platform.Logger
import com.tmplayer.player.BackgroundPlayback
import com.tmplayer.player.PauseControls
import com.tmplayer.player.PauseRow
import com.tmplayer.player.PhoneMenuEntry
import com.tmplayer.player.PictureInPictureRules
import com.tmplayer.player.PipActions
import com.tmplayer.player.PlaybackService
import com.tmplayer.player.PlaybackSpeed
import com.tmplayer.player.PlayerControls
import com.tmplayer.player.PlayerFeedback
import com.tmplayer.player.PlayerMenuEntry
import com.tmplayer.player.PlayerMoreHost
import com.tmplayer.player.PlayerMorePanel
import com.tmplayer.player.PlayerRemoteKeys
import com.tmplayer.player.PlayerSheets
import com.tmplayer.player.Skip
import com.tmplayer.player.Stereo3d
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.TapZone
import com.tmplayer.player.TouchPrefs
import com.tmplayer.player.TrackPickerFragment
import com.tmplayer.player.TrackPickerHost
import com.tmplayer.player.VideoScale
import com.tmplayer.player.layoutDirectionFor
import kotlinx.coroutines.launch

/**
 * The demo's player (CP35): one sample video over HTTPS, or from the demo's downloads, on the real
 * player's overlay (`activity_player`, [PlayerControls]). It has a media session, hands the sound
 * to [PlaybackService] when left with background audio on, goes into the corner window on a phone,
 * and takes the remote as docs/agents/tv-keys.md's "Player" columns say. It reads no Telegram
 * session and writes nothing: no resume place, no preview frames, no Watch Next; delays, the
 * subtitle style, speed and shape live as long as it does. The clip's credit (CC BY) is the
 * title's second line and the loading card's text.
 */
@UnstableApi
open class DemoPlayerActivity : FragmentActivity(), TrackPickerHost {

    private lateinit var clip: DemoClip
    private var playing: Player? = null
    private var session: MediaSession? = null
    private var surface: PlayerView? = null
    private var controls: PlayerControls? = null
    private var feedback: PlayerFeedback? = null
    private var sheets: PlayerSheets? = null
    private var morePanel: PlayerMorePanel? = null
    private var pipReceiver: BroadcastReceiver? = null

    private lateinit var statusOverlay: View

    /** The transport row is up. */
    @VisibleForTesting
    internal val rowUp: Boolean get() = controls?.visible == true

    /** The card is up for a failure, with Try again and Back. */
    @VisibleForTesting
    internal var failed = false
        private set

    private var tv = false
    @VisibleForTesting
    internal var backgroundAudio = false
        private set
    private var pipOnLeave = true
    private var inPictureInPicture = false
    /** When the corner window last closed, null while it never has. */
    private var pictureInPictureEndedAt: Long? = null
    private var inBackground = false
    private var videoHidden = false
    private var lastJumpAt = 0L

    /** The key whose press this screen took, so its release does not reach anything else. */
    private var keyTaken: Int? = null

    private var scale = VideoScale.Fit
    private var speed = 1f
    private var delays = SyncDelays()
    private var style = SubtitleStyle()

    override val player: Player? get() = playing
    override fun syncDelaysNow() = delays
    override fun stepDelay(trackType: Int, direction: Int) {
        delays = if (trackType == C.TRACK_TYPE_AUDIO) {
            delays.copy(audioMs = if (direction == 0) 0 else SyncDelays.step(delays.audioMs, direction))
        } else {
            delays.copy(subtitleMs = if (direction == 0) 0 else SyncDelays.step(delays.subtitleMs, direction))
        }
    }
    override fun subtitleStyleNow() = style
    override fun changeSubtitleStyle(style: SubtitleStyle) {
        this.style = style
    }

    /** No online subtitles in the demo: the search answers with nothing, and asks no server. */
    override suspend fun onlineTarget(): com.tmplayer.online.SubtitleTarget? = null
    override fun attachOnlineSubtitle(file: java.io.File, label: String) = Unit

    override fun onCreate(savedInstanceState: Bundle?) {
        // No fragment comes back on its own: a picker restored without its player has nothing to show.
        super.onCreate(null)
        // Back after the process ended inside the demo: the demo screen under this one opens it
        // again, and the stores this player reads are only the demo's once it has.
        val wanted = DemoClips.all.firstOrNull { it.slug == intent.getStringExtra(EXTRA_SLUG) }
        if (!DemoSession.active.value || wanted == null) {
            finish()
            return
        }
        clip = wanted
        DemoSession.attach(this)
        tv = FormFactor.isTv(this)
        setContentView(R.layout.activity_player)
        findViewById<View>(android.R.id.content).layoutDirection = layoutDirectionFor(Translator.messages.rtl)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        statusOverlay = findViewById(R.id.status_overlay)
        buildOverlay()
        if (!tv) followSettings()
        start()
    }

    private fun buildOverlay() {
        val root = findViewById<FrameLayout>(R.id.player_root)
        findViewById<Button>(R.id.status_retry).apply {
            text = L.commonTryAgain
            setOnClickListener { retry() }
        }
        findViewById<Button>(R.id.status_back).apply {
            text = L.playerGoBack
            setOnClickListener { finish() }
        }
        val controls = PlayerControls(
            root = root,
            isTv = tv,
            player = { playing },
            onVisibility = {},
            onTogglePlay = ::togglePlayback,
            onPickSubtitles = { TrackPickerFragment.show(supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT) },
            onPickAudio = { TrackPickerFragment.show(supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_AUDIO) },
            onPickSpeed = { sheets?.showSpeed(speed, ::applySpeed) },
            onCycleOrientation = {},
            onPlayEpisode = {},
            onBack = ::finish,
            onMore = { morePanel?.open() },
            onCycleShape = { applyScale(scale.next()) },
            onSeekButton = { forward -> jump(forward, Skip.BUTTON_MS) },
        )
        controls.lockAvailable = false
        controls.setRotateAvailable(false)
        controls.setSeekStep(Skip.buttonSeconds(TouchPrefs().doubleTapMs, tv))
        controls.setTitle(clip.title, clip.credit)
        this.controls = controls
        feedback = PlayerFeedback(root, findViewById(R.id.overlay_container))
        sheets = PlayerSheets(this, root) { if (tv) controls.focusRow() }
        morePanel = PlayerMorePanel(this, root, moreHost)
    }

    /** Background audio and the corner window on leaving, from the demo's copy of the settings. */
    private fun followSettings() {
        val settings = SettingsStore(this)
        lifecycleScope.launch {
            val _ = runCatching { settings.backgroundAudio.collect { backgroundAudio = it } }
        }
        lifecycleScope.launch {
            val _ = runCatching {
                settings.pictureInPictureOnLeave.collect {
                    pipOnLeave = it
                    updatePictureInPictureParams()
                }
            }
        }
        // Android 8 to 10 draw no buttons in the corner window themselves.
        if (PipActions.wanted() && hasPictureInPicture()) {
            pipReceiver = runCatching { PipActions.register(this, ::onPipButton) }.getOrNull()
        }
    }

    private fun start() {
        val source = DemoPlayback.sourceFor(this, clip)
        if (source == null) {
            showFailure()
            return
        }
        showLoading()
        val player = createPlayer(source)
        player.addListener(listener)
        player.setMediaItem(mediaItem(source), DemoLibrary.startMs(clip, intent.getBooleanExtra(EXTRA_FROM_START, false)))
        player.prepare()
        player.playWhenReady = true
        playing = player
        attachSurface(player)
        session = runCatching {
            // profile-notifications: the demo has no profile; its media session is its own and ends with the player
            MediaSession.Builder(this, player).setId("tmplayer-demo-${clip.slug}-${System.identityHashCode(this)}-${SystemClock.elapsedRealtime()}").build()
        }.onFailure { Logger.w(TAG, "no media session for ${clip.slug}", it) }.getOrNull()
        Logger.i(TAG, "playing ${clip.slug} from ${if (source is DemoPlayback.Source.Local) "the download" else "the server"}")
    }

    /** The clip with its name and picture, which the media notification and the lock screen show. */
    private fun mediaItem(source: DemoPlayback.Source): MediaItem {
        val metadata = MediaMetadata.Builder().setTitle(clip.title).setDisplayTitle(clip.title)
        DemoPictures.id(clip.picture)?.let { metadata.setArtworkUri(Uri.parse("android.resource://$packageName/$it")) }
        // profile-notifications: the demo has no profile; this is the clip's own title and picture
        return MediaItem.Builder().setMediaId(clip.slug).setUri(source.uri).setMediaMetadata(metadata.build()).build()
    }

    /** The player for [source]; a test hands in its own. */
    @VisibleForTesting
    internal open fun createPlayer(source: DemoPlayback.Source): Player = ExoPlayer.Builder(this)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DemoPlayback.dataSourceFactory(this, source)))
        .setSeekBackIncrementMs(Skip.BACK_MS)
        .setSeekForwardIncrementMs(Skip.FORWARD_MS)
        .setHandleAudioBecomingNoisy(true)
        .build()

    private fun attachSurface(player: Player) {
        val view = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            subtitleView?.visibility = View.GONE
            this.player = player
            // A tap on the picture raises or lowers the row, as in the real player.
            setOnClickListener { controls?.toggle() }
        }
        findViewById<FrameLayout>(R.id.playback_container).addView(view)
        surface = view
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && !failed && cardUp()) {
                statusOverlay.visibility = View.GONE
                // The row comes up once with the name and the credit line (CC BY), then goes by itself.
                if (!inPictureInPicture) controls?.show()
                updatePictureInPictureParams()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controls?.onPlayingChanged()
            if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            updatePictureInPictureParams()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (inBackground) PlaybackService.setPlayWhenReady(playWhenReady)
            pauseRow.changed(playWhenReady, endOfItem = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        }

        override fun onPlayerError(error: PlaybackException) {
            Logger.w(TAG, "${clip.slug} could not play: ${error.errorCodeName}", error)
            showFailure()
        }
    }

    // ---- the card: loading, and a failure with Try again and Back ----------------------------

    private fun showLoading() {
        failed = false
        statusOverlay.visibility = View.VISIBLE
        DemoPictures.id(clip.picture)?.let { picture ->
            findViewById<ImageView>(R.id.status_art).apply {
                setImageResource(picture)
                visibility = View.VISIBLE
            }
            // The art is dimmed so the words over it stay readable, as in the real player.
            findViewById<View>(R.id.status_scrim).visibility = View.VISIBLE
        }
        findViewById<View>(R.id.status_icon).visibility = View.GONE
        findViewById<View>(R.id.status_name).visibility = View.GONE
        findViewById<TextView>(R.id.status_title).text = clip.title
        findViewById<TextView>(R.id.status_text).text = clip.credit
        findViewById<View>(R.id.status_spinner).visibility = View.VISIBLE
        findViewById<View>(R.id.status_progress).visibility = View.GONE
        findViewById<View>(R.id.status_detail).visibility = View.GONE
        findViewById<View>(R.id.status_retry).visibility = View.GONE
        findViewById<View>(R.id.status_back).visibility = View.GONE
    }

    private fun showFailure() {
        failed = true
        // Out of sight the sound has stopped: the card waits for the viewer.
        endBackground()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controls?.hideNow()
        morePanel?.closeNow()
        statusOverlay.visibility = View.VISIBLE
        findViewById<View>(R.id.status_icon).visibility = View.VISIBLE
        findViewById<TextView>(R.id.status_name).apply {
            text = clip.title
            visibility = View.VISIBLE
        }
        findViewById<TextView>(R.id.status_title).text = L.playerCantPlay
        findViewById<TextView>(R.id.status_text).text = L.demoPlayFailed
        findViewById<View>(R.id.status_spinner).visibility = View.GONE
        findViewById<View>(R.id.status_progress).visibility = View.GONE
        findViewById<View>(R.id.status_detail).visibility = View.GONE
        val retry = findViewById<Button>(R.id.status_retry).apply {
            visibility = View.VISIBLE
            setBackgroundResource(R.drawable.bg_control_pill_primary)
            setTextColor(getColorStateList(R.color.player_primary_text))
        }
        findViewById<View>(R.id.status_back).visibility = View.VISIBLE
        retry.requestFocus()
        updatePictureInPictureParams()
    }

    /** Try again: the same clip from where it stopped, from the download if one finished meanwhile. */
    private fun retry() {
        val player = playing
        val source = DemoPlayback.sourceFor(this, clip)
        if (player == null || source == null) {
            releasePlayer()
            start()
            return
        }
        if (player.currentMediaItem?.localConfiguration?.uri != source.uri) {
            // A download finished since the failure: play the file, from the same place.
            val at = player.currentPosition
            releasePlayer()
            start()
            playing?.seekTo(at)
            return
        }
        showLoading()
        player.prepare()
        player.playWhenReady = true
    }

    // ---- playing --------------------------------------------------------------------------------

    private fun togglePlayback() {
        val player = playing ?: return
        if (failed) return
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0)
            player.play()
            return
        }
        val resumes = PauseControls.pressResumes(
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            buffering = player.playbackState == Player.STATE_BUFFERING,
        )
        if (resumes) player.play() else pause()
    }

    /** A pause the viewer asked for: the row comes up first, with the play disc, as in the real player. */
    private fun pause() {
        pauseRow.raiseForPause()
        playing?.pause()
    }

    private val pauseRow = PauseRow(
        controls = { controls },
        controlsUp = { rowUp },
        blocked = { cardUp() || inPictureInPicture },
        stillWatching = { false },
        underPanel = { morePanel?.isOpen == true || TrackPickerFragment.isOpen(supportFragmentManager) },
        pausedNow = { playing?.playWhenReady == false },
        sayPaused = { feedback?.message(L.commonPause) },
    )

    private fun jump(forward: Boolean, stepMs: Long) {
        val player = playing ?: return
        if (failed) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + if (forward) stepMs else -stepMs).coerceIn(0L, duration))
        feedback?.jump(if (forward) TapZone.Right else TapZone.Left, stepMs / 1000)
    }

    /** A remote's jump: ten seconds on a television, ramped while held, stale repeats dropped. */
    private fun jumpFromRemote(forward: Boolean, event: KeyEvent) {
        val player = playing ?: return
        val now = SystemClock.uptimeMillis()
        val step = PlayerRemoteKeys.pictureStepMs(
            repeatCount = event.repeatCount,
            baseMs = PlayerRemoteKeys.remoteBaseMs(forward, tv),
            eventMs = event.eventTime,
            nowMs = now,
            lastJumpMs = lastJumpAt,
            durationMs = player.duration.coerceAtLeast(0L),
        )
        if (step <= 0L) return
        lastJumpAt = now
        jump(forward, step)
    }

    private fun applySpeed(value: Float) {
        speed = value
        playing?.setPlaybackSpeed(value)
        controls?.showSpeed(value)
        feedback?.message(PlaybackSpeed.label(value))
    }

    private fun applyScale(next: VideoScale) {
        scale = next
        val view = surface ?: return
        view.resizeMode = next.resizeMode
        val frame = view.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame) as? AspectRatioFrameLayout
        val size = playing?.videoSize
        val natural = if (size != null && size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 0f
        frame?.setAspectRatio(next.ratio?.toFloat() ?: natural)
        controls?.setShape(next, animate = true)
        feedback?.message(next.label)
    }

    // ---- the remote ----------------------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // More options or a picker up: every key is theirs.
        if (morePanel?.isOpen == true || TrackPickerFragment.isOpen(supportFragmentManager)) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && keyTaken == event.keyCode) {
            keyTaken = null
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        val cardUp = statusOverlay.visibility == View.VISIBLE
        val first = event.repeatCount == 0
        when (DemoPlayback.keyAction(event.keyCode, tv, rowUp, cardUp)) {
            DemoPlayback.KeyAction.Pass -> {
                // OK on the focused bar plays or pauses, as on the real player's row.
                val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
                if (tv && ok && rowUp && !cardUp && first && controls?.okOnTimeBar() == true) return take(event)
                return super.dispatchKeyEvent(event)
            }
            DemoPlayback.KeyAction.Toggle -> if (first) togglePlayback()
            DemoPlayback.KeyAction.Play -> playing?.play()
            DemoPlayback.KeyAction.Pause -> pause()
            DemoPlayback.KeyAction.JumpBack -> jumpFromRemote(forward = false, event = event)
            DemoPlayback.KeyAction.JumpForward -> jumpFromRemote(forward = true, event = event)
            DemoPlayback.KeyAction.ShowRow -> controls?.show()
            DemoPlayback.KeyAction.ShowRowOnButtons -> controls?.show(focusButtons = true)
            DemoPlayback.KeyAction.HideRow -> controls?.hideAnimated()
            DemoPlayback.KeyAction.Leave -> if (first) finish()
        }
        return take(event)
    }

    private fun take(event: KeyEvent): Boolean {
        keyTaken = event.keyCode
        return true
    }

    // ---- picture in picture (phone) -------------------------------------------------------------

    private fun cardUp() = statusOverlay.visibility == View.VISIBLE

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (tv || !hasPictureInPicture()) return
        val enters = PictureInPictureRules.entersOnLeaveHint(
            sdk = Build.VERSION.SDK_INT,
            settingOn = pipOnLeave,
            tv = false,
            playing = playing?.isPlaying == true,
            casting = false,
            sheetUp = cardUp(),
        )
        if (enters) {
            val _ = runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
        }
    }

    private fun updatePictureInPictureParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !PipActions.wanted()) return
        if (tv || !hasPictureInPicture() || isFinishing) return
        val _ = runCatching { setPictureInPictureParams(pictureInPictureParams()) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun pictureInPictureParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(
                PictureInPictureRules.autoEnter(
                    settingOn = pipOnLeave,
                    tv = tv,
                    playing = playing?.isPlaying == true,
                    sheetUp = cardUp(),
                    locked = false,
                ),
            )
        }
        surface?.let { view ->
            val bounds = android.graphics.Rect()
            if (view.getGlobalVisibleRect(bounds)) builder.setSourceRectHint(bounds)
        }
        // Android refuses a window narrower than 1:2.39 or wider than 2.39:1, and the request with it.
        val size = playing?.videoSize
        if (size != null && size.width > 0 && size.height > 0) {
            val ratio = size.width.toFloat() / size.height
            if (ratio in PIP_MIN_RATIO..PIP_MAX_RATIO) builder.setAspectRatio(Rational(size.width, size.height))
        }
        PipActions.apply(builder, this, playing = playing?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED } == true)
        return builder.build()
    }

    private fun onPipButton(kind: PipActions.Kind) {
        when (kind) {
            PipActions.Kind.Back -> jump(forward = false, stepMs = Skip.BUTTON_MS)
            PipActions.Kind.Forward -> jump(forward = true, stepMs = Skip.BUTTON_MS)
            PipActions.Kind.PlayPause -> togglePlayback()
        }
        updatePictureInPictureParams()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            // At thumbnail size there is room for the picture alone.
            morePanel?.closeNow()
            controls?.hideNow()
            feedback?.clear()
        } else {
            pictureInPictureEndedAt = SystemClock.elapsedRealtime()
        }
    }

    // ---- out of sight: background audio --------------------------------------------------------

    override fun onStart() {
        super.onStart()
        endBackground()
        showVideoAgain()
    }

    override fun onStop() {
        super.onStop()
        val player = playing ?: return
        // In the corner window the activity is stopped while the video is still the point of it.
        if (inPictureInPicture) return
        val keeps = DemoPlayback.keepsPlayingUnseen(
            backgroundAudio = backgroundAudio,
            tv = tv,
            finishing = isFinishing,
            // Closing the corner window stops the video: it is not a way out with the sound on.
            inPictureInPicture = pictureInPictureEndedAt?.let { SystemClock.elapsedRealtime() - it < PIP_CLOSE_GRACE_MS } == true,
            playWhenReady = player.playWhenReady,
            cardUp = cardUp(),
        )
        if (keeps) startBackground() else player.pause()
    }

    private fun startBackground() {
        val session = session ?: return
        val player = playing ?: return
        val started = PlaybackService.start(
            context = this,
            session = session,
            playWhenReady = player.playWhenReady,
            onStop = {
                endBackground()
                playing?.pause()
                finish()
            },
            onCannotContinue = { playing?.pause() },
        )
        if (!started) {
            player.pause()
            return
        }
        inBackground = true
        // Nobody sees the picture: the decoder rests until the player is back in view.
        BackgroundPlayback.withoutVideo(player.trackSelectionParameters)?.let {
            player.trackSelectionParameters = it
            videoHidden = true
        }
    }

    private fun endBackground() {
        if (!inBackground) return
        inBackground = false
        PlaybackService.stop(this)
    }

    private fun showVideoAgain() {
        if (!videoHidden) return
        videoHidden = false
        val player = playing ?: return
        player.trackSelectionParameters = BackgroundPlayback.withVideo(player.trackSelectionParameters)
    }

    private fun releasePlayer() {
        // The notification goes before the session it shows, and the session before its player.
        endBackground()
        session?.release()
        session = null
        surface?.player = null
        playing?.removeListener(listener)
        playing?.release()
        playing = null
        surface?.let { findViewById<FrameLayout>(R.id.playback_container).removeView(it) }
        surface = null
    }

    override fun onDestroy() {
        pipReceiver?.let { val _ = runCatching { unregisterReceiver(it) } }
        pipReceiver = null
        if (::clip.isInitialized) releasePlayer()
        super.onDestroy()
    }

    // ---- More options: picture in picture, shape, speed and the details -------------------------

    private val moreHost = object : PlayerMoreHost {
        override val tv: Boolean get() = this@DemoPlayerActivity.tv
        override fun title() = clip.title
        override fun sideways() = false
        override fun phoneEntries() = com.tmplayer.player.PlayerMenu.phoneEntries(
            pictureInPicture = hasPictureInPicture(),
            openInAnotherApp = false,
            saveToDownloads = false,
            markWatched = false,
            pictureShape = true,
            speedOnRow = controls?.speedOnRow == true,
            shapeOnBar = controls != null,
        ).filter { it in PHONE_ENTRIES }
        override fun tvEntries() = com.tmplayer.player.PlayerMenu.tvEntries(
            pictureInPicture = false,
            openInAnotherApp = false,
            pictureShape = true,
        ).filter { it in TV_ENTRIES }
        override fun shape() = scale
        override fun speed() = speed
        override fun skipSilence() = false
        override fun stereo() = Stereo3d.OFF
        override fun stereoTagged(): Stereo3d.Layout? = null
        override fun stereoDetail(): String? = null
        override fun volumeBoost() = false
        override fun nightMode() = false
        override fun evenVolume() = false
        override fun sleepDetail(): String? = null
        override fun sleepChoice(): Int? = null
        override fun loop(): com.tmplayer.player.AbLoop? = null
        override fun chapter(): String? = null
        override fun watched() = false
        override fun bookmarks(): com.tmplayer.player.BookmarkSheetActions? = null
        override fun playbackDetails(): Pair<String, List<String>> {
            val size = playing?.videoSize
            val picture = if (size != null && size.width > 0) "${size.width} x ${size.height}" else null
            return clip.title to listOfNotNull(picture, clip.credit)
        }
        override fun onPhoneEntry(entry: PhoneMenuEntry) {
            if (entry == PhoneMenuEntry.PictureInPicture && hasPictureInPicture()) {
                val _ = runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
            }
        }
        override fun onTvEntry(entry: PlayerMenuEntry) {
            if (entry == PlayerMenuEntry.StartOver) playing?.seekTo(0)
        }
        override fun setShape(scale: VideoScale) = applyScale(scale)
        override fun setSpeed(speed: Float) = applySpeed(speed)
        override fun setSkipSilence(on: Boolean) = Unit
        override fun setStereo(next: Stereo3d) = null to next
        override fun setSleep(minutes: Int?) = Unit
        override fun closed() {
            pauseRow.pay()
            if (tv) controls?.focusRow()
        }
    }

    companion object {
        private const val TAG = "tm-demo"
        private const val EXTRA_SLUG = "com.tmplayer.demo.SLUG"
        private const val EXTRA_FROM_START = "com.tmplayer.demo.FROM_START"
        private const val PIP_CLOSE_GRACE_MS = 1_500L
        private const val PIP_MIN_RATIO = 1f / 2.39f
        private const val PIP_MAX_RATIO = 2.39f

        /** What the demo's More offers: the lines that need no Telegram and nothing kept. */
        private val PHONE_ENTRIES = setOf(PhoneMenuEntry.PictureInPicture, PhoneMenuEntry.PictureShape, PhoneMenuEntry.Speed, PhoneMenuEntry.PlaybackDetails)
        private val TV_ENTRIES = setOf(PlayerMenuEntry.Speed, PlayerMenuEntry.PictureShape, PlayerMenuEntry.StartOver, PlayerMenuEntry.PlaybackDetails)

        fun intent(context: Context, clip: DemoClip, fromStart: Boolean = false): Intent =
            Intent(context, DemoPlayerActivity::class.java).putExtra(EXTRA_SLUG, clip.slug).putExtra(EXTRA_FROM_START, fromStart)
    }
}
