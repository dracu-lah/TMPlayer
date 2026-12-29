package com.tmplayer.online

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** On screen first, a few ahead, nothing while a list races. */
@OptIn(ExperimentalCoroutinesApi::class)
class TurnGateTest {

    private val started = mutableListOf<String>()
    private val done = HashMap<String, CompletableDeferred<Unit>>()

    @AfterTest
    fun still() = Turns.racing(this, false)

    private fun TestScope.ask(gate: TurnGate, name: String, onScreen: () -> Boolean) = launch(AskTurn(onScreen)) {
        gate.withTurn {
            started += name
            done.getOrPut(name) { CompletableDeferred() }.await()
        }
    }.also { runCurrent() }

    private fun TestScope.finish(name: String) {
        done.getValue(name).complete(Unit)
        runCurrent()
    }

    @Test
    fun `a free place goes to a card on screen before one ahead that waited longer`() = runTest {
        val gate = TurnGate(1)
        val jobs = listOf(ask(gate, "first") { true }, ask(gate, "ahead") { false }, ask(gate, "seen") { true })
        finish("first")
        finish("seen")
        assertEquals(listOf("first", "seen", "ahead"), started)
        finish("ahead")
        jobs.forEach { it.join() }
    }

    @Test
    fun `cards ahead hold only their share, and one coming on screen does not wait for it`() = runTest {
        val gate = TurnGate(3) { 1 }
        var seen = false
        val jobs = listOf(ask(gate, "a") { false }, ask(gate, "b") { seen }, ask(gate, "c") { false })
        assertEquals(listOf("a"), started)
        seen = true
        Turns.poke()
        runCurrent()
        assertEquals(listOf("a", "b"), started)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun `a card that left while waiting is never asked`() = runTest {
        val gate = TurnGate(1)
        val first = ask(gate, "first") { true }
        ask(gate, "gone") { true }.cancel()
        val next = ask(gate, "next") { true }
        finish("first")
        assertEquals(listOf("first", "next"), started)
        first.join()
        next.cancel()
    }

    @Test
    fun `nothing from the network while a list races, the disk goes on`() = runTest {
        val network = TurnGate(2)
        val disk = TurnGate(2, network = false)
        Turns.racing(this@TurnGateTest, true)
        val jobs = listOf(ask(network, "net") { true }, ask(disk, "disk") { true })
        assertEquals(listOf("disk"), started)
        Turns.racing(this@TurnGateTest, false)
        runCurrent()
        assertEquals(listOf("disk", "net"), started)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun `a lookup inside a lookup does not queue behind itself`() = runTest {
        val gate = TurnGate(1)
        gate.withTurn { gate.withTurn { started += "inner" } }
        assertEquals(listOf("inner"), started)
    }
}
