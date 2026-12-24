package com.tmplayer.data

/**
 * One folder as the app knows it: what Telegram says it looks like and, once read, who is in it.
 *
 * [members] are chat ids in the folder's own order, its pins first, and do not depend on how much
 * of the main list is loaded. Null means never read, which is not the same as an empty folder.
 */
@androidx.compose.runtime.Immutable
data class BookFolder(
    val info: ChatFolderSummary,
    val members: List<Long>? = null,
    /** Telegram fills it by rules (all channels, not read), as last read; not kept on disk. */
    val rules: Boolean = false,
) {
    val id: Int get() = info.id
}

/**
 * The account's folders, in Telegram's order, kept across starts (`folder-book`), so folders, their
 * looks and their members are there offline and on the first frame. Pure: every change answers a new
 * book.
 */
@androidx.compose.runtime.Immutable
data class FolderBook(
    val folders: List<BookFolder> = emptyList(),
    /** The Telegram user id of the account the members were read on; 0 while not known. */
    val account: Long = 0L,
) {


    fun folder(id: Int): BookFolder? = folders.firstOrNull { it.id == id }

    /** [id]'s chats in the folder's order; null while never read. */
    fun members(id: Int): List<Long>? = folder(id)?.members

    /** The folders whose members are known, by id. */
    val knownMembers: Map<Int, List<Long>>
        get() = folders.mapNotNull { folder -> folder.members?.let { folder.id to it } }.toMap()

    /**
     * The folders as Telegram just listed them: its order, names, icons and colours. A folder it no
     * longer lists is gone with its members, so an id that comes back later starts empty. Call it
     * only with a list Telegram really sent, never the empty one from before sign in.
     */
    fun withInfo(infos: List<ChatFolderSummary>): FolderBook {
        val known = folders.associateBy { it.id }
        return capped(infos.map { BookFolder(it, known[it.id]?.members, known[it.id]?.rules == true) }).copy(account = account)
    }

    /** [members] as just read. A folder absent from the map (a failed read) keeps what it had. */
    fun withMembers(members: Map<Int, List<Long>>, rules: Set<Int> = emptySet()): FolderBook = capped(
        folders.map { folder -> members[folder.id]?.let { folder.copy(members = it, rules = folder.id in rules) } ?: folder },
    ).copy(account = account)

    /** This book as [id]'s: another account's members are dropped. 0, not known, changes nothing. */
    fun ownedBy(id: Long): FolderBook = when {
        id == 0L || id == account -> this
        account == 0L -> copy(account = id)
        else -> FolderBook(folders.map { it.copy(members = null) }, id)
    }

    companion object {
        /** Telegram allows 30 folders with Premium; limits are the server's, so this is only a guard. */
        const val MAX_FOLDERS = 100
        const val MAX_MEMBERS = 2_000
        const val MAX_MEMBERS_TOTAL = 20_000

        /** [folders] within the caps, each id once. Past the total, later folders count as never read. */
        fun capped(folders: List<BookFolder>): FolderBook {
            var left = MAX_MEMBERS_TOTAL
            val kept = folders.asSequence().distinctBy { it.id }.take(MAX_FOLDERS).map { folder ->
                val members = folder.members?.distinct()?.take(MAX_MEMBERS) ?: return@map folder
                if (members.size > left) return@map folder.copy(members = null)
                left -= members.size
                folder.copy(members = members)
            }.toList()
            return FolderBook(kept)
        }
    }
}
