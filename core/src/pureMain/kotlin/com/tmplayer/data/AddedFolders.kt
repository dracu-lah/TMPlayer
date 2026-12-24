package com.tmplayer.data

/**
 * A Telegram folder added whole: its chats, and the ones Telegram's folder gains later, are shown,
 * [leftOut] excepted. It stands beside the viewer's own picks and never writes one: switching the
 * folder on or off leaves the picks as they were.
 *
 * [account] (the Telegram user id) and [name] tie it to the folder it was added from: an id can
 * come back for another folder, and a backup can be restored on another account. Where either
 * differs, or the account is not known, nothing is followed. The kids lock never follows a folder:
 * its list is its own.
 */
data class AddedFolder(val id: Int, val name: String, val leftOut: Set<Long> = emptySet(), val account: Long = 0L)

/** The stored text of the followed folders, and what each lets through. */
object AddedFolders {
    const val KEY = "added_folders"

    private const val MAX = FolderBook.MAX_FOLDERS
    private val BREAKS = Regex("[\\t\\r\\n]+")

    /** A line per folder: id, account, the chats left out, the name. Lines that do not parse are skipped. */
    fun decode(raw: String?): List<AddedFolder> = raw.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t', limit = 4)
        if (parts.size < 4) return@mapNotNull null
        val id = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val account = parts[1].toLongOrNull() ?: return@mapNotNull null
        val leftOut = parts[2].splitToSequence(',').mapNotNull { it.toLongOrNull() }.take(FolderBook.MAX_MEMBERS).toSet()
        AddedFolder(id, parts[3], leftOut, account)
    }.distinctBy { it.id }.take(MAX).toList()

    fun encode(folders: List<AddedFolder>): String = folders.distinctBy { it.id }.take(MAX).joinToString("\n") {
        "${it.id}\t${it.account}\t${it.leftOut.take(FolderBook.MAX_MEMBERS).joinToString(",")}\t${plain(it.name)}"
    }

    private fun plain(name: String) = name.replace(BREAKS, " ").trim()

    /**
     * The chats [folder] shows by itself, as [book] knows them: none while it was never read, is
     * gone, or the book is not known to be the same account's and the folder the same one.
     */
    fun members(folder: AddedFolder, book: FolderBook): List<Long> {
        if (folder.account == 0L || folder.account != book.account || renamed(folder, book)) return emptyList()
        return book.members(folder.id).orEmpty().filter { it !in folder.leftOut }
    }

    /** Whether [book] is known to belong to another account than the one [folder] was added on. */
    fun foreign(folder: AddedFolder, book: FolderBook): Boolean = book.account != 0L && folder.account != book.account

    /** Whether [folder]'s id now carries another name: nothing shows until [settled] has told which folder it is. */
    fun renamed(folder: AddedFolder, book: FolderBook): Boolean =
        book.folder(folder.id)?.let { plain(it.info.title) != plain(folder.name) } == true

    /**
     * [folders] once Telegram listed [there]: a folder it no longer has is not followed any more,
     * and one seen being renamed ([renamed], id to its old and new name) keeps being followed.
     */
    fun listed(folders: List<AddedFolder>, there: Set<Int>, renamed: Map<Int, Pair<String, String>>): List<AddedFolder> =
        folders.filter { it.id in there }.map { folder ->
            val names = renamed[folder.id]
            if (names != null && plain(names.first) == plain(folder.name)) folder.copy(name = plain(names.second)) else folder
        }

    /** [followed] after [settled], with the old names of those no longer followed. */
    data class Settled(val followed: List<AddedFolder>, val stopped: List<String>)

    /**
     * [folders] against a fresh read of [account]'s folders: [titles] as Telegram lists them now,
     * [fresh] the members just read, [before] the book from before that read. A follow with no
     * account gets this one. A renamed folder (a rename nobody saw happen) is the same folder while
     * any of its chats is one [before] had, and takes the new name; with none shared it is another
     * folder and is not followed any more. A folder not read now, or whose members [before] never
     * had (a restore on a fresh device), waits: there is nothing to tell it apart by.
     */
    fun settled(
        folders: List<AddedFolder>,
        before: FolderBook,
        titles: Map<Int, String>,
        fresh: Map<Int, List<Long>>,
        account: Long,
    ): Settled {
        val stopped = mutableListOf<String>()
        val followed = folders.mapNotNull { stored ->
            if (account == 0L) return@mapNotNull stored
            val folder = if (stored.account == 0L) stored.copy(account = account) else stored
            val title = titles[folder.id]?.let(::plain)
            val now = fresh[folder.id]
            when {
                folder.account != account || title == null || title == plain(folder.name) || now == null -> folder
                before.members(folder.id) == null -> folder
                before.members(folder.id).orEmpty().toHashSet().let { old -> now.any { it in old } } -> folder.copy(name = title)
                else -> null.also { stopped += folder.name }
            }
        }
        return Settled(followed, stopped)
    }

    /** [folders] with [chatIds] left out of each, for a chat the viewer removed. */
    fun leavingOut(folders: List<AddedFolder>, chatIds: Set<Long>): List<AddedFolder> =
        folders.map { it.copy(leftOut = it.leftOut + chatIds) }

    /** [folders] no longer leaving [chatId] out, for a chat the viewer added. */
    fun takingBack(folders: List<AddedFolder>, chatId: Long): List<AddedFolder> =
        folders.map { if (chatId in it.leftOut) it.copy(leftOut = it.leftOut - chatId) else it }
}
