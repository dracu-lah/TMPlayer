package com.tmplayer.player

import com.tmplayer.data.EpisodeTag
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayerTitle
import com.tmplayer.data.VideoCorrections
import com.tmplayer.online.MatchedMeta
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The title line over the scrub bar ([PlayerTitle]). Drawn from what is known at once, and once more
 * if the lookup comes back with something else. Setting it never raises the controls.
 */
internal class PlayerTitleHost(private val scope: CoroutineScope) {

    /** The video and the viewer's correction the [match] was asked for. */
    private var asked: Any? = null
    private var match: MatchedMeta? = null
    private var draw: () -> Unit = {}

    fun show(controls: PlayerControls?, item: MediaItem, episode: EpisodeTag?, detail: String) {
        controls ?: return
        val key = item.id to VideoCorrections.current[item.id]
        val online = OnlineMetadata.current
        draw = {
            val line = PlayerTitle.of(item, episode, match)
            controls.setTitle(line.text, detail, keepEnd = line.year != null)
        }
        if (key != asked) {
            asked = key
            match = PlayerTitle.peekMatch(item, online)
            if (match == null) {
                scope.launch {
                    val found = withContext(Dispatchers.IO) { PlayerTitle.match(item, online) }
                    // Another video, or nothing to add: the line stands as it is.
                    if (found == null || asked != key) return@launch
                    match = found
                    draw()
                }
            }
        }
        draw()
    }
}
