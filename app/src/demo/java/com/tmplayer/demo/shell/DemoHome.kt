package com.tmplayer.demo.shell

import com.tmplayer.data.MediaItem
import com.tmplayer.data.NewEpisode
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.promo.PromoCatalog
import com.tmplayer.ui.browse.SeriesWatch

/** Everything Home is built from, as the view model would have it once every row has answered. */
class DemoHomeData(
    val favourites: Set<Long>,
    val continueWatching: List<ResumeRecord>,
    val loaded: Map<Long, List<MediaItem>>,
    val recent: List<MediaItem>?,
    val art: Map<String, MediaItem>,
    val watchLater: List<WatchLaterRecord> = emptyList(),
    val fresh: List<NewEpisode> = emptyList(),
)

/**
 * Home over [library]: Continue watching, Watch later, New episodes, a row for each starred chat
 * and Recently added in them. `loading` leaves the starred rows (all but [loadedChat]) and Recent
 * waiting; [empty] is an account with nothing starred, played or posted.
 */
fun demoHome(library: PromoCatalog.Library, loadedChat: Long, loading: Boolean = false, empty: Boolean = false): DemoHomeData {
    if (empty) return DemoHomeData(emptySet(), emptyList(), emptyMap(), emptyList(), emptyMap())
    val starred = library.byChat.filterKeys { it in library.favourites }
    return DemoHomeData(
        favourites = library.favourites,
        continueWatching = library.continueWatching,
        // Every chat answered, as Home fills itself from the ones with videos, not only the starred.
        loaded = if (loading) starred.filterKeys { it == loadedChat } else library.byChat,
        recent = if (loading) null else library.all,
        art = library.art,
        watchLater = library.watchLater,
        fresh = library.newEpisodes,
    )
}

/** Where the demo viewer is: see [PromoCatalog.Library]. */
fun demoWatch(library: PromoCatalog.Library): SeriesWatch =
    SeriesWatch(point = library::point, finished = library::isFinished)
