package com.tmplayer.ui.sponsor

import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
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
 * The Google Play build links nowhere but its own store (review round 2): with the links gate off
 * there is no UPI link, no Buy Me a Coffee page and no support page, the sheet's way is Play's, and
 * the phone's code reaches UPI and Buy Me a Coffee only behind `BuildConfig.SUPPORT_LINKS`, which
 * is false in that build (so its compiler and R8 drop the branch).
 */
class SponsorLinksTest {

    private val s = Translator.english()

    private val banned = listOf("upi", "buymeacoffee", "tmplayer.org/support", About.UPI_ID)

    private fun assertClean(text: String?) {
        if (text == null) return
        for (word in banned) assertFalse("$word in $text", text.contains(word, ignoreCase = true))
    }

    @Test
    fun playLinksNowhereButItsOwnStore() {
        for (notch in SponsorPrompt.NOTCHES) assertNull(SponsorLinks.upi(links = false, amount = notch))
        assertNull(SponsorLinks.coffee(links = false))
        val share = SponsorLinks.share(links = false, packageName = "com.tmplayer")
        assertEquals("https://play.google.com/store/apps/details?id=com.tmplayer", share)
        assertClean(share)
        assertClean(SponsorLinks.WRITE)
    }

    @Test
    fun playsWayIsTheStoresStepsAtTheStoresPricesInIndiaToo() {
        val steps = SupporterBilling.STEPS.map { SupporterStep(it, "US$ ${it.length}") }
        for (india in listOf(true, false)) {
            val way = SponsorWays.of(links = false, india = india, steps = steps, s = s)
            assertTrue("$way", way is SponsorWay.Play)
            way!!.notches.filter { it.amount > 0 }.forEach { notch ->
                assertTrue(notch.label.startsWith("US$"))
                assertClean(notch.label)
                assertClean(notch.spoken)
            }
        }
        // No price from the store yet: nothing to offer, so no ask at all.
        assertNull(SponsorWays.of(links = false, india = true, steps = emptyList(), s = s))
    }

    @Test
    fun theOtherBuildsFillTheAmountInAndOfferTheCoffeePage() {
        val link = SponsorLinks.upi(links = true, amount = 99)
        assertTrue("$link", link!!.startsWith("upi://pay?"))
        assertTrue(link.contains("am=99.00"))
        assertTrue(link.contains("cu=INR"))
        assertNull("nothing to pay at 0", SponsorLinks.upi(links = true, amount = 0))
        assertEquals(About.COFFEE, SponsorLinks.coffee(links = true))
        assertEquals(About.SITE, SponsorLinks.share(links = true, packageName = "com.tmplayer"))
        assertTrue(SponsorWays.of(links = true, india = true, steps = emptyList(), s = s) is SponsorWay.Upi)
        assertEquals(SponsorWay.Coffee, SponsorWays.of(links = true, india = false, steps = emptyList(), s = s))
    }

    @Test
    fun thePhonesSponsorCodeLinksOutOnlyBehindTheBuildsSwitch() {
        // Every call that opens UPI, the Buy Me a Coffee page or the old window with its codes, in the
        // sponsor flow's own folder, sits under `BuildConfig.SUPPORT_LINKS` a few lines above it.
        val folder = File("src/main/java/com/tmplayer/ui/sponsor")
        assertTrue("found the sponsor sources", folder.isDirectory)
        val linkOuts = listOf("SponsorLinks.upi(", "SponsorLinks.coffee(", "ui.settings.SupportDialog(", "About.UPI_LINK", "About.COFFEE")
        var calls = 0
        folder.walk().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (line.trimStart().startsWith("*") || line.trimStart().startsWith("//")) return@forEachIndexed
                if (line.contains("fun upi(") || line.contains("fun coffee(")) return@forEachIndexed
                // The pure link table itself is what the tests above hold.
                if (line.contains("SponsorPrompt.upiLink(About.UPI_LINK") || line.contains("then About.COFFEE") ||
                    line.contains("if (links) About.COFFEE")
                ) {
                    return@forEachIndexed
                }
                if (linkOuts.none { line.contains(it) }) return@forEachIndexed
                calls++
                val above = lines.subList((index - 4).coerceAtLeast(0), index + 1).joinToString("\n")
                assertTrue("${file.name}:${index + 1} links out without BuildConfig.SUPPORT_LINKS", above.contains("BuildConfig.SUPPORT_LINKS"))
            }
        }
        assertEquals("the UPI app, the coffee page and the old window", 3, calls)
    }
}
