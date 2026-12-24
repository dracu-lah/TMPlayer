package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.tmplayer.data.HistoryEdits
import com.tmplayer.data.Series
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShowEdits
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * [ShowActions] for [series] on the stores every platform shares (HX20): the phone, the television
 * and the desktop each hand in their own [settings] and [watched], how they say a short line
 * ([onMessage]), and the way to the show's chat when the page or menu was opened outside it.
 *
 * Every write is caught: a store that fails says so in a line and leaves the page as it was.
 */
@Composable
fun rememberShowActions(
    series: Series,
    watch: SeriesWatch,
    settings: SettingsStore,
    watched: WatchedStore,
    chatTitle: String,
    onMessage: (String) -> Unit,
    onOpenChat: (() -> Unit)? = null,
    /**
     * Where the writes run: the process's by default, since a menu closes as its line is picked and
     * would take a scope of its own with it before the write was done.
     */
    scope: kotlinx.coroutines.CoroutineScope = com.tmplayer.platform.Background.scope,
    /**
     * The line with Undo a Mark as watched is said in (HX108), where the platform has one: the
     * phone, the tablet and the desktop pass theirs, a television passes none (a remote cannot
     * reach that line) and asks first instead ([EpisodeMarksMenu]). Undo puts the saved places
     * and Watch later lines back and takes off only the marks that Mark wrote.
     */
    undoToast: com.tmplayer.ui.components.ActionToaster? = null,
): ShowActions {
    val s = LocalStrings.current

    val chatId = series.cover.chatId
    val saved by remember(watched) { watched.watchLater.showIds }.collectAsState(initial = emptySet())
    val onList = WatchLaterRecord.showId(chatId, series.key) in saved
    val currentSeries by rememberUpdatedState(series)
    val currentWatch by rememberUpdatedState(watch)
    val say by rememberUpdatedState(onMessage)
    // The host's list picker (phone, television, desktop), when there is one above.
    val pickList = LocalListPicker.current
    return remember(series.key, chatId, onList, chatTitle, onOpenChat, settings, watched, s, pickList, undoToast) {
        ShowActions(
            watchLater = onList,
            onWatchLater = { add ->
                val show = currentSeries
                scope.launch {
                    val done = runCatchingCancellable {
                        if (add) {
                            watched.watchLater.add(WatchLaterRecord.ofShow(show, chatTitle, System.currentTimeMillis()))
                        } else {
                            watched.watchLater.removeShow(chatId, show.key)
                        }
                    }
                    done.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { say(
                        when {
                            done.isFailure -> s.errorsScreenFailedTitle
                            add -> s.detailWatchLaterAdded(show.title)
                            else -> s.detailWatchLaterRemoved(show.title)
                        },
                    ) }
                }
            },
            onMark = { choice ->
                val show = currentSeries
                val w = currentWatch
                val progress = w.progress(show)
                // Everything left of the show, whichever choice said it: watched whole, it leaves Watch later
                // too, as a finished video does.
                val finishesShow = choice.watched && show.episodes.count { !w.finishedEpisode(it) } <= choice.count
                scope.launch {
                    val done = runCatchingCancellable {
                        if (choice.watched) {
                            ShowEdits.applyWatched(settings, watched, choice, chatTitle, System.currentTimeMillis()) { w.pick(it, progress) }
                        } else {
                            ShowEdits.apply(settings, watched, choice, chatTitle, System.currentTimeMillis()) { w.pick(it, progress) } to null
                        }
                    }
                    done.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                    val count = done.getOrNull()?.first
                    val undo = done.getOrNull()?.second
                    if (count != null && finishesShow) {
                        val _ = runCatchingCancellable { watched.watchLater.removeShow(chatId, show.key) }
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        when {
                            count == null -> say(s.errorsScreenFailedTitle)
                            choice.watched && undo != null && undoToast != null -> undoToast(s.seriesMarkedWatched(count), s.browseUndo, byPress = true) {
                                scope.launch { runCatching { HistoryEdits.undo(settings, watched, undo) } }
                            }
                            choice.watched -> say(s.seriesMarkedWatched(count))
                            else -> say(s.seriesMarkedUnwatched(count))
                        }
                    }
                }
            },
            onOpenChat = onOpenChat,
            chatTitle = chatTitle,
            onAddToList = pickList?.let { pick -> { pick(WatchLaterRecord.ofShow(currentSeries, chatTitle, System.currentTimeMillis())) } },
        )
    }
}
