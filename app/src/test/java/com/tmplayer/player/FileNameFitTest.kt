package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The file name of the failure page: break opportunities at separators, the middle dropped when too long. */
class FileNameFitTest {

    private val zws = "​"

    @Test
    fun `a break is allowed after each separator and nowhere else`() {
        assertEquals("The_${zws}Substitute_${zws}S01E02.${zws}mkv", FileNameFit.breakable("The_Substitute_S01E02.mkv"))
        assertEquals("a-${zws}b", FileNameFit.breakable("a-b"))
    }

    @Test
    fun `no break after a trailing or doubled separator`() {
        assertEquals("a_", FileNameFit.breakable("a_"))
        assertEquals("a__${zws}b", FileNameFit.breakable("a__b"))
        assertEquals("", FileNameFit.breakable(""))
    }

    @Test
    fun `a name that fits is only made breakable`() {
        assertEquals(FileNameFit.breakable("clip_720p.mkv"), FileNameFit.fit("clip_720p.mkv") { true }.toString())
    }

    @Test
    fun `a name too long loses its middle and keeps the start and the extension`() {
        val name = "The_Substitute_S01E02_1080p_AMZN_WEB_DL_MULTi_DDP2_0_H_264_JeRi.mkv"
        // Fits when at most 30 real characters are drawn.
        val fits = { text: CharSequence -> text.toString().replace(zws, "").length <= 30 }
        val shown = FileNameFit.fit(name, fits).toString().replace(zws, "")
        assertTrue(shown.length <= 30)
        assertTrue(shown.startsWith("The_"))
        assertTrue(shown.endsWith(".mkv"))
        assertTrue(shown.contains("…"))
        // The most that fits is kept, not an arbitrary cut.
        assertTrue("kept ${shown.length}", shown.length >= 28)
    }

    @Test
    fun `garbage names do not crash`() {
        for (name in listOf("", ".", "....", "_", "a", "​​", "x".repeat(5000), "no extension at all and many spaces " + "w ".repeat(300))) {
            val shown = FileNameFit.fit(name) { it.length <= 20 }
            assertFalse(shown.isEmpty() && name.isNotEmpty())
        }
    }
}
