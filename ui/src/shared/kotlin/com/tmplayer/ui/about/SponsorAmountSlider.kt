package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing
import kotlin.math.roundToInt

/**
 * The sponsor amount: "Your amount", the amount tag (the picked notch's words, large, with
 * "Suggested" beside the suggested one, "Nothing for now" at 0), a stepped slider over [notches]
 * and the notch labels under it, each a tap target of its own.
 *
 * - **Touch:** drag or tap a notch label; each notch crossed plays a light detent ([Haptic.FrequentTick]
 *   while dragging, [Haptic.Tick] for a tap). The slider and each label are at least 48 dp tall.
 * - **Remote and keyboard:** the slider is one focus stop. Left and Right move one notch (mirrored
 *   right to left), Up and Down leave it, as [com.tmplayer.ui.components.SubtitleSliderRow] does;
 *   the labels never take focus. Focus shows as the ring every unfilled control takes. 56 dp on a TV.
 * - **Screen reader:** "Your amount", valued as the notch's [SponsorNotch.spoken] ("99 rupees, suggested").
 * - A notch not [SponsorNotch.offered] (a Play step the store does not price) is dimmed and stepped over.
 *
 * [selected] is an index into [notches]; [onSelect] gets the new one. [form] is the device's, a
 * parameter so the tests can draw the television's layout on the desktop.
 */
@Composable
fun SponsorAmountSlider(
    notches: List<SponsorNotch>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    form: DeviceForm = deviceForm(),
    focus: FocusRequester? = null,
) {
    if (notches.isEmpty()) return
    val s = LocalStrings.current
    val tv = form == DeviceForm.Tv
    val index = selected.coerceIn(notches.indices)
    val notch = notches[index]
    val latest by rememberUpdatedState(onSelect)
    val haptics = rememberHaptics()
    val interactions = remember { MutableInteractionSource() }
    val dragged by interactions.collectIsDraggedAsState()
    val focused by interactions.collectIsFocusVisibleAsState()
    val focusManager = LocalFocusManager.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val suggested = notch.amount == SponsorPrompt.DEFAULT_NOTCH && notch.amount > 0

    fun pick(next: Int, haptic: Haptic) {
        if (next == index) return
        haptics(haptic)
        latest(next)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(s.supportSliderLabel, style = MaterialTheme.typography.labelLarge, color = Tone.muted)
        // The amount tag: read by the screen reader through the slider's value, so silent here.
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (notch.amount == 0) s.supportSliderZero else notch.label,
                style = if (notch.amount == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = Tone.text,
                modifier = Modifier.testTag(SponsorTags.AMOUNT),
            )
            if (suggested) SuggestedTag(s.supportSliderSuggested)
        }
        val shape = RoundedCornerShape(Corner.Medium)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .focusRing(focused, shape),
        ) {
            Slider(
                value = index.toFloat(),
                onValueChange = { raw ->
                    val target = raw.roundToInt()
                    pick(SponsorSlider.snap(notches, target, index), if (dragged) Haptic.FrequentTick else Haptic.Tick)
                },
                valueRange = 0f..(notches.size - 1).coerceAtLeast(1).toFloat(),
                steps = (notches.size - 2).coerceAtLeast(0),
                interactionSource = interactions,
                colors = SliderDefaults.colors(
                    thumbColor = Tone.accent,
                    activeTrackColor = Tone.accent,
                    inactiveTrackColor = Tone.track,
                    activeTickColor = Tone.onAccent,
                    inactiveTickColor = Tone.muted,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (tv) 56.dp else 48.dp)
                    .testTag(SponsorTags.SLIDER)
                    .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .semantics {
                        contentDescription = s.supportSliderLabel
                        stateDescription = notch.spoken
                    }
                    .onPreviewKeyEvent { event ->
                        val leave = when (event.key) {
                            Key.DirectionUp -> FocusDirection.Up
                            Key.DirectionDown -> FocusDirection.Down
                            else -> null
                        }
                        if (leave != null) {
                            if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(leave)
                            return@onPreviewKeyEvent true
                        }
                        val direction = when (event.key) {
                            Key.DirectionLeft -> if (rtl) 1 else -1
                            Key.DirectionRight -> if (rtl) -1 else 1
                            else -> return@onPreviewKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) pick(SponsorSlider.step(notches, index, direction), Haptic.Tick)
                        true
                    },
            )
        }
        NotchLabels(notches, index, touch = !tv, onTap = { pick(SponsorSlider.snap(notches, it, index), Haptic.Tick) })
    }
}

/** The small "Suggested" tag beside the suggested amount: a tinted pill, words in the accent. */
@Composable
private fun SuggestedTag(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Tone.accent,
        modifier = Modifier
            .clip(CircleShape)
            .background(Tone.accent.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .testTag(SponsorTags.SUGGESTED),
    )
}

/**
 * The notch labels under the slider, each centred under its notch (the slider's thumb travels from
 * [THUMB_INSET] to the width less it) and kept inside the row at the two ends. A label is a tap
 * target on a touch screen; it never takes the remote's focus, which stays on the slider.
 */
@Composable
private fun NotchLabels(notches: List<SponsorNotch>, selected: Int, touch: Boolean, onTap: (Int) -> Unit) {
    Layout(
        content = {
            notches.forEachIndexed { i, notch ->
                val picked = i == selected
                Box(
                    Modifier
                        .widthIn(min = 48.dp)
                        .heightIn(min = if (touch) 48.dp else 32.dp)
                        .focusProperties { canFocus = false }
                        .then(
                            if (touch && notch.offered) {
                                // no-press: a notch label under the slider
                                Modifier.clickable(role = Role.Button, onClickLabel = notch.spoken) { onTap(i) }
                            } else {
                                Modifier
                            },
                        )
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        notch.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            !notch.offered -> Tone.muted.copy(alpha = 0.5f)
                            picked -> Tone.text
                            else -> Tone.muted
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val placeables = measurables.map { it.measure(loose) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        val inset = THUMB_INSET.roundToPx()
        val travel = (width - 2 * inset).coerceAtLeast(0)
        val last = (placeables.size - 1).coerceAtLeast(1)
        layout(width, height) {
            placeables.forEachIndexed { i, p ->
                val centre = inset + travel * i / last
                val x = (centre - p.width / 2).coerceIn(0, (width - p.width).coerceAtLeast(0))
                // placeRelative mirrors it right to left, as the slider itself is mirrored.
                p.placeRelative(x, (height - p.height) / 2)
            }
        }
    }
}

/** Half the slider thumb's width: where its centre stands at either end of the track. */
private val THUMB_INSET = 10.dp

/** Test tags of the sponsor parts. */
object SponsorTags {
    const val SLIDER = "sponsor-slider"
    const val AMOUNT = "sponsor-amount"
    const val SUGGESTED = "sponsor-suggested"
    const val SPONSOR = "sponsor-button"
    const val COFFEE = "sponsor-coffee"
    const val REMIND = "sponsor-remind"
    const val NOTE = "sponsor-support-note"
    const val WAYS = "sponsor-ways"
    const val WAY_UPI = "sponsor-way-upi"
    const val WAY_GITHUB = "sponsor-way-github"
    const val WAY_PLAY = "sponsor-way-play"
    const val BACK = "sponsor-back"
    const val CLOSE = "sponsor-close"
    const val CARD = "sponsor-card"
    const val END_CARD = "sponsor-end-card"
    const val SHEET = "sponsor-sheet"
    const val SCAN = "sponsor-scan"
    const val SCAN_DONE = "sponsor-scan-done"
    const val SCAN_BACK = "sponsor-scan-back"
    const val SCAN_COPY = "sponsor-scan-copy"
}
