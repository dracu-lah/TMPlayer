package com.tmplayer.ui.browse

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Fuzzy
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.PhoneSheet
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.rememberFolderMarks
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/** From this many folders a phone's chips begin with a button that lists them all, with search. */
internal const val FOLDER_LIST_FROM = 9

/** The font scale from which the chats beside the television's rail stand in one column. */
internal const val RAIL_LARGE_TEXT = 1.5f

/** Between the rail and the chats. */
internal val RAIL_GAP = 16.dp

private const val LIST_CHIP = "folder-list"
private const val ALL_CHIP = "all-chats"
private const val VIDEOS_CHIP = "videos"

private fun ChatFolderSummary.shownName(fallback: (String) -> String): String = title.trim().ifBlank { fallback(id.toString()) }

/**
 * The Chats page's chips for someone with Telegram folders (FD-F): TMPlayer's five filters fold
 * into one chip, which works inside a folder too. A phone lists the folders after it, with the
 * chosen folder's "Videos in" line under them; a television has its folders in [ChatRail], so here
 * only the chosen folder's videos, the order and the filter.
 */
@Composable
internal fun FoldedChatChips(
    folders: List<ChatFolderSummary>,
    marks: Map<Int, FolderMark>,
    choice: ChatPageChoice,
    sort: ChatSort,
    insets: BrowseInsets,
    onFocus: (Boolean) -> Unit,
    onSort: (ChatSort) -> Unit,
    onPick: (ChatPageChoice) -> Unit,
) {
    val s = LocalStrings.current
    val touch = !FormFactor.isTv(LocalContext.current)
    var filterMenu by rememberSaveable { mutableStateOf(false) }
    var folderList by rememberSaveable { mutableStateOf(false) }
    val chosen = folders.firstOrNull { it.id == choice.folder }
    val filtered = choice.filter != ChatFilter.All
    val order = ChipSpec(
        key = SORT_CHIP,
        label = sort.label,
        icon = sort.icon,
        selected = false,
        description = s.browseSortBy(sort.label),
        iconOnly = touch,
    ) { onSort(sort.toggled) }
    val filter = ChipSpec(
        key = FILTER_CHIP,
        label = if (filtered) choice.filter.label else s.searchFilters,
        icon = TmIcons.FilterHorizontal,
        selected = filtered,
        description = if (filtered) "${s.searchFilters}: ${choice.filter.label}" else s.searchFilters,
        iconOnly = touch && !filtered,
    ) { filterMenu = true }
    ChipRow(
        insets = insets,
        onFocus = onFocus,
        chips = buildList {
            if (touch) {
                if (folders.size >= FOLDER_LIST_FROM) {
                    add(ChipSpec(LIST_CHIP, s.homeRowFolders, TmIcons.List, selected = false, description = s.homeRowFolders, iconOnly = true) { folderList = true })
                }
                add(order)
                add(filter)
                add(ChipSpec(ALL_CHIP, s.browseFilterAllChats, TmIcons.Chats, selected = chosen == null) { onPick(choice.copy(folder = null)) })
                folders.forEach { folder ->
                    add(
                        ChipSpec(
                            ChatPageChoice.folderKey(folder.id),
                            folder.shownName { s.browseFolderFallback(it) },
                            TmIcons.Folder,
                            selected = folder.id == chosen?.id,
                            mark = marks[folder.id],
                        ) { onPick(choice.copy(folder = folder.id)) },
                    )
                }
            } else {
                if (chosen != null) {
                    add(ChipSpec(VIDEOS_CHIP, s.gridSectionVideos, TmIcons.Video, selected = false) { FolderPageRequest.ask(chosen.id) })
                }
                add(order)
                add(filter)
            }
        },
    )
    if (touch && chosen != null) {
        VideosInLine(chosen.shownName { s.browseFolderFallback(it) }, marks[chosen.id], insets) { FolderPageRequest.ask(chosen.id) }
    }
    if (filterMenu) {
        TvMenu(
            title = s.searchFilters,
            onDismiss = { filterMenu = false },
            actions = ChatFilter.entries.map { entry ->
                MenuAction(entry.label, if (entry == choice.filter) TmIcons.Check else entry.icon) {
                    filterMenu = false
                    onPick(choice.copy(filter = entry))
                }
            },
        )
    }
    if (folderList) {
        FolderListSheet(folders, marks, chosen?.id, onDismiss = { folderList = false }) { id ->
            folderList = false
            onPick(choice.copy(folder = id))
        }
    }
}

/** The way from a folder's chats to its videos, on a phone. */
@Composable
private fun VideosInLine(name: String, mark: FolderMark?, insets: BrowseInsets, onClick: () -> Unit) {
    val s = LocalStrings.current
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .tvPressScale(press)
            .clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(start = insets.start, end = insets.end),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (mark != null) FolderMarkTile(mark, 40.dp)
        Text(
            s.foldersVideosIn(name),
            style = MaterialTheme.typography.titleMedium,
            color = Tone.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(TmIcons.ChevronRight, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(20.dp))
    }
}

/** Every folder in one list with search, for a row of chips too long to walk. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FolderListSheet(
    folders: List<ChatFolderSummary>,
    marks: Map<Int, FolderMark>,
    chosen: Int?,
    onDismiss: () -> Unit,
    onPick: (Int?) -> Unit,
) {
    val s = LocalStrings.current
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(folders, query) { Fuzzy.rank(folders, query) { it.title } }
    PhoneSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(s.commonSearch) },
                leadingIcon = { Icon(TmIcons.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                if (query.isBlank()) {
                    item(key = ALL_CHIP) { FolderListRow(s.browseFilterAllChats, null, chosen == null) { onPick(null) } }
                }
                items(shown, key = { it.id }) { folder ->
                    FolderListRow(folder.shownName { s.browseFolderFallback(it) }, marks[folder.id], folder.id == chosen) { onPick(folder.id) }
                }
            }
        }
    }
}

@Composable
private fun FolderListRow(name: String, mark: FolderMark?, chosen: Boolean, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { selected = chosen }
            .tvPressScale(press)
            .clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (mark != null) {
            FolderMarkTile(mark, 40.dp)
        } else {
            Icon(TmIcons.Chats, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(40.dp).padding(8.dp))
        }
        Text(name, style = MaterialTheme.typography.bodyLarge, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (chosen) Icon(TmIcons.Check, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(20.dp))
    }
}

/** The television's rail on Chats: each folder's mark, name and how many of its chats are listed. */
@Composable
internal fun ChatRail(
    folders: List<ChatFolderSummary>,
    chats: List<ChatSummary>,
    choices: Map<Int, FolderMarkChoice>,
    folderStatus: FolderStatus,
    chosen: Int?,
    chosenFocus: FocusRequester,
    onOpen: (Int?) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val marks = rememberFolderMarks(folders, choices)
    val counts = remember(chats) { chats.flatMap { it.folderIds }.groupingBy { it }.eachCount() }
    val all = remember(chats) { chats.count { !it.isArchived } }
    ChatFolderRail(
        folders = listOf(RailFolder(null, s.browseFilterAllChats, null, s.formatter.number(all))) + folders.map { folder ->
            val count = counts[folder.id].takeIf { folderStatus.read(folder.id) == FolderRead.Loaded }
            RailFolder(folder.id, folder.shownName { s.browseFolderFallback(it) }, marks[folder.id], count?.let { s.formatter.number(it) })
        },
        chosen = chosen,
        chosenFocus = chosenFocus,
        onOpen = onOpen,
        modifier = modifier,
    )
}
