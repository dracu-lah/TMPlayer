package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.ClayArt
import com.tmplayer.ui.components.ClayHold
import com.tmplayer.ui.components.ClayMotion
import com.tmplayer.ui.components.LocalClayHold
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.escapeCloses
import com.tmplayer.ui.components.holdClayOnKeys
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.LocalOnFloating
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface

/**
 * The sponsor sheet's body, the same words, slider and exits in every place that asks (Home, a
 * finished video, the player's end, Settings, setup, an update). It has no frame of its own: a
 * phone and a tablet host it in their bottom sheet (`PhoneSheet`), a television and a computer in
 * [SponsorDialog], the setup as a page.
 *
 * What it draws, top to bottom: the clay picture ([art], a transparent cut-out that floats; the
 * heart in a circle until the picture is added), "Keep TMPlayer going" and the body, the amount
 * slider (not for [SponsorWay.Coffee]), the Sponsor button, "One time. No subscription.", Buy Me a
 * Coffee as the second way ([SponsorWay.Upi] only), [note] (the store's answer: waiting, a
 * problem), the two exits and "Where support goes". From 600 dp wide (a television, a computer, a
 * tablet's dialog) the words and the picture stand on the left and the controls on the right, so
 * the whole sheet fits a television without scrolling.
 *
 * - **Sponsor:** at a paid notch "Sponsor ₹99" (Play: "Sponsor" and the store's price) calls
 *   [onSponsor] with the notch; at 0 it reads "Continue" and calls [onContinue], asking nothing.
 *   [SponsorWay.Coffee] has no slider: "Sponsor on Buy Me a Coffee" calls [onCoffee] and the line
 *   under it says the amount is picked on the next page.
 * - **Exits:** "Remind me in {7, 14, 30} days" ([onRemind], from [snoozeStep]) and "Don't ask
 *   again" ([onNever]), as tall as Sponsor, with the same words' contrast, one press each and no
 *   confirmation (review round 1). With neither (the viewer opened it from Settings or About) one
 *   Close ([onClose]) stands there instead. Once the ladder is done Remind me becomes Close.
 * - **Play:** [SponsorWay.Play] draws no UPI, no Buy Me a Coffee and no link: [onCoffee] is never
 *   called there (SponsorSheetTest holds that).
 * - **Busy:** while [busy] (the store is asked) Sponsor is dimmed and does nothing; the exits stay.
 * - **Focus:** [firstFocus] lands on the slider (on Sponsor for [SponsorWay.Coffee]); the host
 *   requests it on a television and a computer. Down goes slider, Sponsor, Buy Me a Coffee, Remind
 *   me, Don't ask again; Up comes back.
 *
 * [form] is the device's, a parameter so the tests can lay out a television on the desktop.
 */
@Composable
fun SponsorSheet(
    way: SponsorWay,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onRemind: (() -> Unit)?,
    onNever: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    snoozeStep: Int = 0,
    onContinue: () -> Unit = onClose,
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
    firstFocus: FocusRequester = remember { FocusRequester() },
) {
    val notches = way.notches
    var selected by rememberSaveable(way) { mutableIntStateOf(SponsorSlider.defaultIndex(notches)) }
    val tv = form == DeviceForm.Tv
    val focusManager = LocalFocusManager.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .testTag(SponsorTags.SHEET)
            .arrowsWalkFocus(focusManager),
    ) {
        val wide = maxWidth >= TWO_PANES_FROM
        val words: @Composable ColumnScope.() -> Unit = {
            SponsorArt(art, size = if (tv) 136.dp else if (wide) 120.dp else 112.dp)
            SponsorWords()
        }
        val controls: @Composable ColumnScope.() -> Unit = {
            SponsorControls(
                way = way,
                notches = notches,
                selected = selected,
                onSelect = { selected = it },
                snoozeStep = snoozeStep,
                onSponsor = onSponsor,
                onContinue = onContinue,
                onCoffee = onCoffee,
                onRemind = onRemind,
                onNever = onNever,
                onClose = onClose,
                busy = busy,
                note = note,
                form = form,
                firstFocus = firstFocus,
            )
        }
        if (wide) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    words()
                    WhereSupportGoes()
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
            }
        } else {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                words()
                controls()
                WhereSupportGoes()
            }
        }
    }
}

/** The clay picture of the sheet, or the heart in a tinted circle while its resource is not added. */
@Composable
internal fun SponsorArt(art: Painter?, size: Dp, motion: ClayMotion = ClayMotion.SettleThenFloat) {
    ClayArt(art, size = size, motion = motion) { HeartCircle() }
}

/** The heart the support window has always shown, the picture's stand-in. */
@Composable
internal fun HeartCircle() {
    Box(Modifier.size(56.dp).clip(CircleShape).background(Tone.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(TmIcons.Favorite, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun SponsorWords() {
    val s = LocalStrings.current
    Text(
        s.supportSheetTitle,
        style = MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Text(s.supportSheetBody, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
}

@Composable
private fun ColumnScope.SponsorControls(
    way: SponsorWay,
    notches: List<SponsorNotch>,
    selected: Int,
    onSelect: (Int) -> Unit,
    snoozeStep: Int,
    onSponsor: (SponsorNotch) -> Unit,
    onContinue: () -> Unit,
    onCoffee: () -> Unit,
    onRemind: (() -> Unit)?,
    onNever: (() -> Unit)?,
    onClose: () -> Unit,
    busy: Boolean,
    note: String?,
    form: DeviceForm,
    firstFocus: FocusRequester,
) {
    val s = LocalStrings.current
    val full = Modifier.fillMaxWidth()
    when (way) {
        SponsorWay.Coffee -> {
            SupportButton(
                s.supportSponsorBmc,
                onCoffee,
                full.focusRequester(firstFocus).testTag(SponsorTags.SPONSOR),
                primary = true,
                icon = TmIcons.OpenExternal,
                enabled = !busy,
            )
            Text(s.supportSponsorBmcNote, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        is SponsorWay.Upi, is SponsorWay.Play -> {
            SponsorAmountSlider(notches, selected, onSelect, form = form, focus = firstFocus)
            val notch = notches.getOrNull(selected)
            val paid = notch != null && notch.amount > 0 && notch.offered
            SupportButton(
                SponsorCopy.sponsor(s, notch),
                { if (paid && notch != null) onSponsor(notch) else onContinue() },
                full.testTag(SponsorTags.SPONSOR),
                primary = true,
                icon = if (paid) TmIcons.Favorite else null,
                enabled = !busy || !paid,
            )
            if (paid) {
                Text(s.supportSheetOneTime, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            // Buy Me a Coffee only where the build may link out (never on Play).
            if (way is SponsorWay.Upi) {
                SupportButton(s.supportBuyCoffee, onCoffee, full.testTag(SponsorTags.COFFEE), icon = TmIcons.OpenExternal)
            }
        }
    }
    if (note != null) {
        Text(note, style = MaterialTheme.typography.bodyMedium, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
    val remind = SponsorCopy.remind(s, snoozeStep)
    if (onRemind == null && onNever == null) {
        SupportButton(s.supportSheetClose, onClose, full.testTag(SponsorTags.CLOSE))
    } else {
        if (onRemind != null && remind != null) {
            SupportButton(remind, onRemind, full.testTag(SponsorTags.REMIND))
        } else {
            SupportButton(s.supportSheetClose, onClose, full.testTag(SponsorTags.CLOSE))
        }
        if (onNever != null) SupportButton(s.supportNever, onNever, full.testTag(SponsorTags.NEVER))
    }
}

/** "Where support goes": four true lines, quiet, under the controls (beside them when wide). */
@Composable
private fun WhereSupportGoes() {
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(s.supportWhereTitle, style = MaterialTheme.typography.labelLarge, color = Tone.text, modifier = Modifier.semantics { heading() })
        for (line in listOf(s.supportWhereTime, s.supportWhereDevices, s.supportWhereHosting, s.supportWhereDomain)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(Tone.muted))
                Text(line, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            }
        }
    }
}

/**
 * The sponsor sheet in a dialog, for a television and a computer (a phone and a tablet use their
 * bottom sheet around [SponsorSheet]). Back, Esc and a press outside call [onDismiss], which the
 * host counts as Remind me (review round 2). The first control takes the remote or the keyboard
 * once the dialog is drawn, and the clay picture holds still while a D-pad key moves the focus.
 * The arguments are [SponsorSheet]'s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SponsorDialog(
    way: SponsorWay,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onRemind: (() -> Unit)?,
    onNever: (() -> Unit)?,
    onClose: () -> Unit,
    onDismiss: () -> Unit,
    snoozeStep: Int = 0,
    onContinue: () -> Unit = onClose,
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    val firstFocus = remember { FocusRequester() }
    BasicAlertDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SponsorFrame(form, onEscape = onDismiss) {
            SponsorSheet(
                way = way,
                onSponsor = onSponsor,
                onCoffee = onCoffee,
                onRemind = onRemind,
                onNever = onNever,
                onClose = onClose,
                snoozeStep = snoozeStep,
                onContinue = onContinue,
                busy = busy,
                note = note,
                art = art,
                form = form,
                firstFocus = firstFocus,
            )
        }
    }
    if (form != DeviceForm.Phone) {
        LaunchedEffect(Unit) {
            // Two frames: the dialog's window and its content are composed by then.
            withFrameNanos { }
            withFrameNanos { }
            val _ = runCatching { firstFocus.requestFocus() }
        }
    }
}

/**
 * The floating surface the sponsor dialog and the thank-you page stand on: the dialog's own fill
 * and hairline, at most [SHEET_MAX_TOUCH] wide on a phone and [SHEET_MAX_WIDE] elsewhere,
 * scrolling when the window is short, with the page's [ClayHold] for the picture. A bare Esc
 * inside it calls [onEscape] (the desktop's dialog layer does not send it to the dismiss request).
 */
@Composable
internal fun SponsorFrame(form: DeviceForm, narrow: Boolean = false, onEscape: () -> Unit = {}, content: @Composable () -> Unit) {
    val hold = remember { ClayHold() }
    val max = when {
        form == DeviceForm.Phone -> SHEET_MAX_TOUCH
        narrow -> SHEET_MAX_NARROW
        else -> SHEET_MAX_WIDE
    }
    CompositionLocalProvider(LocalOnFloating provides true, LocalClayHold provides hold) {
        Box(Modifier.padding(horizontal = 16.dp).widthIn(max = max).escapeCloses(onEscape)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .floatingSurface()
                    .holdClayOnKeys(hold)
                    .verticalScroll(rememberScrollState())
                    .padding(if (form == DeviceForm.Phone) 20.dp else 28.dp),
            ) { content() }
        }
    }
}

/**
 * Up and Down walk a page's controls on a computer's keyboard too, where arrows do not move focus
 * by themselves (a television's remote does; this is the same move there). A key a control used
 * (the slider's) never reaches this.
 */
internal fun Modifier.arrowsWalkFocus(focusManager: FocusManager): Modifier = onKeyEvent { event ->
    val direction = when (event.key) {
        Key.DirectionUp -> FocusDirection.Up
        Key.DirectionDown -> FocusDirection.Down
        else -> return@onKeyEvent false
    }
    event.type == KeyEventType.KeyDown && focusManager.moveFocus(direction)
}

/** From this width the sheet stands in two panes, words left and controls right. */
private val TWO_PANES_FROM = 600.dp

private val SHEET_MAX_TOUCH = 440.dp
private val SHEET_MAX_WIDE = 820.dp
private val SHEET_MAX_NARROW = 520.dp
