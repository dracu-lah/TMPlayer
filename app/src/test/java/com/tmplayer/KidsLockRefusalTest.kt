package com.tmplayer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.ChatGate
import com.tmplayer.ui.DrainMainLooperRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The kids lock refuses a stored row from a chat it leaves out, and closes such a chat left open. */
@RunWith(RobolectricTestRunner::class)
class KidsLockRefusalTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = ChatGate.set(null)

    @Test
    fun `a stored row from a chat left out is refused`() = runBlocking {
        ChatGate.set(setOf(1L))
        assertTrue(kidsLockRefuses(2L))
        assertFalse(kidsLockRefuses(1L))
        ChatGate.set(null)
        assertFalse(kidsLockRefuses(2L))
    }

    @Test
    fun `an open chat closes when the lock starts`() {
        var closed = 0
        ChatGate.set(null)
        var allowed by androidx.compose.runtime.mutableStateOf<Set<Long>?>(null)
        rule.setContent { KidsLockClosesChat(2L, allowed) { closed++ } }
        rule.waitForIdle()
        assertEquals(0, closed)
        ChatGate.set(setOf(1L))
        allowed = setOf(1L)
        rule.waitForIdle()
        assertEquals(1, closed)
    }
}
