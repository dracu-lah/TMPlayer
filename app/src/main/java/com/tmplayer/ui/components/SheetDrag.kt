package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** [SheetDrag] for [sheet], on the sheet's own scope. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetDrag(sheet: SheetState): SheetDrag {
    val scope = rememberCoroutineScope()
    val throwFrom = with(LocalDensity.current) { THROW_FROM.toPx() }
    val moves = rememberMotionAllowed()
    return remember(sheet, scope, throwFrom, moves) {
        SheetDrag(sheet, scope, throwFrom, if (moves) Motion.Springs.defaultEffects() else snap())
    }
}

/**
 * What Material's sheet leaves out of a drag: the sheet follows the finger one to one and stops
 * firmly at the top.
 *
 * - Its height is held from the first pixel of a drag until it rests again. Material places the sheet
 *   by its height, so a picture or a line that arrived late threw the sheet to its resting place under
 *   the finger. What arrived is let in, smoothly, once the sheet is still.
 * - A sheet thrown up opens on a spring of its own rather than with the finger's speed, and a sheet
 *   already open keeps still: Material carried the speed on past the top and back.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal class SheetDrag(
    private val sheet: SheetState,
    private val scope: CoroutineScope,
    private val throwFrom: Float,
    private val letIn: AnimationSpec<Float>,
) {
    /** The height the sheet had when the finger took it; null while nothing holds it. */
    private var held by mutableStateOf<Int?>(null)

    /** How much of a height that changed under the finger has been let in since. */
    private val share = Animatable(0f)
    private var natural = 0
    private var height = 0
    private var room = 0
    private var release: Job? = null

    private val fullyOpen: Boolean
        get() = sheet.requireOffset() <= (room - height).coerceAtLeast(0) + 0.5f

    fun heightFor(natural: Int): Int = held?.let { (it + (natural - it) * share.value).roundToInt() } ?: natural

    fun placed(natural: Int, height: Int, room: Int) {
        this.natural = natural
        this.height = height
        this.room = room
    }

    private fun take() {
        release?.cancel()
        release = null
        if (held != null && share.value == 0f) return
        held = height
        scope.launch(start = CoroutineStart.UNDISPATCHED) { share.snapTo(0f) }
    }

    fun letGo() {
        if (held == null) return
        release?.cancel()
        release = scope.launch {
            // The settling starts a frame or two after the finger lifts.
            repeat(2) { withFrameNanos { } }
            val _ = snapshotFlow { sheet.isAnimationRunning }.first { !it }
            if (held != natural) share.animateTo(1f, letIn)
            held = null
            share.snapTo(0f)
        }
    }

    /** Around the sheet: hears a throw before Material does. */
    val around = object : NestedScrollConnection {
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (available.y > -throwFrom || fullyOpen) return Velocity.Zero
            scope.launch {
                if (sheet.hasPartiallyExpandedState && sheet.requireOffset() > room / 2f) sheet.partialExpand() else sheet.expand()
            }
            return available
        }
    }

    /** Inside the sheet: hears what its lists leave over before Material does. */
    val inside = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Nothing is left by the time it gets here when Material took the whole step: a step all the same.
            if (source == NestedScrollSource.UserInput) take()
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
            if (fullyOpen) available else Velocity.Zero
    }
}

/** The sheet's whole content as one thing to pull: the handle's row and every gap take the lists' way to the sheet. */
@Composable
internal fun Modifier.sheetDrag(drag: SheetDrag): Modifier =
    pointerInput(drag) {
        awaitEachGesture {
            val _ = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                drag.letGo()
            }
        }
    }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val height = drag.heightFor(placeable.height)
            drag.placed(placeable.height, height, constraints.maxHeight)
            layout(placeable.width, height) { placeable.place(0, 0) }
        }
        .nestedScroll(drag.inside)
        .scrollable(rememberScrollableState { 0f }, Orientation.Vertical, flingBehavior = NoFling)

/** The part that only hands drags on has nothing of its own to glide. */
private object NoFling : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = initialVelocity
}

/** Material's own figure for a throw (`BottomSheetDefaults.VelocityThreshold`). */
private val THROW_FROM = 125.dp
