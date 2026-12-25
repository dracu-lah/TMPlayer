package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect

/**
 * When the folders' members are read (HX29), as a rule apart from the view model so it can be
 * tested without a Telegram session. Reading them on a large account asks Telegram for every
 * chat, so it happens only while a screen wants them ([want] until [unwant]): the picker, or the
 * Chats page while one of its folder chips is chosen. A chat list loaded with neither reads
 * nothing, and a folder that appears after the last read is unread, not empty.
 */
class FolderReads {
    /** The screens that want the folders now, so one leaving never stops the reads for the other. */
    private val readers = HashSet<FolderReader>()

    /** True while some screen has asked for the folders and not left. */
    val wanted: Boolean get() = readers.isNotEmpty()

    private var read: Set<Int>? = null

    fun want(by: FolderReader = FolderReader.Picker) {
        readers += by
    }

    /** [by] left: no read starts for it any more, and what was read stays for its next opening. */
    fun unwant(by: FolderReader = FolderReader.Picker) {
        readers -= by
    }

    /** Whether some of [current] folders have not been read, or none ever was. */
    fun unread(current: Collection<Int>): Boolean =
        current.isNotEmpty() && read.let { done -> done == null || current.any { it !in done } }

    /** Whether the picker's opening should start a read now. */
    fun readOnWant(current: Collection<Int>): Boolean = wanted && unread(current)

    /** Whether a chat list load should read the folders after it (to keep them current): only for a picker that is open. */
    fun readAfterLoad(current: Collection<Int>): Boolean = wanted && current.isNotEmpty()

    /** A read covering [ids] finished. */
    fun markRead(ids: Collection<Int>) {
        read = ids.toSet()
    }

    /**
     * A new account starts with nothing read. The screens that want the folders stay open across
     * the switch (a chosen folder chip, the picker), so they keep wanting them and the new
     * account's first load reads its folders ([readAfterLoad]).
     */
    fun reset() {
        read = null
    }
}

/**
 * A screen that reads the folders' members: Add chats, the Chats page's chosen folder chip, Home's
 * folder rows, a folder's page, or a folder added whole, which wants them for as long as it is
 * followed.
 */
enum class FolderReader { Picker, ChatsPage, Home, FolderPage, Followed }

/**
 * The Chats page's folder chip reads its folder's members while it is chosen ([active]), the same
 * way Add chats does, and again when a folder appears ([folderIds]); [onWant] is told true to ask
 * and false once the chip, or the page, is left.
 */
@Composable
fun ChatPageFolderReads(active: Boolean, folderIds: List<Int>, onWant: (Boolean) -> Unit) {
    LaunchedEffect(active, folderIds) { if (active) onWant(true) }
    DisposableEffect(active) { onDispose { if (active) onWant(false) } }
}
