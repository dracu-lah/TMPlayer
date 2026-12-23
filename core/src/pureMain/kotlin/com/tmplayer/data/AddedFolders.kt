package com.tmplayer.data

/**
 * A Telegram folder added whole: its chats, and the ones Telegram's folder gains later, are added,
 * [leftOut] excepted. The chats it held when it was added are also written as ticks, so an older
 * build, and a start where the members were never read, show them all the same.
 *
 * [name] is kept to tell the folder from another one that later gets the same id
 * ([AddedFolders.members]). The kids lock never follows a folder: its list is its own.
 */
data class AddedFolder(val id: Int, val name: String, val leftOut: Set<Long> = emptySet())

/** The stored text of the followed folders, and what each lets through. */
object AddedFolders {
    const val KEY = "added_folders"

    private const val MAX = FolderBook.MAX_FOLDERS
    private val BREAKS = Regex("[\\t\\r\\n]+")

    /** A line per folder: id, the chats left out, the name. Lines that do not parse are skipped. */
    fun decode(raw: String?): List<AddedFolder> = raw.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t', limit = 3)
        if (parts.size < 3) return@mapNotNull null
        val id = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val leftOut = parts[1].splitToSequence(',').mapNotNull { it.toLongOrNull() }.take(FolderBook.MAX_MEMBERS).toSet()
        AddedFolder(id, parts[2], leftOut)
    }.distinctBy { it.id }.take(MAX).toList()

    fun encode(folders: List<AddedFolder>): String = folders.distinctBy { it.id }.take(MAX).joinToString("\n") {
        "${it.id}\t${it.leftOut.take(FolderBook.MAX_MEMBERS).joinToString(",")}\t${it.name.replace(BREAKS, " ").trim()}"
    }

    /**
     * The chats [folder] adds by itself, as [book] knows them: empty when it was never read or is
     * gone, and also when its id now stands for another folder, which is one with another name and
     * not one chat of [ticked] or of those left out.
     */
    fun members(folder: AddedFolder, book: FolderBook, ticked: Set<Long>): List<Long> {
        val now = book.folder(folder.id) ?: return emptyList()
        val members = now.members ?: return emptyList()
        if (another(folder, now, ticked)) return emptyList()
        return members.filter { it !in folder.leftOut }
    }

    /** Whether [folder]'s id now belongs to a different folder than the one added. */
    fun another(folder: AddedFolder, now: BookFolder, ticked: Set<Long>): Boolean {
        val members = now.members ?: return false
        return now.info.title.trim() != folder.name.trim() && members.none { it in ticked || it in folder.leftOut }
    }

    /** [folders] with [chatId] left out of each, for a chat the viewer removed. */
    fun leavingOut(folders: List<AddedFolder>, chatIds: Set<Long>): List<AddedFolder> =
        folders.map { it.copy(leftOut = it.leftOut + chatIds) }

    /** [folders] no longer leaving [chatId] out, for a chat the viewer added. */
    fun takingBack(folders: List<AddedFolder>, chatId: Long): List<AddedFolder> =
        folders.map { if (chatId in it.leftOut) it.copy(leftOut = it.leftOut - chatId) else it }
}
