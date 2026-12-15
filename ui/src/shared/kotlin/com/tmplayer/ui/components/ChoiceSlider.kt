package com.tmplayer.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChoiceScale
import com.tmplayer.ui.theme.Tone

/**
 * A settings row whose value is one of a short list of stored choices ([ChoiceScale]), set by
 * dragging a thumb: the thumb snaps to a choice, the value is read out live above the track, and a
 * tick is felt on each choice crossed ([rememberStepTick]). The slider's position is the index in
 * [count], so what is stored is exactly what the choices were before the slider.
 *
 * The value is [valueLabel] for the choice at [position]; [labelAt] words any other choice while it
 * is dragged over. [onCommit] is told the final position when the finger lifts (a keyboard or
 * TalkBack step commits at once), never while it is still down, so a row whose change is felt at
 * once (the interface size) applies only on release. Right to left mirrors the track, as every
 * Material slider does. A phone control: a television keeps its stepper row.
 */
@Composable
fun ChoiceSliderRow(
    title: String,
    detail: String,
    icon: ImageVector,
    count: Int,
    position: Int,
    labelAt: (Int) -> String,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (count < 2) return
    val tick = rememberStepTick()
    val commit by rememberUpdatedState(onCommit)
    // The thumb follows the finger without writing anything; what is stored is told when it lifts.
    var dragging by remember { mutableStateOf(false) }
    var raw by remember { mutableFloatStateOf(position.toFloat()) }
    val shown = if (dragging) ChoiceScale.snap(raw, count) else position.coerceIn(0, count - 1)
    val label = labelAt(shown)
    SliderRowFrame(title, detail, icon, modifier) {
        ValueLine(label)
        Slider(
            value = if (dragging) raw else position.coerceIn(0, count - 1).toFloat(),
            onValueChange = { next ->
                val before = shown
                dragging = true
                raw = next
                val now = ChoiceScale.snap(next, count)
                if (now != before) tick()
            },
            onValueChangeFinished = {
                val at = ChoiceScale.snap(raw, count)
                dragging = false
                if (at != position) commit(at)
            },
            valueRange = 0f..(count - 1).toFloat(),
            steps = ChoiceScale.stops(count),
            enabled = enabled,
            colors = sliderColors(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = title
                    stateDescription = label
                },
        )
    }
}

/**
 * Two thumbs on one track for a smallest and a largest: the video size limits.
 * The track is [count] stops; each thumb may stop only where [startStops] / [endStops] allow, so a
 * thumb never lands on a value its row did not offer. Both thumbs are read out live ([startLabel],
 * [endLabel]), each with its own words for TalkBack. [onCommit] gets the two final positions when a
 * thumb lifts; the caller decides whether they are acceptable and what to write.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceRangeRow(
    title: String,
    detail: String,
    icon: ImageVector,
    count: Int,
    start: Int,
    end: Int,
    startName: String,
    endName: String,
    labelAt: (Int) -> String,
    snapStart: (Float) -> Int,
    snapEnd: (Float) -> Int,
    onCommit: (start: Int, end: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (count < 3) return
    val tick = rememberStepTick()
    val commit by rememberUpdatedState(onCommit)
    var dragging by remember { mutableStateOf(false) }
    var rawStart by remember { mutableFloatStateOf(start.toFloat()) }
    var rawEnd by remember { mutableFloatStateOf(end.toFloat()) }
    val shownStart = if (dragging) snapStart(rawStart) else start
    val shownEnd = if (dragging) snapEnd(rawEnd) else end
    val startWords = labelAt(shownStart)
    val endWords = labelAt(shownEnd)
    SliderRowFrame(title, detail, icon, modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(startName, style = MaterialTheme.typography.labelMedium, color = Tone.muted)
                Text(startWords, style = MaterialTheme.typography.titleSmall, color = Tone.text)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(endName, style = MaterialTheme.typography.labelMedium, color = Tone.muted)
                Text(endWords, style = MaterialTheme.typography.titleSmall, color = Tone.text)
            }
        }
        val colors = sliderColors()
        val startSource = remember { MutableInteractionSource() }
        val endSource = remember { MutableInteractionSource() }
        RangeSlider(
            value = (if (dragging) rawStart else start.toFloat())..(if (dragging) rawEnd else end.toFloat()),
            onValueChange = { range ->
                val beforeStart = shownStart
                val beforeEnd = shownEnd
                dragging = true
                rawStart = range.start
                rawEnd = range.endInclusive
                if (snapStart(rawStart) != beforeStart || snapEnd(rawEnd) != beforeEnd) tick()
            },
            onValueChangeFinished = {
                val s = snapStart(rawStart)
                val e = snapEnd(rawEnd)
                dragging = false
                // Left where the thumb was, the stored limits redraw it: nothing to do when unchanged.
                if (s != start || e != end) commit(s, e)
                rawStart = start.toFloat()
                rawEnd = end.toFloat()
            },
            valueRange = 0f..(count - 1).toFloat(),
            steps = ChoiceScale.stops(count),
            colors = colors,
            startInteractionSource = startSource,
            endInteractionSource = endSource,
            startThumb = {
                SliderDefaults.Thumb(
                    interactionSource = startSource,
                    colors = colors,
                    modifier = Modifier.semantics {
                        contentDescription = startName
                        stateDescription = startWords
                    },
                )
            },
            endThumb = {
                SliderDefaults.Thumb(
                    interactionSource = endSource,
                    colors = colors,
                    modifier = Modifier.semantics {
                        contentDescription = endName
                        stateDescription = endWords
                    },
                )
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        )
    }
}

@Composable
private fun SliderRowFrame(
    title: String,
    detail: String,
    icon: ImageVector,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        SettingIconChip(icon, Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Tone.text)
            content()
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            }
        }
    }
}

@Composable
private fun ValueLine(label: String) {
    Text(label, style = MaterialTheme.typography.titleSmall, color = Tone.accent, modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun sliderColors() = SliderDefaults.colors(
    thumbColor = Tone.accent,
    activeTrackColor = Tone.accent,
    inactiveTrackColor = Tone.muted.copy(alpha = 0.3f),
    activeTickColor = Tone.onFocusFill.copy(alpha = 0.6f),
    inactiveTickColor = Tone.muted.copy(alpha = 0.6f),
)
