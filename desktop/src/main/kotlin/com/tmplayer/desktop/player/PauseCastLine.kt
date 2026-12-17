package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.MediaItem
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.PauseCast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The cast under the middle of the picture while the video is paused with the controls up (T15):
 * up to six names from what is kept for the title, read off the UI thread and never from the
 * network. Nothing for an unmatched video. Text only, so no key or click lands on it.
 */
@Composable
internal fun BoxScope.PauseCastLine(item: MediaItem, paused: Boolean) {
    if (!paused) return
    val names by produceState<String?>(null, item.id) {
        value = withContext(Dispatchers.IO) { PauseCast.forItem(OnlineMetadata.current, item) }
    }
    val line = names ?: return
    Box(Modifier.align(Alignment.Center).padding(top = 140.dp, start = 96.dp, end = 96.dp)) {
        Text(
            text = line,
            color = Color.White,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
