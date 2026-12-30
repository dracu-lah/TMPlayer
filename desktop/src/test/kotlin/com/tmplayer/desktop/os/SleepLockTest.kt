package com.tmplayer.desktop.os

import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.SettingsUnlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepLockTest {

    @Test
    fun `sleep and screen lock end the visit to Chats and drop a pad, waking does not`() {
        var dropped = 0
        val stop = SettingsUnlock.onAppLeft { dropped++ }
        try {
            for (event in listOf(PowerEvent.Sleep, PowerEvent.Lock)) {
                ChatsUnlock.unlock()
                lockWhenAway(event)
                assertFalse("$event", ChatsUnlock.unlocked.value)
            }
            ChatsUnlock.unlock()
            lockWhenAway(PowerEvent.Wake)
            lockWhenAway(PowerEvent.Unlock)
            assertTrue(ChatsUnlock.unlocked.value)
            assertEquals(2, dropped)
        } finally {
            stop()
            ChatsUnlock.lock()
        }
    }

    @Test
    fun `one system watcher serves the app and the player, and closes with the last`() {
        var opened = 0
        var closed = 0
        var tell: (PowerEvent) -> Unit = {}
        val hub = SleepHub { onEvent ->
            opened++
            tell = onEvent
            AutoCloseable { closed++ }
        }
        val heard = mutableListOf<String>()
        val app = hub.listen { heard += "app $it" }
        val player = hub.listen { heard += "player $it" }
        tell(PowerEvent.Lock)
        assertEquals(listOf("app Lock", "player Lock"), heard)
        player.close()
        tell(PowerEvent.Sleep)
        assertEquals("app Sleep", heard.last())
        assertEquals(1, opened)
        assertEquals(0, closed)
        app.close()
        assertEquals(1, closed)
    }
}
