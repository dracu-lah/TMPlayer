package com.tmplayer.ui.settings

import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SignOutGate
import com.tmplayer.data.SignOutResult
import com.tmplayer.data.StorageSplit
import com.tmplayer.data.Td
import com.tmplayer.data.WatchedStore
import com.tmplayer.platform.Logger
import com.tmplayer.ui.components.FloatingWindow
import com.tmplayer.ui.components.Spinner
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.TmSecondaryButton
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.lock.PinPad
import com.tmplayer.ui.lock.PinPurpose
import com.tmplayer.ui.lock.SlowSignOut
import com.tmplayer.ui.lock.rememberSignOutSlow
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Where a sign out is: nothing, the first question, or past it (the backup, the failure, the sign out itself). */
enum class SignOutPhase { Idle, Asking, Running }

/** The prompt the host shows now. */
internal enum class SignOutPrompt { None, Ask, Saving, BackupFailed, Failed }

/** How a sign out ended, for the host to lift its busy page and the shell to land (UR-15). */
internal sealed interface SignOutEnd {
    /** Signed out. [profileLeft]: another profile opened in its place. */
    data class Out(val profileLeft: Boolean) : SignOutEnd

    /** Nothing was signed out, and the profiles' own notice says why (refused, cut short, a switch under way). */
    data object Stayed : SignOutEnd

    /** It failed part way: the question comes back as "did not finish" with Try again. */
    data object Failed : SignOutEnd
}

/**
 * What a sign out reaches outside the screen: Telegram's line and logout wait, the downloads' size and
 * the sign out itself. The defaults are the real ones; a test stands in for Telegram and the profiles.
 */
internal class SignOutWorld(
    /** No connection to Telegram as Sign out is pressed (D23). */
    val offline: () -> Boolean = { !Td.connected.value },
    /** Telegram's logout is being waited for. */
    val waiting: StateFlow<Boolean> = Td.logOutWaiting,
    /** "Sign out here anyway": ends that wait. */
    val skip: () -> Unit = Td::skipLogOut,
    /** The downloads' size on the disk, for the question's tick. */
    val measureDownloads: suspend (Context) -> Long = { StorageSplit.measure(it).downloadBytes },
    /** The sign out itself, with the downloads' tick and the profile the question named; null runs the real one. */
    val run: (suspend (deleteDownloads: Boolean, asked: String?) -> SignOutEnd)? = null,
    /** Returns once Telegram is ready: the downloads are first measured [warmUpAfterMs] after it. */
    val ready: suspend () -> Unit = { Td.auth.first { it is com.tmplayer.data.AuthState.Ready } },
    /** How long after Telegram is ready the downloads are first measured, so the first question opens at its final size. */
    val warmUpAfterMs: Long = DOWNLOADS_WARM_UP_MS,
    /** The longest the busy page waits for the sign out to answer before it says it did not finish. */
    val giveUpAfterMs: Long = GIVE_UP_MS,
) {
    companion object {
        val Live = SignOutWorld()

        /** Late enough to stay out of Home's first rows and posters. */
        const val DOWNLOADS_WARM_UP_MS = 20_000L

        /**
         * Above every bounded step of a sign out added up: the profile's long jobs stopping (30 s),
         * Telegram's logout (15 s) and the new session (30 s), and the next profile opening.
         */
        const val GIVE_UP_MS = 120_000L
    }
}

/**
 * The downloads' size the question quotes, kept between questions (UR-15, "Sign out cost today"): the
 * dialog opens at its final height with the last figure, and a fresh one is measured behind it. Null
 * until first measured in this process; a sign out forgets it, the next profile's downloads are its own.
 */
internal object SignOutDownloads {
    private val _bytes = MutableStateFlow<Long?>(null)
    val bytes: StateFlow<Long?> = _bytes.asStateFlow()

    @Volatile
    private var warmed = false

    /** Measures again off the main thread; a measure that fails keeps the figure there was. */
    suspend fun refresh(measure: suspend () -> Long) {
        val now = try {
            withContext(Dispatchers.IO) { measure() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("SignOutHost", "the downloads could not be measured for the sign out question", e)
            return
        }
        _bytes.value = now.coerceAtLeast(0L)
    }

    /** True once a process (until [forget]): the one early measure the host makes by itself. */
    fun claimWarmUp(): Boolean {
        if (warmed) return false
        warmed = true
        return true
    }

    fun forget() {
        _bytes.value = null
        warmed = false
    }
}

/**
 * Everything a sign out holds between the press and the end (WP-02): the prompt, the two ticks, the
 * backup job, the busy page. It lives at the app shell, above Browse and Settings, so the TV's account
 * menu, the phone's popover and Settings all send the same [request], and a backup started from a
 * menu finishes after that menu has closed: nothing here belongs to a screen that can be left. Make it
 * with [rememberSignOutState], draw it with [SignOutHost].
 */
@Stable
class SignOutState internal constructor(asking: Boolean = false) {
    private var prompt by mutableStateOf(if (asking) SignOutPrompt.Ask else SignOutPrompt.None)
    internal var failedReason by mutableStateOf("")

    /** The sign out dialog's tick box. Off every time it opens: downloads are the viewer's files. */
    internal var alsoDeleteDownloads by mutableStateOf(false)

    /** "Save a backup before you sign out" (FQ12): on every time the dialog opens, one tick to turn it off. */
    internal var backupFirst by mutableStateOf(true)

    /** The app lock's PIN was given for this question (when Settings' own gate is not open). */
    internal var pinOk by mutableStateOf(false)

    /** The backup and the sign out itself, on the host's own scope so a closing menu cannot cancel them. */
    internal var job: Job? = null

    /** When the question was asked ([System.nanoTime]), for the time to its first frame (tm-perf). */
    internal var askedAt = 0L

    /** The sign out is under way after the first question: the busy page is up. */
    var signingOut by mutableStateOf(false)
        internal set

    /** The one other profile that opens after this sign out ("Opening {name}"); null when none, or the picker follows. */
    internal var opening by mutableStateOf<String?>(null)

    /** No connection to Telegram when the sign out started (D23): the busy page says so from the start. */
    internal var offline by mutableStateOf(false)

    internal val asking: Boolean get() = prompt == SignOutPrompt.Ask

    internal fun show(next: SignOutPrompt) {
        prompt = next
    }

    internal fun promptNow(): SignOutPrompt = prompt

    val phase: SignOutPhase
        get() = when {
            prompt == SignOutPrompt.Ask -> SignOutPhase.Asking
            prompt != SignOutPrompt.None || signingOut -> SignOutPhase.Running
            else -> SignOutPhase.Idle
        }

    /**
     * Asks "Sign out of Telegram as <name>?". A second request while a prompt is up, or a sign out
     * is running, is ignored: the same press twice never stacks two questions or two sign outs.
     */
    fun request(): Boolean {
        if (phase != SignOutPhase.Idle) return false
        alsoDeleteDownloads = false
        backupFirst = true
        pinOk = false
        askedAt = System.nanoTime()
        prompt = SignOutPrompt.Ask
        return true
    }

    /**
     * The app locked, or left the screen, while a question stood: the question and the PIN given for
     * it go, so it asks the PIN again (SEC-03, whatever the lock's options). A backup that failed goes
     * too, its Sign out anyway with it. A backup that is already running stays: nothing of it is
     * drawn while locked, and it is not cut.
     */
    internal fun appLocked() {
        pinOk = false
        if (prompt == SignOutPrompt.Ask || prompt == SignOutPrompt.BackupFailed || prompt == SignOutPrompt.Failed) {
            prompt = SignOutPrompt.None
            alsoDeleteDownloads = false
            backupFirst = true
        }
    }

    internal fun reset() {
        pinOk = false
        prompt = SignOutPrompt.None
        alsoDeleteDownloads = false
        backupFirst = true
    }

    /** The question is answered and the sign out starts: the prompts go and the busy page comes up. */
    internal fun startBusy(offline: Boolean, opening: String?) {
        reset()
        this.offline = offline
        this.opening = opening
        signingOut = true
    }

    /** The busy page lifts; a [SignOutEnd.Failed] brings the question back as "did not finish". */
    internal fun finish(end: SignOutEnd) {
        signingOut = false
        opening = null
        offline = false
        if (end == SignOutEnd.Failed) prompt = SignOutPrompt.Failed
    }

    /**
     * The no profiles sign out ([forget] this device's data, then [logOut] of Telegram): "Signing out…"
     * ends whatever happens, and a failure is said with Try again instead of a line left up for good.
     * True when it went through.
     */
    internal suspend fun signOutAlone(forget: suspend () -> Unit, logOut: suspend () -> Unit): Boolean {
        return try {
            forget()
            logOut()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("SignOutHost", "signing out failed", e)
            prompt = SignOutPrompt.Failed
            false
        } finally {
            signingOut = false
        }
    }

    internal companion object {
        /** This process: a question saved by another one (the process died) is not asked again. */
        private val process: String = "p" + kotlin.random.Random.nextLong().toULong().toString(16)

        /**
         * Only the first question survives a rotation: nothing has run yet, and a lost later prompt is
         * harmless. A process started again asks nothing (SEC-05): it would show the account's name
         * before the app lock is read.
         */
        val Saver: Saver<SignOutState, String> = Saver(
            save = { if (it.asking) process else "" },
            restore = { SignOutState(asking = it == process) },
        )
    }
}

@Composable
fun rememberSignOutState(): SignOutState = rememberSaveable(saver = SignOutState.Saver) { SignOutState() }

/**
 * The one other profile a sign out of the open one lands on, named on the busy page: null with none
 * left (the sign in follows) or with two or more (the picker follows).
 */
internal fun openingNext(list: com.tmplayer.data.AccountList?): String? =
    list?.profiles?.filter { it.id != list.activeId }?.singleOrNull()?.shownName?.takeIf { it.isNotBlank() }

/**
 * The sign out prompts, the busy page and the work behind them, composed once at the shell (WP-02,
 * UR-15). Texts are Settings' own `settings.sign_out_*`, with the backup tick, for every profile count;
 * the title names the account when one is known ([name]). The sign out itself goes through
 * [com.tmplayer.ui.lock.ProfileFlow.signOutOpen], which signs out the open profile only.
 *
 * @param onLoggedOut the shell moves on once the profile is signed out: nothing of Settings stays below.
 * @param afterSignOut told first whether another profile opened in its place, so the shell knows
 *   whether the intro comes back ([com.tmplayer.data.IntroRules.afterSignOut]).
 */
@Composable
fun SignOutHost(
    state: SignOutState,
    name: String?,
    settings: SettingsStore,
    watchedStore: WatchedStore,
    onLoggedOut: () -> Unit,
    /**
     * Whether Settings' own gate is open (the app lock's PIN given this visit, or none set). Signing out
     * is Settings' press: with a PIN set and the gate shut (from the bar's menu, the phone's popover) the
     * PIN is asked first, and a wrong PIN or Cancel signs nothing out.
     */
    settingsUnlocked: Boolean = com.tmplayer.data.SettingsUnlock.unlocked.collectAsState().value,
    /** More than one profile on this device; null reads it from the profile list. */
    severalProfiles: Boolean? = null,
    /** The app lock is shut ("ask when the app opens"): no prompt is drawn over it, and a question waiting is dropped. */
    appLocked: Boolean = false,
    afterSignOut: (profileLeft: Boolean) -> Unit = {},
) = SignOutHostWith(
    world = SignOutWorld.Live,
    state = state,
    name = name,
    settings = settings,
    watchedStore = watchedStore,
    onLoggedOut = onLoggedOut,
    settingsUnlocked = settingsUnlocked,
    severalProfiles = severalProfiles,
    appLocked = appLocked,
    afterSignOut = afterSignOut,
)

/** [SignOutHost] over a [SignOutWorld] a test can stand in for. */
@Composable
internal fun SignOutHostWith(
    world: SignOutWorld,
    state: SignOutState,
    name: String?,
    settings: SettingsStore,
    watchedStore: WatchedStore,
    onLoggedOut: () -> Unit,
    settingsUnlocked: Boolean,
    severalProfiles: Boolean?,
    appLocked: Boolean,
    afterSignOut: (profileLeft: Boolean) -> Unit,
    /** The profile list; read from the device's profiles when not given. */
    profiles: StateFlow<com.tmplayer.data.AccountList?>? = null,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val named = name?.takeIf { it.isNotBlank() }
    val lock by settings.appLock.collectAsState(initial = null)
    // A lock not yet read decides nothing: no question and no pad until the store has answered.
    val gate = SignOutGate.of(lock, settingsUnlocked, state.pinOk)
    LaunchedEffect(appLocked) { if (appLocked) state.appLocked() }
    // The app leaving the screen drops the question and its PIN whatever the lock's options (SEC-03).
    DisposableEffect(state) {
        val off = com.tmplayer.data.SettingsUnlock.onAppLeft { state.appLocked() }
        onDispose { off() }
    }
    val profileFlow = remember(profiles) { if (profiles == null) com.tmplayer.ui.profiles.AndroidProfiles.flow(context) else null }
    val profileList by remember(profileFlow, profiles) {
        profiles ?: profileFlow?.switcher?.profiles ?: MutableStateFlow(null)
    }.collectAsState()
    val several = severalProfiles ?: (profileList?.let { com.tmplayer.data.ProfilePicker.atLaunch(it) } == true)
    val title = if (named != null) s.settingsSignOutTitleNamed(named) else s.settingsSignOutTitle
    val downloadBytes by SignOutDownloads.bytes.collectAsState()

    // The downloads' size, measured once a while after Telegram is ready, so even the first question
    // opens at its final height; and again behind every question, for the next one.
    LaunchedEffect(Unit) {
        if (!SignOutDownloads.claimWarmUp()) return@LaunchedEffect
        world.ready()
        delay(world.warmUpAfterMs)
        SignOutDownloads.refresh { world.measureDownloads(context) }
    }
    LaunchedEffect(state.asking) {
        if (!state.asking) return@LaunchedEffect
        // The time from the press to the question's first frame (tm-perf in logcat; Perfetto has the
        // frame itself). The target is the next vsync, with no change of height after it.
        withFrameNanos { }
        if (state.askedAt != 0L) com.tmplayer.data.PerfLog.mark("sign out question first frame", state.askedAt)
        SignOutDownloads.refresh { world.measureDownloads(context) }
    }

    // A backup that cannot be saved is shown with the way out (BackupFailed) and never keeps the
    // viewer from signing out.
    fun signOutNow(withBackup: Boolean) {
        // A second press while the first is under way (two quick OKs) starts nothing more.
        if (state.job?.isActive == true) return
        val deleteDownloads = state.alsoDeleteDownloads
        // The profile the question named, as it was answered: a switch that lands while the backup
        // is sent never has another profile signed out under this one's question (SEC-04).
        val asked = profileList?.activeId
        val opening = openingNext(profileList)
        // The prompt changes before anything launches, so the next press finds another prompt.
        if (withBackup) {
            // A prompt, not a spinner: Sign out anyway stays in reach while the backup is sent.
            state.show(SignOutPrompt.Saving)
        } else {
            state.startBusy(world.offline(), opening)
        }
        // On the app's scope, not the composition's: the host leaves the screen with the gates
        // (the app lock, a profile switch) and the job must neither be cut nor leave "Saving" up.
        state.job = com.tmplayer.platform.Background.scope.launch {
            if (withBackup) {
                val service = com.tmplayer.data.BackupService(
                    settings = settings,
                    watched = watchedStore,
                    metadata = com.tmplayer.online.OnlineMetadata.current?.store,
                    appVersion = com.tmplayer.BuildConfig.VERSION_NAME,
                    bookmarks = com.tmplayer.data.BookmarkStore(context),
                )
                val result = com.tmplayer.data.SignOutBackup.save({ service.export() }, service.fileName(), settings = settings)
                // Cancelled (Cancel, or Sign out anyway): what the answer was no longer matters.
                kotlin.coroutines.coroutineContext.ensureActive()
                if (result is com.tmplayer.data.BackupSend.Failed) {
                    state.failedReason = result.reason
                    state.show(SignOutPrompt.BackupFailed)
                    return@launch
                }
                state.startBusy(world.offline(), opening)
            }
            var end: SignOutEnd = SignOutEnd.Stayed
            try {
                // A sign out that never answers (the profiles' work stuck) still ends: the page lifts
                // into "did not finish" with Try again instead of holding the app for good.
                end = withTimeoutOrNull(world.giveUpAfterMs) {
                    world.run?.invoke(deleteDownloads, asked)
                        ?: signOutForReal(context, settings, watchedStore, state, deleteDownloads, asked)
                } ?: SignOutEnd.Failed.also { Logger.w("SignOutHost", "the sign out did not answer in ${world.giveUpAfterMs} ms; the page lifts") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("SignOutHost", "the sign out failed", e)
                end = SignOutEnd.Failed
            } finally {
                val ended = end
                // Whatever happened, the busy page lifts, and on the main thread with the shell's move.
                withContext(NonCancellable + Dispatchers.Main) {
                    if (ended is SignOutEnd.Out) {
                        SignOutDownloads.forget()
                        afterSignOut(ended.profileLeft)
                        // The shell's root switches under the busy page before it lifts.
                        onLoggedOut()
                    }
                    state.finish(ended)
                }
            }
        }
    }

    // Over a locked app nothing is drawn, whatever is pending. A sign out under way goes on, and its
    // page is drawn again once the lock is given.
    if (appLocked) return

    if (state.signingOut) {
        SignOutBusyPage(
            line = state.opening?.let { s.profilesSwitching(it) } ?: s.settingsSigningOut,
            offline = state.offline,
            waiting = world.waiting,
            onSkip = world.skip,
        )
    }

    when (state.promptNow()) {
        SignOutPrompt.None -> Unit

        // The PIN first, in a window of its own over whatever asked (the TV's menu stays under it): a wrong
        // PIN or Cancel closes the question and signs nothing out.
        SignOutPrompt.Ask -> if (gate == SignOutGate.Wait) {
            Unit
        } else if (gate == SignOutGate.Pin) {
            FloatingWindow(onDismiss = { state.reset() }) {
                PinPad(
                    settings = settings,
                    purpose = PinPurpose.Check,
                    title = s.lockEnterForSignOut,
                    onDone = { state.pinOk = true },
                    onCancel = { state.reset() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            SignOutQuestion(
                title = title,
                // With other profiles on the device the words say they stay (the web's accounts.sign_out_message).
                message = if (several && named != null) s.profilesSignOutBody(named) else s.settingsSignOutMessage,
                state = state,
                downloadBytes = downloadBytes,
                onConfirm = { signOutNow(withBackup = state.backupFirst) },
            )
        }

        SignOutPrompt.Saving -> TvConfirm(
            title = title,
            message = s.signoutBackupSaving,
            confirmLabel = s.signoutBackupAnyway,
            onConfirm = {
                state.job?.cancel()
                signOutNow(withBackup = false)
            },
            onDismiss = {
                state.job?.cancel()
                state.reset()
            },
        )

        // The backup could not be saved: the reason, and the way out. Back returns to the first
        // dialog (where Sign out tries again, or the tick can be turned off); Sign out anyway goes on.
        SignOutPrompt.BackupFailed -> TvConfirm(
            title = s.signoutBackupFailedTitle,
            message = s.signoutBackupFailedMessage(state.failedReason),
            detail = s.signoutBackupFailedDetail,
            confirmLabel = s.signoutBackupAnyway,
            cancelLabel = s.commonBack,
            onConfirm = { signOutNow(withBackup = false) },
            onDismiss = { state.show(SignOutPrompt.Ask) },
        )

        // The sign out itself failed (SEC-06): what happened, and Try again.
        SignOutPrompt.Failed -> TvConfirm(
            title = title,
            message = com.tmplayer.i18n.L.settingsSignOutDidNotFinish,
            confirmLabel = com.tmplayer.i18n.L.commonTryAgain,
            onConfirm = { signOutNow(withBackup = false) },
            onDismiss = { state.reset() },
        )
    }
}

/**
 * The sign out of the open profile, through the profiles when this device has them (HX88): only this
 * profile goes, then the picker, the one left, or the sign in when it was the last. Without them, this
 * device's data, then Telegram's logout.
 */
private suspend fun signOutForReal(
    context: Context,
    settings: SettingsStore,
    watchedStore: WatchedStore,
    state: SignOutState,
    deleteDownloads: Boolean,
    asked: String?,
): SignOutEnd {
    val flow = com.tmplayer.ui.profiles.AndroidProfiles.flow(context)
    if (flow != null) {
        // The flow answers exactly once, whichever way its work ends.
        val result = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { answer ->
                flow.signOutOpen(deleteDownloads, expected = asked) { result -> if (answer.isActive) answer.resume(result) }
            }
        }
        // Not signed out (cancelled while it waited, refused): the profiles' notice says so.
        return if (result is SignOutResult.SignedOut) SignOutEnd.Out(profileLeft = result.next != null) else SignOutEnd.Stayed
    }
    val done = state.signOutAlone(
        forget = { forgetAccount(context, settings, watchedStore, deleteDownloads) },
        logOut = { Td.logOut() },
    )
    return if (done) SignOutEnd.Out(profileLeft = false) else SignOutEnd.Failed
}

/**
 * "Sign out of Telegram as <name>?" with the backup tick and the downloads' tick. On touch a Material
 * dialog with Sign out filled in the error colour; on a television the shared prompt, Cancel focused
 * first. The downloads' part is drawn from the size already known, so the dialog opens at its final
 * height; while no size was ever measured its room is kept, empty.
 */
@Composable
private fun SignOutQuestion(
    title: String,
    message: String,
    state: SignOutState,
    downloadBytes: Long?,
    onConfirm: () -> Unit,
) {
    val s = LocalStrings.current
    val ticks: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // On by default (FQ12): a backup of the settings, places and bookmarks in the
            // viewer's own Saved Messages, sent before anything is cleared.
            TickRow(
                label = s.signoutBackupTick,
                checked = state.backupFirst,
                onToggle = { state.backupFirst = !state.backupFirst },
            )
            DownloadsPart(downloadBytes) { bytes ->
                TickRow(
                    label = s.settingsSignOutDeleteDownloads(s.formatter.bytes(bytes)),
                    checked = state.alsoDeleteDownloads,
                    onToggle = { state.alsoDeleteDownloads = !state.alsoDeleteDownloads },
                )
            }
        }
    }
    if (!isTouch()) {
        TvConfirm(
            title = title,
            message = message,
            confirmLabel = s.settingsSignOutConfirm,
            extra = {
                Column {
                    ticks()
                    DownloadsPart(downloadBytes) {
                        Text(
                            s.settingsSignOutDownloadsStay,
                            style = MaterialTheme.typography.bodySmall,
                            color = Tone.muted,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            onConfirm = onConfirm,
            onDismiss = { state.reset() },
        )
        return
    }
    TmAlertDialog(
        onDismissRequest = { state.reset() },
        title = { Text(title) },
        text = {
            // Scrolls when it has to: a phone on its side at a large font keeps its buttons in reach.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                ticks()
            }
        },
        confirmButton = {
            TmButton(onClick = onConfirm, destructive = true, modifier = Modifier.testTag(SIGN_OUT_CONFIRM_TAG)) {
                Text(s.settingsSignOutConfirm)
            }
        },
        dismissButton = {
            TextButton(onClick = { state.reset() }) { Text(s.commonCancel) }
        },
    )
}

/**
 * The downloads' part of the question: drawn with a size above zero, nothing with none, and its room
 * kept (invisible, out of reach of focus and a screen reader) while the size was never measured.
 */
@Composable
private fun DownloadsPart(bytes: Long?, content: @Composable (Long) -> Unit) {
    when {
        bytes == null -> Box(
            Modifier
                .alpha(0f)
                .clearAndSetSemantics { }
                .focusProperties { onEnter = { cancelFocusChange() } }
                .focusGroup(),
        ) { content(0L) }
        bytes > 0L -> content(bytes)
    }
}

/**
 * "Signing out…" over the whole app (UR-15): a spinner and the line, nothing to press, Back does
 * nothing. In a window of its own, so the remote, a tap and a screen reader cannot reach the shell
 * changing under it. When Telegram is slow to answer, or at once with no connection (D23), the way
 * out appears under the line and takes the remote.
 */
@Composable
private fun SignOutBusyPage(line: String, offline: Boolean, waiting: StateFlow<Boolean>, onSkip: () -> Unit) {
    val s = LocalStrings.current
    val waitingNow by waiting.collectAsState()
    val slow = rememberSignOutSlow(waitingNow, offline)
    // The gate's own panel stays away while this page offers the skip itself.
    DisposableEffect(Unit) {
        SlowSignOut.heldByPage.value = true
        onDispose { SlowSignOut.heldByPage.value = false }
    }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // The page is its own ground: no dim behind it to flash while it fades in.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        val motion = rememberMotionAllowed()
        val fade = remember { Animatable(if (motion) 0f else 1f) }
        LaunchedEffect(Unit) { fade.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard)) }
        // Holds the remote while there is nothing to press, so no key reaches what is behind.
        val holder = remember { FocusRequester() }
        val skipFocus = remember { FocusRequester() }
        var pressed by remember { mutableStateOf(false) }
        val offerSkip = slow && !pressed
        LaunchedEffect(Unit) { val _ = runCatching { holder.requestFocus() } }
        LaunchedEffect(offerSkip) { if (offerSkip) { val _ = runCatching { skipFocus.requestFocus() } } }
        Box(
            Modifier
                .fillMaxSize()
                .alpha(fade.value)
                .background(Tone.background)
                .testTag(SIGN_OUT_BUSY_TAG)
                .focusRequester(holder)
                .focusable(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 360.dp).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spinner(size = 48.dp, strokeWidth = 4.dp)
                Text(
                    line,
                    style = MaterialTheme.typography.titleMedium,
                    color = Tone.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                // With no connection the page says from the start what the sign out will be.
                val note = when {
                    offline -> s.settingsSignOutOffline
                    slow -> s.profilesSignOutSlowBody
                    else -> null
                }
                if (note != null) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Tone.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (offerSkip) {
                    TmSecondaryButton(
                        onClick = {
                            // One press only: after it the choice is gone and the page just says it is working.
                            if (!pressed) {
                                pressed = true
                                val _ = runCatching { holder.requestFocus() }
                                onSkip()
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp).focusRequester(skipFocus),
                    ) {
                        Text(s.profilesSignOutHereAnyway)
                    }
                }
            }
        }
    }
}

internal const val SIGN_OUT_BUSY_TAG = "sign_out_busy"
internal const val SIGN_OUT_CONFIRM_TAG = "sign_out_confirm"
