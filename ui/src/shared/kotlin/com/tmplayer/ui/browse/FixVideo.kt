package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.CustomPosters
import com.tmplayer.data.MatchChoice
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.TitleReport
import com.tmplayer.data.TitleReports
import com.tmplayer.data.VideoCorrection
import com.tmplayer.data.VideoCorrections
import com.tmplayer.data.VideoFix
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.PosterChoice
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * "Fix this video" (2026-12-05): what the phone's and television's sheet (`FixVideoSheet` in the
 * app) and the desktop's dialog (`FixVideoDialog`) share. Each draws its own frame; the state, the
 * words of each line and the save are one set of rules, here, over the pure [VideoFix].
 */

/**
 * One open "Fix this video": the [fix] as the viewer leaves it, the name of a title picked in this
 * sheet (for its line), the other videos of that title the picker was told to follow, and whether
 * the nested picker is up.
 *
 * @param shown the match the video wears now, for the Automatic line and the picker's mark.
 * @param canReportTitle the build has a title inbox and the file a name worth sending.
 */
@Stable
class FixVideoState internal constructor(
    val item: MediaItem,
    val correction: VideoCorrection?,
    val shown: MetaInfo?,
    val canReportTitle: Boolean,
    start: VideoFix,
) {
    var fix by mutableStateOf(start)

    /** The title of the pick, as the picker or the match on show named it. */
    var pickedTitle by mutableStateOf(if (start.match is MatchChoice.Picked) shown?.let(::titleOf) else null)
        private set

    /** Other files of the title the pick is also for ("Also use it for the others"). */
    var others by mutableStateOf<List<MediaItem>>(emptyList())
        private set

    /** The nested "Choose the right title" list is up. Back closes it first. */
    var picking by mutableStateOf(false)

    /** The picture chosen in this sheet, as it will be stored (a JPEG), until Save writes it. */
    var ownJpeg by mutableStateOf<ByteArray?>(null)
        private set

    /** That picture decoded, the crop the viewer sees. */
    var ownPreview by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
        private set

    /** Why the last file chosen was not taken, shown under the line; cleared by the next try. */
    var ownFault by mutableStateOf<OwnPosterFault?>(null)

    /** A file is being read and prepared (a big photo takes a moment). */
    var ownBusy by mutableStateOf(false)

    /** How many files this tile stands for (its copies and pieces): the one picture is kept for each. */
    val ownCopies: Int = VideoCorrections.filesOf(item).size

    /** A file chosen: ready to keep after Save, or the plain reason it is not. */
    fun chooseOwn(prep: OwnPosterPrep) {
        ownBusy = false
        when (prep) {
            is OwnPosterPrep.Refused -> ownFault = prep.fault
            is OwnPosterPrep.Ready -> {
                // Counted now, so the viewer hears about the limit here and not after Save.
                val ids = VideoCorrections.filesOf(item).map { it.id }
                if (!CustomPosters.fits(ids)) {
                    ownFault = OwnPosterFault.Full
                    return
                }
                ownFault = null
                ownJpeg = prep.jpeg
                ownPreview = prep.preview
                fix = fix.withOwnPoster()
            }
        }
    }

    /** "Remove your picture", or taking back the one just chosen. */
    fun removeOwn() {
        ownFault = null
        ownJpeg = null
        ownPreview = null
        fix = fix.withoutOwnPoster()
    }

    /** Saved once: a second press while the first is being written is the same press. */
    var saved by mutableStateOf(false)
        private set

    /** The picker's answer: the match becomes that title; the sheet is saved later, with the rest. */
    fun pick(choice: PosterChoice, alsoFor: List<MediaItem>) {
        fix = fix.withMatch(MatchChoice.Picked(choice.pick))
        pickedTitle = listOfNotNull(choice.title, choice.year?.let { "($it)" }).joinToString(" ")
        others = alsoFor
        picking = false
    }

    /** The picker's "Back to automatic". */
    fun pickAutomatic() {
        choose(MatchChoice.Automatic)
        picking = false
    }

    /** One of the three match lines; the middle one opens the picker instead. */
    fun choose(choice: MatchChoice) {
        fix = fix.withMatch(choice)
        if (choice !is MatchChoice.Picked) others = emptyList()
    }

    /**
     * What the picker searches by: the field's title where the viewer typed one, so a renamed video
     * is looked up by its new name before it is saved.
     */
    val pickerCorrection: VideoCorrection
        get() = (correction ?: VideoCorrection()).copy(
            title = fix.titleFor(correction?.title),
            pick = (fix.match as? MatchChoice.Picked)?.pick,
            wrongMatch = fix.match == MatchChoice.None,
        )

    /** Marks the sheet saved; false when it was already, so the caller does nothing twice. */
    fun takeSave(): Boolean {
        if (saved) return false
        saved = true
        return true
    }
}

private fun titleOf(info: MetaInfo): String = listOfNotNull(info.title, info.year?.let { "($it)" }).joinToString(" ")

/** What the app calls [item] with no rename: the film's name and year, or the cleaned file name. */
fun automaticNameOf(item: MediaItem): String = SeriesShelf.filmTitle(item, emptyMap())

/** A [FixVideoState] for [item], kept while the sheet is open. */
@Composable
fun rememberFixVideoState(item: MediaItem, correction: VideoCorrection?, shown: MetaInfo?, canReportTitle: Boolean): FixVideoState =
    remember(item.id) { FixVideoState(item, correction, shown, canReportTitle, VideoFix.open(correction, automaticNameOf(item))) }

/** The Automatic line's second line: what it matches now, when that is what is on show. */
@Composable
fun fixAutomaticDetail(state: FixVideoState): String {
    val s = LocalStrings.current
    val shown = state.shown?.takeIf { state.fix.startMatch == MatchChoice.Automatic }
    return if (shown != null) s.fixAutomaticNow(titleOf(shown)) else s.fixAutomaticDetail
}

/** The pick line's second line: the title picked, or what pressing it does. */
@Composable
fun fixPickedDetail(state: FixVideoState): String {
    val s = LocalStrings.current
    val title = state.pickedTitle?.takeIf { state.fix.match is MatchChoice.Picked }
    return if (title != null) s.fixPickedNow(title) else s.fixPickedDetail
}

/** The "Choose your own picture" line's title: Change once one is held or chosen. */
@Composable
fun fixOwnLabel(state: FixVideoState): String {
    val s = LocalStrings.current
    return if (state.fix.ownPoster) s.fixOwnChange else s.fixOwn
}

/**
 * That line's second line: why the last file was refused, else what the picture will do. Always says
 * it stays on this device, and, for a tile of several copies, that all of them get it.
 */
@Composable
fun fixOwnDetail(state: FixVideoState): String {
    val s = LocalStrings.current
    val fault = state.ownFault
    if (fault != null) return ownPosterMessage(fault, s)
    val base = when {
        state.ownJpeg != null -> s.fixOwnUnsaved
        state.fix.ownPoster -> s.fixOwnChangeDetail
        else -> s.fixOwnDetail
    }
    return if (state.ownCopies > 1) "$base ${s.fixOwnCopies(state.ownCopies)}." else base
}

/**
 * The report line's second line. Once there is a title to send, the exact two lines that would go
 * (the file name with private parts taken out, then the title), before anything else; until then,
 * what to do first.
 */
@Composable
fun fixReportDetail(state: FixVideoState): String {
    val s = LocalStrings.current
    val title = VideoFix.clean(state.fix.name)
    val pair = if (state.fix.canReport) TitleReport.of(state.item.fileName, title) else null
    return if (pair == null) {
        s.fixReportNameFirst
    } else {
        "${s.titlesFileName}: ${pair.fileName}\n${s.titlesTitleChosen}: ${pair.title}\n${s.fixReportTickDetail}"
    }
}

/**
 * Saves [state] on [settings]: the fix on every copy and piece of the tile (each keeps the parts the
 * viewer did not touch, [VideoFix.applyTo]), the pick also on the others the picker was told to
 * follow, and nothing at all when nothing changed (no stamp moves, so sync is not disturbed). Then,
 * where the viewer ticked it, the review that shows the exact pair before anything is sent.
 */
suspend fun saveFix(settings: SettingsStore, state: FixVideoState, chatName: String?): OwnPosterFault? {
    var fix = state.fix
    var fault: OwnPosterFault? = null
    if (fix.ownPosterNew) {
        // The picture first, so a correction never says "own picture" for a file that was not written;
        // a failure keeps everything else and tells the viewer, the match and name still save.
        val jpeg = state.ownJpeg
        val put = if (jpeg == null) CustomPosters.Put.Failed else withContext(Dispatchers.IO) {
            CustomPosters.put(VideoCorrections.filesOf(state.item).map { it.id }, jpeg)
        }
        if (put != CustomPosters.Put.Done) {
            fault = faultOf(put)
            fix = fix.copy(ownPoster = fix.startOwnPoster, ownPosterNew = false)
        }
    }
    if (fix.changed) {
        settings.correct(VideoCorrections.filesOf(state.item)) { fix.applyTo(it) }
        val picked = fix.match as? MatchChoice.Picked
        if (picked != null && fix.match != fix.startMatch && state.others.isNotEmpty()) {
            settings.correct(state.others.flatMap(VideoCorrections::filesOf), correctionFor(picked.pick))
        }
    }
    fix.reportTitle()?.let { title ->
        TitleReports.askAfterRename(state.item, shownBefore = fix.automaticName, newTitle = title, chatName = chatName, force = true)
    }
    return fault
}
