package com.tmplayer.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class ShorterFactsTest {

    @Test
    fun `the size goes whole before the parts and the year`() {
        assertEquals(
            listOf("2026  \u00b7  2 parts", "2 parts"),
            shorterFacts("2026  \u00b7  2 parts \u00b7 8.1 GB", listOf("8.1 GB", "1h 2m", "2026")),
        )
    }

    @Test
    fun `the last fact stays, and garbage gives nothing`() {
        assertEquals(emptyList<String>(), shorterFacts("8.1 GB", listOf("8.1 GB")))
        assertEquals(emptyList<String>(), shorterFacts("", listOf("", "x")))
        assertEquals(emptyList<String>(), shorterFacts("\u00b7\u00b7\u00b7", listOf("x")))
    }
}
