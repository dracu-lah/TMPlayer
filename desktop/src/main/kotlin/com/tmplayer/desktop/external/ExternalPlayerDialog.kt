package com.tmplayer.desktop.external

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tmplayer.desktop.os.FilePicker
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.TmRadioButton
import com.tmplayer.ui.components.pressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Play with", the phone's chooser: a player, then Just once or Always. */
@Composable
fun ExternalPlayerDialog(playback: ExternalPlayback) {
    val ask by playback.asking.collectAsState()
    val waiting = ask ?: return
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var picked by remember(waiting) { mutableStateOf(waiting.players.firstOrNull()) }
    var bad by remember(waiting) { mutableStateOf<String?>(null) }
    val players = remember(waiting, picked) { (waiting.players + listOfNotNull(picked)).distinctBy { it.path } }
    TmAlertDialog(
        onDismissRequest = playback::dismiss,
        title = { Text(s.externalChooserTitle) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                val note = bad?.let { s.externalNotHanded(app = it) }
                    ?: waiting.gone?.let { s.externalChooserGone(app = it) }
                    ?: if (players.isEmpty()) s.externalNoApps else s.externalChooserNote
                Text(note, style = MaterialTheme.typography.bodySmall)
                players.forEach { player -> PlayerLine(player.name, player.path, player == picked) { picked = player } }
                TextButton(onClick = {
                    scope.launch {
                        val file = FilePicker.openProgram(s.externalChooseProgram) ?: return@launch
                        val path = file.absolutePath
                        if (ExternalSystem.isProgram(path)) picked = PlayerDetector.program(path) else bad = file.name
                    }
                }) { Text(s.externalChooseProgram) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = picked != null, onClick = { picked?.let { playback.pick(waiting, it, always = true) } }) { Text(s.externalAlways) }
                TextButton(enabled = picked != null, onClick = { picked?.let { playback.pick(waiting, it, always = false) } }) { Text(s.externalJustOnce) }
            }
        },
        dismissButton = { TextButton(onClick = playback::dismiss) { Text(s.commonCancel) } },
    )
}

/** Settings' Default player: TMPlayer, Ask, each player found, or a program of the viewer's own. */
@Composable
fun DefaultPlayerDialog(playback: ExternalPlayback, current: DesktopChoice, onClose: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val players by produceState(emptyList<DesktopPlayer>(), current) { value = withContext(Dispatchers.IO) { playback.players() } }
    fun pick(choice: DesktopChoice) {
        playback.setChoice(choice)
        onClose()
    }
    TmAlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.settingsDefaultPlayer) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(s.settingsDefaultPlayerNote, style = MaterialTheme.typography.bodySmall)
                PlayerLine(s.externalTmplayer, s.externalTmplayerDetail, current == DesktopChoice.TmPlayer) { pick(DesktopChoice.TmPlayer) }
                PlayerLine(s.settingsDefaultPlayerAsk, s.settingsDefaultPlayerAskDetail, current == DesktopChoice.Ask) { pick(DesktopChoice.Ask) }
                players.forEach { player ->
                    val own = player.id == PlayerDetector.PROGRAM_ID
                    val selected = if (own) current == DesktopChoice.Program(player.path) else current == DesktopChoice.Known(player.id)
                    PlayerLine(player.name, player.path, selected) { pick(if (own) DesktopChoice.Program(player.path) else DesktopChoice.Known(player.id)) }
                }
                TextButton(onClick = {
                    scope.launch {
                        val file = FilePicker.openProgram(s.externalChooseProgram) ?: return@launch
                        if (ExternalSystem.isProgram(file.absolutePath)) pick(DesktopChoice.Program(file.absolutePath))
                    }
                }) { Text(s.externalChooseProgram) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(s.commonClose) } },
    )
}

@Composable
private fun PlayerLine(name: String, detail: String, selected: Boolean, onPick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interactions)
            .selectable(selected, interactionSource = interactions, indication = LocalIndication.current, role = Role.RadioButton, onClick = onPick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TmRadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(name)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
