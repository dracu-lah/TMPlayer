package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressTonalButton
import com.tmplayer.ui.components.TmAlertDialog
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.tmplayer.data.BackupSend
import com.tmplayer.data.BackupService
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SignOutBackup
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.Job
import com.tmplayer.data.StorageRelocationPlan
import com.tmplayer.data.Td
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.BookmarkStore
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where the sign out dialog is: asking, saving the backup to Saved Messages first, or that having failed. */
private sealed interface SignOutPhase {
    data object Asking : SignOutPhase
    data object Saving : SignOutPhase
    data class Failed(val reason: String) : SignOutPhase

    /** The sign out is under way: the busy overlay covers the window until it ends (UR-15). */
    data class Busy(val line: String, val offline: Boolean) : SignOutPhase
}

/**
 * Signing out (B6, Decision E5). Downloads are files in the viewer's own folder now, not cache, so
 * they stay unless the box is ticked; favourites, history, the watched list and the cache go as before.
 *
 * "Save a backup before you sign out" (FQ12): one more box, ticked, that sends the settings backup to
 * the viewer's own Saved Messages before anything is cleared. While it saves the dialog says so and
 * keeps "Sign out anyway" in reach; a failure says why and offers the same, or Back to try again.
 * It never keeps the viewer from signing out.
 */
@Composable
internal fun SignOutDialog(state: ShellState, onDismiss: () -> Unit, name: String? = null) {
    val s = LocalStrings.current
    val settings = state.settings
    // Signing out is Settings' press: asked from the big screen's menu with a PIN set and Settings shut
    // (WP-02), the app lock's PIN comes first, and a wrong PIN or Cancel signs nothing out.
    val lock by settings.appLock.collectAsState(initial = null)
    var pinGiven by remember { mutableStateOf(false) }
    val named = name?.takeIf { it.isNotBlank() }
    val title = if (named != null) s.settingsSignOutTitleNamed(named) else s.signoutTitle
    var alsoDownloads by remember { mutableStateOf(false) }
    var backupFirst by remember { mutableStateOf(true) }
    var phase by remember { mutableStateOf<SignOutPhase>(SignOutPhase.Asking) }
    var saving by remember { mutableStateOf<Job?>(null) }
    var size by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) {
        size = withContext(Dispatchers.IO) { DownloadIndex.bytesOnDisk(runCatchingCancellable { settings.downloadsNow() }.getOrDefault(emptyList())) }
    }
    // The profile the question named, when it was answered (SEC-04): a switch landing while the
    // backup is sent never has another profile signed out under this one's question.
    var asked by remember { mutableStateOf<String?>(null) }
    fun answered() {
        asked = com.tmplayer.data.AccountSwitcher.current()?.profiles?.value?.activeId
    }
    fun signOutNow() {
        // One sign out at a time for both hosts (the menu's, Settings' page): a second confirm while
        // the first is queued signs nothing out again (SEC-08).
        if (state.signingOut) {
            onDismiss()
            return
        }
        val deleteDownloads = alsoDownloads
        // The busy overlay stays up over the window until the sign out ends, then the dialog goes:
        // the sign in window, the next profile, or the page it was asked from with the notice.
        val list = com.tmplayer.data.AccountSwitcher.current()?.profiles?.value
        val opening = list?.profiles?.filter { it.id != list.activeId }?.singleOrNull()?.shownName?.takeIf { it.isNotBlank() }
        phase = SignOutPhase.Busy(line = opening?.let { s.profilesSwitching(it) } ?: s.settingsSigningOut, offline = !Td.connected.value)
        // On the process's scope, not this dialog's: closing the dialog cancelled its scope
        // part way, every step's runCatching swallowed the cancel, nothing was cleared and the
        // logout itself was never sent, so the window sat on Connecting for good.
        // Through the profiles (HX88): only this profile goes ([desktopForgetProfile] says what),
        // then the picker, the one left, or the sign in when it was the last. The flow runs on the
        // app's scope: a switch builds this window again.
        val flow = com.tmplayer.desktop.profiles.DesktopProfiles.flow()
        state.signingOut = true
        if (flow != null) {
            flow.signOutOpen(deleteDownloads, expected = asked) { result ->
                java.awt.EventQueue.invokeLater {
                    state.signingOut = false
                    if (result is com.tmplayer.data.SignOutResult.SignedOut) {
                        state.showChats(com.tmplayer.ui.browse.BrowseSection.of(com.tmplayer.ui.browse.BrowseTab.Chats))
                    }
                    onDismiss()
                }
            }
            return
        }
        com.tmplayer.platform.Background.scope.launch {
            try {
                signOut(settings, deleteDownloads, state.watched, state.bookmarks)
                withContext(Dispatchers.Main) {
                    state.showChats(com.tmplayer.ui.browse.BrowseSection.of(com.tmplayer.ui.browse.BrowseTab.Chats))
                }
                Td.logOut()
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                    state.signingOut = false
                    onDismiss()
                }
            }
        }

    }
    fun saveThenSignOut() {
        // A second press while the backup is sent starts nothing more.
        if (phase == SignOutPhase.Saving) return
        phase = SignOutPhase.Saving
        // On the process's scope, so the popover or the page closing never cancels the backup half way.
        saving = com.tmplayer.platform.Background.scope.launch {
            val service = BackupService(settings, state.watched, OnlineMetadata.current?.store, com.tmplayer.desktop.BuildInfo.VERSION, bookmarks = state.bookmarks)
            val result = SignOutBackup.save({ service.export() }, service.fileName(), settings = settings)
            ensureActive()
            if (result is BackupSend.Failed) phase = SignOutPhase.Failed(result.reason) else signOutNow()
        }
    }
    // A sign out already under way (asked from the other host): no second question (SEC-08).
    if (state.signingOut && phase == SignOutPhase.Asking) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    // A lock not yet read decides nothing: no question and no pad until the store has answered.
    val gate = com.tmplayer.data.SignOutGate.of(lock, state.settingsUnlocked, pinGiven)
    if (gate == com.tmplayer.data.SignOutGate.Wait) return
    if (gate == com.tmplayer.data.SignOutGate.Pin) {
        AccountPinDialog(state, onDone = { pinGiven = true }, onCancel = onDismiss)
        return
    }
    when (val shown = phase) {
        SignOutPhase.Asking -> SignOutConfirmDialog(
            title = title,
            message = s.signoutBody(DesktopPaths.profileDownloadsDir.path),
            onDismiss = onDismiss,
            onConfirm = {
                answered()
                if (backupFirst) saveThenSignOut() else signOutNow()
            },
            ticks = {
                Column {
                    CheckRow(backupFirst, { backupFirst = it }, s.signoutBackupTick)
                    CheckRow(
                        alsoDownloads,
                        { alsoDownloads = it },
                        if (size > 0) s.commonWithDetail(s.signoutDeleteDownloads, StorageRelocationPlan.size(size)) else s.signoutDeleteDownloads,
                    )
                }
            },
        )
        SignOutPhase.Saving -> ConfirmDialog(
            title = title,
            message = s.signoutBackupSaving,
            confirmLabel = s.signoutBackupAnyway,
            onDismiss = {
                saving?.cancel()
                onDismiss()
            },
            onConfirm = {
                saving?.cancel()
                signOutNow()
            },
        )
        is SignOutPhase.Failed -> ConfirmDialog(
            title = s.signoutBackupFailedTitle,
            message = s.signoutBackupFailedMessage(shown.reason),
            detail = s.signoutBackupFailedDetail,
            cancelLabel = s.commonBack,
            confirmLabel = s.signoutBackupAnyway,
            onDismiss = { phase = SignOutPhase.Asking },
            onConfirm = { signOutNow() },
        )
        is SignOutPhase.Busy -> SignOutBusyOverlay(
            line = shown.line,
            offline = shown.offline,
            waiting = Td.logOutWaiting,
            onSkip = Td::skipLogOut,
        )
    }
}

/**
 * The sign out question (UR-15): Sign out filled in the error colour, Cancel beside it with the
 * focus, so Enter pressed out of habit keeps the account; Esc and a click outside cancel.
 */
@Composable
internal fun SignOutConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    ticks: @Composable () -> Unit,
) {
    val s = LocalStrings.current
    val cancelFocus = remember { FocusRequester() }
    TmAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // Scrolls, so a small window or a large interface size keeps the buttons in reach.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message)
                ticks()
            }
        },
        confirmButton = {
            PressButton(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(s.signoutConfirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancelFocus)) { Text(s.commonCancel) }
        },
    )
    LaunchedEffect(Unit) { val _ = runCatching { cancelFocus.requestFocus() } }
}

/**
 * "Signing out…" over the whole window (UR-15): a spinner and the line, nothing behind it reachable
 * by the mouse or the keyboard, Esc does nothing. When Telegram is slow to answer, or at once with
 * no connection (D23), "Sign out here anyway" appears under it with the focus.
 */
@Composable
internal fun SignOutBusyOverlay(line: String, offline: Boolean, waiting: StateFlow<Boolean>, onSkip: () -> Unit) {
    val s = LocalStrings.current
    val waitingNow by waiting.collectAsState()
    val slow = com.tmplayer.ui.lock.rememberSignOutSlow(waitingNow, offline)
    // The gate's own panel stays away while this overlay offers the skip itself.
    DisposableEffect(Unit) {
        com.tmplayer.ui.lock.SlowSignOut.heldByPage.value = true
        onDispose { com.tmplayer.ui.lock.SlowSignOut.heldByPage.value = false }
    }
    var pressed by remember { mutableStateOf(false) }
    val offerSkip = slow && !pressed
    val holder = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    Popup(
        popupPositionProvider = WholeWindow,
        onDismissRequest = null,
        properties = PopupProperties(focusable = true, dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        LaunchedEffect(Unit) { val _ = runCatching { holder.requestFocus() } }
        LaunchedEffect(offerSkip) { if (offerSkip) { val _ = runCatching { skipFocus.requestFocus() } } }
        Box(
            Modifier
                .fillMaxSize()
                .background(com.tmplayer.ui.theme.Tone.background)
                // Every click lands here, not on the window under it.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
                // Keys stop here too; the skip button takes its own Enter and Space first.
                .onKeyEvent { true }
                .focusRequester(holder)
                .focusable()
                .testTag(SIGN_OUT_OVERLAY_TAG),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.widthIn(max = 360.dp).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(48.dp).clearAndSetSemantics { }, color = com.tmplayer.ui.theme.Tone.accent, strokeWidth = 4.dp)
                Text(
                    line,
                    style = MaterialTheme.typography.titleMedium,
                    color = com.tmplayer.ui.theme.Tone.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                val note = when {
                    offline -> s.settingsSignOutOffline
                    slow -> s.profilesSignOutSlowBody
                    else -> null
                }
                if (note != null) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = com.tmplayer.ui.theme.Tone.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
                if (offerSkip) {
                    PressTonalButton(
                        onClick = {
                            // One press only: after it the choice is gone and the overlay just says it is working.
                            if (!pressed) {
                                pressed = true
                                val _ = runCatching { holder.requestFocus() }
                                onSkip()
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp).focusRequester(skipFocus),
                    ) { Text(s.profilesSignOutHereAnyway) }
                }
            }
        }
    }
}

/** Places a popup over the whole window, from its top start corner. */
private object WholeWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset = IntOffset.Zero
}

internal const val SIGN_OUT_OVERLAY_TAG = "sign_out_overlay"

/**
 * Everything this app knows about the account that is leaving goes, except the downloads that
 * have a file of their own, which stay in the index unless [deleteDownloads].
 */
internal suspend fun signOut(
    settings: SettingsStore,
    deleteDownloads: Boolean,
    watched: WatchedStore? = null,
    bookmarks: BookmarkStore? = null,
    moves: suspend (deleteDownloads: Boolean) -> Unit =
        com.tmplayer.desktop.DesktopServices.downloads.signOutMoves(com.tmplayer.data.Accounts.stamp.folder),
    subtitlePicks: () -> java.io.File = { java.io.File(com.tmplayer.desktop.DesktopPaths.dataDir, "online-subtitle-picks.json") },
) {
    com.tmplayer.ui.browse.ChatPageVisit.app.reset()
    // First, so a video still moving in neither records itself after the wipe nor stays behind.
    moves(deleteDownloads)
    val downloads = runCatchingCancellable { settings.downloadsNow() }.getOrDefault(emptyList())
    if (deleteDownloads) downloads.forEach { val _ = runCatching { DownloadIndex.delete(settings, it) }.logFailure("SignOut", "DownloadIndex.delete") }
    // TDLib's logOut destroys its own files as well, so a large cache is not waited on for long.
    val _ = runCatchingCancellable { withTimeoutOrNull(CLEAR_CACHE_MS) { Td.clearMediaCache() } }
    // The viewer's own API pair goes with the account, unless this sign out is how a new one is taken up (HX112).
    val _ = runCatchingCancellable { Td.forgetApiPair(keepPending = true) }
    // Consent was the leaving account's to give: reporting stops, and a crash waiting to be asked
    // about goes, as on the phone. clearEverything turns the switch itself off.
    val _ = runCatching { com.tmplayer.desktop.DesktopCrashReports.stop() }
    val _ = runCatching { com.tmplayer.desktop.DesktopCrashReports.discardPending() }
    val _ = runCatchingCancellable { settings.clearEverything(keepDownloads = !deleteDownloads) }.logFailure("SignOut", "settings.clearEverything")
    // What this account watched is its own as much as the preferences are, and it lives in a
    // file of its own, so it is cleared on its own, and so is Watch later, which shares it.
    val _ = watched?.let {
        val _ = runCatching { it.clear() }
        runCatching { it.watchLater.clear() }
    }
    // The bookmarks go with it, for the same reason.
    val _ = bookmarks?.let { runCatching { it.clear() } }
    val _ = runCatching { com.tmplayer.data.SavedMessagesBackup.forgetFiles() }
    // The online subtitles picked for this account's videos, and their kept copies (HX25).
    val _ = runCatching { com.tmplayer.online.OnlineSubtitles.current?.picks?.clear() }
    com.tmplayer.online.SubtitlePicks.wipe(subtitlePicks())
    // The subtitle files remembered from chats, kept beside them.
    val _ = runCatching { com.tmplayer.desktop.player.ChatSubtitleMemory.current?.clear() }
    com.tmplayer.online.FileSubtitlePicks.wipe(subtitlePicks().resolveSibling("file-subtitle-picks.json"))
}

/** How long signing out waits for the video cache to be cleared before logging out regardless. */
private const val CLEAR_CACHE_MS = 5_000L

/** The app lock's PIN in a window of its own, before a sign out asked from outside Settings. */
@Composable
private fun AccountPinDialog(state: ShellState, onDone: () -> Unit, onCancel: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier
                .width(380.dp)
                .height(600.dp)
                .background(com.tmplayer.ui.theme.Tone.background),
        ) {
            com.tmplayer.ui.lock.PinPad(
                settings = state.settings,
                purpose = com.tmplayer.ui.lock.PinPurpose.Check,
                title = LocalStrings.current.lockEnterForSignOut,
                onDone = { onDone() },
                onCancel = onCancel,
            )
        }
    }
}
