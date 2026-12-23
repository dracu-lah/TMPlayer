package com.tmplayer.ui.components

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Where a page or a menu grows from (docs/agents/motion.md, "Deeper grows"): the part last pressed.
 *
 * A pressed part leaves itself here on the press down ([Modifier.origin], which [pressScale]
 * carries), and what opens takes it once with [take]: [pressed] is where the part stood under the
 * press, [now] where it stands at this moment, for the way back.
 */
class Origin(
    /** The part's bounds in its window when it was pressed. */
    val pressed: Rect,
    private val read: () -> Rect?,
) {
    /** The part's bounds in its window now, or null once it has left the screen: then only fade. */
    fun now(): Rect? = read()

    companion object {
        /** A press older than this opened nothing: what appears now came from somewhere else. A held press is well inside it. */
        internal val Fresh = 1_500.milliseconds

        private var last: Origin? = null
        private var at: TimeMark? = null

        /** Leaves [origin] for the next thing that opens. An empty rectangle is nowhere to grow from. */
        fun leave(origin: Origin, mark: TimeMark = TimeSource.Monotonic.markNow()) {
            if (origin.pressed.isEmpty) return
            last = origin
            at = mark
        }

        /**
         * The part just pressed, given out once, or null when nothing was: a link, a notice, a key.
         * Call it as the thing opens and keep the answer (`remember { Origin.take() }`).
         */
        fun take(): Origin? {
            val origin = last
            val fresh = at?.let { it.elapsedNow() <= Fresh } == true
            last = null
            at = null
            return origin?.takeIf { fresh }
        }
    }
}

/**
 * Leaves this part's bounds in the window for [Origin] each time [interactions] is pressed. The
 * bounds are read on the press, never on a layout. [pressScale] already carries it; a part that
 * draws its own press ([rememberPressSink]) adds it beside its `graphicsLayer`, before it.
 */
fun Modifier.origin(interactions: InteractionSource): Modifier = this then OriginElement(interactions)

private data class OriginElement(val interactions: InteractionSource) : ModifierNodeElement<OriginNode>() {
    override fun create() = OriginNode(interactions)

    override fun update(node: OriginNode) = node.listenTo(interactions)

    override fun InspectorInfo.inspectableProperties() {
        name = "origin"
    }
}

private class OriginNode(private var interactions: InteractionSource) : Modifier.Node(), LayoutAwareModifierNode {
    private var place: LayoutCoordinates? = null
    private var listening: Job? = null

    /** Counts up when a lazy list hands this node to another item, so an old [Origin] never reads the new one. */
    private var owner = 0

    override fun onPlaced(coordinates: LayoutCoordinates) {
        place = coordinates
    }

    override fun onAttach() = listen()

    override fun onDetach() = forget()

    override fun onReset() = forget()

    fun listenTo(next: InteractionSource) {
        if (next == interactions) return
        interactions = next
        if (isAttached) listen()
    }

    private fun forget() {
        place = null
        owner++
    }

    private fun listen() {
        listening?.cancel()
        // Listening before the first press can arrive: a source keeps none for a late collector.
        listening = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            interactions.interactions.collect { if (it is PressInteraction.Press) leave() }
        }
    }

    private fun bounds(of: Int): Rect? = place?.takeIf { of == owner && it.isAttached }?.boundsInWindow()?.takeUnless { it.isEmpty }

    private fun leave() {
        val of = owner
        val pressed = bounds(of) ?: return
        Origin.leave(Origin(pressed) { bounds(of) })
    }
}
