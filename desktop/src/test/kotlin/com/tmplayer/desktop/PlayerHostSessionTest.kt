package com.tmplayer.desktop

import com.tmplayer.desktop.os.MediaKeyEcho
import com.tmplayer.desktop.player.EpisodeControls
import com.tmplayer.desktop.player.PlayerAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlayerHostSessionTest {

    private var locked = false
    private var hidden = false
    private val skipped = mutableListOf<PlayerAction>()
    private val skips = SessionSkips({ locked }, { hidden }, later = { it() })

    @Before
    fun forget() = MediaKeyEcho.reset()

    private fun neighbours(previous: Boolean, next: Boolean) {
        skips.controls.value = EpisodeControls(previous, next) { skipped += it }
    }

    private fun pressBoth() {
        skips.press(next = true)
        skips.press(next = false)
    }

    @Test
    fun `first, middle, last and single video offer the buttons that lead somewhere`() {
        for ((previous, next) in listOf(false to true, true to true, true to false, false to false)) {
            neighbours(previous, next)
            assertEquals(previous, skips.canGoPrevious(false))
            assertEquals(next, skips.canGoNext(false))
            skipped.clear()
            pressBoth()
            assertEquals(
                listOfNotNull(PlayerAction.NextEpisode.takeIf { next }, PlayerAction.PreviousEpisode.takeIf { previous }),
                skipped,
            )
        }
    }

    @Test
    fun `a press that already arrived as a key does not move again`() {
        neighbours(previous = true, next = true)
        assertTrue(MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard, MediaKeyEcho.Press.Next))
        skips.press(next = true)
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun `the key's copy of a session press is dropped, and Play after it is not`() {
        neighbours(previous = true, next = true)
        skips.press(next = true)
        assertFalse(MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard, MediaKeyEcho.Press.Next))
        assertTrue(MediaKeyEcho.claim(MediaKeyEcho.Source.Keyboard))
        assertEquals(listOf<PlayerAction>(PlayerAction.NextEpisode), skipped)
    }

    @Test
    fun `two real presses move twice`() {
        neighbours(previous = true, next = true)
        skips.press(next = true)
        skips.press(next = true)
        assertEquals(2, skipped.size)
    }

    @Test
    fun `locked or a hidden PIN profile does nothing`() {
        neighbours(previous = true, next = true)
        locked = true
        pressBoth()
        locked = false
        hidden = true
        pressBoth()
        assertTrue(skipped.isEmpty())
        assertFalse(skips.canGoNext(profileHidden = true))
        assertFalse(skips.canGoPrevious(profileHidden = true))
    }

    @Test
    fun `the list changing while playing changes what a press reaches`() {
        neighbours(previous = false, next = false)
        skips.press(next = true)
        neighbours(previous = false, next = true)
        skips.press(next = true)
        assertEquals(listOf<PlayerAction>(PlayerAction.NextEpisode), skipped)
    }
}
