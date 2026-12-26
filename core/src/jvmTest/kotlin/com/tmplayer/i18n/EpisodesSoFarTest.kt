package com.tmplayer.i18n

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "37+ episodes" says its number in every language. */
class EpisodesSoFarTest {

    private val dir = File("src/commonMain/resources/i18n")

    @Test
    fun `every locale renders the floor with the number in it`() {
        try {
            val tags = dir.listFiles { f -> f.extension == "json" }.orEmpty().map { it.nameWithoutExtension }
            assertTrue(tags.size >= 22)
            for (tag in tags) {
                Translator.use(tag)
                for (count in listOf(1, 2, 5, 37, 1204)) {
                    val text = Translator.messages.seriesEpisodesSoFar(count)
                    assertTrue("$tag $count: $text", text.isNotBlank() && '#' !in text && '{' !in text)
                    // Arabic writes one and two as words.
                    if (tag == "ar" && count <= 2) continue
                    val digits = text.filter { it.isDigit() }.map { Character.getNumericValue(it) }.joinToString("")
                    assertTrue("$tag $count: $text", digits == count.toString())
                }
            }
        } finally {
            Translator.use(Languages.ENGLISH)
        }
    }
}
