package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedFolder
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.SettingsStore
import com.tmplayer.platform.Background
import kotlinx.coroutines.launch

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

/** "Add folder": the whole folder, its chats ticked with the names [chats] has for them. */
fun addWholeFolder(settings: SettingsStore, folder: FolderNoneAdded, chats: List<ChatSummary>) {
    val titles = chats.associate { it.id to it.title }
    Background.scope.launch {
        settings.addFolder(AddedFolder(folder.id, folder.name), folder.members.map { AddedChat(it, titles[it].orEmpty()) })
    }
}
