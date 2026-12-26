package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Test

/** A title that is a season's own name is that season; anything doubtful is no season. */
class SeasonNamesTest {

    private val clannad = mapOf(1 to "Clannad", 2 to "Clannad: After Story")
    private val show = listOf("Clannad")

    private fun of(title: String, names: List<String> = show, seasons: Map<Int, String> = clannad) =
        SeasonNames.seasonOf(title, names, seasons)

    @Test
    fun `the season's own name, with or without the show's before it`() {
        assertEquals(2, of("Clannad after story"))
        assertEquals(2, of("CLANNAD ~AFTER STORY~"))
        val harbour = mapOf(1 to "Season 1", 2 to "New Tides")
        assertEquals(2, of("Harbour Notes New Tides", listOf("Harbour Notes"), harbour))
        assertEquals(2, of("New Tides", listOf("Harbour Notes"), harbour))
    }

    @Test
    fun `the show's name, part of a season's and another show are no season`() {
        assertEquals(null, of("Clannad"))
        assertEquals(null, of("Clannad after"))
        assertEquals(null, of("Clannad after story extra"))
        val ben = (1..4).associateWith { "Season $it" }
        assertEquals(null, of("Ben 10 Alien Force", listOf("Ben 10"), ben))
    }

    @Test
    fun `a season that only counts names nothing`() {
        val counted = listOf(
            "Season 2", "Series 2", "Part 2", "Cour 2", "Part II", "Book Two", "2nd Season", "Second Season", "The Final Season",
            "2", "2009", "Staffel 2", "Saison 2", "Temporada 2", "Сезон 2", "الموسم 2", "सीज़न 2", "시즌 2", "シーズン2", "第2季", "第二季", "Harbour Notes 2",
        )
        for (name in counted) {
            val seasons = mapOf(1 to "Harbour Notes", 2 to name)
            val names = listOf("Harbour Notes")
            assertEquals(name, null, of(name, names, seasons))
            assertEquals("Harbour Notes $name", null, of("Harbour Notes $name", names, seasons))
        }
    }

    @Test
    fun `two seasons of one name, specials, and hostile titles are no season`() {
        assertEquals(null, of("New Tides", seasons = mapOf(2 to "New Tides", 3 to "New Tides")))
        assertEquals(null, of("New Tides", seasons = mapOf(0 to "New Tides")))
        assertEquals(null, of("New Tides", seasons = mapOf(0 to "New Tides", 2 to "New Tides")))
        assertEquals(null, of("New Tides", seasons = mapOf(999 to "New Tides")))
        assertEquals(null, of(""))
        assertEquals(null, of("x".repeat(10_000), seasons = mapOf(2 to "x".repeat(10_000))))
        assertEquals(null, of("~!?-.", seasons = mapOf(2 to "~!?-.")))
        assertEquals(null, of("Clannad after story", seasons = emptyMap()))
    }
}
