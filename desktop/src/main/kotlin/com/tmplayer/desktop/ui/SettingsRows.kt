package com.tmplayer.desktop.ui

import com.tmplayer.ui.settings.seekable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.tmplayer.ui.components.ChoiceGroup
import com.tmplayer.ui.components.GlideMark
import com.tmplayer.ui.components.GroupPlace
import com.tmplayer.ui.components.SettingIconChip
import com.tmplayer.ui.components.groupedCard
import com.tmplayer.ui.components.glideMark
import com.tmplayer.ui.components.groupedCardShape
import com.tmplayer.ui.components.SettingTile
import com.tmplayer.ui.components.TmSwitch
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.ChoiceTokens
import com.tmplayer.ui.theme.GroupGap
import com.tmplayer.ui.theme.TileHue
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.headerTextColor

/*
 * The pieces every settings page on the desktop is drawn from: the phone's row (an icon chip, the
 * title, the line under it and the value, switch or control at the end), its grouped cards and
 * section labels, and the keyboard's focus ring, which only a keyboard brings up.
 */

/**
 * Whether the focus on a settings row was brought there by the keyboard, so the ring is drawn for
 * Tab and the arrows and not for a click. A press anywhere on the page puts it out; a key, or
 * focus arriving with no press just before it (Tab from the bar), puts it back.
 */
internal class KeyboardFocus {
    var keyboard by mutableStateOf(false)
    var lastPressNanos = 0L
}

/** The page's [KeyboardFocus]; null outside Settings, where a focused row always shows its ring. */
internal val LocalKeyboardFocus = staticCompositionLocalOf<KeyboardFocus?> { null }

/** Watches the pointer and the keys over the page for [focus], without taking either from anybody. */
internal fun Modifier.tracksKeyboardFocus(focus: KeyboardFocus): Modifier = this
    .pointerInput(focus) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) {
                    focus.keyboard = false
                    focus.lastPressNanos = System.nanoTime()
                }
            }
        }
    }
    .onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) focus.keyboard = true
        false
    }

/** The hue of the page being drawn: a row of it that opens something takes this tile unless it names its own (U-D3). */
internal val LocalPageHue = staticCompositionLocalOf<TileHue?> { null }

/** True while [interactions] has focus and the keyboard put it there. */
@Composable
internal fun keyboardFocused(interactions: InteractionSource): Boolean {
    val focused by interactions.collectIsFocusedAsState()
    val tracker = LocalKeyboardFocus.current ?: return focused
    LaunchedEffect(focused) {
        if (focused && System.nanoTime() - tracker.lastPressNanos > CLICK_FOCUS_NANOS) tracker.keyboard = true
    }
    return focused && tracker.keyboard
}

/** The accent ring round a control the keyboard is on, drawn over its neighbours. */
@Composable
internal fun Modifier.keyboardRing(interactions: InteractionSource, shape: Shape): Modifier =
    if (keyboardFocused(interactions)) zIndex(1f).border(RING, Tone.accent, shape) else this

/** What a [SettingsColumn] tells one of its rows about the group it stands in. */
internal class RowState {
    var place by mutableStateOf(GroupPlace.Alone)

    /** The group holds switches and other rows, so a switch shows its chip and the words line up (D16). */
    var mixed by mutableStateOf(false)
}

/** Set round a row that is wrapped in something else, so the wrapper and the row share one [RowState]. */
internal val LocalRowState = compositionLocalOf<RowState?> { null }

/** The row's title, which names a group of choices in it for a screen reader. */
private val LocalRowTitle = compositionLocalOf<String?> { null }

/**
 * The label over a group of settings, in line with the words of the rows under it. Inside a
 * [SettingsColumn] the rows that follow it, up to the next label or anything that is not a
 * [Setting], are drawn as one card.
 */
@Composable
internal fun Group(title: String) {
    // Sentence case in the accent, above the card (UI refresh U-D3); a header falls back to the text colour where the accent misses AA.
    Text(
        title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = headerTextColor(Tone.accent, Tone.background, Tone.text),
        modifier = Modifier.layoutId(SettingsPart.Label).padding(start = SETTING_INSET, end = SETTING_INSET, top = 8.dp),
    )
}

/**
 * One setting, the phone's row on a desktop: the [icon]'s chip, what it is and what it is set to,
 * with its [control] at the end. With [onClick] the whole row is the target (a page, a picker, an
 * action), lit under the pointer and ringed under the keyboard; with [toggled] as well it is a
 * switch, which [Toggle] draws. Inside a [SettingsColumn] it is one row of its group's card.
 *
 * [selected] marks the page open beside the category list in the two pane layout.
 */
@Composable
internal fun Setting(
    title: String,
    detail: String,
    titleColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Tone.accent,
    /** A solid tile in this hue takes the chip's place; a [toggled] row has no chip at all (U-D3). */
    hue: TileHue? = null,
    onClick: (() -> Unit)? = null,
    toggled: Boolean? = null,
    /** The service the row is about: its badge takes the icon chip's place (HX93). */
    service: com.tmplayer.ui.components.Service? = null,
    selected: Boolean = false,
    /** The selected fill is drawn by the list's gliding mark ([com.tmplayer.ui.components.glideMark]), not the row. */
    marked: Boolean = false,
    detailMaxLines: Int = Int.MAX_VALUE,
    control: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val state = LocalRowState.current ?: remember { RowState() }
    val switch = toggled != null && service == null
    val shape = groupedCardShape(state.place)
    val target = when {
        onClick == null -> Modifier
        // no-press: desktop row: hover and ripple are the recipe
        toggled != null -> Modifier.toggleable(
            value = toggled,
            interactionSource = interactions,
            indication = null,
            role = Role.Switch,
            onValueChange = { onClick() },
        )
        // no-press: desktop row: hover and ripple are the recipe
        else -> Modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
    }
    Box(
        Modifier
            .layoutId(SettingsPart.Row(state, switch, marked))
            .seekable(title)
            .fillMaxWidth()
            .groupedCard(state.place, enabled = onClick != null, color = if (marked) Color.Transparent else Color.Unspecified)
            .then(modifier)
            .then(if (onClick != null || selected) Modifier.rowStates(interactions, shape, selected, marked) else Modifier)
            .then(target)
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .heightIn(min = ROW_HEIGHT)
            .padding(horizontal = SETTING_INSET, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null && (!switch || state.mixed)) {
                if (hue != null && service == null && !switch) SettingTile(icon, hue, enabled = onClick != null) else SettingIconChip(icon, tint = iconTint, service = service)
                Spacer(Modifier.width(16.dp))
            }
            CompositionLocalProvider(LocalRowTitle provides title) {
                WordsAndControl(
                    title = title,
                    detail = detail,
                    titleColor = when {
                        titleColor != Color.Unspecified -> titleColor
                        selected -> Tone.accent
                        else -> Tone.text
                    },
                    detailMaxLines = detailMaxLines,
                    control = control,
                )
            }
        }
    }
}

/** Hover, press, the open page and the keyboard's ring, on a row's own rounded shape. */
@Composable
internal fun Modifier.rowStates(interactions: MutableInteractionSource, shape: Shape, selected: Boolean, marked: Boolean = false): Modifier {
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val ring = keyboardFocused(interactions)
    val fill = when {
        // The resting fill is the mark's; only hover and press add to it here.
        selected && marked -> Tone.accent.copy(alpha = if (pressed) 0.09f else if (hovered) 0.05f else 0f)
        selected -> Tone.accent.copy(alpha = if (pressed) 0.20f else if (hovered) 0.16f else 0.12f)
        pressed -> Tone.text.copy(alpha = 0.10f)
        hovered || ring -> Tone.text.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    return background(fill, shape).then(if (ring) Modifier.border(RING, Tone.accent, shape) else Modifier)
}

/**
 * The words and the control side by side, unless the control would leave the words under half
 * the row and they need more than that: a row of four segments in German or Malayalam squeezed
 * the title to a word a line, so there the control goes under the words instead.
 */
@Composable
private fun WordsAndControl(
    title: String,
    detail: String,
    titleColor: Color,
    detailMaxLines: Int = Int.MAX_VALUE,
    control: @Composable () -> Unit,
) {
    Layout(
        content = {
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = Tone.muted,
                        maxLines = detailMaxLines,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Box { control() }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = 16.dp.roundToPx()
        val controlPlaced = measurables[1].measure(Constraints(maxWidth = width))
        val beside = width - controlPlaced.width - (if (controlPlaced.width > 0) gap else 0)
        val stacked = beside < width / 2 && measurables[0].maxIntrinsicWidth(constraints.maxHeight) > beside
        val words = measurables[0].measure(Constraints(maxWidth = if (stacked) width else beside.coerceAtLeast(0)))
        if (stacked) {
            val below = words.height + 8.dp.roundToPx()
            val height = maxOf(constraints.minHeight, below + controlPlaced.height)
            layout(width, height) {
                words.placeRelative(0, 0)
                controlPlaced.placeRelative(0, below)
            }
        } else {
            val height = maxOf(constraints.minHeight, words.height, controlPlaced.height)
            layout(width, height) {
                words.placeRelative(0, (height - words.height) / 2)
                controlPlaced.placeRelative(width - controlPlaced.width, (height - controlPlaced.height) / 2)
            }
        }
    }
}

/** What a row that does something shows at its end. */
internal enum class RowEnd {
    /** Nothing: the press does the thing itself (a clear, a check). */
    None,

    /** Opens a page, a picker or a dialog. */
    Chevron,

    /** Opens a page in the browser. */
    External,
}

/**
 * A row that is pressed rather than set, the phone's ActionRow: the whole row the target, with
 * [value] (what it is set to, or what is happening) and the [end] mark after the words.
 */
@Composable
internal fun Action(
    title: String,
    detail: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    titleColor: Color = Color.Unspecified,
    iconTint: Color = Tone.accent,
    hue: TileHue? = null,
    value: String? = null,
    end: RowEnd = RowEnd.Chevron,
    enabled: Boolean = true,
    service: com.tmplayer.ui.components.Service? = null,
    onClick: () -> Unit,
) {
    Setting(
        title,
        detail,
        titleColor = titleColor,
        modifier = modifier,
        icon = icon,
        iconTint = iconTint,
        hue = hue ?: LocalPageHue.current.takeIf { end == RowEnd.Chevron },
        service = service,
        onClick = if (enabled) onClick else null,
    ) { RowTail(value, end) }
}

/** A row's [value] in the muted colour, then its [end] mark. */
@Composable
internal fun RowTail(value: String?, end: RowEnd) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = 1)
            if (end != RowEnd.None) Spacer(Modifier.width(8.dp))
        }
        when (end) {
            RowEnd.None -> Unit
            RowEnd.Chevron -> Icon(TmIcons.ChevronRight, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(20.dp))
            RowEnd.External -> Icon(TmIcons.OpenExternal, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(18.dp))
        }
    }
}

/** A switch row: the whole row flips it, and the switch at the end only says which way it is. */
@Composable
internal fun Toggle(
    title: String,
    detail: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    service: com.tmplayer.ui.components.Service? = null,
    /** False for a switch another party decides (the Telegram account): drawn off, taking no press. */
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Setting(title, detail, modifier = modifier, icon = icon, service = service, onClick = { if (enabled) onChange(!checked) }, toggled = checked) {
        TmSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * A few answers in a row's control: the shared [ChoiceGroup] at the width its longest word needs,
 * so it stands beside the row's words where there is room and under them where there is not.
 */
@Composable
internal fun <T> Segments(
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    /** Each choice's own icon, over its word, in place of the check mark. */
    choiceIcon: ((T) -> ImageVector)? = null,
    onPick: (T) -> Unit,
) {
    val words = choices.map { label(it) }
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val widest = with(LocalDensity.current) { words.maxOf { measurer.measure(it, style, softWrap = false).size.width }.toDp() }
    val mark = ChoiceTokens.Icon + ChoiceTokens.IconGap
    // Two dp over, for what rounding to pixels takes away.
    val bare = widest + ChoiceTokens.PaddingSide * 2 + 2.dp
    val cell = if (choiceIcon == null || bare >= ChoiceTokens.IconBesideFrom) bare + mark else bare
    ChoiceGroup(
        choices = choices,
        selected = selected,
        title = { words[choices.indexOf(it)] },
        onPick = onPick,
        modifier = Modifier.width(cell * choices.size + ChoiceTokens.Gap * (choices.size - 1)),
        label = LocalRowTitle.current,
        icon = choiceIcon,
    )
}

/** Less and more, with the [value] between them when the row's words do not already say it. */
@Composable
internal fun Stepper(
    onLess: () -> Unit,
    onMore: () -> Unit,
    value: String? = null,
    canLess: Boolean = true,
    canMore: Boolean = true,
) {
    val s = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        RingIconButton(TmIcons.Remove, s.commonLess, canLess, onLess)
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.text,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 48.dp),
            )
        }
        RingIconButton(TmIcons.Add, s.commonMore, canMore, onMore)
    }
}

@Composable
private fun RingIconButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    BarTooltip(description, null) {
        PressIconButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactions,
            modifier = Modifier.keyboardRing(interactions, CircleShape),
        ) { Icon(icon, contentDescription = description) }
    }
}

/** A button inside a row that has more than one thing to press (the storage folder's Change and Reset). */
@Composable
internal fun RowButton(label: String, enabled: Boolean = true, color: Color = Color.Unspecified, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val shape = ButtonDefaults.outlinedShape
    PressOutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactions,
        modifier = Modifier.keyboardRing(interactions, shape),
    ) { Text(label, color = color) }
}

/** What a child of a [SettingsColumn] is, which decides the gap above it and which group it is in. */
internal sealed interface SettingsPart {
    data object Label : SettingsPart

    /** Ends a group where no label or note does. */
    data object Break : SettingsPart

    /** A row: a [switch] with no badge of its own, or one [marked] by the gliding mark under it. */
    data class Row(val state: RowState, val switch: Boolean, val marked: Boolean = false) : SettingsPart
}

/** Ends the group above, for a row that stands alone under no heading (Back to defaults). */
@Composable
internal fun GroupBreak() = Box(Modifier.layoutId(SettingsPart.Break))

/** How far a setting's words (or its chip) sit in from its card's edge, and the labels from the page's. */
internal val SETTING_INSET = 16.dp

/** A row's least height. */
private val ROW_HEIGHT = 56.dp

/** How strong the accent is on the row of the open page. */
private const val OPEN_FILL = 0.12f

/** The keyboard's ring. */
private val RING = 2.dp

/** Focus that lands this soon after a press came from the press, not the keyboard. */
private const val CLICK_FOCUS_NANOS = 300_000_000L

/**
 * The settings page's column: the children stacked as a [Column] would. Each run of [Setting] rows is
 * one group: a card per row ([groupedCard]), a small gap apart and no lines, the group's outside
 * corners large. The column only says where each row stands ([RowState]). A [Group] label gets room
 * above it and sits 8 dp over its group; anything else (a note, the storage card, a progress line)
 * sits 8 dp from its neighbours and ends the group it follows. A row folded to no height is not there.
 *
 * One layout rather than a card composable round each group, so the groups (several of them in
 * their own files and shared with the About page) need no wrapping at every call.
 */
@Composable
internal fun SettingsColumn(
    modifier: Modifier = Modifier,
    /** Fills the open row of the marked ones, gliding to the one picked, within the rows' own shapes. */
    mark: GlideMark? = null,
    content: @Composable () -> Unit,
) {
    val marked = remember { mutableStateOf(emptyList<MarkedCard>()) }
    val fill = Tone.groupCard
    // A marked row's card is painted here, under the mark, which its own fill would hide.
    val shapes = listOf(false, true).flatMap { first -> listOf(false, true).map { GroupPlace(first, it) } }
        .associateWith { groupedCardShape(it) }
    fun DrawScope.outline(card: MarkedCard) = Path().apply {
        addOutline(shapes.getValue(card.place).createOutline(Size(size.width, card.height.toFloat()), layoutDirection, this@outline))
        translate(Offset(0f, card.top.toFloat()))
    }
    val openFill = Tone.accent.copy(alpha = OPEN_FILL)
    val gliding = if (mark == null) {
        Modifier
    } else {
        Modifier.glideMark(mark) { rect, alpha ->
            // Cut to the cards, so it has each row's corners and leaves the gaps alone on its way.
            val cards = Path().apply { marked.value.forEach { addPath(outline(it)) } }
            clipPath(cards) { drawRect(openFill, rect.topLeft, rect.size, alpha) }
        }
    }
    Layout(
        content = content,
        modifier = modifier.drawBehind {
            marked.value.forEach { drawPath(outline(it), fill) }
        }.then(gliding),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val placeables = measurables.map {
            it.measure(Constraints(minWidth = 0, maxWidth = width, minHeight = 0))
        }
        val parts = measurables.map { it.layoutId as? SettingsPart }
        val gap = 8.dp.roundToPx()
        val labelGap = 16.dp.roundToPx()
        val breakGap = 12.dp.roundToPx()
        val ys = IntArray(placeables.size)
        val groups = mutableListOf<MutableList<Int>>()
        var y = 0
        // Null at the top, else the part above: a folded row and a break are not parts to stand off from.
        var previous: Int? = null
        var broken = true
        placeables.forEachIndexed { index, placeable ->
            val part = parts[index]
            if (part is SettingsPart.Row && placeable.height == 0 || part == SettingsPart.Break) {
                ys[index] = y
                if (part == SettingsPart.Break) broken = true
                return@forEachIndexed
            }
            val above = previous
            if (above != null) {
                y += when {
                    part == SettingsPart.Label -> labelGap
                    part !is SettingsPart.Row -> gap
                    parts[above] !is SettingsPart.Row -> gap
                    // Rows of one group touch here: each draws its own gap.
                    broken -> breakGap
                    else -> 0
                }
            }
            if (part is SettingsPart.Row) {
                if (broken) groups += mutableListOf<Int>()
                groups.last() += index
                broken = false
            } else {
                broken = true
            }
            ys[index] = y
            y += placeable.height
            previous = index
        }
        val under = mutableListOf<MarkedCard>()
        groups.forEach { group ->
            val rows = group.map { parts[it] as SettingsPart.Row }
            val mixed = rows.any { it.switch } && rows.any { !it.switch }
            group.forEachIndexed { at, index ->
                val row = rows[at]
                val place = GroupPlace(first = at == 0, last = at == group.lastIndex)
                row.state.place = place
                row.state.mixed = mixed
                if (row.marked) {
                    val above = if (at == 0) 0 else GroupGap.Between.roundToPx()
                    under += MarkedCard(ys[index] + above, placeables[index].height - above, place)
                }
            }
        }
        if (marked.value != under) marked.value = under
        layout(width, y) {
            placeables.forEachIndexed { index, placeable -> placeable.placeRelative(0, ys[index]) }
        }
    }
}

/** The card of a marked row, in pixels from the column's top. */
private data class MarkedCard(val top: Int, val height: Int, val place: GroupPlace)

/** The two glyphs the desktop's settings need that the shared set has no use for elsewhere. */
internal object SettingsGlyphs {
    /** A mouse, for the page the phone calls Player gestures. */
    val Mouse: ImageVector by lazy {
        glyph(
            "Mouse",
            "M12 2.5C8.41 2.5 5.5 5.41 5.5 9V15C5.5 18.59 8.41 21.5 12 21.5C15.59 21.5 18.5 18.59 18.5 15V9C18.5 5.41 15.59 2.5 12 2.5Z",
            "M12 6.5V9.5",
        )
    }

    /** Two arrows forward, for holding to speed up. */
    val Faster: ImageVector by lazy {
        glyph(
            "Faster",
            "M3.5 7.2V16.8C3.5 17.6 4.4 18.1 5.1 17.6L11.5 12.8C12.1 12.4 12.1 11.6 11.5 11.2L5.1 6.4C4.4 5.9 3.5 6.4 3.5 7.2Z",
            "M12.5 7.2V16.8C12.5 17.6 13.4 18.1 14.1 17.6L20.5 12.8C21.1 12.4 21.1 11.6 20.5 11.2L14.1 6.4C13.4 5.9 12.5 6.4 12.5 7.2Z",
        )
    }

    private fun glyph(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = true)
        for (d in paths) {
            builder.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                pathFillType = PathFillType.NonZero,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }
}
