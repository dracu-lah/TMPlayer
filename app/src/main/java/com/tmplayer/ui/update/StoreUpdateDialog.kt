package com.tmplayer.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.tmplayer.data.Store
import com.tmplayer.data.StoreOffer
import com.tmplayer.data.StoreUpdatePolicy
import com.tmplayer.data.UpdateState
import com.tmplayer.data.UpdateWords
import com.tmplayer.data.Updates
import com.tmplayer.data.checkUpdatesNow
import com.tmplayer.data.release
import com.tmplayer.data.updateScheduler
import com.tmplayer.i18n.L
import com.tmplayer.platform.Background
import com.tmplayer.ui.components.FloatingWindow
import com.tmplayer.ui.components.PhonePad
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.TmSecondaryButton
import com.tmplayer.ui.components.UpdateCard
import com.tmplayer.ui.components.UpdateCardProgress
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.paneAction
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface
import kotlinx.coroutines.launch

/** What a button of the store's update dialog does. */
internal enum class StoreAction { UpdateNow, Restart, Retry, CheckAgain, OpenStore, Later, Skip, Close }

/**
 * What the Google Play update dialog says and offers for one state, as plain data so the words and
 * the buttons are tested without a screen. [primary] is the button the remote lands on (null while
 * Play works and there is nothing to press but [others]); [checking] is the one state whose button
 * shows a wait instead.
 */
internal data class StoreDialogModel(
    val title: String,
    val installed: String?,
    val status: String,
    val statusIsError: Boolean,
    val progress: UpdateCardProgress,
    val primary: StoreAction?,
    val others: List<StoreAction>,
    val checking: Boolean = false,
)

internal fun storeDialogModel(state: UpdateState, offer: StoreOffer?, installedVersion: String): StoreDialogModel {
    val release = state.release
    val installed = release?.let { UpdateWords.youHave(installedVersion) }
    fun titleOf() = release?.let { UpdateWords.title(it, (state as? UpdateState.Available)?.skipped == true) }
        ?: L.updateUpToDate
    return when (state) {
        is UpdateState.Available -> StoreDialogModel(
            title = titleOf(),
            installed = installed,
            status = if (offer?.immediate == true) L.updateStoreAvailableImmediate else L.updateStoreAvailableFlexible,
            statusIsError = false,
            progress = UpdateCardProgress.None,
            primary = StoreAction.UpdateNow,
            others = buildList {
                add(StoreAction.Later)
                if (StoreUpdatePolicy.canSkip(offer)) add(StoreAction.Skip)
            },
        )
        is UpdateState.Downloading -> StoreDialogModel(
            title = titleOf(),
            installed = installed,
            status = L.updateStoreDownloading,
            statusIsError = false,
            progress = state.fraction?.let(UpdateCardProgress::Part) ?: UpdateCardProgress.Unknown,
            primary = null,
            // Closing hides it: Play goes on downloading, and the pill brings the dialog back.
            others = listOf(StoreAction.Close),
        )
        is UpdateState.Downloaded -> StoreDialogModel(
            title = titleOf(),
            installed = installed,
            status = L.updateStoreDownloaded,
            statusIsError = false,
            progress = UpdateCardProgress.None,
            primary = StoreAction.Restart,
            others = listOf(StoreAction.Later),
        )
        is UpdateState.Installing -> StoreDialogModel(
            title = titleOf(),
            installed = installed,
            status = L.updateInstallingRestart,
            statusIsError = false,
            progress = UpdateCardProgress.Unknown,
            primary = null,
            others = listOf(StoreAction.Close),
        )
        is UpdateState.Failed -> StoreDialogModel(
            title = titleOf(),
            installed = installed,
            status = state.message,
            statusIsError = true,
            progress = UpdateCardProgress.None,
            // An update is known: try its flow again. Nothing known: ask Play again.
            primary = if (release != null && offer != null) StoreAction.Retry else StoreAction.CheckAgain,
            others = listOf(StoreAction.OpenStore, StoreAction.Close),
        )
        is UpdateState.Checking -> StoreDialogModel(
            title = L.updateCheckingForUpdates,
            installed = null,
            status = L.updateStoreAsking,
            statusIsError = false,
            progress = UpdateCardProgress.None,
            primary = StoreAction.CheckAgain,
            others = listOf(StoreAction.Close),
            checking = true,
        )
        // Ready belongs to the APK installer, never reported by a store: treated as nothing on offer.
        is UpdateState.Idle, is UpdateState.Ready -> StoreDialogModel(
            title = L.updateUpToDate,
            installed = null,
            status = L.updateStoreNewest(version = installedVersion),
            statusIsError = false,
            progress = UpdateCardProgress.None,
            primary = StoreAction.CheckAgain,
            others = listOf(StoreAction.Close),
        )
    }
}

private fun StoreAction.label(): String = when (this) {
    StoreAction.UpdateNow -> UpdateWords.UPDATE_NOW
    StoreAction.Restart -> L.updateRestartToUpdate
    StoreAction.Retry -> UpdateWords.TRY_AGAIN
    StoreAction.CheckAgain -> L.updateCheckAgain
    StoreAction.OpenStore -> L.updateStoreOpen
    StoreAction.Later -> UpdateWords.LATER
    StoreAction.Skip -> UpdateWords.SKIP
    StoreAction.Close -> L.commonClose
}

/**
 * The update popup of the Google Play build: the same card as [UpdateDialog] (the dot, the pill and
 * Settings open this one when [Updates.viaStore]), but Play does the downloading, so there is no
 * size, no install permission and no release page. Flexible: *Update now* asks Play, which asks
 * the viewer, downloads in the background, and then this says *Restart to update*. Important
 * updates are immediate: Play's own screen takes over. A remote steps along the buttons; the
 * first one has focus.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoreUpdateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updates.state.collectAsStateWithLifecycle()
    val offer by Store.updates.offer.collectAsStateWithLifecycle()
    val scheduler = remember { updateScheduler(context) }
    val touch = isTouch()
    // Play's page could not be opened (no Play on this device): say so in the line under the title.
    var noStore by remember { mutableStateOf(false) }
    val model = storeDialogModel(state, offer, Updates.installedVersion).let {
        if (noStore) it.copy(status = L.updateStoreUnavailable, statusIsError = true) else it
    }

    val act: (StoreAction) -> Unit = { action ->
        when (action) {
            StoreAction.UpdateNow, StoreAction.Retry -> if (offer != null) Store.updates.start() else scope.launch { checkUpdatesNow(context) }
            StoreAction.Restart -> Store.updates.restart()
            // On the process's scope: the dialog may close before Play answers.
            StoreAction.CheckAgain -> Background.scope.launch { checkUpdatesNow(context) }
            StoreAction.OpenStore -> noStore = !Store.updates.openStorePage(context)
            StoreAction.Later -> {
                Background.scope.launch { scheduler.remindLater() }
                onDismiss()
            }
            StoreAction.Skip -> {
                state.release?.let { Background.scope.launch { scheduler.skip(it.version) } }
                onDismiss()
            }
            StoreAction.Close -> onDismiss()
        }
    }

    if (touch) {
        TouchStoreUpdateDialog(model, act, onDismiss)
        return
    }

    val first = remember { FocusRequester() }
    FloatingWindow(onDismiss = onDismiss, ignoreRelease = true) {
        val panel = min(maxWidth - PhonePad.Side * 2, PANEL_MAX)
        UpdateCard(
            title = model.title,
            installed = model.installed,
            points = emptyList(),
            status = model.status,
            statusIsError = model.statusIsError,
            progress = model.progress,
            tv = true,
            modifier = Modifier.width(panel).padding(vertical = 24.dp).floatingSurface(),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                model.primary?.let { primary ->
                    TmButton(
                        onClick = { act(primary) },
                        loading = model.checking,
                        busyLabel = L.updateChecking,
                        modifier = Modifier.focusRequester(first).paneAction(),
                    ) { Text(primary.label()) }
                }
                model.others.forEachIndexed { index, action ->
                    TmSecondaryButton(
                        onClick = { act(action) },
                        modifier = (if (model.primary == null && index == 0) Modifier.focusRequester(first) else Modifier).paneAction(),
                    ) { Text(action.label()) }
                }
            }
        }
    }
    // A remote needs a starting point, and the one the dialog is for: again whenever the buttons change
    // (an offer became a download, a download became a restart).
    LaunchedEffect(model.primary, model.others) { val _ = runCatching { first.requestFocus() } }
}

/** As wide as this dialog ever gets, on any screen (the same ceiling as [UpdateDialog]). */
private val PANEL_MAX = 620.dp

/** The phone's and tablet's version: a dialog of its own, the main action across the width. */
@Composable
internal fun TouchStoreUpdateDialog(model: StoreDialogModel, act: (StoreAction) -> Unit, onDismiss: () -> Unit) {
    val short = LocalConfiguration.current.screenHeightDp < SHORT_SCREEN
    val downloading = model.progress != UpdateCardProgress.None
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = !downloading),
    ) {
        UpdateCard(
            title = model.title,
            installed = model.installed,
            points = emptyList(),
            status = model.status,
            statusIsError = model.statusIsError,
            progress = model.progress,
            split = short,
            modifier = Modifier
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = if (short) 12.dp else 24.dp)
                .widthIn(max = if (short) 860.dp else 560.dp)
                .floatingSurface(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                model.primary?.let { primary ->
                    PressButton(
                        onClick = { act(primary) },
                        enabled = !model.checking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { M3Text(if (model.checking) L.updateChecking else primary.label()) }
                }
                // Two ways out side by side, as the GitHub dialog has them; one alone across the width.
                Row(Modifier.fillMaxWidth()) {
                    model.others.forEach { action ->
                        TextButton(onClick = { act(action) }, modifier = Modifier.weight(1f)) {
                            M3Text(action.label(), color = if (action == StoreAction.Skip) Tone.muted else Tone.text)
                        }
                    }
                }
            }
        }
    }
}

/** Below this height (dp) the phone's card goes side by side. */
private const val SHORT_SCREEN = 520
