package com.tmplayer.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/** A desktop with no fonts of its own still draws every script a title may be written in. */
class FallbackFontsTest {

    /** One letter of each script. */
    private val letters = mapOf(
        "Chinese" to "中", "Japanese" to "あ", "Korean" to "한", "Devanagari" to "क", "Bengali" to "ক",
        "Malayalam" to "ക", "Arabic" to "ع", "Persian" to "پ", "Tamil" to "க", "Telugu" to "క",
        "Kannada" to "ಕ", "Gujarati" to "ક", "Gurmukhi" to "ਕ", "Oriya" to "କ", "Sinhala" to "ක",
        "Thai" to "ก", "Lao" to "ກ", "Khmer" to "ក", "Myanmar" to "က", "Hebrew" to "א",
        "Armenian" to "Ա", "Georgian" to "ა", "Ethiopic" to "አ",
    )

    @Test
    fun `some registered face has a letter of every script`() {
        val faces = FallbackFonts.ensureFacesLoaded().filterValues { it.isNotEmpty() }.keys
            .mapNotNull(FallbackFonts::skiaFace)
        val missing = letters.filterValues { letter -> faces.none { it.getUTF32Glyph(letter.codePointAt(0)).toInt() != 0 } }
        assertEquals(emptySet<String>(), missing.keys)
    }

    @Test
    fun `every script face is registered`() {
        val registered = FallbackFonts.inOrder("NotoSansSC").size
        val perScript = FallbackFonts.SCRIPTS.count { FallbackFonts.ensureFacesLoaded().getValue(it).size == 1 }
        assertEquals(FallbackFonts.SCRIPTS.size, perScript)
        // Four weights of each subset, one of each whole file.
        assertEquals(8 * 4 + FallbackFonts.SCRIPTS.size, registered)
    }
}
