package com.tmplayer.ui.sponsor

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.App
import com.tmplayer.BuildConfig
import com.tmplayer.R
import com.tmplayer.data.ChatGate
import com.tmplayer.data.DeviceCountry
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Entitlements
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ProfileUnlock
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.Store
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.SupportRegion
import com.tmplayer.data.SupporterStatus
import com.tmplayer.data.SupporterUi
import com.tmplayer.ui.about.About
import com.tmplayer.ui.about.SponsorCopy
import com.tmplayer.ui.about.SponsorDialog
import com.tmplayer.ui.about.SponsorNotch
import com.tmplayer.ui.about.SponsorScanDialog
import com.tmplayer.ui.about.SponsorSheet
import com.tmplayer.ui.about.SponsorStep
import com.tmplayer.ui.about.SponsorThanks
import com.tmplayer.ui.about.SponsorThanksDialog
import com.tmplayer.ui.about.SponsorWays
import com.tmplayer.ui.components.PhoneSheet
import com.tmplayer.ui.components.SupporterPill
import com.tmplayer.ui.components.rememberActionToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.settings.findActivity
import com.tmplayer.ui.settings.problemWords
import com.tmplayer.ui.update.openLink

/**
 * Where this build may send a sponsor, in one place so the Google Play build can be held to it:
 * with [links] off (Play) there is no UPI link, no Buy Me a Coffee page and no link to the support
 * page, only the store's own sheet (SponsorLinksTest).
 */
object SponsorLinks {

    /** The UPI app's link with [amount] rupees filled in, or null where this build may not link out. */
    fun upi(links: Boolean, amount: Int): String? =
        if (links && amount > 0) SponsorPrompt.upiLink(About.UPI_LINK, amount) else null

    /** Buy Me a Coffee's page, or null where this build may not link out. */
    fun coffee(links: Boolean): String? = if (links) About.COFFEE else null

    /** GitHub Sponsors' page, or null where this build may not link out. */
    fun github(links: Boolean): String? = if (links) About.SPONSORS else null

    /** What Share TMPlayer sends: the site, or on Play the store listing (no page that lists other ways to pay). */
    fun share(links: Boolean, packageName: String): String =
        if (links) About.SITE else "https://play.google.com/store/apps/details?id=$packageName"

    /** Write to me: the developer's mail, the same on every build. */
    const val WRITE = "mailto:${About.EMAIL}"
}

/**
 * The sponsor flow around the shell: makes the [SponsorHost], hands it to the screens through
 * [LocalSponsor], and draws over them the sheet, the code to scan, the thank-you and the old support
 * window (only when no UPI app answered). A phone and a tablet get bottom sheets; a television gets
 * dialogs the remote walks (S4c), and Sponsor there shows the code for a phone, since a television
 * has no UPI app. The player's card has its own host ([com.tmplayer.player.PlayerSponsor]).
 */
@Composable
fun SponsorRoot(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = remember(context) { FormFactor.isTv(context) }
    val s = LocalStrings.current
    val settings = remember(context) { SettingsStore(context.applicationContext) }
    val host = remember(settings) { SponsorHost(settings, App.backgroundScope) }
    val undoToast = rememberActionToast()
    WireSponsor(host) { decline ->
        undoToast(SponsorCopy.decline(s, decline), s.supportDeclineUndo, byPress = true) { host.undo(decline) }
    }
    CompositionLocalProvider(LocalSponsor provides host) { content() }
    SponsorLayer(host, tv)
}

/**
 * The Settings and About row's press on a television: opens the sheet and, once it and everything
 * after it (the code, the thank-you) has closed, gives the remote back to [row] (WP-15). A touch
 * screen just opens the sheet.
 */
@Composable
internal fun rememberSponsorRowOpen(host: SponsorHost, row: FocusRequester, tv: Boolean): () -> Unit {
    var opened by remember(host) { mutableStateOf(false) }
    val up = host.up
    LaunchedEffect(up, opened, tv) {
        if (!tv || !opened || up) return@LaunchedEffect
        opened = false
        repeat(3) {
            withFrameNanos { }
            if (runCatching { row.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    return remember(host) {
        {
            opened = true
            host.openFromSettings()
        }
    }
}

/**
 * Feeds [host] what the screen knows: how this build pays here (Play's prices, UPI in India, Buy Me
 * a Coffee elsewhere), the kids lock and the profile's PIN (locked until read, never failing open),
 * and [onDeclined], which says the warm line with Undo after a decline. The shell's host and the
 * player's ([com.tmplayer.player.PlayerSponsor], S3b) are wired the same way.
 */
@Composable
internal fun WireSponsor(host: SponsorHost, onDeclined: (SponsorDecline) -> Unit) {
    val context = LocalContext.current
    val s = LocalStrings.current
    val india = remember(context) { DeviceCountry.supportOrder(context).first == SupportRegion.Method.Upi }
    val ui by Store.billing.state.collectAsStateWithLifecycle()
    val way = remember(ui.steps, india, s) { SponsorWays.of(SupportReminder.links, india, ui.steps, s) }
    val lock by ChatGate.allowed.collectAsStateWithLifecycle()
    // Null until the profile answered: nothing that pays shows before it is known (never fails open).
    val pin by remember { ProfileUnlock.activeHasPin() }.collectAsStateWithLifecycle(initialValue = null)
    SideEffect {
        host.way = way
        host.kidsLock = lock != null
        host.pinProfile = pin ?: true
        host.gatesRead = pin != null
        host.onDeclined = onDeclined
    }
}

/**
 * The sheet, the thank-you and the old support window of [host], each in a window of its own: a
 * bottom sheet on a touch screen, a dialog the remote walks on a television ([tv]: the player's
 * card on a TV, S3b).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SponsorLayer(host: SponsorHost, tv: Boolean = false) {
    val context = LocalContext.current
    val s = LocalStrings.current
    val ui by Store.billing.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, host) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) host.resumed() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Google Play confirmed a gift made here: the thanks, and the honour badge with its date.
    LaunchedEffect(ui.thanks) { if (ui.thanks) host.storeThanks() }
    val counters by remember(context) { SettingsStore(context.applicationContext).supportCounters }
        .collectAsStateWithLifecycle(initialValue = SupportReminder.Counters())

    val ask = host.ask
    val way = host.way
    if (ask != null && way != null && host.available) {
        val onSponsor = { notch: SponsorNotch -> sponsor(context, host, ask.place, notch) }
        val onCoffee = { coffee(context, host, ask.place) }
        val onGithub = { github(context, host, ask.place) }
        if (tv) {
            // The remote's Back walks one step back; Maybe later (or Back from the first step) puts the ask off.
            SponsorDialog(
                way = way,
                step = ask.step,
                onStep = host::go,
                onSponsor = onSponsor,
                onCoffee = onCoffee,
                onClose = host::putOff,
                onDismiss = host::backOrPutOff,
                onGithub = onGithub,
                asking = ask.asking,
                busy = ui.busy,
                note = playNote(ui, s),
                art = painterResource(R.drawable.clay_sponsor),
                form = DeviceForm.Tv,
            )
        } else {
            // A swipe or a tap outside puts the ask off; the Back button first walks a step back.
            PhoneSheet(onDismissRequest = host::putOff) {
                BackHandler(enabled = ask.step != SponsorStep.Intro) { host.back() }
                SponsorSheet(
                    way = way,
                    step = ask.step,
                    onStep = host::go,
                    onSponsor = onSponsor,
                    onCoffee = onCoffee,
                    onClose = host::putOff,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                    onGithub = onGithub,
                    asking = ask.asking,
                    busy = ui.busy,
                    note = playNote(ui, s),
                    art = painterResource(R.drawable.clay_sponsor),
                )
            }
        }
    }

    // A television's code for a phone, in the sheet's place (no UPI app, no browser to rely on).
    val scan = host.scan
    if (scan != null && BuildConfig.SUPPORT_LINKS && host.available) {
        SponsorScanDialog(
            link = scan.link,
            label = scan.label,
            onDone = host::scanDone,
            onBack = host::scanBack,
            form = if (tv) DeviceForm.Tv else DeviceForm.Phone,
            github = scan.github,
        )
    }

    val thanks = host.thanks
    if (thanks != null && !host.kidsLock && !host.pinProfile) {
        val since = maxOf(counters.supporterSince, ui.sinceMs).takeIf { it > 0L } ?: System.currentTimeMillis()
        val done = {
            host.thanksDone()
            // The gift Play confirmed is consumed only now that its thanks was seen.
            if (ui.thanks || ui.thanksToken != null) Store.billing.thanked()
        }
        if (tv) {
            SponsorThanksDialog(
                start = thanks,
                since = SponsorCopy.since(s, since),
                onSupported = host::supported,
                onNotThisTime = {},
                onShare = { share(context) },
                onWrite = { openLink(context, SponsorLinks.WRITE) },
                onDone = done,
                art = painterResource(R.drawable.clay_thanks),
                medalArt = painterResource(R.drawable.clay_medal),
                form = DeviceForm.Tv,
            )
        } else {
            PhoneSheet(onDismissRequest = done) {
                SponsorThanks(
                    start = thanks,
                    since = SponsorCopy.since(s, since),
                    onSupported = host::supported,
                    onNotThisTime = {},
                    onShare = { share(context) },
                    onWrite = { openLink(context, SponsorLinks.WRITE) },
                    onDone = done,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                    art = painterResource(R.drawable.clay_thanks),
                    medalArt = painterResource(R.drawable.clay_medal),
                )
            }
        }
    }

    // No UPI app answered (or no browser for the page): the old window, with the code to scan from
    // another phone and the UPI ID to copy. Never in the Play build, which has no way out of the app.
    if (BuildConfig.SUPPORT_LINKS && host.noUpiApp) {
        com.tmplayer.ui.settings.SupportDialog(onClose = { host.noUpiApp = false })
    }
}

/** The store's answer under Sponsor on Play: a payment that waits, or what went wrong. */
internal fun playNote(ui: SupporterUi, s: com.tmplayer.i18n.Strings): String? =
    ui.problem?.let { problemWords(it, s) } ?: s.supporterPending.takeIf { ui.waiting }

/**
 * Sponsor at a paid notch: Play's sheet for its step, else the UPI app with the amount filled in;
 * on a television, the code of that same link for a phone to scan.
 */
internal fun sponsor(context: Context, host: SponsorHost, place: SponsorPlace, notch: SponsorNotch) {
    val product = notch.productId
    if (product != null) {
        host.tapped(place)
        // Play's sheet opens over the activity this sheet stands on: the shell's, or the player's.
        context.findActivity()?.let { Store.billing.attach(it) }
        Store.billing.buy(product)
        return
    }
    if (!BuildConfig.SUPPORT_LINKS) return
    val link = SponsorLinks.upi(SupportReminder.links, notch.amount) ?: return
    if (FormFactor.isTv(context)) {
        host.showScan(SponsorScan(link, notch.label, place))
        return
    }
    host.tapped(place)
    val opened = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (opened) {
        host.linkedOut()
    } else {
        host.dismiss()
        host.noUpiApp = true
    }
}

/**
 * Buy Me a Coffee: its page in the browser, where any amount is picked in the viewer's own currency;
 * on a television (no browser to rely on) the page's code for a phone.
 */
internal fun coffee(context: Context, host: SponsorHost, place: SponsorPlace) {
    if (!BuildConfig.SUPPORT_LINKS) return
    val link = SponsorLinks.coffee(SupportReminder.links) ?: return
    if (FormFactor.isTv(context)) {
        host.showScan(SponsorScan(link, null, place))
        return
    }
    host.tapped(place)
    if (openLink(context, link)) {
        host.linkedOut()
    } else {
        host.dismiss()
        host.noUpiApp = true
    }
}

/**
 * GitHub Sponsors: its page in the browser (one time or monthly, picked there); on a television the
 * page's code for a phone. Same gate as Buy Me a Coffee: never on the Play build.
 */
internal fun github(context: Context, host: SponsorHost, place: SponsorPlace) {
    if (!BuildConfig.SUPPORT_LINKS) return
    val link = SponsorLinks.github(SupportReminder.links) ?: return
    if (FormFactor.isTv(context)) {
        host.showScan(SponsorScan(link, null, place, github = true))
        return
    }
    host.tapped(place)
    if (openLink(context, link)) {
        host.linkedOut()
    } else {
        host.dismiss()
        host.noUpiApp = true
    }
}

private fun share(context: Context) {
    val text = SponsorLinks.share(SupportReminder.links, context.packageName)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    val _ = runCatching {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The Supporter pill on a phone's profile (place 10): for Play's confirmed gift ([Entitlements]) and,
 * on every build, for the honour badge kept after "Yes, I supported". Nothing for everyone else.
 */
@Composable
fun SupporterMark(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val status by Entitlements.status.collectAsStateWithLifecycle()
    val counters by remember(context) { SettingsStore(context.applicationContext).supportCounters }
        .collectAsStateWithLifecycle(initialValue = SupportReminder.Counters())
    if (status == SupporterStatus.Supporter || counters.supporter) SupporterPill(modifier)
}

/**
 * The quiet one line (place 7): "TMPlayer is free for everyone and made by one person. Sponsor what
 * feels fair." with Sponsor, on the empty Downloads page and at the top of Chats. No fill, no
 * picture, no X: it is let in under the shared clock like any ask and opens the sheet when pressed.
 * On a television it is one more stop for the remote, in the list's order.
 */
@Composable
fun SponsorQuietRow(modifier: Modifier = Modifier) {
    val sponsor = LocalSponsor.current ?: return
    val s = LocalStrings.current
    LaunchedEffect(sponsor) { val _ = sponsor.claimCard(SponsorPlace.Empty) }
    if (!sponsor.available || SponsorPlace.Empty !in sponsor.cards) return
    com.tmplayer.ui.about.SponsorCard(
        text = s.supportPlaceEmpty,
        onOpen = { sponsor.open(SponsorPlace.Empty) },
        onDismiss = null,
        modifier = modifier,
        quiet = true,
    )
}
