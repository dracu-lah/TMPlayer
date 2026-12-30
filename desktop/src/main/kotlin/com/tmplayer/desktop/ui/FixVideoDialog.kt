package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MatchChoice
import com.tmplayer.data.VideoCorrections
import com.tmplayer.data.VideoFix
import com.tmplayer.desktop.os.FilePicker
import com.tmplayer.ui.browse.FixVideoState
import com.tmplayer.ui.browse.OwnPosterPreview
import com.tmplayer.ui.browse.fixOwnDetail
import com.tmplayer.ui.browse.fixOwnLabel
import com.tmplayer.ui.browse.prepareOwnPoster
import com.tmplayer.ui.browse.fixAutomaticDetail
import com.tmplayer.ui.browse.fixPickedDetail
import com.tmplayer.ui.browse.fixReportDetail
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.TmRadioButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone

/**
 * The title to show for a saved record of a video (a download, a Watched entry): the viewer's own
 * where they renamed it, else [title]. Redraws when a rename is made.
 */
@Composable
internal fun correctedTitle(chatId: Long, messageId: Long, title: String): String {
    val corrections by VideoCorrections.state.collectAsState()
    return corrections["$chatId:$messageId"]?.title ?: title
}

/**
 * "Fix this video" on the desktop (2026-12-05): the phone's sheet as a dialog, in place of Rename,
 * Wrong match, Choose the right poster and Wrong title?. The name field has the keyboard when it
 * opens; Tab walks "Use the file name", the three match choices (one marked, the one stored, so a
 * save never changes it by itself), the report tick (off until the viewer ticks it, the exact two
 * lines shown under it) and Save. "Choose the right title" opens the list of titles over this
 * dialog; Escape closes that first. Enter in the field saves.
 */
@Composable
internal fun FixVideoDialog(state: FixVideoState, onSave: () -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val fix = state.fix
    val field = remember { FocusRequester() }
    val save: () -> Unit = { if (state.takeSave()) onSave() }
    val scope = rememberCoroutineScope()
    // The OS's own file dialog; the file is read here, checked and cut, never uploaded or sent anywhere.
    val chooseOwn: () -> Unit = {
        state.ownBusy = true
        state.ownFault = null
        scope.launch {
            val file = runCatchingCancellable { FilePicker.openImages(s.fixOwn, 1).firstOrNull() }.getOrNull()
            if (file == null) {
                state.ownBusy = false
            } else {
                val read = withContext(Dispatchers.IO) { readPickedImage(file) }
                state.chooseOwn(prepareOwnPoster(read.first, read.second))
            }
        }
    }
    TmAlertDialog(
        onDismissRequest = onDismiss,
        keepOnOutsidePress = state.fix.changed,
        title = { Text(s.fixTitle) },
        text = {
            Column(
                Modifier.width(480.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FixHeading(s.fixName)
                val held = com.tmplayer.ui.components.rememberHeldText(fix.name)
                OutlinedTextField(
                    value = held.value,
                    onValueChange = { held.edit(it, { text -> state.fix = state.fix.withName(text) }) },
                    label = { Text(s.fixNameHint) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(field).testTag("fix-name"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.fixFileNameDetail(fix.automaticName.ifBlank { state.item.fileName }),
                        color = Tone.muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { state.fix = fix.useFileName() }, enabled = fix.name.trim() != fix.automaticName) {
                        Text(s.fixFileName)
                    }
                }
                val captionTitle = VideoFix.captionTitle(state.item.caption)
                if (captionTitle.isNotEmpty() && captionTitle != VideoFix.clean(fix.name)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            s.fixCaptionDetail(captionTitle),
                            color = Tone.muted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { state.fix = fix.useCaption(state.item.caption) }, modifier = Modifier.testTag("fix-caption")) {
                            Text(s.fixCaption)
                        }
                    }
                }

                FixHeading(s.fixMatch)
                Column(Modifier.selectableGroup()) {
                    MatchRow(s.fixAutomatic, fixAutomaticDetail(state), fix.match == MatchChoice.Automatic, "fix-auto") {
                        state.choose(MatchChoice.Automatic)
                    }
                    MatchRow(s.fixPicked, fixPickedDetail(state), fix.match is MatchChoice.Picked, "fix-pick") { state.picking = true }
                    MatchRow(s.fixNone, s.fixNoneDetail, fix.match == MatchChoice.None, "fix-none") { state.choose(MatchChoice.None) }
                }

                FixHeading(s.fixOwnSection)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (fix.ownPoster) OwnPosterPreview(state, Modifier.testTag("fix-own-preview"), description = s.fixOwnPicture)
                    Column(Modifier.weight(1f)) {
                        Text(fixOwnDetail(state), color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = chooseOwn, enabled = !state.ownBusy, modifier = Modifier.testTag("fix-own")) { Text(fixOwnLabel(state)) }
                            if (fix.ownPoster) {
                                TextButton(onClick = { state.removeOwn() }, modifier = Modifier.testTag("fix-own-remove")) { Text(s.fixOwnRemove) }
                            }
                        }
                    }
                }

                if (state.canReportTitle) {
                    FixHeading(s.fixReport)
                    Text(fixReportDetail(state), color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                    if (fix.canReport) {
                        CheckRow(fix.report, { state.fix = state.fix.withReport(it) }, s.fixReportTick, Modifier.testTag("fix-report"))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = save, modifier = Modifier.testTag("fix-save")) { Text(s.fixSave) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.commonCancel) } },
    )
    FocusWhenShown(field)
    if (state.picking) {
        PosterPickerDialog(
            item = state.item,
            correction = state.pickerCorrection,
            shown = state.shown,
            onPick = { choice, others -> state.pick(choice, others) },
            onReset = { state.pickAutomatic() },
            onDismiss = { state.picking = false },
        )
    }
}

@Composable
private fun FixHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Tone.accent,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

/**
 * The bytes of the picture [file], never more than [com.tmplayer.data.CustomPoster.MAX_FILE_BYTES]:
 * a bigger file is "too big" after reading none of it. A file that cannot be opened has no bytes.
 */
internal fun readPickedImage(file: java.io.File): Pair<ByteArray?, Boolean> = try {
    val max = com.tmplayer.data.CustomPoster.MAX_FILE_BYTES
    if (file.length() > max) {
        null to true
    } else {
        // Read one past the cap: a file that grew, or a stream that lies about its length, still stops.
        val bytes = file.inputStream().use { it.readNBytes(max + 1) }
        if (bytes.size > max) null to true else bytes to false
    }
} catch (e: Exception) {
    null to false
}

/** One of the three match choices: a radio, its words and its second line, as one control. */
@Composable
private fun MatchRow(label: String, detail: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(tag)
            // no-press: desktop row: hover and ripple are the recipe
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TmRadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Text(label)
            Text(detail, color = Tone.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
