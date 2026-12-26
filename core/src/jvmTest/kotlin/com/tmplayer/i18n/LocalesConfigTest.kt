package com.tmplayer.i18n

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Android's per-app language list offers exactly the languages the app ships. */
class LocalesConfigTest {

    @Test
    fun `locales_config lists every shipped language in order`() {
        val xml = File("../app/src/main/res/xml/locales_config.xml").readText()
        val listed = Regex("""<locale android:name="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(Languages.tags, listed)
    }

    /** Without its filter a language's library words (Material, Media3, Cast) stay English. */
    @Test
    fun `the APK keeps the library words of every shipped language`() {
        val gradle = File("../app/build.gradle.kts").readText()
        val filter = gradle.substringAfter("androidResources.localeFilters += listOf(").substringBefore(")")
        val kept = Regex(""""([^"]+)"""").findAll(filter).map { it.groupValues[1] }.toSet()
        assertEquals(emptyList<String>(), Languages.tags.filter { qualifier(it) !in kept })
    }

    /** The widget picker reads a resource, which the app's catalogs cannot supply. */
    @Test
    fun `every shipped language has the widget's description`() {
        val missing = (Languages.tags - "en").filterNot { tag ->
            // One Spanish and one Portuguese serve every region of each.
            val folder = if (tag == "es-419" || tag == "pt-BR") tag.substringBefore('-') else qualifier(tag)
            val file = File("../app/src/main/res/values-$folder/strings.xml")
            file.exists() && "name=\"widget_description\"" in file.readText()
        }
        assertEquals(emptyList<String>(), missing)
    }

    /** A language tag as Android names a resource folder. */
    private fun qualifier(tag: String): String = when {
        tag == "id" -> "in"
        tag == "es-419" -> "b+es+419"
        '-' in tag -> tag.replace("-", "-r")
        else -> tag
    }
}
