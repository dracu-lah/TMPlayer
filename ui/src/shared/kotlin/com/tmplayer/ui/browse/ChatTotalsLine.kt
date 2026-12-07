package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.tmplayer.data.ChatTotalsTally
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone

/**
 * The chat header's count and length ("3,904 videos, 120h 05m"), as one line of words, or null when
 * there is nothing to say: no listing yet, an empty chat, or a search (a search is a pick, and the
 * line would jump with every letter). It counts the videos the listing holds, which already pass the
 * size limits and Hide small clips; [hidden] is how many those left out, for "N of M". While
 * [endReached] is false the count is a floor ("1,204+ videos so far"). See [com.tmplayer.data.ChatTotals].
 *
 * The count grows with the pages ([ChatTotalsTally]), so a chat of 50,000 videos is never added up
 * again from the start on each page. The line is recomputed when the list, the hidden count, the
 * end or the language changes, never per frame.
 */
@Composable
fun rememberChatTotalsLabel(items: List<MediaItem>?, hidden: Int, endReached: Boolean, searching: Boolean): String? {
    val tally = remember { ChatTotalsTally() }
    val strings = LocalStrings.current
    return remember(items, hidden, endReached, searching, strings) {
        if (items == null || searching) null else tally.totals(items, hidden = hidden, loading = !endReached).label()
    }
}

/** The quiet line a phone's, a tablet's and the desktop's grid starts with: muted, one line, read as it is written. */
@Composable
fun ChatTotalsLine(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = Tone.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
