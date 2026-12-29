package com.tmplayer.desktop.os

import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.platform.Logger
import java.io.File
import java.io.InputStream
import java.net.JarURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32

/**
 * TDLib on disk, once per version, under [DesktopPaths.nativeDir] (the app's own folder).
 *
 * A copy is named by the size and checksum of the library inside the app and is checked against
 * both before every load. It is written under a name of its own and moved into place in one step,
 * so two instances starting at once never see half a file. Anything that goes wrong falls back to
 * the old way, a fresh temporary folder, so TDLib's own load error is what shows if even that fails.
 */
object TdlibCopy {

    private const val TAG = "TdlibCopy"
    private const val FOLDER = "tdlib"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** One library of the set, as the app carries it. */
    class Source(val name: String, val size: Long, val crc: Long, val open: () -> InputStream)

    private var loaded = false

    /** The files of this platform's set, in the order they have to be loaded in. */
    fun names(os: String = OsInfo.osTag, arch: String = OsInfo.archTag): List<String> = when (os) {
        "windows" -> listOf("libcrypto-3-$arch.dll", "libssl-3-$arch.dll", "libz.dll", "tdjsonjava.dll")
        "macos" -> listOf("libtdjsonjava.dylib")
        else -> listOf("libtdjsonjava.so")
    }

    @Synchronized
    fun load() {
        if (loaded) return
        val sources = sources()
        val kept = runCatching { keep(File(DesktopPaths.nativeDir, FOLDER), sources) }
            .onFailure { Logger.w(TAG, "No kept copy of TDLib, unpacking a temporary one", it) }
            .getOrNull()
        var files = kept ?: temporary(sources)
        try {
            files.forEach { System.load(it.absolutePath) }
        } catch (e: UnsatisfiedLinkError) {
            // A data folder that may not run code (noexec): the temporary folder, as before.
            if (kept == null) throw e
            Logger.w(TAG, "The kept copy of TDLib does not load, unpacking a temporary one", e)
            files = temporary(sources)
            files.forEach { System.load(it.absolutePath) }
        }
        loaded = true
        Logger.i(TAG, "TDLib loaded from ${files.last().parent}")
        Thread({
            val _ = runCatching { clean(File(System.getProperty("java.io.tmpdir")), sources) }
            if (kept != null) {
                val _ = runCatching { dropOtherVersions(File(DesktopPaths.nativeDir, FOLDER), kept.last().parentFile) }
            }
        }, "tdlib-clean-up").apply { isDaemon = true }.start()
    }

    private fun sources(): List<Source> {
        val folder = "${OsInfo.osTag}/${OsInfo.archTag}"
        val loader = TdlibCopy::class.java.classLoader
        return names().map { name ->
            val url = checkNotNull(loader.getResource("$folder/$name")) { "$folder/$name is not in the app" }
            val (size, crc) = fingerprint(url)
            Source(name, size, crc) { url.openStream() }
        }
    }

    /** Size and CRC-32, from the jar's directory where there is one, so nothing is read for it. */
    private fun fingerprint(url: URL): Pair<Long, Long> {
        val entry = (url.openConnection() as? JarURLConnection)?.jarEntry
        if (entry != null && entry.size >= 0 && entry.crc >= 0) return entry.size to entry.crc
        return url.openStream().use(::fingerprint)
    }

    private fun fingerprint(input: InputStream): Pair<Long, Long> {
        val crc = CRC32()
        val buffer = ByteArray(1 shl 16)
        var size = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return size to crc.value
            crc.update(buffer, 0, read)
            size += read
        }
    }

    /** Whether [file] is a plain file holding exactly what [source] does. */
    private fun matches(file: File, source: Source): Boolean =
        Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() == source.size &&
            runCatching { file.inputStream().use(::fingerprint).second == source.crc }.getOrDefault(false)

    /** The folder of this set, one name per version. */
    internal fun key(sources: List<Source>): String {
        val crc = CRC32()
        sources.forEach { crc.update("${it.name}:${it.size}:${it.crc};".toByteArray()) }
        return "%08x".format(crc.value)
    }

    /** The checked files under [root], written where they are missing or wrong. */
    internal fun keep(root: File, sources: List<Source>): List<File> {
        val dir = File(root, key(sources))
        Files.createDirectories(dir.toPath())
        // What a start that was cut off left half written. A day old: another start may be writing.
        dir.listFiles { f -> f.name.startsWith("part-") && System.currentTimeMillis() - f.lastModified() > DAY_MS }
            ?.forEach { val _ = runCatching { Files.delete(it.toPath()) } }
        return sources.map { source ->
            val target = File(dir, source.name)
            if (matches(target, source)) return@map target
            val part = Files.createTempFile(dir.toPath(), "part-", ".tmp")
            try {
                source.open().use { Files.copy(it, part, StandardCopyOption.REPLACE_EXISTING) }
                check(matches(part.toFile(), source)) { "${source.name} was not written whole" }
                try {
                    move(part, target.toPath())
                } catch (e: java.io.IOException) {
                    // Windows keeps a loaded DLL: another instance put it there first.
                    if (!matches(target, source)) throw e
                }
            } finally {
                val _ = runCatching { Files.deleteIfExists(part) }
            }
            target
        }
    }

    private fun move(from: Path, to: Path) {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun temporary(sources: List<Source>): List<File> {
        val dir = Files.createTempDirectory("${OsInfo.osTag}-${OsInfo.archTag}").toFile()
        dir.deleteOnExit()
        return sources.map { source ->
            File(dir, source.name).also { file ->
                file.deleteOnExit()
                source.open().use { Files.copy(it, file.toPath()) }
            }
        }
    }

    /** The copies of earlier versions under [root]: our folder, our names, nothing followed. */
    internal fun dropOtherVersions(root: File, current: File) {
        val versions = root.listFiles() ?: return
        versions.filter { it.name != current.name && it.name.matches(Regex("[0-9a-f]{8}")) && isRealFolder(it) }
            .forEach { dir ->
                val files = dir.listFiles() ?: return@forEach
                files.filter { it.name.endsWith(".so") || it.name.endsWith(".dylib") || it.name.endsWith(".dll") || it.name.startsWith("part-") }
                    .forEach { val _ = runCatching { Files.delete(it.toPath()) } }
                val _ = runCatching { Files.delete(dir.toPath()) }
            }
    }

    /**
     * The copies the old loader left in the temporary folder. One goes only when it is provably a
     * copy of ours: the loader's folder name, the user's own, over a day old, holding nothing but
     * this set's files with exactly this build's bytes. Anything else stays.
     */
    internal fun clean(tmp: File, sources: List<Source>, now: Long = System.currentTimeMillis()) {
        val own = Regex("${Regex.escape(OsInfo.osTag)}-?${Regex.escape(OsInfo.archTag)}\\d+")
        val user = System.getProperty("user.name")
        (tmp.listFiles() ?: return)
            .filter { own.matches(it.name) && isRealFolder(it) && now - it.lastModified() > DAY_MS }
            .forEach { dir ->
                val _ = runCatching {
                    val owner = Files.getOwner(dir.toPath(), LinkOption.NOFOLLOW_LINKS).name
                    if (owner != user && !owner.endsWith("\\$user")) return@runCatching
                    val files = dir.listFiles() ?: return@runCatching
                    val bySource = files.map { file -> file to sources.firstOrNull { it.name == file.name } }
                    if (files.isEmpty() || bySource.any { (file, source) -> source == null || !matches(file, source) }) return@runCatching
                    // The biggest first: on Windows a DLL in use refuses, and then the rest stay too.
                    bySource.sortedByDescending { it.first.length() }.forEach { Files.delete(it.first.toPath()) }
                    Files.delete(dir.toPath())
                }
            }
    }

    private fun isRealFolder(file: File): Boolean = Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)
}
