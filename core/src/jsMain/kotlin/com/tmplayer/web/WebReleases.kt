@file:OptIn(ExperimentalJsExport::class)
@file:JsExport

package com.tmplayer.web

import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.LibraryEntry
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.online.releaseDay

// What New releases reads on the web. There is no video index here: the entries are made from the
// videos this session listed, and their days from the poster answers the browser already keeps.

/** HomeLayout.releasesOn over what the page stores: the page's own copy (ui/homeOrder.ts) is held to this by its test. */
fun homeReleasesOn(said: String, order: String?, recentlyAdded: Boolean): Boolean = HomeLayout(
    recentlyAdded = recentlyAdded,
    order = HomeOrder.parse(order),
    releases = when (said) { "on" -> true; "off" -> false; else -> null },
).releasesOn

/** A season's first day, as the kept answer states it ("YYYY-MM-DD"). */
interface WebSeasonDay {
    val number: Int
    val airDate: String?
}

/** What the browser keeps of one matched video's title. */
interface WebReleased {
    /** "chatId:messageId". */
    val id: String
    val show: Boolean
    /** The title's day: a film's release, a show's premiere. */
    val released: String?
    val seasons: Array<WebSeasonDay>
}

/**
 * [items] as index entries with the days [dates] states, by the index's rule: a later season never
 * takes the premiere's day. [sensitive] are the ids marked 18+. A day that is not one reads as none.
 */
internal fun releaseEntries(items: List<MediaItem>, dates: Array<WebReleased>, sensitive: Set<String>): List<LibraryEntry> {
    val byId = dates.associateBy { it.id }
    return items.distinctBy { it.id }.map { item ->
        val entry = LibraryIndex.entryOf(item).copy(sensitive = item.sensitive || item.id in sensitive)
        val answer = byId[item.id] ?: return@map entry
        val season = if (answer.show) item.parsedName.season else null
        val text = if (!answer.show) answer.released else {
            answer.seasons.firstOrNull { it.number == (season ?: 1) }?.airDate ?: answer.released.takeIf { season == null || season == 1 }
        }
        entry.copy(released = releaseDay(text), releasedAt = 1)
    }
}
