package com.tmplayer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.tmplayer.ui.components.StorageNudgeSession
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.floatingSurface
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.PressButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import com.tmplayer.data.ChatGate
import com.tmplayer.data.OnboardingSteps
import com.tmplayer.ui.about.SponsorSheet
import com.tmplayer.ui.theme.Tone
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.ProfileUnlock
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SupportReminder
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.platform.Background
import com.tmplayer.data.SupportRegion
import com.tmplayer.ui.about.About
import com.tmplayer.ui.about.ClayPicture
import com.tmplayer.ui.about.SponsorCopy
import com.tmplayer.ui.about.SponsorDialog
import com.tmplayer.ui.about.SponsorScanDialog
import com.tmplayer.ui.about.SponsorThanksDialog
import com.tmplayer.ui.about.SponsorWays
import com.tmplayer.ui.about.SupportActions
import com.tmplayer.ui.about.SupportDialog
import com.tmplayer.ui.about.BmcBrand
import com.tmplayer.ui.about.BmcCupMark
import com.tmplayer.ui.about.clayPainter
import com.tmplayer.ui.components.rememberActionToast
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.sponsor.LocalSponsor
import com.tmplayer.ui.sponsor.SponsorHost
import com.tmplayer.ui.sponsor.SponsorScan
import kotlinx.coroutines.delay

/**
 * What the shared support window does on the desktop: the browser, the clipboard (a refused one
 * leaves the ID on screen to copy by hand) and the star being remembered. A computer has no UPI
 * app, so there is no "Open in a UPI app": the code for the phone and the ID to copy are the way.
 */
@Composable
private fun rememberSupportActions(onStarred: () -> Unit = {}): SupportActions {
    val clipboard = LocalClipboardManager.current
    return remember(clipboard) {
        SupportActions(
            openLink = { url ->
                OpenExternal.browse(url)
                true
            },
            copy = { text -> runCatching { clipboard.setText(AnnotatedString(text)) }.isSuccess },
            onStarred = onStarred,
        )
    }
}

/** The region's order on this computer: the language's region, since a computer has no SIM. */
private fun desktopOrder(): SupportRegion.Order = SupportRegion.order(java.util.Locale.getDefault().country, null)

/**
 * "Support TMPlayer" on the desktop, opened from Settings and About: the shared window with Buy Me
 * a Coffee and UPI as cards, the region's way first (D1). Nothing opens until a press.
 */
@Composable
fun SupportPopup(onClose: () -> Unit, onStarred: () -> Unit = {}) {
    SupportDialog(
        order = remember { desktopOrder() },
        title = About.SUPPORT_TITLE,
        text = About.SUPPORT_NOTE,
        actions = rememberSupportActions(onStarred = onStarred),
        onClose = onClose,
    )
}

/**
 * The gentle ask on the desktop, after real use and at most every two weeks (see [SupportReminder]):
 * the same shared window with "Maybe later" ([onLater]) and "Don't show again" ([onNever]). With
 * [asking] false it is the plain window with Close.
 */
@Composable
fun CoffeeDialog(
    counters: SupportReminder.Counters,
    asking: Boolean,
    onLater: () -> Unit,
    onNever: () -> Unit,
    onSupporter: (() -> Unit)? = null,
    onStarred: () -> Unit = {},
) {
    SupportDialog(
        order = remember { desktopOrder() },
        title = if (asking) About.reminderTitle(1) else About.SUPPORT_TITLE,
        text = if (asking) About.reminderText(1, counters) else About.SUPPORT_NOTE,
        actions = rememberSupportActions(onStarred = onStarred),
        onClose = onLater,
        onNever = if (asking) onNever else null,
        onSupporter = onSupporter,
    )
}

/** Buy Me a Coffee's own button: their yellow, their near-black words and their cup ([BmcBrand]). */
@Composable
fun CoffeeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    PressButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(Corner.Medium),
        colors = ButtonDefaults.buttonColors(containerColor = BmcBrand.Yellow, contentColor = BmcBrand.Ink),
    ) {
        BmcCupMark(height = 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(LocalStrings.current.supportBuyCoffee, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The sponsor flow on the desktop (S4a). Counts the videos the window finishes, wires the shell's
 * [SponsorHost] ([LocalSponsor], made by [DesktopShell]; a host of its own where none was given) and
 * asks at a good moment: back on Home, Chats or Downloads after a watch to the end or a finished
 * download (the shared 7 day clock decides), or as soon as it may after its notification was
 * pressed. Never over the player, the update popup or a storage popup (they wait for each other).
 * It is forced on with `-Dtmplayer.supportRung=N` (any N above 0) or `TMPLAYER_SUPPORT_RUNG=N`,
 * and `-Dtmplayer.supportReminder=true`: the sheet once, after the list has settled.
 */
@Composable
fun SupportAskHost(state: ShellState) {
    val settings = state.settings
    val host = LocalSponsor.current ?: remember(settings) { SponsorHost(settings, Background.scope) }
    var forcedShown by remember { mutableStateOf(false) }
    WireDesktopSponsor(host)

    LaunchedEffect(Unit) {
        val wanted = System.getProperty("tmplayer.supportRung")?.toIntOrNull()
            ?: System.getenv("TMPLAYER_SUPPORT_RUNG")?.toIntOrNull()
        if (wanted != null && wanted > 0) {
            SupportReminder.forcedRung = wanted
        } else if (System.getProperty("tmplayer.supportReminder") == "true" || System.getenv("TMPLAYER_SUPPORT_REMINDER") == "1") {
            SupportReminder.forced = true
        }
        val _ = runCatching { settings.noteSupportFirstSeen(System.currentTimeMillis()) }
        SupportReminder.finished.collect { done ->
            val _ = runCatching { settings.noteSupportCompleted(done.key, done.at) }
        }
    }
    val moment by SupportReminder.moment.collectAsState()
    val openRequested by SupportReminder.openRequested.collectAsState()
    val playing = state.playerUp
    val onGoodPage = state.destination == Destination.Home || state.destination == Destination.Chats ||
        state.destination == Destination.Downloads
    val up = host.up
    LaunchedEffect(up) { state.supportUp = up }
    // The window is up for the storage popup's host in the same moment, not a frame later.
    fun opened() {
        if (host.up) state.supportUp = true
    }
    val storagePopupUp = StorageNudgeSession.up
    LaunchedEffect(moment, openRequested, playing, onGoodPage, state.updatePopup, up, storagePopupUp) {
        if (playing || !onGoodPage || state.updatePopup || up || storagePopupUp) return@LaunchedEffect
        if (openRequested) {
            // Its notification was pressed: the sheet the viewer asked for (already counted when sent).
            delay(CARD_DELAY_MS / 4)
            // A storage popup that came up while this waited keeps its place; the request stays for later.
            if (StorageNudgeSession.up || !SupportReminder.takeOpenRequest()) return@LaunchedEffect
            host.open(SponsorPlace.Notification)
            opened()
            return@LaunchedEffect
        }
        if (SupportReminder.forcedRung > 0) {
            if (forcedShown) return@LaunchedEffect
            delay(CARD_DELAY_MS)
            if (StorageNudgeSession.up) return@LaunchedEffect
            forcedShown = true
            host.open(SponsorPlace.FinishedVideo)
            opened()
            return@LaunchedEffect
        }
        if (moment == 0L) return@LaunchedEffect
        delay(CARD_DELAY_MS)
        if (StorageNudgeSession.up || !SupportReminder.takeMoment(System.currentTimeMillis())) return@LaunchedEffect
        if (host.prompt(SponsorPlace.FinishedVideo)) opened()
    }

    if (!playing && !state.updatePopup) DesktopSponsorLayer(host, settings)
}

/**
 * Feeds [host] what the desktop knows: the way to pay (UPI in India by the language's region, as a
 * computer has no SIM, else Buy Me a Coffee), the kids lock and the profile's PIN (locked until
 * read, never failing open), and the warm line with Undo after a decline.
 */
@Composable
internal fun WireDesktopSponsor(host: SponsorHost) {
    val s = LocalStrings.current
    val india = remember { desktopOrder().first == SupportRegion.Method.Upi }
    val way = remember(india, s) { SponsorWays.of(SupportReminder.links, india, emptyList(), s) }
    val lock by ChatGate.allowed.collectAsState()
    // Null until the profile answered: nothing that pays shows before it is known.
    val pin by remember { ProfileUnlock.activeHasPin() }.collectAsState(initial = null)
    val undo = rememberActionToast()
    SideEffect {
        host.way = way
        host.kidsLock = lock != null
        host.pinProfile = pin ?: true
        host.gatesRead = pin != null
        host.onDeclined = { decline -> undo(SponsorCopy.decline(s, decline), s.supportDeclineUndo) { host.undo(decline) } }
    }
}

/**
 * The desktop's sponsor windows, each a dialog the keyboard walks: the sheet (Esc and a click
 * outside count as Remind me), the code for a phone in its place when Sponsor is pressed at an
 * amount (a computer has no UPI app), and the thank-you. Buy Me a Coffee opens in the browser, and
 * the window's return to the front asks "Did it go through?". Share copies the site's link.
 */
@Composable
internal fun DesktopSponsorLayer(host: SponsorHost, settings: SettingsStore) {
    val s = LocalStrings.current
    val clipboard = LocalClipboardManager.current
    val toast = rememberToast()
    val counters by settings.supportCounters.collectAsState(initial = SupportReminder.Counters())
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) host.resumed() }

    val ask = host.ask
    val way = host.way
    if (ask != null && way != null && host.available) {
        val putOff = { if (ask.asking) host.remindLater(ask.place) else host.dismiss() }
        SponsorDialog(
            way = way,
            onSponsor = { notch ->
                val link = if (SupportReminder.links && notch.amount > 0) SponsorPrompt.upiLink(About.UPI_LINK, notch.amount) else null
                if (link != null) host.showScan(SponsorScan(link, notch.label, ask.place))
            },
            onCoffee = {
                if (SupportReminder.links) {
                    host.tapped(ask.place)
                    OpenExternal.browse(About.COFFEE)
                    host.linkedOut()
                }
            },
            onRemind = if (ask.asking) ({ host.remindLater(ask.place) }) else null,
            onNever = if (ask.asking) ({ host.never(ask.place) }) else null,
            onClose = putOff,
            onDismiss = putOff,
            snoozeStep = counters.snoozeStep,
            art = clayPainter(ClayPicture.Sponsor),
            form = DeviceForm.Desktop,
        )
    }

    val scan = host.scan
    if (scan != null && host.available) {
        SponsorScanDialog(
            link = scan.link,
            label = scan.label,
            onDone = host::scanDone,
            onBack = host::scanBack,
            onCopy = { runCatching { clipboard.setText(AnnotatedString(About.UPI_ID)) }.isSuccess },
            form = DeviceForm.Desktop,
        )
    }

    val thanks = host.thanks
    if (thanks != null && !host.kidsLock && !host.pinProfile) {
        val since = counters.supporterSince.takeIf { it > 0L } ?: System.currentTimeMillis()
        SponsorThanksDialog(
            start = thanks,
            since = SponsorCopy.since(s, since),
            onSupported = host::supported,
            onNotThisTime = {},
            onShare = {
                if (runCatching { clipboard.setText(AnnotatedString(About.SITE)) }.isSuccess) toast(s.commonLinkCopied)
            },
            onWrite = { OpenExternal.browse("mailto:${About.EMAIL}") },
            onDone = host::thanksDone,
            art = clayPainter(ClayPicture.Thanks),
            medalArt = clayPainter(ClayPicture.Medal),
            form = DeviceForm.Desktop,
        )
    }
}

/**
 * The first run's sponsor page on the desktop (place 1), after the chats question: the same sheet
 * as every other place, as a page, with the line that says where to find it again. It never takes
 * the shared clock ([SponsorHost.claimSetup] only moves the first ask to day 3 of use). Esc and
 * Continue at nothing end it as skipped; Remind me and Don't ask again mean what they say; Sponsor
 * (the code for a phone) and Buy Me a Coffee (the browser) end it as opened.
 */
@Composable
internal fun DesktopSponsorSetup(host: SponsorHost, onEnd: (OnboardingSteps.Outcome) -> Unit) {
    val way = host.way ?: return
    val s = LocalStrings.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { val _ = host.claimSetup() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        val _ = runCatching { first.requestFocus() }
    }
    val skip = { onEnd(OnboardingSteps.Outcome.Skipped) }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) skip() }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SponsorSheet(
                way = way,
                onSponsor = { notch ->
                    val link = if (SupportReminder.links && notch.amount > 0) SponsorPrompt.upiLink(About.UPI_LINK, notch.amount) else null
                    if (link != null) {
                        host.showScan(SponsorScan(link, notch.label, SponsorPlace.Setup))
                        onEnd(OnboardingSteps.Outcome.Opened)
                    }
                },
                onCoffee = {
                    if (SupportReminder.links) {
                        host.tapped(SponsorPlace.Setup)
                        OpenExternal.browse(About.COFFEE)
                        host.linkedOut()
                        onEnd(OnboardingSteps.Outcome.Opened)
                    }
                },
                onRemind = {
                    host.remindLater(SponsorPlace.Setup)
                    skip()
                },
                onNever = {
                    host.never(SponsorPlace.Setup)
                    skip()
                },
                onClose = skip,
                art = clayPainter(ClayPicture.Sponsor),
                form = DeviceForm.Desktop,
                firstFocus = first,
            )
            Text(s.supportPlaceSetupNote, style = MaterialTheme.typography.bodySmall, color = Tone.muted, textAlign = TextAlign.Center)
        }
    }
}

private const val CARD_DELAY_MS = 4_000L
