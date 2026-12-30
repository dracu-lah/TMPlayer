package com.tmplayer.ui.lock

import com.tmplayer.data.AppLockSettings
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsPinGateTest {

    private var done = 0
    private val unlocked = MutableStateFlow(false)
    private val gate = KidsPinGate(unlocked)
    private val pin = AppLockSettings(pinSet = true)

    @Test
    fun `a change pressed before the lock is read waits, then asks`() {
        gate.run { done++ }
        assertFalse(gate.asking)
        assertEquals(0, done)
        gate.settle(pin)
        assertTrue(gate.asking)
        assertEquals(0, done)
        gate.pass()
        assertEquals(1, done)
    }

    @Test
    fun `a change held for the lock runs once it is read with no PIN`() {
        gate.run { done++ }
        gate.settle(null)
        assertEquals(0, done)
        gate.settle(AppLockSettings())
        gate.settle(AppLockSettings())
        assertEquals(1, done)
        assertFalse(gate.asking)
    }

    @Test
    fun `an unlocked visit runs at once`() {
        gate.settle(pin)
        unlocked.value = true
        gate.run { done++ }
        assertEquals(1, done)
        assertFalse(gate.asking)
    }

    @Test
    fun `under the kids lock the PIN is asked whatever is unlocked`() {
        unlocked.value = true
        gate.settle(AppLockSettings(pinSet = true, kids = true))
        gate.run { done++ }
        assertTrue(gate.asking)
        assertEquals(0, done)
    }

    @Test
    fun `a dropped change is gone`() {
        gate.settle(pin)
        gate.run { done++ }
        gate.drop()
        gate.pass()
        assertNull(gate.pending)
        assertEquals(0, done)
    }
}
