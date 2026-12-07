package com.tmplayer.ui.browse

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone

/**
 * Home drawn from the disk before Telegram is ready ([com.tmplayer.data.EarlyHome], UX2): while
 * [waiting], a press on a card cannot open anything yet, so it is [hold]ed, and the shell runs it
 * the moment Telegram is ready, through the same path a press takes on a live Home (so a card whose
 * message was deleted meanwhile ends on its page's own "no longer there", never on a wrong video).
 * Otherwise a press goes straight through.
 */
object HomeWarmup {
    /** True while the shell draws Home from the disk and Telegram is not ready; set by the shell. */
    @Volatile
    var waiting: Boolean = false

    /** Where a held press goes: keeps [press] to run once Telegram is ready; [title] names the card for the Starting pill. */
    @Volatile
    var hold: (title: String, press: () -> Unit) -> Unit = { _, press -> press() }

    /** Read when a card is pressed, not when it is drawn, so the cards never recompose for it. */
    fun gate(open: (MediaItem, String) -> Unit): (MediaItem, String) -> Unit =
        { item, chat -> if (waiting) hold(item.title) { open(item, chat) } else open(item, chat) }

    fun gateResume(open: (ResumeRecord) -> Unit): (ResumeRecord) -> Unit =
        { record -> if (waiting) hold(record.title) { open(record) } else open(record) }

    fun gateLater(open: (WatchLaterRecord) -> Unit): (WatchLaterRecord) -> Unit =
        { record -> if (waiting) hold(record.title) { open(record) } else open(record) }
}

/**
 * A thin line along the top edge while Home is being brought up to date behind rows drawn from the
 * disk: no spinner, no words on screen ([label] is for a screen reader). A short bar sweeps along
 * a faint track; with Reduce motion or on a television (a 1 GB stick has no frames to spare for it)
 * the track stands still, a little brighter than it rests.
 */
@Composable
fun HomeUpdatingLine(label: String, modifier: Modifier = Modifier) {
    val still = Motion.reduced || Motion.television
    val ink = Tone.accent
    // Read in the draw phase only, so the sweep never recomposes anything.
    val sweep = if (still) {
        null
    } else {
        rememberInfiniteTransition(label = "home updating").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = SWEEP_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "sweep",
        )
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(LINE_HEIGHT)
            .clipToBounds()
            .semantics { contentDescription = label }
            .drawBehind {
                drawRect(ink.copy(alpha = if (still) STILL_ALPHA else TRACK_ALPHA), size = size)
                if (sweep != null) {
                    val bar = size.width * BAR_FRACTION
                    // From just off the left edge to just off the right one.
                    val x = -bar + (size.width + bar) * sweep.value
                    drawRect(ink.copy(alpha = BAR_ALPHA), topLeft = Offset(x, 0f), size = Size(bar, size.height))
                }
            },
    )
}

private val LINE_HEIGHT = 2.dp
private const val SWEEP_MS = 1_600
private const val BAR_FRACTION = 0.28f
private const val TRACK_ALPHA = 0.16f
private const val BAR_ALPHA = 0.85f
private const val STILL_ALPHA = 0.4f
