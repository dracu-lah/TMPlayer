package com.tmplayer.ui.browse

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.tmplayer.data.LibraryEntry
import com.tmplayer.data.LibraryHit
import com.tmplayer.data.LibraryQuery
import com.tmplayer.data.LibraryResult
import com.tmplayer.data.PlayPolicy
import com.tmplayer.online.Genre
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryChipsTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tidy() {
        PlayPolicy.storeBuild = false
    }

    private fun result(known: Int, withGenre: Int, genres: Map<Int, Int> = mapOf(Genre.Comedy.bit to withGenre)) =
        LibraryResult.NONE.copy(known = known, videos = known, cards = known, genres = genres, withGenre = withGenre)

    private fun offered(result: LibraryResult) = genreChoices(result) { it.name }

    @Test
    fun `genres need 20 videos, 30 percent and four to a genre`() {
        assertEquals(listOf(Genre.Comedy), offered(result(known = 60, withGenre = 20)))
        assertEquals(emptyList<Genre>(), offered(result(known = 60, withGenre = 19)))
        assertEquals(emptyList<Genre>(), offered(result(known = 100, withGenre = 29)))
        val two = mapOf(Genre.War.bit to 3, Genre.Drama.bit to 30, Genre.Action.bit to 30)
        assertEquals(listOf(Genre.Action, Genre.Drama), offered(result(known = 40, withGenre = 40, genres = two)))
    }

    @Test
    fun `no more than twelve genres`() {
        val all = Genre.entries.associate { it.bit to 30 }
        assertEquals(12, offered(result(known = 30, withGenre = 30, genres = all)).size)
    }

    private fun chips(result: LibraryResult) = compose.setContent {
        LibraryChips(result, LibraryQuery(), {}, LibraryChipMenu())
    }

    @Test
    fun `the Genre chip is there when enough videos have one`() {
        chips(result(known = 40, withGenre = 40))
        compose.onAllNodesWithTag("library-chip-genre").assertCountEquals(1)
    }

    @Test
    fun `the Play build has no Genre chip, even handed genres`() {
        PlayPolicy.storeBuild = true
        chips(result(known = 40, withGenre = 40))
        compose.onAllNodesWithTag("library-chip-genre").assertCountEquals(0)
        compose.onAllNodesWithTag("library-chip-unwatched").assertCountEquals(1)
    }

    @Test
    fun `a pick does not come back until the others have had their turn`() {
        val pool = (1L..3L).map { LibraryHit(LibraryEntry(1, it, "", 0, 0, 60, it.toInt(), 0, emptyList(), false)) }
        val session = PickSession()
        val first = (1..3).map { session.next(pool)!!.entry.messageId }
        assertEquals(setOf(1L, 2L, 3L), first.toSet())
        assertEquals(false, session.next(pool)!!.entry.messageId == first.last())
        assertEquals(null, session.next(pool, gone = setOf("1:1", "1:2", "1:3")))
    }
}
