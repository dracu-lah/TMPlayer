package com.tmplayer.ui.lock

import com.tmplayer.ui.components.tvFieldActions
import com.tmplayer.ui.components.tvField
import com.tmplayer.ui.components.rememberTvFieldState
import com.tmplayer.ui.components.wrongShake
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.components.IndeterminateSpinner
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.liveMessage
import com.tmplayer.ui.connect.SecretEntry
import com.tmplayer.ui.theme.Tone

/** The two-step password field of a reset. */
const val RESET_FIELD_TAG = "reset-password"

/** Show or hide what is typed. */
const val RESET_SHOW_TAG = "reset-show-password"

/**
 * The reset of a forgotten PIN, over nothing of the profile: what [ProfileFlow.reset] says. The
 * typed password lives in this composition only (never saved state), goes on once and is emptied.
 */
@Composable
internal fun ResetPinPanel(flow: ProfileFlow, id: String) {
    val s = LocalStrings.current
    val state = flow.reset
    val title = s.profilesResetTitle(name = flow.nameOf(id))
    val cancel = PanelAction(s.commonCancel, { flow.back(id) })
    val ok = listOf(PanelAction(s.commonOk, { flow.back(id) }, primary = true))
    val desktop = if (deviceForm() == DeviceForm.Desktop) "desktop" else "other"
    Box(Modifier.fillMaxSize().background(Tone.background).imePadding().hearsInput(flow::touched)) {
        when (state) {
            ProfileFlow.ResetState.Asking -> key("asking") {
                ProfilePanel(title, listOf(cancel), { flow.back(id) }, body = s.profilesResetAsking, header = { Spinner() })
            }
            ProfileFlow.ResetState.Offline -> key("offline") {
                ProfilePanel(
                    title,
                    listOf(PanelAction(s.commonTryAgain, { flow.startReset(id) }, primary = true), cancel),
                    { flow.back(id) },
                    body = s.profilesResetOffline,
                )
            }
            ProfileFlow.ResetState.Off -> key("off") {
                ProfilePanel(title, ok, { flow.back(id) }, body = s.profilesResetOff(form = desktop))
            }
            ProfileFlow.ResetState.Ended -> key("ended") {
                ProfilePanel(title, ok, { flow.back(id) }, body = s.profilesResetEnded(form = desktop))
            }
            is ProfileFlow.ResetState.Ask, ProfileFlow.ResetState.Checking -> key("ask") {
                PasswordPanel(flow, id, title, (state as? ProfileFlow.ResetState.Ask)?.error, checking = state == ProfileFlow.ResetState.Checking)
            }
        }
    }
}

@Composable
private fun Spinner() {
    IndeterminateSpinner(
        Modifier.padding(bottom = 16.dp).size(32.dp).clearAndSetSemantics { },
        color = Tone.accent,
        strokeWidth = 3.dp,
    )
}

@Composable
private fun PasswordPanel(flow: ProfileFlow, id: String, title: String, error: String?, checking: Boolean) {
    val s = LocalStrings.current
    val desktop = deviceForm() == DeviceForm.Desktop
    var typed by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    fun submit() {
        if (checking || typed.isEmpty()) return
        // Passed on as typed, spaces and all, and gone from the screen at once.
        val password = typed
        typed = ""
        flow.submitPassword(password)
    }
    // As it opens, and again after a try that did not work.
    LaunchedEffect(checking) {
        if (!checking) {
            withFrameNanos { }
            val _ = runCatching { field.requestFocus() }
        }
    }
    SecretEntry {
        ProfilePanel(
            title = title,
            body = s.profilesResetBody,
            actions = listOf(
                PanelAction(s.profilesResetCheck, ::submit, primary = true),
                PanelAction(s.commonCancel, { flow.back(id) }),
            ),
            onDismiss = { flow.back(id) },
            focusFirst = false,
            header = if (checking) ({ Spinner() }) else null,
            extra = {
                val typing = rememberTvFieldState()
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        // An on screen keyboard sends no key events.
                        flow.touched()
                        if (!checking) typed = it.take(PASSWORD_MAX)
                    },
                    readOnly = checking || !typing.typing,
                    label = { Text(s.loginPassword) },
                    singleLine = true,
                    isError = error != null,
                    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                    // A password field whether shown or not: keyboards neither suggest nor learn from it.
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = tvFieldActions(typing, KeyboardActions(onDone = { submit() })),
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .wrongShake(error)
                        .focusRequester(field)
                        .tvField(typing)
                        .onPreviewKeyEvent { event ->
                            val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                            if (!desktop || !enter) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown) submit()
                            true
                        }
                        .testTag(RESET_FIELD_TAG),
                )
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Tone.danger,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp).liveMessage(),
                    )
                }
                TextButton(onClick = { shown = !shown }, modifier = Modifier.padding(top = 4.dp).testTag(RESET_SHOW_TAG)) {
                    Text(if (shown) s.loginHidePassword else s.loginShowPassword)
                }
            },
        )
    }
}

/** Every key and every press under this, seen and passed on. */
internal fun Modifier.hearsInput(heard: () -> Unit): Modifier =
    onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) heard()
        false
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) heard()
        }
    }

private const val PASSWORD_MAX = 1024
