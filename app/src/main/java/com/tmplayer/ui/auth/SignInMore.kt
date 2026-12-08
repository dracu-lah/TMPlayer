package com.tmplayer.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.tv.material3.Text
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TmSecondaryButton
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.connect.ProxyScreenState
import com.tmplayer.ui.connect.signInHelpItems
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.settings.rememberSendLogs

/**
 * The one quiet "More" button a television's sign in step ends with, in place of the Proxy
 * settings, Your own API ID and Save logs buttons that used to sit under every step (owner,
 * 2026-12-08: too many buttons). It opens a [TvMenu] with the same three lines the phone's and the
 * desktop's help menu shows ([signInHelpItems]), which the remote walks with Up, Down and OK;
 * Back closes it and the remote is put back on this button.
 *
 * The proxy hint a slow submit shows ([ProxyLink]) is a different thing and stays where it is.
 */
@Composable
internal fun TvSignInMore(modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val button = remember { FocusRequester() }
    var open by remember { mutableStateOf(false) }
    // Called here, not in the menu, so the "Logs saved" panel outlives the menu that started it.
    val sendLogs = rememberSendLogs()
    val items = signInHelpItems(
        onProxy = { ProxyScreenState.open = true },
        onSendLogs = sendLogs,
        sendLogsLabel = s.logsSave,
    )
    TmSecondaryButton(onClick = { open = true }, modifier = modifier.focusRequester(button)) { Text(s.commonMore) }
    if (open) {
        TvMenu(
            title = s.commonMore,
            actions = items.map { item ->
                MenuAction(label = item.label, icon = item.icon, onSelect = { open = false; item.onSelect() })
            },
            onDismiss = { open = false },
        )
    }
    // The menu's window takes the remote with it; the button is where the viewer was.
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (wasOpen && !open) { val _ = runCatching { button.requestFocus() } }
        wasOpen = open
    }
}
