package com.tmplayer.ui.settings

import androidx.compose.runtime.Composable
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons

/** A heavy effect waiting to be turned on where the device has it off for speed. */
internal class SpeedAsk(val title: String, val proceed: () -> Unit)

/** Asked once, at the press. Keeping it off has the first focus, and Back keeps it off. */
@Composable
internal fun SpeedAskDialog(ask: SpeedAsk, onClose: () -> Unit) {
    val s = LocalStrings.current
    TvConfirm(
        title = ask.title,
        message = s.settingsSpeedAskBody,
        confirmLabel = s.settingsSpeedAskConfirm,
        cancelLabel = s.settingsSpeedAskKeep,
        destructive = false,
        icon = TmIcons.Warning,
        onConfirm = {
            onClose()
            ask.proceed()
        },
        onDismiss = onClose,
    )
}
