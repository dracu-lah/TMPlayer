package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.tmplayer.ui.components.TmAlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.lock.PinPad
import com.tmplayer.ui.lock.PinPurpose
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.Td
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.HomeRows
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.components.ActionToaster
import com.tmplayer.ui.components.of
import com.tmplayer.ui.components.rememberFolderMarks
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.settings.HomeOrderEditor
import com.tmplayer.ui.settings.HomeOrderRow
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch

/** The key of the offline Continue watching row, [com.tmplayer.data.HomeRow.Continue] on this phone. */
const val ON_PHONE_KEY = "on-phone"

/**
 * What a held heading or tile opens: the row's menu, by its [HomeOrder] key. From a folder's tile,
 * [folder] is that folder and [folders] the row's, whose marks Change icon reads.
 */
data class HomeRowTarget(val key: String, val title: String, val folder: ChatFolderSummary? = null, val folders: List<ChatFolderSummary> = emptyList())

/**
 * How a television's hold menus, which open outside Home, take off the row the remote is in: Home
 * says which row that is, the menu asks for its removal, [HomeEditHost] does it with Undo.
 */
object HomeRowAsk {
    /** The row the remote is in and its place among the rows; null off Home's rows. */
    var focused: HomeRowTarget? = null
    var focusedAt = 0

    var remove by mutableStateOf<HomeRowTarget?>(null)

    /** Counts up as a removal or its Undo is settled, for Home to put the remote back. */
    var settled by mutableStateOf(0)
}

/** The words for what was taken away and the way to give it back. */
class HomeUndo(val text: String, val undo: suspend () -> Unit)

/** Home's own editing, from the rows themselves ([HomeEditHost]). */
class HomeEdit {
    /** The row whose menu is up. */
    var menu by mutableStateOf<HomeRowTarget?>(null)

    /** What was just taken away, while its Undo stands in the menu's place (a television). */
    var removed by mutableStateOf<HomeUndo?>(null)

    /** The folder tile Play newest was pressed on. */
    var playing by mutableStateOf<ChatFolderSummary?>(null)

    /** The channels editor is up. */
    var channels by mutableStateOf(false)

    /** The folder whose icon is being changed. */
    var icon by mutableStateOf<HomeRowTarget?>(null)

    /** The sheet that adds folders' video rows is up. */
    var folders by mutableStateOf(false)

    /** The folder row being renamed. */
    var renaming by mutableStateOf<HomeRowTarget?>(null)

    fun open(key: String, title: String) {
        removed = null
        menu = HomeRowTarget(key, title)
    }

    fun openFolder(key: String, title: String, folder: ChatFolderSummary, folders: List<ChatFolderSummary>) {
        removed = null
        menu = HomeRowTarget(key, title, folder, folders)
    }
}

/** The field My channels' name is typed into: (value, onValueChange, hint, onDone). A television's app gives its own. */
val LocalHomeNameField = staticCompositionLocalOf<@Composable (String, (String) -> Unit, String, () -> Unit) -> Unit> {
    { value, onValueChange, hint, _ ->
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(hint) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * What a window opened by holding OK puts on itself, so the release of that hold does not press the
 * button that has just taken focus. A television's app gives `ignoreStrayRelease`.
 */
val LocalHeldWindow = staticCompositionLocalOf<@Composable () -> Modifier> { { Modifier } }

/**
 * My channels' tiles as Home last listed them, newest video known first, for Edit Home's editor:
 * it has no videos to order by, and another order there would move Home's tiles on the first move.
 */
object HomeChannelOrder {
    var ids by mutableStateOf(emptyList<Long>())
}

/** Null where Home cannot be edited from its rows (a test of a pane alone). */
val LocalHomeEdit = staticCompositionLocalOf<HomeEdit?> { null }

/**
 * Holds the row menu and the channels editor over Home, and gives [content] the [HomeEdit] that
 * opens them. Removing a row says so with Undo: in the usual notice where a finger or a pointer
 * can reach it ([undoToast]), and in the menu's own window on a television.
 */
@Composable
fun HomeEditHost(
    settings: SettingsStore,
    channels: List<ChatSummary>,
    layout: HomeLayout,
    onEditHome: () -> Unit,
    undoToast: ActionToaster?,
    remote: Boolean,
    /** Plays a video for a folder tile's Play newest; null leaves that line out. */
    onPlay: ((MediaItem, String) -> Unit)? = null,
    finished: (MediaItem) -> Boolean = { false },
    onOpenFolder: (Int) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val edit = remember { HomeEdit() }
    CompositionLocalProvider(LocalHomeEdit provides edit) { content() }
    // A folder deleted in Telegram takes its chosen icon: the next new folder gets its id.
    val gone by Td.foldersGone.collectAsState()
    LaunchedEffect(gone) {
        if (gone.isEmpty()) return@LaunchedEffect
        settings.dropFolderMarks(gone)
        Td.foldersGone.value -= gone
    }
    ForgetGoneFolders(settings)
    fun offerUndo(text: String, undo: suspend () -> Unit) {
        edit.menu = null
        if (undoToast != null) {
            undoToast(text, s.browseUndo, byPress = true) { scope.launch { undo() } }
        } else {
            edit.removed = HomeUndo(text, undo)
        }
    }
    fun remove(target: HomeRowTarget) {
        scope.launch { settings.setHomeRowOn(target.key, false) }
        offerUndo(s.homeRowRemoved(target.title)) { settings.setHomeRowOn(target.key, true) }
    }
    // Changing what a folder is here asks for the PIN, as Edit Home's page in Settings does.
    val lock by settings.appLock.collectAsState(initial = null)
    var guarded by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guard(act: () -> Unit) {
        edit.menu = null
        if (lock?.pinSet == false) act() else guarded = act
    }
    val asked = HomeRowAsk.remove
    LaunchedEffect(asked) {
        if (asked != null) {
            HomeRowAsk.remove = null
            remove(asked)
        }
    }
    val menu = edit.menu
    val removed = edit.removed
    if (menu != null) {
        val focus = remember { FocusRequester() }
        // The offline "on this phone" row is not a row of Home's layout: there is nothing to remove.
        val tile = menu.folder
        val removable = menu.key != ON_PHONE_KEY && tile == null
        TmAlertDialog(
            textTakesFocus = true,
            modifier = LocalHeldWindow.current(),
            onDismissRequest = { edit.menu = null },
            title = { Text(menu.folder?.title ?: menu.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    @Composable
                    fun line(label: String, focus: FocusRequester? = null, onClick: () -> Unit) {
                        HeroPill(label, onClick, Modifier.fillMaxWidth(), stretch = true, focus = focus, icon = null, calm = true)
                    }
                    if (tile != null) {
                        val key = HomeOrder.folderKey(tile.id)
                        val onHome = tile.id in layout.folders && key !in layout.off
                        if (onPlay != null) {
                            line(s.foldersPlayNewest, focus) {
                                edit.menu = null
                                edit.playing = tile
                            }
                        }
                        line(if (onHome) s.homeRemoveRow else s.foldersAddToHome, focus.takeIf { onPlay == null }) {
                            guard {
                                scope.launch { settings.setHomeFolder(tile.id, !onHome) }
                                if (onHome) offerUndo(s.homeRowRemoved(tile.title)) { settings.setHomeFolder(tile.id, true) }
                            }
                        }
                        line(s.pickerChooseChats) { guard { AddChatsRequest.ask() } }
                        line(s.foldersOpenHere) { guard { scope.launch { settings.setOpenOn(tile.id) } } }
                        line(s.foldersHide) {
                            guard {
                                scope.launch { settings.setFolderHidden(tile.id, true) }
                                offerUndo(s.foldersHidden(tile.title)) { settings.setFolderHidden(tile.id, false) }
                            }
                        }
                        line(s.foldersChangeIcon) { guard { edit.icon = menu } }
                    }
                    if (removable) {
                        line(s.homeRemoveRow, focus) {
                            remove(menu)
                        }
                    }
                    LaunchedEffect(Unit) { val _ = runCatching { focus.requestFocus() } }
                    if (menu.key == HomeOrder.MY_CHANNELS) {
                        line(s.homeChooseChannels) {
                            edit.menu = null
                            edit.channels = true
                        }
                        line(s.homeRenameRow) {
                            edit.menu = null
                            edit.channels = true
                        }
                    }
                    if (menu.key == HomeOrder.FOLDERS) {
                        line(s.homeAddFolder) {
                            edit.menu = null
                            edit.folders = true
                        }
                    }
                    if (HomeOrder.folderOf(menu.key) != null) {
                        line(s.homeRenameRow) {
                            edit.menu = null
                            edit.renaming = menu
                        }
                    }
                    line(s.homeEdit, focus.takeIf { !removable }) {
                        edit.menu = null
                        onEditHome()
                    }
                }
            },
            confirmButton = { HeroPill(s.commonCancel, { edit.menu = null }, icon = null, calm = true) },
        )
    }
    val changing = edit.icon
    val folder = changing?.folder
    if (folder != null) {
        val choices = layout.folderMarks
        val marks = rememberFolderMarks(changing.folders, choices)
        val choice = choices[folder.id] ?: FolderMarkChoice()
        fun save(next: FolderMarkChoice) {
            scope.launch { settings.setFolderMark(folder.id, next) }
        }
        FolderIconDialog(
            title = folder.title,
            mark = marks.of(folder, choices),
            onGlyph = { save(choice.copy(glyph = it)) },
            onHue = { save(choice.copy(hue = it)) },
            onAutomatic = { save(FolderMarkChoice()) },
            onDismiss = { edit.icon = null },
            modifier = LocalHeldWindow.current(),
        )
    }
    if (removed != null) {
        val focus = remember { FocusRequester() }
        TmAlertDialog(
            textTakesFocus = true,
            onDismissRequest = {
                edit.removed = null
                HomeRowAsk.settled++
            },
            text = { Text(removed.text) },
            confirmButton = {
                HeroPill(
                    s.commonDone,
                    {
                        edit.removed = null
                        HomeRowAsk.settled++
                    },
                    focus = focus,
                    icon = null,
                    calm = true,
                )
                LaunchedEffect(Unit) { val _ = runCatching { focus.requestFocus() } }
            },
            dismissButton = {
                HeroPill(
                    s.browseUndo,
                    {
                        scope.launch { removed.undo() }
                        edit.removed = null
                        HomeRowAsk.settled++
                    },
                    icon = null,
                    calm = true,
                )
            },
        )
    }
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
    edit.playing?.let { folder ->
        if (onPlay != null) {
            FolderPlayNewest(settings, folder.id, finished, onPlay, onNothing = { onOpenFolder(folder.id) }) { edit.playing = null }
        }
    }
    if (edit.folders) {
        HomeFoldersDialog(settings, layout, remote) {
            edit.folders = false
            HomeRowAsk.settled++
        }
    }
    edit.renaming?.let { target ->
        HomeFolderNameDialog(settings, target, layout) {
            edit.renaming = null
            HomeRowAsk.settled++
        }
    }
    if (edit.channels) {
        // Read as it opens: a tile switched off under it hands the focus to another row meanwhile.
        val from = remember { HomeRowAsk.focusedAt }
        HomeChannelsDialog(settings, channels, layout, remote) {
            edit.channels = false
            // The tile it was opened from may be switched off: a television's Home puts the remote back.
            HomeRowAsk.focusedAt = from
            HomeRowAsk.settled++
        }
    }
}

/**
 * My channels, edited: the row's name, and which channels it shows in what order, with the same
 * list Edit Home orders its rows with. "Default" gives all three up.
 */
@Composable
fun HomeChannelsDialog(
    settings: SettingsStore,
    channels: List<ChatSummary>,
    layout: HomeLayout,
    remote: Boolean,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var name by remember(layout.channelsName) { mutableStateOf(layout.channelsName.orEmpty()) }
    val byKey = remember(channels) { channels.associateBy { HomeOrder.chatKey(it.id) } }
    val order = remember(byKey, layout.channelOrder) { HomeOrder.arrange(byKey.keys.toList(), layout.channelOrder) }
    val off = s.commonOff
    val rows = order.mapNotNull { key ->
        val chat = byKey[key] ?: return@mapNotNull null
        val on = key !in layout.channelsOff
        HomeOrderRow(key, chat.title, off.takeIf { !on }, on = on)
    }
    fun done() {
        scope.launch { settings.setHomeChannelsName(name) }
        onDismiss()
    }
    // A dialog opens with nothing focused: a remote starts on Done, Up goes into the list.
    val first = remember { FocusRequester() }
    val nameField = LocalHomeNameField.current
    TmAlertDialog(
        textTakesFocus = true,
        onDismissRequest = ::done,
        title = { Text(s.homeChooseChannels) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                nameField(name, { name = it.take(HomeLayout.NAME_MAX) }, s.homeRowMyChannels, ::done)
                HomeOrderEditor(
                    rows,
                    onOrder = { next -> scope.launch { settings.setHomeChannels(next, layout.channelsOff) } },
                    remote = remote,
                    onToggle = { key, on ->
                        scope.launch { settings.setHomeChannels(order, if (on) layout.channelsOff - key else layout.channelsOff + key) }
                    },
                )
            }
        },
        confirmButton = {
            HeroPill(s.commonDone, ::done, focus = first, icon = null, calm = true)
            // Asked from inside the dialog's window, once the button is there to take it.
            if (remote) LaunchedEffect(Unit) { val _ = runCatching { first.requestFocus() } }
        },
        dismissButton = {
            HeroPill(
                s.homeRowDefault,
                {
                    name = ""
                    scope.launch { settings.resetHomeChannels() }
                },
                icon = null,
                calm = true,
            )
        },
    )
}

/** Edit Home's "Choose channels" button in Settings; nothing with no channel to choose. */
@Composable
fun HomeChannelsSetting(
    settings: SettingsStore,
    chats: List<ChatSummary>,
    layout: HomeLayout,
    remote: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val added by com.tmplayer.data.AddedChats.ids.collectAsState()
    val allowed by com.tmplayer.data.ChatGate.allowed.collectAsState()
    val marked = com.tmplayer.ui.components.SensitiveGate.showsChats
    val seen = HomeChannelOrder.ids
    val channels = remember(chats, added, allowed, marked, seen) {
        HomeRows.steadyChannels(HomeRows.myChannels(chats, added, allowed, showSensitive = marked), seen)
    }
    if (channels.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    if (remote) {
        HeroPill(s.homeChooseChannels, { open = true }, modifier, icon = null, calm = true, compact = true)
    } else {
        TextButton(onClick = { open = true }, modifier = modifier) { Text(s.homeChooseChannels) }
    }
    if (open) HomeChannelsDialog(settings, channels, layout, remote) { open = false }
}

/** The foot of Home: the way to Edit Home. */
@Composable
fun EditHomeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    HeroPill(label = LocalStrings.current.homeEdit, onClick = onClick, icon = null, calm = true, modifier = modifier)
}

/** A right click on a row's heading or a channel tile, read before the click handling under it. */
fun Modifier.homeSecondaryClick(onClick: () -> Unit): Modifier = pointerInput(onClick) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onClick()
            }
        }
    }
}
