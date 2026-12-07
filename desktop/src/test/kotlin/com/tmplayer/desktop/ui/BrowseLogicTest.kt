package com.tmplayer.desktop.ui

import com.tmplayer.ui.about.About
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The asserts that lived inside the picture generators of [BrowseRenderTest], as plain tests. */
class BrowseLogicTest {

    @Test
    fun downloadLineCarriesFreeSpace() {
        assertEquals("Download (12.0 GB free)", withFree("Download", 12L * 1024 * 1024 * 1024))
        assertEquals("Download", withFree("Download", 0))
    }

    @Test
    fun `the About page credits TMDB with its logo and links TVmaze`() {
        MetaFixture.install("on")
        assertTrue(About.groups("2.0.0").any { it.tmdbLogo && it.links.any { l -> l.url == About.TVMAZE } })
    }
}
