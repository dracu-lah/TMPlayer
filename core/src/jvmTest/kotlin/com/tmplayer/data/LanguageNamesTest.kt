package com.tmplayer.data

import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaMatch
import com.tmplayer.online.MetaQuery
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
    fun `an ordinary title that holds a word of the tables stays whole`() {
        val titles = resource("ordinary-titles.tsv").filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(titles.size >= 60, "only ${titles.size} titles: is the file being read?")
        val wrong = titles.mapNotNull { title ->
            val parsed = MediaName.parse("$title.mkv", maxYear = 2027)
            val whole = parsed.title == title && parsed.year == null && parsed.season == null && parsed.episode == null && parsed.part == null
            if (whole) null else "$title -> ${parsed.title} season=${parsed.season} episode=${parsed.episode} part=${parsed.part}"
        }
        assertTrue(wrong.isEmpty(), "${wrong.size} titles cut:\n" + wrong.joinToString("\n"))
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

/** Titles that differ in a vowel sign or a kana mark are two titles, and answers kept before are still found. */
class VowelSignTest {
    @Test
    fun `a show already filed keeps the title it was filed by`() {
        // "Dublado" is read off a new name's title, but this one already stood as a show with it.
        val filed = MediaName.parse("Farol Dublado S01E02.mkv")
        assertEquals("Farol Dublado", filed.title)
        assertEquals("Farol", filed.altTitle)
        assertEquals(2, filed.episode)
        // No episode before the newer rules: nothing was kept under it, so it takes the clean one.
        assertEquals("Haus am Fluss", MediaName.parse("Haus am Fluss Staffel 2 Folge 5.mkv").title)
    }

    @Test
    fun `the cases of the review read right`() {
        val named = MediaName.parse("Harbour.Notes.S02E05.mkv", "Harbour.Notes.S02E05.mkv\nTitle: Pilot Light")
        assertEquals("Harbour Notes", named.title)
        assertEquals(5, named.episode)
        assertEquals("Serie Noire", MediaName.parse("Serie Noire S01E02.mkv").title)
        assertEquals("항구 | 바다", MediaName.parse("항구 | 바다 (2020).mkv").title)
    }

    @Test
    fun `a vowel sign or a kana mark makes another title`() {
        for ((a, b) in listOf("राज" to "राजा", "രാമൻ" to "രാമൻമാർ", "バス" to "ハス", "ดา" to "ดู")) {
            assertTrue(MetaMatch.normalise(a) != MetaMatch.normalise(b), "$a and $b read as one")
        }
        assertEquals(MetaMatch.normalise("Amelie"), MetaMatch.normalise("Amélie"))
        assertEquals(MetaMatch.normalise("ज़मीन"), MetaMatch.normalise("जमीन"))
    }

    @Test
    fun `the key kept while marks were dropped is still asked for`() {
        val hindi = MetaQuery(kind = MetaKind.entries.first(), title = "राजा", year = 2020)
        val old = hindi.keyDroppingMarks("en")
        assertTrue(old != null && old != hindi.cacheKey("en") && "|रज|" in old, "old key $old")
        assertEquals(null, hindi.copy(title = "Harbour Notes").keyDroppingMarks("en"))
    }

    @Test
    fun `both names of an AKA and of a double title are kept`() {
        val aka = MediaName.parse("Harbour AKA Night Port (2016) 720p.mkv")
        assertEquals("Harbour", aka.title)
        assertEquals("Night Port", aka.altTitle)
        val both = MediaName.parse("Harbour Light (बंदरगाह) 2021.mkv")
        assertEquals("Harbour Light", both.title)
        assertEquals("बंदरगाह", both.altTitle)
    }
}
