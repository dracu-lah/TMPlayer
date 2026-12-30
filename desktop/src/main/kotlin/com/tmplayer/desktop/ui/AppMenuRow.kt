package com.tmplayer.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.tmplayer.desktop.os.AppMenuEntry
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Add to the app menu": only in the AppImage, off until pressed, and drawn from what is on disk,
 * as [LaunchAtLoginRow] is. Hidden where the menu already has an entry TMPlayer did not write.
 */
@Composable
internal fun AppMenuRow(menu: AppMenuEntry = remember { AppMenuEntry.system() }) {
    val s = LocalStrings.current
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AppMenuEntry.State?>(null) }
    LaunchedEffect(menu) { state = withContext(Dispatchers.IO) { menu.state() } }
    val shown = state ?: return
    if (shown == AppMenuEntry.State.Unavailable) return
    Toggle(
        s.settingsAppMenu,
        when (shown) {
            AppMenuEntry.State.On -> s.settingsAppMenuOn
            AppMenuEntry.State.OtherCopy -> s.settingsAppMenuOther
            else -> s.settingsAppMenuOff
        },
        shown == AppMenuEntry.State.On,
        icon = TmIcons.Grid,
    ) { on ->
        scope.launch {
            val result = withContext(Dispatchers.IO) { menu.set(on) }
            state = result.state
            if (!result.ok) toast(s.settingsLaunchAtLoginFailed, ToastKind.Error)
        }
    }
}
