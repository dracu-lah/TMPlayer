package com.tmplayer.demo.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaFeedEntry
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.MediaCard
import com.tmplayer.ui.browse.SeriesCard
import com.tmplayer.ui.browse.SeriesOpened
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.TOUCH_EDGE
import com.tmplayer.ui.browse.arrangeShelf
import com.tmplayer.ui.browse.shelfGrid
import com.tmplayer.ui.components.TileGrid
import com.tmplayer.ui.theme.Tv

/**
 * A chat's grid over [items], drawn the way [com.tmplayer.ui.browse.MediaGridScreen] draws it: the
 * same arrangement ([arrangeShelf]: a show as one tile, copies of a film as one poster, posters
 * first), the same column counts ([TileGrid]), the same sections and spans ([shelfGrid]) and the
 * same cards, with the demo viewer's [watch] state on them. Only the view model is left out.
 * [isFresh] says which show tiles carry the "New" badge.
 */
@Composable
fun DemoShelfGrid(
    items: List<MediaItem>,
    watch: SeriesWatch,
    onHold: (MediaItem) -> Unit,
    isFresh: (Series) -> Boolean,
    first: FocusRequester? = null,
    // Off while a search is showing, as the real grid lists every file a search finds on its own.
    grouping: Boolean = true,
) {
    val touch = !FormFactor.isTv(LocalContext.current)
    val edge = if (touch) TOUCH_EDGE else Tv.SafeH
    val progress = remember(items) {
        items.mapNotNull { item -> watch.point(item)?.let { SettingsStore.progressKey(item.chatId, item.messageId) to it } }.toMap()
    }
    val shelved = remember(items) { arrangeShelf(items, progress, grouping = grouping) }
    val feed = remember(shelved) { shelved.shelf.map { MediaFeedEntry.Media(it) } }
    var openSeries by remember { mutableStateOf<Series?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val posterColumns = TileGrid.posterColumns(maxWidth - edge * 2, touch, landscape)
        val wideColumns = TileGrid.wideColumns(maxWidth - edge * 2, touch, landscape)
        val columns = TileGrid.columns(posterColumns, wideColumns)
        val gap = if (touch) TileGrid.TouchGap else TileGrid.TvGap
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = edge,
                end = edge,
                top = if (touch) 0.dp else Tv.FocusClearance,
                bottom = if (touch) 32.dp else Tv.SafeV + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            shelfGrid(feed, shelved.posterKeys, columns, posterColumns, wideColumns) { entry ->
                @Suppress("UNCHECKED_CAST")
                val shelf = (entry as MediaFeedEntry.Media<ShelfEntry>).item
                val focus = if (first != null && shelf.key == shelved.shelf.firstOrNull()?.key) Modifier.focusRequester(first) else Modifier
                if (shelf is ShelfEntry.Show) {
                    SeriesCard(
                        series = shelf.series,
                        progress = remember(shelf.series) { watch.progress(shelf.series) },
                        fresh = remember(shelf.series) { isFresh(shelf.series) },
                        onClick = { openSeries = shelf.series },
                        dense = touch,
                        poster = true,
                        modifier = focus,
                    )
                } else {
                    val item = (shelf as ShelfEntry.File).item
                    MediaCard(
                        item = item,
                        watched = watch.point(item),
                        finished = watch.finished(item),
                        dense = touch,
                        poster = shelf.key in shelved.posterKeys,
                        onClick = { onHold(item) },
                        onLongClick = { onHold(item) },
                        onFocused = {},
                        modifier = focus,
                    )
                }
            }
        }
    }
    openSeries?.let { SeriesOpened(series = it, watch = watch, onPlay = {}, onDismiss = { openSeries = null }, onDownload = null) }
}
