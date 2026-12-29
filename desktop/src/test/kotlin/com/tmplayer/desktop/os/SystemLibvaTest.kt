package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class SystemLibvaTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun elf(bits: Int = 2, machine: Int = 62) = ByteArray(64).also {
        it[0] = 0x7f
        it[1] = 'E'.code.toByte()
        it[2] = 'L'.code.toByte()
        it[3] = 'F'.code.toByte()
        it[4] = bits.toByte()
        it[18] = machine.toByte()
    }

    private fun dir(name: String, version: String = "2200", bytes: ByteArray = elf(), skip: String? = null): File {
        val dir = tmp.newFolder(name)
        for (lib in listOf("libva", "libva-drm", "libva-x11")) {
            if (lib == skip) continue
            val real = File(dir, "$lib.so.2.$version.0").apply { writeBytes(bytes) }
            Files.createSymbolicLink(File(dir, "$lib.so.2").toPath(), real.toPath())
        }
        return dir
    }

    @Test
    fun takesTheFirstFolderWithAllThree() {
        // libva is Linux's and load() leaves at once elsewhere. Windows has no SONAME links to follow:
        // canonicalFile keeps the link's own name there, so no version can be read.
        assumeFalse(OsInfo.isWindows)
        val partial = dir("partial", skip = "libva-x11")
        val good = dir("good")
        val found = SystemLibva.pick(listOf(File(tmp.root, "none"), partial, good, dir("later")))!!
        assertEquals(2200, found.version)
        assertEquals(
            listOf("libva.so.2", "libva-drm.so.2", "libva-x11.so.2").map { File(good, it) },
            found.files,
        )
        assertEquals(2000, SystemLibva.pick(listOf(dir("same", "2000")))!!.version)
    }

    @Test
    fun keepsOursWhenNothingFits() {
        assertNull(SystemLibva.pick(emptyList()))
        assertNull(SystemLibva.pick(listOf(dir("older", "1900"))))
        assertNull(SystemLibva.pick(listOf(dir("bit32", bytes = elf(bits = 1)))))
        assertNull(SystemLibva.pick(listOf(dir("arm", bytes = elf(machine = 183)))))
        assertNull(SystemLibva.pick(listOf(dir("garbage", bytes = "not a library".toByteArray()))))
        assertNull(SystemLibva.pick(listOf(dir("empty", bytes = ByteArray(0)))))
        assertNull(SystemLibva.pick(listOf(dir("unnamed", "x;rm"))))
        val broken = dir("broken")
        File(broken, "libva.so.2.2200.0").delete()
        assertNull(SystemLibva.pick(listOf(broken)))
    }

    @Test
    fun searchesLdLibraryPathFirstAndOnlyAbsolute() {
        val dirs = SystemLibva.searchDirs("/nix/lib::relative:/usr/lib64")
        assertEquals(File("/nix/lib"), dirs.first())
        assertEquals(File("/usr/lib64"), dirs[1])
        assertEquals(dirs.distinct(), dirs)
        assertEquals(File("/usr/lib64"), SystemLibva.searchDirs(null).first())
    }
}
