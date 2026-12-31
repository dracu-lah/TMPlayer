package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.StorageChart
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tabular
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing

/** Which kind of device draws [StorageUsage]: it decides the donut's size, the focus look and the motion. */
enum class StorageForm { Touch, Tv, Desktop }

/** The form of this device, for [StorageUsage]'s default. */
@Composable
fun storageForm(): StorageForm = when (deviceForm()) {
    DeviceForm.Tv -> StorageForm.Tv
    DeviceForm.Desktop -> StorageForm.Desktop
    DeviceForm.Phone -> StorageForm.Touch
}

/**
 * Storage use, the same on the phone, the television and the desktop (UI refresh, UR-06): the big
 * donut of TMPlayer's parts with the total in its centre, the title, what share of the device it
 * uses and a thin bar of it, the card of parts (a tick circle in the part's hue, the percent of
 * TMPlayer's total and the size), one Clear button for what is ticked, Choose videos for picking
 * item by item, and the reassurance caption. [below] is the caller's own: the tidy card and the data
 * rows, which differ by device.
 *
 * The ticks are [picks], held by the caller and changed through [onPicks]; Clear calls [onClear]
 * and Choose videos [onChoose] (the existing review window). [busy] is a clear running, [result]
 * the line it left. Until [measured] the donut is a bare track and the card three skeleton rows,
 * and after a few seconds a "still loading" line with [onRetry]. With nothing stored there is the
 * empty donut and one sentence. [clearFocus] is where a television's remote lands.
 *
 * [landscape] (a phone on its side, under 480 dp high) puts the header in a row with a smaller donut.
 */
@Composable
fun StorageUsage(
    figures: StorageChart.Figures,
    measured: Boolean,
    sections: List<FreeUpReview.Section>,
    picks: FreeUpReview.Picks,
    onPicks: (FreeUpReview.Picks) -> Unit,
    onClear: () -> Unit,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
    form: StorageForm = storageForm(),
    busy: Boolean = false,
    result: String? = null,
    landscape: Boolean = false,
    onRetry: (() -> Unit)? = null,
    clearFocus: FocusRequester? = null,
    /** Where the remote lands when Clear cannot be pressed (nothing ticked): the first part. */
    firstRowFocus: FocusRequester? = null,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val s = LocalStrings.current
    val rows = remember(sections) { ordered(sections) }
    val empty = measured && figures.app <= 0
    val donut = when {
        landscape -> 144.dp
        form == StorageForm.Tv -> 160.dp
        else -> 176.dp
    }
    // A part that is not ticked draws at 30 per cent; a part that is a mix of items, ticked.
    val dim = remember(rows, picks) {
        rows.filter { FreeUpReview.tick(picks, it) == FreeUpReview.Tick.Off }.map { it.group.part }.toSet()
    }
    Column(
        modifier.fillMaxWidth().widthIn(max = ContentMax),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (landscape) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Donut(figures, measured, empty, donut, dim)
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) { HeaderWords(figures, measured, empty, Alignment.Start) }
            }
        } else {
            Donut(figures, measured, empty, donut, dim)
            Spacer(Modifier.height(16.dp))
            HeaderWords(figures, measured, empty, Alignment.CenterHorizontally)
        }
        Spacer(Modifier.height(24.dp))
        when {
            !measured -> MeasuringRows(onRetry)
            empty -> Text(
                s.storageUsageEmpty,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).liveMessage(),
            )
            else -> Parts(figures, rows, picks, onPicks, onClear, onChoose, form, busy, result, clearFocus, firstRowFocus)
        }
        below()
    }
}

/**
 * Downloads' top line, on the phone and the desktop: what TMPlayer uses, what is free, and Free up
 * space, with a thin bar of TMPlayer's parts under them. Short, so the videos start on the first
 * screen; the chart is in the review it opens.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun StorageLine(
    figures: StorageChart.Figures,
    measured: Boolean,
    onFreeUp: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    result: String? = null,
) {
    val s = LocalStrings.current
    val f = s.formatter
    val share = if (measured && figures.app > 0) StorageChart.deviceShare(figures) else null
    val used = when {
        !measured -> s.storageUsageTitle
        share == null -> f.bytes(figures.app.coerceAtLeast(0))
        else -> s.storageUsageLine(
            size = f.bytes(figures.app),
            percent = if (share.tiny) s.storageUsageShareUnderOne else storageSharePercent(share.fraction, f),
        )
    }
    Column(modifier.fillMaxWidth()) {
        // The button drops to its own line when the words need the whole width (large text).
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        ) {
            Column(Modifier.align(Alignment.CenterVertically).padding(vertical = 4.dp)) {
                Text(used, style = MaterialTheme.typography.titleSmall, color = Tone.text)
                val under = when {
                    busy -> s.downloadsReviewFreeing
                    result != null -> result
                    measured && figures.deviceTotal > 0 -> s.downloadsStorageFree(free = f.bytes(figures.deviceFree), total = f.bytes(figures.deviceTotal))
                    else -> null
                }
                if (under != null) Text(under, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.liveMessage())
            }
            TextButton(
                onClick = onFreeUp,
                enabled = !busy,
                modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 48.dp).testTag("storage-free-up"),
                colors = ButtonDefaults.textButtonColors(contentColor = Tone.accent, disabledContentColor = Tone.muted),
            ) {
                Text(s.downloadsFreeUpSpace, style = MaterialTheme.typography.labelLarge)
            }
        }
        StorageBar(figures, measured, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp))
    }
}

/**
 * The round chart, straightened: TMPlayer's own parts across the card, in the ring's order, colours
 * and minimum slice ([StorageChart.appSlices]). A bare track until [measured] and when nothing is
 * stored, so the card never changes height. The words above say it all, so a screen reader skips it.
 */
@Composable
private fun StorageBar(figures: StorageChart.Figures, measured: Boolean, modifier: Modifier = Modifier) {
    val slices = remember(figures, measured) { if (measured) StorageChart.appSlices(figures) else emptyList() }
    val colours = StorageChart.Part.entries.associateWith { storagePartColor(it) }
    val track = Tone.surfaceHigh
    Spacer(
        modifier
            .fillMaxWidth()
            .height(PART_BAR_HEIGHT)
            .clearAndSetSemantics { testTag = "storage-bar" }
            .drawBehind {
                val end = CornerRadius(size.height / 2f)
                if (slices.isEmpty()) {
                    drawRoundRect(track, cornerRadius = end)
                    return@drawBehind
                }
                val inner = CornerRadius(2.dp.toPx())
                val rtl = layoutDirection == LayoutDirection.Rtl
                val spans = storageBarSpans(slices, size.width, gap = 2.dp.toPx(), least = 2.dp.toPx())
                spans.forEachIndexed { i, span ->
                    val x = if (rtl) size.width - span.start - span.width else span.start
                    val first = if (i == 0) end else inner
                    val last = if (i == spans.lastIndex) end else inner
                    val left = if (rtl) last else first
                    val right = if (rtl) first else last
                    val shape = RoundRect(x, 0f, x + span.width, size.height, left, right, right, left)
                    drawPath(Path().apply { addRoundRect(shape) }, colours.getValue(slices[i].part))
                }
            },
    )
}

/** Where one part of the bar starts, from the reading edge, and how wide it is, in pixels. */
internal data class BarSpan(val start: Float, val width: Float)

/**
 * [slices] laid across [width] with [gap] between them: each takes its sweep / 360 of what the
 * gaps leave. Too narrow for [least] per part beside the gaps, the gaps go, so nothing overflows.
 */
internal fun storageBarSpans(slices: List<StorageChart.Slice>, width: Float, gap: Float, least: Float): List<BarSpan> {
    val between = if (width - gap * (slices.size - 1) < least * slices.size) 0f else gap
    val room = (width - between * (slices.size - 1)).coerceAtLeast(0f)
    var at = 0f
    return slices.map { slice ->
        val span = BarSpan(at, room * slice.sweepDeg / 360f)
        at += span.width + between
        span
    }
}

/** The ring and its words, at the head of Free up space's review. */
@Composable
fun StorageChartHeader(figures: StorageChart.Figures, measured: Boolean, modifier: Modifier = Modifier) {
    val empty = measured && figures.app <= 0
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Donut(figures, measured, empty, 144.dp, emptySet())
        Spacer(Modifier.height(12.dp))
        HeaderWords(figures, measured, empty, Alignment.CenterHorizontally)
    }
}

/** The parts worth listing, the biggest first; Downloads, which is never ticked for the viewer, last. */
internal fun ordered(sections: List<FreeUpReview.Section>): List<FreeUpReview.Section> =
    FreeUpReview.shown(sections).sortedWith(
        compareBy<FreeUpReview.Section> { it.group == FreeUpReview.Group.Downloads }.thenByDescending { it.bytes },
    )

/** The widest the content stands on a tablet, a pane or the desktop. */
private val ContentMax = 560.dp

@Composable
private fun Donut(figures: StorageChart.Figures, measured: Boolean, empty: Boolean, size: Dp, dim: Set<StorageChart.Part>) {
    val f = LocalStrings.current.formatter
    val band = Dp(28f * size.value / 176f)
    val hole = size - band * 2
    Box(Modifier.size(size).testTag("usage-donut"), contentAlignment = Alignment.Center) {
        StorageRing(figures, measured, size, appOnly = true, dim = dim, style = RingStyle(band, Dp(2f), Dp(4f)))
        if (measured) {
            val (number, unit) = splitSize(f.bytes(figures.app.coerceAtLeast(0)))
            Centre(number, unit, hole, Modifier.testTag("usage-hole"))
        }
    }
}

/** "3.4 GB" as "3.4" and "GB": split at the last space, whole where the language has none. */
internal fun splitSize(text: String): Pair<String, String> {
    val at = text.lastIndexOf(' ')
    return if (at <= 0) text to "" else text.substring(0, at) to text.substring(at + 1)
}

/**
 * The total in the donut's hole: the figure in the display style and the unit under it, the font
 * scale held to 1.3 so it cannot outgrow the hole, and the figure shrunk to fit as far as 14 sp
 * (a terabyte total, a long locale).
 */
@Composable
private fun Centre(number: String, unit: String, hole: Dp, modifier: Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_CENTRE_FONT_SCALE))) {
        val base = MaterialTheme.typography.displaySmall.merge(Tabular)
        var size by remember(number) { mutableStateOf(base.fontSize) }
        Column(modifier.widthIn(max = hole * 0.86f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                number,
                style = base.copy(fontSize = size, lineHeight = size * 1.1f),
                color = Tone.text,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { if (it.getLineRight(0) > it.size.width + 1f && size.value > MIN_CENTRE_SP) size = (size.value * 0.9f).coerceAtLeast(MIN_CENTRE_SP).sp },
                modifier = Modifier.testTag("usage-centre"),
            )
            if (unit.isNotEmpty()) {
                Text(
                    unit,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Tone.muted,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The title, the device share line and its bar. */
@Composable
private fun HeaderWords(figures: StorageChart.Figures, measured: Boolean, empty: Boolean, align: Alignment.Horizontal) {
    val s = LocalStrings.current
    val f = s.formatter
    val share = if (measured && !empty) StorageChart.deviceShare(figures) else null
    val centred = align == Alignment.CenterHorizontally
    Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Text(
            s.storageUsageTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = Tone.text,
            textAlign = if (centred) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.padding(horizontal = if (centred) 16.dp else 0.dp),
        )
        if (!measured) {
            Spacer(Modifier.height(4.dp))
            TextLineSkeleton(rememberShimmer(), MaterialTheme.typography.bodyMedium, Modifier.width(220.dp), fraction = 0.9f)
        } else if (share != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (share.tiny) {
                    s.storageUsageDeviceShareTiny
                } else {
                    s.storageUsageDeviceShare(percent = storageSharePercent(share.fraction, f))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                textAlign = if (centred) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.padding(horizontal = if (centred) 16.dp else 0.dp).liveMessage(),
            )
            Spacer(Modifier.height(12.dp))
            ShareBar(share.fraction)
        }
    }
}

/** "2.7%" under ten per cent, "27%" from there on. */
fun storageSharePercent(fraction: Double, f: com.tmplayer.i18n.LocaleFormatter): String {
    val percent = fraction * 100
    return if (percent < 10) f.decimal(percent, 1) + "%" else f.percent(fraction)
}

/** The thin bar of the device share: 200 x 4 dp, and a share above nothing is never under 4 dp wide. */
@Composable
private fun ShareBar(fraction: Double) {
    val full = BAR_WIDTH
    val fill = if (fraction <= 0.0) 0.dp else (full * fraction.toFloat()).coerceIn(BAR_HEIGHT, full)
    Box(
        Modifier
            .size(full, BAR_HEIGHT)
            .clip(CircleShape)
            .background(Tone.surfaceHigh)
            .clearAndSetSemantics { },
    ) {
        Box(Modifier.size(fill, BAR_HEIGHT).background(Tone.accent, CircleShape))
    }
}

/** The category card, Clear, Choose videos and the caption. */
@Composable
private fun Parts(
    figures: StorageChart.Figures,
    rows: List<FreeUpReview.Section>,
    picks: FreeUpReview.Picks,
    onPicks: (FreeUpReview.Picks) -> Unit,
    onClear: () -> Unit,
    onChoose: () -> Unit,
    form: StorageForm,
    busy: Boolean,
    result: String?,
    clearFocus: FocusRequester?,
    firstRowFocus: FocusRequester?,
) {
    val s = LocalStrings.current
    val percents = remember(figures) { StorageChart.appPercents(figures) }
    val tv = form == StorageForm.Tv
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        rows.forEachIndexed { index, section ->
            PartRow(
                section = section,
                tick = FreeUpReview.tick(picks, section),
                percent = percents[section.group.part],
                place = GroupPlace(first = index == 0, last = index == rows.lastIndex),
                form = form,
                onToggle = { onPicks(FreeUpReview.toggleGroup(picks, section)) },
                focus = if (index == 0) firstRowFocus else null,
            )
        }
        Spacer(Modifier.height(16.dp))
        val canClear = FreeUpReview.canClear(picks, rows)
        ReviewButton(
            label = when {
                busy -> s.downloadsReviewFreeing
                canClear -> s.storageUsageClear(size = s.formatter.bytes(FreeUpReview.clearBytes(picks, rows)))
                else -> s.storageUsageClearNothing
            },
            icon = null,
            onClick = onClear,
            kind = ButtonKind.Primary,
            enabled = canClear && !busy,
            busy = busy,
            large = tv,
            press = true,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CLEAR_HEIGHT)
                .testTag("usage-clear")
                .then(if (clearFocus != null) Modifier.focusRequester(clearFocus) else Modifier),
        )
        if (result != null && !busy) {
            Text(
                result,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).liveMessage(),
            )
        }
        TextButton(
            onClick = onChoose,
            enabled = !busy,
            modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("usage-choose"),
            colors = ButtonDefaults.textButtonColors(contentColor = Tone.accent, disabledContentColor = Tone.muted),
        ) {
            Text(s.storageUsageChoose, style = MaterialTheme.typography.labelLarge)
        }
        Text(
            s.downloadsFreeUpSpaceNote,
            style = MaterialTheme.typography.bodySmall,
            color = Tone.muted,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/**
 * One part: its tick circle in the part's hue, its name, and at the end its size over its share
 * of TMPlayer's total. The whole row toggles. A part whose items are all in use is muted, cannot
 * be ticked, and says why on a second line. Under a remote the row fills with the focus colour.
 */
@Composable
private fun PartRow(
    section: FreeUpReview.Section,
    tick: FreeUpReview.Tick,
    percent: StorageChart.AppPercent?,
    place: GroupPlace,
    form: StorageForm,
    onToggle: () -> Unit,
    focus: FocusRequester? = null,
) {
    val s = LocalStrings.current
    val f = s.formatter
    val part = section.group.part
    val hue = storagePartColor(part)
    val locked = FreeUpReview.allLocked(section)
    val enabled = section.tickable
    val tv = form == StorageForm.Tv
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val lit = tv && focused
    val shape = groupedCardShape(place)
    val state = when (tick) {
        FreeUpReview.Tick.On -> ToggleableState.On
        FreeUpReview.Tick.Off -> ToggleableState.Off
        FreeUpReview.Tick.Some -> ToggleableState.Indeterminate
    }
    val haptic = rememberToggleTick()
    val size = f.bytes(if (locked) section.items.sumOf { it.bytes.coerceAtLeast(0) } else section.freeable)
    val ink = if (lit) Tone.onFocusFill else Tone.text
    val quiet = if (lit) Tone.onFocusFill else Tone.muted
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("usage-row")
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .groupedCard(place, enabled = enabled)
            .focusRing(focused, shape)
            .then(if (lit) Modifier.background(Tone.focusFill, shape) else Modifier)
            .tvPressScale(interactions)
            .triStateToggleable(
                state = state,
                interactionSource = interactions,
                indication = androidx.compose.foundation.LocalIndication.current,
                enabled = enabled,
                role = Role.Checkbox,
                onClick = {
                    haptic(state != ToggleableState.On)
                    onToggle()
                },
            )
            .heightIn(min = ROW_HEIGHT)
            .alpha(if (enabled) 1f else 0.6f)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TickCircle(hue, state)
        Spacer(Modifier.width(16.dp))
        val stacked = LocalDensity.current.fontScale >= 1.5f
        val figures: @Composable (Alignment.Horizontal) -> Unit = { align ->
            Column(horizontalAlignment = align) {
                Text(
                    size,
                    // A size reads "1.77 GB" in every language, not "GB 1.77" inside a right to left line.
                    style = MaterialTheme.typography.bodyMedium.merge(Tabular).copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                    color = ink,
                    maxLines = 1,
                    modifier = Modifier.testTag("usage-size"),
                )
                if (percent != null) {
                    Text(
                        if (percent.underOne) s.storageUsageShareUnderOne else f.percent(percent.percent / 100.0),
                        style = MaterialTheme.typography.bodySmall.merge(Tabular),
                        color = quiet,
                        maxLines = 1,
                        modifier = Modifier.testTag("usage-percent"),
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            // The name wraps at word boundaries; at a large font the figures drop under it so it keeps the full width.
            Text(
                storagePartName(part),
                style = MaterialTheme.typography.bodyLarge,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (locked) {
                val lock = section.items.firstNotNullOfOrNull { it.lock }
                Text(
                    when (lock) {
                        FreeUpReview.Lock.Downloading -> s.downloadsReviewLockedDownloading
                        FreeUpReview.Lock.Playing -> s.downloadsReviewLockedPlaying
                        null -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (lit) Tone.onFocusFill else Tone.caution,
                    maxLines = 2,
                )
            }
            if (stacked) figures(Alignment.Start)
        }
        if (!stacked) {
            Spacer(Modifier.width(12.dp))
            figures(Alignment.End)
        }
    }
}

/**
 * The tick: a 24 dp circle, filled in the part's hue under a white 16 dp check when ticked (a dash
 * when only some of its items are), else a 2 dp ring in the hue. The fill takes [Motion.Role.Fade];
 * where motion is not allowed it lands at once.
 */
@Composable
private fun TickCircle(hue: androidx.compose.ui.graphics.Color, state: ToggleableState) {
    val on = state != ToggleableState.Off
    val fill by animateFloatAsState(
        if (on) 1f else 0f,
        Motion.enter(Motion.Role.Fade, if (rememberStorageMotion()) Effects.Full else Effects.Off),
        label = "tick",
    )
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .border(2.dp, hue, CircleShape)
            .background(hue.copy(alpha = hue.alpha * fill)),
        contentAlignment = Alignment.Center,
    ) {
        if (state == ToggleableState.Indeterminate) {
            Box(Modifier.size(10.dp, 2.dp).alpha(fill).background(androidx.compose.ui.graphics.Color.White, CircleShape))
        } else {
            Icon(TmIcons.Check, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White.copy(alpha = fill), modifier = Modifier.size(16.dp))
        }
    }
}

/** Whether Storage use's slices and ticks may move: Reduce motion, system animations, a low-end device and the television all say no. */
@Composable
internal fun rememberStorageMotion(): Boolean = com.tmplayer.ui.theme.rememberMotionAllowed() && !Motion.television

/** The card while measuring: three skeleton rows, and after a few seconds the still-loading line. */
@Composable
private fun MeasuringRows(onRetry: (() -> Unit)?) {
    val stalled = rememberSkeletonStalled(key = "storage-usage")
    val shimmer = rememberShimmer(raised = true)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("usage-skeleton")) {
        repeat(3) { index ->
            Row(
                Modifier.fillMaxWidth().groupedCard(GroupPlace(first = index == 0, last = index == 2), enabled = false).heightIn(min = ROW_HEIGHT).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBox(shimmer, Modifier.size(24.dp), CircleShape)
                Spacer(Modifier.width(16.dp))
                TextLineSkeleton(shimmer, MaterialTheme.typography.bodyLarge, Modifier.weight(1f), fraction = 0.6f)
                Spacer(Modifier.width(12.dp))
                TextLineSkeleton(shimmer, MaterialTheme.typography.bodyMedium, Modifier.width(48.dp))
            }
        }
        if (stalled) {
            Spacer(Modifier.height(16.dp))
            StillLoadingLine(onRetry)
        }
    }
}

private const val MAX_CENTRE_FONT_SCALE = 1.3f
private const val MIN_CENTRE_SP = 14f
private val BAR_WIDTH = 200.dp
private val BAR_HEIGHT = 4.dp
private val PART_BAR_HEIGHT = 8.dp
private val ROW_HEIGHT = 56.dp
private val CLEAR_HEIGHT = 52.dp
