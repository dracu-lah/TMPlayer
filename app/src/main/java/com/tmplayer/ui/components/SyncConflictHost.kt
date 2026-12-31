package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.ResumeSync
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SyncChoice
import com.tmplayer.data.SyncConflict
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface

/**
 * The question asked when this device and the sync file disagree (HX96), wherever the app is: a
 * dialog on the phone ([SyncConflictDialog]), a panel the remote walks on the television
 * ([TvSyncConflictPanel]). Shown while a question waits and [active] (signed in, the profile not
 * hidden behind its PIN).
 */
@Composable
fun SyncConflictHost(settings: SettingsStore, active: Boolean) {
    val conflict by settings.syncConflict.collectAsStateWithLifecycle(initialValue = null)
    val asked = conflict ?: return
    if (!active) return
    val choose: (SyncChoice) -> Unit = { ResumeSync.answerConflict(settings, it) }
    val later = { ResumeSync.deferConflict(settings) }
    if (isTouch()) SyncConflictDialog(asked, choose, later) else TvSyncConflictPanel(asked, choose, later)
}

/**
 * The television's panel: the remote starts on "Merge", Down walks the answers and
 * "Ask me next time", and Back is the same as that last one: this device's lists stay as they are
 * and the question comes back at the next start.
 */
@Composable
fun TvSyncConflictPanel(conflict: SyncConflict, onChoose: (SyncChoice) -> Unit, onLater: () -> Unit) {
    val s = LocalStrings.current
    FloatingWindow(onDismiss = onLater) {
        val panel = min(maxWidth - PhonePad.Side * 2, 640.dp)
        Column(
            Modifier
                .width(panel)
                .floatingSurface()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(TmIcons.Sync, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(28.dp))
                Text(s.syncplaceConflictTitle, style = MaterialTheme.typography.headlineSmall, color = Tone.text)
            }
            Text(s.syncplaceConflictMessage, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            SyncConflictChoices(conflict, onChoose, modifier = Modifier.fillMaxWidth(), takeFocus = true) { TvSyncOption(it) }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TmSecondaryButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp).testTag(SyncConflictTags.LATER)) {
                    Text(s.syncplaceConflictLater)
                }
            }
        }
    }
}

/** An answer on the television: the app's own button, so focus and OK are the same as everywhere. */
@Composable
internal fun TvSyncOption(option: SyncOption) {
    val detail = option.detail
    val content: @Composable RowScope.() -> Unit = {
        Icon(option.icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = Space.X2)) {
            Text(option.title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        if (detail != null) Icon(TmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(24.dp))
    }
    if (option.primary) {
        TmButton(onClick = option.onClick, modifier = option.modifier, content = content)
    } else {
        TmSecondaryButton(onClick = option.onClick, modifier = option.modifier, content = content)
    }
}
