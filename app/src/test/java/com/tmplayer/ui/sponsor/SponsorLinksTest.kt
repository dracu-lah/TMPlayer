package com.tmplayer.ui.sponsor

import com.tmplayer.data.SponsorPrompt
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.about.About
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.about.SponsorWays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Google Play build links nowhere and sells nothing: with the links gate off there is no UPI
 * link, no Buy Me a Coffee page and no support page, there is no sheet way at all, and the phone's
 * code reaches UPI and Buy Me a Coffee only behind `BuildConfig.SUPPORT_ENABLED`, which is false in
 * that build (so its compiler and R8 drop the branch).
 */
class SponsorLinksTest {

    private val s = Translator.english()

    private val banned = listOf("upi", "buymeacoffee", "tmplayer.org/support", About.UPI_ID)

    private fun assertClean(text: String?) {
        if (text == null) return
        for (word in banned) assertFalse("$word in $text", text.contains(word, ignoreCase = true))
    }

    @Test
    fun playLinksNowhere() {
        for (notch in SponsorPrompt.NOTCHES) assertNull(SponsorLinks.upi(links = false, amount = notch))
        assertNull(SponsorLinks.coffee(links = false))
        assertNull(SponsorLinks.github(links = false))
    }

    @Test
    fun playHasNoWayAtAll() {
        for (india in listOf(true, false)) assertNull(SponsorWays.of(links = false, india = india, s = s))
    }

    @Test
    fun theOtherBuildsFillTheAmountInAndOfferTheCoffeePage() {
        val link = SponsorLinks.upi(links = true, amount = 99)
        assertTrue("$link", link!!.startsWith("upi://pay?"))
        assertTrue(link.contains("am=99.00"))
        assertTrue(link.contains("cu=INR"))
        assertNull("nothing to pay at 0", SponsorLinks.upi(links = true, amount = 0))
        assertEquals(About.COFFEE, SponsorLinks.coffee(links = true))
        assertEquals(About.SPONSORS, SponsorLinks.github(links = true))
        assertTrue(SponsorWays.of(links = true, india = true, s = s) is SponsorWay.Upi)
        assertEquals(SponsorWay.Coffee(SponsorWays.dollars(s)), SponsorWays.of(links = true, india = false, s = s))
    }

    @Test
    fun thePhonesSponsorCodeLinksOutOnlyBehindTheBuildsSwitch() {
        // Every call that opens UPI, the Buy Me a Coffee page or the old window with its codes, in the
        // sponsor flow's own folder, sits under `BuildConfig.SUPPORT_ENABLED` a few lines above it.
        val folder = File("src/main/java/com/tmplayer/ui/sponsor")
        assertTrue("found the sponsor sources", folder.isDirectory)
        val linkOuts = listOf("SponsorLinks.upi(", "SponsorLinks.coffee(", "SponsorLinks.github(", "ui.settings.SupportDialog(", "About.UPI_LINK", "About.COFFEE")
        var calls = 0
        folder.walk().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (line.trimStart().startsWith("*") || line.trimStart().startsWith("//")) return@forEachIndexed
                if (line.contains("fun upi(") || line.contains("fun coffee(") || line.contains("fun github(")) return@forEachIndexed
                // The pure link table itself is what the tests above hold.
                if (line.contains("SponsorPrompt.upiLink(About.UPI_LINK") || line.contains("then About.COFFEE") ||
                    line.contains("if (links) About.COFFEE")
                ) {
                    return@forEachIndexed
                }
                if (linkOuts.none { line.contains(it) }) return@forEachIndexed
                calls++
                val above = lines.subList((index - 4).coerceAtLeast(0), index + 1).joinToString("\n")
                assertTrue("${file.name}:${index + 1} links out without BuildConfig.SUPPORT_ENABLED", above.contains("BuildConfig.SUPPORT_ENABLED"))
            }
        }
        assertEquals("the UPI app, the coffee page, GitHub Sponsors and the old window", 4, calls)
    }
}
