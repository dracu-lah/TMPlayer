package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.EpisodeLabel
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShowMarks
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons

/**
 * An episode's menu on a show's page (HX108): the hold on its card (a long press, a right click, a
 * held OK on a remote). Mark this and earlier as watched and Mark following as watched, each
 * naming how many episodes it changes ([ShowMarks.around]), Download this episode (Cancel download
 * while it comes; left out when downloads are off or saving is restricted), and More options, the platform's own
 * menu for the video, where it has one.
 *
 * A finger or a pointer picks a line and gets an Undo line ([ShowActions.onMark]). A remote cannot
 * reach that line, so a television asks first, saying how many episodes: the same step the video
 * menu's Mark as watched takes when a place would be lost. Its first line takes the remote
 * ([MenuCard]), Cancel closes, and Back closes without marking anything.
 */
@Composable
fun EpisodeMarksMenu(
    series: Series,
    watch: SeriesWatch,
    episode: SeriesEpisode,
    actions: ShowActions,
    onDismiss: () -> Unit,
    /** The platform's menu for the video itself, from the "More options" line; null leaves the line out. */
    onMore: (() -> Unit)? = null,
    /** Download this episode, or Cancel download while it comes; null leaves the line out. */
    download: EpisodeDownload? = null,
    /** Starts the page's multi select with this episode ticked; null leaves the line out. */
    onSelect: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val asks = !isTouch()
    val choices = remember(series, episode, watch) { ShowMarks.around(series, episode, watch::finishedEpisode) }
    var asking by remember(series.key, episode.item.id) { mutableStateOf<ShowMarks.Choice?>(null) }
    val pending = asking
    if (pending != null) {
        MenuCard(
            title = s.seriesMarkAsk(pending.count),
            subtitle = markLabel(pending, s),
            lines = listOf(
                MenuLine(s.gridMarkWatched, TmIcons.Check, s.seriesMarkAskDetail) { onDismiss(); actions.onMark?.invoke(pending) },
            ),
            empty = null,
            onDismiss = onDismiss,
            cancel = s.commonCancel,
        )
        return
    }
    val lines = buildList {
        for (choice in choices) {
            add(
                MenuLine(markLabel(choice, s), TmIcons.Check, s.seriesEpisodesCount(choice.count)) {
                    if (asks) asking = choice else { onDismiss(); actions.onMark?.invoke(choice) }
                },
            )
        }
        download?.takeUnless { it.running }?.let { d ->
            add(MenuLine(s.seriesDownloadEpisode, TmIcons.Download, s.seriesDownloadEpisodeDetail) { onDismiss(); d.onDownload() })
        }
        onSelect?.let { select -> add(MenuLine(s.gridSelectVideos, TmIcons.Checklist, s.gridSelectVideosDetail) { onDismiss(); select() }) }
        onMore?.let { more -> add(MenuLine(s.commonMoreOptions, TmIcons.Info, null) { onDismiss(); more() }) }
        // Cancel download throws away what has arrived, so it is a card of its own, under the others.
        download?.takeIf { it.running }?.onCancel?.let { cancel ->
            add(MenuLine(s.seriesCancelDownload, TmIcons.Close, null, CANCEL_DOWNLOAD_GROUP) { onDismiss(); cancel() })
        }
    }
    MenuCard(
        title = EpisodeLabel.of(s, episode.season, episode.episode, SeriesShelf.episodeOf(episode.item).lastEpisode, episode.partLetter),
        subtitle = series.title,
        lines = lines,
        empty = null,
        onDismiss = onDismiss,
        cancel = s.commonCancel,
    )
}

private const val CANCEL_DOWNLOAD_GROUP = 1

/**
 * Whether an episode's hold has something of its own to open: the marks the show offers, and a
 * menu to put them in. A show page without [ShowActions.onMark] keeps the platform's menu as it was.
 */
internal fun hasEpisodeMarks(series: Series, watch: SeriesWatch, episode: SeriesEpisode, actions: ShowActions?, download: EpisodeDownload? = null): Boolean =
    (download != null && (!download.running || download.onCancel != null)) ||
        (actions?.onMark != null && ShowMarks.around(series, episode, watch::finishedEpisode).isNotEmpty())

/**
 * An episode's download line: [running] while a copy is on the queue (the line then cancels it,
 * through [onCancel] where the platform has a way), otherwise it queues the copy through [onDownload].
 */
class EpisodeDownload(val running: Boolean, val onDownload: () -> Unit, val onCancel: (() -> Unit)?)

/** The card of an episode and the copy it plays, kept as one value while its menu is open. */
internal class EpisodeHold(val episode: SeriesEpisode, val chosen: MediaItem)

