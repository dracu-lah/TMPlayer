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
import com.tmplayer.data.AppLockSettings
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.settings.HomeOrderEditor
import com.tmplayer.ui.settings.HomeOrderRow
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.tmplayer.ui.components.ActionToaster
import com.tmplayer.ui.lock.PinPurpose
import com.tmplayer.ui.lock.PinPad
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.AddedChats
import com.tmplayer.data.ChatGate
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.KidsLock
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.components.of
import com.tmplayer.ui.components.rememberFolderMarks
import com.tmplayer.ui.icons.TmIcons
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The folders hidden in this app, for the chips over Chats ([chatPageChips] reads it as it
 * composes). [KeepHiddenFolders] fills it from the settings.
 */
object HiddenFolders {
    var ids by mutableStateOf(emptySet<Int>())
}

@Composable
fun KeepHiddenFolders(settings: SettingsStore) {
    val layout by settings.homeLayout.collectAsState(initial = null)
    LaunchedEffect(layout?.hidden) { layout?.let { HiddenFolders.ids = it.hidden } }
}

/**
 * Runs a change to what a folder is here: after the PIN under the kids lock, as Edit Home asks it,
 * and at once for everyone else.
 */
@Composable
fun rememberKidsGuard(settings: SettingsStore): (() -> Unit) -> Unit {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var guarded by remember { mutableStateOf<(() -> Unit)?>(null) }
    guarded?.let { act ->
        Dialog(onDismissRequest = { guarded = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                PinPad(
                    settings = settings,
                    purpose = PinPurpose.Check,
                    title = s.lockEnterForSettings,
                    onDone = {
                        guarded = null
                        act()
                    },
                    onCancel = { guarded = null },
                )
            }
        }
    }
    return { act -> scope.launch { if (settings.appLock.first().kids) guarded = act else act() } }
}

/**
 * Hide folder from the folder's own page: hidden at once with an Undo, then [onDone] leaves the
 * page. With no [toast] (a television) the Undo stands in a dialog.
 */
@Composable
fun FolderHidden(settings: SettingsStore, folderId: Int, title: String, toast: ActionToaster?, onUndone: () -> Unit, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    // The page is gone by the time the toast is pressed, and its scope with it.
    fun undo() {
        val _ = CoroutineScope(Dispatchers.Default).launch { settings.setFolderHidden(folderId, false) }
    }
    LaunchedEffect(folderId) {
        settings.setFolderHidden(folderId, true)
        if (toast != null) {
            toast(s.foldersHidden(title), s.browseUndo, byPress = true) { undo() }
            onDone()
        }
    }
    if (toast != null) return
    val first = remember { FocusRequester() }
    TmAlertDialog(
        textTakesFocus = true,
        modifier = LocalHeldWindow.current(),
        onDismissRequest = onDone,
        text = { Text(s.foldersHidden(title)) },
        confirmButton = {
            HeroPill(s.commonDone, onDone, focus = first, icon = null, calm = true)
            LaunchedEffect(Unit) { val _ = runCatching { first.requestFocus() } }
        },
        dismissButton = {
            HeroPill(
                s.browseUndo,
                {
                    scope.launch {
                        settings.setFolderHidden(folderId, false)
                        onUndone()
                    }
                },
                icon = null,
                calm = true,
            )
        },
    )
}

/** The added folders Home has found no video in, for Edit Home, which reads none itself. */
object HomeEmptyFolders {
    var ids by mutableStateOf(emptySet<Int>())

    /**
     * The folders of [added] that are known empty: chats read and none to show, or all of them read
     * to the end with no video. [chatsRead] false is a start before the chat list is in, and a read
     * the limits cut short found nothing yet: neither is "No videos yet".
     */
    fun of(
        added: Collection<Int>,
        chatsRead: Boolean,
        members: (Int) -> List<Long>?,
        shown: (Int) -> List<Long>,
        read: (Int) -> com.tmplayer.data.HomeRows.FolderRead?,
    ): Set<Int> = added.filterTo(HashSet()) { id ->
        val videos = read(id)
        (chatsRead && members(id) != null && shown(id).isEmpty()) ||
            (videos?.loaded == true && videos.complete && videos.videos.isEmpty())
    }
}

/** The mark beside a folder row's heading on Home; nothing for a folder Telegram does not list. */
@Composable
fun FolderHeadingMark(folderId: Int, choices: Map<Int, FolderMarkChoice>) {
    val folders = homeFolders()
    val folder = folders.firstOrNull { it.id == folderId } ?: return
    // Worked out over the whole list, so the mark is the one its tile has.
    val marks = rememberFolderMarks(folders, choices)
    FolderMarkTile(marks.of(folder, choices), HEADING_MARK)
}

private val HEADING_MARK = 28.dp

/**
 * Where this start goes ([HomeLayout.startTarget]). A folder waits for Telegram's list of folders
 * and for the kids lock, at most [PLAY_NEWEST_WAIT_MS]; with no answer it is Home.
 */
suspend fun startOn(settings: SettingsStore): Int {
    val layout = settings.homeLayout.first()
    if (layout.openOn <= HomeLayout.OPEN_HOME) {
        val chatsShown = layout.openOn != HomeLayout.OPEN_CHATS || settings.appLock.first().chatsTab == ChatsTab.Shown
        return HomeLayout.startTarget(layout.openOn, emptySet(), layout.hidden, false, chatsShown)
    }
    return withTimeoutOrNull(PLAY_NEWEST_WAIT_MS) {
        val _ = Td.foldersRead.first { it }
        val _ = ChatGate.readings.first { ChatGate.readNow() && AddedChats.readNow() }
        val gate = ChatGate.browsingNow()
        val locked = gate != null && run {
            val _ = FolderBooks.load()
            FolderBooks.book.value.members(layout.openOn).orEmpty().none { KidsLock.allows(gate, it) }
        }
        HomeLayout.startTarget(layout.openOn, Td.folders.value.mapTo(HashSet()) { it.id }, layout.hidden, locked)
    } ?: HomeLayout.OPEN_HOME
}

/** Settings, Home: Home, Chats or a folder to start on. */
@Composable
fun OpenOnSetting(settings: SettingsStore, layout: HomeLayout, remote: Boolean, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val folders = homeFolders().filterNot { it.id in layout.hidden }
    val lock by remember(settings) { settings.appLock }.collectAsState(initial = AppLockSettings())
    // A hidden Chats tab is not offered; a saved "Chats" is kept for when the tab is back.
    val hidden = lock.chatsTab == ChatsTab.Hidden
    // No folders, nothing new on the page (folders plan); unless there is a choice to take back.
    val nothingSaved = layout.openOn == HomeLayout.OPEN_HOME || (hidden && layout.openOn == HomeLayout.OPEN_CHATS)
    if (folders.isEmpty() && nothingSaved) return
    var open by remember { mutableStateOf(false) }
    val choices = listOfNotNull(
        HomeLayout.OPEN_HOME to s.browseTabHome,
        (HomeLayout.OPEN_CHATS to s.browseTabChats).takeUnless { hidden },
    ) +
        folders.map { it.id to it.title }
    // A folder that is gone or hidden starts on Home, and says so.
    val chosen = choices.firstOrNull { it.first == layout.openOn } ?: choices.first()
    val label = "${s.settingsOpenOn}: ${chosen.second}"
    if (remote) {
        HeroPill(label, { open = true }, modifier, icon = null, calm = true, compact = true)
    } else {
        TextButton(onClick = { open = true }, modifier = modifier) { Text(label) }
    }
    if (!open) return
    val first = remember { FocusRequester() }
    TmAlertDialog(
        textTakesFocus = true,
        modifier = LocalHeldWindow.current(),
        onDismissRequest = { open = false },
        title = { Text(s.settingsOpenOn) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (value, name) ->
                    val on = value == chosen.first
                    HeroPill(
                        name,
                        {
                            scope.launch { settings.setOpenOn(value) }
                            open = false
                        },
                        Modifier.fillMaxWidth().semantics { selected = on },
                        stretch = true,
                        focus = first.takeIf { on },
                        icon = TmIcons.Check.takeIf { on },
                        calm = true,
                    )
                }
                if (remote) LaunchedEffect(Unit) { val _ = runCatching { first.requestFocus() } }
            }
        },
        confirmButton = { HeroPill(s.commonCancel, { open = false }, icon = null, calm = true) },
    )
}

/**
 * Play newest from a folder's tile: the folder is read as its page reads it, the video plays, and
 * [onNothing] runs where there is none to play (or nothing answered in [PLAY_NEWEST_WAIT_MS]).
 */
@Composable
internal fun FolderPlayNewest(
    settings: SettingsStore,
    folderId: Int,
    finished: (MediaItem) -> Boolean,
    onPlay: (MediaItem, String) -> Unit,
    onNothing: () -> Unit,
    onDone: () -> Unit,
) {
    val model = remember(folderId) {
        FolderViewModel(folderId, TdFolderSource(combine(settings.minSizeBytes, settings.maxSizeBytes) { min, max -> min to max }))
    }
    DisposableEffect(model) { onDispose { model.viewModelScope.cancel() } }
    LaunchedEffect(model) {
        val page = withTimeoutOrNull(PLAY_NEWEST_WAIT_MS) { model.state.first { !it.loading } }
        val video = page?.playNewest(finished)
        if (video == null) onNothing() else onPlay(video, page.names[video.chatId].orEmpty())
        onDone()
    }
}

private const val PLAY_NEWEST_WAIT_MS = 15_000L

/** The folders Home can add a video row for: the ones Chats shows as chips. */
@Composable
private fun homeFolders(): List<com.tmplayer.data.ChatFolderSummary> {
    val all by Td.folders.collectAsState()
    return remember(all) { chipFolders(all) }
}

/** "Add a folder": every folder with a switch for its video row on Home. */
@Composable
fun HomeFoldersDialog(settings: SettingsStore, layout: HomeLayout, remote: Boolean, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val (hidden, folders) = homeFolders().partition { it.id in layout.hidden }
    val none = s.foldersNoVideos
    val off = s.commonOff
    val rows = folders.map { folder ->
        val key = HomeOrder.folderKey(folder.id)
        val on = folder.id in layout.folders && key !in layout.off
        HomeOrderRow(key, layout.rowNames[key] ?: folder.title, off.takeIf { !on } ?: none.takeIf { folder.id in HomeEmptyFolders.ids }, on = on, movable = false)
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
                hidden.forEach { folder ->
                    HeroPill(
                        "${s.settingsHiddenChatsShow}: ${folder.title}",
                        { scope.launch { settings.setFolderHidden(folder.id, false) } },
                        Modifier.fillMaxWidth(),
                        stretch = true,
                        icon = null,
                        calm = true,
                    )
                }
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
    val kept = layout.rowNames[target.key].orEmpty()
    var name by remember(target.key, kept) { mutableStateOf(kept) }
    val nameField = LocalHomeNameField.current
    val first = remember { FocusRequester() }
    fun keep(typed: String?) {
        // An untouched box is not saved: it may be the empty one of settings not read yet.
        if (typed != kept) scope.launch { settings.setHomeRowName(target.key, typed) }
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
    if (homeFolders().isEmpty()) return
    var open by remember { mutableStateOf(false) }
    if (remote) {
        HeroPill(s.homeAddFolder, { open = true }, modifier, icon = null, calm = true, compact = true)
    } else {
        TextButton(onClick = { open = true }, modifier = modifier) { Text(s.homeAddFolder) }
    }
    if (open) HomeFoldersDialog(settings, layout, remote) { open = false }
}
