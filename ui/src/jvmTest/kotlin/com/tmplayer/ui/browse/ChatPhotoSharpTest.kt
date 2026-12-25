package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

/** Which tile asks for the big chat photo, and when. */
class ChatPhotoSharpTest {

    @get:Rule
    val compose = createComposeRule()

    private val asked = mutableListOf<Pair<Int, Int>>()
    private var quiet = Long.MAX_VALUE
    private var drawn: ImageBitmap? = null

    private fun tile(px: Int, answer: ImageBitmap?) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            drawn = rememberSharpChatPhoto(7, px, { quiet }) { id, side ->
                asked += id to side
                answer
            }
        }
    }

    @Test
    fun `only a tile well over the small photo takes the big one`() {
        assertEquals("a Home channel tile on a television", 7, bigPhotoFor(7, 224))
        assertEquals("a chat card's circle", 0, bigPhotoFor(7, 128))
        assertEquals("the search row, grown by focus", 0, bigPhotoFor(7, 176))
        assertEquals("a chat with no big photo", 0, bigPhotoFor(0, 224))
    }

    @Test
    fun `the big photo is asked for at the drawn size once the tile has rested`() {
        val picture = ImageBitmap(224, 224)
        tile(224, picture)
        compose.mainClock.advanceTimeBy(PHOTO_REST_MS / 2)
        assertEquals(emptyList<Pair<Int, Int>>(), asked)
        compose.mainClock.advanceTimeBy(PHOTO_REST_MS)
        assertEquals(listOf(7 to 224), asked)
        assertSame(picture, drawn)
    }

    @Test
    fun `nothing is asked for while keys are held`() {
        quiet = 0
        tile(224, ImageBitmap(224, 224))
        compose.mainClock.advanceTimeBy(PHOTO_REST_MS * 5)
        assertEquals(emptyList<Pair<Int, Int>>(), asked)
        quiet = PHOTO_REST_MS
        compose.mainClock.advanceTimeBy(PHOTO_REST_MS * 2)
        assertEquals(1, asked.size)
    }

    @Test
    fun `a photo that does not arrive leaves the small one`() {
        tile(224, null)
        compose.mainClock.advanceTimeBy(PHOTO_REST_MS * 3)
        assertEquals(1, asked.size)
        assertNull(drawn)
    }
}
