package com.tmplayer.data

import com.tmplayer.platform.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The `folder-book` file: JSON, one per profile. Its content is treated as outside data: anything
 * that does not read as a book is dropped and the folders are read from TDLib again.
 */
object FolderBookDisk {

    private const val VERSION = 1
    private const val MAX_BYTES = 1_000_000L
    private const val MAX_TITLE = 64
    private const val MAX_ICON = 32
    private const val TAG = "FolderBook"

    fun encode(book: FolderBook): String = JSONObject()
        .put("v", VERSION)
        .put("account", book.account)
        .put(
            "folders",
            JSONArray(
                book.folders.map { folder ->
                    JSONObject()
                        .put("id", folder.id)
                        .put("title", folder.info.title)
                        .put("icon", folder.info.icon)
                        .put("color", folder.info.color)
                        .apply { folder.members?.let { put("members", JSONArray(it)) } }
                },
            ),
        )
        .toString()

    /** Null when [text] is not a book of this version; a single bad folder or member is skipped. */
    fun decode(text: String): FolderBook? = try {
        val root = JSONObject(text)
        val list = if (root.optInt("v") == VERSION) root.optJSONArray("folders") else null
        list?.let {
            val folders = (0 until minOf(it.length(), FolderBook.MAX_FOLDERS)).mapNotNull { at -> folderOf(it.optJSONObject(at)) }
            FolderBook.capped(folders).copy(account = root.optLong("account", 0L))
        }
    } catch (error: Exception) {
        null
    } catch (error: StackOverflowError) {
        // A file of thousands of open brackets: org.json reads nesting by recursion.
        null
    }

    private fun folderOf(json: JSONObject?): BookFolder? {
        if (json == null) return null
        val id = (json.opt("id") as? Number)?.toInt() ?: return null
        val title = (json.opt("title") as? String)?.take(MAX_TITLE)?.takeIf { it.isNotBlank() } ?: return null
        val icon = (json.opt("icon") as? String)?.take(MAX_ICON).orEmpty()
        val color = (json.opt("color") as? Number)?.toInt()?.takeIf { it in -1..6 } ?: -1
        val members = json.optJSONArray("members")?.let { array ->
            (0 until minOf(array.length(), FolderBook.MAX_MEMBERS)).mapNotNull { at ->
                (array.opt(at) as? Number)?.toLong()?.takeIf { it != 0L }
            }
        }
        return BookFolder(ChatFolderSummary(id, title, icon, color), members)
    }

    fun read(file: File): FolderBook? {
        if (!file.isFile || file.length() !in 1..MAX_BYTES) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        return decode(text)
    }

    /** Written through a temporary file, so a write cut short leaves the old book as it was. */
    fun write(file: File, book: FolderBook) {
        val written = runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(encode(book))
            temp.renameTo(file) || run {
                val _ = file.delete()
                temp.renameTo(file)
            }
        }
        if (!written.getOrDefault(false)) Logger.w(TAG, "The folder book could not be written", written.exceptionOrNull())
    }
}

/**
 * The open profile's [FolderBook]: in memory for the screens ([book]), on disk for the next start.
 * Fed by the chat list's view model; read by everything that draws or reads a folder. [load] and
 * [update] touch the disk, so they are not for the main thread.
 */
object FolderBooks {

    /**
     * Where it lives. Unset, it stands beside Home's snapshot, so the apps set nothing extra; null
     * (a test) keeps the book in memory only. Each profile has its own copy ([Accounts.scopedFile]).
     */
    @Volatile
    var file: File? = null
        get() = field ?: HomeCache.file?.resolveSibling("folder-book")

    private val state = MutableStateFlow(FolderBook())

    /** The book of the profile last loaded or updated; empty before [load] and after [clear]. */
    val book: StateFlow<FolderBook> = state.asStateFlow()

    /** The profile [book] belongs to; null before the first read. */
    private var heldFor: AccountStamp? = null
    private var fromDisk = false

    init {
        Accounts.onPurge { folder ->
            val base = file ?: return@onPurge
            val name = folder.ifEmpty { null }
            synchronized(this) {
                delete(Accounts.scopedFile(base, name))
                if (heldFor?.folder == name) forget()
            }
        }
    }

    /** The open profile's book, from disk the first time. */
    fun load(): FolderBook = synchronized(this) {
        val stamp = Accounts.stamp
        val at = file
        // Asked before the file's place was known, it is read again once it is.
        if (heldFor != stamp || (!fromDisk && at != null)) {
            state.value = at?.let { FolderBookDisk.read(Accounts.scopedFile(it, stamp)) } ?: FolderBook()
            heldFor = stamp
            fromDisk = at != null
        }
        state.value
    }

    /**
     * Changes the book of [stamp]'s profile and writes it. Dropped, answering null, when that
     * profile is no longer the open one: a read that outlived a profile switch writes nothing.
     */
    fun update(stamp: AccountStamp, change: (FolderBook) -> FolderBook): FolderBook? = synchronized(this) {
        if (!stamp.isCurrent) return null
        val before = load()
        val after = change(before)
        if (after != before) {
            state.value = after
            file?.let { FolderBookDisk.write(Accounts.scopedFile(it, stamp), after) }
        }
        after
    }

    /** Sign out: the book and its file go with the account. */
    fun clear() = synchronized(this) {
        file?.let { delete(Accounts.scopedFile(it, Accounts.stamp)) }
        forget()
    }

    private fun forget() {
        heldFor = null
        fromDisk = false
        state.value = FolderBook()
    }

    private fun delete(target: File) {
        val _ = runCatching { target.delete() }
        val _ = runCatching { File(target.path + ".tmp").delete() }
    }
}
