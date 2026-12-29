package com.tmplayer.online

import com.tmplayer.platform.PlainLock
import com.tmplayer.platform.monotonicMillis
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/*
 * Whose turn it is to ask for a picture or a title: cards on screen first, then a few of those
 * composed ahead, and nothing new from the network while a list is flung past.
 */

/** Whether the card that asks is on screen, read each time a place frees. Without one it counts as on screen. */
class AskTurn(val onScreen: () -> Boolean) : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*> get() = Key

    companion object Key : CoroutineContext.Key<AskTurn>
}

/** What this device can carry, for the cards ahead of the screen. */
enum class AskDevice { Strong, Weak, Television }

/** The app's state the gates read; the platforms set it. */
object Turns {
    @Volatile
    var device: () -> AskDevice = { AskDevice.Strong }

    /** Android's Data Saver: cards ahead get nothing from the network. */
    @Volatile
    var saveData: () -> Boolean = { false }

    private val lock = PlainLock()
    private val flung = HashSet<Any>()
    private val waiting = HashSet<TurnGate>()

    /** True while any list is flung past. */
    val racing: Boolean get() = lock.locked { flung.isNotEmpty() }

    fun racing(list: Any, on: Boolean) {
        val changed = lock.locked { if (on) flung.add(list) else flung.remove(list) }
        if (changed && !on) poke()
    }

    /** Looks again at who waits: a card came on screen, or a list slowed. */
    fun poke() {
        val gates = lock.locked { waiting.toList() }
        gates.forEach { it.pump() }
    }

    internal fun waits(gate: TurnGate, on: Boolean) {
        lock.locked { if (on) waiting.add(gate) else waiting.remove(gate) }
    }

    /** [strong], [weak] or [television], by the device; none ahead under Data Saver when [network]. */
    fun ahead(strong: Int, weak: Int, television: Int, network: Boolean = true): Int = when {
        network && saveData() -> 0
        else -> when (device()) {
            AskDevice.Strong -> strong
            AskDevice.Weak -> weak
            AskDevice.Television -> television
        }
    }
}

/**
 * [places] held at once, at most [ahead] of them by cards off screen. A free place goes to the
 * longest waiting card on screen, else to one ahead. [network] places are not given while a list
 * races. A card that leaves while it waits drops out unasked.
 */
class TurnGate(private val places: Int, private val network: Boolean = true, private val ahead: () -> Int = { places }) {
    private class Waiter(val turn: AskTurn?) {
        val go = CompletableDeferred<Unit>()
        var ahead = false
        var granted = false
        fun onScreen() = turn?.onScreen?.invoke() ?: true
    }

    /** Marks the coroutines already holding a place here, so a lookup inside a lookup does not queue behind itself. */
    private class Held(override val key: Key) : CoroutineContext.Element {
        data class Key(val gate: TurnGate) : CoroutineContext.Key<Held>
    }

    private val lock = PlainLock()
    private val queue = ArrayList<Waiter>()
    private var running = 0
    private var runningAhead = 0

    suspend fun <T> withTurn(block: suspend () -> T): T {
        val context = currentCoroutineContext()
        val key = Held.Key(this)
        if (context[key] != null) return block()
        val waiter = Waiter(context[AskTurn])
        lock.locked { queue.add(waiter) }
        try {
            pump()
            waiter.go.await()
            return withContext(Held(key)) { block() }
        } finally {
            val freed = lock.locked {
                queue.remove(waiter)
                if (waiter.granted) {
                    running--
                    if (waiter.ahead) runningAhead--
                }
                waiter.granted
            }
            if (freed) pump() else lock.locked { if (queue.isEmpty()) Turns.waits(this, false) }
        }
    }

    internal fun pump() {
        if (network && Turns.racing) {
            lock.locked { Turns.waits(this, queue.isNotEmpty()) }
            return
        }
        val go = ArrayList<Waiter>()
        lock.locked {
            while (running < places && queue.isNotEmpty()) {
                var next = queue.firstOrNull { it.onScreen() }
                if (next == null) {
                    if (runningAhead >= ahead()) break
                    next = queue.first()
                    next.ahead = true
                    runningAhead++
                }
                queue.remove(next)
                next.granted = true
                running++
                go.add(next)
            }
            Turns.waits(this, queue.isNotEmpty())
        }
        go.forEach { it.go.complete(Unit) }
    }
}
