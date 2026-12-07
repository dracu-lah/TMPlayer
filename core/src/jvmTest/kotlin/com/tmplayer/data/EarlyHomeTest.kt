package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home from the disk before Telegram is ready, and the press that waits for it (UX2, 2026-12-06). */
class EarlyHomeTest {

    private fun draws(
        auth: AuthState = AuthState.Connecting,
        rows: Boolean = true,
        safe: Boolean = false,
        rules: Boolean = true,
        locked: Boolean = false,
        frame: Boolean = true,
    ) = EarlyHome.draws(auth, rows, safe, rules, locked, frame)

    @Test
    fun `it draws only while Telegram is still connecting, with rows on the disk`() {
        assertTrue(draws())
        assertFalse("no cache: the loader as before, and the skeleton for a first start", draws(rows = false))
        assertFalse("ready: the real Home", draws(auth = AuthState.Ready))
        assertFalse("a sign in step is not the viewer's Home", draws(auth = AuthState.Phone()))
        assertFalse(draws(auth = AuthState.ChooseMethod))
        assertFalse(draws(auth = AuthState.Qr("tg://login?token=x")))
    }

    @Test
    fun `it waits for the rules that hide things, the lock and the first light frame`() {
        assertFalse("kids lock, added chats or layout not read yet", draws(rules = false))
        assertFalse("the app lock's pad is drawn instead of the app", draws(locked = true))
        assertFalse("the system splash leaves on a light first frame", draws(frame = false))
        assertFalse("safe mode runs the plain start", draws(safe = true))
    }

    @Test
    fun `only a ready session counts as signed in`() {
        assertTrue(EarlyHome.signedIn(AuthState.Ready))
        assertFalse(EarlyHome.signedIn(AuthState.Connecting))
        assertFalse(EarlyHome.signedIn(AuthState.Phone()))
    }

    @Test
    fun `a press waits for Telegram, then runs once`() {
        val press = PendingPress<String>()
        assertFalse(press.waiting)
        press.hold("chat 1 message 5", nowMs = 1_000)
        assertTrue(press.waiting)
        assertNull("not ready: it waits", press.take(ready = false, nowMs = 2_000))
        assertEquals("chat 1 message 5", press.take(ready = true, nowMs = 3_000))
        assertNull("and only once", press.take(ready = true, nowMs = 3_001))
        assertFalse(press.waiting)
    }

    @Test
    fun `pressing twice opens the last card only`() {
        val press = PendingPress<String>()
        press.hold("first", 1_000)
        press.hold("second", 1_500)
        assertEquals("second", press.take(true, 2_000))
        assertNull(press.take(true, 2_001))
    }

    @Test
    fun `a press the viewer has forgotten is dropped, and so is one across a clock change`() {
        val press = PendingPress<String>(ttlMs = 20_000)
        press.hold("old", 1_000)
        assertNull("21 s later", press.take(true, 22_000))
        press.hold("backwards", 50_000)
        assertNull("the clock was set back", press.take(true, 10_000))
        press.hold("kept", 50_000)
        assertEquals("kept", press.take(true, 70_000))
    }

    @Test
    fun `a press that outlives its limit is expired, a newer one is not`() {
        val press = PendingPress<String>(ttlMs = 20_000)
        assertFalse("nothing waiting", press.expire(99_000))
        press.hold("old", 1_000)
        assertFalse(press.expire(15_000))
        assertTrue(press.expire(22_000))
        assertFalse(press.waiting)
        press.hold("old", 1_000)
        press.hold("new", 21_000)
        assertFalse("the newer press stays", press.expire(22_000))
        assertEquals("new", press.take(true, 22_000))
    }

    @Test
    fun `leaving the page forgets the press`() {
        val press = PendingPress<String>()
        press.hold("card", 1_000)
        press.cancel()
        assertNull(press.take(true, 1_100))
    }
}
