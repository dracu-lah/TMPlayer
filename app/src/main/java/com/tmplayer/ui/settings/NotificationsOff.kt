package com.tmplayer.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tmplayer.data.BackgroundChecks
import com.tmplayer.data.CardIds
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.NotificationAsk
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.CardCloseButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/**
 * Whether a notification posted now would be seen, read again each time the screen comes back
 * (WP-38): the person turns the app's notifications on in the system settings and returns here.
 */
@Composable
internal fun rememberCanNotify(): State<Boolean> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state = remember { mutableStateOf(BackgroundChecks.canNotify(context)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.value = BackgroundChecks.canNotify(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return state
}

/**
 * The top of the Notifications page while notifications cannot reach the person: what is off, what
 * still works, and the way to the system's page for the app. After two refusals Android shows no
 * question, so without this the switches below said "on" while nothing could ever arrive. With
 * [onDismiss] it has a close button; the page brings the card back once notifications were on
 * again and went off again ([com.tmplayer.data.SettingsStore.reviveCard]).
 */
@Composable
internal fun NotificationsOffCard(onDismiss: (() -> Unit)? = null) {
    val s = LocalStrings.current
    val context = LocalContext.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.notifyOffTitle,
                style = MaterialTheme.typography.titleMedium,
                color = Tone.text,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (onDismiss != null) CardCloseButton(onDismiss)
        }
        ActionRow(
            title = s.notifyOpenSettings,
            subtitle = s.notifyOffBody,
            icon = TmIcons.Settings,
            searchable = false,
            onClick = { NotificationAsk.openSettings(context) },
        )
    }
}

/**
 * A closed "notifications are off" card comes back only if they go off again: forgotten once they
 * are on. It runs only while the Notifications page's screen is composed, so a switch off and on
 * elsewhere in between is not seen.
 */
@Composable
internal fun ForgetClosedNotificationsOffCard(canNotify: Boolean, settings: SettingsStore) {
    LaunchedEffect(canNotify) {
        if (canNotify) {
            val _ = runCatchingCancellable { settings.reviveCard(CardIds.NOTIFICATIONS_OFF) }
        }
    }
}

/** The one line under a notification switch while notifications are off: why, and what a press does. */
internal fun notificationsOffReason(off: String, open: String): String = "$off. $open"
