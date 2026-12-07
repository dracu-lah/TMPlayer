package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.player.SubtitleEdge
import com.tmplayer.player.SubtitleFace
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone
import kotlin.math.roundToInt

/**
 * A frame of picture with a line of subtitle on it, drawn the way [style] says: the same preview in
 * Settings on the phone, the television and the desktop, and in the player's subtitle sheet.
 *
 * Sized off its own height the way the player sizes off the video's, so Large here is Large there in
 * proportion, whatever the screen; [LEGIBLE] only makes the whole line a little larger so a small preview
 * still reads. The frame has a light band across the middle, so the box and the edge show on both a
 * bright and a dark picture.
 *
 * With [onPosition] a finger or the mouse can drag the line up and down ("the very bottom to the
 * middle", [SubtitleStyle.POSITION_MAX]): it is told the whole per cent from the bottom. There is no
 * drag on a television, which has no touch; the sliders and the rows are its way.
 */
@Composable
fun SubtitlePreview(
    style: SubtitleStyle,
    modifier: Modifier = Modifier,
    onPosition: ((Int) -> Unit)? = null,
) {
    val s = LocalStrings.current
    val position by rememberUpdatedState(onPosition)
    BoxWithConstraints(
        modifier
            // The cap before the fill: the other way round the fill has already made the width
            // exact and the cap is ignored, which on a television drew a 16:9 frame the width of
            // the whole column, taller than the screen has room for beside the rows.
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A4A5C), Color(0xFF12161C))))
            .then(
                if (onPosition != null) {
                    Modifier
                        .semantics { contentDescription = s.subtitlesPreviewDrag }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { change, _ ->
                                val up = (size.height - change.position.y) / size.height.toFloat()
                                position?.invoke((up * 100f).roundToInt().coerceIn(0, SubtitleStyle.POSITION_MAX))
                            }
                        }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val density = LocalDensity.current
        val fontSize = with(density) { (maxHeight * style.fraction * LEGIBLE).toSp() }
        // A light band behind the line's usual places, so a see-through box reads as one.
        androidx.compose.foundation.layout.Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.34f)
                .background(Color(0x33FFFFFF)),
        )
        val family = when (style.face) {
            SubtitleFace.Default -> null
            SubtitleFace.Serif -> FontFamily.Serif
            SubtitleFace.Monospace -> FontFamily.Monospace
        }
        val weight = if (style.bold) FontWeight.Bold else FontWeight.Normal
        val edge = Color(style.edgeArgb)
        val base = TextStyle(
            fontSize = fontSize,
            textAlign = TextAlign.Center,
            fontFamily = family,
            fontWeight = weight,
            lineHeight = fontSize * 1.15f,
        )
        androidx.compose.foundation.layout.Box(
            Modifier
                .padding(bottom = maxHeight * style.bottomFraction, start = 12.dp, end = 12.dp)
                // A line that would run over the top of the frame (a large size high up) is cut there, not drawn outside it.
                .heightIn(max = maxHeight * (1f - style.bottomFraction))
                .clipToBounds()
                .then(if (style.box) Modifier.background(Color(style.boxArgb)) else Modifier)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            // The outline is the same text drawn as a stroke under the letters; the shadow is a
            // drop shadow. Both take the edge's opacity, and none is drawn with a box or with None.
            if (!style.box && style.edge == SubtitleEdge.Outline && style.edgeOpacity > 0) {
                Text(
                    s.subtitlesPreview,
                    style = base.copy(color = edge, drawStyle = Stroke(width = with(density) { (fontSize.toPx() * 0.16f) }, join = androidx.compose.ui.graphics.StrokeJoin.Round)),
                )
            }
            Text(
                s.subtitlesPreview,
                style = base.copy(
                    color = Color(style.colourArgb),
                    shadow = if (!style.box && style.edge == SubtitleEdge.Shadow && style.edgeOpacity > 0) {
                        Shadow(edge.copy(alpha = edge.alpha * 0.8f), offset = Offset(3f, 3f), blurRadius = 4f)
                    } else {
                        null
                    },
                ),
            )
        }
    }
}


/** The preview line is drawn this much larger than the video's own fraction, so a 200 dp frame still reads. */
const val LEGIBLE = 1.25f

/**
 * A whole-number slider with its name and figure over it, for the subtitle sheets and pages: the name
 * and the figure on one line, the slider under it. A finger or the mouse drags it; on a remote Left
 * and Right move it by [step] (taken before the slider's own handling, so one press is one step) and
 * Up and Down leave it. A screen reader hears the name and "{figure}" as the state.
 */
@Composable
fun SubtitleSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    figure: String,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    step: Int = 1,
    enabled: Boolean = true,
    hint: String? = null,
) {
    val latest by rememberUpdatedState(onChange)
    val focus = LocalFocusManager.current
    val held = value.coerceIn(range.first, range.last)
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Tone.text, modifier = Modifier.weight(1f))
            Text(figure, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
        }
        Slider(
            value = held.toFloat(),
            onValueChange = { next -> latest(next.roundToInt().coerceIn(range.first, range.last)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = title
                    stateDescription = figure
                }
                .onPreviewKeyEvent { event ->
                    // Up and Down leave the slider for the next line (the slider's own keys would step it by 1).
                    val leave = when (event.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        else -> null
                    }
                    if (leave != null) {
                        if (event.type == KeyEventType.KeyDown) focus.moveFocus(leave)
                        return@onPreviewKeyEvent true
                    }
                    val direction = when (event.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    if (!enabled) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        latest((held + direction * step).coerceIn(range.first, range.last))
                    }
                    true
                },
        )
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
    }
}
