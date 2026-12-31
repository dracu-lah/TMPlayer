package com.tmplayer.ui.online

import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.isSpecified
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.alpha
import com.tmplayer.ui.components.BlurredPicture
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.tmplayer.online.askedByViewer
import com.tmplayer.online.MetaImageSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Thumbnails
import com.tmplayer.i18n.Translator
import com.tmplayer.online.EpisodeNumbering
import com.tmplayer.online.MetaEpisode
import com.tmplayer.online.MetaSeason
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult
import com.tmplayer.online.MetaWords
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.MetaProvider
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.layout
import com.tmplayer.ui.browse.neverShrink
import com.tmplayer.ui.components.onScreen
import com.tmplayer.ui.components.rememberOnScreen
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/*
 * Posters and overviews in Compose, shared by the phone, the television and the desktop. Every
 * piece here draws nothing at all while lookups are off, before an answer arrives, or when nothing
 * matched, so whatever it stands in front of (the video's own thumbnail, the caption) is what
 * shows in all of those cases.
 */

/**
 * True where a video tile may trade its thumbnail for the show's or film's picture: Home's rows.
 * A chat's own grid keeps the frames, since a season of episodes all wearing one backdrop could
 * not be told apart.
 */
val LocalOnlineArt = compositionLocalOf { false }

/**
 * What the providers say about the video named [fileName], or null. [showOnly] asks for the show
 * alone, which is what a tile needs, and shares one lookup between all of a show's episodes.
 */
@Composable
fun rememberMeta(fileName: String, caption: String?, showOnly: Boolean = false): MetaInfo? {
    val found = rememberLookup(fileName, caption, showOnly).value ?: return null
    // Only an answer the name backs with a year or an episode code: with no file to measure,
    // the runtime cannot vouch for it here (see [rememberMatched]).
    val name = remember(fileName, caption) { com.tmplayer.data.MediaName.parse(fileName, caption) }
    return found.takeIf { com.tmplayer.online.MetaConfidence.basis(name, it) != null }
}

/**
 * What the providers say about [item], with what backs it ([com.tmplayer.online.MatchBasis]), or
 * null: lookups off, nothing found, a match nothing but the title backs ([OnlineMetadata.matched]),
 * or one the viewer turned down ("Wrong match"). A title the viewer gave the video is what is
 * looked up.
 */
@Composable
fun rememberMatched(item: MediaItem, showOnly: Boolean = false): com.tmplayer.online.MatchedMeta? =
    rememberMatchedState(item, showOnly).value

/**
 * [rememberMatched], with whether its answer is in: a title page holds its places for what is
 * still on its way ([MetaState.settled] false) and leaves out what is known not to come.
 */
@Composable
fun rememberMatchedState(item: MediaItem, showOnly: Boolean = false): MetaState<com.tmplayer.online.MatchedMeta> {
    // This video's own correction only: a rename of another video does not recompose this tile.
    val correction = com.tmplayer.ui.components.rememberCorrection(item.id)
    val renamed = correction?.title
    val lookup = rememberLookup(
        renamed ?: item.nameForParsing,
        if (renamed != null) null else item.caption,
        showOnly,
        // The item's own question, read once per video and mostly already read off the main
        // thread by Home's rows: asked afresh per tile as a TV row scrolled, it held the main thread.
        known = if (renamed == null) item.metaQuery else null,
        // The title the viewer picked ("Choose the right poster"), asked for by its id.
        pick = correction?.pick,
    )
    val found = lookup.value
    val name = remember(item, renamed) { com.tmplayer.data.SeriesShelf.episodeOf(item, onlyThis(item, correction)) }
    // A verdict on the runtime reached before counts too, so a tile seen before is matched on its
    // first frame rather than drawing its own thumbnail and fading the poster in again.
    // Worked out once per answer and name, not on every recomposition of the tile: both checks
    // compare titles and build a key, which a TV row paid again for each tile on each pass.
    val online = OnlineMetadata.current
    val quick = remember(found, name, item.durationSec, online) { found?.let { info -> online?.peekMatched(item, name, info) } }
    // Whether the runtime still has to be asked about before there is a verdict either way.
    val asks = remember(quick, found, name, item.durationSec) {
        quick == null && found != null && com.tmplayer.online.MetaConfidence.needsRuntime(name, found, item.durationSec)
    }
    val matched by produceState(Verdict(quick, found, !asks), found, name, item.durationSec) {
        // produceState keeps its value across new keys: an answer that arrived after the first
        // frame (always so on the web) would otherwise never be taken.
        value = Verdict(quick, found, !asks)
        if (asks && found != null) {
            value = Verdict(withContext(Dispatchers.IO) { OnlineMetadata.current?.matched(item, name, found) }, found, true)
        }
    }
    // A verdict for an earlier answer than the one in hand is not one yet.
    val current = matched.takeIf { it.of == found }
    val settled = lookup.settled && current?.done == true
    // The index keeps the matched title's genres, for the Genre chip, and its release days.
    val wrong = correction?.wrongMatch == true
    val picked = correction?.pick != null
    val genreSource = current?.matched?.info?.takeIf { !wrong }
    LaunchedEffect(item.id, genreSource, wrong, picked) {
        withContext(Dispatchers.Default) {
            // "Wrong match": the genres and days that title brought go with it.
            if (wrong) {
                val at = (com.tmplayer.platform.nowMillis() / 1000).toInt()
                com.tmplayer.data.LibraryIndex.setGenres(mapOf(item.id to 0L), at)
                com.tmplayer.data.LibraryIndex.setReleased(item.id, null, null, at, replaces = true)
            } else if (genreSource != null) online?.noteGenres(item, genreSource, replaces = picked)
        }
    }
    if (correction?.wrongMatch == true) return MetaState(null, lookup.settled)
    return MetaState(current?.matched?.takeIf { it.info == found }, settled)
}

/** [correction] as the one entry of a corrections map, for what reads [item]'s alone. */
private fun onlyThis(item: MediaItem, correction: com.tmplayer.data.VideoCorrection?): Map<String, com.tmplayer.data.VideoCorrection> =
    if (correction == null) emptyMap() else mapOf(item.id to correction)

/** [rememberMatchedState]'s verdict, the answer it is for, and whether it is final. */
private class Verdict(val matched: com.tmplayer.online.MatchedMeta?, val of: MetaInfo?, val done: Boolean)

/**
 * What a lookup has given so far, and whether that is all: [settled] is false while more may still
 * come (the answer is on its way), true once it is in, nothing included (lookups off, no match).
 */
@androidx.compose.runtime.Immutable
class MetaState<out T>(val value: T?, val settled: Boolean) {
    /** Still on its way: nothing yet, and more may come. */
    val pending: Boolean get() = value == null && !settled
}

/** The provider's answer for a name, before anything checks that it is the right one. */
@Composable
private fun rememberLookup(
    fileName: String,
    caption: String?,
    showOnly: Boolean,
    known: MetaQuery? = null,
    pick: com.tmplayer.data.PosterPick? = null,
): MetaState<MetaInfo> {
    val online = OnlineMetadata.current ?: return MetaState(null, true)
    // The screen's own collectors where it provides them ([com.tmplayer.ui.components.LocalTileShared]).
    val settings by com.tmplayer.ui.components.rememberMetaSettings(online)
    if (!settings.enabled) return MetaState(null, true)
    val language by com.tmplayer.ui.components.rememberLanguage()
    val query = remember(fileName, caption, showOnly, pick) {
        val base = known ?: MetaQuery.of(fileName, caption)
        (if (pick != null) pick.forcing(base, fileName) else base)?.let { if (showOnly) it.showOnly() else it }
    } ?: return MetaState(null, true)
    // Any answer in memory, "nothing matched" included, is a settled one.
    val peeked = remember(query, language.tag, settings) { online.peek(query) }
    val known = (peeked as? MetaResult.Found)?.info
    val found by produceState(MetaState(known, peeked != null), query, language.tag, settings.ownKey, settings.spanishTitles) {
        value = MetaState(known, peeked != null)
        if (peeked == null || peeked == MetaResult.Unavailable) askUntilKnown(online, query) { value = it }
    }
    return found
}

/**
 * Asks for [query] and, while the answer is unknown (a blocked or dropped network, a host skipped by
 * its breaker), marks layout as settled with `null` at once and asks again on each
 * [OnlineMetadata.epoch]: a new network, or the host answering again (2026-12-07). Only as long as
 * the tile that asks is on screen; an answer, "nothing matched" included, ends it.
 */
internal suspend fun askUntilKnown(online: OnlineMetadata, query: MetaQuery, answer: (MetaState<MetaInfo>) -> Unit) {
    online.epoch.untilKnown(
        ask = { withContext(Dispatchers.IO) { runCatchingCancellable { online.lookup(query) }.getOrNull() } },
        unknown = { it == null || it == MetaResult.Unavailable },
        answer = { got ->
            val info = (got as? MetaResult.Found)?.info
            answer(MetaState(info, true))
        },
    )
}

/**
 * [rememberMeta] for a Telegram video, with whether its answer is in; see [rememberMatchedState].
 */
@Composable
fun rememberMetaState(item: MediaItem, showOnly: Boolean = false): MetaState<MetaInfo> {
    val matched = rememberMatchedState(item, showOnly)
    return MetaState(matched.value?.info, matched.settled)
}

/**
 * Whether [meta]'s title logo is known and decoded (or known not to exist), so a title page's
 * first frame can draw it in place rather than the name first. Fetches and decodes it as
 * [TitleArt] would ([prefetchTitleLogo]); true at once while lookups are off, without a match, or
 * once [metaSettled] says no match is coming.
 */
@Composable
fun rememberTitleLogoReady(meta: MetaInfo?, metaSettled: Boolean): Boolean {
    val online = OnlineMetadata.current ?: return true
    val enabled = online.settings.collectAsState().value.enabled
    if (!enabled) return true
    if (meta == null) return metaSettled
    val known = remember(meta) { logoInMemory(online, meta) }
    val ready by produceState(known, meta) {
        if (value) return@produceState
        val _ = runCatchingCancellable { prefetchTitleLogo(meta) }.logFailure("Meta", "prefetchTitleLogo")
        value = true
    }
    return ready
}

/** Whether [meta]'s logo answer is in memory and, if it has one, decoded with its tone known. */
private fun logoInMemory(online: OnlineMetadata, meta: MetaInfo): Boolean {
    val answer = online.peekLogo(meta) ?: return false
    val url = answer.url ?: return true
    return Thumbnails.peekOnline(url, LOGO_PIXELS)?.let { LogoTone.known(url, it) } != null
}

/**
 * The show [series] is, with whether the answer is in: its cover's own name first (the viewer's
 * corrections count there), and when that settles with nothing, what [com.tmplayer.data.SeriesShelf.asks]
 * names in turn (the group's standing title, then up to three other spellings of its members),
 * one after another, stopping at the first the name backs ([com.tmplayer.online.MetaConfidence.basis]).
 * A cover named "Indias Got Latent S02E09" no longer leaves a show of "India's Got Latent S02E10" bare.
 */
@Composable
fun rememberSeriesMetaState(series: com.tmplayer.data.Series): MetaState<MetaInfo> {
    // A fix made on any episode's file counts, not only the cover's (newest correction wins).
    val corrections by com.tmplayer.ui.components.rememberCorrections()
    val carrier = remember(series, corrections) { com.tmplayer.data.VideoCorrections.matchCarrier(series, corrections) }
    val own = rememberMetaState(carrier ?: series.cover, showOnly = true)
    var step by remember(series.key, series.cover.id) { mutableIntStateOf(0) }
    val needed = own.value == null && own.settled
    // Worked out only once the cover's own name has come back empty: most shows never need it.
    val asks = remember(series, needed) { if (needed) com.tmplayer.data.SeriesShelf.asks(series) else emptyList() }
    val ask = asks.getOrNull(step) ?: return own
    val lookup = rememberLookup(ask.name, ask.caption, showOnly = true)
    val name = remember(ask) { com.tmplayer.data.MediaName.parse(ask.name, ask.caption) }
    val found = lookup.value?.takeIf { com.tmplayer.online.MetaConfidence.basis(name, it) != null }
    LaunchedEffect(step, lookup.settled, found) {
        if (found == null && lookup.settled && step < asks.lastIndex) step++
    }
    return MetaState(found, lookup.settled && (found != null || step >= asks.lastIndex))
}

/**
 * The match for a Home carousel page, with whether its answer is in: a whole show goes through
 * [rememberSeriesMetaState] so alternate member spellings are tried too; a film or lone episode
 * goes through [rememberMetaState].
 */
@Composable
fun rememberFeaturedMetaState(pick: com.tmplayer.data.FeaturedPick): MetaState<MetaInfo> {
    val series = pick.series
    return if (series != null) rememberSeriesMetaState(series) else rememberMetaState(pick.item, showOnly = pick.isShow)
}

/**
 * [rememberMeta] for a Telegram video: its file name (or the title the viewer gave it), and its
 * caption, gated as [rememberMatched] gates it.
 */
@Composable
fun rememberMeta(item: MediaItem, showOnly: Boolean = false): MetaInfo? =
    rememberMatched(item, showOnly)?.info

/**
 * The provider's episode list for [season] of the show [meta], for the names in a series list:
 * null while lookups are off, for a film, before the answer arrives, or when nobody could be
 * asked. Shares [OnlineMetadata.season]'s memory and cache with the detail page's episode guide.
 */
@Composable
fun rememberSeasonEpisodes(
    meta: MetaInfo?,
    season: Int,
    /**
     * The numbers the chat holds for [season] and the provider's season sizes: where the chat
     * counts straight through ("S02E13" for the provider's second season's first), the names come
     * from the provider's seasons under the chat's own numbers ([EpisodeNumbering], issue 31).
     * Left out, the provider's list for [season] is answered as it is.
     */
    held: Set<Int> = emptySet(),
    layout: List<MetaSeason> = emptyList(),
    /** Whether the chat follows TMDB's season split ([EpisodeGuide.numbering]); false asks for TMDB's own seasons. */
    split: Boolean = true,
): List<MetaEpisode>? {
    val online = OnlineMetadata.current ?: return null
    if (meta == null || meta.kind != MetaKind.Show) return null
    val straight = remember(season, held, layout) { EpisodeNumbering.counted(season, held, layout) }
    if (!straight) {
        val listed by produceState(online.peekSeason(meta, season, split), meta, season, split) {
            // Asked again for each season: the value held from the last one is another season's list.
            value = online.peekSeason(meta, season, split) ?: withContext(Dispatchers.IO) { askedByViewer { online.season(meta, season, split) } }
        }
        return listed
    }
    // Counted straight through: the provider's seasons the numbers fall in (a few at most), put under the chat's numbers.
    val placed by produceState<List<MetaEpisode>?>(null, meta, season, held, layout, split) {
        val seasons = EpisodeNumbering.seasonsFor(season, held, layout)
        val lists = HashMap<Int, List<MetaEpisode>>()
        for (n in seasons) {
            val list = online.peekSeason(meta, n, split) ?: withContext(Dispatchers.IO) { askedByViewer { online.season(meta, n, split) } } ?: continue
            lists[n] = list
            // Each season's names show as soon as it is in, not after the last.
            value = EpisodeNumbering.rekey(season, held, layout, lists)
        }
        if (lists.isEmpty()) value = null
    }
    return placed
}

/**
 * The picture at [url], once it is on the disk and decoded; nothing until then.
 *
 * At the size it is drawn: its width in pixels on the screen (the interface size and the screen's
 * density both in it) picks the provider's copy where the platform can use a larger one
 * ([Thumbnails.sharp], the desktop), so a poster in a wide window is not a small copy stretched.
 * A copy already decoded stays up while a larger one is fetched, so a resize never blanks it.
 */
@Composable
fun MetaPicture(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    maxWidth: Int = 480,
    contentDescription: String? = null,
    /** Told once the picture is fully drawn, so a caller may stop drawing what stands under it. */
    onShown: (() -> Unit)? = null,
    /** Told when the picture could not be had, so a caller holding something back for it may show that. */
    onFailed: (() -> Unit)? = null,
) {
    if (url == null) return
    // A picture the viewer chose from their own device: on this device already, no lookup, no network.
    if (com.tmplayer.data.CustomPoster.isCustom(url)) {
        OwnPicture(url, modifier, contentScale, alignment, maxWidth, contentDescription, onShown, onFailed)
        return
    }
    val online = OnlineMetadata.current ?: return
    val screen = rememberOnScreen()
    var drawn by remember { mutableIntStateOf(0) }
    // Android samples every picture to [maxWidth] whatever it is drawn at, so only the desktop measures.
    val wanted = if (com.tmplayer.data.decodesFullSize) maxOf(maxWidth, drawn) else maxWidth
    var bitmap by remember(url) { mutableStateOf(Thumbnails.peekSharp(url, wanted, maxWidth)) }
    // TMDB's small copy, blurred, while the sharp one comes: the picture is there in one short
    // round trip and comes into focus rather than popping in late (user, 2026-10-21).
    // Not on a television, where the second download and decode per poster held back the rest.
    val tinyUrl = remember(url) { if (com.tmplayer.ui.theme.Motion.television) null else MetaImageSize.tiny(url) }
    var tiny by remember(url) { mutableStateOf(if (bitmap == null && tinyUrl != null) Thumbnails.peekOnline(tinyUrl, TINY_PICTURE_WIDTH) else null) }
    // Already decoded when the tile was composed: shown sharp at once, no fade.
    val reveal = remember(url) { Animatable(if (bitmap != null) 1f else 0f) }
    // No fades on a television, where speed comes before looks.
    val still = com.tmplayer.ui.theme.Motion.television || com.tmplayer.ui.theme.rememberMotion() == com.tmplayer.data.Effects.Off
    LaunchedEffect(url, wanted) {
        withContext(screen.turn) {
            val have = bitmap
            // Against the width it would be decoded at: on a television (or under Lighter pictures)
            // that is three fifths of [wanted], so comparing with [wanted] itself sent every cached
            // poster back through the loader each time its tile was composed.
            if (have != null && have.width >= Thumbnails.lighter(wanted)) return@withContext
            val started = System.nanoTime()
            var seen = online.epoch.value.value
            coroutineScope {
                val early = if (have == null && tiny == null && tinyUrl != null) {
                    launch {
                        // Only for a card being looked at: ahead of the screen the sharp copy alone is
                        // asked. And not through our server, where it counts against the allowance twice.
                        screen.shown.first { it }
                        if (online.picturesRouted()) return@launch
                        // Not when the sharp copy is on the disk: it decodes before the small one could land.
                        val onDisk = withContext(Dispatchers.IO) {
                            online.hasImage(url) || online.hasImage(MetaImageSize.atLeast(url, Thumbnails.lighter(wanted)))
                        }
                        if (onDisk) return@launch
                        Thumbnails.online(tinyUrl, TINY_PICTURE_WIDTH) { online.image(tinyUrl) }?.let {
                            if (bitmap == null) tiny = it
                            PicturePerf.note("poster small", started)
                        }
                    }
                } else {
                    null
                }
                val sharp = Thumbnails.sharp(url, wanted, maxWidth) { online.image(it) }
                sharp?.let {
                    early?.cancel()
                    bitmap = it
                    if (have == null) PicturePerf.note(if (tiny != null) "poster sharp after small" else "poster sharp", started)
                }
                if (sharp == null && !screen.shown.value) early?.cancel()
                if (sharp == null && bitmap == null) onFailed?.invoke()
            }
            // A picture that could not be had is asked for again on each new network or when its host
            // answers again ([OnlineMetadata.epoch]), while this picture is on screen (2026-12-07).
            while (bitmap == null) {
                online.epoch.after(seen)
                seen = online.epoch.value.value
                Thumbnails.sharp(url, wanted, maxWidth) { online.image(it) }?.let { bitmap = it }
            }
        }
    }
    // The small copy fades in over what stands under it (the video's own picture) rather than
    // popping in; one already there when the tile was composed is drawn at once.
    val tinyIn = remember(url) { Animatable(if (tiny != null) 1f else 0f) }
    LaunchedEffect(tiny != null) {
        if (tiny == null || tinyIn.value >= 1f) return@LaunchedEffect
        if (still) tinyIn.snapTo(1f) else tinyIn.animateTo(1f, com.tmplayer.ui.theme.Motion.enter(com.tmplayer.ui.theme.Motion.Role.FadeLarge, com.tmplayer.data.Effects.Full))
    }
    val shown = bitmap
    LaunchedEffect(shown != null) {
        if (shown == null || reveal.value >= 1f) return@LaunchedEffect
        if (still) reveal.snapTo(1f) else reveal.animateTo(1f, com.tmplayer.ui.theme.Motion.enter(com.tmplayer.ui.theme.Motion.Role.FadeLarge, com.tmplayer.data.Effects.Full))
    }
    // The animations are read where they are drawn, so a fade redraws the poster rather than
    // composing it again every frame; only its end is read here, once.
    val revealed by remember(url) { derivedStateOf { reveal.value >= 1f } }
    if (onShown != null) {
        LaunchedEffect(url, revealed, shown != null) { if (revealed && shown != null) onShown() }
    }
    Box(modifier.onScreen(screen).onSizeChanged { drawn = it.width }) {
        val small = tiny
        if (small != null && !revealed && !com.tmplayer.ui.theme.Frost.softPictures) {
            // "Reduce blur": the same small copy as it is, until the sharp one is in.
            Image(
                small,
                contentDescription = null,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = tinyIn.value },
                contentScale = ContentScale.Crop,
                alignment = alignment,
            )
        } else if (small != null && !revealed) {
            // Always cropped: no caller asks a picture of a provider to be drawn any other way.
            BlurredPicture(
                small,
                TINY_BLUR,
                Modifier.matchParentSize().graphicsLayer { alpha = tinyIn.value },
                alignment = alignment as? androidx.compose.ui.BiasAlignment ?: androidx.compose.ui.BiasAlignment(0f, 0f),
            )
        }
        if (shown != null) {
            // The sharp copy fades in over the blurred small one, which reads as coming into
            // focus. An eased blur on the sharp copy as well made a new blur per poster per frame.
            Image(
                shown,
                contentDescription = contentDescription,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = reveal.value },
                contentScale = contentScale,
                alignment = alignment,
                filterQuality = Thumbnails.drawFilter,
            )
        }
    }
}

/**
 * The viewer's own picture at [url] ([com.tmplayer.data.CustomPosters]): read from the app's folder
 * and decoded through the same bitmap cache and widths as an online poster, so a long list holds no
 * more pictures in memory than it did. Nothing is drawn until it is decoded; [onFailed] when the file
 * is gone or cannot be read, so the caller's fallback (the thumbnail) shows.
 */
@Composable
private fun OwnPicture(
    url: String,
    modifier: Modifier,
    contentScale: ContentScale,
    alignment: Alignment,
    maxWidth: Int,
    contentDescription: String?,
    onShown: (() -> Unit)?,
    onFailed: (() -> Unit)?,
) {
    var bitmap by remember(url) { mutableStateOf(Thumbnails.peekOnline(url, maxWidth)) }
    LaunchedEffect(url) {
        if (bitmap != null) return@LaunchedEffect
        val decoded = Thumbnails.online(url, maxWidth) { com.tmplayer.data.CustomPosters.fileOf(url) }
        bitmap = decoded
        if (decoded == null) onFailed?.invoke()
    }
    val shown = bitmap
    LaunchedEffect(url, shown != null) { if (shown != null) onShown?.invoke() }
    if (shown != null) {
        Image(
            shown,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            alignment = alignment,
            filterQuality = Thumbnails.drawFilter,
        )
    }
}

/** The blur on a small copy standing in for the sharp one. Android draws it from API 31; earlier the stretched copy is soft on its own. */
private val TINY_BLUR = 12.dp

/** How wide TMDB's small copies are decoded: `w92` whole, a `w300` still halved. */
private const val TINY_PICTURE_WIDTH = 160

/** How long the small copy takes to fade in over the video's own picture. */


/** The first few pictures' timings, for a device pass to read in the log; past that they would only be noise. */
private object PicturePerf {
    private val left = java.util.concurrent.atomic.AtomicInteger(16)

    fun note(what: String, since: Long) {
        if (left.getAndDecrement() > 0) com.tmplayer.data.PerfLog.mark(what, since)
    }
}

/**
 * A video tile's picture: the provider's wide picture for it once it arrives, over [content] (the
 * video's own thumbnail, or its generated cover), which stands until then and wherever the
 * provider has none. Never the poster: every tile is 16:9, and a 2:3 poster cropped into one is a
 * band across its middle.
 *
 * Which picture depends on where the tile is. On Home ([LocalOnlineArt]) it is the show's or the
 * film's backdrop. In a chat's own grid a film wears its backdrop and an episode its own still from
 * the season's list ([rememberSeasonEpisodes], one call a season, kept with the answers), so a
 * season of episodes can still be told apart; an episode the provider has no still for keeps its
 * frame rather than the show's one backdrop on every tile.
 */
@Composable
fun OnlineArt(item: MediaItem, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val home = LocalOnlineArt.current
    val meta = rememberMeta(item, showOnly = true)
    // The episode's number only matters off Home, where an episode wears its own still; Home's
    // tiles skip the parse (and the extra correction reader) altogether. [home] is fixed for a
    // screen, so the branch never changes under a tile.
    val name = if (home) null else {
        val correction = com.tmplayer.ui.components.rememberCorrection(item.id)
        remember(item, correction) { com.tmplayer.data.SeriesShelf.episodeOf(item, onlyThis(item, correction)) }
    }
    val number = name?.episode
    val season = name?.season ?: 1
    val listed = if (!home && number != null) rememberSeasonEpisodes(meta, season) else null
    val url = when {
        meta == null -> null
        home -> meta.wideUrl
        meta.kind == MetaKind.Show -> number?.let { com.tmplayer.online.EpisodeNames.listed(season, it, listed)?.stillUrl }
        else -> meta.backdropUrl
    }
    // On a television the video's own picture is dropped once the online one is fully drawn over
    // it: an opaque picture covers it, and every tile drawing (and keeping decoded) both was the
    // cost of two pictures for the look of one. Already known when the online one is in memory.
    val tv = com.tmplayer.ui.theme.Motion.television
    var covered by remember(url) {
        mutableStateOf(tv && url != null && Thumbnails.peekSharp(url, ONLINE_ART_WIDTH, ONLINE_ART_WIDTH) != null)
    }
    Box(modifier) {
        if (!covered) content()
        MetaPicture(url, Modifier.fillMaxSize(), maxWidth = ONLINE_ART_WIDTH, onShown = if (tv) ({ covered = true }) else null)
    }
}

/** The decode width of a tile's online picture: [MetaPicture]'s own default. */
private const val ONLINE_ART_WIDTH = 480

/** "From TMDB" (or TVmaze, with its licence) under the words it credits. */
@Composable
fun MetaCredit(info: MetaInfo, modifier: Modifier = Modifier) {
    // The source's logo beside the words (HX93). The tile is decoration, so the credit is read once.
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        com.tmplayer.ui.components.ServiceBadge(
            when (info.provider) {
                MetaProvider.Tmdb -> com.tmplayer.ui.components.Service.Tmdb
                MetaProvider.TvMaze -> com.tmplayer.ui.components.Service.TvMaze
                MetaProvider.AniList -> com.tmplayer.ui.components.Service.AniList
            },
            modifier = Modifier.padding(end = 8.dp),
            size = com.tmplayer.ui.components.ServiceBadgeSize.Line,
        )
        Text(
            MetaWords.credit(info.provider),
            style = MaterialTheme.typography.labelSmall,
            color = Tone.muted,
        )
    }
}

/**
 * A film's or show's name for the Home carousel: its title logo from TMDB where it has one (the
 * name drawn as a picture on a clear ground, [OnlineMetadata.logo]), else [text], the name set in
 * type. The logo is what is waited for: while it may still come the place is held, the name laid
 * out but not drawn and a logo shaped placeholder over it, so nothing jumps, and the logo fades in
 * there. The name is shown only once it is clear there is no logo (lookups off, no match, TMDB has
 * none, it could not be had or decoded) or after [LOGO_WAIT_MS]; a logo arriving later still takes
 * over from it. With lookups off or no match known, the name is there on the first frame and no
 * placeholder is ever drawn. A logo already known and
 * decoded (the carousel fetches its pages' logos ahead, [PrefetchTitleLogos]) is there on the
 * first frame. The picture is never the only way to the name: the carousel page carries the title
 * as its description, so a screen reader still says it.
 *
 * @param maxWidth the widest the logo may be; it keeps its own shape inside [maxWidth] by
 *   [maxHeight], set at the start (or the centre, by [alignment]) of that box.
 * @param settled true once it is known whether [meta] is all there will be: with no match then,
 *   the name is set at once rather than its place held for a logo that cannot come.
 * @param name the name to set as a [com.tmplayer.ui.components.TitleMark] when there is no [text] slot;
 *   [meta]'s title when unset. [markBox] sizes the mark.
 * @param waitMs how long the name's place is held for a logo still on its way: the ceiling after
 *   which the name is set in type whatever is still coming.
 * @param skeletonHeight the placeholder's height where the caller's slot is already as tall as
 *   the logo (a title page's [com.tmplayer.ui.browse.TitleSlot]); unset, it takes the name's own
 *   height, so a carousel page never grows while it waits.
 */
@Composable
fun TitleArt(
    meta: MetaInfo?,
    maxWidth: androidx.compose.ui.unit.Dp,
    maxHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomStart,
    settled: Boolean = false,
    waitMs: Long = LOGO_WAIT_MS,
    skeletonHeight: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    name: String? = null,
    markBox: com.tmplayer.ui.components.MarkBox = com.tmplayer.ui.components.MarkBox.Detail,
    maxLines: Int = com.tmplayer.ui.components.TitleMarkRules.MAX_LINES,
    text: (@Composable () -> Unit)? = null,
) {
    val online = OnlineMetadata.current
    val enabled = online?.settings?.collectAsState()?.value?.enabled == true
    val reserveBox = !skeletonHeight.isSpecified && online != null && enabled
    val minBoxHeight = if (reserveBox) maxHeight else androidx.compose.ui.unit.Dp.Unspecified
    val fallbackTitle = name ?: meta?.title.orEmpty()
    // Where the caller sets the name itself, its slot; otherwise the name as a TitleMark, in the same
    // box the logo would take, so the place does not move.
    val rawNameSlot: @Composable () -> Unit = text ?: {
        if (com.tmplayer.ui.components.TitleMarkRules.markable(fallbackTitle)) {
            com.tmplayer.ui.components.TitleMark(fallbackTitle, markBox, maxWidth = maxWidth, alignment = alignment, maxLines = maxLines)
        } else if (fallbackTitle.isNotBlank()) {
            Text(
                fallbackTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = Tone.text,
                maxLines = maxLines.coerceAtLeast(1),
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = if (alignment == Alignment.BottomCenter || alignment == Alignment.Center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
            )
        }
    }
    val nameSlot: @Composable () -> Unit = {
        if (text != null && !minBoxHeight.isSpecified) {
            rawNameSlot()
        } else {
            Box(
                Modifier.fillMaxWidth().then(if (minBoxHeight.isSpecified) Modifier.heightIn(min = minBoxHeight) else Modifier),
                contentAlignment = alignment,
            ) {
                rawNameSlot()
            }
        }
    }
    var answer by remember(meta, enabled) {
        mutableStateOf(if (meta != null && online != null && enabled) online.peekLogo(meta) else null)
    }
    LaunchedEffect(meta, enabled) {
        if (answer != null || meta == null || online == null || !enabled) return@LaunchedEffect
        answer = settledLogo(online, meta)
    }
    val url = answer?.url
    var logo by remember(url) { mutableStateOf(url?.let { Thumbnails.peekOnline(it, LOGO_PIXELS, full = true) }) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        if (url == null || logo != null || online == null) return@LaunchedEffect
        val decoded = retried { Thumbnails.online(url, LOGO_PIXELS, alpha = true, full = true) { online.image(url) } }
        if (decoded == null) failed = true else logo = decoded
    }
    val shown = logo
    // Logos are drawn for dark grounds, white or near white as a rule, while Wikimedia Commons and
    // some TMDB uploads are black or navy ink on a clear ground: one that would not read on this
    // page ([LogoScan.reads]) is set in the page's ink, its shape kept, and transparent PNG
    // margins are trimmed in the same pixel scan. Kept per logo for frame-1 reuse.
    var scan by remember(url, shown) { mutableStateOf(if (url != null && shown != null) LogoTone.known(url, shown) else null) }
    LaunchedEffect(url, shown) {
        if (url == null || shown == null || scan != null) return@LaunchedEffect
        scan = withContext(Dispatchers.Default) { LogoTone.of(url, shown) }
    }
    // How long the place is held for a logo still on its way, per title; a match arriving later for
    // the same title keeps the elapsed wait so the placeholder never flashes back over the name.
    var waited by remember(name, waitMs) { mutableStateOf(waitMs <= 0L) }
    var lastMetaId by remember(name) { mutableStateOf(meta?.id) }
    if (meta != null && lastMetaId != null && meta.id != lastMetaId) {
        waited = waitMs <= 0L
    }
    if (meta != null) lastMetaId = meta.id
    LaunchedEffect(name, lastMetaId, waitMs) {
        if (waited) return@LaunchedEffect
        kotlinx.coroutines.delay(waitMs)
        waited = true
    }
    val verdict = scan
    val tint = logoTint(verdict)
    val noLogo = online == null || !enabled || failed || (answer != null && url == null) || (meta == null && settled)
    val step: Any = when {
        // Wait the sub-millisecond scan so neither white-on-light nor black-on-dark flashes untinted,
        // nor shifts aspect ratio when transparent margins are trimmed.
        shown != null && verdict != null -> RenderedLogo(shown, verdict)
        noLogo || waited -> TitleStep.Name
        else -> TitleStep.Held
    }
    val isBottom = alignment == Alignment.BottomStart || alignment == Alignment.BottomCenter || alignment == Alignment.BottomEnd
    val slotModifier = modifier.then(
        if (reserveBox) Modifier.fillMaxWidth().heightIn(min = maxHeight).neverShrink(bottom = isBottom, key = name) else Modifier,
    )
    androidx.compose.animation.Crossfade(targetState = step, animationSpec = com.tmplayer.ui.theme.Motion.enter(com.tmplayer.ui.theme.Motion.Role.FadeLarge, com.tmplayer.ui.theme.rememberMotion()), modifier = slotModifier, label = "titleArt") { picture ->
        when (picture) {
            is RenderedLogo -> LogoImage(picture.bitmap, tint, maxWidth, maxHeight, alignment, minHeight = minBoxHeight, scan = picture.scan)
            TitleStep.Name -> nameSlot()
            // The name laid out and not drawn, the place it would take, with a logo shaped
            // placeholder over it; nothing a screen reader reads twice.
            else -> {
                val heldMin = when {
                    skeletonHeight.isSpecified -> skeletonHeight
                    minBoxHeight.isSpecified -> minBoxHeight
                    else -> androidx.compose.ui.unit.Dp.Unspecified
                }
                Box(
                    Modifier.fillMaxWidth().then(if (heldMin.isSpecified) Modifier.heightIn(min = heldMin) else Modifier),
                    contentAlignment = alignment,
                ) {
                    Box(Modifier.alpha(0f).clearAndSetSemantics {}) { nameSlot() }
                    LogoSkeleton(maxWidth, alignment, Modifier.matchParentSize(), share = if (skeletonHeight.isSpecified) 0.86f else 0.62f)
                }
            }
        }
    }
}

/**
 * A logo's stand in: one soft block about as wide as a title logo, set where the logo will be, at
 * the slot's height (most logos are a wide line or two of lettering). Still on a television and
 * with reduced motion, as every [rememberShimmer] is; gone with the slot when it scrolls away.
 */
@Composable
private fun LogoSkeleton(maxWidth: androidx.compose.ui.unit.Dp, alignment: Alignment, modifier: Modifier, share: Float = 0.86f) {
    val shimmer = com.tmplayer.ui.components.rememberShimmer()
    Box(modifier, contentAlignment = alignment) {
        com.tmplayer.ui.components.SkeletonBox(
            shimmer,
            Modifier
                .testTag(LOGO_SKELETON_TAG)
                .fillMaxWidth(LOGO_SKELETON_SHARE)
                .widthIn(max = maxWidth * LOGO_SKELETON_SHARE)
                .fillMaxHeight(share),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(com.tmplayer.ui.theme.Corner.Medium),
        )
    }
}

/** A decoded title logo inside [maxWidth] by [maxHeight], transparent margins trimmed, at [alignment]. */
@Composable
private fun LogoImage(
    picture: ImageBitmap,
    tint: androidx.compose.ui.graphics.ColorFilter?,
    maxWidth: androidx.compose.ui.unit.Dp,
    maxHeight: androidx.compose.ui.unit.Dp,
    alignment: Alignment,
    minHeight: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    scan: LogoScan? = null,
) {
    val left = (scan?.left ?: 0).coerceIn(0, (picture.width - 1).coerceAtLeast(0))
    val top = (scan?.top ?: 0).coerceIn(0, (picture.height - 1).coerceAtLeast(0))
    val cropW = (scan?.width ?: picture.width).coerceIn(1, (picture.width - left).coerceAtLeast(1))
    val cropH = (scan?.height ?: picture.height).coerceIn(1, (picture.height - top).coerceAtLeast(1))
    val filter = Thumbnails.drawFilter
    val painter = remember(picture, left, top, cropW, cropH, filter) {
        InkPainter(picture, left, top, cropW, cropH, filter)
    }
    Box(
        Modifier.fillMaxWidth().then(if (minHeight.isSpecified) Modifier.heightIn(min = minHeight) else Modifier),
        contentAlignment = alignment,
    ) {
        // Not an Image, which clips: the glow round the ink is drawn past the box.
        Box(
            Modifier.logoSize(cropW, cropH, maxWidth, maxHeight)
                .paint(painter, contentScale = ContentScale.Fit, alignment = alignment, colorFilter = tint),
        )
    }
}

/** The page's ink for a logo that would not read on the page, null for one that keeps its colours. */
@Composable
internal fun logoTint(scan: LogoScan?): androidx.compose.ui.graphics.ColorFilter? {
    val ground = Tone.background.luminance()
    val ink = Tone.text
    return if (scan != null && !scan.reads(ground)) androidx.compose.ui.graphics.ColorFilter.tint(ink) else null
}

/**
 * How big a logo of [pictureW] by [pictureH] pixels is drawn in a box of [maxW] by [maxH] pixels:
 * every shape gets about the same area ([LOGO_AREA] of the box), so a square or two line logo is as
 * tall as the box and a long one is wide and low, and none is drawn over [LOGO_UPSCALE] times its own
 * pixels.
 */
internal fun logoDrawn(
    pictureW: Int,
    pictureH: Int,
    maxW: Int,
    maxH: Int,
    area: Float = LOGO_AREA * maxW * maxH,
): androidx.compose.ui.unit.IntSize {
    if (pictureW <= 0 || pictureH <= 0 || maxW <= 0 || maxH <= 0) return androidx.compose.ui.unit.IntSize.Zero
    val ratio = pictureW.toFloat() / pictureH
    var height = minOf(maxH.toFloat(), kotlin.math.sqrt(area / ratio))
    height = minOf(height, maxW / ratio, pictureW * LOGO_UPSCALE / ratio)
    return androidx.compose.ui.unit.IntSize(
        (height * ratio).roundToInt().coerceIn(1, maxW),
        height.roundToInt().coerceIn(1, maxH),
    )
}

/** [logoDrawn] as a modifier: the logo's own size inside [maxWidth] by [maxHeight] and the room given. */
internal fun Modifier.logoSize(pictureW: Int, pictureH: Int, maxWidth: androidx.compose.ui.unit.Dp, maxHeight: androidx.compose.ui.unit.Dp): Modifier =
    layout { measurable, constraints ->
        val size = logoDrawn(
            pictureW,
            pictureH,
            minOf(maxWidth.roundToPx(), constraints.maxWidth),
            minOf(maxHeight.roundToPx(), constraints.maxHeight),
        )
        val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(size.width, size.height))
        layout(size.width, size.height) { placeable.place(0, 0) }
    }

/** The share of its box a logo's area may fill. */
private const val LOGO_AREA = 0.7f

/** How far past its own pixels a logo may be drawn and still look sharp. */
private const val LOGO_UPSCALE = 1.5f

private data class RenderedLogo(val bitmap: ImageBitmap, val scan: LogoScan)

/**
 * A title logo already decoded, and whether it would not read on a light page ([bright]) or on a
 * dark one ([dark]), so it is set in the page's ink there.
 */
@androidx.compose.runtime.Immutable
class TitleLogo(val picture: ImageBitmap, val bright: Boolean, val dark: Boolean = false) {
    internal var scan: LogoScan? = null
        private set

    internal constructor(picture: ImageBitmap, scan: LogoScan) : this(picture, scan.bright, scan.dark) {
        this.scan = scan
    }
}

/**
 * [meta]'s title logo only if it is already decoded with its tone known, for a screen too short to
 * wait for one (the opening loader). Never fetches; null otherwise, and the caller sets the name.
 */
@Composable
fun rememberCachedTitleLogo(meta: MetaInfo?): TitleLogo? {
    val online = OnlineMetadata.current ?: return null
    val enabled = online.settings.collectAsState().value.enabled
    return remember(meta, enabled) {
        val url = if (meta != null && enabled) online.peekLogo(meta)?.url else null
        val picture = url?.let { Thumbnails.peekOnline(it, LOGO_PIXELS, full = true) }
        val scan = if (url != null && picture != null) LogoTone.known(url, picture) else null
        if (picture != null && scan != null) TitleLogo(picture, scan) else null
    }
}

/** [logo] as [TitleArt] draws it: inside [maxWidth] by [maxHeight], inked where it would not read on the page. */
@Composable
fun TitleLogoImage(
    logo: TitleLogo,
    maxWidth: androidx.compose.ui.unit.Dp,
    maxHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomStart,
) {
    val tint = logoTint(logo.scan ?: LogoScan.of(logo.bright, logo.dark))
    Box(modifier) { LogoImage(logo.picture, tint, maxWidth, maxHeight, alignment, scan = logo.scan) }
}

/** What [TitleArt] shows while it has no logo: the name, or the name's place held for one. */
private enum class TitleStep { Name, Held }

/**
 * Fetches and decodes the title logos of [items] (each a video and whether its show is wanted),
 * one after another from [from] on, so turning to a page shows its logo at once instead of
 * starting the lookup, the download and the decode then; and the next [BACKDROPS_AHEAD] pages'
 * pictures, at the size the carousel draws them ([com.tmplayer.ui.components.prefetchBackdrop]),
 * again whenever the page turns. The carousel calls it with its pages, on every device.
 */
@Composable
fun PrefetchTitleLogos(items: List<Pair<MediaItem, Boolean>>, from: Int = 0) {
    PrefetchBackdrops(items, from)
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    if (!settings.enabled || items.isEmpty()) return
    val start by androidx.compose.runtime.rememberUpdatedState(from)
    // Started again when the page turns, so the pages beside the one shown always come first; a
    // logo already here costs a look in memory.
    LaunchedEffect(items, start) {
        prefetchInTurns(prefetchOrder(items.size, start)) { i ->
            val (item, show) = items[i]
            prefetchTitleLogo(item, show)
        }
    }
}

/** The pages of [size] as their logos are wanted: the one at [from], the next, the previous, then the rest onwards. */
internal fun prefetchOrder(size: Int, from: Int): List<Int> {
    if (size <= 0) return emptyList()
    val first = from.coerceIn(0, size - 1)
    return (listOf(first, (first + 1) % size, (first - 1 + size) % size) + (2 until size).map { (first + it) % size }).distinct()
}

/** [fetch] for each of [pages] in that order, two at a time, none held longer than [LOGO_PREFETCH_LIMIT_MS]. */
internal suspend fun prefetchInTurns(pages: List<Int>, fetch: suspend (Int) -> Unit) = kotlinx.coroutines.coroutineScope {
    val gate = kotlinx.coroutines.sync.Semaphore(LOGO_PREFETCH_PARALLEL)
    for (page in pages) {
        gate.acquire()
        launch {
            try {
                kotlinx.coroutines.withTimeoutOrNull(LOGO_PREFETCH_LIMIT_MS) { fetch(page) }
            } finally {
                gate.release()
            }
        }
    }
}

private const val LOGO_PREFETCH_PARALLEL = 2
private const val LOGO_PREFETCH_LIMIT_MS = 8_000L

/** The waits between asks for a logo nobody could answer for yet: offline, throttled or a failed download. */
private val LOGO_RETRY_MS = listOf(5_000L, 20_000L, 60_000L)

/** [attempt], again after each of [LOGO_RETRY_MS] while it gives null. */
internal suspend fun <T : Any> retried(attempt: suspend () -> T?): T? {
    attempt()?.let { return it }
    for (wait in LOGO_RETRY_MS) {
        kotlinx.coroutines.delay(wait)
        attempt()?.let { return it }
    }
    return null
}

/** [meta]'s logo answer, asked again while it is not settled; "none" for this visit after the last. */
internal suspend fun settledLogo(online: OnlineMetadata, meta: MetaInfo): com.tmplayer.online.LogoAnswer =
    retried { withContext(Dispatchers.IO) { runCatchingCancellable { online.logoAnswer(meta) }.getOrNull() } }
        ?: com.tmplayer.online.LogoAnswer(null)

/**
 * The next [BACKDROPS_AHEAD] carousel pages after [current]'s pictures decoded ahead: their
 * matches looked up as the page would ([metaFor]), then the picture its backdrop draws first.
 * Asked again when the page turns; a turn cancels what was still on its way for the last one.
 */
@Composable
private fun PrefetchBackdrops(items: List<Pair<MediaItem, Boolean>>, current: Int) {
    if (items.size < 2) return
    LaunchedEffect(items, current) {
        // One on a television, whose picture cache is small enough that two wide pictures ahead
        // pushed the cards' thumbnails out of it.
        val lean = com.tmplayer.data.Thumbnails.light || com.tmplayer.ui.theme.Motion.television
        val ahead = minOf(if (lean) 1 else BACKDROPS_AHEAD, items.size - 1)
        for (step in 1..ahead) {
            val (item, show) = items[(current.coerceAtLeast(0) + step) % items.size]
            // A hidden 18+ page draws its minithumbnail alone: nothing sharp is fetched for it.
            if (com.tmplayer.ui.components.SensitiveGate.hidden(item)) continue
            val info = metaFor(item, show)
            com.tmplayer.ui.components.prefetchBackdrop(info?.wideUrl, item.thumbnailFileId)
        }
    }
}

/** Carousel pages past the one shown whose pictures are decoded ahead; one under Lighter pictures and on a TV. */
private const val BACKDROPS_AHEAD = 2

/**
 * [item]'s match as a tile or a carousel page would find it (the viewer's own name for it first),
 * from memory, the disk or the providers; null when lookups are off or nothing matched.
 */
internal suspend fun metaFor(item: MediaItem, showOnly: Boolean): MetaInfo? {
    val online = OnlineMetadata.current ?: return null
    if (!online.settings.value.enabled) return null
    val correction = com.tmplayer.data.VideoCorrections.state.value[item.id]
    // Off the main thread: working out a question reads the name with regular expressions, and a
    // carousel asks for several pages in the frames of its turn.
    val (query, known) = withContext(Dispatchers.Default) {
        val query = askedQuery(item, correction, showOnly)
        query to query?.let { online.peek(it) as? MetaResult.Found }
    }
    if (query == null) return null
    return known?.info
        ?: (withContext(Dispatchers.IO) { runCatchingCancellable { online.lookup(query) }.getOrNull() } as? MetaResult.Found)?.info
}

/**
 * The question a page asks about [item]: its own kept one ([MediaItem.metaQuery], with the chat's
 * language and nothing for a camera's made up name), the viewer's name for it in place of that
 * after a rename, and their chosen poster forced. Everything that fetches ahead asks this too.
 */
internal fun askedQuery(item: MediaItem, correction: com.tmplayer.data.VideoCorrection?, showOnly: Boolean): MetaQuery? {
    val renamed = correction?.title
    val base = if (renamed == null) item.metaQuery else MetaQuery.of(renamed, null)
    return (correction?.pick?.forcing(base, renamed ?: item.title) ?: base)?.let { if (showOnly) it.showOnly() else it }
}

/**
 * [item]'s title logo, looked up, fetched and decoded as [TitleArt] would, so its first frame
 * has it: see [PrefetchTitleLogos]. Nothing when lookups are off or the title has none.
 */
suspend fun prefetchTitleLogo(item: MediaItem, showOnly: Boolean) {
    val info = metaFor(item, showOnly) ?: return
    prefetchTitleLogo(info)
}

/**
 * The keys of [candidates] that make complete Home carousel pages ([HomeFeatured.completeKeys]),
 * worked out once for a fill, the same on every device. A page is complete when its match is the
 * one the page itself will show ([rememberMatched]: the viewer's own name for the video first, a
 * "Wrong match" refused, the provider's runtime asked where the name alone does not vouch for it)
 * and that match has a wide picture and an overview ([HomeFeatured.isComplete]). A "no match"
 * answer drops the page; lookups off, or no metadata in this build, leave none. The lookups run in
 * [scope] off the main thread, at most [HomeFeatured.FILL_WAIT_MS] in all, which also covers the
 * first page's title logo, so the carousel opens on the logo where TMDB has one.
 */
suspend fun completeFeatured(
    candidates: List<com.tmplayer.data.FeaturedPick>,
    scope: kotlinx.coroutines.CoroutineScope,
    limit: Int = com.tmplayer.data.HomeFeatured.LIMIT,
): Set<String> {
    if (candidates.isEmpty()) return emptySet()
    val began = kotlin.time.TimeSource.Monotonic.markNow()
    val online = OnlineMetadata.current
    val onlineEnabled = online?.settings?.value?.enabled == true
    val corrections = com.tmplayer.data.VideoCorrections.state.value
    val ownPosters = candidates.asSequence()
        .filter { pick ->
            !pick.isShow &&
                corrections[pick.item.id]?.ownPoster == true &&
                com.tmplayer.data.CustomPosters.urlOf(pick.item.id) != null
        }
        .mapTo(HashSet()) { it.key }
    if (online == null || !onlineEnabled) {
        return candidates.asSequence().map { it.key }.filter { it in ownPosters }.take(limit).toSet()
    }
    val targets = candidates.associate { pick -> pick.key to featuredTarget(pick, corrections[pick.item.id]) }
    fun known(pick: com.tmplayer.data.FeaturedPick): Boolean? {
        if (pick.key in ownPosters) return true
        val target = targets[pick.key] ?: return false
        if (target.refused) return false
        val query = target.query ?: return false
        return when (val answer = online.cachedAnswer(query)) {
            null, MetaResult.Unavailable -> null
            MetaResult.Off, MetaResult.NoMatch -> false
            is MetaResult.Found -> {
                val info = answer.info
                when {
                    !com.tmplayer.data.HomeFeatured.isComplete(info) -> false
                    online.peekMatched(target.item, target.name, info) != null -> true
                    // The runtime still to be asked about: a lookup decides.
                    com.tmplayer.online.MetaConfidence.needsRuntime(target.name, info, target.item.durationSec) -> null
                    else -> false
                }
            }
        }
    }
    suspend fun ask(pick: com.tmplayer.data.FeaturedPick): Boolean? {
        if (pick.key in ownPosters) return true
        val target = targets[pick.key] ?: return false
        val query = target.query ?: return false
        val info = when (val answer = online.lookup(query)) {
            is MetaResult.Found -> answer.info
            MetaResult.Unavailable -> return null
            MetaResult.Off, MetaResult.NoMatch -> return false
        }
        if (!com.tmplayer.data.HomeFeatured.isComplete(info)) return false
        return online.matched(target.item, target.name, info) != null
    }
    val keys = withContext(Dispatchers.IO) {
        com.tmplayer.data.HomeFeatured.completeKeys(candidates, ::known, ::ask, scope, Dispatchers.IO, limit = limit)
    }
    // The first page's title logo within what is left of the wait: the page opens on it rather
    // than on its name with the logo fading in a moment later.
    val first = candidates.firstOrNull { it.key in keys }?.let { targets[it.key]?.query }
    val left = com.tmplayer.data.HomeFeatured.FILL_WAIT_MS - began.elapsedNow().inWholeMilliseconds
    if (first != null && left > 0) {
        kotlinx.coroutines.withTimeoutOrNull(left) {
            try {
                withContext(Dispatchers.IO) { online.cachedMatch(first) }?.let { prefetchTitleLogo(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // No logo ahead: the page sets its name, or fetches the logo itself.
            }
        }
    }
    return keys
}

/**
 * The carousel's pages for one fill: the Recently added picks [fresh] mixed with the videos being
 * watched [resume] ([com.tmplayer.data.HomeFeatured.mix]), keeping only pages with real art
 * ([completeFeatured]: a matched backdrop or poster, or the viewer's own poster; unmatched videos
 * stay in the rows and an empty hero hides, T2.9 / Q1). [resumeFirst] puts a qualifying video being
 * watched on the first page (phone and TV Home); the lookups then start from it, so its logo is
 * fetched ahead. Off the main thread: the copies' online keys read the metadata cache.
 */
suspend fun mixedFeatured(
    fresh: List<com.tmplayer.data.FeaturedPick>,
    resume: List<com.tmplayer.data.FeaturedPick>,
    resumeFirst: Boolean,
    scope: kotlinx.coroutines.CoroutineScope,
): List<com.tmplayer.data.FeaturedPick> {
    val candidates = (if (resumeFirst) resume + fresh else fresh + resume).distinctBy { it.key }
    if (candidates.isEmpty()) return emptyList()
    val keys = try {
        completeFeatured(candidates, scope, limit = candidates.size)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        emptySet()
    }
    return withContext(Dispatchers.IO) {
        com.tmplayer.data.HomeFeatured.mix(fresh, resume.map { it.item }, resumeFirst = resumeFirst, complete = { it.key in keys })
    }
}

/** A carousel candidate as its page will look it up: the question, the name that checks the answer, and a refused match. */
private class FeaturedTarget(val item: MediaItem, val query: MetaQuery?, val name: com.tmplayer.data.ParsedName, val refused: Boolean)

private fun featuredTarget(pick: com.tmplayer.data.FeaturedPick, correction: com.tmplayer.data.VideoCorrection?): FeaturedTarget {
    val item = pick.item
    val query = askedQuery(item, correction, pick.isShow)
    val name = com.tmplayer.data.SeriesShelf.episodeOf(item, onlyThis(item, correction))
    return FeaturedTarget(item, query, name, correction?.wrongMatch == true)
}

/** [info]'s title logo fetched and decoded ahead, with its light page verdict: see [prefetchTitleLogo]. */
suspend fun prefetchTitleLogo(info: MetaInfo) {
    val online = OnlineMetadata.current ?: return
    val known = online.peekLogo(info)
    val url = if (known != null) known.url else withContext(Dispatchers.IO) { runCatching { online.logo(info) }.getOrNull() }
    url ?: return
    val picture = Thumbnails.peekOnline(url, LOGO_PIXELS, full = true)
        ?: Thumbnails.online(url, LOGO_PIXELS, alpha = true, full = true) { online.image(url) }
        ?: return
    if (LogoTone.known(url, picture) == null) withContext(Dispatchers.Default) { LogoTone.of(url, picture) }
}

/**
 * One pass over a decoded title logo: how light its ink is and its trimmed opaque bounds. [light] is
 * the luminance 40 % of the ink is above, [shade] the one 40 % is below, so a logo of several colours
 * reads as long as enough of it does.
 */
@androidx.compose.runtime.Immutable
internal data class LogoScan(
    val light: Float,
    val shade: Float,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    /** Whether enough of the ink stands out from a ground of relative luminance [ground], about 3:1. */
    fun reads(ground: Float): Boolean =
        (light + 0.05f) / (ground + 0.05f) >= MIN_LOGO_CONTRAST || (ground + 0.05f) / (shade + 0.05f) >= MIN_LOGO_CONTRAST

    /** It would not read on a light page. */
    val bright: Boolean get() = !reads(LIGHT_PAGE)

    /** It would not read on a dark page. */
    val dark: Boolean get() = !reads(DARK_PAGE)

    companion object {
        fun of(bright: Boolean, dark: Boolean, width: Int = Int.MAX_VALUE, height: Int = Int.MAX_VALUE) =
            LogoScan(if (dark) 0f else 1f, if (bright) 1f else 0f, 0, 0, width, height)
    }
}

/** Under the 3:1 of large graphics by a little, so a gold logo on white keeps its colour. */
private const val MIN_LOGO_CONTRAST = 2.7f

private const val LIGHT_PAGE = 0.9f
private const val DARK_PAGE = 0.007f

/**
 * Each title logo's [LogoScan] seen this run, by its address and the size of the picture read: the
 * box is in that picture's pixels, and one address is decoded at more than one size.
 */
internal object LogoTone {
    private val verdicts = com.tmplayer.data.SizedLru<String, LogoScan>(LOGO_TONES) { 1 }

    fun known(url: String, picture: ImageBitmap): LogoScan? = verdicts.get(key(url, picture))

    fun of(url: String, picture: ImageBitmap): LogoScan =
        known(url, picture) ?: runCatching { scanLogo(picture) }
            .getOrElse { LogoScan.of(bright = false, dark = false, width = picture.width.coerceAtLeast(1), height = picture.height.coerceAtLeast(1)) }
            .also { verdicts.put(key(url, picture), it) }

    private fun key(url: String, picture: ImageBitmap) = "$url ${picture.width}x${picture.height}"
}

/** Logos whose scan [LogoTone] keeps: a few ints each, many carousels' worth. */
private const val LOGO_TONES = 512

/**
 * How long a carousel page or a title page holds the name's place for its logo, a placeholder in
 * it, before setting the name in type: a logo known on this device is decoded well within it, one
 * fetched in the time a page is read.
 */
internal const val LOGO_WAIT_MS = 2_500L

internal const val LOGO_SKELETON_TAG = "logoSkeleton"

/** How wide the logo placeholder is, of the slot and of the widest logo. */
private const val LOGO_SKELETON_SHARE = 0.66f

/**
 * Single-pass alpha and luminance scan over [picture]: counts the solid pixels (`alpha > 127`) by
 * their relative luminance for [LogoScan.reads], and finds the tight bounding box of the solid ink
 * (of everything over `LOGO_TRIM_ALPHA` when there is none) so neither padded PNG margins nor a glow
 * shrink the rendered logo.
 */
internal fun scanLogo(picture: ImageBitmap): LogoScan {
    val w = picture.width
    val h = picture.height
    if (w <= 0 || h <= 0) return LogoScan.of(false, false, 1, 1)
    val pixels = IntArray(w * h)
    picture.readPixels(pixels)
    val counts = IntArray(LUMINANCE_STEPS)
    var solid = 0
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    // The solid ink alone (alpha over 127): a soft glow or shadow is drawn, and sizes nothing.
    var solidMinX = w
    var solidMinY = h
    var solidMaxX = -1
    var solidMaxY = -1
    var idx = 0
    for (y in 0 until h) {
        for (x in 0 until w) {
            val c = pixels[idx++]
            val alpha = c ushr 24 and 0xFF
            if (alpha > LOGO_TRIM_ALPHA) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (alpha > 127) {
                    if (x < solidMinX) solidMinX = x
                    if (x > solidMaxX) solidMaxX = x
                    if (y < solidMinY) solidMinY = y
                    if (y > solidMaxY) solidMaxY = y
                    val luminance = 0.2126f * LINEAR[c shr 16 and 0xFF] + 0.7152f * LINEAR[c shr 8 and 0xFF] + 0.0722f * LINEAR[c and 0xFF]
                    counts[(luminance * (LUMINANCE_STEPS - 1)).toInt().coerceIn(0, LUMINANCE_STEPS - 1)]++
                    solid++
                }
            }
        }
    }
    // The luminance with [share] of the ink below it; with no solid ink, one that reads anywhere.
    fun below(share: Float, none: Float): Float {
        if (solid == 0) return none
        var seen = 0
        for (step in counts.indices) {
            seen += counts[step]
            if (seen > solid * share) return step.toFloat() / (LUMINANCE_STEPS - 1)
        }
        return 1f
    }
    // A mark with no solid ink at all is placed by what it has.
    if (solidMaxX >= 0) {
        minX = solidMinX
        minY = solidMinY
        maxX = solidMaxX
        maxY = solidMaxY
    }
    val hasInk = maxX >= minX && maxY >= minY
    return LogoScan(
        light = below(1f - READING_SHARE, 1f),
        shade = below(READING_SHARE, 0f),
        left = if (hasInk) minX else 0,
        top = if (hasInk) minY else 0,
        width = if (hasInk) (maxX - minX + 1) else w,
        height = if (hasInk) (maxY - minY + 1) else h,
    )
}

/** The share of a logo's ink that has to stand out for the logo to read. */
private const val READING_SHARE = 0.4f

private const val LUMINANCE_STEPS = 1024

/** sRGB channel to linear light. */
private val LINEAR = FloatArray(256) {
    val v = it / 255.0
    (if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)).toFloat()
}

/** Alpha values at or below this threshold (out of 255) are transparent export margin dust. */
internal const val LOGO_TRIM_ALPHA = 8

/** The width a title logo is decoded at: about 300 dp at a television's density. */
private const val LOGO_PIXELS = 500
