package com.tmplayer.ui.connect

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AccountSwitcher
import com.tmplayer.data.ApiPair
import com.tmplayer.data.ApiPairInput
import com.tmplayer.data.ApiPairOutcome
import com.tmplayer.data.ApiPairRules
import com.tmplayer.data.ApiPairStatus
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Td
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.dpadLeavesFieldOnTv
import com.tmplayer.ui.components.liveMessage
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.onboarding.QuietButton
import com.tmplayer.ui.onboarding.SetupButton
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import kotlinx.coroutines.launch

/**
 * "Your own API ID" (HX112): sign in with an API ID and hash made at my.telegram.org in place of
 * TMPlayer's, for a network that limits or blocks the app's own. Off unless set; the two are entered
 * and saved together ([ApiPairRules]) and kept per account on this device only ([Td.chooseApiPair]).
 *
 * Reached beside "Proxy settings": the sign in screens' help (a button on a television) and
 * Settings, Troubleshooting. [onSignOut] is the app's own sign out, given while signed in: TDLib
 * ties an account's database to the ID it signed in with, so a new ID waits for a sign out.
 */
@Composable
fun ApiIdScreen(onClose: () -> Unit, onSignOut: (() -> Unit)?, modifier: Modifier = Modifier) {
    val status by Td.apiPair.collectAsState()
    LaunchedEffect(Unit) { runCatching { Td.refreshApiPair() } }
    val several = (AccountSwitcher.current()?.profiles?.value?.profiles?.size ?: 1) > 1
    ApiIdPane(
        status = status,
        onSignOut = onSignOut,
        severalAccounts = several,
        choose = { pair -> Td.chooseApiPair(pair) },
        onClose = onClose,
        modifier = modifier,
    )
}

/** [ApiIdScreen]'s content, given what it reads, so a test drives it without TDLib. */
@Composable
fun ApiIdPane(
    status: ApiPairStatus,
    onSignOut: (() -> Unit)?,
    severalAccounts: Boolean,
    choose: suspend (ApiPair?) -> ApiPairOutcome,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val form = deviceForm()
    val tv = form == DeviceForm.Tv
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    BackHandler(onBack = onClose)

    // The id is no secret and comes back filled in; the hash never does, so it is never on screen
    // unless typed here and shown on purpose.
    var id by remember { mutableStateOf(status.wanted?.id?.toString().orEmpty()) }
    var hash by remember { mutableStateOf("") }
    var hashSecond by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var idWrong by remember { mutableStateOf(false) }
    var hashWrong by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val idFocus = remember { FocusRequester() }
    val hashFocus = remember { FocusRequester() }
    val signedIn = onSignOut != null

    fun answer(outcome: ApiPairOutcome) {
        when (outcome) {
            ApiPairOutcome.Restarting -> onClose()
            ApiPairOutcome.NeedsSignOut -> {
                onClose()
                onSignOut?.invoke()
            }
            ApiPairOutcome.Pending -> notice = s.apiidPending
            ApiPairOutcome.Failed -> notice = s.apiidFailed
            ApiPairOutcome.InUse -> notice = null
        }
    }

    fun run(pair: ApiPair?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                answer(choose(pair))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = s.apiidFailed
            } finally {
                busy = false
            }
        }
    }

    val submit: () -> Unit = {
        notice = null
        when (val input = ApiPairRules.check(id, if (tv) hash + hashSecond else hash)) {
            is ApiPairInput.Valid -> {
                idWrong = false
                hashWrong = false
                run(input.pair)
            }
            is ApiPairInput.Invalid -> {
                idWrong = input.idWrong
                hashWrong = input.hashWrong
                // To the first box to fix, which brings it and its reason into view (a remote's
                // focus was on the button at the foot, the reason scrolled away above it).
                runCatching { (if (input.idWrong) idFocus else hashFocus).requestFocus() }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (tv) runCatching { idFocus.requestFocus() }
    }
    // The file is read after the first frame: its id fills the box unless something was typed.
    LaunchedEffect(status.wanted?.id) {
        if (id.isEmpty()) status.wanted?.id?.let { id = it.toString() }
    }

    val outer = when (form) {
        DeviceForm.Tv -> Modifier.padding(horizontal = Tv.SafeH, vertical = Tv.SafeV)
        DeviceForm.Desktop -> Modifier.padding(horizontal = 40.dp, vertical = 28.dp)
        DeviceForm.Phone -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)
    }
    Box(modifier.fillMaxSize().background(Tone.background).then(outer), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuietButton(s.commonBack, icon = true, onClick = onClose)
            Text(s.apiidTitle, style = MaterialTheme.typography.headlineMedium, color = Tone.text)
            Text(s.apiidBlurb, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            Text(
                status.inUse?.let { s.apiidInUseOwn(it.id.toString()) } ?: s.apiidBuiltIn,
                style = MaterialTheme.typography.labelLarge,
                color = if (status.inUse != null) Tone.accent else Tone.muted,
                modifier = Modifier.testTag(API_ID_STATUS_TAG),
            )
            if (status.pending) {
                Text(s.apiidPending, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            }

            Text(s.apiidHow, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            if (tv) {
                // No browser to send a television to: the address, to type on a phone or computer.
                Text(s.apiidSiteTv, style = MaterialTheme.typography.titleSmall, color = Tone.text)
            } else {
                QuietButton(s.apiidOpenSite, onClick = { runCatching { uri.openUri(SITE) } })
            }

            OutlinedTextField(
                value = id,
                onValueChange = { id = it.take(ID_MAX); idWrong = false },
                label = { Text(s.apiidIdLabel) },
                singleLine = true,
                isError = idWrong,
                supportingText = if (idWrong) ({ Text(s.apiidIdWrong) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().focusRequester(idFocus).dpadLeavesFieldOnTv().testTag(API_ID_FIELD_TAG),
            )
            val masked = if (shown) VisualTransformation.None else PasswordVisualTransformation()
            val hashKeys = KeyboardOptions(
                keyboardType = if (shown) KeyboardType.Ascii else KeyboardType.Password,
                imeAction = ImeAction.Next,
                autoCorrectEnabled = false,
            )
            if (tv) {
                // Sixteen characters a box: a remote's on-screen keyboard has no paste, and a half is
                // easier to check against the page than all 32 at once.
                OutlinedTextField(
                    value = hash,
                    onValueChange = { hash = it.take(HALF_MAX); hashWrong = false },
                    label = { Text(s.apiidHashFirst) },
                    singleLine = true,
                    isError = hashWrong,
                    visualTransformation = masked,
                    keyboardOptions = hashKeys,
                    modifier = Modifier.fillMaxWidth().focusRequester(hashFocus).dpadLeavesFieldOnTv().testTag(API_HASH_FIELD_TAG),
                )
                OutlinedTextField(
                    value = hashSecond,
                    onValueChange = { hashSecond = it.take(HALF_MAX); hashWrong = false },
                    label = { Text(s.apiidHashSecond) },
                    singleLine = true,
                    isError = hashWrong,
                    supportingText = if (hashWrong) ({ Text(s.apiidHashWrong) }) else null,
                    visualTransformation = masked,
                    keyboardOptions = hashKeys.copy(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().dpadLeavesFieldOnTv().testTag(API_HASH_SECOND_TAG),
                )
            } else {
                OutlinedTextField(
                    value = hash,
                    onValueChange = { hash = it.take(HASH_MAX); hashWrong = false },
                    label = { Text(s.apiidHashLabel) },
                    singleLine = true,
                    isError = hashWrong,
                    supportingText = if (hashWrong) ({ Text(s.apiidHashWrong) }) else null,
                    visualTransformation = masked,
                    keyboardOptions = hashKeys.copy(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(hashFocus).testTag(API_HASH_FIELD_TAG),
                )
            }
            QuietButton(if (shown) s.commonHide else s.commonShow, modifier = Modifier.testTag(API_SHOW_TAG), onClick = { shown = !shown })

            if (signedIn) {
                Text(s.apiidSignOutNeeded, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                if (severalAccounts) Text(s.apiidSignOutProfiles, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            }
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.text, modifier = Modifier.liveMessage()) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SetupButton(
                    if (signedIn) s.apiidSaveSignOut else s.apiidSave,
                    primary = true,
                    modifier = Modifier.testTag(API_SAVE_TAG),
                    busy = busy,
                    onClick = submit,
                )
                if (status.inUse != null || status.wanted != null) {
                    QuietButton(s.apiidReset, modifier = Modifier.testTag(API_RESET_TAG), onClick = {
                        notice = null
                        run(null)
                    })
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(s.apiidPrivacy, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            Text(s.apiidPerAccount, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Whether the API ID screen is up: one switch for the window, as [ProxyScreenState], since it is
 * reached from the sign in screens and from Settings and drawn by one [ApiIdScreenHost].
 */
object ApiIdScreenState {
    var open by mutableStateOf(false)
}

/** [ApiIdScreen] over everything while [ApiIdScreenState.open]; put it last in the window's `Box`. */
@Composable
fun ApiIdScreenHost(onSignOut: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (ApiIdScreenState.open) ApiIdScreen(onClose = { ApiIdScreenState.open = false }, onSignOut = onSignOut, modifier = modifier)
}

private const val SITE = "https://my.telegram.org"
private const val ID_MAX = 12
private const val HALF_MAX = 24
private const val HASH_MAX = 48

const val API_ID_FIELD_TAG = "api-id"
const val API_HASH_FIELD_TAG = "api-hash"
const val API_HASH_SECOND_TAG = "api-hash-second"
const val API_SHOW_TAG = "api-show"
const val API_SAVE_TAG = "api-save"
const val API_RESET_TAG = "api-reset"
const val API_ID_STATUS_TAG = "api-status"
