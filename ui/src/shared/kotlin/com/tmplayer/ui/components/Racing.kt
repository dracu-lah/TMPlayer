package com.tmplayer.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import com.tmplayer.online.AskTurn
import com.tmplayer.online.Turns
import com.tmplayer.platform.monotonicMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** Whether a card's picture is on screen: false while it is only composed ahead or kept behind. */
internal class OnScreen {
    val shown = MutableStateFlow(false)

    /** The turn its pictures are asked for in ([AskTurn]). */
    val turn = AskTurn { shown.value }
}

@Composable
internal fun rememberOnScreen(): OnScreen = remember { OnScreen() }

/** Keeps [holder] told whether this box is on screen, without composing anything again. */
internal fun Modifier.onScreen(holder: OnScreen): Modifier = onVisibilityChanged(minFractionVisible = 0.01f) { visible ->
    holder.shown.value = visible
    if (visible) Turns.poke()
}

/**
 * Whether a list is flung past: its first item moved at least a screenful of items within
 * [WINDOW_MS]. Scrolled that fast a card is gone before its picture could arrive.
 */
internal class RaceMeter {
    private val seen = ArrayDeque<Pair<Long, Int>>()

    fun moved(first: Int, screen: Int, now: Long): Boolean {
        while (seen.isNotEmpty() && now - seen.first().first > WINDOW_MS) seen.removeFirst()
        val from = seen.firstOrNull()?.second ?: first
        seen.addLast(now to first)
        return screen > 1 && kotlin.math.abs(first - from) >= screen
    }

    fun clear() = seen.clear()

    companion object {
        const val WINDOW_MS = 400L
    }
}

/** Holds new network asks while the list under [first] is flung. [screen] is how many items are in sight. */
@Composable
private fun RaceWatch(owner: Any, scrolling: () -> Boolean, first: () -> Int, screen: () -> Int) {
    LaunchedEffect(owner) {
        val meter = RaceMeter()
        try {
            // Looked at only while it scrolls: a list at rest costs nothing.
            snapshotFlow { if (scrolling()) first() else -1 }.collectLatest { index ->
                if (index < 0) {
                    meter.clear()
                    Turns.racing(owner, false)
                } else {
                    Turns.racing(owner, meter.moved(index, screen(), monotonicMillis()))
                    // No new item for a while: it has slowed, so the cards here may ask.
                    delay(RaceMeter.WINDOW_MS)
                    Turns.racing(owner, false)
                }
            }
        } finally {
            Turns.racing(owner, false)
        }
    }
}

@Composable
internal fun HoldWhileRacing(state: LazyListState) =
    RaceWatch(state, { state.isScrollInProgress }, { state.firstVisibleItemIndex }, { state.layoutInfo.visibleItemsInfo.size })

@Composable
internal fun HoldWhileRacing(state: LazyGridState) =
    RaceWatch(state, { state.isScrollInProgress }, { state.firstVisibleItemIndex }, { state.layoutInfo.visibleItemsInfo.size })
