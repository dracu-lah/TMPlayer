package com.tmplayer.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.EpisodeTag
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayerTitle
import com.tmplayer.data.TitleLine
import com.tmplayer.data.VideoCorrections
import com.tmplayer.online.MatchedMeta
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The title line of the player's controls ([PlayerTitle]): from what is known at once, and once more
 * if the lookup comes back with something else.
 */
@Composable
internal fun rememberPlayerTitle(
    item: MediaItem,
    episode: EpisodeTag?,
    peek: (MediaItem) -> MatchedMeta? = { PlayerTitle.peekMatch(it, OnlineMetadata.current) },
    find: suspend (MediaItem) -> MatchedMeta? = { withContext(Dispatchers.IO) { PlayerTitle.match(it, OnlineMetadata.current) } },
): TitleLine {
    // Everything found is kept under the video and the correction it was asked for, so the next video
    // never stands under the last one's title while its own lookup is on the way.
    val key = item.id to VideoCorrections.current[item.id]
    val known = remember(key) { peek(item) }
    var found by remember(key) { mutableStateOf<MatchedMeta?>(null) }
    LaunchedEffect(key) { if (known == null) found = find(item) }
    return PlayerTitle.of(item, episode, known ?: found)
}
