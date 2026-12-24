package com.tmplayer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accounts
import com.tmplayer.data.HandMerge
import com.tmplayer.data.MediaItem
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.browse.sameVideoCards
import com.tmplayer.ui.browse.sameVideoRow
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone

/** "Same video as...": the chat's cards of a like name. */
@Composable
internal fun SameVideoDialog(item: MediaItem, onPick: (MediaItem) -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    // Null while the chat is being searched.
    val owner = remember { Accounts.stamp }
    val cards by produceState<List<MediaItem>?>(initialValue = null, item.id) {
        value = runCatchingCancellable { sameVideoCards(item, owner) }.getOrDefault(emptyList())
    }
    TmAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.gridSameVideoPick) },
        text = {
            Column(Modifier.width(480.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val found = cards
                when {
                    found == null -> Text(s.commonLoading, color = Tone.muted)
                    found.isEmpty() -> Text(s.gridSameVideoNone, color = Tone.muted)
                    else -> found.forEach { card ->
                        val (label, detail) = sameVideoRow(card, s)
                        // no-press: desktop row: hover and ripple are the recipe
                        Column(Modifier.fillMaxWidth().clickable { onPick(card) }.padding(vertical = 10.dp)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            if (detail != null) Text(detail, color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.commonCancel) } },
    )
}
