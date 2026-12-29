package com.tmplayer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.ChatFilter
import com.tmplayer.ui.browse.FootRow
import com.tmplayer.ui.browse.GlobalSearchViewModel
import com.tmplayer.ui.browse.SearchResultCard
import com.tmplayer.ui.browse.openResult
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Corner
import kotlinx.coroutines.launch

/** Test tag of a video under the Chats page's search. */
internal const val CHATS_VIDEO_TAG = "chats-video"

/**
 * The videos under the Chats page's search (CH-1, [com.tmplayer.ui.browse.chatsVideoRows]), with
 * the search palette's ways of opening one.
 */
@Composable
internal fun desktopChatsVideoRows(
    state: ShellState,
    query: String,
    filter: ChatFilter,
    chats: List<ChatSummary>,
    onOpenSeries: (com.tmplayer.data.Series) -> Unit,
    folder: Int? = null,
): List<FootRow> {
    val search: GlobalSearchViewModel = rememberViewModel(Unit) {
        com.tmplayer.ui.browse.chatsSearchModel(
            onSearched = { state.settings.addRecentSearch(it) },
            settleMs = com.tmplayer.data.SearchSettle.TYPING_MS,
        )
    }
    return desktopChatsVideoRows(state, search, query, filter, chats, onOpenSeries, folder)
}

/** [desktopChatsVideoRows] over a given [search], so a test can hand it its own. */
@Composable
internal fun desktopChatsVideoRows(
    state: ShellState,
    search: GlobalSearchViewModel,
    query: String,
    filter: ChatFilter,
    chats: List<ChatSummary>,
    onOpenSeries: (com.tmplayer.data.Series) -> Unit,
    folder: Int? = null,
): List<FootRow> {
    val ui by search.state.collectAsState()
    val connected by com.tmplayer.data.Td.connected.collectAsState()
    LaunchedEffect(connected) { if (connected) search.reconnected() }
    // What the device already holds is searched as well, and the viewer's audio language leads.
    LaunchedEffect(state.settings, search) {
        kotlinx.coroutines.flow.combine(state.settings.continueWatching, state.settings.downloadHistory) { resumed, downloaded ->
            resumed + downloaded
        }.collect { known -> search.alsoKnown = known.map { it.toMediaItem() } }
    }
    LaunchedEffect(state.settings, search) {
        state.settings.trackPreferences.collect { search.audioLanguage = com.tmplayer.player.TrackLanguages.normalise(it.audioLanguage) }
    }
    com.tmplayer.ui.browse.FollowChatsSearch(search, query, filter, chats, folder)
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val watch = rememberSeriesWatch(state)
    val briefs = remember(ui.chats, chats) { ui.chats + chats.associate { it.id to ChatBrief.of(it) } }
    val open: (ResultGroup) -> Unit = open@{ group ->
        search.remember()
        briefs.values.forEach { state.noteChatTitle(it.id, it.title) }
        if (group.isShow) {
            val series = SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? ShelfEntry.Show)?.series }
            if (series != null) {
                onOpenSeries(series)
                return@open
            }
        }
        scope.launch {
            val lead = group.lead
            search.openResult(group, lead, GlobalSearch.titleOf(group), onGone = { toast(s.searchNoLongerThere) }) { group, lead ->
                if (!state.detailFirst) {
                    state.openPlayer(lead, startFromBeginning = false)
                } else {
                    state.openDetail(DetailRequest(item = group.asItem(), chatTitle = state.chatTitleOf(lead.chatId), outsideChat = true))
                }
            }
        }
    }
    return com.tmplayer.ui.browse.chatsVideoRows(
        query = query,
        state = ui,
        search = search,
        columns = 1,
        padding = Modifier.padding(horizontal = ChatRowInset),
        // The search palette, on these words, where the filters are.
        onFilters = { state.searchEverywhere(query) },
        button = { label, onClick -> TextButton(onClick = onClick) { Text(label) } },
    ) { group, modifier ->
        WithVideoMenu(state, group, briefs, watch.finished, onHeld = search::resolveCard, onDetails = { open(group) }) {
            SearchResultCard(
                group = group,
                chats = briefs,
                progress = { item -> watch.point(item)?.fraction },
                modifier = modifier
                    .clip(RoundedCornerShape(Corner.Medium))
                    .testTag(CHATS_VIDEO_TAG)
                    // no-press: a list row, as the chat rows above it
                    .clickable { com.tmplayer.ui.components.SensitiveGate.openOrReveal(group.asItem()) { open(group) } },
            )
        }
    }
}
