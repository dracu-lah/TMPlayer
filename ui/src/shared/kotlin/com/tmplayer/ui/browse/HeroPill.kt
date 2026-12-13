package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.focusRingOnHighContrast
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone

/**
 * Home's one bright action (the first-run card's button): a pill in [Tone.hero], near white on dark and near black on
 * light, [HERO_PILL_HEIGHT] tall and at most [HERO_PILL_MAX] wide. Under the remote or the
 * keyboard, focus swaps the fill to [Tone.focusFill]: no scale and no ring (user, 2026-11-01,
 * the carousel's Play and Details pills read calmer as plain fill swaps than with HX42's scale
 * and ring on top). Only the television's High contrast focus switch (T8) adds the ring.
 */
@Composable
fun HeroPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stretch: Boolean = false,
    focus: FocusRequester? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = TmIcons.Play,
    /**
     * For a pill that shares the screen with a remote's focus (the television's banner): unfocused
     * it is a calm tinted fill, not the bright [Tone.hero], so the bright fill of [Tone.focusFill]
     * is the only thing on the page that says "the remote is here".
     */
    calm: Boolean = false,
    /**
     * Compact touch sizing for the phone hero carousel: hugs its label instead of stretching across
     * the frame, 48 dp tall, always one line.
     */
    compact: Boolean = false,
    /** Optional long-press action (e.g. opening the info and quick-actions sheet on the phone hero). */
    onLongClick: (() -> Unit)? = null,
    /** Spoken action label for TalkBack when [onLongClick] is present. */
    onLongClickLabel: String? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val play = rememberHaptics()
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val fill by animateColorAsState(
        when {
            focused -> Tone.focusFill
            calm -> Tone.hero.copy(alpha = CALM_TINT).compositeOver(Tone.surfaceHigh)
            hovered -> Tone.hero.copy(alpha = 0.88f)
            else -> Tone.hero
        },
        Motion.standard(Motion.Fast),
        label = "heroPillFill",
    )
    val ink by animateColorAsState(
        when {
            focused -> Tone.onFocusFill
            calm -> Tone.text
            else -> Tone.onHero
        },
        Motion.standard(Motion.Fast),
        label = "heroPillInk",
    )
    val widthModifier = when {
        stretch -> Modifier.widthIn(max = HERO_PILL_MAX).fillMaxWidth()
        compact -> Modifier.widthIn(min = HERO_COMPACT_MIN, max = HERO_COMPACT_MAX)
        else -> Modifier.widthIn(min = 160.dp, max = HERO_PILL_MAX)
    }
    val indication = if (isTouch()) androidx.compose.foundation.LocalIndication.current else null
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { play(Haptic.Tap); onClick() },
            onLongClickLabel = onLongClickLabel,
            onLongClick = { play(Haptic.LongPress); onLongClick() },
        )
    } else {
        Modifier.clickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { play(Haptic.Tap); onClick() },
        )
    }
    Row(
        modifier
            .then(widthModifier)
            .heightIn(min = if (compact) HERO_COMPACT_HEIGHT else HERO_PILL_HEIGHT)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(fill)
            .focusRingOnHighContrast(focused, CircleShape)
            .then(clickModifier)
            .padding(horizontal = if (compact) 20.dp else 28.dp, vertical = if (compact) 6.dp else 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(if (compact) 22.dp else 26.dp).padding(end = 2.dp),
            )
        }
        // A control's words stop growing at 1.3 times the font, as the bar's captions do: at twice the font
        // "Play S01E01" took two lines and the pill grew over the text above it (phone audit, 2026-11-25).
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale.coerceAtMost(HERO_PILL_MAX_SCALE)),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = ink,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(start = if (icon != null) 6.dp else 0.dp),
            )
        }
    }
}

/** The most the pill's words grow with the system font. */
private const val HERO_PILL_MAX_SCALE = 1.3f

/** As tall as a thumb wants and a remote can find. */
val HERO_PILL_HEIGHT = 52.dp

/** Compact touch height for the phone hero carousel's Play and Resume pill. */
val HERO_COMPACT_HEIGHT = 48.dp

private val HERO_COMPACT_MIN = 132.dp
private val HERO_COMPACT_MAX = 280.dp

/** On a tablet or a phone on its side, a full-width pill would be a bar; this is its widest. */
private val HERO_PILL_MAX = 420.dp

/** How much of [Tone.hero] tints a calm pill over the raised surface: Play still reads above Details, nowhere near the focus fill. */
private const val CALM_TINT = 0.2f
