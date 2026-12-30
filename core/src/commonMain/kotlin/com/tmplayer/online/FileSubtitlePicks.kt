package com.tmplayer.online

import com.tmplayer.data.Accounts
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The subtitle file the viewer loaded from their own device for a video (phone picker, or the
 * television's file browser), remembered so reopening the video lays it over the picture again
 * without opening a picker. The sibling of [SubtitlePicks], which remembers online picks.
 *
 * Kept under every key the video has ([SubtitlePickKeys.of]), with a copy of the file's text in
 * [keptDir] (the text TMPlayer already turned into UTF-8; a few tens of kilobytes), so the pick
 * outlives the original on a USB drive that is unplugged. Local to this device: neither the file's
 * contents nor its path ever leave it (nothing here goes to Telegram or into the sync file; the
 * existing online picks do not either). At most [maxEntries] picks are kept, the oldest used first
 * out; a state file that is missing, cut short or wrong is read as no picks at all.
 *
 * A file picked from the chat is kept here too ([rememberChat]): where it was posted, and a copy
 * only where the chat allows saving. Every pick belongs to the profile that made it ([owner]): one
 * profile's pick or Off never touches another's, and [forgetOwner] takes one profile's away. A
 * device file kept before picks had an owner is everybody's, as it was.
 *
 * Every instance of one state file, and [wipe], share one lock and one count of wipes, so a live
 * instance drops what it holds after a wipe, and a write asked for before it ([mark]) is refused.
 */
class FileSubtitlePicks(
    private val file: File,
    private val keptDir: File = File(file.absoluteFile.parentFile ?: File("."), "picked-files"),
    private val now: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = MAX_ENTRIES,
    private val owner: () -> String = { Accounts.stamp.folder.orEmpty() },
) {
    /** A subtitle file posted in a chat: the message that carries it. */
    data class ChatFile(val chatId: Long, val messageId: Long)

    /**
     * What is remembered for a video: the file's [name] as shown (as posted, for a [chat] file), and
     * its [kept] copy. A device file always has its copy; a chat file without one is fetched again.
     */
    class Pick(val name: String, val kept: File?, val at: Long, val chat: ChatFile? = null)

    /** When a pick was asked for and by which profile, for a write that lands later. */
    class Mark internal constructor(internal val wipes: Long, internal val owner: String)

    private class Entry(
        val key: String,
        var at: Long,
        val name: String,
        val kept: String?,
        val chat: ChatFile? = null,
        /** Null only for a device file kept before picks had an owner. */
        val owner: String? = "",
    )

    private var entries: LinkedHashMap<Pair<String?, String>, Entry>? = null
    private var loadedAt = 0L
    private val path = file.absolutePath

    fun mark(): Mark = synchronized(lock) { Mark(wipesOf(path), owner()) }

    /** [block], or null when there was a wipe since [mark]; no wipe starts while it runs. */
    fun <T> unlessWiped(mark: Mark, block: () -> T): T? = synchronized(lock) { if (mark.wipes == wipesOf(path)) block() else null }

    /**
     * The pick for the first of [keys] that has one, or null. A device file counts while its copy is
     * there; a chat file counts for the profile that picked it, copy or not.
     */
    fun recall(keys: List<String>): Pick? = synchronized(lock) {
        val all = load()
        val mine = owner()
        for (key in keys) {
            val entry = all[mine to key] ?: all[null to key] ?: continue
            val kept = entry.kept?.let { File(keptDir, it) }?.takeIf { runCatching { it.isFile && it.length() > 0 }.getOrDefault(false) }
            if (kept == null && entry.chat == null) continue
            val id = entry.owner to entry.key
            all.remove(id)
            entry.at = now()
            all[id] = entry
            return Pick(entry.name, kept, entry.at, entry.chat)
        }
        null
    }

    /**
     * Remembers [source] (a UTF-8 subtitle the player can read) for the video under [keys], shown as
     * [name]. False when nothing was kept: no keys, a file that is empty, gone or over [MAX_FILE_BYTES].
     */
    fun remember(keys: List<String>, name: String, source: File, mark: Mark = mark()): Boolean = unlessWiped(mark) {
        if (keys.isEmpty()) return@unlessWiped false
        val copy = keep(source) ?: return@unlessWiped false
        put(keys, name.trim().take(MAX_NAME).ifEmpty { copy }, copy, null, mark.owner)
        true
    } == true

    /**
     * Remembers the file [name] picked from a chat for the video under [keys]. [source] is its text
     * as the player reads it, or null where the chat restricts saving: then only [chat] is kept and
     * the file is fetched again. False when nothing was remembered.
     */
    fun rememberChat(keys: List<String>, name: String, chat: ChatFile, source: File?, mark: Mark = mark()): Boolean = unlessWiped(mark) {
        if (keys.isEmpty() || chat.chatId == 0L || chat.messageId == 0L) return@unlessWiped false
        val shown = name.trim().takeLast(MAX_NAME).ifEmpty { return@unlessWiped false }
        put(keys, shown, source?.let(::keep), chat, mark.owner)
        true
    } == true

    private fun put(keys: List<String>, name: String, kept: String?, chat: ChatFile?, mine: String) {
        val all = load()
        for (key in keys) {
            if (key.isBlank() || key.length > MAX_KEY) continue
            all.remove(null to key)
            all.remove(mine to key)
            all[mine to key] = Entry(key, now(), name, kept, chat, mine)
            while (all.size > maxEntries) all.remove(all.keys.firstOrNull() ?: break)
        }
        save(all)
    }

    /** Forgets whatever the open profile has remembered for [keys]. */
    fun forget(keys: List<String>): Unit = synchronized(lock) {
        val all = load()
        val mine = owner()
        var changed = false
        for (key in keys) {
            if (all.remove(mine to key) != null) changed = true
            if (all.remove(null to key) != null) changed = true
        }
        if (changed) save(all)
    }

    /** Every pick of the profile [gone], its file names and the copies only it used (its sign out). */
    fun forgetOwner(gone: String): Unit = synchronized(lock) {
        val all = load()
        loadedAt = wiped(path)
        all.values.removeAll { it.owner == gone }
        save(all)
    }

    /** Every pick, and the copies kept with them. */
    fun clear(): Unit = synchronized(lock) {
        loadedAt = wiped(path)
        entries = LinkedHashMap()
        val _ = runCatching { file.delete() }
        val _ = runCatching { File("$path.tmp").delete() }
        val _ = runCatching { keptDir.deleteRecursively() }
    }

    /** How many picks are kept. */
    fun size(): Int = synchronized(lock) { load().size }

    /** A copy of [source] in [keptDir] named by its content; null when it cannot be kept. */
    private fun keep(source: File): String? = runCatching {
        if (!source.isFile || source.length() !in 1..MAX_FILE_BYTES) return@runCatching null
        val bytes = source.readBytes()
        val extension = source.extension.lowercase().takeIf { it in EXTENSIONS } ?: "srt"
        val name = sha(bytes).take(24) + "." + extension
        keptDir.mkdirs()
        val target = File(keptDir, name)
        if (!target.isFile || target.length() != bytes.size.toLong()) {
            val temp = File(keptDir, "$name.tmp")
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        }
        name
    }.getOrNull()

    private fun load(): LinkedHashMap<Pair<String?, String>, Entry> {
        val wipes = wipesOf(path)
        entries?.let { if (loadedAt == wipes) return it }
        loadedAt = wipes
        val read = LinkedHashMap<Pair<String?, String>, Entry>()
        val _ = runCatching {
            if (file.isFile && file.length() <= MAX_STATE_BYTES) {
                val array = JSONObject(file.readText()).optJSONArray("picks") ?: JSONArray()
                for (i in 0 until minOf(array.length(), maxEntries * 2)) {
                    val o = array.optJSONObject(i) ?: continue
                    val key = o.optString("key").takeIf { it.isNotBlank() && it.length <= MAX_KEY } ?: continue
                    val kept = o.optString("kept").takeIf { it.isNotBlank() && '/' !in it && '\\' !in it && ".." !in it }
                    val chatId = o.optLong("chat")
                    val messageId = o.optLong("message")
                    val chat = if (chatId != 0L && messageId != 0L) ChatFile(chatId, messageId) else null
                    if (kept == null && chat == null) continue
                    val name = o.optString("name").take(MAX_NAME).ifBlank { kept ?: continue }
                    val by = if (o.has("owner") || chat != null) o.optString("owner") else null
                    read[by to key] = Entry(key, o.optLong("at"), name, kept, chat, by)
                }
            }
        }
        while (read.size > maxEntries) read.remove(read.keys.firstOrNull() ?: break)
        entries = read
        return read
    }

    private fun save(all: LinkedHashMap<Pair<String?, String>, Entry>) {
        val array = JSONArray()
        for (entry in all.values) {
            val o = JSONObject().put("key", entry.key).put("at", entry.at).put("name", entry.name)
            entry.kept?.let { o.put("kept", it) }
            entry.chat?.let { o.put("chat", it.chatId).put("message", it.messageId) }
            entry.owner?.let { o.put("owner", it) }
            array.put(o)
        }
        // A state file not written (a full disk) only means the file is picked again (HX10).
        runCatching {
            file.absoluteFile.parentFile?.mkdirs()
            val temp = File(file.absolutePath + ".tmp")
            temp.writeText(JSONObject().put("v", 1).put("picks", array).toString())
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }.onFailure { com.tmplayer.platform.Logger.w("FileSubtitlePicks", "picks not saved: ${it.message}") }
        // Copies nothing points to any more go.
        val _ = runCatching {
            val used = all.values.mapNotNullTo(HashSet()) { it.kept }
            keptDir.listFiles()?.forEach { if (it.name !in used) it.delete() }
        }
    }

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        /** Deletes the state file and the kept copies by path, for a sign out where no instance is alive. */
        fun wipe(stateFile: File): Unit = synchronized(lock) {
            val _ = wiped(stateFile.absolutePath)
            val _ = runCatching { stateFile.delete() }
            val _ = runCatching { File(stateFile.absolutePath + ".tmp").delete() }
            val _ = runCatching { File(stateFile.absoluteFile.parentFile ?: File("."), "picked-files").deleteRecursively() }
        }

        /** One lock and one count of wipes per state file, for every instance of it. */
        private val lock = Any()
        private val wipeCounts = HashMap<String, Long>()

        private fun wipesOf(path: String): Long = wipeCounts[path] ?: 0L

        private fun wiped(path: String): Long = (wipesOf(path) + 1).also { wipeCounts[path] = it }

        const val MAX_ENTRIES = 200
        const val MAX_FILE_BYTES = 4L * 1024 * 1024
        private const val MAX_STATE_BYTES = 1L * 1024 * 1024
        private const val MAX_KEY = SubtitlePickKeys.MAX_KEY
        private const val MAX_NAME = 160
        // `sub` is MicroDVD only (VobSub pictures are refused before they get here), kept by its own name.
        private val EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub")
    }
}
