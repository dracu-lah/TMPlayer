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
 *
 * A download keeps its video's subtitle here too ([rememberDownload], [settle]): such a pick is held
 * by the download, is not pushed out by newer ones, and one the download made itself goes with it
 * ([release]). Which downloads are dealt with is kept in the same file ([since], [settled]).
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
    class Pick(val name: String, val kept: File?, val at: Long, val chat: ChatFile? = null, val auto: Boolean = false)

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
        /** Kept for a download, never picked by the viewer. */
        val auto: Boolean = false,
        /** The downloads ("chat:message") that keep it. */
        var holders: Set<String> = emptySet(),
    )

    private var entries: LinkedHashMap<Pair<String?, String>, Entry>? = null
    private var loadedAt = 0L
    private var loadedWrites = 0L
    private var firstSeen = 0L
    private var done = LinkedHashSet<String>()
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
            return Pick(entry.name, kept, entry.at, entry.chat, entry.auto)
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

    private fun put(keys: List<String>, name: String, kept: String?, chat: ChatFile?, mine: String, auto: Boolean = false, holder: String? = null) {
        val all = load()
        for (key in keys) {
            if (key.isBlank() || key.length > MAX_KEY) continue
            val before = listOfNotNull(all.remove(null to key), all.remove(mine to key))
            // A new pick for a downloaded video is the one its download keeps from now on.
            val held = before.flatMapTo(HashSet()) { it.holders }.also { set -> holder?.let(set::add) }
            all[mine to key] = Entry(key, now(), name, kept, chat, mine, auto, held)
        }
        trim(all)
        save(all)
    }

    /** The oldest picks go past [maxEntries]; what a download holds is counted apart, up to [MAX_HELD]. */
    private fun trim(all: LinkedHashMap<Pair<String?, String>, Entry>) {
        var loose = all.values.count { it.holders.isEmpty() }
        var held = all.size - loose
        if (loose <= maxEntries && held <= MAX_HELD) return
        val each = all.values.iterator()
        while (each.hasNext()) {
            if (each.next().holders.isEmpty()) {
                if (loose > maxEntries) {
                    each.remove()
                    loose--
                }
            } else if (held > MAX_HELD) {
                each.remove()
                held--
            }
        }
    }

    /** When this device first kept downloads' subtitles: an older download was never owed one. */
    fun since(mark: Mark = mark()): Long = unlessWiped(mark) {
        val all = load()
        if (firstSeen == 0L) {
            firstSeen = now()
            save(all)
        }
        firstSeen
    } ?: Long.MAX_VALUE

    /** The downloads of the profile of [mark] whose subtitle is dealt with. */
    fun settled(mark: Mark = mark()): Set<String> = synchronized(lock) {
        val _ = load()
        val prefix = mark.owner + "|"
        done.filter { it.startsWith(prefix) }.mapTo(HashSet()) { it.removePrefix(prefix) }
    }

    /**
     * The download [id] is dealt with: whatever is remembered under [keys] is held by it, and no
     * subtitle is looked for again.
     */
    fun settle(id: String, keys: List<String>, mark: Mark = mark()) {
        val _ = unlessWiped(mark) {
            val all = load()
            for (key in keys) {
                val entry = all[mark.owner to key] ?: all[null to key] ?: continue
                entry.holders = entry.holders + id
            }
            done.add(mark.owner + "|" + id)
            save(all)
        }
    }

    /**
     * Keeps [text], the chat file [name], with the download [id] under [keys]. A pick of the
     * viewer's own under a key stands. False when no copy could be written, to be tried again.
     */
    fun rememberDownload(id: String, keys: List<String>, name: String, chat: ChatFile, extension: String, text: String, mark: Mark = mark()): Boolean =
        unlessWiped(mark) {
            val shown = name.trim().takeLast(MAX_NAME)
            if (shown.isEmpty() || chat.chatId == 0L || chat.messageId == 0L) return@unlessWiped false
            val copy = keep(text.toByteArray(), extension) ?: return@unlessWiped false
            val all = load()
            val free = keys.filter { key -> (all[mark.owner to key] ?: all[null to key])?.auto != false }
            done.add(mark.owner + "|" + id)
            put(free, shown, copy, chat, mark.owner, auto = true, holder = id)
            true
        } == true

    /**
     * The downloads of the profile of [mark] that are still there are [present]: the others let go
     * of their subtitles, and one only a download wanted is deleted with its copy.
     */
    fun release(present: Set<String>, mark: Mark = mark()) {
        val _ = unlessWiped(mark) {
            val all = load()
            var changed = false
            val each = all.values.iterator()
            while (each.hasNext()) {
                val entry = each.next()
                if (entry.owner != null && entry.owner != mark.owner) continue
                val still = entry.holders.filterTo(HashSet()) { it in present }
                if (still.size == entry.holders.size) continue
                changed = true
                entry.holders = still
                if (still.isEmpty() && entry.auto) each.remove()
            }
            val prefix = mark.owner + "|"
            if (done.removeAll { it.startsWith(prefix) && it.removePrefix(prefix) !in present }) changed = true
            if (changed) {
                trim(all)
                save(all)
            }
        }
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
        done.removeAll { it.startsWith("$gone|") }
        save(all)
    }

    /** Every pick, and the copies kept with them. */
    fun clear(): Unit = synchronized(lock) {
        loadedAt = wiped(path)
        entries = LinkedHashMap()
        done = LinkedHashSet()
        firstSeen = 0L
        val _ = runCatching { file.delete() }
        val _ = runCatching { File("$path.tmp").delete() }
        val _ = runCatching { keptDir.deleteRecursively() }
    }

    /** How many picks are kept. */
    fun size(): Int = synchronized(lock) { load().size }

    /** A copy of [source] in [keptDir] named by its content; null when it cannot be kept. */
    private fun keep(source: File): String? = runCatching {
        if (!source.isFile || source.length() !in 1..MAX_FILE_BYTES) return@runCatching null
        keep(source.readBytes(), source.extension)
    }.getOrNull()

    private fun keep(bytes: ByteArray, type: String): String? = runCatching {
        if (bytes.size.toLong() !in 1..MAX_FILE_BYTES) return@runCatching null
        val extension = type.lowercase().takeIf { it in EXTENSIONS } ?: "srt"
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
        val writes = writeCounts[path] ?: 0L
        entries?.let { if (loadedAt == wipes && loadedWrites == writes) return it }
        loadedAt = wipes
        loadedWrites = writes
        done = LinkedHashSet()
        firstSeen = 0L
        val read = LinkedHashMap<Pair<String?, String>, Entry>()
        val _ = runCatching {
            if (file.isFile && file.length() <= MAX_STATE_BYTES) {
                val state = JSONObject(file.readText())
                firstSeen = state.optLong("since")
                state.optJSONArray("done")?.let { list ->
                    for (i in 0 until minOf(list.length(), MAX_DONE)) {
                        list.optString(i).takeIf { it.isNotEmpty() && it.length <= MAX_KEY }?.let { done.add(it) }
                    }
                }
                val array = state.optJSONArray("picks") ?: JSONArray()
                for (i in 0 until minOf(array.length(), maxEntries * 2 + MAX_HELD)) {
                    val o = array.optJSONObject(i) ?: continue
                    val key = o.optString("key").takeIf { it.isNotBlank() && it.length <= MAX_KEY } ?: continue
                    val kept = o.optString("kept").takeIf { it.isNotBlank() && '/' !in it && '\\' !in it && ".." !in it }
                    val chatId = o.optLong("chat")
                    val messageId = o.optLong("message")
                    val chat = if (chatId != 0L && messageId != 0L) ChatFile(chatId, messageId) else null
                    if (kept == null && chat == null) continue
                    val name = o.optString("name").take(MAX_NAME).ifBlank { kept ?: continue }
                    val by = if (o.has("owner") || chat != null) o.optString("owner") else null
                    val holders = o.optJSONArray("holders")?.let { list ->
                        (0 until minOf(list.length(), MAX_HOLDERS)).map { list.optString(it) }.filterTo(HashSet()) { it.isNotEmpty() }
                    }.orEmpty()
                    read[by to key] = Entry(key, o.optLong("at"), name, kept, chat, by, o.optBoolean("auto"), holders)
                }
            }
        }
        trim(read)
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
            if (entry.auto) o.put("auto", true)
            if (entry.holders.isNotEmpty()) o.put("holders", JSONArray().also { list -> entry.holders.forEach { list.put(it) } })
            array.put(o)
        }
        // A state file not written (a full disk) only means the file is picked again (HX10).
        runCatching {
            file.absoluteFile.parentFile?.mkdirs()
            val temp = File(file.absolutePath + ".tmp")
            val state = JSONObject().put("v", 1).put("picks", array)
            if (firstSeen != 0L) state.put("since", firstSeen)
            if (done.isNotEmpty()) state.put("done", JSONArray().also { list -> done.toList().takeLast(MAX_DONE).forEach { list.put(it) } })
            temp.writeText(state.toString())
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }.onFailure { com.tmplayer.platform.Logger.w("FileSubtitlePicks", "picks not saved: ${it.message}") }
        // Another instance of this state file reads it again; this one is up to date.
        loadedWrites = (writeCounts[path] ?: 0L) + 1
        writeCounts[path] = loadedWrites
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
        private val writeCounts = HashMap<String, Long>()

        private fun wipesOf(path: String): Long = wipeCounts[path] ?: 0L

        private fun wiped(path: String): Long = (wipesOf(path) + 1).also { wipeCounts[path] = it }

        const val MAX_ENTRIES = 200
        const val MAX_FILE_BYTES = 4L * 1024 * 1024
        private const val MAX_STATE_BYTES = 2L * 1024 * 1024
        private const val MAX_HELD = 1000
        private const val MAX_HOLDERS = 64
        private const val MAX_DONE = 4000
        private const val MAX_KEY = SubtitlePickKeys.MAX_KEY
        private const val MAX_NAME = 160
        // `sub` is MicroDVD only (VobSub pictures are refused before they get here), kept by its own name.
        private val EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub")
    }
}
