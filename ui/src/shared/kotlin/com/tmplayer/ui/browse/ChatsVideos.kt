package com.tmplayer.ui.browse

import com.tmplayer.ui.components.rememberIdleLoads
import com.tmplayer.ui.components.movesList
import com.tmplayer.ui.components.LoadMoreAgain
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone

/*
 * The videos under the Chats page's search (CH-1): the chats whose names answer the words come
 * first, then the matching videos from Search's own engine ([GlobalSearchViewModel]), with its
 * cards, its copies, the kids lock and the hidden chats as there. Shared by the TV and the desktop;
 * a phone's Chats search is the search page itself.
 */

/** The Chats page's own search: videos alone, so no topics and no online titles are asked for. */
fun chatsSearchModel(
    source: VideoSearchSource = VideoSearchSource.Telegram,
    onSearched: (suspend (String) -> Unit)? = null,
    settleMs: Long = GlobalSearchViewModel.SETTLE_MS,
) = GlobalSearchViewModel(source, onSearched, settleMs = settleMs, topicSource = null, titleSource = null)

/** The chat type the chip over Chats narrows the videos to, as it narrows the chats. */
fun searchChatTypeOf(filter: ChatFilter): SearchChatType = when (filter) {
    ChatFilter.Channels -> SearchChatType.Channels
    ChatFilter.Groups -> SearchChatType.Groups
    ChatFilter.People -> SearchChatType.People
    else -> SearchChatType.All
}

/**
 * The chats the Unread and Archived chips list, which Telegram's search cannot be asked for, so the
 * videos are screened by them; null for a chip that lists by kind, or none.
 */
fun chipChatsOf(filter: ChatFilter, chats: List<ChatSummary>): Set<Long>? = when (filter) {
    ChatFilter.Unread -> chats.filter { !it.isArchived && it.unreadCount > 0 }.mapTo(HashSet()) { it.id }
    ChatFilter.Archived -> chats.filter { it.isArchived }.mapTo(HashSet()) { it.id }
    else -> null
}

/**
 * Keeps [search] on the Chats page's words and chip, or its [folder]. Nothing is asked before two
 * letters and a pause.
 */
@Composable
fun FollowChatsSearch(search: GlobalSearchViewModel, query: String, filter: ChatFilter, chats: List<ChatSummary> = emptyList(), folder: Int? = null) {
    val only = remember(filter, chats, folder) { if (folder == null) chipChatsOf(filter, chats) else null }
    LaunchedEffect(search, only) { search.setOnlyChats(only) }
    LaunchedEffect(search, folder) { search.setFolder(folder) }
    LaunchedEffect(search, filter) { search.setFilters(SearchFilters(chatType = searchChatTypeOf(filter))) }
    LaunchedEffect(search, query) { search.type(query) }
}

/** How many cards of the whole answer are read in search of one from the chip's chats. */
const val NARROWED_LOOK = 150

private fun videosPending(query: String, state: GlobalSearchState): Boolean =
    state.query != GlobalSearch.parse(query) || state.settling || state.searching || state.stillSearching

/**
 * Whether the videos' part of the Chats page has something to show for [query]: cards, a search
 * on its way or what went wrong with it. False leaves the page's own "Nothing matches".
 */
fun chatsVideosShow(query: String, state: GlobalSearchState): Boolean =
    GlobalSearch.searchable(GlobalSearch.clean(query)) &&
        (state.shown.isNotEmpty() || videosPending(query, state) || searchRetryable(state) || state.floodWait > 0)

/** One full width line under the Chats page's rows. */
class FootRow(val key: String, val content: @Composable () -> Unit)

/**
 * The videos as lines for the chats' list or grid: the heading with [onFilters] (Search's own
 * filters, on these words), the cards [columns] to a line, then what the search is doing. Empty
 * while [chatsVideosShow] is false. [button] draws a button as the platform does.
 */
@Composable
fun chatsVideoRows(
    query: String,
    state: GlobalSearchState,
    search: GlobalSearchViewModel,
    columns: Int,
    padding: Modifier,
    onFilters: () -> Unit,
    button: @Composable (String, () -> Unit) -> Unit,
    card: @Composable (ResultGroup, Modifier) -> Unit,
): List<FootRow> {
    // A narrowed answer can hold nothing of the chip's chats in its first pages, and no card is
    // then on screen to ask for the next: look a little further before saying there is nothing.
    if (state.onlyChats != null && state.shown.isEmpty() && state.groups.isNotEmpty() && state.groups.size < NARROWED_LOOK) {
        LaunchedEffect(state.groups.size) { search.loadMore() }
    }
    if (!chatsVideosShow(query, state)) return emptyList()
    val s = LocalStrings.current
    val groups = state.shown
    val pending = videosPending(query, state)
    val rows = ArrayList<FootRow>()
    // How many of the last two lines are on screen. They ask for the next page once between them:
    // asking from each counted the page twice against the cap.
    // Counted afresh for each page: the old lines are still counted while the new page composes.
    val footLines = remember(groups.size) { mutableIntStateOf(0) }
    val idle = rememberIdleLoads(state.idleList, search::loadMore)
    rows += FootRow("videos-heading") {
        Row(padding.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text(
                if (groups.isEmpty()) s.searchVideosHeading else videosHeading(groups.size),
                style = MaterialTheme.typography.titleLarge,
                color = Tone.text,
                modifier = Modifier.weight(1f),
            )
            button(s.searchFilters, onFilters)
        }
    }
    groups.chunked(columns).forEachIndexed { line, shown ->
        rows += FootRow("videos-${shown.first().key}") {
            Row(padding.fillMaxWidth().movesList(idle), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                shown.forEach { card(it, Modifier.weight(1f)) }
                repeat(columns - shown.size) { Box(Modifier.weight(1f)) }
            }
            if ((line + 2) * columns >= groups.size) {
                DisposableEffect(footLines) {
                    footLines.intValue++
                    onDispose { footLines.intValue-- }
                }
            }
        }
    }
    val wanted = footLines.intValue > 0 && !state.busy && !state.loadingMore && !state.endReached && !state.moreFailed
    LoadMoreAgain(idle, wanted, place = groups.size, size = groups.size)
    val status = searchStatus(state)
        ?: s.searchStillSearching.takeIf { pending && groups.isEmpty() }
        ?: s.gridLoadingMore.takeIf { state.loadingMore }
        ?: s.gridMoreFailed.takeIf { state.moreFailed }
    if (status != null) {
        rows += FootRow("videos-status") {
            Row(padding.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text(status, style = MaterialTheme.typography.bodyLarge, color = Tone.muted, modifier = Modifier.weight(1f, fill = false))
                if (state.moreFailed) button(s.commonTryAgain) { search.retryMore() }
                else if (searchRetryable(state)) button(s.commonTryAgain) { search.retry() }
            }
        }
    }
    return rows
}
