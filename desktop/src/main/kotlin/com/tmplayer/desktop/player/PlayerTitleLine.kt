package com.tmplayer.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.tmplayer.data.EpisodeTag
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayerTitle
import com.tmplayer.data.TitleLine
import com.tmplayer.data.VideoCorrections
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The title line of the player's controls ([PlayerTitle]): from what is known at once, and once more
 * if the lookup comes back with something else.
 */
@Composable
internal fun rememberPlayerTitle(item: MediaItem, episode: EpisodeTag?): TitleLine {
    val online = OnlineMetadata.current
    val correction = VideoCorrections.current[item.id]
    val match by produceState(PlayerTitle.peekMatch(item, online), item.id, correction) {
        value = PlayerTitle.peekMatch(item, online) ?: withContext(Dispatchers.IO) { PlayerTitle.match(item, online) }
    }
    return PlayerTitle.of(item, episode, match)
}
