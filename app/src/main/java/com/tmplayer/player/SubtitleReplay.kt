package com.tmplayer.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi

/**
 * Subtitles for a moment after a jump back ([JumpBackSubtitles]) on a [Player]: turns on a track
 * the video already has, watches the position, and puts the text selection back as it was.
 */
@OptIn(UnstableApi::class)
class SubtitleReplay(private val handler: Handler, private val player: () -> Player?) {

    private val rule = JumpBackSubtitles()
    private var before: TrackSelectionParameters? = null

    /** Whether the track on screen is this one's doing: not to be remembered as the viewer's choice. */
    val showing: Boolean get() = rule.showing

    private val watch = object : Runnable {
        override fun run() {
            val exo = player() ?: return
            if (rule.at(exo.currentPosition) == JumpBackSubtitles.Turn.Off) {
                putBack(exo)
            } else if (rule.showing) {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    /** After a jump from [fromMs] to [toMs]; [language] is the one the viewer's subtitles would be in. */
    fun jumped(fromMs: Long, toMs: Long, language: String?) {
        val exo = player() ?: return
        val track = if (rule.showing || anySelected(exo)) null else trackFor(exo, language)
        when (rule.jumped(fromMs, toMs, canShow = track != null)) {
            JumpBackSubtitles.Turn.On -> {
                val (group, index) = track ?: return
                before = exo.trackSelectionParameters
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
                handler.removeCallbacks(watch)
                handler.postDelayed(watch, TICK_MS)
            }
            JumpBackSubtitles.Turn.Off -> putBack(exo)
            null -> Unit
        }
    }

    /** With the switch off: true when this jump is the one to offer it on. */
    fun offerDue(nowMs: Long, fromMs: Long, toMs: Long, language: String?): Boolean {
        val exo = player() ?: return false
        if (anySelected(exo) || trackFor(exo, language) == null) return false
        return rule.offerDue(nowMs, fromMs, toMs)
    }

    /** The viewer chose subtitles: the track stays as they leave it. True when one was showing by this. */
    fun keep(): Boolean {
        val was = rule.showing
        rule.keep()
        before = null
        handler.removeCallbacks(watch)
        return was
    }

    /** The video is over or changed: the text selection goes back to the viewer's. */
    fun stop() {
        if (rule.stop() == JumpBackSubtitles.Turn.Off) player()?.let(::putBack)
    }

    private fun putBack(exo: Player) {
        handler.removeCallbacks(watch)
        val was = before ?: return
        before = null
        val builder = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, C.TRACK_TYPE_TEXT in was.disabledTrackTypes)
        for (override in was.overrides.values) if (override.type == C.TRACK_TYPE_TEXT) builder.addOverride(override)
        exo.trackSelectionParameters = builder.build()
    }

    private fun textTracks(exo: Player) = exo.currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_TEXT }
        .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it } }

    private fun anySelected(exo: Player): Boolean = textTracks(exo).any { (group, index) -> group.isTrackSelected(index) }

    /** The track subtitles would come on in: [language], else the file's default, else its first. */
    private fun trackFor(exo: Player, language: String?): Pair<androidx.media3.common.Tracks.Group, Int>? {
        val text = textTracks(exo)
        val described = text.map { (group, index) ->
            val format = group.getTrackFormat(index)
            SubtitleTrackInfo(
                language = format.language,
                isDefault = format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
                forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
            )
        }
        val pick = TrackRules.pickSubtitle(SubtitlePlan.On(language, fallBack = true), null, described)
        return (pick as? SubtitlePick.Track)?.let { text.getOrNull(it.index) }
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
