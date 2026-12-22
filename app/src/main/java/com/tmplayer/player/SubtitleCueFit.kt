package com.tmplayer.player

import android.text.SpannableStringBuilder
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi

/**
 * The cues of a track that brings its own size and place, fitted to the viewer's subtitle look.
 *
 * Media3's SubtitleView draws a cue that carries a text size at that size and a cue with a line at
 * that line, so neither the view's text size nor its bottom padding reached an SSA or ASS track:
 * Size and Position in Settings did nothing on those (issue 32). SsaParser gives every line its
 * style's font size, and every bottom line that is not placed with `\pos` the line 0.95 anchored
 * at its end, its own default. So a cue's own size is scaled by [SubtitleSize.cueScale], and a
 * bottom line at that default is handed back to the view's bottom padding, where a plain line
 * sits. Lines placed elsewhere (top, middle, `\pos`) and picture cues keep the file's place.
 *
 * Right to left lines are also set right here, for every text track: see [CueDirection].
 */
@OptIn(UnstableApi::class)
object SubtitleCueFit {

    /** SsaParser's line for a bottom aligned cue without a position of its own. */
    const val SSA_BOTTOM_LINE = 0.95f

    /**
     * [cues] for [style], with their own sizes also scaled by [pictureScale] (the floor a small
     * upright picture gets, see PlayerActivity.subtitleTextScale), and right to left lines
     * embedded ([CueDirection]). The same list when nothing changes.
     */
    fun fit(cues: List<Cue>, style: SubtitleStyle, pictureScale: Float): List<Cue> {
        val scale = pictureScale * style.cueScale
        var fitted: MutableList<Cue>? = null
        for (index in cues.indices) {
            val cue = cues[index]
            val lines = rightToLeftLines(cue)
            if (lines.isEmpty() && !needsFit(cue, scale)) continue
            val built = cue.buildUpon()
            if (hasOwnSize(cue)) built.setTextSize(cue.textSize * scale, cue.textSizeType)
            if (atSsaBottom(cue)) built.setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
            val text = cue.text
            if (lines.isNotEmpty() && text != null) built.setText(embedded(text, lines))
            val out = fitted ?: cues.toMutableList().also { fitted = it }
            out[index] = built.build()
        }
        return fitted ?: cues
    }

    private fun rightToLeftLines(cue: Cue): IntArray {
        val text = cue.text
        // Picture cues have no text; a vertical cue has its own way of running.
        return if (text == null || cue.verticalType != Cue.TYPE_UNSET) NO_LINES else CueDirection.embeddings(text)
    }

    /** [text] with each of [lines] (start and end pairs) embedded, its bold, italic and colour still on the same letters. */
    private fun embedded(text: CharSequence, lines: IntArray): CharSequence {
        val built = SpannableStringBuilder(text)
        for (index in lines.indices.reversed()) {
            built.insert(lines[index], (if (index % 2 == 0) CueDirection.EMBED else CueDirection.POP).toString())
        }
        return built
    }

    private val NO_LINES = IntArray(0)

    private fun needsFit(cue: Cue, scale: Float): Boolean =
        cue.bitmap == null && ((hasOwnSize(cue) && scale != 1f) || atSsaBottom(cue))

    private fun hasOwnSize(cue: Cue): Boolean =
        cue.textSizeType != Cue.TYPE_UNSET && cue.textSize != Cue.DIMEN_UNSET && cue.textSize.isFinite()

    /** A bottom line where SsaParser puts every bottom line it has no position for. */
    private fun atSsaBottom(cue: Cue): Boolean =
        cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line == SSA_BOTTOM_LINE && cue.lineAnchor == Cue.ANCHOR_TYPE_END
}
