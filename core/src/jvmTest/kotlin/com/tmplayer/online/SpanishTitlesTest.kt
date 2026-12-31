package com.tmplayer.online

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Spain's or Latin America's Spanish for titles, overviews and posters ([SpanishTitles]). */
class SpanishTitlesTest {

    private val dir: File = Files.createTempDirectory("tm-spanish").toFile()

    @AfterTest
    fun tearDown() {
        val _ = dir.deleteRecursively()
    }

    private fun online(ui: String = "es-419", device: String = "es-ES", file: String = "metadata.properties") = OnlineMetadata(
        buildKey = "k",
        store = MetadataStore(File(dir, file)),
        cache = MetadataCache(File(dir, "cache")),
        appVersion = "test",
        language = { ui },
        deviceTag = { device },
    )

    @Test
    fun automaticFollowsTheDeviceRegion() {
        assertEquals("es-ES", online(device = "es-ES").tmdbLanguage())
        assertEquals("es-ES", online(device = "ca-ES").tmdbLanguage())
        assertEquals("es-MX", online(device = "es-MX").tmdbLanguage())
        assertEquals("es-MX", online(device = "es-419").tmdbLanguage())
        assertEquals("es-MX", online(device = "es").tmdbLanguage())
        assertEquals("es-MX", online(device = "").tmdbLanguage())
    }

    @Test
    fun aChoiceByHandBeatsTheRegion() {
        val inSpain = online(device = "es-ES")
        inSpain.setSpanishTitles(SpanishTitles.LatinAmerica)
        assertEquals("es-MX", inSpain.tmdbLanguage())
        val inMexico = online(device = "es-MX")
        inMexico.setSpanishTitles(SpanishTitles.Spain)
        assertEquals("es-ES", inMexico.tmdbLanguage())
    }

    @Test
    fun otherLanguagesAreUntouched() {
        for ((ui, asked) in listOf("en" to "en-US", "de" to "de", "pt-BR" to "pt-BR", "ca" to "ca")) {
            val app = online(ui = ui)
            app.setSpanishTitles(SpanishTitles.Spain)
            assertEquals(asked, app.tmdbLanguage(), ui)
        }
    }

    @Test
    fun theChoiceIsKeptAndGarbageIsAutomatic() {
        online().setSpanishTitles(SpanishTitles.Spain)
        assertEquals(SpanishTitles.Spain, MetadataStore(File(dir, "metadata.properties")).now.spanishTitles)
        for (garbage in listOf("", "SPAIN", "es-ES", "x".repeat(10_000))) {
            File(dir, "bad.properties").writeText("spanish_titles=$garbage\n")
            assertEquals(SpanishTitles.Automatic, MetadataStore(File(dir, "bad.properties")).now.spanishTitles)
        }
    }

    @Test
    fun aChangeAsksUnderAnotherKeyAndMovesTheEpoch() {
        val app = online()
        val query = MetaQuery(title = "Big Buck Bunny", year = 2008)
        val spain = query.cacheKey(app.tmdbLanguage())
        val epoch = app.epoch.value.value
        app.setSpanishTitles(SpanishTitles.LatinAmerica)
        assertNotEquals(spain, query.cacheKey(app.tmdbLanguage()))
        assertNotEquals(epoch, app.epoch.value.value)
    }

    @Test
    fun thePosterAndLogoOfTheAskedCountryWin() {
        fun art(path: String, country: String?, votes: Int) = MetaPoster(path, "es", 0.667, 1000, 8.0, votes, country)
        val both = listOf(art("/mx.jpg", "MX", 50), art("/es.jpg", "ES", 5))
        assertEquals("/es.jpg", MetaRules.poster(both, "es-ES", "en")?.path)
        assertEquals("/mx.jpg", MetaRules.poster(both, "es-MX", "en")?.path)
        // Another Latin American country's stands in before Spain's; a list with no countries is as before.
        assertEquals("/ar.jpg", MetaRules.poster(listOf(art("/es.jpg", "ES", 50), art("/ar.jpg", "AR", 5)), "es-MX", "en")?.path)
        assertEquals("/a.jpg", MetaRules.poster(listOf(art("/a.jpg", null, 50), art("/b.jpg", null, 5)), "es-ES", "en")?.path)
        // Spain's Spanish still beats English for a Latin American viewer.
        val english = MetaPoster("/en.jpg", "en", 0.667, 1000, 8.0, 90, "US")
        assertEquals("/es.jpg", MetaRules.poster(listOf(english, art("/es.jpg", "ES", 1)), "es-MX", "en")?.path)
        fun logo(path: String, country: String, votes: Int) = MetaPoster(path, "es", 3.0, 1000, 8.0, votes, country)
        assertEquals("/es.png", MetaRules.logo(listOf(logo("/mx.png", "MX", 50), logo("/es.png", "ES", 5)), "es-ES")?.path)
        assertNull(MetaRules.logo(emptyList(), "es-ES"))
    }
}
