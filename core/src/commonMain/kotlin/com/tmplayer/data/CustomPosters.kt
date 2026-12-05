package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException

/**
 * The pictures viewers chose as a video's poster ("Choose your own picture", issue 37), kept in the
 * app's own folder, one small JPEG per video under `<chat>_<message>.jpg` ([CustomPoster.fileNameOf]).
 *
 * Local only: nothing here reads the network, writes to Telegram or leaves the device. The picture is
 * not part of a sync or a backup (only [VideoCorrection.ownPoster], the fact that one was chosen,
 * is), so a restore or another device falls back to the online poster or the thumbnail. At most
 * [CustomPoster.MAX_COUNT] are kept and none is ever evicted to make room: [put] answers [Put.Full]
 * and the viewer removes one. The folder is not the metadata cache, so "Clear posters and details" and
 * "Clear pictures and posters" leave these alone.
 */
object CustomPosters {

    /** How a [put] ended. */
    enum class Put { Done, Full, NoSpace, Refused, Failed }

    private val lock = Any()
    private var dir: File? = null
    private val versions = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** The videos that have a picture on this device, each with the version its address carries. */
    val state: StateFlow<Map<String, Long>> = versions.asStateFlow()

    val count: Int get() = versions.value.size

    /** Where the adopted profile's pictures are; another profile's are in [AccountDirs.beside] it (HX88). */
    private var base: File? = null
    private var hooked = false

    /**
     * Points the store at [folder] (the adopted profile's; another profile keeps its own beside it,
     * `custom-posters-<folder>`, like every per-profile folder) and reads which pictures are there.
     * Called once at start, off the main thread. A profile switch reads the new profile's folder, and
     * a removed profile's goes with it ([Accounts.onPurge]).
     */
    fun init(folder: File) {
        synchronized(lock) {
            base = folder
            if (!hooked) {
                hooked = true
                Accounts.onSwitch { open() }
                Accounts.onPurge { gone -> purge(gone) }
            }
        }
        open()
    }

    private fun open() {
        synchronized(lock) {
            val root = base ?: return
            val folder = Accounts.active.folder?.let { AccountDirs.beside(root, it) } ?: root
            dir = folder
            val found = HashMap<String, Long>()
            runCatching { folder.listFiles() }.getOrNull()?.forEach { file ->
                val id = CustomPoster.idOfFileName(file.name) ?: return@forEach
                if (file.isFile && file.length() in 1..CustomPoster.MAX_STORED_BYTES) found[id] = maxOf(file.lastModified(), 1L)
            }
            versions.value = found
        }
    }

    /** A removed profile's pictures: its folder, or for the adopted profile ("") the loose files in the base folder. */
    private fun purge(gone: String) {
        val root = synchronized(lock) { base } ?: return
        if (gone.isEmpty()) {
            val _ = runCatching { root.listFiles { f -> f.isFile && (f.name.endsWith(".jpg") || f.name.endsWith(".tmp")) }?.forEach { it.delete() } }
        } else {
            val _ = runCatching { AccountDirs.beside(root, gone).deleteRecursively() }
        }
        open()
    }

    /**
     * Opens the store at [folder] and, once the corrections are read, deletes the pictures no
     * correction of the open profile asks for any more (a restore or a reset that happened while the
     * app was closed). Called once at start from the process's scope.
     */
    suspend fun start(folder: File, source: CorrectionsSource) {
        init(folder)
        val keep = source.corrections.first().filterValues { it.ownPoster }.keys
        sweep(keep)
    }

    fun has(id: String): Boolean = id in versions.value

    /** The address to draw [id]'s picture by, or null when this device has none. */
    fun urlOf(id: String): String? = versions.value[id]?.let { CustomPoster.urlOf(id, it) }

    /** The file behind a [CustomPoster.urlOf] address, or null when it is gone or [url] is not one of ours. */
    fun fileOf(url: String): File? {
        val id = CustomPoster.idOf(url) ?: return null
        val name = CustomPoster.fileNameOf(id) ?: return null
        val folder = synchronized(lock) { dir } ?: return null
        return File(folder, name).takeIf { it.isFile }
    }

    /** Whether pictures for all of [ids] fit under [CustomPoster.MAX_COUNT]: the ones already held do not count twice. */
    fun fits(ids: Collection<String>): Boolean = versions.value.keys.let { held -> held.size + ids.count { it !in held } <= CustomPoster.MAX_COUNT }

    /**
     * Keeps [jpeg], already scaled and written by the platform, for every id in [ids] (the copies and
     * pieces of one tile share it). All or none: past the limit nothing is written ([Put.Full]); a
     * file that is not our own JPEG output or is too big is [Put.Refused].
     */
    fun put(ids: Collection<String>, jpeg: ByteArray): Put = synchronized(lock) {
        val folder = dir ?: return Put.Failed
        val wanted = ids.distinct().filter { CustomPoster.fileNameOf(it) != null }
        if (wanted.isEmpty()) return Put.Failed
        if (jpeg.isEmpty() || jpeg.size > CustomPoster.MAX_STORED_BYTES) return Put.Refused
        if ((CustomPoster.probe(jpeg) as? CustomPoster.Probe.Picture)?.kind != CustomPoster.Kind.Jpeg) return Put.Refused
        if (!fits(wanted)) return Put.Full
        try {
            folder.mkdirs()
            if (folder.usableSpace < jpeg.size.toLong() * wanted.size + SPARE_BYTES) return Put.NoSpace
            val written = HashMap<String, Long>()
            val now = System.currentTimeMillis()
            for (id in wanted) {
                val name = CustomPoster.fileNameOf(id) ?: continue
                val target = File(folder, name)
                val temp = File(folder, "$name.tmp")
                temp.writeBytes(jpeg)
                if (!temp.renameTo(target)) {
                    temp.delete()
                    throw IOException("could not move the picture into place")
                }
                // Always newer than what it replaces, so a cache keyed by the address never serves the old one.
                val version = maxOf(now, (versions.value[id] ?: 0L) + 1)
                target.setLastModified(version)
                written[id] = version
            }
            versions.value = versions.value + written
            Put.Done
        } catch (e: IOException) {
            // A full disk reads as the failure it is; the viewer is told, nothing half written stays.
            wanted.forEach { id -> CustomPoster.fileNameOf(id)?.let { File(folder, "$it.tmp").delete() } }
            if (runCatching { folder.usableSpace < jpeg.size.toLong() + SPARE_BYTES }.getOrDefault(false)) Put.NoSpace else Put.Failed
        } catch (e: SecurityException) {
            Put.Failed
        }
    }

    /** Takes the pictures of [ids] away: "Remove your picture", or a correction that was reset. */
    fun remove(ids: Collection<String>) {
        synchronized(lock) {
            val folder = dir ?: return
            val held = versions.value
            val gone = ids.filter { it in held }
            if (gone.isEmpty()) return
            for (id in gone) CustomPoster.fileNameOf(id)?.let { val _ = runCatching { File(folder, it).delete() } }
            versions.value = held - gone.toSet()
        }
    }

    /**
     * Deletes every picture whose video is not in [keep] (the corrections that still say "own
     * picture"): what a restore, a sync or an older reset left behind. Returns how many went.
     */
    fun sweep(keep: Set<String>): Int {
        val orphans = versions.value.keys.filter { it !in keep }
        remove(orphans)
        // Leftovers of a write that was cut short.
        synchronized(lock) {
            val _ = runCatching { dir?.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() } }
        }
        return orphans.size
    }

    /** For tests: forget the folder and what it held. */
    internal fun reset() {
        synchronized(lock) {
            dir = null
            base = null
            versions.value = emptyMap()
        }
    }

    /** Left free after a write, so the picture does not take the last of the disk. */
    private const val SPARE_BYTES = 8L * 1024 * 1024
}
