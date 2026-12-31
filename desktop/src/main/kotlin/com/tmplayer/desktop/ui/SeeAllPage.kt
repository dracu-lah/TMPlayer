package com.tmplayer.desktop.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.HomeRow
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoFaceting
import com.tmplayer.data.VideoFilter
import com.tmplayer.data.VideoSort
import com.tmplayer.data.VideoSorting
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.browse.RowFeed
import com.tmplayer.ui.browse.SeeAllChip
import com.tmplayer.ui.browse.SeeAllFilters
import com.tmplayer.ui.browse.SeeAllPicks
import com.tmplayer.ui.browse.SeeAllReleases
import com.tmplayer.ui.browse.SeeAllType
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.VideoMenuPopover
import com.tmplayer.ui.browse.VideoMenuState
import com.tmplayer.ui.browse.seeAllTypeIcon
import com.tmplayer.ui.browse.seeAllTypeLabel
import com.tmplayer.ui.browse.videoFilterIcon
import com.tmplayer.ui.components.ChoicePopover
import com.tmplayer.ui.components.PopoverAnchor
import com.tmplayer.ui.components.PopoverChoice
import com.tmplayer.ui.components.TmFilterChip
import com.tmplayer.ui.components.rememberPopoverAnchor
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What Recently added's See all page keeps while a video or a show is opened from it: its filters
 * (never remembered beyond the page) and what has been read for the Release date order. Held by
 * Home, made anew each time the page is opened from a row.
 */
internal class SeeAllMemory(start: SeeAllPicks = SeeAllPicks()) {
    var picks by mutableStateOf(start)
    var readForOrder = false
}

/** Recently added's See all page under its filters and order, as [rememberRecentSeeAll] works it out. */
internal class RecentSeeAll(
    val picks: SeeAllPicks,
    val order: VideoSort,
    /** The tiles to draw, screened and in order. */
    val shown: List<ShelfEntry>,
    /** How many videos were read before the filters. */
    val read: Int,
    /** True while the index has not answered for the order or the New releases chip. */
    val waitingDates: Boolean,
    /** False until the kept order has been read: a page asked for before would stand in that order's way. */
    val orderRead: Boolean,
    val line: String,
    val chips: List<SeeAllChip>,
    val menu: VideoMenuState,
    val setPicks: (SeeAllPicks) -> Unit,
    /** Reads the next pages; the argument is how many cards one line of the grid holds. */
    val more: (perLine: Int) -> Unit,
    /** The two cards of choices: where each grows from and whether it is up. */
    val sort: SeeAllCard,
    val type: SeeAllCard,
) {
    val byRelease: Boolean get() = order == VideoSort.Released
}

/** One card of choices over the page: the bounds it grows from, and whether it is up. */
internal class SeeAllCard(val anchor: PopoverAnchor) {
    var open by mutableStateOf(false)
}

/**
 * The filters and order of Recently added's See all page, the rules being [SeeAllFilters]' own, as
 * on the phone and the TV. [feed] reads on through the row's chats; [fed] is what it has.
 */
@Composable
internal fun rememberRecentSeeAll(
    state: ShellState,
    row: HomeRow.Recent,
    feed: RowFeed?,
    fed: RowFeed.State?,
    memory: SeeAllMemory,
    watch: SeriesWatch,
    chatTitle: (Long) -> String,
): RecentSeeAll {
    val s = LocalStrings.current
    // A kept New releases pick does nothing where releases are not offered.
    val offered = SeeAllFilters.releasesOffered
    fun inForce() = memory.picks.let { if (offered) it else it.copy(fresh = false) }
    val picks = inForce()
    // The one thing remembered.
    val stored by remember(state.settings) { state.settings.recentSort }.collectAsState(initial = null)
    val order = if (offered) stored ?: VideoSort.Newest else VideoSort.Newest
    val byRelease = order == VideoSort.Released
    val asksIndex = byRelease || picks.fresh
    val entries = fed?.entries ?: row.entries
    // With the chats it was asked about: an answer from before a lock or a hidden chat is not used.
    var releases by remember { mutableStateOf<Pair<List<Long>, SeeAllReleases>?>(null) }
    LaunchedEffect(asksIndex, entries, row.chatIds) {
        if (!asksIndex) return@LaunchedEffect
        releases = row.chatIds to SeeAllReleases(entries, LibraryIndex.releaseDates(), freshIds(row.chatIds))
    }
    // The list the index answered about, so a page that lands moves in once its dates are known.
    val known = releases?.takeIf { asksIndex && it.first == row.chatIds }?.second
    val listed = known?.entries ?: entries
    val waitingDates = asksIndex && known == null
    val chatIds by rememberUpdatedState(row.chatIds)
    val progressOf: (MediaItem) -> VideoSorting.Progress = { item ->
        when {
            watch.finished(item) -> VideoSorting.Progress.Watched
            watch.point(item) != null -> VideoSorting.Progress.InProgress
            else -> VideoSorting.Progress.Untouched
        }
    }
    // Reads the picks when called, so a read already running counts under the ones in force.
    fun screened(list: List<ShelfEntry>, fresh: Set<String>? = known?.fresh) =
        SeeAllFilters.screen(SeeAllFilters.ordered(list, order, known), inForce(), chatIds, progressOf, System.currentTimeMillis() / 1000, fresh)
    // By release date nothing is drawn before the dates are in, so no card is seen to move.
    val shown = remember(listed, memory.picks, row.chatIds, watch, order, known) { if (byRelease && known == null) emptyList() else screened(listed) }
    val sortAnchor = rememberPopoverAnchor()
    val typeAnchor = rememberPopoverAnchor()
    val sortCard = remember { SeeAllCard(sortAnchor) }
    val typeCard = remember { SeeAllCard(typeAnchor) }
    val scope = rememberCoroutineScope()
    val setPicks: (SeeAllPicks) -> Unit = {
        memory.picks = it
        feed?.rearm()
    }
    // Choosing Release date reads a go of pages, once.
    LaunchedEffect(feed, byRelease, stored == null) {
        if (stored == null || feed == null) return@LaunchedEffect
        if (!byRelease) {
            memory.readForOrder = false
        } else if (!memory.readForOrder) {
            // A read already running would swallow this one.
            feed.state.first { !it.loading }
            memory.readForOrder = true
            feed.loadMore({ 0 }, want = 1)
        }
    }
    val more: (Int) -> Unit = { perLine ->
        when {
            feed == null -> Unit
            // One go of pages, then Keep looking: the order moves only when asked.
            byRelease && !picks.on -> feed.loadMore({ 0 }, want = 1)
            !picks.on -> feed.loadMore()
            // Short of three lines: one go of pages towards a screenful, then Keep looking. The pages
            // just read are asked of the index again: `known` was answered before them.
            else -> feed.loadMore(
                { screened(it, if (inForce().fresh) freshIds(chatIds) else null).size },
                want = maxOf(shown.size + 1, perLine * 3),
            )
        }
    }
    val menu = VideoMenuState(
        sort = order,
        filter = VideoFilter.All,
        onSort = { next ->
            sortCard.open = false
            scope.launch { state.settings.setRecentSort(next) }
            feed?.rearm()
        },
        onFilter = {},
        facets = picks.facets,
        languages = remember(entries, picks) { VideoFaceting.languagesIn(entries, picks.facets.language) },
        years = remember(entries, picks) { VideoFaceting.yearsIn(entries, picks.facets.year) },
        onFacets = { setPicks(memory.picks.copy(facets = it)) },
        orders = SeeAllFilters.orders,
        groups = SeeAllFilters.GROUPS,
        type = picks.type,
        onType = { setPicks(memory.picks.copy(type = it)) },
        chats = row.chatIds.map { it to chatTitle(it) },
        chat = picks.chatId,
        onChat = { setPicks(memory.picks.copy(chatId = it)) },
    )
    return RecentSeeAll(
        picks, order, shown, entries.size, waitingDates,
        orderRead = !offered || stored != null,
        line = SeeAllFilters.line(picks, shown.size, fed?.done != false, s, chatTitle, order),
        chips = SeeAllFilters.chips(picks, s, chatTitle),
        menu = menu,
        setPicks = setPicks,
        more = more,
        sort = sortCard,
        type = typeCard,
    )
}

/** The videos of [chatIds] that are new releases, as [SeeAllReleases] names them. */
private suspend fun freshIds(chatIds: List<Long>): Set<String> =
    LibraryIndex.releases(chatIds.toSet(), limit = Int.MAX_VALUE).flatMapTo(HashSet()) { SeeAllReleases.ids(it.entry) }

/** The header's Sort and filter button. */
@Composable
internal fun SeeAllSortButton(page: RecentSeeAll) {
    val s = LocalStrings.current
    val ink = if (page.picks.on) Tone.accent else Tone.text
    TextButton(onClick = { page.sort.open = true }, modifier = page.sort.anchor.modifier.testTag("see-all-sort")) {
        Icon(TmIcons.Sort, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        Text(if (page.picks.on) "${s.gridSort} (${page.picks.count})" else s.gridSort, color = ink, modifier = Modifier.padding(start = 8.dp))
    }
}

/** The page's two cards of choices. Drawn last in a box that fills the page: each covers it while up. */
@Composable
internal fun SeeAllPopovers(page: RecentSeeAll) {
    val s = LocalStrings.current
    val picks = page.picks
    VideoMenuPopover(open = page.sort.open, anchor = page.sort.anchor, state = page.menu, onDismiss = { page.sort.open = false })
    ChoicePopover(
        open = page.type.open,
        anchor = page.type.anchor,
        choices = SeeAllType.entries.map { PopoverChoice(it, seeAllTypeLabel(it, s), seeAllTypeIcon(it)) },
        selected = picks.type,
        onPick = {
            page.type.open = false
            page.setPicks(picks.copy(type = it))
        },
        onDismiss = { page.type.open = false },
    )
}

/**
 * Under the header, never scrolling away: the order and the filters in words with Clear, then the
 * chips (New releases, Unwatched, Type, and one for each filter picked behind the button).
 */
@Composable
internal fun SeeAllBar(page: RecentSeeAll, side: Dp) {
    val s = LocalStrings.current
    val picks = page.picks
    Column(Modifier.fillMaxWidth().padding(horizontal = side)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                page.line,
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                modifier = Modifier.weight(1f).testTag("see-all-line"),
            )
            if (picks.on) {
                TextButton(onClick = { page.setPicks(SeeAllPicks()) }, modifier = Modifier.testTag("see-all-clear")) { Text(s.commonClear) }
            }
        }
        // Scrolls sideways in a narrow window.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (SeeAllFilters.releasesOffered) {
                SeeAllFilterChip("see-all-fresh", s.homeNewReleases, TmIcons.Flash, picks.fresh) { page.setPicks(picks.copy(fresh = !picks.fresh)) }
            }
            SeeAllFilterChip("see-all-unwatched", s.gridFilterUnwatched, videoFilterIcon(VideoFilter.Unwatched), picks.unwatched) {
                page.setPicks(picks.copy(unwatched = !picks.unwatched))
            }
            Box(page.type.anchor.modifier) {
                SeeAllFilterChip("see-all-type", typeLabel(picks.type, s), typeIcon(picks.type), picks.type != SeeAllType.Any) { page.type.open = true }
            }
            page.chips.forEach { chip ->
                SeeAllFilterChip("see-all-chip", chip.label, TmIcons.Close, selected = true) { page.setPicks(chip.without) }
            }
        }
    }
}

private fun typeLabel(type: SeeAllType, s: Messages): String = if (type == SeeAllType.Any) s.homeSeeAllType else seeAllTypeLabel(type, s)

private fun typeIcon(type: SeeAllType): ImageVector = if (type == SeeAllType.Any) TmIcons.Episodes else seeAllTypeIcon(type)

@Composable
private fun SeeAllFilterChip(tag: String, label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    TmFilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
        modifier = Modifier.testTag(tag),
    )
}

/** What stands under the cards when a read stopped short, or when the filters leave nothing. */
@Composable
internal fun SeeAllFoot(page: RecentSeeAll, done: Boolean, onKeepLooking: (() -> Unit)?) {
    val s = LocalStrings.current
    val nothing = page.picks.on && page.shown.isEmpty()
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when {
                !nothing -> s.gridFilterBudget(count = page.read)
                done -> s.homeSeeAllNone
                else -> s.homeSeeAllNoneFits(page.read)
            },
            color = Tone.muted,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onKeepLooking != null) TextButton(onClick = onKeepLooking) { Text(s.commonKeepLooking) }
            if (nothing) TextButton(onClick = { page.setPicks(SeeAllPicks()) }) { Text(s.searchClearFilters) }
        }
    }
}
