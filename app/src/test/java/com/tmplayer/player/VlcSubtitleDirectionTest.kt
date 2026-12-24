package com.tmplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A right to left track inside the video, in libVLC: the direction is forced only for one. */
class VlcSubtitleDirectionTest {

    private fun carry(language: String?, off: Boolean = false) =
        EngineCarry(positionMs = 0L, subtitleLanguage = language, subtitlesOff = off)

    @Test
    fun `an arabic, hebrew, persian or urdu track opens right to left, however it is named`() {
        for (tag in listOf("ar", "ara", "ar-EG", "he", "heb", "iw", "fa", "fas", "per", "Persian", "ur", "urd", "Arabic")) {
            assertTrue(tag, VlcOptions.opensRightToLeft(carry(tag)))
        }
    }

    @Test
    fun `other languages, no track and subtitles off keep libVLC's own drawing`() {
        for (tag in listOf("en", "eng", "de", "yi", null)) assertFalse("$tag", VlcOptions.opensRightToLeft(carry(tag)))
        assertFalse(VlcOptions.opensRightToLeft(null))
        assertFalse(VlcOptions.opensRightToLeft(carry("ar", off = true)))
    }

    @Test
    fun `garbage for a language forces nothing`() {
        val garbage = listOf("", " ", "-", "a", "arabicarabic", "ar".repeat(100_000), "\u0000\uFFFF", "../ar", "%s", "123")
        for (tag in garbage) assertFalse(tag.take(20), VlcOptions.opensRightToLeft(carry(tag)))
    }

    @Test
    fun `the direction argument is there only when asked`() {
        assertFalse(VlcOptions().arguments().any { it.startsWith("--freetype-text-direction") })
        assertTrue("--freetype-text-direction=1" in VlcOptions(rightToLeft = true).arguments())
    }
}
