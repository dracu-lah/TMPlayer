package com.tmplayer.ui.components

import com.tmplayer.data.Thumbnails
import com.tmplayer.online.MetaImageSize
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hero backdrop on a television: TMDB's w1280 decoded at 1280 (T1), posters still at 3/5. */
class BackdropWidthTest {

    private val was = Motion.television

    @After
    fun restore() {
        Motion.television = was
    }

    @Test
    fun `a television picks w1280 and decodes it at 1280 for the hero`() {
        Motion.television = true
        assertEquals(1280, backdropWidth(1280))
        assertEquals(1280, backdropDecode(1280))
        assertEquals(1920, backdropWidth(1920))
        assertEquals(1920, backdropDecode(1920))
        assertEquals(1920, backdropWidth(3840))
        val asked = mutableListOf<String>()
        runBlocking {
            Thumbnails.sharp("https://image.tmdb.org/t/p/w780/a.jpg", 1280, 1280, MetaImageSize::atLeast, full = true) { asked += it; null }
        }
        assertTrue(asked.toString(), asked.first().contains("/w1280/"))
        assertEquals(1280, Thumbnails.lighter(1280, full = true))
    }

    @Test
    fun `posters and tiles keep the three fifths cut on a television`() {
        Motion.television = true
        assertEquals(768, Thumbnails.lighter(1280))
        assertEquals(480, Thumbnails.lighter(800))
        val asked = mutableListOf<String>()
        runBlocking {
            Thumbnails.sharp("https://image.tmdb.org/t/p/w92/a.jpg", 1280, 1280, MetaImageSize::atLeast) { asked += it; null }
        }
        assertTrue(asked.toString(), asked.first().contains("/w780/"))
    }

    @Test
    fun `a phone keeps the fixed 1280`() {
        Motion.television = false
        assertEquals(1280, Thumbnails.lighter(1280, full = true))
    }

    @Test
    fun `a phone decodes the backdrop at 1280 whatever the frame width`() {
        assertEquals(1280, backdropDecode(1920, television = false))
        assertEquals(1280, backdropDecode(800, television = false))
    }
}
