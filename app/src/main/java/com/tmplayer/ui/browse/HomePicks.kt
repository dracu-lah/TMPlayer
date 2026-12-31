package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.components.FloatingChrome

/**
 * Multi select across a phone's Home shelves: the lists' [VideoPicks], keyed by video, so a video
 * on two shelves is ticked once and one that leaves its shelf stays ticked.
 */
internal class HomePicking {
    val picks = VideoPicks()

    /** The shelf video whose held menu is open: only that menu offers Select. */
    var offered by mutableStateOf<Picked?>(null)

    /** The videos of the "See all" page over Home, while one is open. */
    var seeAll by mutableStateOf<List<MediaItem>?>(null)

    fun tick(video: Picked) = picks.toggle(video.item.id, video)

    /** The held menu's Select for [item]; null for a video held anywhere but a shelf. */
    fun selectOf(item: MediaItem): (() -> Unit)? = offered?.takeIf { it.item.id == item.id }?.let { video -> { tick(video) } }
}

/** Provided on a phone's Home; null on a television, which cannot tick here. */
internal val LocalHomePicking = staticCompositionLocalOf<HomePicking?> { null }

/** What a shelf card shows and answers, ticking or not. */
internal class HomeCardPick(val selected: Boolean?, val onClick: () -> Unit, val onLongClick: (() -> Unit)?)

/** A shelf card's tap and hold: as they are, until the held menu's Select starts ticking. */
@Composable
internal fun homeCardPick(item: MediaItem, chatTitle: String, onClick: () -> Unit, onHold: () -> Unit): HomeCardPick {
    val picking = LocalHomePicking.current ?: return HomeCardPick(null, onClick, onHold)
    // Kept across recompositions, so the card's lambdas stay the same and it can be skipped.
    val video = remember(item, chatTitle) { Picked(item, chatTitle) }
    if (picking.picks.on) return HomeCardPick(item.id in picking.picks.picked, { picking.tick(video) }, null)
    return HomeCardPick(null, onClick) {
        picking.offered = video
        onHold()
    }
}

/** Every video Home's shelves hold, for Select all: a show's card is not one. */
internal fun homeVideos(rows: List<HomeRow>, art: Map<String, MediaItem>, chatTitle: (Long) -> String): List<Picked> {
    fun named(item: MediaItem, chat: String = "") = Picked(item, chat.ifEmpty { chatTitle(item.chatId) })
    fun shelf(entries: List<ShelfEntry>) = entries.filterIsInstance<ShelfEntry.File>().map { named(it.item) }
    fun later(records: List<WatchLaterRecord>) = records.filterNot { it.isShow }.map { named(art[it.key] ?: it.toMediaItem(), it.chatTitle) }
    return rows.flatMap { row ->
        when (row) {
            is HomeRow.Continue -> row.records.map {
                named(art[SettingsStore.progressKey(it.chatId, it.messageId)] ?: it.toMediaItem(), it.chatTitle)
            }
            is HomeRow.WatchLater -> later(row.records)
            is HomeRow.Listed -> later(row.records)
            is HomeRow.NewEpisodes -> row.episodes.map { named(it.item) }
            is HomeRow.Recent -> shelf(row.entries)
            is HomeRow.Releases -> shelf(row.entries)
            is HomeRow.FolderVideos -> shelf(row.entries)
            is HomeRow.Unwatched -> shelf(row.entries)
            is HomeRow.Chat -> shelf(row.entries)
            else -> emptyList()
        }
    }
}

/** What Home's lists keep clear at the foot while the bar is up, so the last row can be ticked. */
internal fun HomePicking.barRoom(): Dp = if (picks.on) FloatingChrome.Bar + FloatingChrome.Margin else 0.dp

/** The bar over Home while shelf videos are ticked. */
@Composable
internal fun HomePickBar(
    picking: HomePicking,
    rows: List<HomeRow>,
    art: Map<String, MediaItem>,
    chatTitle: (Long) -> String,
    onMore: (Picked) -> Unit,
    onMessage: (String) -> Unit,
) {
    if (!picking.picks.on) return
    val shown = picking.seeAll?.map { Picked(it, chatTitle(it.chatId)) } ?: homeVideos(rows, art, chatTitle)
    VideoPickBar(
        picks = picking.picks,
        // Added to what is ticked: a ticked video may have left its shelf.
        all = picking.picks.picked + shown.associateBy { it.item.id },
        shown = shown.size,
        onMore = onMore,
        onMessage = onMessage,
    )
}
