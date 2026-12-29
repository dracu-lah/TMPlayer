package com.tmplayer.ui.browse

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.focusRingOnTv
import kotlinx.coroutines.launch

/** Test tag of a video under the television's Chats search. */
internal const val TV_CHATS_VIDEO_TAG = "tv-chats-video"

/**
 * The television's videos under its Chats search (CH-1, [chatsVideoRows]): two cards to a line as
 * the chats are, OK opens the video's or the show's page, a long OK plays a video.
 */
@Composable
internal fun tvChatsVideoRows(
    query: String,
    filter: ChatFilter,
    /** The folder chip chosen, whose chats alone are searched. */
    folder: Int?,
    source: VideoSearchSource,
    onSearched: (suspend (String) -> Unit)?,
    chats: List<ChatSummary>,
    watch: SeriesWatch,
    /** A video's page is up, so the remote waits to come back to its card. */
    pageOpen: Boolean,
    onOpenMedia: (MediaItem, String) -> Unit,
    onPlayMedia: (MediaItem, String) -> Unit,
    onOpenChat: (ChatSummary) -> Unit,
    onMessage: (String) -> Unit,
    onDownloadSeason: ((SeasonDownloadRequest) -> Unit)?,
): List<FootRow> {
    val search: GlobalSearchViewModel = viewModel(
        key = "chats-search",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = chatsSearchModel(source, onSearched) as T
        },
    )
    val state by search.state.collectAsState()
    val connected by com.tmplayer.data.Td.connected.collectAsState()
    LaunchedEffect(connected) { if (connected) search.reconnected() }
    FollowChatsSearch(search, query, filter, chats, folder)
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val tileReturn = rememberTileReturn()
    var opened by remember { mutableStateOf<Pair<com.tmplayer.data.Series, String>?>(null) }
    ReturnToTile(tileReturn, pageOpen || opened != null) { false }
    val briefs = remember(state.chats, chats) { state.chats + chats.associate { it.id to ChatBrief.of(it) } }
    val titleOf: (Long) -> String = { id -> briefs[id]?.title.orEmpty() }
    val open: (ResultGroup) -> Unit = { group ->
        scope.launch {
            search.openResult(group, group.lead, GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { group, _ ->
                search.remember()
                tileReturn.open(group.key)
                val series = if (group.isShow) {
                    com.tmplayer.data.SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? com.tmplayer.data.ShelfEntry.Show)?.series }
                } else {
                    null
                }
                if (series != null) opened = series to titleOf(group.lead.chatId) else onOpenMedia(group.asItem(), titleOf(group.lead.chatId))
            }
        }
    }
    val play: (ResultGroup) -> Unit = { group ->
        scope.launch {
            val copy = group.copies.firstOrNull { (watch.point(it)?.fraction ?: 0f) > 0f } ?: group.lead
            search.openResult(group, copy, GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { _, copy ->
                search.remember()
                onPlayMedia(copy, titleOf(copy.chatId))
            }
        }
    }
    opened?.let { (series, chatTitle) ->
        SeriesOpened(
            series = series, watch = watch, onPlay = { onPlayMedia(it, chatTitle) }, onDismiss = { opened = null }, onDownload = onDownloadSeason, chatTitle = chatTitle,
            onOpenChat = chats.firstOrNull { it.id == series.cover.chatId }?.let { chat -> { opened = null; onOpenChat(chat) } },
        )
    }
    return chatsVideoRows(
        query = query,
        state = state,
        search = search,
        columns = TV_CHAT_COLUMNS,
        padding = Modifier,
        // Search, on these words, where the filters are.
        onFilters = { SearchRequest.ask(query) },
        button = { label, onClick -> PillButton(label, TmIcons.FilterHorizontal, onClick = onClick) },
    ) { group, modifier ->
        val interactions = remember { MutableInteractionSource() }
        val focused by interactions.collectIsFocusedAsState()
        val shape = RoundedCornerShape(Corner.Medium)
        SearchResultCard(
            group = group,
            chats = briefs,
            progress = { item -> watch.point(item)?.fraction },
            highlighted = focused,
            posterWidth = 144.dp,
            modifier = modifier
                .pressScale(interactions, Micro.PillPressScale)
                .clip(shape)
                .focusRingOnTv(focused, shape)
                .returnTile(tileReturn, group.key)
                .testTag(TV_CHATS_VIDEO_TAG)
                .holdable(
                    interactionSource = interactions,
                    onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(group.asItem()) { open(group) } },
                    onHold = { if (!group.isShow) play(group) },
                )
                .padding(vertical = 2.dp),
        )
    }
}
