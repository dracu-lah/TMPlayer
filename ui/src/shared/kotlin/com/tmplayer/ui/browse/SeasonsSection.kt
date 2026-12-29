package com.tmplayer.ui.browse

import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.overhang
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.components.rememberGlideRoom
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.SeriesFill
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.EpisodeGuide
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.online.askedByViewer
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.EdgeStep
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.ProgressLine
import com.tmplayer.ui.components.dropStaleRepeats
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.components.WatchedBadge
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.rememberMeta
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * How far the viewer is through each video, for the episode list on a detail page. The screen that
 * opens the page provides it; without one the list shows no progress.
 */
val LocalSeriesWatch = compositionLocalOf { SeriesWatch.None }

/**
 * A show's episodes on its detail page: how many seasons it has and what airs next, the seasons as
 * tabs, and the chosen season's episodes. What the chat holds plays; what the provider lists but
 * nobody posted here is drawn in grey and does nothing, and what has not aired is marked upcoming.
 *
 * The chat's episodes come from [KnownMedia], which every loaded page of the chat feeds, so an
 * episode posted while the page is open turns playable once the chat's listing is refreshed.
 * Nothing at all for a film or a lone video with no online match as a show.
 */
@Composable
fun SeasonsSection(
    item: MediaItem,
    meta: MetaInfo?,
    extras: MetaExtras?,
    onOpenItem: ((MediaItem) -> Unit)?,
    modifier: Modifier = Modifier,
    /** The episode list's widest; a wide desktop page lets it run the width of its column. */
    listMax: androidx.compose.ui.unit.Dp = 860.dp,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val watch = LocalSeriesWatch.current
    val parsed = remember(item.id) { SeriesShelf.episodeOf(item) }
    val show = meta?.kind == MetaKind.Show
    if (parsed.episode == null && !show) return

    val known by KnownMedia.version.collectAsState()
    // The show as this page found it last time ([PageQueries]), so the seasons are drawn with the
    // page rather than arriving under it; worked out again behind, from what is known now.
    val seriesKey = com.tmplayer.data.QueryKey.SeriesOf(item.id)
    // The title's season is a key too: a match learnt later can move the files to that season.
    val found1 by produceState(com.tmplayer.data.PageQueries.cache.data<Series>(seriesKey)?.let { HeldSeries(it) }, item.id, known, meta?.titleSeason) {
        // A shelf calls two episodes a show, but a lone one has a show too, and its chat may hold the rest.
        val found = withContext(Dispatchers.Default) { EpisodeGuide.seriesOf(item, KnownMedia.all()) ?: SeriesShelf.seriesOfOne(item) }
        if (found != null) com.tmplayer.data.PageQueries.cache.put(seriesKey, found) else com.tmplayer.data.PageQueries.cache.remove { it == seriesKey }
        value = HeldSeries(found)
    }
    // The show as the pages read so far hold it, then made whole from its chat ([rememberWhole]):
    // until that is done, nothing is called missing, since the rest may be a page away.
    var attempt by remember(item.id) { mutableIntStateOf(0) }
    // Not worked out yet: nothing is drawn. No show (a season pack, a video with no number): no
    // search of the chat, so the provider's list is drawn with nothing said of what the chat lacks.
    val held = (found1 ?: return).series
    val searched = held != null
    val wholeRead = held?.let { rememberSearched(item.id, it, attempt) }
    // With the episodes held now: what arrives during the search is listed without starting it again.
    val series = remember(wholeRead?.series, held) {
        wholeRead?.let { whole ->
            SeriesFill.merge(whole.series, held?.episodes.orEmpty().flatMap { it.copies } + held?.packs.orEmpty().map { it.item })
        }
    }
    val complete = wholeRead?.complete ?: true
    val today = remember { LocalDate.now().toString() }
    // The provider's seasons only where the chats' episodes sit in them: another show of the same
    // name, or a release numbered another way, would call everything missing.
    val numbering = remember(series, extras) { EpisodeGuide.numbering(series, extras) }
    val listedSeasons = remember(series, numbering) {
        numbering.seasons.takeIf { EpisodeGuide.agrees(series, it) }.orEmpty()
    }
    val seasons = remember(series, listedSeasons, numbering, today, complete) {
        EpisodeGuide.seasons(series, listedSeasons, numbering.next, today).filter { complete || it.state != EpisodeGuide.State.Missing }
    }
    // A lone episode with nothing else to say: the page already shows it.
    if (seasons.isEmpty() || (listedSeasons.isEmpty() && (series?.episodeCount ?: 0) < 2)) return

    // The season the list holds the open episode in, so its own row is always there.
    val start = series?.seasons?.firstOrNull { season -> season.episodes.any { e -> e.copies.any { it.id == item.id } } }?.number
        ?: parsed.season ?: meta?.titleSeason ?: meta?.episode?.season ?: seasons.first().number
    var selected by remember(item.id, start) { mutableIntStateOf(start) }
    val online = OnlineMetadata.current
    val listed by produceState(meta?.let { online?.peekSeason(it, selected, numbering.split) }, meta, selected, numbering.split) {
        value = if (meta == null || online == null) null else withContext(Dispatchers.IO) { askedByViewer { online.season(meta, selected, numbering.split) } }
    }
    val episodes = remember(selected, series, listed, listedSeasons, today, complete) {
        EpisodeGuide.episodes(selected, series, listed, today, listedSeasons.firstOrNull { it.number == selected }, numbering.next)
            .filter { complete || it.state != EpisodeGuide.State.Missing }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(TmIcons.Episodes, contentDescription = null, tint = Tone.text, modifier = Modifier.size(22.dp))
            Text(s.detailEpisodes, style = MaterialTheme.typography.titleSmall, color = Tone.text)
        }
        statusLine(extras, s)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.muted) }

        // 18 listed seasons are wider than the screen: under the remote a chip is brought in at
        // once and just far enough, as the show page's tabs are ([SeasonTabs]).
        val room = rememberGlideRoom()
        EdgeStep(start = 24.dp + room, end = 24.dp + room, enabled = tv) {
            Row(Modifier.glideJumps(horizontal = true).overhang(room).horizontalScroll(rememberScrollState()).padding(horizontal = room), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                seasons.forEach { season ->
                    key(season.number) {
                        SeasonChip(season, chosen = season.number == selected, tv = tv, searched = searched) { selected = season.number }
                    }
                }
            }
        }
        // Said plainly, in the caution colour: a gap in a season reads as the app losing episodes
        // unless something says they were never posted here. Upcoming ones are not missing.
        val missing = episodes.count { it.state == EpisodeGuide.State.Missing }
        // The Play build never asks anyone to post the missing episodes, and says nothing of them.
        if (wholeRead != null && !complete) {
            MoreEpisodesLine(wholeRead, onCheckAgain = { attempt++ })
        } else if (searched && showsMissingAsk(missing)) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(Corner.Medium))
                    .background(Tone.caution.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(TmIcons.Info, contentDescription = null, tint = Tone.caution, modifier = Modifier.size(20.dp))
                Text(s.detailMissingCount(missing), style = MaterialTheme.typography.bodyMedium, color = Tone.text)
            }
        } else if (searched && seasons.any { it.state != EpisodeGuide.State.InChat }) {
            com.tmplayer.ui.components.DismissibleNote(com.tmplayer.data.CardIds.NOTE_NOT_IN_CHAT, s.detailNotInChatHint)
        }

        Column(Modifier.widthIn(max = listMax).dropStaleRepeats(), verticalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 4.dp)) {
            episodes.forEach { episode ->
                // Its own row whatever arrives above it, so a remote's focus stays on the episode.
                key(episode.season, episode.number) {
                    GuideRow(
                        episode = episode,
                        current = episode.inChat?.copies?.any { it.id == item.id } == true,
                        tv = tv,
                        onOpen = episode.inChat?.takeIf { onOpenItem != null }?.let { inChat ->
                            { onOpenItem?.invoke(inChat.copies.firstOrNull { it.id == item.id } ?: inChat.item) }
                        },
                        watch = watch,
                        searched = searched,
                    )
                }
            }
        }
    }
}

/** The page's show once worked out: null [series] for a video that is no numbered episode of one. */
private class HeldSeries(val series: Series?)

/** [series] made whole, searched for once per opened page however many episodes arrive meanwhile. */
@Composable
private fun rememberSearched(pageId: String, series: Series, attempt: Int): WholeSeries.Whole {
    val opened = remember(pageId) { series }
    return rememberWhole(opened, attempt = attempt)
}

/** "5 seasons", then the next episode or season and its day, or that the show has ended. */
private fun statusLine(extras: MetaExtras?, s: com.tmplayer.i18n.Messages): String? {
    if (extras == null) return null
    val parts = buildList {
        extras.seasons?.let { add(s.detailSeasonsCount(it)) }
        val next = extras.nextEpisode
        when {
            next != null && next.episode == 1 -> add(s.detailSeasonStarts(next.season, day(next.airDate, s)))
            next != null -> add(s.detailNextEpisode("S%02dE%02d".format(java.util.Locale.ROOT, next.season, next.episode), day(next.airDate, s)))
            extras.ended -> add(s.detailShowEnded)
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString("  ·  ")
}

/** A provider's `2026-10-14` in the UI language's own way of writing a date. */
fun day(iso: String, s: com.tmplayer.i18n.Messages): String =
    runCatching { s.formatter.date(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) }.getOrDefault(iso)

/**
 * One season's tab: its number and how many of its episodes are here. A season the chat has
 * nothing of is drawn faint and cannot be chosen, with why under its number.
 */
@Composable
private fun SeasonChip(season: EpisodeGuide.Season, chosen: Boolean, tv: Boolean, searched: Boolean, onSelect: () -> Unit) {
    val s = LocalStrings.current
    // A chat not searched is not said to lack a season, and every season's list can be looked at.
    val usable = !searched || season.state == EpisodeGuide.State.InChat
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Small)
    val fill = when {
        focused -> Tone.focusFill
        chosen -> Tone.accent.copy(alpha = 0.18f)
        else -> Tone.surfaceHigh
    }
    Column(
        Modifier
            .alpha(if (usable) 1f else 0.5f)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(shape)
            .background(fill)
            .border(if (chosen && !focused) 1.5.dp else 0.dp, if (chosen && !focused) Tone.accent else Color.Transparent, shape)
            .focusRing(focused, shape)
            .semantics {
                role = Role.Tab
                this.selected = chosen
                // A season the chat holds nothing of: said as unavailable, not just drawn faint.
                if (!usable) disabled()
            }
            .then(if (usable) Modifier.clickable(interactionSource = interactions, indication = null, onClick = onSelect) else Modifier)
            .padding(horizontal = if (tv) 20.dp else 16.dp, vertical = if (tv) 10.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            s.seriesSeason(season.number),
            style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                focused -> Tone.onFocusFill
                chosen -> Tone.accent
                else -> Tone.text
            },
            maxLines = 1,
        )
        Text(
            when (season.state) {
                EpisodeGuide.State.InChat -> season.total?.let { s.detailInChatCount(season.inChat, it) } ?: s.seriesEpisodesCount(season.inChat)
                EpisodeGuide.State.Missing -> if (searched) s.detailNotInChat else season.total?.let { s.seriesEpisodesCount(it) }.orEmpty()
                EpisodeGuide.State.Upcoming -> season.airDate?.let { s.detailAirsOn(day(it, s)) } ?: s.detailUpcoming
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (focused) Tone.onFocusFill.copy(alpha = 0.85f) else Tone.muted,
            maxLines = 1,
        )
    }
}

/**
 * One episode: its picture, code and name, length, and where it stands. In the chat it opens that
 * episode's page; missing or upcoming it is faint, takes no focus and does nothing.
 */
@Composable
private fun GuideRow(
    episode: EpisodeGuide.Episode,
    current: Boolean,
    tv: Boolean,
    onOpen: (() -> Unit)?,
    watch: SeriesWatch,
    searched: Boolean,
) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val inChat = episode.inChat
    val point = inChat?.let(watch::pointOf)
    val finished = inChat != null && watch.finishedEpisode(inChat)
    // A card, as the show page's episodes are: the surface and a hairline at rest, the focus fill
    // under the remote, the accent's tint for the episode this page is about.
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (inChat != null) 1f else 0.45f)
            .clip(shape)
            .background(
                when {
                    focused -> Tone.focusFill
                    current -> Tone.accent.copy(alpha = 0.12f)
                    else -> Tone.surface
                },
            )
            .border(1.dp, if (current && !focused) Tone.accent.copy(alpha = 0.5f) else if (focused) Color.Transparent else Tone.buttonEdge, shape)
            .focusRing(focused, shape)
            .then(
                if (onOpen != null) {
                    Modifier.tvPressScale(interactions).clickable(
                        interactionSource = interactions,
                        indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                        role = Role.Button,
                        onClick = onOpen,
                    )
                } else {
                    Modifier
                },
            )
            .padding(if (tv) 10.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(if (tv) 200.dp else 128.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(Corner.Small))
                .background(Tone.surfaceHigh),
        ) {
            // The episode's own still from the show's season listing, else the episode file's own
            // match, which is the same show and episode. Never the show's backdrop: a column of one
            // picture tells the episodes apart less than Telegram's frames, which stay underneath.
            // An 18+ episode in the chat is its blurred minithumbnail until revealed (LG7), the still included.
            val hidden = inChat?.item?.let { com.tmplayer.ui.components.SensitiveGate.hidden(it) } == true
            if (hidden && inChat != null) {
                com.tmplayer.ui.components.SensitiveCover(inChat.item.miniThumbnail, Modifier.fillMaxSize())
            } else {
                if (inChat != null) MediaArt(inChat.item.miniThumbnail, inChat.item.thumbnailFileId, Modifier.fillMaxSize(), cover = rememberCover(inChat.item), compactCover = true, showCoverTitle = false)
                val own = inChat?.takeIf { episode.meta?.stillUrl == null }?.let { rememberMeta(it.item) }
                EpisodeStill(episode.meta?.stillUrl ?: own?.episode?.stillUrl, Modifier.fillMaxSize())
            }
            val fraction = if (finished) 1f else point?.fraction ?: 0f
            if (fraction > 0f) {
                Box(Modifier.matchParentSize().background(Scrims.tileFoot))
                ProgressLine(fraction, Modifier.align(Alignment.BottomCenter), inset = 6.dp)
            }
            if (finished) WatchedBadge(Modifier.align(Alignment.TopEnd).padding(TileBadgeInset))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val ink = if (focused) Tone.onFocusFill else Tone.text
            Text(
                listOfNotNull(episode.code, episode.meta?.name?.takeIf { it.isNotBlank() }).joinToString("  "),
                style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val length = (episode.meta?.runtimeMin?.let { it * 60L } ?: inChat?.item?.durationSec?.takeIf { it > 0 }?.toLong())
                ?.let { s.formatter.duration(it) }
            val airs = episode.meta?.airDate?.takeIf { episode.state == EpisodeGuide.State.Upcoming }?.let { s.detailAirsOn(day(it, s)) }
            val line = listOfNotNull(length, airs).joinToString("  ·  ")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (episode.state) {
                    EpisodeGuide.State.InChat -> Unit
                    EpisodeGuide.State.Missing -> if (searched) StateBadge(s.detailMissingBadge, Tone.caution)
                    EpisodeGuide.State.Upcoming -> StateBadge(s.detailUpcoming, Tone.muted)
                }
                if (line.isNotEmpty()) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (focused) Tone.onFocusFill.copy(alpha = 0.85f) else Tone.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A small pill naming why a row cannot be played: missing from the chat, or not aired yet. */
@Composable
private fun StateBadge(label: String, tint: Color) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = tint,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(Corner.Small))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** The caution line that asks the chat's admin to post missing episodes: every build but Google Play, which says nothing of them. */
internal fun showsMissingAsk(missing: Int): Boolean = missing > 0 && !PlayPolicy.storeBuild

/**
 * Over a show not yet known whole: looking while the search runs, and where the chat could not be
 * searched that, with Try again. A search stopped at its page budget says nothing. [whole] null is
 * a page that only knows the show is not whole yet.
 */
@Composable
internal fun MoreEpisodesLine(whole: WholeSeries.Whole?, onCheckAgain: () -> Unit) {
    val s = LocalStrings.current
    if (whole?.failed == true) {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.detailMoreUnknown, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            com.tmplayer.ui.components.PressOutlinedButton(onClick = onCheckAgain) { Text(s.commonTryAgain) }
        }
    } else if (whole == null || whole.reading) {
        Text(s.detailLookingForMore, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
    }
}
