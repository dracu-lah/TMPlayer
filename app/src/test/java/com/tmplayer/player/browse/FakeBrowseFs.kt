package com.tmplayer.player.browse

/**
 * A disk in a map for the browser's screen tests: folders by path with their entries, the sizes of
 * the files in them (a file's size is also what [BrowseFs.sizeOf] answers), and folders that cannot
 * be read. No links: those are the listing test's.
 */
class FakeBrowseFs : BrowseFs {
    val folders = mutableMapOf<String, List<RawEntry>>()
    val unreadable = mutableSetOf<String>()
    var listCalls = 0

    fun folder(path: String, vararg entries: RawEntry) {
        folders[path] = entries.toList()
        for (e in entries) if (!e.directory) sizes["$path/${e.name}"] = e.size
    }

    private val sizes = mutableMapOf<String, Long>()

    override fun list(dir: String, limit: Int): RawListing? {
        listCalls++
        if (dir in unreadable) return null
        val all = folders[dir] ?: return null
        return RawListing(all.take(limit), all.size > limit)
    }

    override fun canonical(path: String): String? {
        val clean = if (path.length > 1) path.trimEnd('/') else path
        if (clean in folders || clean in sizes) return clean
        return null
    }

    override fun sizeOf(path: String): Long? = sizes[path]

    companion object {
        fun file(name: String, size: Long = 40_000) = RawEntry(name, directory = false, symlink = false, size = size)
        fun dir(name: String) = RawEntry(name, directory = true, symlink = false, size = 0)
    }
}

/** A [SubtitleBrowseAccess] over [fs] with the given [roots] and an [access] a test can change. */
class FakeBrowseAccess(
    fs: BrowseFs,
    roots: List<BrowseRoot>,
    var access: StorageRoots.Access = StorageRoots.Access(granted = true, askable = false, limited = false),
) : SubtitleBrowseAccess {
    override val browser = SubtitleBrowser(fs, roots)
    var requests = 0
    var grantOnRequest = true

    override fun access(): StorageRoots.Access = access

    override fun requestAccess(done: (Boolean) -> Unit) {
        requests++
        if (grantOnRequest) access = StorageRoots.Access(granted = true, askable = false, limited = access.limited)
        done(grantOnRequest)
    }
}
