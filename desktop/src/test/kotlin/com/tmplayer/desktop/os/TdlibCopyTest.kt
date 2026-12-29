package com.tmplayer.desktop.os

import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32
import org.junit.After
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class TdlibCopyTest {
    private val root = Files.createTempDirectory("tdlib-copy-test").toFile()

    @After
    fun tidy() {
        root.deleteRecursively()
    }

    private val name = TdlibCopy.names().last()

    private fun source(text: String, name: String = this.name): TdlibCopy.Source {
        val bytes = text.toByteArray()
        val crc = CRC32().apply { update(bytes) }.value
        return TdlibCopy.Source(name, bytes.size.toLong(), crc) { bytes.inputStream() }
    }

    @Test
    fun `one copy is kept and a spoilt one is written again`() {
        val set = listOf(source("library one"))
        val first = TdlibCopy.keep(root, set).single()
        val written = first.lastModified()
        assertEquals(first, TdlibCopy.keep(root, set).single())
        assertEquals(written, first.lastModified())
        first.writeText("library onE")
        assertEquals("library one", TdlibCopy.keep(root, set).single().readText())
        assertEquals(listOf(name), first.parentFile.list()!!.toList())
    }

    @Test
    fun `two starts at once both get a whole copy`() {
        val set = listOf(source("x".repeat(2_000_000)))
        val failures = mutableListOf<Throwable>()
        val threads = List(4) {
            Thread { runCatching { TdlibCopy.keep(root, set) }.onFailure { synchronized(failures) { failures += it } } }
        }
        threads.forEach(Thread::start)
        threads.forEach(Thread::join)
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(2_000_000, TdlibCopy.keep(root, set).single().length())
    }

    @Test
    fun `only old temporary copies that hold our own bytes are removed`() {
        val prefix = "${OsInfo.osTag}-${OsInfo.archTag}"
        val set = listOf(source("ours"))
        fun folder(folderName: String, vararg files: Pair<String, String>, ageDays: Long = 3): File {
            val dir = File(root, folderName).apply { mkdirs() }
            files.forEach { File(dir, it.first).writeText(it.second) }
            dir.setLastModified(System.currentTimeMillis() - ageDays * 24 * 60 * 60 * 1000)
            return dir
        }
        val ours = folder("${prefix}123", name to "ours")
        val kept = listOf(
            folder("${prefix}124", name to "another library"),
            folder("${prefix}125", name to "ours", "notes.txt" to "mine"),
            folder("${prefix}126", name to "ours", ageDays = 0),
            folder("${prefix}-mine", name to "ours"),
            folder("photos127", name to "ours"),
            folder("${prefix}128"),
        )
        TdlibCopy.clean(root, set)
        assertFalse(ours.exists())
        kept.forEach { assertTrue(it.name, it.exists()) }
    }

    @Test
    fun `an earlier version's folder goes and the current one and strangers stay`() {
        val old = TdlibCopy.keep(root, listOf(source("old"))).single().parentFile
        val current = TdlibCopy.keep(root, listOf(source("new"))).single().parentFile
        val stranger = File(root, "something").apply { mkdirs() }
        TdlibCopy.dropOtherVersions(root, current)
        assertFalse(old.exists())
        assertTrue(current.exists())
        assertTrue(stranger.exists())
    }
}
