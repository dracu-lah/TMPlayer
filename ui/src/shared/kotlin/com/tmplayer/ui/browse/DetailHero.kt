package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.online.withProviderScore
import com.tmplayer.ui.components.ArtBackdrop
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.LocalSheetHost
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.SwapIcon
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.rememberToggleTick
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Danger
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import com.tmplayer.ui.theme.focusFillOver
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.focusRing
import com.tmplayer.ui.theme.focusRingOnSameFill
import kotlin.math.roundToInt

/*
 * The pieces a title page is built from, shared by a video's detail page and a show's page on
 * every platform: the backdrop with its long fades, the facts line with dots between, the one
 * bright Play pill, the round actions beside it, and a synopsis that opens on a press.
 *
 * Everything here stays TMPlayer's: the accent is the app's own, the facts are the file's
 * (quality, size, the chat it came from), and nothing scores or ranks a title.
 */

/** One fact on a title page's facts line: plain text, or [chip] for the quality, outlined. */
@Immutable
internal data class Fact(val text: String, val chip: Boolean = false, val accent: Boolean = false)

/**
 * "2024 · 1h 52m · [1080p] · 1.8 GB · Film Club": the facts in labelLarge with a small dot between
 * each, wrapping a whole fact at a time. A dot only ever sits between two facts on the same line,
 * never at the start or the end of one. The quality sits in an outline, as the one fact that tells
 * two copies of a film apart.
 */
@Composable
internal fun FactLine(
    facts: List<Fact>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelLarge,
    centered: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
) {
    val cleanFacts = remember(facts) { facts.filter { it.text.isNotBlank() } }
    if (cleanFacts.isEmpty() || maxLines <= 0) return
    val dot = Tone.muted
    Layout(
        modifier = modifier.then(if (centered) Modifier.fillMaxWidth() else Modifier),
        content = {
            cleanFacts.forEach { fact ->
                Box(Modifier.size(4.dp).clip(CircleShape).background(dot))
                if (fact.chip) {
                    Text(
                        fact.text,
                        style = style,
                        color = Tone.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .border(1.dp, Tone.muted.copy(alpha = 0.6f), RoundedCornerShape(Corner.ExtraSmall))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                } else {
                    Text(
                        fact.text,
                        style = style,
                        color = if (fact.accent) Tone.accent else Tone.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val lineGap = 6.dp.roundToPx()
        val max = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val dots = measurables.filterIndexed { at, _ -> at % 2 == 0 }.map { it.measure(loose) }
        val texts = measurables.filterIndexed { at, _ -> at % 2 == 1 }.map { it.measure(loose) }
        // Each fact's line and x, and whether its dot shows (only after another fact on its line).
        val lines = mutableListOf(mutableListOf<Int>())
        val xs = IntArray(texts.size)
        val dotted = BooleanArray(texts.size)
        var x = 0
        for (at in texts.indices) {
            val text = texts[at]
            val lead = gap + dots[at].width + gap
            if (x > 0 && x + lead + text.width > max) {
                if (lines.size >= maxLines) break
                lines.add(mutableListOf())
                x = 0
            }
            dotted[at] = x > 0
            xs[at] = if (dotted[at]) x + lead else 0
            x = xs[at] + text.width
            lines.last().add(at)
        }
        val heights = lines.map { line -> line.maxOf { texts[it].height } }
        val rowWidths = lines.map { line -> line.maxOf { xs[it] + texts[it].width }.coerceAtMost(max) }
        val contentWidth = rowWidths.maxOrNull() ?: 0
        val width = if (centered && constraints.hasBoundedWidth) max else contentWidth.coerceAtMost(max)
        val height = heights.sum() + lineGap * (lines.size - 1)
        layout(width, height) {
            var y = 0
            lines.forEachIndexed { row, line ->
                val h = heights[row]
                val rowStart = if (centered) ((width - rowWidths[row]) / 2).coerceAtLeast(0) else 0
                line.forEach { at ->
                    val text = texts[at]
                    val px = rowStart + xs[at]
                    text.placeRelative(px, y + (h - text.height) / 2)
                    if (dotted[at]) {
                        val d = dots[at]
                        d.placeRelative(px - gap - d.width, y + (h - d.height) / 2)
                    }
                }
                y += h + lineGap
            }
        }
    }
}

/**
 * Detail and series page primary action overload forwarding to the unified [HeroPill] in
 * `HeroPill.kt` ([Tone.primaryAction] / [Tone.onPrimaryAction], [PLAY_PILL_TAG] preserved).
 */
@Composable
fun HeroPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    large: Boolean = false,
    compact: Boolean = false,
) {
    HeroPill(
        label = label,
        onClick = onClick,
        modifier = modifier.testTag(PLAY_PILL_TAG),
        focus = focusRequester,
        icon = icon,
        compact = compact,
        large = large,
        showBusy = true,
    )
}

/**
 * One of the actions beside [HeroPill]. Under a finger or a pointer a 48 dp round button with its
 * label under it, the way a streaming app's secondary actions sit; on a television a quiet pill
 * with the icon and the label, which reads from a sofa and takes the focus fill as every other
 * control there does. [detail] is read out with the label, where the round button has no room
 * for it.
 */
@Composable
fun RoundAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    detail: String? = null,
    focusRequester: FocusRequester? = null,
    /** The word or two under the round button; [label] stays for the pill and for screen readers. */
    short: String = label,
    /**
     * A switch rather than a step: true for one that turns something on (Mark as watched, Add to
     * Watch later), false for one that turns it off, null for neither. A finger feels it tick.
     */
    toggles: Boolean? = null,
    /** A download under way, 0 to 1: a ring round the button fills as it goes. */
    progress: Float? = null,
    /**
     * A switch that is ON (Watched, Watch later): the round button is drawn filled in the accent
     * with its check or clock, and read out as pressed, so it looks like a button that is held in.
     */
    on: Boolean = false,
    /**
     * Its place held for a button that may still come (the trailer, while the title's extras are on
     * their way): laid out, not drawn, not reachable. It fades in where it stood once it is real.
     */
    ghost: Boolean = false,
    /** With [ghost]: it is still on its way, so a soft placeholder of the button stands in its place. */
    waiting: Boolean = false,
    /**
     * False for a button that only says how things stand (Downloaded): dimmed, and a press does
     * nothing. It stays reachable, so a remote whose focus was on Download keeps it there.
     */
    enabled: Boolean = true,
) {
    if (ghost && waiting) {
        Box(modifier) {
            RoundAction(label, icon, onClick, short = short, ghost = true)
            val shimmer = com.tmplayer.ui.components.rememberShimmer()
            if (isTouch()) {
                com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(48.dp), CircleShape)
            } else {
                com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.matchParentSize(), CircleShape)
            }
        }
        return
    }
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shown by animateFloatAsState(if (ghost) 0f else 1f, Motion.standard(), label = "roundActionShown")
    val modifier = modifier
        .graphicsLayer { alpha = shown }
        .then(if (ghost) Modifier.clearAndSetSemantics {} else Modifier)
    val requester = if (focusRequester != null && !ghost) Modifier.focusRequester(focusRequester) else Modifier
    val press: () -> Unit = if (enabled) onClick else ({})
    val off = if (enabled) Modifier else Modifier.semantics { disabled() }
    if (tv) {
        val ink = when {
            focused -> Tone.onFocusFill
            !enabled -> Tone.muted
            destructive -> Tone.danger
            else -> Tone.text
        }
        Row(
            modifier
                .then(requester)
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(
                    when {
                        focused && destructive -> Danger
                        focused -> Tone.focusFill
                        else -> Tone.surfaceHigh
                    },
                )
                .clickable(interactionSource = interactions, indication = null, enabled = !ghost, role = Role.Button, onClick = press)
                .then(off)
                .padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
        }
        return
    }
    val ink = when {
        !enabled -> Tone.muted
        destructive -> Tone.danger
        else -> Tone.text
    }
    val tick = rememberToggleTick()
    // Switched on it rests in the accent, which is also the focus fill in the dark theme: it keeps the
    // fill and the ring shows focus (focusFillOver, focusRingOnSameFill).
    val rest = if (on) Tone.selectedFill else Tone.surfaceHigh
    val fill by androidx.compose.animation.animateColorAsState(
        when {
            focused -> focusFillOver(rest)
            hovered && enabled -> Tone.hoverOverlay.compositeOver(rest)
            else -> rest
        },
        Motion.standard(Motion.Fast),
        label = "roundActionFill",
    )
    Column(
        modifier
            .then(requester)
            .width(RoundActionWidth)
            .clip(RoundedCornerShape(Corner.Medium))
            .clickable(interactionSource = interactions, indication = if (enabled) LocalIndication.current else null, enabled = !ghost, role = Role.Button) {
                if (enabled) {
                    toggles?.let(tick)
                    onClick()
                }
            }
            .then(
                if (ghost) {
                    Modifier
                } else {
                    Modifier.semantics {
                        contentDescription = listOfNotNull(label, detail).joinToString(". ")
                        if (on) selected = true
                    }
                },
            )
            .then(off)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .pressScale(interactions)
                .downloadRing(progress)
                .clip(CircleShape)
                .background(fill)
                .focusRingOnSameFill(focused, CircleShape, rest)
                .border(1.dp, if (focused || on) Color.Transparent else Tone.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // A switch's icon turns into its other one rather than blinking, so the press visibly
            // did something; on, it is filled in the accent, with the icon in its ink.
            SwapIcon(icon, if (focused) Tone.onFocusFill else if (on) Tone.onSelected else ink, size = 22.dp)
        }
        // Up to three lines, in type small enough for the longest word to fit the button's width:
        // in Malayalam "Mark as watched" ran past two lines, and German and French broke
        // "Herunterladen" and "Recommencer" in the middle of the word.
        CapFontScale(ROUND_CAPTION_MAX_SCALE) {
            Text(
                short,
                style = fitLongestWord(short, MaterialTheme.typography.labelSmall, RoundActionWidth),
                color = ink,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The most a round action's caption grows with the system font: its button is a fixed 72 dp, and "Download" broke at twice the font (phone audit, 2026-11-25). */
internal const val ROUND_CAPTION_MAX_SCALE = 1.3f

/** [content] with the system font scale held to at most [max]: for a caption under a control of a fixed size. */
@Composable
internal fun CapFontScale(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale.coerceAtMost(max)),
        content = content,
    )
}

/**
 * A ring over the round button's own outline while a download runs: the share done drawn in the
 * accent from the top, sweeping on smoothly between the updates rather than jumping, and fading in
 * as the Download button turns into the Cancel one. Nothing when [progress] is null.
 */
@Composable
internal fun Modifier.downloadRing(progress: Float?): Modifier {
    val shown by animateFloatAsState(if (progress != null) 1f else 0f, Motion.standard(Motion.Normal), label = "ringShown")
    val sweep by animateFloatAsState((progress ?: 0f).coerceIn(0f, 1f), Motion.standard(Motion.Slow), label = "ringSweep")
    val accent = Tone.accent
    val track = Tone.outline
    return drawWithContent {
        drawContent()
        if (shown <= 0f) return@drawWithContent
        val width = 2.5.dp.toPx()
        val inset = width / 2
        val arcSize = androidx.compose.ui.geometry.Size(size.width - width, size.height - width)
        val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke, alpha = shown)
        if (sweep > 0f) drawArc(accent, -90f, 360f * sweep, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke, alpha = shown)
    }
}

/**
 * An overview or a caption, cut to three lines under a finger and four on a television, with
 * "More" under it while it is cut. A press opens it whole and "Less" closes it. On a remote it is
 * a stop only while there is more to read, so a short one is not a dead step for the D-pad.
 *
 * With [holdLines] it takes all its lines and the "More" line's room whatever its length, so an
 * overview arriving in place of a caption (or a short one) moves nothing under it ([SynopsisSlot]).
 */
@Composable
fun Synopsis(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    lines: Int? = null,
    holdLines: Boolean = false,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val cutAt = lines ?: if (tv) 4 else 3
    var open by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Small)
    val pressable = cut || open
    val measurer = rememberTextMeasurer()
    val bodyStyle = androidx.compose.material3.LocalTextStyle.current.merge(style)
    Layout(
        modifier = modifier
            .playIsNextDown(LocalPlayFocus.current)
            .clip(shape)
            .background(if (focused) Tone.surfaceHigh else Color.Transparent)
            .focusRing(focused, shape, filled = false)
            .then(
                if (pressable) {
                    Modifier.clickable(interactionSource = interactions, indication = if (tv) null else LocalIndication.current, role = Role.Button) { open = !open }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp, horizontal = if (tv) 6.dp else 0.dp),
        content = {
            Text(
                text,
                style = style,
                color = Tone.text,
                maxLines = if (open) Int.MAX_VALUE else cutAt,
                minLines = if (holdLines && !open) cutAt else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (open) s.commonLess else s.commonMore,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = Tone.accent,
                // Held with nothing more to read: the room kept, the word neither shown nor read out.
                modifier = Modifier
                    .graphicsLayer { alpha = if (cut || open) 1f else 0f }
                    .then(if (pressable) Modifier else Modifier.clearAndSetSemantics {}),
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val body = measurables[0].measure(loose)
        // Whether the words run past their lines, worked out here rather than from the text's own
        // layout a frame later: "More" is in its place on the first frame, instead of arriving
        // under the words and pushing everything below it down by a line.
        if (!open) {
            val room = if (constraints.hasBoundedWidth) constraints.maxWidth else body.width
            val over = measurer.measure(
                text,
                bodyStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = cutAt,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = room),
            ).hasVisualOverflow
            if (over != cut) cut = over
        }
        val more = if (cut || open || holdLines) measurables[1].measure(loose) else null
        val gap = 2.dp.roundToPx()
        val width = maxOf(body.width, more?.width ?: 0)
        val height = body.height + (more?.let { gap + it.height } ?: 0)
        layout(width, height) {
            body.placeRelative(0, 0)
            more?.placeRelative(0, body.height + gap)
        }
    }
}

/**
 * Where the viewer stopped, under Play (T3.33): a thin progress line, "31 min left", and an
 * optional "Start over" text button. Nothing for a video never started, already finished, or
 * lacking both a known duration and a restart action.
 */
@Composable
internal fun ResumeLine(
    watched: WatchPoint?,
    finished: Boolean,
    durationSec: Int,
    modifier: Modifier = Modifier,
    onStartOver: (() -> Unit)? = null,
    centered: Boolean = false,
) {
    if (finished || watched == null || watched.positionMs <= 0L) return
    val s = LocalStrings.current
    val totalSec = when {
        watched.durationMs > 0 -> watched.durationMs / 1000L
        durationSec > 0 -> durationSec.toLong()
        else -> 0L
    }
    val leftSec = if (totalSec > 0L) (totalSec - watched.positionMs / 1000L).coerceAtLeast(1L) else 0L
    val fraction = when {
        watched.durationMs > 0 -> (watched.positionMs.toFloat() / watched.durationMs.toFloat()).coerceIn(0f, 1f)
        durationSec > 0 -> (watched.positionMs.toFloat() / (durationSec * 1000f)).coerceIn(0f, 1f)
        else -> 0f
    }
    if (totalSec <= 0L && onStartOver == null) return
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    if (centered) {
        Column(
            modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (totalSec > 0L && fraction > 0f) {
                ProgressLine(fraction, Modifier.width(RESUME_LINE))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                if (leftSec > 0L) {
                    Text(
                        s.browseTimeLeft(s.formatter.duration(leftSec)),
                        style = MaterialTheme.typography.labelLarge,
                        color = Tone.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onStartOver != null) {
                    if (leftSec > 0L) {
                        Box(Modifier.size(4.dp).clip(CircleShape).background(Tone.muted))
                    }
                    Text(
                        s.detailStartOver,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) Tone.onFocusFill else Tone.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                when {
                                    focused -> Tone.focusFill
                                    hovered -> Tone.hoverOverlay
                                    else -> Color.Transparent
                                },
                            )
                            .focusRing(focused, CircleShape)
                            .clickable(interactionSource = interactions, role = Role.Button, onClick = onStartOver)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    } else {
        Row(
            modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (totalSec > 0L && fraction > 0f) {
                ProgressLine(fraction, Modifier.width(RESUME_LINE))
            }
            if (leftSec > 0L) {
                Text(
                    s.browseTimeLeft(s.formatter.duration(leftSec)),
                    style = MaterialTheme.typography.labelLarge,
                    color = Tone.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (onStartOver != null) {
                Text(
                    s.detailStartOver,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) Tone.onFocusFill else Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            when {
                                focused -> Tone.focusFill
                                hovered -> Tone.hoverOverlay
                                else -> Color.Transparent
                            },
                        )
                        .focusRing(focused, CircleShape)
                        .clickable(interactionSource = interactions, role = Role.Button, onClick = onStartOver)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Primary label for the detail Play pill (T3.33): "Resume" (never carrying a clock inside),
 * "Play again" for a finished video, or "Play".
 */
internal fun detailPrimaryLabel(
    row: DetailRow,
    watched: WatchPoint?,
    finished: Boolean,
    s: Messages,
): String = when {
    !row.enabled || row.action == DetailAction.PlayInTmPlayer -> row.label
    !finished && (row.action == DetailAction.Resume || (watched != null && watched.positionMs > 0L)) -> s.commonResume
    finished && row.action == DetailAction.Play -> s.browsePlayAgain
    row.action == DetailAction.Play || row.action == DetailAction.Resume -> s.commonPlay
    else -> row.label
}

/** Picks the one primary rating score for a compact detail badge row, or null when unscored. */
internal fun primaryScoreOf(
    extras: com.tmplayer.online.MetaExtras?,
    provider: MetaProvider = MetaProvider.Tmdb,
): MetaScore? {
    extras ?: return null
    val all = extras.withProviderScore(provider).scores
    return all.firstOrNull { it.source == ScoreSource.Imdb }
        ?: all.firstOrNull { it.source == ScoreSource.Tmdb }
        ?: all.firstOrNull()
}

/**
 * Single clean badge row for portrait phone detail: primary rating chip (e.g. `8.6`) + quality chip
 * (e.g. `1080p`), holding a fixed 26 dp height while [hold] is active so late score arrival never
 * shifts Play, and collapsing completely on lean unmatched videos.
 */
@Composable
internal fun HeroBadgeRow(
    score: MetaScore?,
    quality: String?,
    hold: Boolean,
    waiting: Boolean,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    if (score == null && quality == null && !hold) return
    val s = LocalStrings.current
    Row(
        modifier
            .then(if (centered) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(
            8.dp,
            if (centered) Alignment.CenterHorizontally else Alignment.Start,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (score != null) {
            val whole = score.value.roundToInt()
            val percent = score.source == ScoreSource.RottenTomatoes || score.source == ScoreSource.AniList
            val text = when {
                percent -> s.formatter.percent((whole + 0.5) / 100.0)
                score.outOfHundred -> s.formatter.number(whole)
                else -> s.formatter.decimal(score.value, 1)
            }
            val site = when (score.source) {
                ScoreSource.Imdb -> "IMDb"
                ScoreSource.RottenTomatoes -> "Rotten Tomatoes"
                ScoreSource.Metacritic -> "Metacritic"
                ScoreSource.Tmdb -> "TMDB"
                ScoreSource.AniList -> "AniList"
                ScoreSource.TvMaze -> "TVmaze"
            }
            val spoken = when {
                percent -> s.metadataScorePerCent(site = site, score = s.formatter.number(whole))
                score.outOfHundred -> s.metadataScoreOutOfHundred(site = site, score = text)
                else -> s.metadataScoreOutOfTen(site = site, score = text)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(RATING_BADGE_GREEN)
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        } else if (hold && waiting && quality == null) {
            SkeletonBox(
                rememberShimmer(),
                Modifier.width(96.dp).height(22.dp),
                RoundedCornerShape(6.dp),
            )
        }
        if (quality != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Tone.surfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    quality,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.text,
                    maxLines = 1,
                )
            }
        }
    }
}

private val RATING_BADGE_GREEN = Color(0xFF1F8A3B)

/**
 * Round secondary icon button placed right beside [HeroPill] on compact touch detail (Download /
 * Cancel / Downloaded, and the upright row's Watch later, Watched and More), wearing the live
 * download progress ring.
 */
@Composable
internal fun SecondaryRoundIconButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    progress: Float? = null,
    enabled: Boolean = true,
    on: Boolean = false,
    caption: String? = null,
    toggles: Boolean? = null,
) {
    val tick = rememberToggleTick()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val playHaptics = rememberHaptics()
    val rest = if (on) Tone.selectedFill else Tone.surfaceHigh
    val fill by androidx.compose.animation.animateColorAsState(
        when {
            focused -> focusFillOver(rest)
            hovered && enabled -> Tone.hoverOverlay.compositeOver(rest)
            else -> rest
        },
        Motion.standard(Motion.Fast),
        label = "secondaryRoundFill",
    )
    val ink = when {
        focused -> Tone.onFocusFill
        on -> Tone.onSelected
        !enabled -> Tone.muted
        else -> Tone.text
    }
    // With a caption the button is a stadium that wears its words (the phone Series page's
    // "Download season" was a bare icon); it grows in height for a long translation, so it wraps.
    val shape = if (caption == null) CircleShape else RoundedCornerShape(HERO_COMPACT_HEIGHT / 2)
    Box(
        modifier
            .then(if (caption == null) Modifier.size(HERO_COMPACT_HEIGHT) else Modifier.heightIn(min = HERO_COMPACT_HEIGHT))
            .pressScale(interactions)
            .downloadRing(progress)
            .clip(shape)
            .background(fill)
            .focusRingOnSameFill(focused, shape, rest)
            .border(1.dp, if (focused || on) Color.Transparent else Tone.outline, shape)
            .clickable(
                interactionSource = interactions,
                indication = if (enabled) LocalIndication.current else null,
                role = Role.Button,
                onClick = {
                    if (enabled) {
                        if (toggles != null) tick(toggles) else playHaptics(Haptic.Tap)
                        onClick()
                    }
                },
            )
            .semantics {
                contentDescription = listOfNotNull(label, detail).joinToString(". ")
                if (on) selected = true
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (caption == null) {
            SwapIcon(icon, ink, size = 22.dp)
        } else {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SwapIcon(icon, ink, size = 22.dp)
                CapFontScale(ROUND_CAPTION_MAX_SCALE) {
                    Text(
                        caption,
                        style = MaterialTheme.typography.labelLarge,
                        color = ink,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
    }
}

/** Test tag of each action of the bar below Play: this and the action's key ("more-overflow" for More). */
const val PRIORITY_ACTION_TAG_PREFIX = "detail-action-"

/** The most actions the bar below Play shows, More included: the rest live in the More sheet. */
internal const val MAX_PRIORITY_ACTIONS = 4

/** One item in [FlatPriorityActionRow]. */
internal data class PriorityActionItem(
    val key: Any,
    val label: String,
    val short: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val detail: String? = null,
    val toggles: Boolean? = null,
    val on: Boolean = false,
    val enabled: Boolean = true,
    val ghost: Boolean = false,
    val waiting: Boolean = false,
    /** Put on the action so focus can be handed back to it (More, once its sheet closes). */
    val focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
)

/**
 * Single clean flat row of at most 4 top-priority actions right below Play (Requirement 2, T3.33):
 * each action draws its icon above a single-line short label with equal weight or balanced spacing,
 * staying on one horizontal line even at 1.3x font scale.
 */
@Composable
internal fun FlatPriorityActionRow(
    items: List<PriorityActionItem>,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.CenterHorizontally,
) {
    if (items.isEmpty()) return
    val shown = remember(items) { items.take(MAX_PRIORITY_ACTIONS) }
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, align),
        verticalAlignment = Alignment.Top,
    ) {
        shown.forEach { item ->
            androidx.compose.runtime.key(item.key) {
                FlatPriorityAction(
                    item = item,
                    modifier = Modifier.weight(1f, fill = false).widthIn(min = 68.dp, max = 92.dp),
                )
            }
        }
    }
}

@Composable
private fun FlatPriorityAction(
    item: PriorityActionItem,
    modifier: Modifier = Modifier,
) {
    if (item.ghost && item.waiting) {
        Column(
            modifier.padding(vertical = 6.dp).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SkeletonBox(rememberShimmer(), Modifier.size(24.dp), CircleShape)
            SkeletonBox(rememberShimmer(), Modifier.width(44.dp).height(10.dp), RoundedCornerShape(4.dp))
        }
        return
    }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val tick = rememberToggleTick()
    val shownAlpha by animateFloatAsState(if (item.ghost) 0f else 1f, Motion.standard(), label = "flatActionShown")
    val ink = when {
        focused -> Tone.onFocusFill
        !item.enabled -> Tone.muted
        else -> Tone.text
    }
    Column(
        modifier
            .graphicsLayer { alpha = shownAlpha }
            .then(if (item.ghost) Modifier.clearAndSetSemantics {} else Modifier)
            .then(item.focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .testTag(PRIORITY_ACTION_TAG_PREFIX + item.key)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(Corner.Medium))
            .background(
                when {
                    focused -> Tone.focusFill
                    hovered && item.enabled && !item.ghost -> Tone.hoverOverlay
                    else -> Color.Transparent
                },
            )
            .focusRing(focused, RoundedCornerShape(Corner.Medium))
            .clickable(
                interactionSource = interactions,
                indication = if (item.enabled && !item.ghost) LocalIndication.current else null,
                enabled = !item.ghost,
                role = Role.Button,
            ) {
                if (item.enabled && !item.ghost) {
                    item.toggles?.let(tick)
                    item.onClick()
                }
            }
            .then(
                if (item.ghost) {
                    Modifier
                } else {
                    Modifier.semantics {
                        contentDescription = listOfNotNull(item.label, item.detail).joinToString(". ")
                        if (item.on) selected = true
                        if (!item.enabled) disabled()
                    }
                },
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
                .pressScale(interactions)
                .then(
                    if (item.on && !focused) {
                        Modifier.clip(CircleShape).background(Tone.selectedFill)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            SwapIcon(
                item.icon,
                if (focused) Tone.onFocusFill else if (item.on) Tone.onSelected else ink,
                size = if (item.on && !focused) 18.dp else 22.dp,
            )
        }
        CapFontScale(ROUND_CAPTION_MAX_SCALE) {
            Text(
                item.short,
                style = fitLongestWord(item.short, MaterialTheme.typography.labelMedium, 76.dp),
                color = ink,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Overflow bottom sheet / dialog for Detail and Series secondary actions (`Add to list`,
 * `Open in chat`, `Fix match`, `Not same`, `Open with`, `Only mine`, `Keep next`,
 * `Download season`, `Report`, `File details`, etc.).
 */
@Composable
internal fun DetailMoreSheet(
    title: String,
    rows: List<DetailRow>,
    onDismiss: () -> Unit,
    fileDetails: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    val sheet = LocalSheetHost.current?.takeIf { isTouch() }
    var showingDetails by remember { mutableStateOf(false) }
    val detailsWasOpen = remember { androidx.compose.runtime.mutableStateOf(false) }
    // A remote or a keyboard lands on the first line as the dialog opens; Back closes it ([onDismiss]).
    val firstLine = remember { androidx.compose.ui.focus.FocusRequester() }
    val detailsLine = remember { androidx.compose.ui.focus.FocusRequester() }
    val backPill = remember { androidx.compose.ui.focus.FocusRequester() }
    // Back inside the file facts returns to the list (a sub-page closes first), then closes the dialog.
    val back: () -> Unit = { if (showingDetails) showingDetails = false else onDismiss() }
    if (sheet == null) {
        LaunchedEffect(showingDetails) {
            requestFocusWhenReady(
                when {
                    showingDetails -> backPill
                    detailsWasOpen.value -> detailsLine
                    else -> firstLine
                },
            )
            detailsWasOpen.value = showingDetails
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (showingDetails) s.detailHeading else title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showingDetails) {
                    val pillShape = CircleShape
                    val pillInteractions = remember { MutableInteractionSource() }
                    val pillFocused by pillInteractions.collectIsFocusVisibleAsState()
                    Text(
                        s.commonBack,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (pillFocused) Tone.onFocusFill else Tone.text,
                        modifier = Modifier
                            .focusRequester(backPill)
                            .clip(pillShape)
                            .background(if (pillFocused) Tone.focusFill else Color.Transparent)
                            .focusRing(pillFocused, pillShape)
                            .clickable(interactionSource = pillInteractions, indication = LocalIndication.current, role = Role.Button) { showingDetails = false }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            if (showingDetails && fileDetails != null) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    fileDetails()
                }
            } else {
                rows.forEachIndexed { index, row ->
                    DetailMoreLine(
                        modifier = if (index == 0) Modifier.focusRequester(firstLine) else Modifier,
                        label = row.label,
                        icon = row.roundIcon,
                        detail = row.detail,
                        destructive = row.destructive,
                        enabled = row.enabled,
                        on = row.on,
                        onClick = {
                            onDismiss()
                            row.onSelect()
                        },
                    )
                }
                if (fileDetails != null) {
                    DetailMoreLine(
                        modifier = Modifier.focusRequester(detailsLine).then(if (rows.isEmpty()) Modifier.focusRequester(firstLine) else Modifier),
                        label = s.detailHeading,
                        icon = TmIcons.Info,
                        detail = null,
                        destructive = false,
                        enabled = true,
                        on = false,
                        onClick = { showingDetails = true },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (sheet != null) {
        sheet.Sheet(onDismiss = onDismiss, fullScreen = false) {
            content()
        }
    } else {
        BackHandler(enabled = showingDetails) { showingDetails = false }
        val cardBody: @Composable () -> Unit = {
            Column(
                Modifier
                    .widthIn(min = 280.dp, max = 440.dp)
                    .heightIn(max = 560.dp)
                    .clip(Floating.DialogShape)
                    .background(FloatingTone.dialog)
                    .border(floatingBorder(), Floating.DialogShape),
            ) {
                content()
            }
        }
        if (LocalMenuCardInline.current) {
            cardBody()
        } else {
            androidx.compose.ui.window.Dialog(onDismissRequest = back) {
                cardBody()
            }
        }
    }
}

@Composable
private fun DetailMoreLine(
    modifier: Modifier = Modifier,
    label: String,
    icon: ImageVector,
    detail: String?,
    destructive: Boolean,
    enabled: Boolean,
    on: Boolean,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val ink = when {
        focused -> Tone.onFocusFill
        !enabled -> Tone.muted
        destructive -> Tone.danger
        else -> Tone.text
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(
                when {
                    focused && destructive -> Danger
                    focused -> Tone.focusFill
                    hovered && enabled -> Tone.hoverOverlay
                    else -> Color.Transparent
                },
            )
            .focusRing(focused, shape)
            .clickable(
                interactionSource = interactions,
                indication = if (enabled) LocalIndication.current else null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = listOfNotNull(label, detail).joinToString(". ")
                if (on) selected = true
                if (!enabled) disabled()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) ink.copy(alpha = 0.85f) else Tone.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (on) {
            Icon(TmIcons.Check, contentDescription = null, tint = if (focused) ink else Tone.text, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * "Part 4 of 7 is not in this chat", under the facts of a video cut into byte pieces when one of
 * them is missing ([com.tmplayer.data.SplitPieces]). Nothing for any other video.
 */
@Composable
internal fun PiecesMissingLine(item: com.tmplayer.data.MediaItem, modifier: Modifier = Modifier) {
    if (!item.isJoined) return
    val s = LocalStrings.current
    val line = remember(item, s) { com.tmplayer.data.SplitPieces.missingLine(item) } ?: return
    Text(line, style = MaterialTheme.typography.labelLarge, color = Tone.muted, maxLines = 2, modifier = modifier)
}

/**
 * A page's backdrop: the art ([ArtBackdrop], which falls back from the online picture to the
 * Telegram thumbnail's soft field to the generated cover) with the long fades text needs.
 * [fromStart] adds the start fade, for a wide page whose text sits on the start half; the foot
 * always runs [fade] down into the page. [art] moves the picture alone (the parallax): the fades
 * stay on the frame, so a drifting picture never carries its fade out of the frame and leaves
 * a hard edge above the rows.
 */
@Composable
internal fun PageBackdrop(
    source: BackdropSource,
    modifier: Modifier = Modifier,
    fromStart: Boolean = false,
    fade: Dp = BACKDROP_FADE,
    art: Modifier = Modifier,
) {
    val slideUp = com.tmplayer.ui.components.LocalSlideUpScope.current
    val motionAllowed = com.tmplayer.ui.theme.rememberMotionAllowed()
    val tv = !isTouch() || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || Motion.television
    val allowStretchState = androidx.compose.runtime.rememberUpdatedState(motionAllowed && !tv)
    val dragStretch = if (slideUp != null) {
        Modifier.graphicsLayer {
            val scale = detailArtDragScale(slideUp.dragFraction(), allowStretchState.value)
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0.5f, 0f)
        }
    } else {
        Modifier
    }
    Box(modifier.clipToBounds()) {
        ArtBackdrop(source, art.then(dragStretch).testTag(DETAIL_ART_LAYER_TAG).fillMaxSize())
        if (fromStart) Box(Modifier.fillMaxSize().background(Scrims.startLong()))
        Box(Modifier.fillMaxSize().background(Scrims.bottomLong(fade)))
    }
}

/** Tag for the backdrop's art layer inside [PageBackdrop], after its parallax and drag-stretch layers. */
const val DETAIL_ART_LAYER_TAG = "detail-art-layer"

/** Gentle over-stretch added to [PageBackdrop]'s art at full downward sheet pull. */
internal const val ART_DRAG_OVERSTRETCH = 0.08f

/** Art scale (`1f`..`1.08f`) while pulling a [com.tmplayer.ui.components.SlideUpPage] down; `1f` when motion is off or on TV. */
internal fun detailArtDragScale(dragFraction: Float, motionAllowed: Boolean, tv: Boolean = false): Float {
    if (!motionAllowed || tv || !dragFraction.isFinite()) return 1f
    return 1f + dragFraction.coerceIn(0f, 1f) * ART_DRAG_OVERSTRETCH
}

/**
 * How tall a backdrop is across the top of a tall page [width] wide in a window [height] tall.
 * An online picture is a real backdrop and gets Nuvio's measure, width x 1.33 within 420 to 760
 * dp; Telegram's own thumbnail is small and soft, so it gets a shorter frame. Either way it
 * leaves the lower third of the window for the title and Play.
 */
internal fun tallBackdropHeight(width: Dp, height: Dp, online: Boolean): Dp {
    val wanted = if (online) (width * 1.33f).coerceIn(420.dp, 760.dp) else (width * 0.9f).coerceIn(280.dp, 520.dp)
    return wanted.coerceAtMost(height * 0.66f)
}

/**
 * How much of a wide page's width the backdrop takes, from the end edge: the whole of it, as
 * [com.tmplayer.ui.components.EDGE_SHARE] is for the Home carousel (a share short of 1 still left
 * a flat, undrawn sliver at the start edge that read as a cut picture, user, 2026-11-01), so the
 * two read as the same hero rather than two different widths of picture.
 */
internal const val BACKDROP_SHARE = 1f

/**
 * Vertical parallax offset in px for a detail or show backdrop scrolled by [scrollPx]:
 * [Motion.Parallax] (`0.4f`) of upward scroll, clamped at `0f` on negative overscroll and at
 * `[maxScrollPx] * [Motion.Parallax]` when [maxScrollPx] is bounded, and `0f` when motion is off
 * or on a television.
 */
internal fun detailParallaxY(
    scrollPx: Int,
    motionAllowed: Boolean,
    tv: Boolean = false,
    maxScrollPx: Int = Int.MAX_VALUE,
): Float {
    if (!motionAllowed || tv || scrollPx <= 0) return 0f
    val clamped = if (maxScrollPx in 0 until Int.MAX_VALUE) {
        scrollPx.coerceIn(0, maxScrollPx)
    } else {
        scrollPx.coerceAtLeast(0)
    }
    return clamped * Motion.Parallax
}

/** The Play pill's tag, for the tests that check it stays where it was first drawn. */
const val PLAY_PILL_TAG = "play-pill"

/** How wide the Play pill grows at most. */
internal val HeroPillMax = 420.dp

/**
 * The short word under [row]'s round button. A menu line says "Mark as watched", but in Russian or
 * Malayalam that runs to words too long for a 72 dp button, so the button says "Watched" and reads
 * the full line out. A line with no short form here keeps its own label.
 */
internal fun roundLabel(row: DetailRow, s: Messages): String = when (row.action) {
    DetailAction.StartOver -> s.detailRoundRestart
    DetailAction.MarkWatched -> s.detailRoundWatched
    // One word whichever way it stands: the filled button says it is on (Raju 5.1).
    DetailAction.MarkUnwatched -> s.detailRoundWatched
    DetailAction.AddWatchLater -> s.detailRoundWatchLater
    DetailAction.RemoveWatchLater -> s.detailRoundWatchLater
    DetailAction.AddToList -> s.detailRoundList
    DetailAction.Download -> s.detailRoundDownload
    DetailAction.SaveToDownloads -> s.detailRoundSave
    DetailAction.InDownloads -> s.detailRoundDownloaded
    DetailAction.RemoveDownload -> s.detailRoundDelete
    // "Cancel" here and on the Downloads page: one word for one action (Raju 5.2).
    DetailAction.CancelDownload -> s.commonCancel
    DetailAction.SelectVideos -> s.detailRoundSelect
    DetailAction.OpenElsewhere -> s.detailRoundOpenWith
    DetailAction.CopyLink -> s.detailRoundLink
    DetailAction.OpenChat -> s.detailRoundChat
    DetailAction.SplitCopy -> s.detailRoundSplit
    DetailAction.JoinCopies -> s.detailRoundJoin
    DetailAction.FixVideo -> s.fixRound
    // Play rows beside the pill are the extras, told apart by their wording.
    else -> roundLabel(row.label, s)
}

/** The short word for a round button known only by its [label], as a series page's are. */
internal fun roundLabel(label: String, s: Messages): String = when (label) {
    s.metadataTrailer -> s.detailRoundTrailer
    s.detailStartOver -> s.detailRoundRestart
    s.seriesDownloadSeason -> s.detailRoundSeason
    s.seriesDownloadUnwatched -> s.detailRoundUnseen
    else -> label
}

/** A round action and its label under it. */
internal val RoundActionWidth = 72.dp

/**
 * [style], made smaller (down to [MIN_WORD_SCALE] of its size) until the longest word of [text]
 * fits [width] whole, so a narrow label wraps between words rather than inside one. Shared with
 * a large window's own round actions ([WideIconAction]), whose captions are measured the same way.
 */
@Composable
internal fun fitLongestWord(text: String, style: TextStyle, width: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { width.toPx() }
    return remember(text, style, room) {
        val widest = text.split(' ').filter { it.isNotEmpty() }.maxOfOrNull { word ->
            measurer.measure(word, style, maxLines = 1, softWrap = false).size.width
        } ?: 0
        if (widest <= room) style else style.copy(fontSize = style.fontSize * (room / widest * 0.94f).coerceAtLeast(MIN_WORD_SCALE))
    }
}

private const val MIN_WORD_SCALE = 0.5f

/** The long fade at the foot of a page's backdrop. */
internal val BACKDROP_FADE = 320.dp

private val RESUME_LINE = 160.dp
