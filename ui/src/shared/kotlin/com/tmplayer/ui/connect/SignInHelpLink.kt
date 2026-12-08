package com.tmplayer.ui.connect

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.onboarding.QuietButton

/** One line of the sign in help: what it says, its icon (the television's menu draws it) and what it does. */
class SignInHelpItem(val label: String, val icon: ImageVector, val onSelect: () -> Unit)

/**
 * The lines of the sign in help, in one place so the phone's and the desktop's menu
 * ([SignInHelpLink]) and the television's "More" menu cannot drift: [onProxy] (the proxy screen, for
 * a network where Telegram is reached only through one), [onApiId] (the viewer's own API ID, HX112)
 * and [onSendLogs] (for a sign in stuck with no error to Try again from).
 */
@Composable
fun signInHelpItems(
    onProxy: () -> Unit,
    onSendLogs: () -> Unit,
    sendLogsLabel: String,
    onApiId: () -> Unit = { ApiIdScreenState.open = true },
): List<SignInHelpItem> {
    val s = LocalStrings.current
    return listOf(
        SignInHelpItem(s.loginProxySettings, TmIcons.Wifi, onProxy),
        // Beside the proxy (HX112): for a network that limits or blocks TMPlayer's own API ID.
        SignInHelpItem(s.apiidTitle, TmIcons.Settings, onApiId),
        SignInHelpItem(sendLogsLabel, TmIcons.Logs, onSendLogs),
    )
}

/**
 * The help at the foot of every sign in screen on a phone and a desktop (Raju pass 2, 2.4): words,
 * "Can't connect? Get help", where a three dot icon stood that nobody could tell was for the proxy.
 * It opens a short menu of [signInHelpItems]. The button is at least 48 dp tall and a menu line is
 * 48 dp as well. A television gets one "More" button instead, which opens the same lines as a
 * menu a remote walks with the D-pad.
 */
@Composable
fun SignInHelpLink(
    onProxy: () -> Unit,
    onSendLogs: () -> Unit,
    sendLogsLabel: String,
    modifier: Modifier = Modifier,
    onApiId: () -> Unit = { ApiIdScreenState.open = true },
) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val items = signInHelpItems(onProxy, onSendLogs, sendLogsLabel, onApiId)
    Box(modifier) {
        QuietButton(s.connectGetHelp, onClick = { open = true })
        TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    onClick = {
                        open = false
                        item.onSelect()
                    },
                )
            }
        }
    }
}
