package com.tmplayer.demo

import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import java.io.File

/**
 * The demo player's decisions (CP35), apart from the activity so a test can check them: where a
 * clip is read from, what each remote key does, and when the sound carries on unseen.
 */
@UnstableApi
object DemoPlayback {

    /** Where a clip's bytes come from. */
    sealed interface Source {
        val uri: Uri

        /** The clip on the demo's server ([DemoClips]), over HTTPS only. */
        data class Remote(val url: String) : Source {
            override val uri: Uri get() = Uri.parse(url)
        }

        /** The clip the demo's downloads finished, in `cacheDir/demo/downloads`. */
        data class Local(val file: File) : Source {
            override val uri: Uri get() = Uri.fromFile(file)
        }
    }

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** The downloaded copy when there is one, else the HTTPS address; null for an address that is not HTTPS. */
    fun sourceFor(context: Context, clip: DemoClip): Source? {
        DemoDownloads.fileFor(context, clip.slug)?.let { return Source.Local(it) }
        return Source.Remote(clip.url).takeIf { it.uri.scheme == "https" }
    }

    /**
     * The bytes' reader for [source]: a file, or HTTP that never follows a redirect from HTTPS to
     * HTTP, with the app's name as its user agent.
     */
    fun dataSourceFactory(context: Context, source: Source): DataSource.Factory = when (source) {
        is Source.Local -> FileDataSource.Factory()
        is Source.Remote -> http(context)
    }

    fun http(context: Context): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setUserAgent(Util.getUserAgent(context, "TMPlayer"))
        .setAllowCrossProtocolRedirects(false)
        .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
        .setReadTimeoutMs(READ_TIMEOUT_MS)

    /** What a key does in the demo player. */
    enum class KeyAction { Toggle, Play, Pause, JumpBack, JumpForward, ShowRow, ShowRowOnButtons, HideRow, Leave, Pass }

    /**
     * The demo's share of docs/agents/tv-keys.md's "Player" columns. Media keys work on every
     * device; on a television, with the row down, OK plays or pauses, Left and Right jump 10 s, Up
     * and Down raise the row (Down onto its buttons) and Back leaves; with the row up Back lowers it
     * and the rest is the focused view's. While the card is up (loading or a failure) only Stop and
     * the media keys act; its buttons take the rest.
     */
    fun keyAction(keyCode: Int, tv: Boolean, rowUp: Boolean, cardUp: Boolean): KeyAction {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_STOP -> return KeyAction.Leave
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> return if (cardUp) KeyAction.Pass else KeyAction.Toggle
            KeyEvent.KEYCODE_MEDIA_PLAY -> return if (cardUp) KeyAction.Pass else KeyAction.Play
            KeyEvent.KEYCODE_MEDIA_PAUSE -> return if (cardUp) KeyAction.Pass else KeyAction.Pause
            KeyEvent.KEYCODE_MEDIA_REWIND -> return if (cardUp) KeyAction.Pass else KeyAction.JumpBack
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> return if (cardUp) KeyAction.Pass else KeyAction.JumpForward
        }
        if (!tv || cardUp) return KeyAction.Pass
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK -> if (rowUp) KeyAction.HideRow else KeyAction.Pass
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (rowUp) KeyAction.Pass else KeyAction.Toggle
            KeyEvent.KEYCODE_DPAD_LEFT -> if (rowUp) KeyAction.Pass else KeyAction.JumpBack
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (rowUp) KeyAction.Pass else KeyAction.JumpForward
            KeyEvent.KEYCODE_DPAD_UP -> if (rowUp) KeyAction.Pass else KeyAction.ShowRow
            KeyEvent.KEYCODE_DPAD_DOWN -> if (rowUp) KeyAction.Pass else KeyAction.ShowRowOnButtons
            else -> KeyAction.Pass
        }
    }

    /**
     * Whether leaving the player hands the sound to the media playback service: background audio
     * on (the demo seeds it on), a phone, the player not closing, not in the corner window (which
     * keeps playing on its own), something meant to play, and no card up.
     */
    fun keepsPlayingUnseen(
        backgroundAudio: Boolean,
        tv: Boolean,
        finishing: Boolean,
        inPictureInPicture: Boolean,
        playWhenReady: Boolean,
        cardUp: Boolean,
    ): Boolean = backgroundAudio && !tv && !finishing && !inPictureInPicture && playWhenReady && !cardUp
}
