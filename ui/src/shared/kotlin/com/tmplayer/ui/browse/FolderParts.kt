package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.settings.HomeOrderEditor
import com.tmplayer.ui.settings.HomeOrderRow
import kotlinx.coroutines.launch

/** The folders Home can add a video row for: the ones Chats shows as chips. */
@Composable
private fun homeFolders(): List<com.tmplayer.data.ChatFolderSummary> {
    val all by Td.folders.collectAsState()
    return remember(all) { chipFolders(all) }
}

/**
 * Forgets the added folders Telegram no longer lists, so an id it hands to a new folder starts
 * clean. Only once it has said which folders there are.
 */
@Composable
internal fun ForgetGoneFolders(settings: SettingsStore) {
    val all by Td.folders.collectAsState()
    val read by Td.foldersRead.collectAsState()
    LaunchedEffect(settings, all, read) {
        // Asked again here: a session that ended since then has an empty list and is no answer.
        if (read && Td.foldersRead.value) settings.pruneHomeFolders(all.mapTo(HashSet()) { it.id })
    }
}

/** "Add a folder": every folder with a switch for its video row on Home. */
@Composable
fun HomeFoldersDialog(settings: SettingsStore, layout: HomeLayout, remote: Boolean, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val folders = homeFolders()
    val off = s.commonOff
    val rows = folders.map { folder ->
        val key = HomeOrder.folderKey(folder.id)
        val on = folder.id in layout.folders && key !in layout.off
        HomeOrderRow(key, layout.rowNames[key] ?: folder.title, off.takeIf { !on }, on = on, movable = false)
    }
    // A dialog opens with nothing focused: a remote starts on Done, Up goes into the list.
    val first = remember { FocusRequester() }
    TmAlertDialog(
        textTakesFocus = true,
        modifier = LocalHeldWindow.current(),
        onDismissRequest = onDismiss,
        title = { Text(s.homeAddFolder) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeOrderEditor(
                    rows,
                    onOrder = {},
                    remote = remote,
                    onToggle = { key, on ->
                        HomeOrder.folderOf(key)?.let { id -> scope.launch { settings.setHomeFolder(id, on) } }
                    },
                )
            }
        },
        confirmButton = {
            HeroPill(s.commonDone, onDismiss, focus = first, icon = null, calm = true)
            if (remote) LaunchedEffect(Unit) { val _ = runCatching { first.requestFocus() } }
        },
    )
}

/** A folder row's own name on Home; "Default" gives Telegram's back. Nothing changes in Telegram. */
@Composable
fun HomeFolderNameDialog(settings: SettingsStore, target: HomeRowTarget, layout: HomeLayout, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val folderName = homeFolders().firstOrNull { HomeOrder.folderKey(it.id) == target.key }?.title.orEmpty()
    var name by remember(target.key) { mutableStateOf(layout.rowNames[target.key].orEmpty()) }
    val nameField = LocalHomeNameField.current
    val first = remember { FocusRequester() }
    fun keep(typed: String?) {
        scope.launch { settings.setHomeRowName(target.key, typed) }
        onDismiss()
    }
    TmAlertDialog(
        textTakesFocus = true,
        onDismissRequest = onDismiss,
        title = { Text(s.homeRenameRow) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                nameField(name, { name = it.take(HomeLayout.NAME_MAX) }, folderName) { keep(name) }
                Text(s.homeFolderInTelegram(folderName))
            }
        },
        confirmButton = {
            HeroPill(s.commonDone, { keep(name) }, Modifier.focusRequester(first), icon = null, calm = true)
            LaunchedEffect(Unit) { val _ = runCatching { first.requestFocus() } }
        },
        dismissButton = { HeroPill(s.homeRowDefault, { keep(null) }, icon = null, calm = true) },
    )
}

/** Edit Home's "Add a folder" button in Settings; nothing for an account without folders. */
@Composable
fun HomeFoldersSetting(settings: SettingsStore, layout: HomeLayout, remote: Boolean, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    ForgetGoneFolders(settings)
    if (homeFolders().isEmpty()) return
    var open by remember { mutableStateOf(false) }
    if (remote) {
        HeroPill(s.homeAddFolder, { open = true }, modifier, icon = null, calm = true, compact = true)
    } else {
        TextButton(onClick = { open = true }, modifier = modifier) { Text(s.homeAddFolder) }
    }
    if (open) HomeFoldersDialog(settings, layout, remote) { open = false }
}
