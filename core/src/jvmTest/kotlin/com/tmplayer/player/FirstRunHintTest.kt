package com.tmplayer.player

import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunHintTest {

    private val s = Translator.english()

    @Test
    fun `a phone is told the double tap and the hold, not the swipes`() {
        val lines = FirstRunHint.phone(TouchPrefs(), s)
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("Double tap"))
        assertEquals(s.playerHoldSpeedHint, lines[1])
    }

    @Test
    fun `a television is told one line`() {
        assertEquals(s.playerRemoteHint, FirstRunHint.tv(s))
        assertTrue('\n' !in FirstRunHint.tv(s))
    }

    @Test
    fun `the hold to play faster is taught only while it is on`() {
        assertTrue(FirstRunHint.phone(TouchPrefs(), s).contains(s.playerHoldSpeedHint))
        assertTrue(!FirstRunHint.phone(TouchPrefs(holdSpeed = 0f), s).contains(s.playerHoldSpeedHint))
    }

    @Test
    fun `the double tap line says the jump that is set`() {
        val lines = FirstRunHint.phone(TouchPrefs(doubleTapMs = 30_000), s)
        assertTrue(lines.first(), lines.first().contains("30 seconds"))
    }
}
