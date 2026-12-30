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
 * only where the chat allows saving. It belongs to the profile that picked it ([owner]).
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

    private class Entry(
        val key: String,
        var at: Long,
        val name: String,
        val kept: String?,
        val chat: ChatFile? = null,
        val owner: String = "",
    )

    private var entries: LinkedHashMap<String, Entry>? = null

    /**
     * The pick for the first of [keys] that has one, or null. A device file counts while its copy is
     * there; a chat file counts for the profile that picked it, copy or not.
     */
    @Synchronized
    fun recall(keys: List<String>): Pick? {
        val all = load()
        for (key in keys) {
            val entry = all[key] ?: continue
            if (entry.chat != null && entry.owner != owner()) continue
            val kept = entry.kept?.let { File(keptDir, it) }?.takeIf { runCatching { it.isFile && it.length() > 0 }.getOrDefault(false) }
            if (kept == null && entry.chat == null) continue
            all.remove(key)
            entry.at = now()
            all[key] = entry
            return Pick(entry.name, kept, entry.at, entry.chat)
        }
        return null
    }

    /**
     * Remembers [source] (a UTF-8 subtitle the player can read) for the video under [keys], shown as
     * [name]. False when nothing was kept: no keys, a file that is empty, gone or over [MAX_FILE_BYTES].
     */
    @Synchronized
    fun remember(keys: List<String>, name: String, source: File): Boolean {
        if (keys.isEmpty()) return false
        val copy = keep(source) ?: return false
        put(keys, name.trim().take(MAX_NAME).ifEmpty { copy }, copy, null)
        return true
    }

    /**
     * Remembers the file [name] picked from a chat for the video under [keys]. [source] is its text
     * as the player reads it, or null where the chat restricts saving: then only [chat] is kept and
     * the file is fetched again. False when nothing was remembered.
     */
    @Synchronized
    fun rememberChat(keys: List<String>, name: String, chat: ChatFile, source: File?): Boolean {
        if (keys.isEmpty() || chat.chatId == 0L || chat.messageId == 0L) return false
        val shown = name.trim().takeLast(MAX_NAME).ifEmpty { return false }
        put(keys, shown, source?.let(::keep), chat)
        return true
    }

    private fun put(keys: List<String>, name: String, kept: String?, chat: ChatFile?) {
        val all = load()
        val mine = if (chat != null) owner() else ""
        for (key in keys) {
            if (key.isBlank() || key.length > MAX_KEY) continue
            all.remove(key)
            all[key] = Entry(key, now(), name, kept, chat, mine)
            while (all.size > maxEntries) all.remove(all.keys.firstOrNull() ?: break)
        }
        save(all)
    }

    /** Forgets whatever is remembered for [keys]. */
    @Synchronized
    fun forget(keys: List<String>) {
        val all = load()
        var changed = false
        for (key in keys) if (all.remove(key) != null) changed = true
        if (changed) save(all)
    }

    /** Every pick, and the copies kept with them. */
    @Synchronized
    fun clear() {
        entries = LinkedHashMap()
        val _ = runCatching { file.delete() }
        val _ = runCatching { keptDir.deleteRecursively() }
    }

    /** How many picks are kept. */
    @Synchronized
    fun size(): Int = load().size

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

    private fun load(): LinkedHashMap<String, Entry> {
        entries?.let { return it }
        val read = LinkedHashMap<String, Entry>()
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
                    read[key] = Entry(key, o.optLong("at"), name, kept, chat, o.optString("owner"))
                }
            }
        }
        while (read.size > maxEntries) read.remove(read.keys.firstOrNull() ?: break)
        entries = read
        return read
    }

    private fun save(all: LinkedHashMap<String, Entry>) {
        val array = JSONArray()
        for (entry in all.values) {
            val o = JSONObject().put("key", entry.key).put("at", entry.at).put("name", entry.name)
            entry.kept?.let { o.put("kept", it) }
            entry.chat?.let { o.put("chat", it.chatId).put("message", it.messageId).put("owner", entry.owner) }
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
        fun wipe(stateFile: File) {
            val _ = runCatching { stateFile.delete() }
            val _ = runCatching { File(stateFile.absolutePath + ".tmp").delete() }
            val _ = runCatching { File(stateFile.absoluteFile.parentFile ?: return, "picked-files").deleteRecursively() }
        }

        const val MAX_ENTRIES = 200
        const val MAX_FILE_BYTES = 4L * 1024 * 1024
        private const val MAX_STATE_BYTES = 1L * 1024 * 1024
        private const val MAX_KEY = SubtitlePickKeys.MAX_KEY
        private const val MAX_NAME = 160
        // `sub` is MicroDVD only (VobSub pictures are refused before they get here), kept by its own name.
        private val EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub")
    }
}
