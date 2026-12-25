package com.tmplayer.data

import com.tmplayer.online.Genre
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryRulesTest {

    private val comedy = 1L shl Genre.Comedy.bit
    private val drama = 1L shl Genre.Drama.bit

    private fun choices(known: Int, masks: List<Long>) =
        LibraryRules.genreChoices(known, masks.size, LibraryRules.genreCounts(masks)) { it.key }

    @Test
    fun `genres are offered only once enough videos have one, the most first`() {
        val masks = List(16) { comedy } + List(4) { drama }
        assertEquals(listOf(Genre.Comedy, Genre.Drama), choices(20, masks))
        assertEquals(emptyList(), choices(20, masks.drop(1)))
        assertEquals(emptyList(), choices(100, masks))
        assertEquals(listOf(Genre.Comedy), choices(30, List(20) { comedy } + List(3) { drama }))
    }
}
