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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.composed
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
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
import com.tmplayer.ui.components.toastFloor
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
import com.tmplayer.ui.theme.focusRingOnHighContrast
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    // A copy picked from the chips turns the page to another file, but it is the same page: its
    // first paint, focus and scroll stay (a viewer on a chip stays on the chip).
    val visit = remember { CopyVisit(item.id) }
    visit.see(item.id)
    LaunchedEffect(item.id) { visit.settle() }
    val firstPaint = rememberFirstPaint(visit.key, metaState.settled && extrasState.settled && logoReady)
    val cover = rememberCover(item)
    // A record's item (opened from Continue watching, say) carries no thumbnail: its picture is
    // looked up, as the card it was opened from did.
    val art = rememberArtItem(item)
    val ownPoster = rememberOwnPosterUrl(item)
    val wideUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.primaryUrl(meta, ownPoster) }
    val posterUrl = remember(meta, ownPoster) { com.tmplayer.online.BackdropChain.fallbackPosterUrl(meta, ownPoster) }
    val source = remember(item.id, art, cover, wideUrl, posterUrl) { BackdropSource(art.miniThumbnail, art.thumbnailFileId, cover, wideUrl, posterUrl, gated = art, largeFileId = art.largeCoverFileId) }
    val scroll = rememberScrollState()
    // A page come back to, or one whose scroll is restored, is composed whole.
    val atOnce = LocalImmediateFirstPaint.current || LocalDetailReturn.current != null || scroll.value > 0
    val stage = rememberDetailStage(visit.key, firstPaint, atOnce)
    val page = DetailPage(item, chatTitle, watched, finished, rows, meta, extras, source, firstAction, onOpenItem, bookmarks, onOpenBookmark, onPickCopy?.let { pick -> { copy: MediaItem -> visit.picking(); pick(copy) } }, copyStarted, metaState, extrasState, visit.key, rememberChatVersions(item), stage)
    // Decided on the first frame and kept for the visit, the phone turned included.
    val holds = rememberHolds(page, firstPaint)
    com.tmplayer.ui.components.BindSlideUpAtTop { scroll.value == 0 }
    val tv = !isTouch() || com.tmplayer.ui.theme.LocalFocusStyle.current.tv || com.tmplayer.ui.theme.Motion.television
    LaunchedEffect(item.id) {
        com.tmplayer.player.StreamWarmup.noteItemProtection(item)
        // The device's memory, not Fast mode: a warm-up costs memory and network, not drawing.
        if (tv && com.tmplayer.data.DeviceMemory.lowEnd) {
            kotlinx.coroutines.delay(com.tmplayer.player.StreamWarmup.DETAIL_LOW_END_TV_DELAY_MS)
        }
        com.tmplayer.player.StreamWarmup.warmDetail(item, watched)
    }
    DisposableEffect(item.id) {
        onDispose { com.tmplayer.player.StreamWarmup.leave(item) }
    }
    // Where the title stands in the page's content, for the bar to follow (not read in composition).
    val pageAt = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var titleTop by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val titleMark = remember(scroll) {
        Modifier.onGloballyPositioned { title ->
            pageAt[0]?.takeIf { it.isAttached }?.let {
                titleTop = it.localPositionOf(title, Offset.Zero).y.roundToInt() + scroll.value
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().onPlaced { pageAt[0] = it }.background(Tone.background)) {
        val wide = maxWidth > maxHeight
        val density = LocalDensity.current
        val chromeInsets = com.tmplayer.ui.components.topChromeInsets()
        val topInsetPx = chromeInsets.getTop(density)
        val barPx = with(density) { com.tmplayer.ui.components.FloatingChrome.Bar.roundToPx() }
        val artHeight = if (wide) maxHeight * 0.68f else tallBackdropHeight(maxWidth, maxHeight, online = holds.onlineBackdrop)
        val artThresholdPx = (with(density) { artHeight.roundToPx() } - topInsetPx - barPx).coerceAtLeast(1)
        // Under the round buttons of a phone's page, the bar comes as the title reaches their lower
        // edge, however short the page; elsewhere once the art has passed.
        val floating = com.tmplayer.ui.components.usesFloatingChrome()
        val buttonsFootPx = topInsetPx + with(density) { (10.dp + com.tmplayer.ui.components.FloatingChrome.PageButton).roundToPx() }
        val barVisible by remember(scroll, artThresholdPx, buttonsFootPx, floating, tv, firstPaint) {
            androidx.compose.runtime.derivedStateOf {
                !tv && firstPaint && scroll.value > 0 &&
                    scroll.value >= if (floating) titleTop - buttonsFootPx else artThresholdPx
            }
        }
        val title = remember(page.item, page.meta) { headingOf(page.item, page.meta) }
        // Until the first frame only the page's own ground and its way out, while the caches are asked.
        if (firstPaint) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPlayFocus provides page.firstAction) {
                if (wide) CinemaLayout(page, holds, maxHeight, scroll, titleMark) else StackedLayout(page, holds, maxWidth, maxHeight, scroll, titleMark)
            }
        }
        if (com.tmplayer.ui.components.usesFloatingChrome()) {
            if (!tv) {
                com.tmplayer.ui.components.StatusBarShade(with(density) { topInsetPx.toDp() }, Modifier.align(Alignment.TopCenter))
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
            // Sideways the round buttons stand on the bar's centre line, as on the wide page.
            val discDrop = if (wide) 4.dp else 10.dp
            // A phone's pages all leave by the round Back at the top start, so this one does too.
            // A size up here, the page's picture behind it, and matched by the action opposite.
            com.tmplayer.ui.components.FloatingBackButton(
                TmIcons.ArrowBack,
                LocalStrings.current.commonBack,
                onClose,
                Modifier.align(Alignment.TopStart).offset(y = discDrop - 10.dp),
                size = com.tmplayer.ui.components.FloatingChrome.PageButton,
                iconSize = com.tmplayer.ui.components.FloatingChrome.PageButtonIcon,
            )
            topEndAction?.let { action ->
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(chromeInsets)
                        .padding(end = com.tmplayer.ui.components.FloatingChrome.Inset, top = discDrop),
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
                // On TV Back closes the page (as WideDetail does): an X would be a focus trap.
                if (!tv) CloseButton(onClose)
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
    /** [CopyVisit.key]: what the focus and the scroll start over for. */
    val visitKey: String,
    /** [item] with the versions the chat search added ([rememberChatVersions]); only the versions list reads it. */
    val versioned: MediaItem,
    /** How much of the page is composed ([DetailStage]). */
    val stage: Int,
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
private fun CinemaLayout(page: DetailPage, holds: Holds, height: Dp, scroll: ScrollState, titleMark: Modifier) {
    val tv = !isTouch()
    val tvRow = tvRowHere()
    val floatingChrome = com.tmplayer.ui.components.usesFloatingChrome()
    val safeInsets = com.tmplayer.ui.components.LocalTopChromeInsetsOverride.current ?: WindowInsets.safeDrawing
    val episodes = remember { BringIntoViewRequester() }
    val side = if (tvRow) com.tmplayer.ui.theme.Tv.SafeH else if (tv) 56.dp else 28.dp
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
            verticalArrangement = Arrangement.spacedBy(if (tvRow) 16.dp else 20.dp),
        ) {
            if (tvRow) TvHeader(page, holds, unmatched, episodes) else Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = height * 0.68f)
                    .padding(top = if (floatingChrome) com.tmplayer.ui.components.FloatingChrome.TopClearance else if (tv) 40.dp else 28.dp)
                    .revealFromTop(),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
            ) {
                Column(Modifier.fillMaxWidth(0.55f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TitleBlock(page, holds, centered = false, modifier = titleMark)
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
                    Actions(page, holds, onEpisodes = episodesButton(page.item, page.meta, episodes))
                    if (page.stage >= DetailStage.WORDS) {
                        Versions(if (page.item.versions.size > 1) page.versioned else page.item, page.onPickCopy, page.chatTitle, page.copyStarted)
                        TelegramQualityLine(page.item)
                    }
                }
                Spacer(Modifier.height(if (tv) 8.dp else 4.dp))
            }
            // Found by the search after the page was up, where the block above had no list.
            if (!tvRow && page.item.versions.size <= 1) Versions(page.versioned, page.onPickCopy, page.chatTitle, page.copyStarted)
            if (page.stage >= DetailStage.ALL) {
                Box(Modifier.widthIn(max = 720.dp)) { DetailBookmarks(page.bookmarks, page.onOpenBookmark) }
                BelowTheFold(page, holds, unmatched = unmatched, includeInlineFacts = tv && !unmatched, episodesModifier = Modifier.bringIntoViewRequester(episodes), seasonsFirst = tvRow)
                QuietAttributionFooter(page)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    val back = LocalDetailReturn.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(page.visitKey) {
        if (back.tookFocus()) return@LaunchedEffect
        // Play, else the first action or row; retried each frame until something takes focus
        // (the page closing cancels this), not a fixed three tries.
        // With a Play action the Enter fallback waits about 2 s (Play can attach late on a slow
        // box); Enter takes the first focusable in the tree, which is the Synopsis above Play.
        val enterAfter = if (page.firstAction != null) 45 else 3
        var tries = 0
        while (true) {
            val landed = runCatching { page.firstAction?.requestFocus() }.getOrNull() == true ||
                (tries >= enterAfter && focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter))
            if (landed) break
            tries++
            if (tries > 3) kotlinx.coroutines.delay(50) else androidx.compose.runtime.withFrameNanos { }
        }
        kotlinx.coroutines.delay(FOCUS_SETTLE_MS)
        scroll.scrollTo(0)
    }
}

/**
 * The television's first screen, from the top: the logo or name, one line of facts, two lines of
 * description, the one row of actions and the versions, so the rows under it show without scrolling.
 */
@Composable
private fun TvHeader(page: DetailPage, holds: Holds, unmatched: Boolean, episodes: BringIntoViewRequester) {
    Column(Modifier.fillMaxWidth().padding(top = TV_TITLE_TOP).revealFromTop()) {
        Column(Modifier.fillMaxWidth(0.6f)) {
            TitleBlock(page, holds, centered = false, tvRow = true)
        }
        Spacer(Modifier.height(9.dp))
        TvFacts(page, holds, unmatched)
        val syn = synopsisOf(page)
        val story = syn != null || (holds.synopsis && !unmatched)
        if (story) {
            Spacer(Modifier.height(8.dp))
            SynopsisSlot(
                syn,
                waiting = !page.metaState.settled && !holds.expired,
                hold = holds.synopsis && !unmatched,
                style = MaterialTheme.typography.bodyLarge,
                lines = 2,
                // Its focus ground bleeds, so the words stand on the margin.
                modifier = Modifier.offset(x = (-6).dp).widthIn(max = TV_STORY_WIDTH),
            )
        }
        ProtectedNote(page.item, Modifier.padding(top = 8.dp))
        // Two lines of story are 8 dp taller than the design's box for them.
        Spacer(Modifier.height(if (story) 8.dp else 16.dp))
        Actions(page, holds, onEpisodes = episodesButton(page.item, page.meta, episodes))
        if (page.stage >= DetailStage.WORDS && (page.versioned.versions.size > 1 || page.item.qualities.isNotEmpty())) {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Versions(page.versioned, page.onPickCopy, page.chatTitle, page.copyStarted)
                TelegramQualityLine(page.item)
            }
        }
    }
}

/** Year, genres, length, age rating, the time left, then the rating and the quality, on one line. */
@Composable
private fun TvFacts(page: DetailPage, holds: Holds, unmatched: Boolean) {
    val s = LocalStrings.current
    val item = page.item
    val parsed = remember(item) { item.parsedName }
    val eyebrow = listOfNotNull(parsed.episodeCode, page.meta?.episode?.name?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
    val year = parsed.year ?: page.meta?.year.takeIf { holds.yearInFacts }
    val left = resumeLeftSec(page.watched, page.finished, item.durationSec)
    val facts = listOfNotNull(eyebrow.takeIf { it.isNotEmpty() }?.let { Fact(it, accent = true) }) +
        portraitVideoFacts(page, year, unmatched, s) +
        listOfNotNull(left.takeIf { it > 0L }?.let { Fact(s.browseTimeLeft(s.formatter.duration(it)), accent = true) })
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.heightIn(min = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The badges are measured first, so a long line of facts never pushes the rating off.
            Box(Modifier.weight(1f, fill = false)) { FactLine(facts, maxLines = 1) }
            HeroBadgeRow(
                extras = if (unmatched) null else page.extras,
                provider = page.meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb,
                quality = com.tmplayer.data.VideoCopies.qualityLabel(item) ?: MediaFacts.of(item).resolution,
                hold = false,
                waiting = false,
                centered = false,
                modifier = Modifier.heightIn(max = tvBadgeHeight()),
            )
        }
        PiecesMissingLine(item)
    }
}

@Composable
private fun StackedLayout(page: DetailPage, holds: Holds, width: Dp, height: Dp, scroll: ScrollState, titleMark: Modifier) {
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
                        start = 16.dp,
                        end = 16.dp,
                        top = maxOf(backdrop * 0.4f, com.tmplayer.ui.components.FloatingChrome.TopClearance),
                        bottom = if (centered) 8.dp else 0.dp,
                    )
                    .detailTrailing(),
                horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TitleBlock(page, holds, centered = centered, modifier = titleMark)
                // A phone's facts stand on the picture, 20 dp under the title, and the fade ends under them.
                if (centered) Box(Modifier.padding(top = 10.dp).revealFromTop()) { FactsBlock(page, holds, centered = true) }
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
                if (!centered) FactsBlock(page, holds, centered = false)
                Actions(page, holds, onEpisodes = episodesButton(page.item, page.meta, episodes), centered = centered)
                if (page.stage >= DetailStage.WORDS) {
                    // Neither line, no empty slot, which would read as a double gap.
                    if (page.versioned.versions.size > 1 || page.item.qualities.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Versions(page.versioned, page.onPickCopy, page.chatTitle, page.copyStarted)
                            TelegramQualityLine(page.item)
                        }
                    }
                    val syn = synopsisOf(page)
                    if (syn != null || (holds.synopsis && !unmatched)) {
                        SynopsisSlot(syn, waiting = !page.metaState.settled && !holds.expired, hold = holds.synopsis && !unmatched)
                    }
                    ProtectedNote(page.item, if (centered) Modifier.align(Alignment.CenterHorizontally) else Modifier)
                    DetailBookmarks(page.bookmarks, page.onOpenBookmark)
                }
            }
            if (page.stage >= DetailStage.ALL) {
                BelowTheFold(page, holds, unmatched = unmatched, includeInlineFacts = false, episodesModifier = Modifier.bringIntoViewRequester(episodes))
                QuietAttributionFooter(page)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

internal fun headingOf(item: MediaItem, meta: MetaInfo?): String {
    val parsed = item.parsedName
    return meta?.title?.takeIf { it.isNotBlank() }
        ?: parsed.title.ifBlank { item.title }.let { if (' ' in it) it else it.replace(JOINERS, " ") }
}

/** The episode or part over the title in the accent, then the title logo or [com.tmplayer.ui.components.TitleMark]. */
@Composable
private fun TitleBlock(page: DetailPage, holds: Holds, centered: Boolean, modifier: Modifier = Modifier, tvRow: Boolean = false) {
    val item = page.item
    val meta = page.meta
    val parsed = remember(item) { item.parsedName }
    val heading = remember(item, meta) { headingOf(item, meta) }
    val eyebrow = listOfNotNull(
        parsed.episodeCode,
        meta?.episode?.name?.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
    val tv = !isTouch()
    val logoHeight = if (tvRow) TV_LOGO_HEIGHT else if (tv) TITLE_LOGO_HEIGHT_TV else TITLE_LOGO_HEIGHT
    val logoWidth = if (tvRow) TITLE_LOGO_WIDTH else if (tv) TITLE_LOGO_WIDTH_TV else TITLE_LOGO_WIDTH
    val align = if (centered) Alignment.BottomCenter else Alignment.BottomStart
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // On a television the episode leads the facts line, so the logo keeps the top.
        if (eyebrow.isNotEmpty() && !tvRow) {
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
    val parsedYear = remember(page.item) { page.item.titleYear ?: page.item.parsedName.year }
    val matchYear = page.meta?.year.takeIf { parsedYear == null }
    if (centered) {
        val rawFacts = remember(page.item) { MediaFacts.of(page.item) }
        val quality = remember(page.item, rawFacts) {
            com.tmplayer.data.VideoCopies.qualityLabel(page.item) ?: rawFacts.resolution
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
                extras = if (unmatched) null else page.extras,
                provider = page.meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb,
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
private fun ProtectedNote(item: MediaItem, modifier: Modifier = Modifier) {
    if (item.canBeSaved) return
    Text(
        LocalStrings.current.detailProtected,
        style = MaterialTheme.typography.bodySmall,
        color = Tone.muted,
        modifier = modifier
            .clip(RoundedCornerShape(Corner.Small))
            .background(Tone.surfaceHigh)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * Play (or Resume, with no time inside) and its actions in one row: [TvActionRow] on a television,
 * [OneActionRow] elsewhere, with the resume line under it. Everything else is a line of the More sheet.
 */
@Composable
private fun Actions(
    page: DetailPage,
    holds: Holds,
    onEpisodes: (() -> Unit)? = null,
    centered: Boolean = false,
) {
    val s = LocalStrings.current
    val trailers = rememberTrailerLauncher()
    TrailerHost(trailers)
    val online = OnlineMetadata.current
    val trailer = page.extras?.trailer
    val unmatched = (page.metaState.settled || holds.expired) && page.meta == null
    val primary = page.rows.firstOrNull()
    val startOverRow = page.rows.firstOrNull { it.action == DetailAction.StartOver }
    val extrasWaiting = !page.extrasState.settled && !holds.expired
    val heading = remember(page.item, page.meta) { headingOf(page.item, page.meta) }
    val rawFacts = remember(page.item) { MediaFacts.of(page.item) }
    val episodesRow = onEpisodes?.let { DetailRow(DetailAction.Play, s.detailEpisodes, TmIcons.Episodes, onSelect = it) }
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
    // A trailer the extras turned out not to have leaves no gap.
    val model = actionBarModel(page.rows, episodesRow, trailerRow?.takeIf { !it.placeholder || extrasWaiting }, unmatched)
    val fileDetails: @Composable () -> Unit = {
        DetailFacts(page.item, rawFacts, s, overview = null, showSynopsis = false, noBadges = true)
    }
    val side = if (centered) Alignment.CenterHorizontally else Alignment.Start
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = side,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val tvRow = primary != null && tvRowHere()
        val spread = centered && !tvRow && uprightRowHere()
        var moreOpen by remember { mutableStateOf(false) }
        val moreFocus = remember { FocusRequester() }
        // Not state: it is only read as the sheet opens.
        val dropped = remember { arrayListOf<DetailRow>() }
        // What the sheet starts with, before the buttons that left the row.
        var lead = emptyList<DetailRow>()
        if (primary != null) {
            MoreFocusReturn(moreOpen, moreFocus)
            val playLabel = detailPrimaryLabel(primary, page.watched, page.finished, s)
            if (tvRow) {
                // Start over first, where a video is begun.
                // A video of unknown length can be begun too, though no time left is said for it.
                val begun = !page.finished && (page.watched?.positionMs ?: 0L) > 0L
                lead = listOfNotNull(startOverRow.takeIf { begun })
                TvActionRow(
                    playLabel = playLabel,
                    download = model.download,
                    cancel = model.cancel,
                    trailer = model.trailer,
                    watchLater = model.watchLater,
                    watched = model.watched,
                    moreAlways = model.hasMore || lead.isNotEmpty(),
                    playFocus = page.firstAction,
                    moreFocus = moreFocus,
                    onDropped = { gone -> dropped.clear(); dropped.addAll(gone) },
                    onMore = { moreOpen = true },
                    // Under a remote the toast stands above the row, not over the button just pressed.
                    modifier = Modifier.toastFloor(),
                ) {
                    HeroPill(
                        label = playLabel,
                        icon = primary.icon,
                        onClick = primary.onSelect,
                        inRow = true,
                        focusRequester = page.firstAction,
                    )
                }
            } else {
                OneActionRow(
                    playLabel = playLabel,
                    playShort = if (primary.action == DetailAction.Resume) s.commonResume else s.commonPlay,
                    download = model.download,
                    cancel = model.cancel,
                    trailer = model.trailer,
                    watchLater = model.watchLater,
                    watched = model.watched,
                    moreAlways = model.hasMore,
                    moreFocus = moreFocus,
                    onDropped = { gone -> dropped.clear(); dropped.addAll(gone) },
                    onMore = { moreOpen = true },
                    spread = spread,
                    align = side,
                    modifier = if (isTouch()) Modifier else Modifier.playRowEdge().toastFloor(),
                    downloadModifier = Modifier.playIsNextUp(page.firstAction),
                ) { playModifier, label ->
                    HeroPill(
                        label = label,
                        icon = primary.icon,
                        onClick = primary.onSelect,
                        modifier = playModifier.then(if (label.isEmpty()) Modifier.semantics { contentDescription = playLabel } else Modifier),
                        compact = true,
                        focusRequester = page.firstAction,
                    )
                }
            }
            if (moreOpen) {
                DetailMoreSheet(
                    title = heading,
                    rows = lead + dropped + model.more,
                    onDismiss = { moreOpen = false },
                    fileDetails = fileDetails,
                )
            }
        }
        if (centered) {
            ResumeLine(
                page.watched,
                page.finished,
                page.item.durationSec,
                onStartOver = startOverRow?.onSelect,
                centered = true,
            )
        }
        page.rows.firstNotNullOfOrNull { it.status }?.let { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                textAlign = if (centered) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        trailers.unopened?.let { TrailerQr(it, Modifier.padding(vertical = 8.dp)) }
        val why = rememberPosterWhy(page.item, matched = page.meta != null, settled = page.metaState.settled)
        if (why != null && page.meta == null) {
            PosterWhyLine(why, onTurnOn = { online?.setEnabled(true) }, onFix = fixMatchOf(page.rows))
        }
    }
}

/**
 * The Play row ends at its last button: under a remote, Right there stays put rather than jumping
 * diagonally to the bar below.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.playRowEdge(): Modifier = composed {
    if (isTouch()) {
        this
    } else {
        focusProperties {
            exit = { if (it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
        }.focusGroup()
    }
}

/**
 * Under a remote the description's "More" and the Download button next to Play both step to Play,
 * not past it: Down from the description and Up from Download land on [LocalPlayFocus]. Without a
 * Play action, nothing changes.
 */
internal val LocalPlayFocus = androidx.compose.runtime.staticCompositionLocalOf<FocusRequester?> { null }

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.playIsNextUp(play: FocusRequester?): Modifier = composed {
    if (isTouch() || play == null) this else focusProperties { up = play }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.playIsNextDown(play: FocusRequester?): Modifier = composed {
    if (isTouch() || play == null) this else focusProperties { down = play }
}

internal val HEADLINE_ACTIONS = setOf(
    DetailAction.MarkWatched,
    DetailAction.MarkUnwatched,
    DetailAction.AddWatchLater,
    DetailAction.RemoveWatchLater,
    DetailAction.Download,
    DetailAction.DownloadNotAllowed,
    DetailAction.SaveToDownloads,
    DetailAction.InDownloads,
    DetailAction.ResumeDownload,
    DetailAction.CancelDownload,
)

/** The cast, seasons/episodes, and "More like this" below the first screen; no raw file spec clutter on lean/touch pages. */
@Composable
private fun BelowTheFold(
    page: DetailPage,
    holds: Holds,
    unmatched: Boolean,
    includeInlineFacts: Boolean,
    episodesModifier: Modifier = Modifier,
    /** The television's order: seasons and episodes, More like this, then the cast. */
    seasonsFirst: Boolean = false,
) {
    val s = LocalStrings.current
    val item = page.item
    val meta = page.meta
    val extras = page.extras
    val onOpenItem = page.onOpenItem
    val cast: @Composable () -> Unit = {
        when {
            meta != null && extras != null -> MetaCastRow(extras.cast)
            !unmatched && holds.cast && !page.extrasState.settled && !holds.expired -> com.tmplayer.ui.online.MetaCastPlaceholder()
        }
    }
    if (!seasonsFirst) cast()
    SeasonsSection(item, meta, extras, onOpenItem, episodesModifier)
    if (meta != null && extras != null) MoreLikeThisRow(meta, extras, onOpenItem)
    if (seasonsFirst) cast()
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
    val still = com.tmplayer.ui.components.rememberLessMotion()
    // The same focus as the other round TV buttons ([ChooseChatsButton]): the fill and the scale
    // ease over Fast, and the scale is skipped under reduced motion.
    val scale by com.tmplayer.ui.theme.rememberFocusScale(tv && !still && focused, com.tmplayer.ui.theme.focusScale, "pageDiscScale")
    val fillTarget = when {
        focused -> Tone.focusFill
        active -> Tone.hero
        hovered && !tv -> Color.Black.copy(alpha = 0.72f)
        else -> Color.Black.copy(alpha = 0.55f)
    }
    val fill by androidx.compose.animation.animateColorAsState(fillTarget, com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast), label = "pageDiscFill")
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
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .focusRingOnHighContrast(focused, CircleShape)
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

/**
 * The page's visit: [key] is the item opened, and stays through a copy picked on the page
 * ([picking] before the pick, [see] with the item that follows), so only a different video
 * counts as a new page for its first paint, its focus and its scroll.
 */
internal class CopyVisit(first: String) {
    var key: String = first
        private set
    private var last: String = first
    private var picked = false

    fun picking() {
        picked = true
    }

    fun see(id: String) {
        if (id == last) return
        last = id
        if (!picked) key = id
    }

    fun settle() {
        picked = false
    }
}

/** The television page's title: where it begins, how tall a logo is, and how wide the story runs. */
internal val TV_TITLE_TOP = 27.dp
internal val TV_LOGO_HEIGHT = 72.dp
internal val TV_STORY_WIDTH = 532.dp
