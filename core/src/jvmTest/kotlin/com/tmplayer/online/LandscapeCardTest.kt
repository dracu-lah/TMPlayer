package com.tmplayer.online

import com.tmplayer.online.LandscapeCard.Art
import kotlin.test.Test
import kotlin.test.assertEquals

class LandscapeCardTest {
    @Test
    fun theViewersPictureThenBackdropThenFrameThenPosterThenCover() {
        assertEquals(Art.Poster, LandscapeCard.art("own", "b", true, "p"))
        assertEquals(Art.Backdrop, LandscapeCard.art(null, "b", true, "p"))
        assertEquals(Art.Frame, LandscapeCard.art(null, " ", true, "p"))
        assertEquals(Art.Poster, LandscapeCard.art(null, null, false, "p"))
        assertEquals(Art.Cover, LandscapeCard.art("", null, false, ""))
    }

    @Test
    fun aSmallCardAsksForTheSmallBackdrop() {
        val url = "https://image.tmdb.org/t/p/w780/b.jpg"
        assertEquals("https://image.tmdb.org/t/p/w300/b.jpg", LandscapeCard.backdropAt(url, 320))
        assertEquals(url, LandscapeCard.backdropAt(url, 480))
        assertEquals(url, LandscapeCard.backdropAt(url, 0))
        assertEquals("https://example.com/b.jpg", LandscapeCard.backdropAt("https://example.com/b.jpg", 200))
    }
}
