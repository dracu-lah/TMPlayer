package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The two asks that used to be first run pages and now come in context (2026-12-08): the
 * notification permission (Android 13 or later, a phone or a tablet) and "Show Continue watching
 * on the TV home screen?" (Android TV only). Rules only, so every host asks the same way.
 *
 * - Notifications: at the first download that starts, or the first video watched to the end,
 *   whichever comes first. Once: after any answer, a no, or the system refusing to ask, never again
 *   by itself (Settings, Notifications is the way back).
 * - Watch next: once, after the first finished video, on a television whose launcher has the row.
 *   Yes turns the setting on, Not now is an answer too. The setting stays off until Yes.
 * - Never over a playing video, and never while the kids lock or a PIN profile is in force for the
 *   TV home screen ask (it would put titles on a screen the lock does not cover).
 * - One prompt per moment: these asks go first. While one is up ([up]) or has taken the moment,
 *   the sponsor prompt and the storage popups wait or yield (see [sponsorMayShow]).
 */
object FirstUseAsks {

    /** What the person has just done. */
    enum class Moment { DownloadStarted, VideoFinished }

    enum class Ask { Notifications, WatchNext }

    /** What a host knows when a [Moment] comes. */
    data class Facts(
        val moment: Moment,
        /** A video is playing now. A finished video's list is not playing. */
        val playing: Boolean = false,
        /** A television or a television form factor. */
        val tv: Boolean = false,
        /** The system would show its notification question: Android 13 or later, not granted. */
        val notificationsAskable: Boolean = false,
        /** The question was put or answered before, by any version. */
        val notificationsAsked: Boolean = false,
        /** The launcher has a Play next row (never on a Fire TV). */
        val watchNextSupported: Boolean = false,
        /** The Watch next question was answered before. */
        val watchNextAsked: Boolean = false,
        /** The setting is already on. */
        val watchNextOn: Boolean = false,
        /** The kids lock or a PIN profile is in force. */
        val restricted: Boolean = false,
    )

    /** The ask that is due at [facts], or null. Total: any combination gives an answer. */
    fun due(facts: Facts): Ask? {
        if (facts.playing) return null
        if (!facts.tv && facts.notificationsAskable && !facts.notificationsAsked) return Ask.Notifications
        if (facts.tv && facts.moment == Moment.VideoFinished && facts.watchNextSupported &&
            !facts.watchNextAsked && !facts.watchNextOn && !facts.restricted
        ) {
            return Ask.WatchNext
        }
        return null
    }

    /**
     * Whether the sponsor prompt (or a storage popup) may take a moment. False while a first use
     * ask is on screen, or when one took this very moment: one prompt per moment.
     */
    fun sponsorMayShow(askUp: Boolean, askTookMoment: Boolean): Boolean = !askUp && !askTookMoment

    private val notificationsShown = MutableStateFlow(false)
    private val watchNextShown = MutableStateFlow(false)
    private val finishedMoment = MutableStateFlow(0L)

    /** True while the system's notification question or the TV home screen question is on screen. */
    val up: Boolean get() = upFlow.value

    /** [up] as a flow, for the screens that wait for it. */
    val upState: StateFlow<Boolean> get() = upFlow

    private val upFlow = MutableStateFlow(false)

    private fun refresh() {
        upFlow.value = notificationsShown.value || watchNextShown.value
    }

    /** The notification question went up or was answered. */
    fun notificationsUp(on: Boolean) {
        notificationsShown.value = on
        refresh()
    }

    /** The TV home screen question went up or was answered. */
    fun watchNextUp(on: Boolean) {
        watchNextShown.value = on
        refresh()
    }

    /** The moment a video was watched to the end, until the shell has looked at it, or 0. */
    val finished: StateFlow<Long> get() = finishedMoment

    /** A video was watched to the end at [now]. */
    fun videoFinished(now: Long) {
        finishedMoment.value = now
    }

    /** The shell has looked at the finished video: it is not offered twice. */
    fun finishedHandled() {
        finishedMoment.value = 0L
    }

    /** Forgets everything, for tests. */
    fun reset() {
        notificationsShown.value = false
        watchNextShown.value = false
        finishedMoment.value = 0L
        refresh()
    }
}
