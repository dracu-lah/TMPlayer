package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SyncChoice
import com.tmplayer.data.SyncConflict
import com.tmplayer.data.SyncSide
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/**
 * The words of the question asked when this device and the sync file disagree (HX96), the same on
 * the phone, the television and the computer.
 */
object SyncConflictWords {

    fun counts(s: Messages, side: SyncSide): String = s.syncplaceConflictCounts(side.resume, side.watchLater, side.favourites)

    /** The other device by the name the file carries, or "your other device" for a file from a build that wrote none. */
    fun otherDevice(s: Messages, conflict: SyncConflict): String = conflict.device.trim().ifEmpty { s.syncplaceConflictOtherDevice }

    fun message(s: Messages, conflict: SyncConflict): String =
        if (conflict.firstSync) s.syncplaceConflictMessageFirst else s.syncplaceConflictMessage

    fun there(s: Messages, conflict: SyncConflict): String = s.syncplaceConflictThere(otherDevice(s, conflict))

    fun thereDetail(s: Messages, conflict: SyncConflict): String {
        val counts = counts(s, conflict.there)
        // A file with no time (an older build's, or garbage) says only what it holds.
        if (conflict.at <= 0L) return "$counts."
        return s.syncplaceConflictThereDetail(s.formatter.dateTime(conflict.at), counts)
    }

    fun hereDetail(s: Messages, conflict: SyncConflict): String = s.syncplaceConflictHereDetail(counts(s, conflict.here))
}

/** Test tags of the three answers, for the focus tests of every platform. */
object SyncConflictTags {
    const val MERGE = "sync-conflict-merge"
    const val HERE = "sync-conflict-here"
    const val THERE = "sync-conflict-there"
    const val LATER = "sync-conflict-later"
}

/**
 * The three answers, the recommended one first: Merge, newest wins; Use this device; Use the other
 * device, each with what it keeps. With [takeFocus] the first takes the remote or the keyboard as it
 * appears, so a television's OK on the first press is the answer that loses nothing.
 */
@Composable
fun SyncConflictChoices(
    conflict: SyncConflict,
    onChoose: (SyncChoice) -> Unit,
    modifier: Modifier = Modifier,
    takeFocus: Boolean = false,
) {
    val s = LocalStrings.current
    val first = remember { FocusRequester() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChoiceRow(
            title = s.syncplaceConflictMerge,
            detail = s.syncplaceConflictMergeDetail,
            icon = TmIcons.Sync,
            modifier = Modifier.fillMaxWidth().focusRequester(first).testTag(SyncConflictTags.MERGE),
            onClick = { onChoose(SyncChoice.Merge) },
        )
        ChoiceRow(
            title = s.syncplaceConflictHere,
            detail = SyncConflictWords.hereDetail(s, conflict),
            icon = TmIcons.Phone,
            modifier = Modifier.fillMaxWidth().testTag(SyncConflictTags.HERE),
            onClick = { onChoose(SyncChoice.KeepHere) },
        )
        ChoiceRow(
            title = SyncConflictWords.there(s, conflict),
            detail = SyncConflictWords.thereDetail(s, conflict),
            icon = TmIcons.Tv,
            modifier = Modifier.fillMaxWidth().testTag(SyncConflictTags.THERE),
            onClick = { onChoose(SyncChoice.TakeThere) },
        )
    }
    if (takeFocus) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/**
 * The question as a dialog, for the phone and the computer: the title, what differs, the three
 * answers, and "Ask me next time", which, like a tap outside or Esc, keeps this device's lists as
 * they are and asks again at the next start ([onLater]).
 */
@Composable
fun SyncConflictDialog(conflict: SyncConflict, onChoose: (SyncChoice) -> Unit, onLater: () -> Unit) {
    val s = LocalStrings.current
    TmAlertDialog(
        onDismissRequest = onLater,
        icon = { androidx.compose.material3.Icon(TmIcons.Sync, contentDescription = null, tint = Tone.accent) },
        title = { Text(s.syncplaceConflictTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(SyncConflictWords.message(s, conflict), style = MaterialTheme.typography.bodyMedium)
                SyncConflictChoices(conflict, onChoose, takeFocus = LocalRemoteArrows.current)
            }
        },
        confirmButton = {
            TextButton(onClick = onLater, modifier = Modifier.testTag(SyncConflictTags.LATER)) { Text(s.syncplaceConflictLater) }
        },
        textTakesFocus = true,
    )
}
