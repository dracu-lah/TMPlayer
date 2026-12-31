package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.vector.ImageVector
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoFaceting
import com.tmplayer.data.VideoFacets
import com.tmplayer.data.VideoFilter
import com.tmplayer.data.VideoFiltering
import com.tmplayer.data.VideoSorting
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.icons.TmIcons

/** The Type chip of a See all page. */
enum class SeeAllType { Any, Shows, Singles }

fun seeAllTypeLabel(type: SeeAllType, s: Messages): String = when (type) {
    SeeAllType.Any -> s.gridFilterAny
    SeeAllType.Shows -> s.gridFilterShows
    SeeAllType.Singles -> s.gridFilterSingles
}

fun seeAllTypeIcon(type: SeeAllType): ImageVector = when (type) {
    SeeAllType.Any -> TmIcons.Grid
    SeeAllType.Shows -> videoFilterIcon(VideoFilter.Shows)
    SeeAllType.Singles -> videoFilterIcon(VideoFilter.Singles)
}

/**
 * What a See all page is filtered by. Never remembered: it stays while a video is opened from the
 * page and goes when the page is left (only [encode]d for the page's own saved state).
 */
data class SeeAllPicks(
    val unwatched: Boolean = false,
    val type: SeeAllType = SeeAllType.Any,
    val chatId: Long? = null,
    /** Every filter of [VideoFacets] but genre, which is Search's. */
    val facets: VideoFacets = VideoFacets.NONE,
) {
    val on: Boolean get() = this != SeeAllPicks()

    val count: Int get() = facets.count + listOf(unwatched, type != SeeAllType.Any, chatId != null).count { it }

    /** How many are picked behind the Sort and filter button and show as chips of their own. */
    val behind: Int get() = facets.count + if (chatId != null) 1 else 0

    fun encode(): String = "${if (unwatched) 1 else 0}|${type.name}|${chatId ?: ""}|${facets.encode()}"

    companion object {
        fun decode(raw: String): SeeAllPicks {
            val parts = raw.split('|', limit = 4)
            if (parts.size != 4) return SeeAllPicks()
            return SeeAllPicks(
                unwatched = parts[0] == "1",
                type = SeeAllType.entries.firstOrNull { it.name == parts[1] } ?: SeeAllType.Any,
                chatId = parts[2].toLongOrNull(),
                facets = VideoFacets.decode(parts[3]),
            )
        }
    }
}

/** One picked filter as its chip: the words, and the picks without it. */
class SeeAllChip(val label: String, val without: SeeAllPicks)

object SeeAllFilters {

    /** The groups behind the Sort and filter button, in the order they are listed. */
    val GROUPS = listOf(
        VideoMenuGroup.Type, VideoMenuGroup.Chat, VideoMenuGroup.Added, VideoMenuGroup.Picture,
        VideoMenuGroup.Length, VideoMenuGroup.Language, VideoMenuGroup.With, VideoMenuGroup.Year,
    )

    /**
     * [entries] under [picks], order kept (unknown length or picture after the matches, as in a
     * chat). [chatIds] are the chats the row reads now: a video of a chat that left them (kids
     * lock) is not listed, and a picked chat that left them lists nothing.
     */
    fun screen(
        entries: List<ShelfEntry>,
        picks: SeeAllPicks,
        chatIds: Collection<Long>,
        progress: (com.tmplayer.data.MediaItem) -> VideoSorting.Progress,
        nowSec: Long,
    ): List<ShelfEntry> {
        if (!picks.on) return entries
        val chats = chatIds.toHashSet()
        picks.chatId?.let { picked ->
            if (picked !in chats) return emptyList()
            chats.retainAll(setOf(picked))
        }
        var kept = entries.filter { entry -> chats.isEmpty() || filesOf(entry).any { it.chatId in chats } }
        if (picks.unwatched) kept = VideoFiltering.filter(kept, VideoFilter.Unwatched, progress)
        when (picks.type) {
            SeeAllType.Any -> Unit
            SeeAllType.Shows -> kept = VideoFiltering.filter(kept, VideoFilter.Shows)
            SeeAllType.Singles -> kept = VideoFiltering.filter(kept, VideoFilter.Singles)
        }
        return VideoFaceting.screen(kept, picks.facets, nowSec).shown
    }

    private fun filesOf(entry: ShelfEntry): List<com.tmplayer.data.MediaItem> = when (entry) {
        is ShelfEntry.File -> listOf(entry.item)
        is ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }
    }

    /** The picks made behind the button, one chip each, so every filter can be taken off by itself. */
    fun chips(picks: SeeAllPicks, s: Messages, chatTitle: (Long) -> String): List<SeeAllChip> = buildList {
        val facets = picks.facets
        fun chip(label: String, without: VideoFacets) = add(SeeAllChip(label, picks.copy(facets = without)))
        picks.chatId?.let { add(SeeAllChip(chatTitle(it), picks.copy(chatId = null))) }
        if (facets.added != VideoFacets.Added.Any) chip(videoAddedLabel(facets.added, s), facets.copy(added = VideoFacets.Added.Any))
        if (facets.picture != VideoFacets.Picture.Any) chip(videoPictureLabel(facets.picture, s), facets.copy(picture = VideoFacets.Picture.Any))
        if (facets.length != VideoFacets.Length.Any) chip(videoLengthLabel(facets.length, s), facets.copy(length = VideoFacets.Length.Any))
        facets.language?.let { chip(videoLanguageLabel(it, s), facets.copy(language = null)) }
        if (facets.hdr) chip(s.gridFilterHdr, facets.copy(hdr = false))
        if (facets.subtitles) chip(s.gridFilterSubtitles, facets.copy(subtitles = false))
        facets.year?.let { chip(it.toString(), facets.copy(year = null)) }
    }

    /** The fixed line under the title: the order, then the filters in words and the count. */
    fun line(picks: SeeAllPicks, shown: Int, done: Boolean, s: Messages, chatTitle: (Long) -> String): String {
        if (!picks.on) return s.homeSeeAllOrder
        val words = buildList {
            if (picks.unwatched) add(s.gridFilterUnwatched)
            if (picks.type != SeeAllType.Any) add(seeAllTypeLabel(picks.type, s))
            chips(picks, s, chatTitle).forEach { add(it.label) }
        }.joinToString(", ")
        return if (done) s.homeSeeAllFiltered(words, shown) else s.homeSeeAllFilteredSoFar(words, shown)
    }
}
