package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone

/** The line over a chat while it is read to its start, with Stop. Leaving the screen stops it. */
@Composable
fun WholeChatLine(model: MediaListViewModel, modifier: Modifier = Modifier) {
    DisposableEffect(model) { onDispose { model.stopReading() } }
    val read by model.wholeRead.collectAsState()
    val now = read ?: return
    val s = LocalStrings.current
    Row(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = Space.X4, vertical = Space.X1).testTag("whole-chat-line"),
        horizontalArrangement = Arrangement.spacedBy(Space.X2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (now.waitSeconds > 0) s.libraryReadWait(s.formatter.duration(now.waitSeconds.toLong())) else s.libraryReading(now.count),
            style = MaterialTheme.typography.bodySmall,
            color = Tone.muted,
            modifier = Modifier.weight(1f),
        )
        PressOutlinedButton(onClick = model::stopReading) { Text(s.libraryReadStop) }
    }
}
