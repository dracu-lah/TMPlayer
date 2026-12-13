package com.tmplayer.ui.browse

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchKind
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.rememberToggleTick
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.IconSize
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone

// The search page's shared parts (SRCH, 2026-12-06), for the phone, the tablet and the desktop:
// one row of filter chips, the group headings with their counts, and the suggestions as you type.
// The television draws its own pills (TvPill) over the same state and words.

/**
 * The filters in ONE row that scrolls sideways: Clear filters (only while one is on, first, so a
 * filter never hides results unseen), All, Videos, Shows, the picture size, the kind of chat (with
 * the archive), Hide small clips and the order. Only the kind of chat and the archive ask Telegram
 * again; the rest screen what was found. Each chip is 32 dp tall in a 48 dp touch target
 * (Material's minimum interactive size), and says whether it is chosen.
 */
@Composable
fun SearchFilterChips(
    filters: SearchFilters,
    sort: SearchSort,
    onFilters: (SearchFilters) -> Unit,
    onSort: (SearchSort) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.X4),
    /** Opened from the Chats page (T2.4): the chat-type chip stands lit and Clear filters resets it. */
    chatsFirst: Boolean = false,
) {
    val s = LocalStrings.current
    val tick = rememberToggleTick()
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(Space.X2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!filters.isDefault || chatsFirst) {
            FilterChip(
                selected = false,
                onClick = { tick(false); onFilters(SearchFilters()) },
                label = { Text(s.searchClearFilters) },
                leadingIcon = { Icon(TmIcons.Close, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                modifier = Modifier.testTag("search-clear-filters"),
            )
        }
        val chatTypeChip: @Composable () -> Unit = {
            MenuChip(
                label = if (filters.chatType == SearchChatType.All) s.searchChatsHeading else filters.chatType.label,
                selected = chatsFirst || filters.chatType != SearchChatType.All || !filters.includeArchived,
                choices = SearchChatType.entries.map { type -> Choice(type.label, filters.chatType == type) { onFilters(filters.copy(chatType = type)) } } +
                    Choice(s.searchFilterIncludeArchived, filters.includeArchived) { onFilters(filters.copy(includeArchived = !filters.includeArchived)) },
                icon = TmIcons.ChatsMany,
                modifier = Modifier.testTag("search-filter-chats"),
            )
        }
        if (chatsFirst) chatTypeChip()
        SearchKind.entries.forEach { kind ->
            FilterChip(
                selected = filters.kind == kind,
                onClick = {
                    if (filters.kind != kind) tick(true)
                    onFilters(filters.copy(kind = kind))
                },
                label = { Text(kind.label) },
                modifier = Modifier.testTag("search-kind-${kind.name}"),
            )
        }
        MenuChip(
            label = filters.quality.label,
            selected = filters.quality != SearchQuality.Any,
            choices = SearchQuality.entries.map { quality -> Choice(quality.label, filters.quality == quality) { onFilters(filters.copy(quality = quality)) } },
        )
        if (!chatsFirst) chatTypeChip()
        FilterChip(
            selected = filters.hideSmall,
            onClick = { tick(!filters.hideSmall); onFilters(filters.copy(hideSmall = !filters.hideSmall)) },
            label = { Text(s.searchFilterHideSmall) },
        )
        MenuChip(
            label = sort.label,
            selected = sort != SearchSort.BestMatch,
            choices = SearchSort.entries.map { choice -> Choice(choice.label, sort == choice) { onSort(choice) } },
            icon = TmIcons.Sort,
        )
    }
}

private class Choice(val label: String, val chosen: Boolean, val pick: () -> Unit)

/** A chip that opens a short menu; the chosen line carries a tick, which a screen reader reads as selected. */
@Composable
private fun MenuChip(label: String, selected: Boolean, choices: List<Choice>, icon: ImageVector = TmIcons.FilterHorizontal, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label, maxLines = 1) },
            leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
            trailingIcon = { Icon(TmIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
            modifier = modifier,
        )
        TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label) },
                    onClick = { open = false; choice.pick() },
                    trailingIcon = if (choice.chosen) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                    modifier = Modifier.semantics { if (choice.chosen) this.selected = true },
                )
            }
        }
    }
}

/**
 * A group's heading over its results, with its count: "Videos in your chats (24)", "Titles (3)",
 * "Best match". A heading to a screen reader, so it can jump group to group; the count is a
 * polite live region told at most once a second ([rememberThrottled]) while chats stream in.
 */
@Composable
fun ResultGroupHeader(text: String, modifier: Modifier = Modifier, busy: Boolean = false) {
    val said = rememberThrottled(text, immediate = !busy) ?: text
    Text(
        said,
        style = MaterialTheme.typography.titleSmall,
        color = Tone.muted,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .heightIn(min = 40.dp)
            .padding(horizontal = Space.X4, vertical = Space.X2)
            .semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
    )
}

/** "Videos in your chats (24)": [count] cards listed under it, a show counted once. */
fun videosHeading(count: Int): String = com.tmplayer.i18n.L.searchGroupVideos(count)

/** The cards as the page groups them: the best match on its own (or none), and the rest. */
class ResultSections(val best: com.tmplayer.data.ResultGroup?, val rest: List<com.tmplayer.data.ResultGroup>)

/**
 * [GlobalSearchState.shown] split for "Best match" over the page and "Videos in your chats (N)"
 * under the chats, topics and titles: the best match only when [bestMatchShown]. Only the first
 * card moves, and only to the top, so paging on below never moves a card the viewer sees.
 */
fun resultSections(state: GlobalSearchState): ResultSections {
    val shown = state.shown
    if (!bestMatchShown(state)) return ResultSections(null, shown)
    return ResultSections(shown.firstOrNull(), shown.drop(1))
}

/** "Titles (3)". */
fun titlesHeading(count: Int): String = com.tmplayer.i18n.L.searchGroupTitles(count)

/**
 * The first card is the best match worth naming as one: the order is the best match's, there is
 * more than one card, and its title is the words or starts with them ([GlobalSearch.relevance] 4
 * or 5), so "Best match" is never said over a card that only shares a word.
 */
fun bestMatchShown(state: GlobalSearchState): Boolean {
    if (state.sort != SearchSort.BestMatch || state.shown.size < 2 || state.query.filterOnly) return false
    val first = state.shown.firstOrNull() ?: return false
    return GlobalSearch.relevance(first, state.query) >= 4
}

/**
 * Up to five names the viewer already has that answer the words ([GlobalSearchState.suggestions]),
 * as chips under the field; one tap searches it. Nothing at all when there are none, so the row
 * never holds an empty strip.
 */
@Composable
fun SuggestionsRow(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.X4),
) {
    if (suggestions.isEmpty()) return
    val s = LocalStrings.current
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding)
            .semantics { contentDescription = s.searchSuggested },
        horizontalArrangement = Arrangement.spacedBy(Space.X2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        suggestions.forEach { name ->
            SuggestionChip(
                onClick = { onPick(name) },
                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(TmIcons.Search, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                modifier = Modifier.testTag("search-suggestion"),
            )
        }
    }
}
