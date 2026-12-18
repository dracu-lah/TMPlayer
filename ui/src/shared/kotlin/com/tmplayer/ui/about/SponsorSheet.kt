package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusFillOver
import com.tmplayer.ui.theme.focusRing

/**
 * The sponsor sheet's body, the same words and steps in every place that asks (Home, a finished
 * video, the player's end, Settings, setup, an update). It has no frame of its own: a phone and a
 * tablet host it in their bottom sheet (`PhoneSheet`), a television and a computer in
 * [SponsorDialog], the setup as a page. It shows one [step] at a time and never a payment way on
 * the first one (owner, 2026-12-08):
 *
 * - **[SponsorStep.Intro]:** the clay picture ([art], a transparent cut-out that floats; the heart
 *   in a circle until the picture is added), "Keep TMPlayer going", the body, one primary Sponsor
 *   and a quiet "Maybe later" ([onClose]; "Close" when the viewer opened it from Settings or About,
 *   [asking] false). Sponsor goes to [SponsorStep.Ways] through [onStep].
 * - **[SponsorStep.Ways]:** "How do you want to sponsor?", one row per way this build and region
 *   allow ([SponsorWay.choices]), always shown, even with one way. A page-opening way ([onCoffee],
 *   [onGithub]) opens it; UPI and Play go on to their own step. Back returns to the intro.
 * - **[SponsorStep.Upi] and [SponsorStep.Play]:** the amount slider ([SponsorWay.notches]), then
 *   Sponsor (at a paid notch "Sponsor ₹99", Play with the store's price, calling [onSponsor]; at 0
 *   it reads "Continue" and calls [onContinue], asking nothing), [note] (the store's answer: waiting,
 *   a problem) and Back to the list.
 * - **Play:** [SponsorWay.Play] lists only Play, no UPI, no Buy Me a Coffee, no GitHub and no link
 *   ([onCoffee] and [onGithub] are never called there; SponsorSheetTest holds that).
 * - **Busy:** while [busy] (the store is asked) a paid Sponsor is dimmed and does nothing.
 * - **Focus:** [firstFocus] lands on the step's first control (Sponsor, the first row, the slider);
 *   the sheet requests it again on every step for a television and a computer. Down and Up walk the
 *   controls; the host owns the step ([SponsorHost.back] is Back's walk).
 *
 * - **The full screen ask ([page]):** starts at [SponsorStep.Amount]: the picture, the title, one body
 *   line, the amount slider (it starts on the second notch, never 0) and one primary button, and
 *   nothing else: no close and no Maybe later. At 0 the button reads "Continue" ([onContinue]); at
 *   any other notch "Sponsor 49" goes on to pay with the amount already chosen: straight to the one
 *   way when there is only one, else to the list of ways ([SponsorStep.Ways]), where UPI and Play
 *   call [onSponsor] with the picked notch (no second amount to pick), and a page way ([onCoffee],
 *   [onGithub]) opens its own page. Back on the list returns to the slider. [initialIndex] and
 *   [onPick] keep the slider's value in the host, so a code to scan or a step back finds it again.
 *
 * [form] is the device's, a parameter so the tests can lay out a television on the desktop.
 */
@Composable
fun SponsorSheet(
    way: SponsorWay,
    step: SponsorStep,
    onStep: (SponsorStep) -> Unit,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onGithub: () -> Unit = {},
    asking: Boolean = true,
    onContinue: () -> Unit = onClose,
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
    firstFocus: FocusRequester = remember { FocusRequester() },
    page: Boolean = false,
    initialIndex: Int = -1,
    onPick: (Int) -> Unit = {},
    compact: Boolean = false,
    supportNote: Boolean = false,
) {
    val notches = way.notches
    val start = when {
        initialIndex in notches.indices && notches[initialIndex].offered -> initialIndex
        page -> SponsorSlider.gentleIndex(notches)
        else -> SponsorSlider.defaultIndex(notches)
    }
    var selected by rememberSaveable(way) { mutableIntStateOf(start) }
    val picked = notches.getOrNull(selected)
    val paid = picked != null && picked.amount > 0 && picked.offered
    val tv = form == DeviceForm.Tv
    val focusManager = LocalFocusManager.current
    // The step's first control takes the remote or the keyboard as the step changes (a phone is touched).
    if (form != DeviceForm.Phone) {
        LaunchedEffect(step) {
            // Two frames: the step's controls are composed by then.
            withFrameNanos { }
            withFrameNanos { }
            val _ = runCatching { firstFocus.requestFocus() }
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .testTag(SponsorTags.SHEET)
            .arrowsWalkFocus(focusManager),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = if (compact) STEP_MAX_COMPACT else STEP_MAX),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // A way chosen on the list, or the only way: a page opens, UPI and Play pay the amount already picked.
            val choose: (SponsorChoice) -> Unit = { choice ->
                when (choice) {
                    SponsorChoice.Coffee -> onCoffee()
                    SponsorChoice.Github -> onGithub()
                    SponsorChoice.Upi, SponsorChoice.Play ->
                        if (page) {
                            if (paid && picked != null) onSponsor(picked)
                        } else {
                            SponsorStep.of(choice)?.let(onStep)
                        }
                }
            }
            when (step) {
                SponsorStep.Amount -> AskStep(
                    art = art.takeUnless { compact },
                    artSize = if (tv) 88.dp else 104.dp,
                    showArt = !compact,
                    notches = notches,
                    selected = selected,
                    onSelect = { selected = it; onPick(it) },
                    onSponsor = {
                        val only = way.choices.singleOrNull()
                        if (only != null) choose(only) else onStep(SponsorStep.Ways)
                    },
                    onContinue = onContinue,
                    busy = busy,
                    note = note,
                    form = form,
                    firstFocus = firstFocus,
                    supportNote = supportNote,
                )
                SponsorStep.Intro -> IntroStep(
                    art = art,
                    artSize = if (tv) 136.dp else 112.dp,
                    asking = asking,
                    busy = busy,
                    note = note,
                    onSponsor = { onStep(SponsorStep.Ways) },
                    onClose = onClose,
                    firstFocus = firstFocus,
                    supportNote = supportNote,
                )
                SponsorStep.Ways -> WaysStep(
                    way = way,
                    art = art,
                    form = form,
                    onChoose = choose,
                    onBack = { onStep(if (page) SponsorStep.Amount else SponsorStep.Intro) },
                    firstFocus = firstFocus,
                )
                SponsorStep.Upi, SponsorStep.Play -> AmountStep(
                    step = step,
                    art = art,
                    notches = notches,
                    selected = selected,
                    onSelect = { selected = it },
                    onSponsor = onSponsor,
                    onContinue = onContinue,
                    busy = busy,
                    note = note,
                    form = form,
                    onBack = { onStep(SponsorStep.Ways) },
                    firstFocus = firstFocus,
                )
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
private fun ColumnScope.IntroStep(
    art: Painter?,
    artSize: Dp,
    asking: Boolean,
    busy: Boolean,
    note: String?,
    onSponsor: () -> Unit,
    onClose: () -> Unit,
    firstFocus: FocusRequester,
    supportNote: Boolean,
) {
    val s = LocalStrings.current
    val full = Modifier.fillMaxWidth()
    SponsorArt(art, size = artSize)
    Text(
        if (supportNote) s.supportNoteTitle else s.supportSheetTitle,
        style = MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    SupportNoteBody(supportNote)
    SupportButton(
        s.supportSponsorButton,
        onSponsor,
        full.focusRequester(firstFocus).testTag(SponsorTags.SPONSOR),
        primary = true,
        icon = TmIcons.Favorite,
        enabled = !busy,
    )
    if (note != null) NoteLine(note)
    // The one quiet answer: Maybe later is the viewer's put off (the ladder and its warm line); from Settings it is just Close.
    SupportButton(
        if (asking) (if (supportNote) s.supportNoteNotNow else s.supportMaybeLater) else s.supportSheetClose,
        onClose,
        full.testTag(if (asking) SponsorTags.REMIND else SponsorTags.CLOSE),
        quiet = true,
    )
}

/**
 * The full screen ask's one step: picture, title, one line, the slider and one primary button. The
 * button is "Continue" at 0 (no payment, [onContinue]) and "Sponsor <amount>" at any other notch
 * ([onSponsor]). The slider takes the first focus ([firstFocus]); Down walks to the button.
 */
@Composable
private fun ColumnScope.AskStep(
    art: Painter?,
    artSize: Dp,
    showArt: Boolean,
    notches: List<SponsorNotch>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onSponsor: () -> Unit,
    onContinue: () -> Unit,
    busy: Boolean,
    note: String?,
    form: DeviceForm,
    firstFocus: FocusRequester,
    supportNote: Boolean,
) {
    val s = LocalStrings.current
    // A window too short for the picture (a television at 720p, a phone on its side) drops it, so the button shows at once.
    if (showArt) SponsorArt(art, size = artSize)
    Text(
        if (supportNote) s.supportNoteTitle else s.supportSheetTitle,
        style = MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    SupportNoteBody(supportNote)
    SponsorAmountSlider(notches, selected, onSelect, form = form, focus = firstFocus)
    val notch = notches.getOrNull(selected)
    val paid = notch != null && notch.amount > 0 && notch.offered
    SupportButton(
        SponsorCopy.sponsor(s, notch),
        { if (paid) onSponsor() else onContinue() },
        Modifier.fillMaxWidth().testTag(SponsorTags.SPONSOR),
        primary = true,
        icon = if (paid) TmIcons.Favorite else null,
        enabled = !busy || !paid,
    )
    if (note != null) NoteLine(note)
    if (supportNote) {
        SupportButton(s.supportNoteNotNow, onContinue, Modifier.fillMaxWidth().testTag(SponsorTags.NOT_NOW), quiet = true)
    }
}

/** The sheet's body line, or the one honest support note: the words, then the small line that says it unlocks nothing. */
@Composable
private fun ColumnScope.SupportNoteBody(supportNote: Boolean) {
    val s = LocalStrings.current
    if (supportNote) {
        Text(s.supportNoteBody, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
        Text(s.supportNoteSmall, style = MaterialTheme.typography.bodySmall, color = Tone.muted, textAlign = TextAlign.Center, modifier = Modifier.testTag(SponsorTags.NOTE))
    } else {
        Text(s.supportSheetBody, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ColumnScope.WaysStep(
    way: SponsorWay,
    art: Painter?,
    form: DeviceForm,
    onChoose: (SponsorChoice) -> Unit,
    onBack: () -> Unit,
    firstFocus: FocusRequester,
) {
    val s = LocalStrings.current
    val tv = form == DeviceForm.Tv
    SponsorArt(art, size = STEP_ART)
    Text(
        s.supportWaysTitle,
        style = MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Column(Modifier.fillMaxWidth().testTag(SponsorTags.WAYS), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        way.choices.forEachIndexed { index, choice ->
            val title: String
            val detail: String
            val tag: String
            var leaves = false
            when (choice) {
                SponsorChoice.Upi -> {
                    title = s.supportPayUpi
                    detail = s.supportUpiDetail
                    tag = SponsorTags.WAY_UPI
                }
                SponsorChoice.Coffee -> {
                    title = s.supportBuyCoffee
                    detail = if (tv) s.supportCoffeeDetailTv else s.supportCoffeeDetail
                    tag = SponsorTags.COFFEE
                    leaves = !tv
                }
                SponsorChoice.Github -> {
                    title = s.supportSponsorGithub
                    detail = if (tv) s.supportGithubDetailTv else s.supportGithubDetail
                    tag = SponsorTags.WAY_GITHUB
                    leaves = !tv
                }
                SponsorChoice.Play -> {
                    title = s.supportWayPlay
                    detail = s.supportPlayDetail
                    tag = SponsorTags.WAY_PLAY
                }
            }
            SponsorWayRow(
                title = title,
                detail = detail,
                onClick = { onChoose(choice) },
                modifier = (if (index == 0) Modifier.focusRequester(firstFocus) else Modifier).testTag(tag),
                leaves = leaves,
            )
        }
    }
    BackButton(onBack)
}

@Composable
private fun ColumnScope.AmountStep(
    step: SponsorStep,
    art: Painter?,
    notches: List<SponsorNotch>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onSponsor: (SponsorNotch) -> Unit,
    onContinue: () -> Unit,
    busy: Boolean,
    note: String?,
    form: DeviceForm,
    onBack: () -> Unit,
    firstFocus: FocusRequester,
) {
    val s = LocalStrings.current
    SponsorArt(art, size = STEP_ART)
    Text(
        if (step == SponsorStep.Play) s.supportWayPlay else s.supportPayUpi,
        style = MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    SponsorAmountSlider(notches, selected, onSelect, form = form, focus = firstFocus)
    val notch = notches.getOrNull(selected)
    val paid = notch != null && notch.amount > 0 && notch.offered
    SupportButton(
        SponsorCopy.sponsor(s, notch),
        { if (paid && notch != null) onSponsor(notch) else onContinue() },
        Modifier.fillMaxWidth().testTag(SponsorTags.SPONSOR),
        primary = true,
        icon = if (paid) TmIcons.Favorite else null,
        enabled = !busy || !paid,
    )
    if (note != null) NoteLine(note)
    BackButton(onBack)
}

@Composable
private fun ColumnScope.NoteLine(note: String) {
    Text(note, style = MaterialTheme.typography.bodyMedium, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.CenterHorizontally))
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    SupportButton(LocalStrings.current.commonBack, onBack, Modifier.fillMaxWidth().testTag(SponsorTags.BACK), quiet = true, icon = TmIcons.ArrowBack)
}

/**
 * One way to sponsor on the second step: its short name and the one line of what happens, the
 * whole row the button. The focus fill and ring as every control takes, a press sinks it. A way that
 * opens a page ([leaves]) says so with the arrow out.
 */
@Composable
private fun SponsorWayRow(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier, leaves: Boolean = false) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Large)
    val rest = FloatingTone.control
    val fill = if (focused) focusFillOver(rest) else rest
    val ink = if (focused) Tone.onFocusFill else Tone.text
    val soft = if (focused) Tone.onFocusFill else Tone.muted
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (isTouch()) 56.dp else 64.dp)
            .pressScale(interactions)
            .clip(shape)
            .background(fill)
            .focusRing(focused, shape, rest = rest)
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $detail" }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = soft)
        }
        if (leaves) Icon(TmIcons.OpenExternal, contentDescription = null, tint = soft, modifier = Modifier.size(20.dp))
    }
}

/**
 * The sponsor sheet in a dialog, for a television and a computer (a phone and a tablet use their
 * bottom sheet around [SponsorSheet]). Back and a press outside call [onDismiss], which the host
 * answers with one step back (and Maybe later from the intro); Esc calls [onEscape], which closes
 * the whole sheet. The first control of each step takes the remote or the keyboard, and the clay
 * picture holds still while a D-pad key moves the focus. The arguments are [SponsorSheet]'s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SponsorDialog(
    way: SponsorWay,
    step: SponsorStep,
    onStep: (SponsorStep) -> Unit,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onClose: () -> Unit,
    onDismiss: () -> Unit,
    onGithub: () -> Unit = {},
    onEscape: () -> Unit = onDismiss,
    asking: Boolean = true,
    onContinue: () -> Unit = onClose,
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
    supportNote: Boolean = false,
) {
    BasicAlertDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SponsorFrame(form, narrow = true, onEscape = onEscape) {
            SponsorSheet(
                way = way,
                step = step,
                onStep = onStep,
                onSponsor = onSponsor,
                onCoffee = onCoffee,
                onClose = onClose,
                onGithub = onGithub,
                asking = asking,
                onContinue = onContinue,
                busy = busy,
                note = note,
                art = art,
                form = form,
                supportNote = supportNote,
            )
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

/** The one portrait card of every step on every device (owner, 2026-12-08): about 400 dp, centred, nothing in a second column. */
private val STEP_MAX = 400.dp

/** The full screen ask in a short window: wide enough for the body line to fit on one line. */
private val STEP_MAX_COMPACT = 600.dp

/** The picture on the list and on a way's step: the same one as the first step, smaller so a television's step fits. */
private val STEP_ART = 80.dp

private val SHEET_MAX_TOUCH = 440.dp
private val SHEET_MAX_WIDE = 820.dp
private val SHEET_MAX_NARROW = 456.dp
