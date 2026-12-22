package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.progressFootScrim
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.LessonSteps
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.EpisodeLabel
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.VideoCorrections
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.components.GeneratedCover
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.ParallaxArt
import com.tmplayer.ui.components.TileBadge
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.OnlineArt
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.Tone

/**
 * A Continue watching card's art: the picture (or the generated cover), the tile's foot fade, how
 * long is left in a chip at the top end, and a pill of progress across the foot. The name is not
 * on the art: the card writes it under the picture ([continueCardTitle]), above its facts line, so
 * it is never there twice.
 */
@Composable
fun ContinueCardArt(record: ResumeRecord, item: MediaItem, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val offline = LocalOfflineHome.current
    val key = com.tmplayer.data.SettingsStore.progressKey(record.chatId, record.messageId)
    val downloaded = offline.offline && key in offline.downloadedKeys
    val cover = rememberCover(item)
    Box(modifier) {
        // The picture glides inside the still frame as the card scrolls (sideways in the row, up and down with the page).
        ParallaxArt(Modifier.fillMaxSize()) { VideoThumbArt(item, cover, Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().progressFootScrim())
        // Offline: the cards that play without a line say so (PL-13). The ones that cannot are
        // dimmed by the tile's own frame, which also sends their press to the page (R4).
        if (downloaded) TileBadge(s.gridBadgeDownloaded, Modifier.align(Alignment.TopStart).padding(TileBadgeInset))
        // At the start: the episode after the finished one, said so, with no time left and no bar.
        val upNext = record.positionMs == 0L
        if (upNext) {
            TileBadge(s.seriesUpNextBadge, Modifier.align(Alignment.TopEnd).padding(TileBadgeInset))
        } else if (record.remainingMs > 0) {
            TileBadge(
                s.browseTimeLeft(s.formatter.duration(record.remainingMs / 1000)),
                Modifier.align(Alignment.TopEnd).padding(TileBadgeInset),
            )
        }
        if (!upNext) PillProgress(
            record.fraction,
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        )
    }
}

/**
 * A video's wide picture: the provider's art once the title is matched, else Telegram's frame, else
 * the generated cover with no name on it. The picture of a Continue card and of a list row's thumbnail.
 */
@Composable
fun VideoThumbArt(item: MediaItem, cover: com.tmplayer.ui.components.Cover = rememberCover(item), modifier: Modifier = Modifier) {
    // An 18+ video is its blurred minithumbnail until revealed (LG7).
    com.tmplayer.ui.components.SensitiveShield(item, modifier) {
        OnlineArt(item, modifier) {
            MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), thumbnailKey = item.thumbnailKey) {
                GeneratedCover(cover, Modifier.fillMaxSize(), showTitle = false)
            }
        }
    }
}

/**
 * The name a Continue watching card writes under its picture: "S1 E3  ·  Harbour Notes" for an
 * episode, "Part 4  ·  Small shelf" for a lesson, the film's or the video's name otherwise.
 */
fun continueCardTitle(item: MediaItem, s: Messages): String {
    val words = ContinueWords.of(item, s)
    return listOfNotNull(words.label, words.title.ifBlank { null }).joinToString("  ·  ")
}

/** What a Continue watching card writes: [title] under the picture and, for an episode, [line] ("S2 E4") above its facts. */
class ContinueLines(val title: String, val line: String?)

/**
 * The words of a Home Continue watching card (HX109): an episode is a card for its show, the show's
 * name as the title and "S2 E4" as the line (the card stands for the show, whichever episode it is
 * on); a film, a lesson or any other video keeps [continueCardTitle] and has no line.
 */
fun continueLines(item: MediaItem, s: Messages): ContinueLines {
    val words = ContinueWords.of(item, s)
    return if (words.isEpisode) ContinueLines(words.title, words.label) else ContinueLines(continueCardTitle(item, s), null)
}

/** [ContinueLines.line] and the card's facts as one line: "S2 E4  ·  Shows  ·  1080p". */
fun continueFactsLine(lines: ContinueLines, facts: String): String =
    listOfNotNull(lines.line, facts.ifBlank { null }).joinToString("  ·  ")

/**
 * The clean name a list row or a hold menu gives a video, the same the rest of the app shows for
 * it ([continueCardTitle]): "Michael" rather than "Michael.2026.480p.AMZN.WEB-DL.DUAL.AAC2.0.H.264-x.mkv",
 * "S1 E3  ·  Harbour Notes" for an episode. A rename shows at once. Only the words on screen:
 * the file on the disk and every stored name stay as they are.
 */
@Composable
fun rememberVideoName(item: MediaItem): String {
    val s = LocalStrings.current
    val renamed = VideoCorrections.state.collectAsState().value[item.id]?.title
    return remember(item, renamed, s) { continueCardTitle(item, s).ifBlank { item.title } }
}

/** What a continue card says of its video: "S1 E3", "Part 4" or nothing, then the name. */
internal class ContinueWords(val label: String?, val title: String, val isEpisode: Boolean = false) {
    companion object {
        fun of(item: MediaItem, s: Messages): ContinueWords {
            val parsed = SeriesShelf.episodeOf(item)
            val episode = parsed.episode?.let { number ->
                parsed.season?.let { EpisodeLabel.of(s, it, number, parsed.lastEpisode) } ?: s.seriesEpisode(number)
            }
            if (episode != null) {
                val name = parsed.title.ifBlank { SeriesShelf.tileTitle(item) }
                // A file named by its episode alone ("Episode 1") is not given the label twice.
                return if (name.isBlank() || episode.startsWith(name, ignoreCase = true)) ContinueWords(null, episode, isEpisode = true) else ContinueWords(episode, name, isEpisode = true)
            }
            val lesson = LessonSteps.lessonOf(item)
            if (lesson != null) return ContinueWords(lesson.code, readable(lesson.course).ifBlank { SeriesShelf.tileTitle(item) })
            return ContinueWords(null, if (SeriesShelf.isFilm(item)) SeriesShelf.posterTitle(item) else SeriesShelf.tileTitle(item))
        }
    }
}

/**
 * How far through: a [PILL_PROGRESS] high pill in the accent on a [Tone.track], rounded at both
 * ends. Grows from the start edge, so from the right in a right to left layout.
 */
@Composable
fun PillProgress(fraction: Float, modifier: Modifier = Modifier) {
    val track = Tone.track
    val fill = if (LocalDarkTheme.current) Tone.accent else MaterialTheme.colorScheme.inversePrimary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val done = fraction.coerceIn(0f, 1f)
    Canvas(modifier.fillMaxWidth().height(PILL_PROGRESS)) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val width = (size.width * done).coerceAtLeast(if (done > 0f) size.height else 0f)
        if (width > 0f) {
            drawRoundRect(
                fill,
                topLeft = Offset(if (rtl) size.width - width else 0f, 0f),
                size = Size(width, size.height),
                cornerRadius = radius,
            )
        }
    }
}

/** The pill of progress on a continue card: 3 dp, as Nuvio measures it. */
private val PILL_PROGRESS = 3.dp

/**
 * A course's name as a file name writes it ("small-shelf"), read as words ("Small shelf"):
 * separators become spaces, and a name in lower case alone gets its first letter raised.
 */
internal fun readable(name: String): String {
    val words = name.replace(Regex("[._-]+"), " ").trim().replace(Regex("\\s+"), " ")
    return if (words == words.lowercase()) words.replaceFirstChar { it.titlecase() } else words
}
