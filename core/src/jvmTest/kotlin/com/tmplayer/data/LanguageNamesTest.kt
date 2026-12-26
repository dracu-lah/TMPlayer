package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `resources/names/languages.tsv`: invented names in the shapes people post, in 35 languages, with
 * cut names and numbered anime. Every row is read the way a chat's listing reads it (the caption
 * mends a cut name, then both are parsed) and compared on title, year, season, episode and part.
 *
 * `languages-failing.txt` is the list of rows the parser does not read yet. The test fails both ways:
 * a row that newly fails, and a listed row that now reads right and was not taken off the list. So a
 * fix shrinks the file and nothing joins it without somebody writing it there.
 */
class LanguageNamesTest {

    private fun unescaped(text: String): String =
        Regex("""\\u([0-9a-fA-F]{4})""").replace(text) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace("\\n", "\n")

    private fun resource(name: String): List<String> =
        (javaClass.getResourceAsStream("/names/$name") ?: fail("names/$name is missing from the test resources"))
            .bufferedReader(Charsets.UTF_8).readLines()

    private fun describe(title: String, year: String, season: String, episode: String, part: String) =
        "\"$title\" year=$year season=$season episode=$episode part=$part"

    /** The key of each failing row (name and caption as written) to "expected / got". */
    private fun failing(): Map<String, String> {
        val rows = resource("languages.tsv").filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("name\t") }
        assertTrue(rows.size >= 380, "only ${rows.size} rows: is the file being read?")
        val out = LinkedHashMap<String, String>()
        for (row in rows) {
            val cells = row.split('\t') + List(9) { "" }
            val name = unescaped(cells[0])
            val caption = unescaped(cells[1]).takeIf { it.isNotEmpty() }
            // As MediaItem asks: a name a camera or a phone made up gives way to the caption's first line.
            val whole = MediaText.archiveName(name, caption)
            val asked = if (MediaText.isGenericName(whole)) MediaText.displayTitle(whole, caption, whole) else whole
            val parsed = MediaName.parse(asked, caption, maxYear = 2027)
            val got = describe(
                parsed.title,
                parsed.year?.toString().orEmpty(),
                parsed.season?.toString().orEmpty(),
                parsed.episode?.toString().orEmpty(),
                parsed.part?.toString().orEmpty(),
            )
            val expected = describe(unescaped(cells[3]), cells[4], cells[5], cells[6], cells[8])
            if (got != expected) out[cells[0] + "\t" + cells[1]] = "expected $expected\n    got      $got"
        }
        return out
    }

    @Test
    fun `only the rows listed as failing read differently`() {
        val failing = failing()
        val listed = resource("languages-failing.txt").filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(listed.size, listed.toSet().size, "a row is listed twice in languages-failing.txt")
        val new = failing.filterKeys { it !in listed }
        val fixed = listed.filter { it !in failing }
        if (new.isNotEmpty() || fixed.isNotEmpty()) {
            fail(
                "${new.size} rows read wrong and are not listed:\n" +
                    new.entries.joinToString("\n") { "  ${it.key}\n    ${it.value}" } +
                    "\n${fixed.size} listed rows read right now, take them out of languages-failing.txt:\n" +
                    fixed.joinToString("\n") { "  $it" },
            )
        }
    }
}
