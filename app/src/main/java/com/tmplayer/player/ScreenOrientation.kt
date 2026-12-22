package com.tmplayer.player

import android.content.pm.ActivityInfo
import com.tmplayer.i18n.L

/**
 * Which way up the picture is held, and the order the button steps through.
 *
 * Three states, the same three VLC offers: leave it to the phone, hold it sideways, hold it
 * upright. The locks let a viewer override the system's auto rotate setting for the length of one
 * video, which is the whole reason the button is worth having.
 *
 * [Follow] is the system's own setting rather than the raw sensor, so a phone with auto rotate off
 * is respected. The two locks are the sensor kind on purpose, so a phone turned end for end keeps
 * the picture the right way up instead of upside down.
 *
 * Meaningless on a television, which reports one orientation and ignores every request made of it,
 * so nothing here is ever reached there.
 */
enum class ScreenOrientation(val requested: Int) {
    /** Whatever the phone's own rotation setting says. */
    Follow(ActivityInfo.SCREEN_ORIENTATION_FULL_USER),

    /** Sideways, either way round. What the player opens in, because almost every video is wide. */
    Landscape(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),

    /** Upright, either way up. */
    Portrait(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
    ;

    /** What the button says it does now. */
    val label: String get() = when (this) {
        Follow -> L.playerRotationFollow
        Landscape -> L.playerRotationLandscape
        Portrait -> L.playerRotationPortrait
    }

    fun next(): ScreenOrientation = entries[(ordinal + 1) % entries.size]

    companion object {
        /**
         * What a player opens in.
         *
         * Landscape rather than [Follow], so the window is already the right way round before the
         * decoder reports a picture and playback does not begin by throwing the screen around.
         * Always sideways (user, 2026-12-07): a tall clip no longer turns the window by itself,
         * the rotate button does that, and the loader turns with the player from its first frame.
         * The button's choice is never saved (user, 2026-12-13): a press of it once left every
         * later video following the phone. It lasts for the video and the episodes reached from
         * it ([CarriedOrientation]).
         *
         * Settings, "Videos open", can say otherwise for a phone ([opening]); this is what it says
         * when nobody has touched it.
         */
        val DEFAULT = Landscape

        /** What a player opens in under Settings' "Videos open". */
        fun opening(setting: VideosOpen): ScreenOrientation = when (setting) {
            VideosOpen.Sideways -> Landscape
            VideosOpen.Follow -> Follow
            VideosOpen.Upright -> Portrait
        }

        /**
         * Whether Android does what an app asks for here (WP-37). Not on a television; not in a
         * window shared with another app (that covers Android 12L, which ignores the request there
         * on a large screen); not on a large screen (smallest width 600 dp and up, a tablet or an
         * unfolded foldable) from Android 16 ([ANDROID_16_SDK]) for an app that targets it, which
         * this one does. On Android 13 to 15 a tablet in a full window honours it, so the button
         * stays. Where it is not honoured the rotate button is hidden and the player follows the
         * device ([Follow]).
         */
        fun honoured(tv: Boolean, smallestWidthDp: Int, multiWindow: Boolean, sdk: Int): Boolean =
            !tv && !multiWindow && !(smallestWidthDp >= LARGE_SCREEN_DP && sdk >= ANDROID_16_SDK)

        /**
         * Whether a closing player first hands the screen back to the phone's own orientation and
         * waits for the turn (T3.36). Without it Home, which follows the phone, is laid out sideways
         * under the closing player and turns upright about 400 ms later.
         *
         * Only where the turn is known to come: a sideways window the player may turn ([honoured]),
         * not the corner window, auto rotate off (with it on the phone may really be held sideways,
         * and Home sideways is right), the phone locked upright ([userRotation] 0 or 2, Android's
         * `Settings.System.USER_ROTATION`; anything else, garbage included, leaves the screen alone)
         * and not a large screen, whose own way up is often sideways.
         */
        fun turnBackBeforeLeaving(
            landscapeNow: Boolean,
            honoured: Boolean,
            pictureInPicture: Boolean,
            autoRotate: Boolean,
            userRotation: Int,
            smallestWidthDp: Int,
        ): Boolean = landscapeNow && honoured && !pictureInPicture && !autoRotate &&
            (userRotation == 0 || userRotation == 2) && smallestWidthDp < LARGE_SCREEN_DP

        /** How long a closing player waits for [turnBackBeforeLeaving]'s turn before it closes anyway. */
        const val TURN_BACK_WAIT_MS = 450L

        /** Smallest width from which Android treats a screen as a large one. */
        const val LARGE_SCREEN_DP = 600

        /** Android 16 (API 36), the first release that ignores an app's orientation request on a large screen. */
        const val ANDROID_16_SDK = 36
    }
}

/**
 * The rotate button's choice on its way from one episode to the next.
 *
 * Stepping through a series builds a new activity per episode, and a lock that had to be set again
 * at every one is useless: the episode being left hands its choice over, and the next one takes it.
 * Taken once, so a video the viewer opens afterwards starts at [ScreenOrientation.DEFAULT].
 */
object CarriedOrientation {
    private var carried: ScreenOrientation? = null

    fun hand(orientation: ScreenOrientation) {
        carried = orientation
    }

    /** The choice handed over, or null for a video opened any other way. */
    fun takeHanded(): ScreenOrientation? = carried.also { carried = null }

    fun take(fallback: ScreenOrientation = ScreenOrientation.DEFAULT): ScreenOrientation = takeHanded() ?: fallback
}
