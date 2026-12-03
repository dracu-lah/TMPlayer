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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

    /**
     * What [choice] takes away from every device (HX96 review): the entries only the losing side
     * holds, or, for a question stored before they were counted, that whole side (no fewer go).
     */
    fun removed(conflict: SyncConflict, choice: SyncChoice): SyncSide = conflict.removes(choice) ?: when (choice) {
        SyncChoice.Merge -> SyncSide()
        SyncChoice.KeepHere -> conflict.there
        SyncChoice.TakeThere -> conflict.here
    }

    /** Whether [choice] asks once more before it is done: it takes something away from every device. */
    fun confirms(conflict: SyncConflict, choice: SyncChoice): Boolean = choice != SyncChoice.Merge && removed(conflict, choice).total > 0

    /** "Removes 12 in Continue watching, ... from all your devices", with where the copy is kept. */
    fun confirm(s: Messages, conflict: SyncConflict, choice: SyncChoice): String {
        val counts = counts(s, removed(conflict, choice))
        return if (choice == SyncChoice.KeepHere) s.syncplaceConflictConfirmHere(counts) else s.syncplaceConflictConfirmThere(counts)
    }
}

/** Test tags of the three answers, for the focus tests of every platform. */
object SyncConflictTags {
    const val MERGE = "sync-conflict-merge"
    const val HERE = "sync-conflict-here"
    const val THERE = "sync-conflict-there"
    const val LATER = "sync-conflict-later"
    const val CONFIRM = "sync-conflict-confirm"
    const val BACK = "sync-conflict-back"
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
    val hereRow = remember { FocusRequester() }
    val thereRow = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    // The answer that takes entries away from every device, waiting for its second press (HX96 review).
    var pending by remember(conflict) { mutableStateOf<SyncChoice?>(null) }
    // The row to give the remote back to after Back, so the viewer is where they were.
    var returnTo by remember(conflict) { mutableStateOf<SyncChoice?>(null) }
    val confirming = pending
    if (confirming != null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.syncplaceConflictConfirmTitle, style = MaterialTheme.typography.titleMedium, color = Tone.text)
            Text(SyncConflictWords.confirm(s, conflict, confirming), style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            // Back first and focused: the press that loses nothing is the easy one.
            ChoiceRow(
                title = s.commonBack,
                icon = TmIcons.ArrowBack,
                modifier = Modifier.fillMaxWidth().focusRequester(back).testTag(SyncConflictTags.BACK),
                onClick = {
                    returnTo = confirming
                    pending = null
                },
            )
            ChoiceRow(
                title = s.syncplaceConflictConfirmYes,
                icon = TmIcons.Delete,
                modifier = Modifier.fillMaxWidth().testTag(SyncConflictTags.CONFIRM),
                onClick = { onChoose(confirming) },
            )
        }
        if (takeFocus) LaunchedEffect(confirming) { runCatching { back.requestFocus() } }
        return
    }
    val choose = { choice: SyncChoice -> if (SyncConflictWords.confirms(conflict, choice)) pending = choice else onChoose(choice) }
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
            modifier = Modifier.fillMaxWidth().focusRequester(hereRow).testTag(SyncConflictTags.HERE),
            onClick = { choose(SyncChoice.KeepHere) },
        )
        ChoiceRow(
            title = SyncConflictWords.there(s, conflict),
            detail = SyncConflictWords.thereDetail(s, conflict),
            icon = TmIcons.Tv,
            modifier = Modifier.fillMaxWidth().focusRequester(thereRow).testTag(SyncConflictTags.THERE),
            onClick = { choose(SyncChoice.TakeThere) },
        )
    }
    if (takeFocus) {
        LaunchedEffect(returnTo) {
            val target = when (returnTo) {
                SyncChoice.KeepHere -> hereRow
                SyncChoice.TakeThere -> thereRow
                else -> first
            }
            runCatching { target.requestFocus() }
        }
    }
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
