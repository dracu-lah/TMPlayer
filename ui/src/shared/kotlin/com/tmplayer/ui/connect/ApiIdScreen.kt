package com.tmplayer.ui.connect

import com.tmplayer.ui.components.handKeyboardOn
import com.tmplayer.ui.components.tvFieldActions
import com.tmplayer.ui.components.tvField
import com.tmplayer.ui.components.rememberTvFieldState
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.Motion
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
import androidx.compose.runtime.key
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
    val profilesFlow = remember { AccountSwitcher.current()?.profiles }
    val profiles = profilesFlow?.collectAsState()?.value
    val profileId = profiles?.activeId
    // Read again for each profile: a switch while the screen is up shows the new one's pair.
    LaunchedEffect(profileId) { runCatchingCancellable { Td.refreshApiPair() } }
    ApiIdPane(
        status = status,
        onSignOut = onSignOut,
        severalAccounts = (profiles?.profiles?.size ?: 1) > 1,
        choose = { pair -> Td.chooseApiPair(pair) },
        onClose = onClose,
        modifier = modifier,
        profileKey = profileId,
    )
}

/**
 * [ApiIdScreen]'s content, given what it reads, so a test drives it without TDLib. Everything typed
 * belongs to [profileKey], the open profile: a switch clears it, so a half typed pair is never
 * saved to the account switched to.
 */
@Composable
fun ApiIdPane(
    status: ApiPairStatus,
    onSignOut: (() -> Unit)?,
    severalAccounts: Boolean,
    choose: suspend (ApiPair?) -> ApiPairOutcome,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    profileKey: String? = null,
) {
    SecretEntry {
        key(profileKey) {
            ApiIdForm(status, onSignOut, severalAccounts, choose, onClose, modifier)
        }
    }
}

@Composable
private fun ApiIdForm(
    status: ApiPairStatus,
    onSignOut: (() -> Unit)?,
    severalAccounts: Boolean,
    choose: suspend (ApiPair?) -> ApiPairOutcome,
    onClose: () -> Unit,
    modifier: Modifier,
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
    // The one hash box, or on a television the first half; the second half has its own.
    var hashWrong by remember { mutableStateOf(false) }
    var secondWrong by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val idFocus = remember { FocusRequester() }
    val hashFocus = remember { FocusRequester() }
    val secondFocus = remember { FocusRequester() }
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
                secondWrong = false
                run(input.pair)
            }
            is ApiPairInput.Invalid -> {
                idWrong = input.idWrong
                // On a television each half is exactly 16 characters, so the box that is wrong is named.
                hashWrong = if (tv) input.hashWrong && !ApiPairRules.isHashHalf(hash) else input.hashWrong
                secondWrong = tv && input.hashWrong && !ApiPairRules.isHashHalf(hashSecond)
                // To the first box to fix, which brings it and its reason into view (a remote's
                // focus was on the button at the foot, the reason scrolled away above it).
                val first = when {
                    idWrong -> idFocus
                    hashWrong -> hashFocus
                    secondWrong -> secondFocus
                    else -> hashFocus
                }
                runCatching { first.requestFocus() }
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
            Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).animateContentSize(Motion.enter(Motion.Role.Room, rememberMotion())),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuietButton(s.commonBack, icon = true, onClick = onClose)
            Text(s.apiidTitle, style = MaterialTheme.typography.headlineMedium, color = Tone.text)
            Text(s.apiidBlurb, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            Text(
                when {
                    status.damaged -> s.apiidDamaged
                    else -> status.inUse?.let { s.apiidInUseOwn(it.id.toString()) } ?: s.apiidBuiltIn
                },
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    status.damaged -> Tone.danger
                    status.inUse != null -> Tone.accent
                    else -> Tone.muted
                },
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

            val idTyping = rememberTvFieldState()
            val hashTyping = rememberTvFieldState()
            val secondTyping = rememberTvFieldState()
            OutlinedTextField(
                value = id,
                readOnly = !idTyping.typing,
                onValueChange = { id = it.take(ID_MAX); idWrong = false },
                label = { Text(s.apiidIdLabel) },
                singleLine = true,
                isError = idWrong,
                supportingText = if (idWrong) ({ Text(s.apiidIdWrong) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                keyboardActions = tvFieldActions(idTyping),
                modifier = Modifier.fillMaxWidth().focusRequester(idFocus).tvField(idTyping).testTag(API_ID_FIELD_TAG),
            )
            val masked = if (shown) VisualTransformation.None else PasswordVisualTransformation()
            // A password field whether shown or not: keyboards neither suggest nor learn from it
            // (and SecretEntry tells Android's not to learn at all).
            val hashKeys = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Next,
                autoCorrectEnabled = false,
            )
            if (tv) {
                // Exactly 16 characters a box, as the labels say: a remote's on-screen keyboard has
                // no paste, and a half is easier to check against the page than all 32 at once. A
                // whole hash put in the first box (a keyboard that can paste) flows on into the second.
                OutlinedTextField(
                    value = hash,
                    readOnly = !hashTyping.typing,
                    onValueChange = { typed ->
                        val (first, rest) = ApiPairRules.firstHalf(typed)
                        hash = first
                        hashWrong = false
                        if (rest != null) {
                            hashSecond = rest
                            secondWrong = false
                            handKeyboardOn { val _ = runCatching { secondFocus.requestFocus() } }
                        }
                    },
                    label = { Text(s.apiidHashFirst) },
                    singleLine = true,
                    isError = hashWrong,
                    supportingText = if (hashWrong) ({ Text(s.apiidHashFirstWrong) }) else null,
                    visualTransformation = masked,
                    keyboardOptions = hashKeys,
                    keyboardActions = tvFieldActions(hashTyping),
                    modifier = Modifier.fillMaxWidth().focusRequester(hashFocus).tvField(hashTyping).testTag(API_HASH_FIELD_TAG),
                )
                OutlinedTextField(
                    value = hashSecond,
                    readOnly = !secondTyping.typing,
                    onValueChange = { hashSecond = ApiPairRules.secondHalf(it); secondWrong = false },
                    label = { Text(s.apiidHashSecond) },
                    singleLine = true,
                    isError = secondWrong,
                    supportingText = if (secondWrong) ({ Text(s.apiidHashSecondWrong) }) else null,
                    visualTransformation = masked,
                    keyboardOptions = hashKeys.copy(imeAction = ImeAction.Done),
                    keyboardActions = tvFieldActions(secondTyping, KeyboardActions(onDone = { submit() })),
                    modifier = Modifier.fillMaxWidth().focusRequester(secondFocus).tvField(secondTyping).testTag(API_HASH_SECOND_TAG),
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
                // Not over a damaged file: which pair the database was made with is not known, so the
                // built in one would be a guess. The pair is entered again, or the sign in starts over.
                if (!status.damaged && (status.inUse != null || status.wanted != null)) {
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

/**
 * The sign in stopped because this profile's API pair file could not be read (HX112,
 * [com.tmplayer.data.ApiPairTrouble.Damaged]): the database may have been made with an own pair, so
 * nothing guesses. Two ways out: enter the pair again ([onEnterAgain], the API ID screen), or start
 * over, which deletes this profile's data on this device after a confirm ([onStartOver]). On a
 * television the remote starts on the first, and on Cancel once the confirm is up.
 */
@Composable
fun ApiPairDamagedPane(onEnterAgain: () -> Unit, onStartOver: suspend () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val tv = deviceForm() == DeviceForm.Tv
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val enterFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    Column(modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(s.apiidTitle, style = MaterialTheme.typography.titleLarge, color = Tone.text)
        Text(s.apiidDamaged, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.liveMessage())
        if (!asking) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SetupButton(
                    s.apiidDamagedEnter,
                    primary = true,
                    modifier = Modifier.focusRequester(enterFocus).testTag(API_DAMAGED_ENTER_TAG),
                    onClick = onEnterAgain,
                )
                QuietButton(s.apiidDamagedStartOver, modifier = Modifier.testTag(API_DAMAGED_START_OVER_TAG), onClick = { asking = true })
            }
            LaunchedEffect(Unit) { if (tv) runCatching { enterFocus.requestFocus() } }
        } else {
            Text(s.apiidDamagedStartOverAsk, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // Cancel first and focused: on a remote the press that deletes is never the one by habit.
                SetupButton(
                    s.commonCancel,
                    modifier = Modifier.focusRequester(cancelFocus).testTag(API_DAMAGED_CANCEL_TAG),
                    onClick = { asking = false },
                )
                SetupButton(
                    s.apiidDamagedStartOver,
                    tonal = true,
                    busy = busy,
                    modifier = Modifier.testTag(API_DAMAGED_CONFIRM_TAG),
                    onClick = {
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    onStartOver()
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    asking = false
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    },
                )
            }
            LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
        }
    }
}

private const val SITE = "https://my.telegram.org"
private const val ID_MAX = 12
private const val HASH_MAX = 48

const val API_ID_FIELD_TAG = "api-id"
const val API_HASH_FIELD_TAG = "api-hash"
const val API_HASH_SECOND_TAG = "api-hash-second"
const val API_SHOW_TAG = "api-show"
const val API_SAVE_TAG = "api-save"
const val API_RESET_TAG = "api-reset"
const val API_ID_STATUS_TAG = "api-status"
const val API_DAMAGED_ENTER_TAG = "api-damaged-enter"
const val API_DAMAGED_START_OVER_TAG = "api-damaged-start-over"
const val API_DAMAGED_CANCEL_TAG = "api-damaged-cancel"
const val API_DAMAGED_CONFIRM_TAG = "api-damaged-confirm"
