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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.components.of
import com.tmplayer.ui.components.rememberFolderMarks
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchKind
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.TmFilterChip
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
 * Top kind tabs (T3.51: All, Shows, Films, Videos, Chats) with near-white [Tone.selectedFill] on
 * the active tab, plus a single Filters button with an active-filter count badge that holds
 * quality, chat type, archive, small clips and sort. Clear filters sits first whenever any filter
 * or sort is active so nothing hides results unseen.
 */
@Composable
fun SearchFilterChips(
    filters: SearchFilters,
    sort: SearchSort,
    onFilters: (SearchFilters) -> Unit,
    onSort: (SearchSort) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.X4),
    /** Opened from the Chats page (T2.4): Clear filters resets it. */
    chatsFirst: Boolean = false,
    /** The folder searched in, the ones on offer, and the choice of another or (null) none. */
    folder: ChatFolderSummary? = null,
    folders: List<ChatFolderSummary> = emptyList(),
    onFolder: (Int?) -> Unit = {},
) {
    val s = LocalStrings.current
    val tick = rememberToggleTick()
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        selectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
        selectedLabelColor = Tone.onSelected,
        selectedLeadingIconColor = Tone.onSelected,
        selectedTrailingIconColor = Tone.onSelected,
    )
    val sheetCount = filters.sheetCount(sort)
    var sheetOpen by remember { mutableStateOf(false) }

    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(Space.X2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!filters.isDefault || sort != SearchSort.BestMatch || chatsFirst) {
            TmFilterChip(
                selected = false,
                onClick = {
                    tick(false)
                    onFilters(SearchFilters())
                    if (sort != SearchSort.BestMatch) onSort(SearchSort.BestMatch)
                },
                label = { Text(s.searchClearFilters) },
                leadingIcon = { Icon(TmIcons.Close, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                modifier = Modifier.testTag("search-clear-filters"),
            )
        }
        SearchKind.entries.forEach { kind ->
            TmFilterChip(
                selected = filters.kind == kind,
                onClick = {
                    if (filters.kind != kind) tick(true)
                    onFilters(filters.copy(kind = kind))
                },
                label = { Text(kind.label) },
                selectedFill = Tone.selectedFill,
                colors = chipColors,
                modifier = Modifier.testTag("search-kind-${kind.name}"),
            )
        }
        Box {
            TmFilterChip(
                selected = sheetCount > 0 || chatsFirst,
                onClick = { sheetOpen = true },
                label = { Text(if (sheetCount > 0) s.searchFiltersCount(sheetCount) else s.searchFilters, maxLines = 1) },
                leadingIcon = { Icon(TmIcons.FilterHorizontal, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                trailingIcon = { Icon(TmIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                selectedFill = Tone.selectedFill,
                colors = chipColors,
                modifier = Modifier.testTag("search-filters-button"),
            )
            TmDropdownMenu(expanded = sheetOpen, onDismissRequest = { sheetOpen = false }) {
                SearchQuality.entries.forEach { quality ->
                    val chosen = filters.quality == quality
                    DropdownMenuItem(
                        text = { Text(quality.label) },
                        onClick = { sheetOpen = false; onFilters(filters.copy(quality = quality)) },
                        trailingIcon = if (chosen) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                        modifier = Modifier.semantics { if (chosen) this.selected = true },
                    )
                }
                HorizontalDivider()
                SearchChatType.entries.forEach { type ->
                    val chosen = filters.chatType == type
                    DropdownMenuItem(
                        text = { Text(type.label) },
                        onClick = { sheetOpen = false; onFilters(filters.copy(chatType = type)) },
                        trailingIcon = if (chosen) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                        modifier = Modifier.semantics { if (chosen) this.selected = true },
                    )
                }
                DropdownMenuItem(
                    text = { Text(s.searchFilterIncludeArchived) },
                    onClick = { sheetOpen = false; onFilters(filters.copy(includeArchived = !filters.includeArchived)) },
                    trailingIcon = if (filters.includeArchived) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                    modifier = Modifier.semantics { if (filters.includeArchived) this.selected = true },
                )
                DropdownMenuItem(
                    text = { Text(s.searchFilterHideSmall) },
                    onClick = { sheetOpen = false; onFilters(filters.copy(hideSmall = !filters.hideSmall)) },
                    trailingIcon = if (filters.hideSmall) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                    modifier = Modifier.semantics { if (filters.hideSmall) this.selected = true },
                )
                HorizontalDivider()
                SearchSort.entries.forEach { choice ->
                    val chosen = sort == choice
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        onClick = { sheetOpen = false; onSort(choice) },
                        leadingIcon = { Icon(TmIcons.Sort, contentDescription = null, modifier = Modifier.size(IconSize.Small)) },
                        trailingIcon = if (chosen) ({ Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.size(IconSize.Medium)) }) else null,
                        modifier = Modifier.semantics { if (chosen) this.selected = true },
                    )
                }
            }
        }
        if (folder != null || folders.isNotEmpty()) SearchFolderChip(folder, folders, onFolder)
    }
}

/** "Folder" after Filters: a menu of folders; with one chosen, its mark, name and a cross that lets it go. */
@Composable
private fun SearchFolderChip(folder: ChatFolderSummary?, folders: List<ChatFolderSummary>, onFolder: (Int?) -> Unit) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    // The marks of the whole list, so a folder looks the same here as on Home.
    val marks = rememberFolderMarks(folders, emptyMap())
    Box {
        TmFilterChip(
            selected = folder != null,
            onClick = { if (folder != null) onFolder(null) else open = true },
            label = { Text(folder?.title ?: s.searchFolder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = if (folder == null) {
                null
            } else {
                { FolderMarkTile(marks.of(folder, emptyMap()), 20.dp) }
            },
            trailingIcon = {
                Icon(if (folder == null) TmIcons.ChevronDown else TmIcons.Close, contentDescription = null, modifier = Modifier.size(IconSize.Small))
            },
            selectedFill = Tone.selectedFill,
            colors = FilterChipDefaults.filterChipColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                selectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                selectedLabelColor = Tone.onSelected,
                selectedTrailingIconColor = Tone.onSelected,
            ),
            modifier = Modifier.testTag("search-folder"),
        )
        TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            folders.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.title) },
                    leadingIcon = { FolderMarkTile(marks.of(choice, emptyMap()), 20.dp) },
                    onClick = { open = false; onFolder(choice.id) },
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
