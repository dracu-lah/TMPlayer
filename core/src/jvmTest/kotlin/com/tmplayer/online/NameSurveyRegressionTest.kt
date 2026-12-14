package com.tmplayer.online

import com.tmplayer.data.MediaName
import com.tmplayer.data.MediaText
import com.tmplayer.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Deterministic matcher regression suite for W3.1 (`T1.3`, `T1.4`, `T1.5`, `T1.10`, `T1.14`, `T1.16`)
 * plus an automated sweep over the 33,909-row `private/name-survey/` dump when present locally.
 */
class NameSurveyRegressionTest {

    private fun locateSurveyFile(): File? {
        val start = File(System.getProperty("user.dir") ?: ".").canonicalFile
        return generateSequence(start) { it.parentFile }
            .map { File(it, "private/name-survey/dump-2026-11-19-all/dump/names.jsonl") }
            .firstOrNull { it.isFile }
    }

    @Test
    fun `all 33909 name survey rows parse and build queries cleanly within budget`() {
        val survey = locateSurveyFile()
        assumeTrue("local private/name-survey corpus not present on remote CI", survey != null)
        val file = survey ?: return
        val started = System.nanoTime()
        var rows = 0
        var queries = 0
        var series = 0
        var dated = 0
        val maxYear = 2028
        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                rows++
                val json = JSONObject(line)
                val fileName = json.optString("fileName")
                val caption = json.optString("caption")
                val parsed = MediaName.parse(fileName, caption.ifBlank { null }, maxYear = maxYear)
                parsed.year?.let { y ->
                    assertTrue("out-of-range year $y for $fileName", y in 1900..maxYear)
                    dated++
                }
                parsed.episode?.let { ep ->
                    assertTrue("out-of-range episode $ep for $fileName", ep in 0..9_999)
                }
                if (parsed.isSeries) series++
                MediaName.spellingKey(parsed.title)
                MetaMatch.foldInitials(parsed.title)
                val genericWithoutCaption = fileName.isNotBlank() && MediaText.isGenericName(fileName) && caption.isBlank()
                val query = MetaQuery.of(fileName, caption.ifBlank { null })?.takeUnless { genericWithoutCaption }
                if (query != null) {
                    queries++
                    assertTrue("blank query title for $fileName", query.title.isNotBlank())
                }
            }
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(33_909, rows)
        assertTrue("expected substantial query yield, got $queries", queries >= 15_000)
        assertTrue("expected series rows, got $series", series >= 3_000)
        assertTrue("expected dated rows, got $dated", dated >= 8_000)
        assertTrue("33,909-row sweep took ${elapsedMs}ms", elapsedMs < 20_000)
    }

    @Test
    fun `deterministic matcher upgrades hold with false positive guards`() {
        assertTrue(MetaMatch.VERSION >= 8)

        // T1.3: dotted acronyms vs undotted titles, and short/camera exclusions.
        assertEquals("A.R.M", MetaQuery.of("A.R.M.2024")?.title)
        assertNull(MetaQuery.of("A.B.mp4"))
        assertNull(MetaQuery.of("I.M.G.mp4"))
        assertTrue(MetaMatch.accepts("A.R.M", 2024, listOf("ARM"), 2024))
        assertTrue(MetaMatch.accepts("S.W.A.T", null, listOf("SWAT"), 2017, show = true))
        assertTrue(MetaMatch.accepts("M.A.S.H", 1970, listOf("M*A*S*H"), 1970))
        assertFalse(MetaMatch.accepts("A B", null, listOf("AB"), null))

        // T1.4: head before colon/dash when backed by year or show code, never on short generic collisions.
        assertTrue(MetaMatch.accepts("Bouma", 2025, listOf("Bouma: The Beginning"), 2025))
        assertTrue(MetaMatch.accepts("Bouma", null, listOf("Bouma: The Beginning"), 2025, show = true))
        assertFalse(MetaMatch.accepts("Bouma", null, listOf("Bouma: The Beginning"), 2025, show = false))
        assertFalse(MetaMatch.accepts("Star", 1977, listOf("Star: Wars"), 1977))

        // T1.5: spellingKey and Sorensen-Dice >= 0.88 only when backed.
        assertTrue(MetaMatch.accepts("Manjumel Boys", 2024, listOf("Manjummel Boys"), 2024))
        assertFalse(MetaMatch.accepts("Manjumel Boys", null, listOf("Manjummel Boys"), 2024))
        assertTrue(MetaMatch.accepts("Manjumel Boys", null, listOf("Manjummel Boys"), 2024, runtimeBacked = true))
        assertFalse(MetaMatch.accepts("Bad", 2020, listOf("Pad"), 2020))
        assertFalse(MetaMatch.accepts("Ponniyin Selvan 1", 2022, listOf("Ponniyin Selvan 2"), 2023))

        // T1.10: 4-digit Episode/Ep without misparsing years.
        val longEp = MediaName.parse("Harbour.Chronicles.Episode.1045.1080p.mkv", maxYear = 2027)
        assertEquals(1045, longEp.episode)
        assertNull(longEp.year)
        val epYearNumber = MediaName.parse("Harbour.Chronicles.Ep.2026.720p.mkv", maxYear = 2027)
        assertEquals(2026, epYearNumber.episode)
        assertNull(epYearNumber.year)
        assertNull(MediaName.parse("Lecture 1050.mp4", maxYear = 2027).episode)

        // T1.14 and T1.16 helpers.
        assertTrue(MetaMatch.matchesAlias("Goblin", null, "Goblin", 2016, show = true))
        assertFalse(MetaMatch.matchesAlias("Goblin", 2022, "Goblin", 2016, show = false))
        assertNotNull(MetaMatch.withLanguageName("Bigg Boss", "ta"))
        assertNull(MetaMatch.withLanguageName("Bigg Boss Tamil", "ta"))

        // T1.8, T1.9a, T1.11, T1.12, T1.28 regressions.
        assertEquals(9, MediaName.parse("The Pitt (2025) S01 EP(09).mkv").episode)
        assertEquals(6, MediaName.parse("Show S01 EP(0106).mkv").lastEpisode)
        assertNull(MediaName.parse("Show EP(2024).mkv").lastEpisode)
        assertEquals("Iraivan", MediaName.parse("[MM] Iraivan 2023 2023.mkv").title)
        assertEquals("Godzilla Minus One", MediaName.parse("Godzilla_Minus_One_A_K_A_Gojira_1_0_2023.mkv").title)
        assertTrue(MetaMatch.accepts("Rocky 2", 1979, listOf("Rocky II"), 1979))
        assertTrue(MetaMatch.accepts("Oceans 11", 2001, listOf("Ocean's Eleven"), 2001))
        assertEquals("Unidentified", MediaName.tileTitle("Unidentified (2006).mkv"))
    }
}
