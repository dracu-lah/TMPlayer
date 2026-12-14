package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.components.detailTrailing
import androidx.compose.foundation.background
import com.tmplayer.ui.theme.trackedFor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.tmplayer.ui.components.pressScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Bookmark
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaFacts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaName
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.components.revealFromTop
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.MetaCastRow
import com.tmplayer.ui.online.MetaCredit
import com.tmplayer.ui.online.MetaState
import com.tmplayer.ui.online.MoreLikeThisRow
import com.tmplayer.ui.online.TrailerHost
import com.tmplayer.ui.online.TrailerIcon
import com.tmplayer.ui.online.TrailerQr
import com.tmplayer.ui.online.rememberMetaExtrasState
import com.tmplayer.ui.online.rememberMetaState
import com.tmplayer.ui.online.rememberTitleLogoReady
import com.tmplayer.ui.online.rememberTrailerLauncher
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.launch

/**
 * A video's detail as a whole screen, in the manner of a streaming app's title page, opened by a
 * long press, a hold of OK or the info key on a tile.
 *
 * A wide screen (a television, a phone on its side) keeps the backdrop across the top end of the
 * screen, faded into the page on its start and foot with the long seven-stop curve, and writes the
 * title, the facts and the actions over the faded part. The backdrop stays where it is while the
 * page scrolls up over it to the cast, "More like this" and the file's facts, and dims as it goes.
 * A tall screen runs the backdrop across the top, under the status bar, with the title at its
 * foot, and the backdrop drifts away at [com.tmplayer.ui.theme.Motion.Parallax] of the page's speed
 * (pinned when motion is off).
 *
 * The backdrop is the online picture when posters and overviews have one, else the Telegram
 * thumbnail as a soft field ([com.tmplayer.ui.components.ArtBackdrop]), else the video's
 * generated cover. Under the title, one line of facts with dots between (year, length, quality,
 * size, the chat), then one bright Play or Resume pill and the other actions as round buttons.
 *
 * Close sits at the top end on both; Back closes as well. On a phone the page leaves by the round
 * Back at the top start instead, and [topEndAction] (the Cast button) mirrors it at the top end;
 * elsewhere the action stands just before Close, in one row with it.
 *
 * Nothing on it moves once it is drawn (see DetailSlots.kt): the first frame waits a moment for
 * what the caches hold, and what is still on its way after that (the match's logo, year and
 * overview, the genres and scores, the trailer, the cast) has its place held at its size, with
 * soft placeholders, and fades in there. Play stays where it was first drawn, under a finger and
 * under the remote's focus.
 *
 * @param firstAction focused when the screen opens on a remote or a keyboard: Play or Resume.
 * @param topEndAction one button over the picture at the top end (Cast), drawn the page's way.
 */
@Composable
fun MediaDetailScreen(
    item: MediaItem,
    chatTitle: String,
    watched: WatchPoint?,
    finished: Boolean,
    rows: List<DetailRow>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    firstAction: FocusRequester? = null,
    onOpenItem: ((MediaItem) -> Unit)? = null,
    /** This video's bookmarks, under the actions; each opens the player at its moment. */
    bookmarks: List<Bookmark> = emptyList(),
    onOpenBookmark: ((Bookmark) -> Unit)? = null,
    /**
     * Another copy of the film chosen from its copies list ([Versions]); the platform remembers
     * the choice for the video and turns the page to it. [onOpenItem] when not given.
     */
    onPickCopy: ((MediaItem) -> Unit)? = onOpenItem,
    /** Whether a copy has a place saved, for the "Started" in its row. */
    copyStarted: (MediaItem) -> Boolean = { false },
    topEndAction: (@Composable () -> Unit)? = null,
) {
    val metaState = rememberMetaState(item)
    val meta = metaState.value
    val extrasState = rememberMetaExtrasState(meta, metaState.settled)
    val extras = extrasState.value
    // The first frame waits, a moment at most, for what the caches hold: a page seen before is
    // drawn whole at once, and one new to the device holds places for what is still coming.
    val logoReady = rememberTitleLogoReady(meta, metaState.settled)
    val firstPaint = rememberFirstPaint(item.id, metaState.settled && extrasState.settled && logoReady)
    val cover = rememberCover(item)
    // A record's item (opened from Continue watching, say) carries no thumbnail: its picture is
    // looked up, as the card it was opened from did.
    val art = rememberArtItem(item)
    val ownPoster = rememberOwnPosterUrl(item)
    val wideUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.primaryUrl(meta, ownPoster) }
    val posterUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.fallbackPosterUrl(meta, ownPoster) }
    val source = remember(item.id, art, cover, wideUrl, posterUrl) { BackdropSource(art.miniThumbnail, art.thumbnailFileId, cover, wideUrl, posterUrl) }
    val page = DetailPage(item, chatTitle, watched, finished, rows, meta, extras, source, firstAction, onOpenItem, bookmarks, onOpenBookmark, onPickCopy, copyStarted, metaState, extrasState)
    // Decided on the first frame and kept for the visit, the phone turned included.
    val holds = rememberHolds(page, firstPaint)
    val scroll = rememberScrollState()
    com.tmplayer.ui.components.BindSlideUpAtTop { scroll.value == 0 }
    val tv = !isTouch() || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || com.tmplayer.ui.theme.Motion.television
    LaunchedEffect(item.id) {
        com.tmplayer.player.StreamWarmup.noteItemProtection(item)
        if (tv && com.tmplayer.ui.theme.Motion.lowEnd) {
            kotlinx.coroutines.delay(com.tmplayer.player.StreamWarmup.DETAIL_LOW_END_TV_DELAY_MS)
        }
        com.tmplayer.player.StreamWarmup.warmDetail(item, watched)
    }
    BoxWithConstraints(modifier.fillMaxSize().background(Tone.background)) {
        val wide = maxWidth > maxHeight
        val density = LocalDensity.current
        val chromeInsets = com.tmplayer.ui.components.topChromeInsets()
        val topInsetPx = chromeInsets.getTop(density)
        val barPx = with(density) { com.tmplayer.ui.components.FloatingChrome.Bar.roundToPx() }
        val artHeight = if (wide) maxHeight * 0.68f else tallBackdropHeight(maxWidth, maxHeight, online = holds.onlineBackdrop)
        val artThresholdPx = (with(density) { artHeight.roundToPx() } - topInsetPx - barPx).coerceAtLeast(1)
        val barVisible by remember(scroll, artThresholdPx, tv, firstPaint) {
            androidx.compose.runtime.derivedStateOf {
                !tv && firstPaint && scroll.value >= artThresholdPx
            }
        }
        val title = remember(page.item, page.meta) { headingOf(page.item, page.meta) }
        // Until the first frame only the page's own ground and its way out, while the caches are asked.
        if (firstPaint) {
            if (wide) CinemaLayout(page, holds, maxHeight, scroll) else StackedLayout(page, holds, maxWidth, maxHeight, scroll)
        }
        if (com.tmplayer.ui.components.usesFloatingChrome()) {
            if (!tv) {
                com.tmplayer.ui.components.CollapsingTopBar(
                    title = title,
                    visible = barVisible,
                    endClearance = if (topEndAction != null) {
                        com.tmplayer.ui.components.CollapsingTopBarDefaults.StartClearance
                    } else {
                        com.tmplayer.ui.components.FloatingChrome.Inset
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            // A phone's pages all leave by the round Back at the top start, so this one does too.
            // A size up here, the page's picture behind it, and matched by the action opposite.
            com.tmplayer.ui.components.FloatingBackButton(
                TmIcons.ArrowBack,
                LocalStrings.current.commonBack,
                onClose,
                Modifier.align(Alignment.TopStart),
                size = com.tmplayer.ui.components.FloatingChrome.PageButton,
                iconSize = com.tmplayer.ui.components.FloatingChrome.PageButtonIcon,
            )
            topEndAction?.let { action ->
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(chromeInsets)
                        .padding(end = com.tmplayer.ui.components.FloatingChrome.Inset, top = 10.dp),
                ) { action() }
            }
        } else {
            if (!tv) {
                val closeEndClearance = com.tmplayer.ui.components.CollapsingTopBarDefaults.StartClearance +
                    (if (topEndAction != null) 56.dp else 0.dp) +
                    com.tmplayer.ui.components.LocalWindowControlsInset.current
                com.tmplayer.ui.components.CollapsingTopBar(
                    title = title,
                    visible = barVisible,
                    startClearance = com.tmplayer.ui.components.FloatingChrome.Inset,
                    endClearance = closeEndClearance,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(chromeInsets)
                    .padding(if (wide && !isTouch()) 24.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                topEndAction?.invoke()
                CloseButton(onClose)
            }
        }
    }
}

/** Everything a layout of the detail page draws from, gathered once. */
private class DetailPage(
    val item: MediaItem,
    val chatTitle: String,
    val watched: WatchPoint?,
    val finished: Boolean,
    val rows: List<DetailRow>,
    val meta: MetaInfo?,
    val extras: MetaExtras?,
    val source: BackdropSource,
    val firstAction: FocusRequester?,
    val onOpenItem: ((MediaItem) -> Unit)?,
    val bookmarks: List<Bookmark>,
    val onOpenBookmark: ((Bookmark) -> Unit)?,
    val onPickCopy: ((MediaItem) -> Unit)?,
    val copyStarted: (MediaItem) -> Boolean,
    /** The match, and whether more may still come of it. */
    val metaState: MetaState<MetaInfo>,
    /** The extras, and whether more may still come of them (the scores, after a kept answer). */
    val extrasState: MetaState<MetaExtras>,
)

/**
 * The places a page holds from its first frame for what is still on its way, decided then and kept
 * for the visit: see DetailSlots.kt.
 */
private data class Holds(
    /** The title area at the logo's height. */
    val title: Boolean,
    /** Two lines for the genres and the scores. */
    val metaLines: Boolean,
    /** The overview's lines, its placeholder while it comes. */
    val synopsis: Boolean,
    /** The trailer's button, unseen until it comes. */
    val trailer: Boolean,
    /** The match's year on the facts line (known on the first frame), else on the genres line. */
    val yearInFacts: Boolean,
    /** Episodes at the start of the buttons (known on the first frame), else at their end. */
    val episodesFirst: Boolean,
    /** A tall page's backdrop at the online picture's height. */
    val onlineBackdrop: Boolean,
    /** The cast row's placeholder below the first screen. */
    val cast: Boolean,
    /** Whether the hold ceiling ([HOLD_CAP_MS]) has expired without an answer. */
    val expired: Boolean = false,
)

@Composable
private fun rememberHolds(page: DetailPage, firstPaint: Boolean): Holds {
    val expired = rememberHoldExpired(page.item.id)
    val releaseMeta = (page.metaState.settled || expired) && page.meta == null
    val releaseExtras = releaseMeta || (expired && !page.extrasState.settled && page.extras == null)
    val titleHold = logoMayCome(page.metaState)
    val episode = remember(page.item.id) { SeriesShelf.episodeOf(page.item).episode != null }
    val initial = remember(page.item.id, firstPaint) {
        val metaComing = !page.metaState.settled
        val extrasComing = !page.extrasState.settled
        Holds(
            title = titleHold,
            metaLines = extrasComing,
            synopsis = metaComing,
            trailer = page.extras?.trailer != null || extrasComing,
            yearInFacts = !metaComing,
            episodesFirst = episode || page.meta?.kind == MetaKind.Show,
            onlineBackdrop = page.meta?.wideUrl != null || metaComing,
            cast = extrasComing,
        )
    }
    return if (!releaseMeta && !releaseExtras && !expired) {
        initial
    } else {
        initial.copy(
            title = initial.title && !releaseMeta,
            metaLines = initial.metaLines && !releaseExtras,
            synopsis = initial.synopsis && !releaseMeta,
            trailer = page.extras?.trailer != null || (initial.trailer && !releaseExtras),
            cast = initial.cast && !releaseExtras,
            expired = expired,
        )
    }
}

@Composable
private fun CinemaLayout(page: DetailPage, holds: Holds, height: Dp, scroll: ScrollState) {
    val tv = !isTouch()
    val floatingChrome = com.tmplayer.ui.components.usesFloatingChrome()
    val safeInsets = com.tmplayer.ui.components.LocalTopChromeInsetsOverride.current ?: WindowInsets.safeDrawing
    val episodes = remember { BringIntoViewRequester() }
    val side = if (tv) 56.dp else 28.dp
    val dimOver = with(LocalDensity.current) { (height * 0.6f).toPx() }
    val unmatched = (page.metaState.settled || holds.expired) && page.meta == null
    Box(Modifier.fillMaxSize()) {
        PageBackdrop(
            page.source,
            fromStart = true,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(BACKDROP_SHARE)
                .fillMaxHeight(0.74f)
                .graphicsLayer { alpha = 1f - 0.75f * (scroll.value / dimOver).coerceIn(0f, 1f) },
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .windowInsetsPadding(safeInsets)
                .padding(horizontal = side)
                .detailTrailing(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = height * 0.68f)
                    .padding(top = if (floatingChrome) com.tmplayer.ui.components.FloatingChrome.TopClearance else if (tv) 40.dp else 28.dp)
                    .revealFromTop(),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
            ) {
                Column(Modifier.fillMaxWidth(0.55f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TitleBlock(page, holds, centered = false)
                    FactsBlock(page, holds, centered = false)
                    val syn = synopsisOf(page)
                    if (syn != null || (holds.synopsis && !unmatched)) {
                        SynopsisSlot(
                            syn,
                            waiting = !page.metaState.settled && !holds.expired,
                            hold = holds.synopsis && !unmatched,
                            style = MaterialTheme.typography.bodyLarge,
                            lines = if (tv) 3 else 2,
                        )
                    }
                    ProtectedNote(page.item)
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Actions(page, holds, onEpisodes = episodesButton(page.item, page.meta, episodes), headlineOnly = true, compactPortrait = false)
                    Versions(page.item, page.onPickCopy, page.chatTitle, page.copyStarted)
                    TelegramQualityLine(page.item)
                }
                Spacer(Modifier.height(if (tv) 8.dp else 4.dp))
            }
            Box(Modifier.widthIn(max = 720.dp)) { DetailBookmarks(page.bookmarks, page.onOpenBookmark) }
            BelowTheFold(page, holds, unmatched = unmatched, includeInlineFacts = tv && !unmatched, episodesModifier = Modifier.bringIntoViewRequester(episodes))
            if (tv) MoreActions(page)
            QuietAttributionFooter(page)
            Spacer(Modifier.height(24.dp))
        }
    }
    val back = LocalDetailReturn.current
    LaunchedEffect(page.item.id) {
        if (back.tookFocus()) return@LaunchedEffect
        var tries = 0
        while (tries++ < 3 && runCatching { page.firstAction?.requestFocus() }.getOrNull() != true) androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.delay(FOCUS_SETTLE_MS)
        scroll.scrollTo(0)
    }
}

@Composable
private fun StackedLayout(page: DetailPage, holds: Holds, width: Dp, height: Dp, scroll: ScrollState) {
    val episodes = remember { BringIntoViewRequester() }
    val tv = !isTouch() || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || com.tmplayer.ui.theme.Motion.television
    val centered = !tv
    val unmatched = (page.metaState.settled || holds.expired) && page.meta == null
    val allowParallax = androidx.compose.runtime.rememberUpdatedState(rememberMotionAllowed() && !tv)
    val backdrop = tallBackdropHeight(width, height, online = holds.onlineBackdrop && !unmatched)
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().heightIn(min = backdrop).clipToBounds()) {
            PageBackdrop(
                page.source,
                modifier = Modifier.matchParentSize(),
                art = Modifier.graphicsLayer {
                    translationY = detailParallaxY(scroll.value, allowParallax.value, maxScrollPx = scroll.maxValue)
                },
            )
            Column(
                Modifier
                    .align(if (centered) Alignment.BottomCenter else Alignment.BottomStart)
                    .fillMaxWidth()
                    .windowInsetsPadding(com.tmplayer.ui.components.LocalTopChromeInsetsOverride.current ?: WindowInsets.safeDrawing)
                    .padding(
                        start = if (centered) 24.dp else 16.dp,
                        end = if (centered) 24.dp else 16.dp,
                        top = maxOf(backdrop * 0.4f, com.tmplayer.ui.components.FloatingChrome.TopClearance),
                        bottom = if (centered) 8.dp else 0.dp,
                    )
                    .detailTrailing(),
                horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TitleBlock(page, holds, centered = centered)
            }
        }
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp)
                .detailTrailing(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(0.dp))
            Column(Modifier.revealFromTop(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FactsBlock(page, holds, centered = centered)
                Actions(
                    page,
                    holds,
                    primaryFullWidth = !centered,
                    onEpisodes = episodesButton(page.item, page.meta, episodes),
                    headlineOnly = true,
                    compactPortrait = centered,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Versions(page.item, page.onPickCopy, page.chatTitle, page.copyStarted)
                    TelegramQualityLine(page.item)
                }
                val syn = synopsisOf(page)
                if (syn != null || (holds.synopsis && !unmatched)) {
                    SynopsisSlot(syn, waiting = !page.metaState.settled && !holds.expired, hold = holds.synopsis && !unmatched)
                }
                ProtectedNote(page.item)
                DetailBookmarks(page.bookmarks, page.onOpenBookmark)
            }
            BelowTheFold(page, holds, unmatched = unmatched, includeInlineFacts = false, episodesModifier = Modifier.bringIntoViewRequester(episodes))
            QuietAttributionFooter(page)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun headingOf(item: MediaItem, meta: MetaInfo?): String {
    val parsed = item.parsedName
    return meta?.title?.takeIf { it.isNotBlank() }
        ?: parsed.title.ifBlank { item.title }.let { if (' ' in it) it else it.replace(JOINERS, " ") }
}

/** The episode or part over the title in the accent, then the title logo or [com.tmplayer.ui.components.TitleMark]. */
@Composable
private fun TitleBlock(page: DetailPage, holds: Holds, centered: Boolean) {
    val item = page.item
    val meta = page.meta
    val parsed = remember(item) { item.parsedName }
    val heading = remember(item, meta) { headingOf(item, meta) }
    val eyebrow = listOfNotNull(
        parsed.episodeCode,
        meta?.episode?.name?.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
    val tv = !isTouch()
    val logoHeight = if (tv) TITLE_LOGO_HEIGHT_TV else TITLE_LOGO_HEIGHT
    val logoWidth = if (tv) TITLE_LOGO_WIDTH_TV else TITLE_LOGO_WIDTH
    val align = if (centered) Alignment.BottomCenter else Alignment.BottomStart
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (eyebrow.isNotEmpty()) {
            Text(
                eyebrow,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Tone.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (centered) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
            )
        }
        TitleSlot(logoHeight, hold = holds.title, alignment = align) {
            com.tmplayer.ui.online.TitleArt(
                meta,
                maxWidth = logoWidth,
                maxHeight = logoHeight,
                alignment = align,
                settled = page.metaState.settled,
                skeletonHeight = logoHeight * 0.62f,
                name = heading,
                modifier = Modifier.semantics {
                    heading()
                    contentDescription = heading
                },
            )
        }
    }
}

/**
 * On portrait touch ([centered] = true): 1 clean centered badge row (primary rating chip + quality
 * badge) and 1 concise centered facts line (`Year · Top 2 Genres · Runtime · Cert`, or lean
 * `chat · size` when unmatched, with zero orphan separator dots). On wide / TV ([centered] = false):
 * start-aligned facts and metadata lines.
 */
@Composable
private fun FactsBlock(page: DetailPage, holds: Holds, centered: Boolean) {
    val s = LocalStrings.current
    val unmatched = (page.metaState.settled || holds.expired) && page.meta == null
    val parsedYear = remember(page.item) { page.item.parsedName.year }
    val matchYear = page.meta?.year.takeIf { parsedYear == null }
    if (centered) {
        val rawFacts = remember(page.item) { MediaFacts.of(page.item) }
        val quality = remember(page.item, rawFacts) {
            com.tmplayer.data.VideoCopies.qualityLabel(page.item) ?: rawFacts.resolution
        }
        val score = remember(page.extras, page.meta?.provider) {
            primaryScoreOf(page.extras, page.meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb)
        }
        val waiting = !page.extrasState.settled && !holds.expired
        val facts = remember(page.item, page.meta, page.extras, page.chatTitle, page.finished, unmatched, s) {
            portraitVideoFacts(page, parsedYear ?: page.meta?.year, unmatched, s)
        }
        val lineMinHeight = lineHeightOf(MaterialTheme.typography.labelLarge)
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroBadgeRow(
                score = if (unmatched) null else score,
                quality = quality,
                hold = holds.metaLines && !unmatched,
                waiting = waiting,
                centered = true,
            )
            if (facts.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = lineMinHeight)
                        .then(if (holds.metaLines && !unmatched) Modifier.neverShrink(centered = true) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    FactLine(facts, centered = true, maxLines = 1)
                }
            } else if (holds.metaLines && !unmatched) {
                Box(
                    Modifier.fillMaxWidth().height(lineMinHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    if (waiting) {
                        com.tmplayer.ui.components.SkeletonBox(
                            com.tmplayer.ui.components.rememberShimmer(),
                            Modifier.fillMaxWidth(0.58f).height(lineMinHeight * 0.58f),
                        )
                    }
                }
            }
            PiecesMissingLine(page.item)
        }
        return
    }
    val factsYear = parsedYear ?: matchYear.takeIf { holds.yearInFacts }
    val facts = remember(page.item, factsYear, page.chatTitle, page.finished, unmatched, s) {
        videoFacts(page, factsYear, unmatched, s)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FactLine(facts)
        if (!unmatched) {
            DetailMetaLines(
                page.extrasState,
                year = matchYear.takeIf { !holds.yearInFacts },
                hold = holds.metaLines,
                yearPending = !holds.yearInFacts && parsedYear == null && !page.metaState.settled && !holds.expired,
                runtime = page.item.durationSec <= 0,
            )
        }
        val startOver = page.rows.firstOrNull { it.action == DetailAction.StartOver }
        ResumeLine(page.watched, page.finished, page.item.durationSec, onStartOver = startOver?.onSelect)
        PiecesMissingLine(page.item)
    }
}

/**
 * Concise portrait facts: `Year · Top 2 Genres · Runtime · Cert` on matched videos (size and
 * version count live in the compact Versions row below); `Chat · Size · Runtime` on lean unmatched
 * videos (T3.32).
 */
private fun portraitVideoFacts(page: DetailPage, year: Int?, unmatched: Boolean, s: Messages): List<Fact> {
    val item = page.item
    val durationSec = item.durationSec.takeIf { it > 0 }?.toLong()
        ?: page.extras?.runtimeMin?.takeIf { it > 0 }?.let { it * 60L }
    if (unmatched) {
        return listOfNotNull(
            page.chatTitle.takeIf { it.isNotBlank() }?.let { Fact(it) },
            item.sizeBytes.takeIf { it > 0 && item.versions.size <= 1 }?.let { Fact(com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(it))) },
            durationSec?.let { Fact(s.formatter.duration(it)) },
            Fact(s.detailWatchedLine, accent = true).takeIf { page.finished },
        )
    }
    val genres = page.extras?.genres.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2)
    val cert = com.tmplayer.online.CertificationText.readable(
        page.extras?.certification,
        s.detailRatingAdults,
        s.detailRatingEveryone,
    )
    return buildList {
        year?.let { add(Fact(it.toString())) }
        genres.forEach { add(Fact(it)) }
        durationSec?.let { add(Fact(s.formatter.duration(it))) }
        cert?.takeIf { it.isNotBlank() }?.let { add(Fact(it)) }
        if (page.finished) add(Fact(s.detailWatchedLine, accent = true))
    }
}

/** Wide / TV facts line: year, length, quality, size (when single copy or unmatched), chat, Watched. */
private fun videoFacts(page: DetailPage, year: Int?, unmatched: Boolean, s: Messages): List<Fact> {
    val item = page.item
    val facts = MediaFacts.of(item)
    if (unmatched) {
        return listOfNotNull(
            page.chatTitle.takeIf { it.isNotBlank() }?.let { Fact(it) },
            item.sizeBytes.takeIf { it > 0 }?.let { Fact(com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(it))) },
            item.durationSec.takeIf { it > 0 }?.let { Fact(s.formatter.duration(it.toLong())) },
            (com.tmplayer.data.VideoCopies.qualityLabel(item) ?: facts.resolution)?.let { Fact(it, chip = true) },
            Fact(s.detailWatchedLine, accent = true).takeIf { page.finished },
        )
    }
    return listOfNotNull(
        year?.let { Fact(it.toString()) },
        item.durationSec.takeIf { it > 0 }?.let { Fact(s.formatter.duration(it.toLong())) },
        (com.tmplayer.data.VideoCopies.qualityLabel(item) ?: facts.resolution)?.let { Fact(it, chip = true) },
        item.sizeBytes.takeIf { it > 0 && item.versions.size <= 1 }?.let { Fact(com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(it))) },
        page.chatTitle.takeIf { it.isNotBlank() }?.let { Fact(it) },
        Fact(s.detailWatchedLine, accent = true).takeIf { page.finished },
    )
}

/** The episode's or the film's overview when online metadata has one, else the cleaned caption. */
private fun synopsisOf(page: DetailPage): String? {
    val meta = page.meta
    return meta?.let { it.episode?.overview?.takeIf { o -> o.isNotBlank() } ?: it.overview.takeIf { o -> o.isNotBlank() } }
        ?: com.tmplayer.data.MediaText.overviewOf(page.item)
}

/** "This chat does not allow saving": said once, quietly, where the download would be. */
@Composable
private fun ProtectedNote(item: MediaItem) {
    if (item.canBeSaved) return
    Text(
        LocalStrings.current.detailProtected,
        style = MaterialTheme.typography.bodySmall,
        color = Tone.muted,
        modifier = Modifier
            .clip(RoundedCornerShape(Corner.Small))
            .background(Tone.surfaceHigh)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

private val DOWNLOAD_ACTIONS = setOf(
    DetailAction.Download,
    DetailAction.SaveToDownloads,
    DetailAction.InDownloads,
    DetailAction.CancelDownload,
)

/**
 * Primary Play / Resume pill (T3.33, no time inside), secondary Download button beside it on
 * portrait touch, thin resume progress + "31 min left" + Start over under it, then at most 4
 * top-priority actions with everything secondary moved into the `More` bottom sheet (Requirement 2).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
    page: DetailPage,
    holds: Holds,
    primaryFullWidth: Boolean = false,
    onEpisodes: (() -> Unit)? = null,
    headlineOnly: Boolean = false,
    compactPortrait: Boolean = false,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val trailers = rememberTrailerLauncher()
    TrailerHost(trailers)
    val online = OnlineMetadata.current
    val trailer = page.extras?.trailer
    val unmatched = (page.metaState.settled || holds.expired) && page.meta == null
    val primary = page.rows.firstOrNull()
    val startOverRow = page.rows.firstOrNull { it.action == DetailAction.StartOver }
    val extrasWaiting = !page.extrasState.settled && !holds.expired
    var moreOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    val heading = remember(page.item, page.meta) { headingOf(page.item, page.meta) }
    val rawFacts = remember(page.item) { MediaFacts.of(page.item) }

    if (compactPortrait) {
        val downloadRow = page.rows.drop(1).firstOrNull { it.action in DOWNLOAD_ACTIONS }
        val watchLaterRow = page.rows.drop(1).firstOrNull {
            it.action == DetailAction.AddWatchLater || it.action == DetailAction.RemoveWatchLater
        }
        val watchedRow = page.rows.drop(1).firstOrNull {
            it.action == DetailAction.MarkWatched || it.action == DetailAction.MarkUnwatched
        }
        val shareRow = page.rows.drop(1).firstOrNull { it.action == DetailAction.Share }
        val episodesRow = onEpisodes?.let {
            DetailRow(DetailAction.Play, s.detailEpisodes, TmIcons.Episodes, onSelect = it)
        }
        val trailerRow = if (!unmatched && (trailer != null || holds.trailer)) {
            DetailRow(
                DetailAction.Play,
                s.metadataTrailer,
                TrailerIcon,
                onSelect = { trailer?.let(trailers::open) },
                placeholder = trailer == null,
            )
        } else {
            null
        }

        val usedInBar = HashSet<DetailRow>()
        downloadRow?.let(usedInBar::add)
        startOverRow?.let(usedInBar::add)

        val candidates = buildList {
            trailerRow?.let(::add)
            watchLaterRow?.let {
                usedInBar += it
                add(it)
            }
            watchedRow?.let {
                usedInBar += it
                add(it)
            }
            if (trailerRow == null && episodesRow != null) {
                add(episodesRow)
            } else if (trailerRow == null && shareRow != null) {
                usedInBar += shareRow
                add(shareRow)
            }
        }

        val overflowRows = buildList {
            if (episodesRow != null && episodesRow !in candidates) add(episodesRow)
            page.rows.drop(1).forEach { row ->
                if (row !in usedInBar) add(row)
            }
        }
        val needsMore = overflowRows.isNotEmpty() || !unmatched
        val barRows = if (needsMore) candidates.take(3) else candidates.take(4)
        // If a candidate was trimmed to make room for More, keep it inside the More sheet.
        val trimmedToMore = candidates.drop(barRows.size).filter { !it.placeholder }
        val allMoreRows = trimmedToMore + overflowRows

        val barItems = buildList {
            barRows.forEach { row ->
                val isSave = row.action == DetailAction.AddWatchLater || row.action == DetailAction.RemoveWatchLater
                add(
                    PriorityActionItem(
                        key = slotOf(row),
                        label = row.label,
                        short = roundLabel(row, s),
                        icon = if (isSave && !row.on) TmIcons.Bookmark else row.roundIcon,
                        onClick = row.onSelect,
                        detail = row.detail,
                        toggles = togglesOn(row.action),
                        on = row.on,
                        enabled = row.enabled,
                        ghost = row.placeholder,
                        waiting = row.placeholder && extrasWaiting,
                    ),
                )
            }
            if (needsMore) {
                add(
                    PriorityActionItem(
                        key = "more-overflow",
                        label = s.commonMore,
                        short = s.commonMore,
                        icon = TmIcons.MoreVert,
                        onClick = { moreOpen = true },
                    ),
                )
            }
        }

        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (primary != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroPill(
                        label = detailPrimaryLabel(primary, page.watched, page.finished, s),
                        icon = primary.icon,
                        onClick = primary.onSelect,
                        compact = true,
                        focusRequester = page.firstAction,
                    )
                    downloadRow?.let { dl ->
                        SecondaryRoundIconButton(
                            label = dl.label,
                            icon = dl.roundIcon,
                            onClick = dl.onSelect,
                            detail = dl.detail,
                            progress = dl.progress,
                            enabled = dl.enabled,
                            on = dl.on,
                        )
                    }
                }
            }
            ResumeLine(
                page.watched,
                page.finished,
                page.item.durationSec,
                onStartOver = startOverRow?.onSelect,
                centered = true,
            )
            FlatPriorityActionRow(barItems)
            page.rows.firstNotNullOfOrNull { it.status }?.let { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Tone.muted,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            trailers.unopened?.let { TrailerQr(it, Modifier.padding(vertical = 8.dp)) }
            val why = rememberPosterWhy(page.item, matched = page.meta != null, settled = page.metaState.settled)
            if (why != null && page.meta == null) {
                PosterWhyLine(why, onTurnOn = { online?.setEnabled(true) }, onFix = fixMatchOf(page.rows))
            }
        }
        if (moreOpen) {
            DetailMoreSheet(
                title = heading,
                rows = allMoreRows,
                onDismiss = { moreOpen = false },
                fileDetails = {
                    DetailFacts(page.item, rawFacts, s, overview = null, showSynopsis = false, noBadges = true)
                },
            )
        }
        return
    }

    val overflowForWideTouch = if (!tv && headlineOnly) {
        page.rows.drop(1).filter { it.action !in headlineActions(tv = false) && it.action != DetailAction.StartOver }
    } else {
        emptyList()
    }
    val others = buildList {
        addAll(
            page.rows.drop(1).filter { row ->
                if (!tv && row.action == DetailAction.StartOver && page.watched != null && !page.finished) {
                    false
                } else {
                    !headlineOnly || row.action in headlineActions(tv)
                }
            },
        )
        if (onEpisodes != null) {
            val row = DetailRow(DetailAction.Play, s.detailEpisodes, TmIcons.Episodes, onSelect = onEpisodes)
            if (holds.episodesFirst) add(0, row) else add(row)
        }
        if (!unmatched && (trailer != null || holds.trailer)) {
            add(DetailRow(DetailAction.Play, s.metadataTrailer, TrailerIcon, onSelect = { trailer?.let(trailers::open) }, placeholder = trailer == null))
        }
        if (!tv && (overflowForWideTouch.isNotEmpty() || !unmatched)) {
            add(DetailRow(DetailAction.Play, s.commonMore, TmIcons.MoreVert, onSelect = { moreOpen = true }))
        }
    }
    val hero: @Composable (Modifier) -> Unit = { modifier ->
        if (primary != null) {
            HeroPill(
                detailPrimaryLabel(primary, page.watched, page.finished, s),
                primary.icon,
                primary.onSelect,
                modifier,
                focusRequester = page.firstAction,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tv) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                hero(Modifier)
                others.forEach { androidx.compose.runtime.key(slotOf(it)) { RoundAction(it.label, it.roundIcon, it.onSelect, destructive = it.destructive, detail = it.detail, short = roundLabel(it, s), toggles = togglesOn(it.action), on = it.on, progress = it.progress, enabled = it.enabled, ghost = it.placeholder, waiting = it.placeholder && extrasWaiting) } }
            }
        } else if (!primaryFullWidth) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hero(Modifier.padding(end = 8.dp))
                others.forEach { androidx.compose.runtime.key(slotOf(it)) { RoundAction(it.label, it.roundIcon, it.onSelect, destructive = it.destructive, detail = it.detail, short = roundLabel(it, s), toggles = togglesOn(it.action), on = it.on, progress = it.progress, enabled = it.enabled, ghost = it.placeholder, waiting = it.placeholder && extrasWaiting) } }
            }
        } else {
            hero(Modifier.fillMaxWidth())
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, if (headlineOnly) Alignment.CenterHorizontally else Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                others.forEach { androidx.compose.runtime.key(slotOf(it)) { RoundAction(it.label, it.roundIcon, it.onSelect, destructive = it.destructive, detail = it.detail, short = roundLabel(it, s), toggles = togglesOn(it.action), on = it.on, progress = it.progress, enabled = it.enabled, ghost = it.placeholder, waiting = it.placeholder && extrasWaiting) } }
            }
        }
        page.rows.firstNotNullOfOrNull { it.status }?.let { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        trailers.unopened?.let { TrailerQr(it, Modifier.padding(vertical = 8.dp)) }
        val why = rememberPosterWhy(page.item, matched = page.meta != null, settled = page.metaState.settled)
        if (why != null && page.meta == null) {
            PosterWhyLine(why, onTurnOn = { online?.setEnabled(true) }, onFix = fixMatchOf(page.rows))
        }
    }
    if (moreOpen) {
        DetailMoreSheet(
            title = heading,
            rows = overflowForWideTouch,
            onDismiss = { moreOpen = false },
            fileDetails = {
                DetailFacts(page.item, rawFacts, s, overview = null, showSynopsis = false, noBadges = true)
            },
        )
    }
}

private fun slotOf(row: DetailRow): Any = when (row.action) {
    DetailAction.MarkWatched, DetailAction.MarkUnwatched -> DetailAction.MarkWatched
    DetailAction.AddWatchLater, DetailAction.RemoveWatchLater -> DetailAction.AddWatchLater
    DetailAction.Download, DetailAction.SaveToDownloads, DetailAction.InDownloads, DetailAction.CancelDownload -> DetailAction.Download
    DetailAction.Play -> row.label
    else -> row.action
}

private fun togglesOn(action: DetailAction): Boolean? = when (action) {
    DetailAction.MarkWatched, DetailAction.AddWatchLater -> true
    DetailAction.MarkUnwatched, DetailAction.RemoveWatchLater -> false
    else -> null
}

internal val HEADLINE_ACTIONS = setOf(
    DetailAction.MarkWatched,
    DetailAction.MarkUnwatched,
    DetailAction.AddWatchLater,
    DetailAction.RemoveWatchLater,
    DetailAction.Download,
    DetailAction.SaveToDownloads,
    DetailAction.InDownloads,
    DetailAction.CancelDownload,
)

internal fun headlineActions(tv: Boolean): Set<DetailAction> =
    if (tv) HEADLINE_ACTIONS + DetailAction.AddToList else HEADLINE_ACTIONS

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreActions(page: DetailPage) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val rest = page.rows.drop(1).filter { it.action !in headlineActions(tv) }
    if (rest.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 4.dp, if (tv) Alignment.Start else Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 8.dp),
    ) {
        rest.forEach { androidx.compose.runtime.key(slotOf(it)) { RoundAction(it.label, it.roundIcon, it.onSelect, destructive = it.destructive, detail = it.detail, short = roundLabel(it, s), toggles = togglesOn(it.action), on = it.on, progress = it.progress, enabled = it.enabled) } }
    }
}

/** The cast, seasons/episodes, and "More like this" below the first screen; no raw file spec clutter on lean/touch pages. */
@Composable
private fun BelowTheFold(
    page: DetailPage,
    holds: Holds,
    unmatched: Boolean,
    includeInlineFacts: Boolean,
    episodesModifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val item = page.item
    val meta = page.meta
    val extras = page.extras
    val onOpenItem = page.onOpenItem
    when {
        meta != null && extras != null -> MetaCastRow(extras.cast)
        !unmatched && holds.cast && !page.extrasState.settled && !holds.expired -> com.tmplayer.ui.online.MetaCastPlaceholder()
    }
    SeasonsSection(item, meta, extras, onOpenItem, episodesModifier)
    if (meta != null && extras != null) MoreLikeThisRow(meta, extras, onOpenItem)
    if (includeInlineFacts) {
        val facts = remember(item) { MediaFacts.of(item) }
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s.detailAbout, style = MaterialTheme.typography.titleSmall, color = Tone.text)
            DetailFacts(item, facts, s, overview = null, showSynopsis = false, noBadges = true)
        }
    }
}

/** Understated director/creator line, CC BY caption licence if overridden by metadata, and provider attribution at the quiet bottom footer. */
@Composable
private fun QuietAttributionFooter(page: DetailPage) {
    val meta = page.meta
    val extras = page.extras
    val rawCaption = remember(page.item) { com.tmplayer.data.MediaText.overviewOf(page.item) }
    val hiddenCcCredit = rawCaption?.takeIf {
        meta != null && (it.contains("CC BY", ignoreCase = true) || it.contains("Blender Foundation", ignoreCase = true))
    }
    if (meta == null && extras == null && hiddenCcCredit == null) return
    Column(
        Modifier.widthIn(max = 720.dp).padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MetaPeopleLine(extras)
        if (hiddenCcCredit != null) {
            Text(hiddenCcCredit, style = MaterialTheme.typography.labelSmall, color = Tone.muted)
        }
        meta?.let { MetaCredit(it) }
    }
}

/** Close, at the top end, on a dark disc so it reads over any picture. */
@Composable
private fun CloseButton(onClose: () -> Unit, modifier: Modifier = Modifier) {
    PageDiscButton(TmIcons.Close, LocalStrings.current.commonClose, onClose, modifier)
}

/**
 * A page's own close or back control, on a dark disc so it reads over any backdrop: the detail
 * page's Close and a show page's Back.
 */
@Composable
fun PageDiscButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    prominent: Boolean = false,
) {
    if (com.tmplayer.ui.components.usesFloatingChrome()) {
        val big = prominent
        com.tmplayer.ui.components.FloatingRoundButton(
            icon, label, onClick, modifier,
            size = if (big) com.tmplayer.ui.components.FloatingChrome.PageButton else com.tmplayer.ui.components.FloatingChrome.Button,
            iconSize = if (big) com.tmplayer.ui.components.FloatingChrome.PageButtonIcon else com.tmplayer.ui.components.FloatingChrome.ButtonIcon,
            active = active,
        )
        return
    }
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val fill = when {
        focused -> Tone.focusFill
        active -> Tone.hero
        hovered && !tv -> Color.Black.copy(alpha = 0.72f)
        else -> Color.Black.copy(alpha = 0.55f)
    }
    val tint = when {
        focused -> Tone.onFocusFill
        active -> Tone.onHero
        else -> Color.White
    }
    Box(modifier) {
        com.tmplayer.ui.components.IconTip(label, side = com.tmplayer.ui.components.TipSide.Below) {
            Box(
                Modifier
                    .pressScale(interactions)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick)
                    .semantics {
                        contentDescription = label
                        if (active) selected = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** The Episodes button's action for an episode of a show, or null for anything else. */
@Composable
internal fun episodesButton(item: MediaItem, meta: MetaInfo?, target: BringIntoViewRequester): (() -> Unit)? {
    val episode = remember(item.id) { SeriesShelf.episodeOf(item).episode != null }
    if (!episode && meta?.kind != MetaKind.Show) return null
    val scope = rememberCoroutineScope()
    return { scope.launch { target.bringIntoView() } }
}

private const val FOCUS_SETTLE_MS = 120L
private val JOINERS = Regex("[-_.]+")
