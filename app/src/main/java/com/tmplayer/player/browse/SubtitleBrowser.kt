package com.tmplayer.player.browse

import com.tmplayer.player.ExternalSubtitle
import java.util.Locale

/**
 * What the television's subtitle file browser lists (a USB drive, internal storage, TMPlayer's own
 * folder), as pure logic over a [BrowseFs], so every rule is tested with a fake file system and no
 * device.
 *
 * Everything the disk says is untrusted: a name can hold control characters, direction overrides,
 * half a surrogate pair or a path (`../..`); a folder can be a link back to its parent, or out of
 * the roots; a folder can hold fifty thousand entries; a size can be absurd. The browser never
 * recurses (it lists one folder at a time), never follows a link out of the roots, keeps only
 * folders and subtitle files ([ExternalSubtitle.EXTENSIONS]), caps what it scans and what it
 * shows, and re-checks a file ([resolveFile]) right before it is loaded.
 */
class SubtitleBrowser(private val fs: BrowseFs, val roots: List<BrowseRoot>) {

    /**
     * The roots' real paths (links resolved); a root that does not resolve is dropped. Worked out on
     * first use, which is [list] or [resolveFile] on a background thread: a stalled USB drive or a slow
     * SD card must not block the main thread when the browser is made.
     */
    private val allowed: List<String> by lazy { roots.mapNotNull { root -> fs.canonical(root.path)?.let(::trimEnd) } }

    /** A folder as listed: the screen shows [name] and opens [path]. */
    data class Folder(val name: String, val path: String)

    /** A subtitle file as listed, with how it can be used ([note]). */
    data class SubFile(val name: String, val path: String, val size: Long, val note: Note)

    enum class Note {
        /** Fine as it is. */
        None,

        /** Bigger than [ExternalSubtitle.MAX_BYTES]: shown, not loadable. */
        TooBig,

        /** Zero bytes: shown, not loadable. */
        Empty,

        /** A `.sub` with an `.idx` beside it: VobSub pictures, which cannot be shown as text. */
        VobSub,
    }

    sealed interface Listing {
        /** The folder's [folders] then [files], each sorted by name; [cut] when the folder held more than was read or shown. */
        class Ok(val folders: List<Folder>, val files: List<SubFile>, val cut: Boolean) : Listing {
            val isEmpty: Boolean get() = folders.isEmpty() && files.isEmpty()
        }

        /** The folder cannot be read (permission, unplugged, gone). */
        data object Unreadable : Listing

        /** The path is not inside any root (a link out, a made up path). */
        data object Outside : Listing
    }

    /** The folder at [dir]: its folders and subtitle files. [dir] must be inside a root. */
    fun list(dir: String): Listing {
        val real = fs.canonical(dir)?.let(::trimEnd) ?: return Listing.Unreadable
        if (!insideRoots(real)) return Listing.Outside
        val raw = runCatching { fs.list(real, MAX_SCANNED) }.getOrNull() ?: return Listing.Unreadable
        val folders = ArrayList<Folder>()
        val files = ArrayList<SubFile>()
        // The stems of the `.idx` files: a `.sub` with one beside it is VobSub, a picture format.
        val idxStems = HashSet<String>()
        for (e in raw.entries) {
            if (isUsableName(e.name) && !e.directory && e.name.endsWith(".idx", ignoreCase = true)) {
                idxStems += e.name.dropLast(4).lowercase(Locale.ROOT)
            }
        }
        var cut = raw.cut
        for (e in raw.entries) {
            val name = e.name
            if (!isUsableName(name)) continue
            val shown = displayName(name) ?: continue
            if (e.directory) {
                // A link is followed only to a place inside the roots, and opened by its real path,
                // so a link back to a parent is just that parent and never a longer and longer path.
                val path = if (e.symlink) {
                    val target = fs.canonical(join(real, name))?.let(::trimEnd) ?: continue
                    if (!insideRoots(target)) continue
                    target
                } else {
                    join(real, name)
                }
                folders += Folder(shown, path)
            } else {
                if (!ExternalSubtitle.accepts(name)) continue
                if (e.symlink) {
                    val target = fs.canonical(join(real, name))?.let(::trimEnd) ?: continue
                    if (!insideRoots(target)) continue
                }
                val size = e.size.coerceAtLeast(0)
                val note = when {
                    ExternalSubtitle.extensionOf(name) == "sub" && name.dropLast(4).lowercase(Locale.ROOT) in idxStems -> Note.VobSub
                    size == 0L -> Note.Empty
                    size > ExternalSubtitle.MAX_BYTES -> Note.TooBig
                    else -> Note.None
                }
                files += SubFile(shown, join(real, name), size, note)
            }
        }
        folders.sortWith(Comparator { a, b -> compareNatural(a.name, b.name) })
        files.sortWith(Comparator { a, b -> compareNatural(a.name, b.name) })
        // Cut after sorting, so a huge folder shows its first entries by name, not an arbitrary few in disk order.
        if (folders.size + files.size > MAX_SHOWN) {
            cut = true
            val shownFolders = folders.take(MAX_SHOWN)
            return Listing.Ok(shownFolders, existing(files.take(MAX_SHOWN - shownFolders.size)), cut)
        }
        return Listing.Ok(folders, existing(files), cut)
    }

    /**
     * The files that are really there, each once. A volume can still list a file after it was deleted,
     * or the same file twice (Mi TV, 2026-12-06: "tm-test.srt" twice, one a stale copy): a file with no
     * real path is left out, and two entries with the same real path show once. Looked at only for
     * the files shown, never for the whole scan.
     */
    private fun existing(files: List<SubFile>): List<SubFile> {
        val seen = HashSet<String>()
        val out = ArrayList<SubFile>(files.size)
        for (file in files) {
            val real = fs.canonical(file.path)?.let(::trimEnd) ?: continue
            if (seen.add(real)) out += file
        }
        return out
    }

    /**
     * The file at [path] to load, checked again now: still inside the roots once its links are
     * resolved, still a subtitle name, not VobSub, between 1 byte and [ExternalSubtitle.MAX_BYTES].
     * Null when it fails any of those (the file changed after it was listed, or the path is not one the browser gave).
     */
    fun resolveFile(path: String): Resolved? {
        val real = fs.canonical(path)?.let(::trimEnd) ?: return null
        if (!insideRoots(real)) return null
        val name = real.substringAfterLast('/')
        if (!isUsableName(name) || !ExternalSubtitle.accepts(name)) return null
        val parent = real.substringBeforeLast('/', "")
        val size = runCatching { fs.sizeOf(real) }.getOrNull() ?: return null
        if (size !in 1..ExternalSubtitle.MAX_BYTES) return null
        if (ExternalSubtitle.extensionOf(name) == "sub") {
            val siblings = runCatching { fs.list(parent, MAX_SCANNED) }.getOrNull()
            val stem = name.dropLast(4).lowercase(Locale.ROOT)
            if (siblings?.entries?.any { !it.directory && it.name.equals("$stem.idx", ignoreCase = true) } == true) return null
        }
        return Resolved(real, displayName(name) ?: name.take(MAX_NAME), size)
    }

    /** A file cleared for loading: its real [path], the [name] to show and label it by, and its [size]. */
    data class Resolved(val path: String, val name: String, val size: Long)

    private fun insideRoots(real: String): Boolean =
        allowed.any { root -> root == "/" || real == root || real.startsWith("$root/") }

    companion object {
        /** The most entries read from one folder: a folder of a hundred thousand files costs a bounded scan. */
        const val MAX_SCANNED = 50_000

        /** The most folders and files shown from one folder. */
        const val MAX_SHOWN = 10_000

        /** The longest name shown. */
        const val MAX_NAME = 120

        private const val SCAN_NAME = 1024

        /**
         * Opens [path] (already resolved by [resolveFile]) and checks it again once it is open: a
         * parent folder swapped for a link between the check and the open makes the real path
         * differ, and the stream is closed and refused (null). Null too when it cannot be opened.
         */
        fun openChecked(path: String): java.io.InputStream? {
            val stream = runCatching { java.io.FileInputStream(path) }.getOrNull() ?: return null
            val still = runCatching { java.io.File(path).canonicalPath }.getOrNull()
            if (still == path) return stream
            runCatching { stream.close() }
            return null
        }

        private fun trimEnd(path: String): String = if (path.length > 1) path.trimEnd('/') else path

        private fun join(dir: String, name: String): String = if (dir.endsWith("/")) dir + name else "$dir/$name"

        /**
         * Whether a name the disk gave is one to look at: not empty, not `.` or `..`, no path
         * separator or NUL in it (a name is one step, never `../x`), and not hidden (a leading dot:
         * `.thumbnails`, and the `._Film.srt` junk a Mac leaves on a drive).
         */
        fun isUsableName(name: String): Boolean {
            if (name.isEmpty() || name.length > 4096) return false
            if (name.startsWith(".")) return false
            return name.none { it == '/' || it == '\u0000' }
        }

        /**
         * A name made safe to draw and to label a track by: control characters and direction
         * overrides and isolates gone (they can reorder a line or hide a real extension), lone
         * surrogates (broken encodings) replaced, whitespace folded, cut at [MAX_NAME]. Null when
         * nothing readable is left.
         */
        fun displayName(raw: String): String? {
            val out = StringBuilder(minOf(raw.length, SCAN_NAME))
            var i = 0
            var lastSpace = true
            while (i < raw.length && out.length < SCAN_NAME) {
                val cp = raw.codePointAt(i)
                i += Character.charCount(cp)
                when {
                    cp in 0xD800..0xDFFF -> { out.append('\uFFFD'); lastSpace = false }
                    cp in BIDI_CONTROLS -> Unit
                    Character.isISOControl(cp) || Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> {
                        if (!lastSpace) { out.append(' '); lastSpace = true }
                    }
                    // Invisible format characters (a zero width space, a left to right mark) go; the joiners Arabic and Persian words need stay.
                    Character.getType(cp) == Character.FORMAT.toInt() && cp != 0x200D && cp != 0x200C -> Unit
                    else -> { out.appendCodePoint(cp); lastSpace = false }
                }
            }
            val text = out.toString().trim()
            if (text.isEmpty() || text.all { it == '.' || it == '\uFFFD' }) return null
            if (text.length <= MAX_NAME) return text
            // A long name keeps its end, where the extension is.
            var head = text.substring(0, MAX_NAME - 13)
            if (head.isNotEmpty() && Character.isHighSurrogate(head.last())) head = head.dropLast(1)
            var tail = text.substring(text.length - 12)
            if (tail.isNotEmpty() && Character.isLowSurrogate(tail.first())) tail = tail.drop(1)
            return head + "\u2026" + tail
        }

        private val BIDI_CONTROLS = (0x202A..0x202E) + (0x2066..0x2069)

        /** Orders names the way a person reads them: case aside, and "ep2" before "ep10". */
        fun compareNatural(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    var ei = i
                    while (ei < a.length && a[ei].isDigit()) ei++
                    var ej = j
                    while (ej < b.length && b[ej].isDigit()) ej++
                    val na = a.substring(i, ei).trimStart('0')
                    val nb = b.substring(j, ej).trimStart('0')
                    if (na.length != nb.length) return na.length - nb.length
                    val cmp = na.compareTo(nb)
                    if (cmp != 0) return cmp
                    i = ei
                    j = ej
                } else {
                    val la = ca.lowercaseChar()
                    val lb = cb.lowercaseChar()
                    if (la != lb) return la.compareTo(lb)
                    i++
                    j++
                }
            }
            val rest = (a.length - i) - (b.length - j)
            return if (rest != 0) rest else a.compareTo(b)
        }
    }
}

/** A place the browser starts from: a storage volume or TMPlayer's own folder. */
data class BrowseRoot(val label: String, val path: String, val kind: Kind) {
    enum class Kind { Internal, Removable, App }
}

/** One entry of a folder as the disk reports it. [directory] and [size] are of the target for a link. */
class RawEntry(val name: String, val directory: Boolean, val symlink: Boolean, val size: Long)

/** What [BrowseFs.list] read: [entries], and [cut] when the folder held more than the limit asked for. */
class RawListing(val entries: List<RawEntry>, val cut: Boolean)

/** The disk as the browser needs it, so tests can stand a fake in. Never recursive. */
interface BrowseFs {
    /** The entries of [dir], at most [limit] of them; null when the folder cannot be read. */
    fun list(dir: String, limit: Int): RawListing?

    /** [path] with every link resolved, or null when it does not exist or cannot be resolved. */
    fun canonical(path: String): String?

    /** The size in bytes of the file at [path], or null when it cannot be read. */
    fun sizeOf(path: String): Long?
}

/** [BrowseFs] over `java.nio.file`: streams a folder (stops at the limit) and never lists a link's target to find out it is a link. */
class NioBrowseFs : BrowseFs {
    override fun list(dir: String, limit: Int): RawListing? = try {
        val entries = ArrayList<RawEntry>()
        var cut = false
        java.nio.file.Files.newDirectoryStream(java.nio.file.Paths.get(dir)).use { stream ->
            for (path in stream) {
                if (entries.size >= limit) { cut = true; break }
                val name = path.fileName?.toString() ?: continue
                val link = java.nio.file.Files.isSymbolicLink(path)
                val attrs = runCatching {
                    java.nio.file.Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java)
                }.getOrNull() ?: continue
                entries += RawEntry(name, attrs.isDirectory, link, if (attrs.isRegularFile) attrs.size() else 0L)
            }
        }
        RawListing(entries, cut)
    } catch (_: Exception) {
        null
    }

    // Null for a path that is not there: a volume may still list a file that was deleted, and canonicalPath alone says nothing of that.
    override fun canonical(path: String): String? = runCatching { java.io.File(path).takeIf { it.exists() }?.canonicalPath }.getOrNull()

    override fun sizeOf(path: String): Long? = runCatching {
        val file = java.io.File(path)
        if (file.isFile) file.length() else null
    }.getOrNull()
}
