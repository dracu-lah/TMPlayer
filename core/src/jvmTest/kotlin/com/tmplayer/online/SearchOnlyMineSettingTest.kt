package com.tmplayer.online

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Search only my chats" (issue 44, DSC-0): on by default. An off stands only beside the mark that
 * says it was chosen, since every save before wrote "false" whether anyone chose it or not.
 */
class SearchOnlyMineSettingTest {

    private fun inFile(text: String?, check: (File) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory("tm-only-mine").toFile()
        val file = File(dir, "metadata.properties")
        text?.let(file::writeText)
        try {
            check(file)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun read(file: File) = MetadataStore(file).now.searchOnlyMine

    @Test
    fun `a new install is on`() {
        assertTrue(MetaSettings().searchOnlyMine)
        inFile(null) { assertTrue(read(it)) }
    }

    @Test
    fun `an old false without the mark is on, and stays on after the next save`() = inFile("enabled=true\nsearch_only_mine=false\n") { file ->
        assertTrue(read(file))
        MetadataStore(file).update { it.copy(skipTimes = false) }
        assertTrue(read(file))
    }

    @Test
    fun `a chosen false is kept`() = inFile(null) { file ->
        MetadataStore(file).update { it.copy(searchOnlyMine = false) }
        assertFalse(read(file))
        MetadataStore(file).update { it.copy(skipTimes = false) }
        assertFalse(read(file))
    }

    @Test
    fun `a chosen true is on, and so is an old true`() {
        inFile(null) { file ->
            MetadataStore(file).update { it.copy(searchOnlyMine = false) }
            MetadataStore(file).update { it.copy(searchOnlyMine = true) }
            assertTrue(read(file))
        }
        inFile("search_only_mine=true\n") { assertTrue(read(it)) }
    }

    @Test
    fun `garbage in the value or the mark reads as on`() {
        val bad = listOf("", "fals", "FALSE", "0", "no", "\u0000", "false ".repeat(10_000).trim(), "\uD83D")
        for (value in bad) {
            inFile("search_only_mine=$value\nsearch_only_mine_chosen=true\n") { assertTrue("value '${value.take(8)}'", read(it)) }
            inFile("search_only_mine=false\nsearch_only_mine_chosen=$value\n") { assertTrue("mark '${value.take(8)}'", read(it)) }
        }
        inFile(null) { file ->
            file.writeBytes(byteArrayOf(0, -1, 0x7f, 10, 61, 61))
            assertTrue(read(file))
        }
    }
}
