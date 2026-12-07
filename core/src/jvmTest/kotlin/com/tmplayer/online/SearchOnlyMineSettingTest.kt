package com.tmplayer.online

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Search only my chats" (issue 44): off by default, kept on disk, and any stored garbage reads as off. */
class SearchOnlyMineSettingTest {

    @Test
    fun `it is off by default and kept on disk`() {
        assertFalse(MetaSettings().searchOnlyMine)
        val dir = kotlin.io.path.createTempDirectory("tm-only-mine").toFile()
        val file = File(dir, "metadata.properties")
        // A file from before the setting reads as off, so nobody who did not choose it sees a change.
        file.writeText("enabled=true\nskip_times=false\n")
        assertFalse(MetadataStore(file).now.searchOnlyMine)
        MetadataStore(file).update { it.copy(searchOnlyMine = true) }
        assertTrue(MetadataStore(file).now.searchOnlyMine)
        MetadataStore(file).update { it.copy(searchOnlyMine = false) }
        assertFalse(MetadataStore(file).now.searchOnlyMine)
        dir.deleteRecursively()
    }

    @Test
    fun `a stored value that is cut short, the wrong kind or huge reads as off`() {
        val dir = kotlin.io.path.createTempDirectory("tm-only-mine-garbage").toFile()
        val file = File(dir, "metadata.properties")
        for (bad in listOf("", "tru", "TRUE", "1", "yes", "\u0000", "true ".repeat(10_000).trim(), "\uD83D")) {
            file.writeText("search_only_mine=$bad\n")
            assertFalse("read '${bad.take(8)}' as off", MetadataStore(file).now.searchOnlyMine)
        }
        file.writeBytes(byteArrayOf(0, -1, 0x7f, 10, 61, 61))
        assertFalse(MetadataStore(file).now.searchOnlyMine)
        file.writeText("search_only_mine=true")
        assertTrue(MetadataStore(file).now.searchOnlyMine)
        dir.deleteRecursively()
    }
}
