package com.tmplayer.player.browse

import com.tmplayer.player.ExternalSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The folder listing of the television's subtitle file browser over a fake file system: what is
 * shown and in what order, and that nothing the disk says (names, links, sizes, a huge folder, an
 * unreadable one) gets past the browser's rules. Pure JVM, no device.
 */
class SubtitleBrowserTest {

    /** A file system in a map: folders by path, links by path, real sizes by path. Applies `..` the way a real one does. */
    private class FakeFs(
        val folders: MutableMap<String, List<RawEntry>> = mutableMapOf(),
        val links: Map<String, String> = emptyMap(),
        val unreadable: Set<String> = emptySet(),
        val throwing: Set<String> = emptySet(),
        /** Paths a stale listing still names but that are not there any more. */
        val gone: Set<String> = emptySet(),
    ) : BrowseFs {
        var lastLimit = -1
        var listCalls = 0
        var canonicalCalls = 0
        val sizes = mutableMapOf<String, Long>()

        private fun normalise(path: String): String {
            val out = ArrayList<String>()
            for (part in path.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> if (out.isNotEmpty()) out.removeAt(out.lastIndex)
                    else -> out += part
                }
            }
            return "/" + out.joinToString("/")
        }

        override fun canonical(path: String): String? {
            canonicalCalls++
            val clean = normalise(path)
            if (clean in gone) return null
            links[clean]?.let { return it }
            // Anything under a folder or file the map knows, or a link, exists.
            if (clean in folders || clean in sizes || clean in links) return clean
            val parent = clean.substringBeforeLast('/', "").ifEmpty { "/" }
            return if (parent in folders) clean else null
        }

        override fun list(dir: String, limit: Int): RawListing? {
            listCalls++
            lastLimit = limit
            if (dir in throwing) throw IllegalStateException("boom")
            if (dir in unreadable) return null
            val all = folders[dir] ?: return null
            return RawListing(all.take(limit), all.size > limit)
        }

        override fun sizeOf(path: String): Long? = sizes[path]
    }

    private fun file(name: String, size: Long = 40_000) = RawEntry(name, directory = false, symlink = false, size = size)
    private fun dir(name: String) = RawEntry(name, directory = true, symlink = false, size = 0)
    private fun link(name: String, directory: Boolean) = RawEntry(name, directory = directory, symlink = true, size = 0)

    private val root = BrowseRoot("USB drive", "/storage/ABCD-1234", BrowseRoot.Kind.Removable)

    private fun browserOver(fs: FakeFs) = SubtitleBrowser(fs, listOf(root))

    private fun ok(listing: SubtitleBrowser.Listing) = listing as SubtitleBrowser.Listing.Ok

    @Test
    fun `folders come first then files, each by name the way a person reads it`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(
            file("ep10.srt"), file("Ep2.srt"), dir("Zed"), file("ep1.srt"), dir("alpha"), dir("Beta"), dir("s10"), dir("s2"),
        )
        val listing = ok(browserOver(fs).list(root.path))
        assertEquals(listOf("alpha", "Beta", "s2", "s10", "Zed"), listing.folders.map { it.name })
        assertEquals(listOf("ep1.srt", "Ep2.srt", "ep10.srt"), listing.files.map { it.name })
        assertEquals("${root.path}/alpha", listing.folders.first().path)
    }

    @Test
    fun `only subtitle files and folders are listed, with the sizes noted`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(
            file("a.srt"), file("b.ASS"), file("c.ssa"), file("d.vtt"), file("e.sub"),
            file("movie.mkv", 9_000_000_000), file("notes.txt"), file("noext"), file("e.idx"),
            file("big.srt", ExternalSubtitle.MAX_BYTES + 1), file("zero.srt", 0), file("neg.srt", -5),
        )
        val files = ok(browserOver(fs).list(root.path)).files.associateBy { it.name }
        assertEquals(setOf("a.srt", "b.ASS", "c.ssa", "d.vtt", "e.sub", "big.srt", "zero.srt", "neg.srt"), files.keys)
        assertEquals(SubtitleBrowser.Note.None, files.getValue("a.srt").note)
        assertEquals(SubtitleBrowser.Note.VobSub, files.getValue("e.sub").note)
        assertEquals(SubtitleBrowser.Note.TooBig, files.getValue("big.srt").note)
        assertEquals(SubtitleBrowser.Note.Empty, files.getValue("zero.srt").note)
        assertEquals(SubtitleBrowser.Note.Empty, files.getValue("neg.srt").note)
        assertEquals(40_000L, files.getValue("a.srt").size)
    }

    @Test
    fun `a sub with no idx beside it is MicroDVD and stays loadable`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(file("lonely.sub"), file("pair.sub"), file("PAIR.IDX"))
        val files = ok(browserOver(fs).list(root.path)).files.associateBy { it.name }
        assertEquals(SubtitleBrowser.Note.None, files.getValue("lonely.sub").note)
        assertEquals(SubtitleBrowser.Note.VobSub, files.getValue("pair.sub").note)
    }

    @Test
    fun `hidden entries and junk are left out`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(dir(".thumbnails"), file(".hidden.srt"), file("._Film.srt"), file("Film.srt"))
        val listing = ok(browserOver(fs).list(root.path))
        assertTrue(listing.folders.isEmpty())
        assertEquals(listOf("Film.srt"), listing.files.map { it.name })
    }

    @Test
    fun `garbage names never get through as they are`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(
            file("../../etc/passwd.srt"), file("a/b.srt"), file(".."), file("."), file(""), file("nul\u0000.srt"),
            dir("../up"), dir(".."), dir("..."), RawEntry("   ", false, false, 5),
            file("ctl\u0007\u001b[31m.srt"),
            file("film‮gnp.srt‬"),
            file("\uD800half.srt"),
            file("x".repeat(400) + ".srt"),
            file("مسلسل.ar.srt"),
        )
        val listing = ok(browserOver(fs).list(root.path))
        val names = listing.files.map { it.name }
        // No path, no separator, nothing empty.
        assertTrue(names.none { '/' in it || '\u0000' in it || it.isBlank() })
        assertTrue(listing.folders.none { '/' in it.name || it.name.isBlank() || it.name.all { c -> c == '.' } })
        // Control characters and direction overrides are gone; a broken pair is the replacement character.
        assertTrue(names.none { n -> n.any { Character.isISOControl(it) || it in '‪'..'‮' || it in '⁦'..'⁩' } })
        assertTrue("�half.srt" in names)
        assertTrue("مسلسل.ar.srt" in names)
        // A long name is cut but keeps its end.
        val long = names.first { it.length > 100 }
        assertTrue(long.length <= SubtitleBrowser.MAX_NAME)
        assertTrue(long.endsWith(".srt"))
        // Every path the browser hands out stays one step under the folder.
        assertTrue(listing.files.all { it.path.startsWith(root.path + "/") && it.path.removePrefix(root.path + "/").none { c -> c == '/' } })
    }

    @Test
    fun `a path that climbs out of the roots is refused`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(file("a.srt"))
        fs.folders["/storage/OTHER"] = listOf(file("secret.srt"))
        fs.folders["/storage/ABCD-1234-evil"] = listOf(file("evil.srt"))
        fs.sizes["/storage/OTHER/secret.srt"] = 10
        val browser = browserOver(fs)
        assertTrue(browser.list("${root.path}/../OTHER") is SubtitleBrowser.Listing.Outside)
        assertTrue(browser.list("/storage/ABCD-1234-evil") is SubtitleBrowser.Listing.Outside)
        assertFalse(browser.list("/") is SubtitleBrowser.Listing.Ok)
        assertNull(browser.resolveFile("${root.path}/../OTHER/secret.srt"))
        assertNull(browser.resolveFile("/storage/OTHER/secret.srt"))
    }

    @Test
    fun `links are followed only to a place inside the roots and opened by their real path`() {
        val fs = FakeFs(
            links = mapOf(
                "${root.path}/loop" to root.path,
                "${root.path}/out" to "/system",
                "${root.path}/outfile.srt" to "/data/x.srt",
                "${root.path}/inside.srt" to "${root.path}/real/a.srt",
                "${root.path}/broken" to "/nowhere",
            ),
        )
        fs.folders[root.path] = listOf(
            link("loop", true), link("out", true), link("outfile.srt", false), link("inside.srt", false), link("broken", true), dir("real"),
        )
        fs.folders["/system"] = listOf(file("a.srt"))
        fs.folders["${root.path}/real"] = listOf(file("a.srt"))
        val browser = browserOver(fs)
        val listing = ok(browser.list(root.path))
        // The loop is the root itself (no longer and longer path), the way out and the broken link are gone.
        assertEquals(listOf("loop", "real"), listing.folders.map { it.name })
        assertEquals(root.path, listing.folders.first { it.name == "loop" }.path)
        assertEquals(listOf("inside.srt"), listing.files.map { it.name })
        // Opening the loop twice is the same folder, not a deeper one.
        assertEquals(root.path, (browser.list(root.path) as SubtitleBrowser.Listing.Ok).folders.first().path)
    }

    @Test
    fun `a file listed twice shows once, and a stale entry whose file is gone is left out`() {
        // Mi TV, 2026-12-06: tm-test.srt twice in the browser, one of them a copy that no longer existed.
        val fs = FakeFs(gone = setOf("${root.path}/stale.srt"))
        fs.folders[root.path] = listOf(file("tm-test.srt"), file("tm-test.srt"), file("stale.srt"), file("kept.srt"), file("kept.srt"))
        val listing = ok(browserOver(fs).list(root.path))
        assertEquals(listOf("kept.srt", "tm-test.srt"), listing.files.map { it.name })
        // Two names of one file (a link inside the root) show once too.
        val links = FakeFs(links = mapOf("${root.path}/alias.srt" to "${root.path}/a.srt"))
        links.folders[root.path] = listOf(file("a.srt"), link("alias.srt", false))
        assertEquals(listOf("a.srt"), ok(browserOver(links).list(root.path)).files.map { it.name })
    }

    @Test
    fun `an unreadable folder is said so and never throws`() {
        val fs = FakeFs(unreadable = setOf("${root.path}/locked"), throwing = setOf("${root.path}/boom"))
        fs.folders[root.path] = listOf(dir("locked"), dir("boom"), dir("gone"))
        fs.folders["${root.path}/locked"] = emptyList()
        fs.folders["${root.path}/boom"] = emptyList()
        val browser = browserOver(fs)
        assertTrue(browser.list("${root.path}/locked") is SubtitleBrowser.Listing.Unreadable)
        assertTrue(browser.list("${root.path}/boom") is SubtitleBrowser.Listing.Unreadable)
        assertTrue(browser.list("${root.path}/gone") is SubtitleBrowser.Listing.Unreadable)
        // A root that is not there at all is no root: nothing is inside it.
        val missing = SubtitleBrowser(FakeFs(), listOf(BrowseRoot("USB", "/storage/GONE", BrowseRoot.Kind.Removable)))
        assertTrue(missing.list("/storage/GONE") is SubtitleBrowser.Listing.Unreadable)
    }

    @Test
    fun `a folder of five thousand entries lists whole and sorted, in one pass without recursion`() {
        val fs = FakeFs()
        val entries = ArrayList<RawEntry>()
        for (i in 0 until 4_000) entries += file("Show.S01E%04d.srt".format(4_000 - i))
        for (i in 0 until 1_000) entries += dir("folder%04d".format(1_000 - i))
        fs.folders[root.path] = entries
        val started = System.nanoTime()
        val listing = ok(browserOver(fs).list(root.path))
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(1_000, listing.folders.size)
        assertEquals(4_000, listing.files.size)
        assertFalse(listing.cut)
        assertEquals("folder0001", listing.folders.first().name)
        assertEquals("Show.S01E0001.srt", listing.files.first().name)
        assertEquals(1, fs.listCalls)
        assertTrue("took $ms ms", ms < 2_000)
    }

    @Test
    fun `a folder past the scan limit is cut and said so`() {
        val fs = FakeFs()
        fs.folders[root.path] = (0 until SubtitleBrowser.MAX_SCANNED + 500).map { file("f$it.srt") }
        val listing = ok(browserOver(fs).list(root.path))
        assertEquals(SubtitleBrowser.MAX_SCANNED, fs.lastLimit)
        assertTrue(listing.cut)
        assertEquals(SubtitleBrowser.MAX_SHOWN, listing.files.size)
    }

    @Test
    fun `a folder past the shown limit keeps the first entries by name, not the first on the disk`() {
        val fs = FakeFs()
        // Disk order is the reverse of the name order: the cut must still keep the lowest names.
        fs.folders[root.path] = (SubtitleBrowser.MAX_SHOWN + 200 downTo 1).map { file("f%05d.srt".format(it)) }
        val listing = ok(browserOver(fs).list(root.path))
        assertTrue(listing.cut)
        assertEquals(SubtitleBrowser.MAX_SHOWN, listing.files.size)
        assertEquals("f00001.srt", listing.files.first().name)
        assertEquals("f%05d.srt".format(SubtitleBrowser.MAX_SHOWN), listing.files.last().name)
    }

    @Test
    fun `making the browser touches no disk, the roots are resolved on the first listing`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(file("a.srt"))
        val browser = browserOver(fs)
        assertEquals(0, fs.canonicalCalls)
        ok(browser.list(root.path))
        assertTrue(fs.canonicalCalls > 0)
    }

    @Test
    fun `a file whose folder turned into a link after the check is refused once it is open`() {
        val dir = java.nio.file.Files.createTempDirectory("subs").toFile()
        try {
            val real = java.io.File(dir, "real").apply { mkdirs() }
            java.io.File(real, "a.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHi\n")
            val path = java.io.File(real, "a.srt").canonicalPath
            // As it was listed: opens.
            SubtitleBrowser.openChecked(path)!!.close()
            // The folder is swapped for a link to another place: the same path now leads elsewhere.
            val other = java.io.File(dir, "other").apply { mkdirs() }
            java.io.File(other, "a.srt").writeText("elsewhere")
            real.deleteRecursively()
            java.nio.file.Files.createSymbolicLink(real.toPath(), other.toPath())
            assertNull(SubtitleBrowser.openChecked(path))
            assertNull(SubtitleBrowser.openChecked("${dir.path}/missing.srt"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a file is checked again before it is loaded`() {
        val fs = FakeFs()
        fs.folders[root.path] = listOf(file("a.srt"), file("old.sub"), file("old.idx"), file("note.txt"))
        val path = "${root.path}/a.srt"
        fs.sizes[path] = 1_000
        fs.sizes["${root.path}/old.sub"] = 1_000
        fs.sizes["${root.path}/note.txt"] = 1_000
        val browser = browserOver(fs)
        val resolved = browser.resolveFile(path)
        assertNotNull(resolved)
        assertEquals("a.srt", resolved!!.name)
        assertEquals(1_000L, resolved.size)
        // It grew past the cap, emptied, or is not a subtitle name: no.
        fs.sizes[path] = ExternalSubtitle.MAX_BYTES + 1
        assertNull(browser.resolveFile(path))
        fs.sizes[path] = 0
        assertNull(browser.resolveFile(path))
        assertNull(browser.resolveFile("${root.path}/note.txt"))
        // A VobSub pair, and a file that is gone.
        assertNull(browser.resolveFile("${root.path}/old.sub"))
        assertNull(browser.resolveFile("${root.path}/missing.srt"))
    }

    @Test
    fun `display names are plain, bounded and never empty`() {
        assertEquals("a b.srt", SubtitleBrowser.displayName("a\u0007b.srt"))
        assertEquals("a b.srt", SubtitleBrowser.displayName("  a \t\n  b.srt  "))
        assertEquals("filesrt.srt", SubtitleBrowser.displayName("file‮srt.srt"))
        assertEquals("a�b.srt", SubtitleBrowser.displayName("a\uDC00b.srt"))
        assertEquals("فيلم.srt", SubtitleBrowser.displayName("فيلم.srt"))
        // Joiners an Arabic or Persian word needs stay; invisible marks go.
        assertEquals("a‌b", SubtitleBrowser.displayName("a‌b"))
        assertEquals("ab", SubtitleBrowser.displayName("a​b"))
        assertNull(SubtitleBrowser.displayName(""))
        assertNull(SubtitleBrowser.displayName("..."))
        assertNull(SubtitleBrowser.displayName("\u0007\u0008"))
        val cut = SubtitleBrowser.displayName("😀".repeat(200) + ".srt")!!
        assertTrue(cut.length <= SubtitleBrowser.MAX_NAME)
        assertTrue(cut.endsWith(".srt"))
        // No half pair at either cut.
        assertFalse(cut.contains('\uFFFD'))
    }

    @Test
    fun `natural order puts the smaller number first and ignores case`() {
        val sorted = listOf("ep10", "EP2", "ep1", "b", "A").sortedWith(Comparator { a, b -> SubtitleBrowser.compareNatural(a, b) })
        assertEquals(listOf("A", "b", "ep1", "EP2", "ep10"), sorted)
        assertTrue(SubtitleBrowser.compareNatural("ep2", "ep10") < 0)
        assertTrue(SubtitleBrowser.compareNatural("ep10", "ep2") > 0)
        assertEquals(0, SubtitleBrowser.compareNatural("same", "same"))
        assertTrue(SubtitleBrowser.compareNatural("a", "ab") < 0)
    }
}
