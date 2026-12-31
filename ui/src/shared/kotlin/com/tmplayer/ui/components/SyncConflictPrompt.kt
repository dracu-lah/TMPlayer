package com.tmplayer.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SyncChoice
import com.tmplayer.data.SyncConflict
import com.tmplayer.data.SyncSide
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing
import kotlinx.coroutines.delay

/**
 * The words of the question asked when this device and the sync file disagree (HX96), the same on
 * the phone, the television and the computer.
 */
object SyncConflictWords {

    fun counts(s: Messages, side: SyncSide): String = s.syncplaceConflictCounts(side.resume, side.watchLater, side.favourites)

    /** The other device by the name the file carries, or "your other device" for a file from a build that wrote none. */
    fun otherDevice(s: Messages, conflict: SyncConflict): String = conflict.device.trim().ifEmpty { s.syncplaceConflictOtherDevice }

    fun there(s: Messages, conflict: SyncConflict): String = s.syncplaceConflictThere(otherDevice(s, conflict))

    fun thereDetail(s: Messages, conflict: SyncConflict): String {
        val counts = shortCounts(s, conflict.there)
        // A file with no time (an older build's, or garbage) says what it holds, and the same warning.
        if (conflict.at <= 0L) return s.syncplaceConflictHereDetail(counts)
        return s.syncplaceConflictThereDetail(s.formatter.dateTime(conflict.at), counts)
    }

    fun hereDetail(s: Messages, conflict: SyncConflict): String = s.syncplaceConflictHereDetail(shortCounts(s, conflict.here))

    /** [counts] in the few words an answer's own line has room for. */
    fun shortCounts(s: Messages, side: SyncSide): String = s.syncplaceConflictShortCounts(side.resume, side.watchLater, side.favourites)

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

private const val CONFIRM_ARM_MS = 300L
private const val ANSWER_REOPEN_MS = 2_000L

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
 * One answer of the question, for the platform to draw as a button: [primary] is the filled one
 * (the answer that loses nothing), and [modifier] carries its focus and test tag.
 */
class SyncOption(
    val title: String,
    val detail: String?,
    val icon: ImageVector,
    val primary: Boolean,
    val modifier: Modifier,
    val onClick: () -> Unit,
)

/**
 * [SyncOption] on a phone and a computer: a full width button, filled or outlined, with its icon,
 * its words and a chevron. The television passes its own.
 */
@Composable
fun SyncOptionButton(option: SyncOption) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Large)
    val modifier = option.modifier.heightIn(min = 56.dp).focusRing(focused, shape, color = Tone.text)
    val padding = PaddingValues(horizontal = 16.dp, vertical = Space.X2)
    val content: @Composable RowScope.() -> Unit = {
        Icon(option.icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(option.title, style = MaterialTheme.typography.titleSmall)
            if (option.detail != null) Text(option.detail, style = MaterialTheme.typography.bodySmall)
        }
        if (option.detail != null) Icon(TmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp))
    }
    if (option.primary) {
        val scheme = MaterialTheme.colorScheme
        PressButton(
            onClick = option.onClick,
            modifier = modifier,
            shape = shape,
            // The pair TmButton fills with: a dark theme's primary is a pale tint.
            colors = if (LocalDarkTheme.current) {
                ButtonDefaults.buttonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
            } else {
                ButtonDefaults.buttonColors()
            },
            contentPadding = padding,
            interactionSource = source,
            content = content,
        )
    } else {
        PressOutlinedButton(
            onClick = option.onClick,
            modifier = modifier,
            shape = shape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Tone.text),
            contentPadding = padding,
            interactionSource = source,
            content = content,
        )
    }
}

/**
 * The three answers as buttons, the recommended one first and filled: Merge; Use this device; Use the other
 * device, each with what it keeps. With [takeFocus] the first takes the remote or the keyboard as it
 * appears, so a television's OK on the first press is the answer that loses nothing.
 */
@Composable
fun SyncConflictChoices(
    conflict: SyncConflict,
    onChoose: (SyncChoice) -> Unit,
    modifier: Modifier = Modifier,
    takeFocus: Boolean = false,
    option: @Composable (SyncOption) -> Unit = { SyncOptionButton(it) },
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
    // One answer only: a second press before the question is gone must not take anything twice.
    var answered by remember(conflict) { mutableStateOf(false) }
    // The question goes as soon as an answer is stored: still up after this, it was not, so ask again.
    if (answered) {
        LaunchedEffect(conflict) {
            delay(ANSWER_REOPEN_MS)
            answered = false
        }
    }
    val answer = { choice: SyncChoice ->
        if (!answered) {
            answered = true
            onChoose(choice)
        }
    }
    val confirming = pending
    // "Remove them" can be drawn under a finger that is still double tapping: it waits a moment.
    var armed by remember(pending) { mutableStateOf(false) }
    if (confirming != null) {
        LaunchedEffect(confirming) {
            delay(CONFIRM_ARM_MS)
            armed = true
        }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.syncplaceConflictConfirmTitle, style = MaterialTheme.typography.titleMedium, color = Tone.text)
            Text(SyncConflictWords.confirm(s, conflict, confirming), style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            // Back first, filled and focused: the press that loses nothing is the easy one.
            option(
                SyncOption(s.commonBack, null, TmIcons.ArrowBack, primary = true, Modifier.fillMaxWidth().focusRequester(back).testTag(SyncConflictTags.BACK)) {
                    returnTo = confirming
                    pending = null
                },
            )
            option(
                SyncOption(s.syncplaceConflictConfirmYes, null, TmIcons.Delete, primary = false, Modifier.fillMaxWidth().testTag(SyncConflictTags.CONFIRM)) {
                    if (armed) answer(confirming)
                },
            )
        }
        if (takeFocus) LaunchedEffect(confirming) { runCatching { back.requestFocus() } }
        return
    }
    val choose = { choice: SyncChoice -> if (SyncConflictWords.confirms(conflict, choice)) pending = choice else answer(choice) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        option(
            SyncOption(
                s.syncplaceConflictMerge, s.syncplaceConflictMergeDetail, TmIcons.Sync, primary = true,
                Modifier.fillMaxWidth().focusRequester(first).testTag(SyncConflictTags.MERGE),
            ) { answer(SyncChoice.Merge) },
        )
        option(
            SyncOption(
                s.syncplaceConflictHere, SyncConflictWords.hereDetail(s, conflict), TmIcons.Phone, primary = false,
                Modifier.fillMaxWidth().focusRequester(hereRow).testTag(SyncConflictTags.HERE),
            ) { choose(SyncChoice.KeepHere) },
        )
        option(
            SyncOption(
                SyncConflictWords.there(s, conflict), SyncConflictWords.thereDetail(s, conflict), TmIcons.Tv, primary = false,
                Modifier.fillMaxWidth().focusRequester(thereRow).testTag(SyncConflictTags.THERE),
            ) { choose(SyncChoice.TakeThere) },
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
        icon = { Icon(TmIcons.Sync, contentDescription = null, tint = Tone.accent) },
        title = { Text(s.syncplaceConflictTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.syncplaceConflictMessage, style = MaterialTheme.typography.bodyMedium)
                SyncConflictChoices(conflict, onChoose, takeFocus = LocalRemoteArrows.current)
            }
        },
        confirmButton = {
            TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp).testTag(SyncConflictTags.LATER)) { Text(s.syncplaceConflictLater) }
        },
        textTakesFocus = true,
    )
}
