package com.tmplayer.data

import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult

/**
 * The rule behind the debug builds' "No poster only" switch: which tiles already wear a real
 * picture (and are hidden) and, for the rest, why there is none. Pure, so a test covers it and the
 * phone, the television and the desktop share it. It decides nothing about how a tile draws its
 * art: the tile's own resolution ([com.tmplayer.online.OnlineMetadata], the thumbnail) hands its
 * answers in, so there is no second lookup.
 */
object NoPosterFilter {

    /** Why a video has no poster, for the debug caption under its tile. */
    enum class Why {
        /** The name has a title, and the providers have not been asked yet (or the answer is on its way). */
        NotSearchedYet,

        /** Asked, and no provider had a title close enough. */
        NoMatch,

        /** A title was found, but nothing in the file backs it, so its poster is not shown. */
        NotBackedUp,

        /** The provider's title has no poster of its own. */
        ProviderHasNone,

        /** The name holds no title to ask about ("video.mp4", a hash, "1080p"). */
        NoTitle,
    }

    /**
     * Whether a tile shows a real picture: a poster (the provider's, or the viewer's own), or
     * Telegram's thumbnail unless it is a channel's advert ([promoCover]). The generated name tile
     * and no art at all are not.
     */
    fun hasPoster(posterUrl: String?, hasThumbnail: Boolean, promoCover: Boolean): Boolean =
        !posterUrl.isNullOrBlank() || (hasThumbnail && !promoCover)

    /**
     * Why there is no poster, for a video that has none ([hasPoster] false).
     *
     * @param name the parsed name the lookup is asked about.
     * @param query what was asked ([MetaQuery.of]), null when the name asks nothing.
     * @param remembered the provider's answer held in memory for [query], if any.
     * @param backed whether the answer in [remembered] is backed by the file ([com.tmplayer.online.MetaConfidence.basis]).
     */
    fun why(name: ParsedName, query: MetaQuery?, remembered: MetaResult?, backed: Boolean): Why = when {
        query == null || NameDiagnosis.of(name) != null -> Why.NoTitle
        remembered is MetaResult.Found -> when {
            !backed -> Why.NotBackedUp
            remembered.info.posterUrl.isNullOrBlank() -> Why.ProviderHasNone
            else -> Why.NotBackedUp
        }
        remembered == MetaResult.NoMatch -> Why.NoMatch
        else -> Why.NotSearchedYet
    }

    /**
     * [entries] without those that wear a real picture, keeping the order. A show is judged by its
     * cover episode, a film by its lead copy; [hasPoster] answers for one video.
     */
    fun screen(entries: List<ShelfEntry>, hasPoster: (MediaItem) -> Boolean): List<ShelfEntry> =
        entries.filter { !hasPoster(coverOf(it)) }

    /** The video whose picture stands for [entry]. */
    fun coverOf(entry: ShelfEntry): MediaItem = when (entry) {
        is ShelfEntry.Show -> entry.series.cover
        is ShelfEntry.File -> entry.item
    }
}
