package com.tmplayer.demo.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.ui.browse.Header
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.TouchMediaScaffold
import com.tmplayer.ui.components.MediaGridSkeleton
import com.tmplayer.ui.components.StateScaffold
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.Tv

/** What a chat screen shows: the chat, its videos and what the fixture says about them. */
class DemoChat(
    val title: String,
    /** The chat's picture, for the header as the chat list shows it. */
    val miniThumbnail: ByteArray?,
    val items: List<MediaItem>,
    val watch: SeriesWatch,
    val isFresh: (Series) -> Boolean,
    /** The title shown on a video's detail panel. */
    val chatTitleOf: (Long) -> String,
    val recentSearches: List<String> = emptyList(),
)

/**
 * The phone's chat listing: the app bar, then the chat's grid as [DemoShelfGrid] draws it. This is
 * the real scaffold, arrangement and cards, not a drawing of them. [state] replaces the grid with
 * a loading, empty or error state; [opened] draws over the grid (a show's page); [initialHeld] is
 * the video whose detail panel starts open.
 */
@Composable
fun DemoPhoneChatScreen(
    chat: DemoChat,
    onBack: () -> Unit = {},
    state: UiState<Unit>? = null,
    initialHeld: MediaItem? = null,
    startSearching: Boolean = false,
    onPlay: (MediaItem) -> Unit = {},
    onDownload: (MediaItem) -> Unit = {},
    opened: @Composable () -> Unit = {},
) {
    var held by remember { mutableStateOf(initialHeld) }
    TouchMediaScaffold(
        chatTitle = chat.title,
        chatPhotoFileId = 0,
        chatMiniThumbnail = chat.miniThumbnail,
        isFavorite = true,
        query = "",
        onQuery = {},
        onSubmit = {},
        onBack = onBack,
        onToggleFavorite = {},
        onRefresh = {},
        recentSearches = chat.recentSearches,
        startSearching = startSearching,
    ) {
        if (state != null) {
            StateScaffold(
                state,
                onRetry = {},
                loading = { MediaGridSkeleton() },
                onAction = {},
            ) {}
            return@TouchMediaScaffold
        }
        DemoShelfGrid(chat.items, chat.watch, onHold = { held = it }, isFresh = chat.isFresh)
        opened()
        held?.let { DemoDetail(it, chat.chatTitleOf(it.chatId), chat.watch.point(it), chat.watch.finished(it), onPlay = { onPlay(it) }, onDownload = { onDownload(it) }) { held = null } }
    }
}

/** The television's chat listing: the header over the grid, the first card focused. See [DemoPhoneChatScreen]. */
@Composable
fun DemoTvChatScreen(
    chat: DemoChat,
    state: UiState<Unit>? = null,
    initialHeld: MediaItem? = null,
    query: String = "",
    alwaysShowRecent: Boolean = false,
    grouping: Boolean = true,
    onBack: () -> Unit = {},
    onPlay: (MediaItem) -> Unit = {},
    onDownload: (MediaItem) -> Unit = {},
    opened: @Composable () -> Unit = {},
) {
    var held by remember { mutableStateOf(initialHeld) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (state == null) runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        Header(
            chatTitle = chat.title,
            chatPhotoFileId = 0,
            chatMiniThumbnail = chat.miniThumbnail,
            isFavorite = true,
            query = query,
            onQuery = {},
            onSubmit = {},
            onToggleFavorite = {},
            // Screenshots are taken on a TV, so the heading starts inside the overscan.
            edge = Tv.SafeH,
            onRefresh = {},
            // The promo fixture has nowhere to go back to; the pill is drawn either way, since
            // the screenshots have to show the same header the app shows.
            onBack = onBack,
            recentSearches = chat.recentSearches,
            alwaysShowRecent = alwaysShowRecent,
        )
        if (state != null) {
            StateScaffold(
                state,
                onRetry = {},
                loading = { MediaGridSkeleton() },
                onAction = {},
            ) {}
            return@Column
        }
        DemoShelfGrid(chat.items, chat.watch, onHold = { held = it }, isFresh = chat.isFresh, first = first, grouping = grouping)
    }
    opened()
    held?.let { DemoDetail(it, chat.chatTitleOf(it.chatId), chat.watch.point(it), chat.watch.finished(it), onPlay = { onPlay(it) }, onDownload = { onDownload(it) }) { held = null } }
}
