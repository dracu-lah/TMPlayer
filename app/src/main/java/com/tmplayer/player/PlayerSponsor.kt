package com.tmplayer.player

import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import com.tmplayer.App
import com.tmplayer.R
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorPlace
import com.tmplayer.ui.about.SponsorEndCard
import com.tmplayer.ui.sponsor.SponsorHost
import com.tmplayer.ui.sponsor.SponsorLayer
import com.tmplayer.ui.sponsor.WireSponsor
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CoroutineScope

/**
 * When the player may offer its sponsor card (place 5, S3b), from what only the player knows. The
 * shared rule ([com.tmplayer.data.SponsorPrompt], through [SponsorHost.claimCard]) then decides the
 * rest: real use, the one 7 day clock, the 7, 14 and 30 day ladder, Don't ask again, the badge, the
 * kids lock and a PIN profile.
 */
object PlayerSponsorRule {

    /** The end of a video as the player saw it. */
    data class Moment(
        /** The video ran out and nothing follows by itself: no countdown, no "Still watching?", no sleep timer's end. */
        val finished: Boolean,
        /** A next episode or a next video in the queue exists. */
        val hasNext: Boolean = false,
        /** Autoplay next is on (a dismissed next-up card still counts: the viewer is watching a series). */
        val autoplay: Boolean = false,
        /** Play all or Shuffle play: the viewer is in the middle of a queue. */
        val playAll: Boolean = false,
        /** The end came at a missing piece, not at the real end. */
        val piecesMissing: Boolean = false,
        /** Nobody sees the screen: background audio, the screen off. */
        val unseen: Boolean = false,
        val pictureInPicture: Boolean = false,
        val casting: Boolean = false,
        /** The screen lock is on: nothing but the way out answers. */
        val locked: Boolean = false,
        /** A sheet, a picker, the More panel or the episode list is up. */
        val otherUp: Boolean = false,
        /** Google Play says this viewer already gave (the honour badge is in the shared rule). */
        val supporter: Boolean = false,
    )

    fun mayOffer(m: Moment): Boolean =
        m.finished && !m.piecesMissing && !(m.hasNext && (m.autoplay || m.playAll)) &&
            !m.unseen && !m.pictureInPicture && !m.casting && !m.locked && !m.otherUp && !m.supporter

    /** What a television's key does while the card is up beside "Watch again" (docs/agents/tv-keys.md). */
    enum class Key {
        /** Not the card's: it does what it does on the end screen (OK is Watch again). */
        Ignore,

        /** Focus moves onto the card's Sponsor button. */
        Engage,

        /** The card's button gets the key (OK opens the sheet). */
        Pass,

        /** Taken, nothing happens: the card has nothing further that way. */
        Stay,

        /** Focus goes back to Watch again. */
        Release,

        /** The card goes, counted as Remind me. */
        Dismiss,
    }

    /**
     * The card comes up without the remote: Watch again keeps the focus and OK. Right or Down walks
     * onto the card, then OK is its Sponsor; Left or Up walks back. Back puts it away (Remind me),
     * wherever the focus is, as Back does the next-up card.
     */
    fun key(keyCode: Int, engaged: Boolean): Key = when (keyCode) {
        KeyEvent.KEYCODE_BACK -> Key.Dismiss
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> if (engaged) Key.Stay else Key.Engage
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> if (engaged) Key.Release else Key.Ignore
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
            if (engaged) Key.Pass else Key.Ignore
        else -> Key.Ignore
    }
}

/**
 * The player's sponsor card at the end of a video (place 5, S3b), on a phone, a tablet and a
 * television: [SponsorEndCard] in the bottom end corner, where the next-up card stands while a
 * video plays, over the end screen and never over a playing video.
 *
 * It has its own [SponsorHost] (the shell's lives in another activity), wired like the shell's, so
 * the card is let in through the same one store edit and the sheet it opens is the same sheet:
 * the Play build has no support surface at all (SUPPORT_ENABLED is off, no Billing), and the sheet is a dialog the remote
 * walks on a television. The card never takes focus by itself; the activity routes a television's
 * keys to it ([PlayerSponsorRule.key]) and puts the focus back with [onFocusBack].
 *
 * [onDeclined] says the warm line with Undo after Maybe later, Back or a decline in the sheet.
 * [wire] is off in tests, which set the gates themselves.
 */
class PlayerSponsor(
    activity: ComponentActivity,
    root: FrameLayout,
    below: View,
    private val tv: Boolean,
    private val onFocusBack: () -> Unit,
    onDeclined: (SponsorDecline) -> Unit,
    settings: SettingsStore = SettingsStore(activity.applicationContext),
    scope: CoroutineScope = App.backgroundScope,
    wire: Boolean = true,
) {
    val host = SponsorHost(settings, scope)

    private val focus = FocusRequester()

    /** Whether the remote is on the card (a television only). */
    var engaged = false
        private set

    /** The card's own view, gone while there is no card. */
    val view: ComposeView = ComposeView(activity).apply {
        visibility = View.GONE
        // Not named Content: inside apply that resolves to ComposeView.Content (see PlayerMorePanel).
        setContent {
            TMPlayerTheme {
                PlayerSponsorCard(
                    host = host,
                    focus = focus,
                    form = if (tv) DeviceForm.Tv else DeviceForm.Phone,
                    onOpen = ::open,
                    onDismiss = ::dismiss,
                )
            }
        }
    }

    init {
        if (!wire) host.onDeclined = onDeclined
        // The sheet and the thank-you are windows of their own: this view draws nothing itself.
        val layer = ComposeView(activity).apply {
            setContent {
                TMPlayerTheme {
                    if (wire) WireSponsor(host, onDeclined)
                    SponsorLayer(host, tv)
                }
            }
        }
        root.addView(layer, ViewGroup.LayoutParams(0, 0))
        root.addView(
            view,
            root.indexOfChild(below),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.BOTTOM,
            ).apply {
                SideInsets.atEnd(this, NextUpCard.marginPx(root))
                bottomMargin = NextUpCard.bottomPx(root)
            },
        )
    }

    /** Whether the card is on screen. */
    val isShown: Boolean get() = view.visibility == View.VISIBLE

    /** Whether the sheet, the code a television shows, or the thank-you it opened is up. */
    val sheetUp: Boolean get() = host.ask != null || host.scan != null || host.thanks != null

    /**
     * The video ended ([moment], read when the end screen has settled): lets the card in if the
     * player's rule and the shared one both allow it, counted as this week's ask at once. [still]
     * is asked again after the claim, so a Watch again pressed meanwhile leaves no card behind.
     */
    suspend fun offer(moment: PlayerSponsorRule.Moment, still: () -> Boolean): Boolean {
        if (isShown || !PlayerSponsorRule.mayOffer(moment)) return false
        if (!host.claimCard(SponsorPlace.PlayerEnd)) return false
        if (!still()) {
            host.cards.remove(SponsorPlace.PlayerEnd)
            return false
        }
        view.visibility = View.VISIBLE
        return true
    }

    /** The remote moves onto the card's Sponsor button. */
    fun engage(): Boolean {
        if (!isShown) return false
        engaged = true
        view.requestFocus()
        val _ = runCatching { focus.requestFocus() }
        return true
    }

    /** The remote goes back to the end screen's own button. */
    fun release() {
        engaged = false
        onFocusBack()
    }

    /** Puts the card away without an answer: the video plays again, another one starts, the player leaves. */
    fun hide() {
        host.cards.remove(SponsorPlace.PlayerEnd)
        takeDown()
    }

    /** Maybe later on a touch screen, Back on a television: Remind me, on the shared ladder. */
    fun dismiss() {
        if (!isShown) return
        takeDown()
        host.remindLater(SponsorPlace.PlayerEnd)
    }

    /** Sponsor on the card: the sheet with both exits, counted as tapped. */
    private fun open() {
        takeDown()
        host.open(SponsorPlace.PlayerEnd)
    }

    private fun takeDown() {
        val hadFocus = engaged || view.hasFocus()
        engaged = false
        view.visibility = View.GONE
        // Focus left on a gone view is focus nowhere: the next press would land on nothing.
        if (hadFocus) onFocusBack()
    }
}

/** The card itself, drawn while the shared rule let it in and nothing blocks a payment screen. */
@Composable
internal fun PlayerSponsorCard(
    host: SponsorHost,
    focus: FocusRequester,
    form: DeviceForm,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!host.available || SponsorPlace.PlayerEnd !in host.cards) return
    SponsorEndCard(
        onOpen = onOpen,
        onDismiss = onDismiss,
        // On the card, not a button: the request lands on its first focusable, the Sponsor button on a TV.
        modifier = Modifier.focusRequester(focus),
        art = painterResource(R.drawable.clay_sponsor),
        form = form,
    )
}
