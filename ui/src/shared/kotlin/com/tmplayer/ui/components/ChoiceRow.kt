package com.tmplayer.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.GroupGap
import com.tmplayer.ui.theme.LocalHighContrast
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.headerTextColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.tmplayer.ui.theme.focusRing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.FormatFacts
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TileHue
import com.tmplayer.ui.theme.Tone

/**
 * One line of a picker on a touch screen or under a pointer: the language picker's row, which the
 * player's subtitle and audio pickers draw too, so every choice in the app reads the same.
 *
 * A radio when [selected] is not null (one of a set, the ticked one is in force); an [icon] in the
 * radio's place otherwise, for a line that does something rather than being chosen (a timing nudge,
 * "Search online"). Material 3's list item heights, 56 dp for one line and 72 dp for two, the
 * whole row the target, with Material's 16 dp between the radio and the words. A line that cannot
 * be chosen now ([enabled] false) is drawn at half strength and ignores the tap.
 */
@Composable
fun ChoiceRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    selected: Boolean? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** Format pills under the words (a sound track's Atmos, 5.1): text only, not a stop of their own. */
    tags: List<FormatFacts.Tag> = emptyList(),
    /** The service this line is about: its [ServiceBadge] takes the [icon]'s place. */
    service: Service? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Corner.Medium)
    // A new choice taken is one tick; the one already chosen pressed again is not news.
    val tick = rememberStepTick()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val target = if (selected != null) {
        Modifier.tvPressScale(interactions).selectable(
            selected = selected,
            interactionSource = interactions,
            indication = LocalIndication.current,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = { if (!selected) tick(); onClick() },
        )
    } else {
        Modifier.tvPressScale(interactions).clickable(interactionSource = interactions, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier
            .heightIn(min = if (detail == null && tags.isEmpty()) 56.dp else 72.dp)
            .clip(shape)
            .focusRing(focused, shape, filled = false)
            .then(target)
            .padding(horizontal = LocalChoiceInset.current, vertical = 2.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            selected != null -> TmRadioButton(selected = selected, onClick = null, enabled = enabled)
            // The radio's own 24 dp, so an action's words line up with the choices' above it.
            else -> Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (service != null) {
                    ServiceBadge(service, size = ServiceBadgeSize.Line)
                } else if (icon != null) {
                    Icon(icon, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(22.dp))
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            // The words take the rest of the row rather than their own measured width: laid out at exactly that width
            // (rounded), a line of Chinese or Japanese on macOS's fonts counts as not fitting and reads as cut.
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Tone.text, modifier = Modifier.fillMaxWidth())
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.fillMaxWidth())
            if (tags.isNotEmpty()) FormatBadgeRow(tags, Modifier.padding(top = 4.dp, bottom = 4.dp))
        }
    }
}

/**
 * How far a [ChoiceRow]'s radio sits in from the row's edge. A row in a list laid edge to edge
 * across a dialog (the pickers' panel) takes the dialog's own 24 dp, so the press reaches the
 * dialog's edges while the radio lines up with the headline; elsewhere a row sits in a padded
 * column already and keeps a small inset.
 */
val LocalChoiceInset = staticCompositionLocalOf { 4.dp }

/** How strong a line that cannot be chosen yet is drawn. */
private const val DISABLED_ALPHA = 0.5f

/**
 * The chip that leads a settings row: the row's icon in [tint] on a 36 dp square of the same
 * colour at 12 per cent, rounded to [Corner.Medium]. Every settings row on every device carries
 * one, so a column of rows reads as one set and the titles all start on one line.
 *
 * [inverted] is a television row under focus: the row is filled with [Tone.focusFill], so the chip
 * turns round, a solid square in the colour written on that fill with the icon cut out of it in
 * the fill's own colour.
 */
@Composable
fun SettingIconChip(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = Tone.accent,
    inverted: Boolean = false,
    /** The service the row is about: its [ServiceBadge] fills the chip's place and the icon is unused. */
    service: Service? = null,
) {
    if (service != null) {
        Box(modifier.size(SettingIconChipSize), contentAlignment = Alignment.Center) {
            ServiceBadge(service, size = ServiceBadgeSize.Row)
        }
        return
    }
    val chip = if (inverted) Tone.onFocusFill else tint.copy(alpha = ICON_CHIP_ALPHA)
    val glyph = if (inverted) Tone.focusFill else tint
    Box(
        modifier
            .size(SettingIconChipSize)
            .clip(RoundedCornerShape(Corner.Medium))
            .background(chip),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = glyph, modifier = Modifier.size(20.dp))
    }
}

/** The side of a [SettingIconChip]. */
val SettingIconChipSize = 36.dp

/**
 * The tile that leads a settings row (UI refresh): [icon] in white on a solid [hue], rounded to
 * [Corner.Medium]. 36 dp on a phone and a desktop, 40 dp on the television ([LocalFocusStyle]),
 * the glyph 20 dp, or 24 dp on the television's tile. One fill in every theme, and it is not
 * inverted under focus: the row's focus fill sits around it, and every hue holds 3:1 on the card.
 * A row that is not [enabled] dims to [SETTING_TILE_DISABLED_ALPHA]. [size] overrides the side
 * (the glyph follows: 24 dp from 40 dp up).
 */
@Composable
fun SettingTile(
    icon: ImageVector,
    hue: TileHue,
    modifier: Modifier = Modifier,
    size: Dp = if (LocalFocusStyle.current.tv) SettingTileSizeTv else SettingTileSize,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else SETTING_TILE_DISABLED_ALPHA)
            .clip(RoundedCornerShape(Corner.Medium))
            .background(hue.fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = hue.glyph, modifier = Modifier.size(if (size >= SettingTileSizeTv) SettingTileGlyphTv else SettingTileGlyph))
    }
}

/** The side of a [SettingTile] on a phone and a desktop. */
val SettingTileSize = 36.dp

/** The side of a [SettingTile] on the television. */
val SettingTileSizeTv = 40.dp

/** The glyph on a [SettingTile], and on the television's bigger one. */
val SettingTileGlyph = 20.dp
val SettingTileGlyphTv = 24.dp

/** A disabled row's tile: a little dimmer than its text so it reads as part of the row. */
const val SETTING_TILE_DISABLED_ALPHA = 0.38f

/**
 * The label over a group of settings: small, bold, muted and spaced out, in capitals where the
 * language has them. Upper-casing follows the app's own locale, so a Turkish "i" keeps its dot,
 * and a script with no case (Arabic, Malayalam, Chinese) is left exactly as written.
 */
@Composable
fun SettingsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelMedium,
) {
    Text(
        text.uppercase(java.util.Locale.forLanguageTag(Locale.current.toLanguageTag())),
        style = style.copy(fontWeight = FontWeight.Bold, letterSpacing = SECTION_TRACKING),
        color = Tone.muted,
        modifier = modifier,
    )
}

/**
 * The heading over a card of settings (UI refresh): sentence case, semibold, in the accent where
 * it reads on the page at 4.5:1 and in the text colour where it does not ([headerTextColor]).
 * [SettingsSectionLabel] stays for the lists that still use the small capitals.
 */
@Composable
fun SettingsSectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall,
) {
    Text(
        text,
        style = style.copy(fontWeight = FontWeight.SemiBold),
        color = headerTextColor(Tone.accent, Tone.background, Tone.text),
        modifier = modifier,
    )
}

/** Where a row sits in its group of settings, which decides which of its corners are round. */
data class GroupPlace(
    val first: Boolean,
    val last: Boolean,
    /** Another group of the same list stands above this row's group. See [groupPlaces]. */
    val afterGroup: Boolean = false,
) {
    companion object {
        /** A row that is a group on its own. */
        val Alone = GroupPlace(first = true, last = true)
    }
}

/**
 * One row's share of a grouped card: its own shape in [Tone.groupCard], [GroupGap.Outer] corners on
 * the group's outside and small ones between, and a gap over every row but the first. The gap is the
 * row's own top space, inside its lazy item, and a row folded to no height takes none. The first
 * row of a later group ([GroupPlace.afterGroup]) takes the wider gap between groups. Under High
 * contrast, and only then, a 1 dp line runs round the row.
 *
 * A finger or a resting pointer rounds the row further ([GroupGap.Pressed], [GroupGap.Hovered]):
 * shape only, drawn and clipped, never laid out again, and not on a row that is not [enabled]. A
 * television has neither, and no clip: a clip is a layer, and a long list made one each per row a
 * TV (API 28) records through a View on every scroll (HX76). Paint a focus fill with
 * [groupedCardShape] there.
 *
 * Drawn per row rather than round the whole group because the rows are a lazy list's items, and a
 * lazy list cannot put one background behind several of its items.
 */
@Composable
fun Modifier.groupedCard(
    place: GroupPlace,
    enabled: Boolean = true,
    form: DeviceForm = deviceForm(),
    /** Unspecified is [Tone.groupCard]; transparent where the caller paints the card under its own mark. */
    color: Color = Color.Unspecified,
): Modifier {
    val tv = form == DeviceForm.Tv
    val fill = color.takeOrElse { Tone.groupCard }
    val line = if (LocalHighContrast.current) Tone.outline else Color.Unspecified
    val gap = when {
        !place.first -> if (tv) GroupGap.Tv else GroupGap.Between
        !place.afterGroup -> 0.dp
        tv -> GroupGap.BetweenGroupsTv
        else -> GroupGap.BetweenGroups
    }
    var hovered by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val motion = rememberMotion()
    // What every corner is at least: 0 at rest, read only while drawing.
    val lift = animateDpAsState(
        when {
            !enabled -> 0.dp
            pressed -> GroupGap.Pressed
            hovered -> GroupGap.Hovered
            else -> 0.dp
        },
        Motion.enter(Motion.Role.Highlight, if (motion == Effects.Full) motion else Effects.Off),
        label = "card",
    )
    val gapped = this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val above = if (placeable.height == 0) 0 else gap.roundToPx()
        layout(placeable.width, placeable.height + above) { placeable.place(0, above) }
    }
    val drawn = Modifier.drawWithContent {
        val shape = groupShape(place, tv, lift.value)
        drawOutline(shape.createOutline(size, layoutDirection, this), fill)
        drawContent()
        if (line.isSpecified) {
            val stroke = 1.dp.toPx()
            val inside = Size(size.width - stroke, size.height - stroke)
            translate(stroke / 2, stroke / 2) {
                drawOutline(shape.createOutline(inside, layoutDirection, this@drawWithContent), line, style = Stroke(stroke))
            }
        }
    }
    if (tv) return gapped.then(drawn)
    return gapped
        .pointerInput(Unit) {
            // Watched on the way down and never taken: the row's own control still gets every event.
            var from = Offset.Zero
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    when (event.type) {
                        PointerEventType.Enter -> hovered = change.type == PointerType.Mouse
                        PointerEventType.Exit -> {
                            hovered = false
                            pressed = false
                        }
                        PointerEventType.Press -> {
                            from = change.position
                            pressed = true
                        }
                        PointerEventType.Release -> pressed = false
                        // A drag is a scroll, not a press.
                        PointerEventType.Move -> if (pressed && (change.position - from).getDistance() > viewConfiguration.touchSlop) pressed = false
                    }
                }
            }
        }
        .graphicsLayer {
            shape = groupShape(place, false, lift.value)
            clip = true
        }
        .then(drawn)
}

/** The shape [groupedCard] draws a row at [place] in, at rest. */
@Composable
fun groupedCardShape(place: GroupPlace, form: DeviceForm = deviceForm()): Shape =
    groupShape(place, form == DeviceForm.Tv, 0.dp)

private fun groupShape(place: GroupPlace, tv: Boolean, lift: Dp): RoundedCornerShape {
    val inner = if (tv) GroupGap.InnerTv else GroupGap.Inner
    val top = maxOf(if (place.first) GroupGap.Outer else inner, lift)
    val bottom = maxOf(if (place.last) GroupGap.Outer else inner, lift)
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** How much the chip's colour shows through behind its icon. */
private const val ICON_CHIP_ALPHA = 0.12f

/** The extra tracking of a [SettingsSectionLabel]. */
private val SECTION_TRACKING = 0.8.sp
