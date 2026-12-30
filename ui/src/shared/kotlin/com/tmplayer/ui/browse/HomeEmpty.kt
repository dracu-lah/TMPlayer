package com.tmplayer.ui.browse

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.tmplayer.ui.components.EmptyArt
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone

/**
 * Home with nothing in it yet: one card on [Tone.surface] that says how to get a first video in.
 * The empty pages' picture ([EmptyArt]), the heading, [body] (where to forward a video), and when there is
 * somewhere to send the viewer, a bright pill ([HeroPill]), [button], which takes
 * the remote's focus through [focus]. Under a rule, the line on starring chats, with its own chip.
 *
 * The phone, the television and the desktop all draw this one, so a first run looks the same on
 * each; the caller centres it and lets it scroll.
 */
@Composable
fun FirstVideoCard(
    title: String,
    body: String,
    more: String,
    button: String?,
    onButton: () -> Unit,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
) {
    val touch = isTouch()
    Column(
        modifier
            .widthIn(max = if (touch) 480.dp else 600.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.ExtraLarge))
            .background(Tone.surface)
            .padding(horizontal = if (touch) 20.dp else 32.dp, vertical = if (touch) 24.dp else 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 16.dp),
    ) {
        EmptyArt(TmIcons.Bookmark, size = if (touch) 72.dp else 88.dp)
        Text(
            title,
            style = (if (touch) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium)
                .copy(fontWeight = FontWeight.Bold),
            color = Tone.text,
            textAlign = TextAlign.Center,
        )
        Text(
            body,
            style = if (touch) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
            color = Tone.muted,
            textAlign = TextAlign.Center,
        )
        if (button != null) {
            HeroPill(
                label = button,
                onClick = onButton,
                focus = focus,
                icon = null,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        HorizontalDivider(color = Tone.outline, modifier = Modifier.padding(top = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconChip(TmIcons.StarOutline)
            Text(
                more,
                style = if (touch) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = Tone.muted,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Home's empty page, worded for the viewer: the first run's card (forward a video to Saved
 * Messages) for an account that has not chosen its chats, and, once chats are chosen
 * ([AddedMode.Picked]), "Nothing to show from your chosen chats yet" with the way to
 * [AddChatsRequest] (ON-15): the forwarding advice would contradict the choice just made. The
 * phone, the television and the desktop all draw this one.
 *
 * With [allWatched] (Hide watched left nothing to show) it says so instead, with the way to Home's
 * settings ([onSettings]): an account full of watched videos is no first run.
 */
@Composable
fun HomeEmptyCard(
    onOpenSaved: () -> Unit,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    allWatched: Boolean = false,
    onSettings: () -> Unit = {},
) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    if (allWatched) {
        HomeNoticeCard(s.seriesAllWatched, s.settingsHomeHideWatchedOn, onSettings, modifier, focus)
        return
    }
    val picked = com.tmplayer.data.AddedChats.choice.collectAsState().value.mode == com.tmplayer.data.AddedMode.Picked
    if (picked) {
        FirstVideoCard(
            title = s.homeNothingPickedTitle,
            body = s.homeNothingPickedBody,
            more = s.homeFirstMore,
            button = s.pickerChooseChats,
            onButton = { AddChatsRequest.ask() },
            modifier = modifier,
            focus = focus,
        )
    } else {
        FirstVideoCard(
            title = s.homeFirstTitle,
            body = s.homeFirstBody,
            more = s.homeFirstMore,
            button = s.homeFirstOpenSaved,
            onButton = onOpenSaved,
            modifier = modifier,
            focus = focus,
        )
    }
}

/**
 * A television's one row hint: a small icon, the sentence and, with [onClick], a small [button] at
 * its end. Never focusable but for that button.
 */
@Composable
fun TvHintRow(text: String, button: String, onClick: (() -> Unit)?, icon: ImageVector, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.Large))
            .background(Tone.surface)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconChip(icon, size = 28.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.weight(1f))
        if (onClick != null) HeroPill(label = button, onClick = onClick, icon = null, calm = true, small = true)
    }
}

/**
 * The quiet card under Home's rows when no chat is starred: a star in an icon chip and how to
 * add one. Without [onChoose] (the television) it is never focusable: the remote has nothing to
 * do here but dismiss it, and the way to star a chat is in the chat list, which the words name. With [onChoose]
 * (the phone) a button takes the viewer to the chats to star them, so the card is not an
 * instruction to find a gesture (Raju 4.4). With [onDismiss] it has a "Not now" button, laid out as
 * [KeepPlaceCard]'s, which the remote reaches too.
 */
@Composable
fun FavouritesHintCard(
    text: String,
    start: Dp,
    end: Dp,
    modifier: Modifier = Modifier,
    buttonLabel: String? = null,
    onChoose: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    val touch = isTouch()
    // As [KeepPlaceCard]: the card goes the moment a button is pressed, so the remote moves up
    // to the row above first (or lets go).
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun leave() {
        if (!focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)) focusManager.clearFocus()
    }
    val choose = onChoose?.let { go -> { leave(); go() } }
    val notNow = onDismiss?.let { go -> { leave(); go() } }
    // A television's: one short row, the sentence and a small Not now at its end, whole on screen
    // under the first row.
    if (!touch && choose == null) {
        TvHintRow(text, s.homeFavouritesNotNow, notNow, TmIcons.StarOutline, modifier.padding(start = start, end = end))
        return
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = start, end = end)
            .clip(RoundedCornerShape(Corner.Large))
            .background(Tone.surface)
            .padding(horizontal = 16.dp, vertical = if (touch) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 18.dp)) {
            IconChip(TmIcons.StarOutline, size = if (touch) 36.dp else 44.dp)
            Text(
                text,
                style = if (touch) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = Tone.muted,
                modifier = Modifier.weight(1f),
            )
        }
        val chooseLabel = buttonLabel
        if ((choose != null && chooseLabel != null) || notNow != null) {
            // Stacked and as wide as the card where it is narrow; side by side where there is room.
            androidx.compose.foundation.layout.BoxWithConstraints {
                if (maxWidth < 480.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (choose != null && chooseLabel != null) HeroPill(label = chooseLabel, onClick = choose, stretch = true, icon = TmIcons.StarOutline)
                        if (notNow != null) HeroPill(label = s.homeFavouritesNotNow, onClick = notNow, stretch = true, icon = null, calm = true)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (choose != null && chooseLabel != null) HeroPill(label = chooseLabel, onClick = choose, icon = TmIcons.StarOutline)
                        if (notNow != null) HeroPill(label = s.homeFavouritesNotNow, onClick = notNow, icon = null, calm = true)
                    }
                }
            }
        }
    }
}

/**
 * Home with every row turned off in Settings ([com.tmplayer.data.HomeLayout.allOff]): says so,
 * with the way to Home's settings, which takes the remote's focus through [focus]. The caller
 * centres it, as [FirstVideoCard].
 */
@Composable
fun HomeOffCard(onSettings: () -> Unit, modifier: Modifier = Modifier, focus: FocusRequester? = null) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    HomeNoticeCard(s.homeOffTitle, s.homeOffBody, onSettings, modifier, focus)
}

/** Why Home is empty, and the way to Home's settings. */
@Composable
private fun HomeNoticeCard(title: String, body: String, onSettings: () -> Unit, modifier: Modifier, focus: FocusRequester?) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    val touch = isTouch()
    Column(
        modifier
            .widthIn(max = if (touch) 480.dp else 600.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.ExtraLarge))
            .background(Tone.surface)
            .padding(horizontal = if (touch) 20.dp else 32.dp, vertical = if (touch) 24.dp else 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 16.dp),
    ) {
        EmptyArt(TmIcons.Home, size = if (touch) 72.dp else 88.dp)
        Text(
            title,
            style = (if (touch) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium)
                .copy(fontWeight = FontWeight.Bold),
            color = Tone.text,
            textAlign = TextAlign.Center,
        )
        Text(
            body,
            style = if (touch) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
            color = Tone.muted,
            textAlign = TextAlign.Center,
        )
        HeroPill(label = s.homeEdit, onClick = onSettings, focus = focus, icon = TmIcons.Settings, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * In Recently added's place when it reads the added chats and none is there to read
 * ([com.tmplayer.data.HomeRow.Recent.noneChosen]): what is wrong and the way to the Add chats
 * picker ([AddChatsRequest]), whose button takes the remote's focus through [focus] when this is
 * Home's first row.
 */
@Composable
fun HomeNoneChosenCard(start: Dp, end: Dp, modifier: Modifier = Modifier, focus: FocusRequester? = null, onAddChats: () -> Unit = { AddChatsRequest.ask() }) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    val touch = isTouch()
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = start, end = end)
            .clip(RoundedCornerShape(Corner.Large))
            .background(Tone.surface)
            .padding(horizontal = 16.dp, vertical = if (touch) 14.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 18.dp)) {
            IconChip(TmIcons.ChatsMany, size = if (touch) 36.dp else 44.dp)
            Text(
                s.homeNoneAddedChosen,
                style = if (touch) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = Tone.muted,
                modifier = Modifier.weight(1f),
            )
        }
        HeroPill(label = s.pickerChooseChats, onClick = onAddChats, focus = focus, icon = TmIcons.PersonAdd)
    }
}

/** The settings pages' icon chip: the accent at 12 per cent behind the icon in the accent. */
@Composable
private fun IconChip(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Dp = 36.dp, round: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .clip(if (round) CircleShape else RoundedCornerShape(Corner.Medium))
            .background(Tone.accent.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(size * 0.56f))
    }
}

/**
 * The one question about keeping the viewer's place on all their devices (FQ12), asked once as the
 * last item of Home: what is kept and where, "Yes, keep it" and "Not now". It never comes back
 * after it was shown: Settings, Account holds the same switch. On a phone the buttons stack and
 * are as wide as the card; on a television and the desktop they stand side by side, and the
 * remote reaches them like any other button (Down from the last row, Left and Right between them).
 */
@Composable
fun KeepPlaceCard(
    onYes: () -> Unit,
    onNotNow: () -> Unit,
    start: Dp,
    end: Dp,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    /** Another device already syncs: the card asks to use it here. */
    found: Boolean = false,
    /** The other device's chosen chats, one press ([KeepPlaceCardState.useOffer]). */
    offer: com.tmplayer.data.SyncChats? = null,
    onUseOffer: () -> Unit = {},
    /** Where the PIN is asked before [onUseOffer] runs: taking the offer changes which chats show. */
    offerGate: com.tmplayer.ui.lock.KidsPinGate? = null,
    /** Called once the card has stood on screen for [SEEN_AFTER_MS]. */
    onSeen: () -> Unit = {},
) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    val from = offer?.device?.ifBlank { s.syncplaceConflictOtherDevice }.orEmpty()
    val offerText = when {
        offer == null -> null
        offer.all -> s.syncplaceOfferAll(from)
        offer.ids.isNotEmpty() -> s.syncplaceOfferChats(offer.ids.size, from)
        else -> s.syncplaceOfferFolders(from)
    }
    var onScreen by remember { mutableStateOf(false) }
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        kotlinx.coroutines.delay(SEEN_AFTER_MS)
        onSeen()
    }
    HomeAskCard(
        icon = TmIcons.History,
        title = if (found) s.syncplaceCardFoundTitle else s.syncplaceCardTitle,
        body = s.syncplaceCardBody,
        hint = s.syncplaceCardHint,
        yes = s.syncplaceCardYes,
        no = s.syncplaceCardNo,
        onYes = onYes,
        onNo = onNotNow,
        start = start,
        end = end,
        leaveTo = androidx.compose.ui.focus.FocusDirection.Up,
        // Composed is not seen: at least half of it has to be inside the window.
        modifier = modifier.onGloballyPositioned { onScreen = it.boundsInWindow().height >= it.size.height / 2f && it.size.height > 0 },
        focus = focus,
        extra = offerText?.let { text -> { leave -> OfferRow(text, tv = !isTouch(), onUse = {
            // The remote leaves the card as the offer is taken, so it stays on it while the pad is up.
            val take = { leave(); onUseOffer() }
            if (offerGate != null) offerGate.run(take) else take()
        }) } },
    )
}

internal const val SEEN_AFTER_MS = 1_000L

/**
 * Home's card on a weak device: animations are all on, and it may run smoother with them reduced.
 * Either button ends it; the remote goes on to the row under it.
 */
@Composable
fun EffectsCard(onReduce: () -> Unit, onNotNow: () -> Unit, start: Dp, end: Dp, modifier: Modifier = Modifier) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    HomeAskCard(
        icon = TmIcons.Frames,
        title = s.settingsEffectsCardTitle,
        body = s.settingsEffectsCardBody,
        hint = null,
        yes = s.settingsEffects,
        no = s.settingsEffectsCardNo,
        onYes = onReduce,
        onNo = onNotNow,
        start = start,
        end = end,
        leaveTo = androidx.compose.ui.focus.FocusDirection.Down,
        modifier = modifier,
    )
}

/**
 * [EffectsCard] wired to [settings]: "Reduce animations" turns the switch on, "Not now" keeps what is
 * set; either ends the card for good. "Reduce animations" also dismisses it, so a
 * reset of the Appearance settings does not bring it back.
 */
@Composable
fun EffectsCard(settings: com.tmplayer.data.SettingsStore, start: Dp, end: Dp, modifier: Modifier = Modifier) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    EffectsCard(
        onReduce = {
            scope.launch {
                // Writing the choice takes the card off the page, and this scope with it.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    settings.setEffects(com.tmplayer.data.Effects.reducing(true))
                    settings.dismissCard(com.tmplayer.data.CardIds.EFFECTS_WEAK)
                }
            }
        },
        onNotNow = { scope.launch { settings.dismissCard(com.tmplayer.data.CardIds.EFFECTS_WEAK) } },
        start = start,
        end = end,
        modifier = modifier,
    )
}

/**
 * Home's card that says Fast mode came on by itself, once: Keep closes it, Turn off switches it off.
 * Back does not answer it, and either button sends the remote on to the row under it.
 */
@Composable
fun FastModeCard(onKeep: () -> Unit, onTurnOff: () -> Unit, start: Dp, end: Dp, modifier: Modifier = Modifier) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    HomeAskCard(
        icon = TmIcons.Frames,
        title = s.settingsFastModeCardTitle,
        body = s.settingsFastModeCardBody,
        hint = null,
        yes = s.gridMetaNoticeKeep,
        no = s.gridMetaNoticeTurnOff,
        onYes = onKeep,
        onNo = onTurnOff,
        start = start,
        end = end,
        leaveTo = androidx.compose.ui.focus.FocusDirection.Down,
        modifier = modifier,
    )
}

/** [FastModeCard] wired to [settings]; either answer ends the card for good. */
@Composable
fun FastModeCard(settings: com.tmplayer.data.SettingsStore, start: Dp, end: Dp, modifier: Modifier = Modifier) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    FastModeCard(
        onKeep = { scope.launch { settings.dismissCard(com.tmplayer.data.CardIds.FAST_MODE) } },
        onTurnOff = {
            scope.launch {
                // Writing the choice takes the card off the page, and this scope with it.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    settings.setFastChoice(com.tmplayer.data.FastChoice.Off)
                    settings.dismissCard(com.tmplayer.data.CardIds.FAST_MODE)
                }
            }
        },
        start = start,
        end = end,
        modifier = modifier,
    )
}

/**
 * Home's card of the Android GitHub build once TMPlayer's Google Play page is live: Open Google
 * Play or Not now, shown once. [onSeen] runs when it has stood on screen for [SEEN_AFTER_MS].
 */
@Composable
fun PlayListedCard(onOpen: () -> Unit, onNotNow: () -> Unit, onSeen: () -> Unit, start: Dp, end: Dp, modifier: Modifier = Modifier) {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    var onScreen by remember { mutableStateOf(false) }
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        kotlinx.coroutines.delay(SEEN_AFTER_MS)
        onSeen()
    }
    HomeAskCard(
        icon = TmIcons.Download,
        title = s.playTitle,
        body = s.playBody,
        hint = s.playHint,
        yes = s.playOpen,
        no = s.homeFavouritesNotNow,
        onYes = onOpen,
        onNo = onNotNow,
        start = start,
        end = end,
        leaveTo = androidx.compose.ui.focus.FocusDirection.Down,
        // Composed is not seen: at least half of it has to be inside the window.
        modifier = modifier.onGloballyPositioned { onScreen = it.boundsInWindow().height >= it.size.height / 2f && it.size.height > 0 },
    )
}

/** A notice card on Home with two answers, shared by [KeepPlaceCard], [EffectsCard] and [FastModeCard]. */
@Composable
private fun HomeAskCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    hint: String?,
    yes: String,
    no: String,
    onYes: () -> Unit,
    onNo: () -> Unit,
    start: Dp,
    end: Dp,
    leaveTo: androidx.compose.ui.focus.FocusDirection,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    /** A further answer under the two buttons; [leave] moves the remote off the card first. */
    extra: (@Composable (leave: () -> Unit) -> Unit)? = null,
) {
    val touch = isTouch()
    // The card goes the moment a button is pressed; the remote or the keyboard must not be on it
    // then, or focus is lost with it. It moves up to the row above first (or is let go of).
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun leave() {
        if (!focusManager.moveFocus(leaveTo)) focusManager.clearFocus()
    }
    val pressYes = { leave(); onYes() }
    val pressNo = { leave(); onNo() }
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = start, end = end)
            .clip(RoundedCornerShape(Corner.Large))
            .background(Tone.surface)
            .padding(horizontal = 16.dp, vertical = if (touch) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 18.dp)) {
            IconChip(icon, size = if (touch) 36.dp else 44.dp)
            Text(
                title,
                style = (if (touch) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).copy(fontWeight = FontWeight.SemiBold),
                color = Tone.text,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            body,
            style = if (touch) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            color = Tone.muted,
        )
        if (hint != null) {
            Text(
                hint,
                style = if (touch) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
            )
        }
        // Stacked and as wide as the card where it is narrow (a phone upright); side by side where
        // there is room (a television, the desktop, a phone on its side).
        androidx.compose.foundation.layout.BoxWithConstraints {
            if (maxWidth < 480.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroPill(label = yes, onClick = pressYes, stretch = true, focus = focus, icon = TmIcons.Check)
                    HeroPill(label = no, onClick = pressNo, stretch = true, icon = null, calm = true)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroPill(label = yes, onClick = pressYes, focus = focus, icon = TmIcons.Check)
                    HeroPill(label = no, onClick = pressNo, icon = null, calm = true)
                }
            }
        }
        extra?.invoke(::leave)
    }
}
