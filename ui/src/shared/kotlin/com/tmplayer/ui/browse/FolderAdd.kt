package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedFolder
import com.tmplayer.data.ChatGate
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.i18n.L
import com.tmplayer.platform.Background
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A folder page with nothing on it because none of the folder's chats is added. */
@Immutable
data class FolderNoneAdded(val id: Int, val name: String, val members: List<Long>)

/**
 * The chats of a folder that has some and none of them added, else null. Null while the members were
 * never read, which says nothing about them, and under the kids lock, where nothing is offered.
 */
fun noneAdded(members: List<Long>?, added: Set<Long>?, kids: Set<Long>?): List<Long>? =
    members?.takeIf { kids == null && added != null && it.isNotEmpty() && it.none { id -> id in added } }

/** [noneAdded] for the chosen folder chip [folderId]. */
@Composable
fun rememberFolderNoneAdded(folderId: Int?): FolderNoneAdded? {
    val book by FolderBooks.book.collectAsState()
    val added by AddedChats.ids.collectAsState()
    val kids by ChatGate.allowed.collectAsState()
    val folder = folderId?.let { book.folder(it) } ?: return null
    val members = noneAdded(folder.members, added, kids) ?: return null
    return FolderNoneAdded(folder.id, folder.info.title, members)
}

/** "Add folder": the whole folder, beside the viewer's own picks. */
fun addWholeFolder(
    settings: SettingsStore,
    folder: FolderNoneAdded,
    say: (String) -> Unit,
    myId: suspend () -> Long = com.tmplayer.data.Accounts.stamp.let { owner -> { Td.ownerId(owner) } },
) {
    val known = FolderBooks.book.value.account
    Background.scope.launch {
        val account = known.takeIf { it != 0L } ?: myId()
        // With no account to tie it to, nothing is stored: the page keeps offering the folder.
        if (account == 0L) return@launch withContext(Dispatchers.Main) { say(L.chatsSomeNotLoaded) }
        settings.addFolder(AddedFolder(folder.id, folder.name, account = account))
    }
}

/** Says once, as a toast, which folders are no longer followed. */
@Composable
fun FolderStoppedNotice(model: ChatListViewModel, say: (String) -> Unit) {
    val names by model.stoppedFollowing.collectAsState()
    val s = LocalStrings.current
    LaunchedEffect(names) {
        if (names.isEmpty()) return@LaunchedEffect
        say(s.foldersStoppedFollowing(names.joinToString(", ")))
        model.stoppedFollowingShown()
    }
}
