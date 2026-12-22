package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.focusRingOnHighContrast
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import com.tmplayer.ui.components.EDGE_SHARE
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.components.EdgeBackdrop
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.components.MarkBox
import com.tmplayer.ui.online.rememberFeaturedMetaState
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberReducedMotion

/**
 * The television's featured carousel at the top of Home: the same newest five different films,
 * shows and videos in the starred chats as the phone's ([FeaturedCarousel],
 * [com.tmplayer.data.HomeFeatured]), one picture at a time across the whole width of the page and
 * up behind its [header], with its name and Play and Details at the start, the phone's order.
 *
 * Made for a remote and a 1 GB stick rather than a finger:
 * - One page is composed at a time, cross-faded to the next: no pager, so only one picture is
 *   fetched and held, a w1280 backdrop decoded ARGB_8888 (1280 x 720 x 4, about 3.7 MB; 8 MB at 1920).
 * - Play and Details stay put while the pages change under them, so the remote never loses its
 *   place. Left on Play goes back a page, Right on Details goes on a page (both round the ends),
 *   Right on Play and Left on Details move between the two buttons; OK on Play plays; Down goes
 *   to the rows and Up from them comes back to the button the remote was on.
 * - One thing says "the remote is here": the focused button's bright fill. Unfocused, Play is a
 *   calm tint ([HeroPill] `calm`), so it never reads as selected while the remote is in a row.
 *   Where the carousel is stands beside the buttons ([TvCarouselPager]): dots and "2 / 5".
 * - It moves on by itself every [Motion.HeroAdvanceMs] only while the remote is elsewhere on Home and
 *   nothing is over it ([active]), and never with motion off. After [IDLE_MS] with no key pressed
 *   on Home ([idle]) it stops on the page it is on, so a television left on Home is not decoding a
 *   new picture every few seconds for hours, and the next key starts it again.
 * - It is [height] tall from the first frame, a stand-in shimmering until the pages arrive, so
 *   Home never jumps.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun TvFeaturedCarousel(
    picks: List<FeaturedPick>?,
    height: Dp,
    start: Dp,
    end: Dp,
    watch: SeriesWatch,
    chatTitle: (Long) -> String,
    active: Boolean,
    onPlay: (MediaItem, String) -> Unit,
    onDetails: (FeaturedPick) -> Unit,
    modifier: Modifier = Modifier,
    /** The page's heading, standing on the picture's top; null leaves it to the page. */
    header: (@Composable () -> Unit)? = null,
    /** On Play, for Down from the TV top bar. */
    playFocus: androidx.compose.ui.focus.FocusRequester? = null,
    /** When the remote was last pressed on Home; null keeps the pages moving for as long as [active]. */
    idle: HomeIdle? = null,
    /** On Details, for putting the remote back on it after the rows or the player. */
    detailsFocus: androidx.compose.ui.focus.FocusRequester = remember { androidx.compose.ui.focus.FocusRequester() },
    /**
     * Which banner button the remote was last on (0 Play, 1 Details), held by Home so it outlives
     * this item when the list scrolls it away: Up from the rows goes back to that button.
     */
    spot: androidx.compose.runtime.MutableIntState = remember { mutableIntStateOf(0) },
) {
    var headerPx by remember { mutableIntStateOf(0) }
    // Home gives the carousel the whole width to the screen's edge, as a backdrop should have;
    // the heading on it keeps the safe area at its end, as the rows below do.
    Box(modifier.fillMaxWidth()) {
        // The heading's height and the picture's own make the carousel's size; everything else is
        // laid over that, so the picture runs up behind the heading.
        // The heading and the picture's height in one column: the carousel has its whole size in
        // its first frame (a measured spacer was a frame late, and Home jumped), and the heading is
        // drawn over the picture by its zIndex.
        Column(Modifier.fillMaxWidth().zIndex(1f)) {
            if (header != null) Box(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) { header() }
            Spacer(Modifier.fillMaxWidth().height(height))
        }
        if (picks.isNullOrEmpty()) {
            TvFeaturedSkeleton(start, Modifier.matchParentSize())
            return@Box
        }
        val s = LocalStrings.current
        val count = picks.size
        val latest by rememberUpdatedState(picks)
        // The page up, by key, so a carousel that refills stays on the page being looked at.
        var currentKey by remember { mutableStateOf(picks.first().key) }
        val index = picks.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
        val pick = picks[index]
        // Every page's title logo looked up, fetched and decoded ahead, from the page up on, so a
        // turn shows the next page's logo at once.
        com.tmplayer.ui.online.PrefetchTitleLogos(remember(picks) { picks.map { it.item to it.isShow } }, index)
        val go: (Int) -> Unit = { to -> latest.getOrNull(((to % count) + count) % count)?.let { currentKey = it.key } }

        val still = rememberReducedMotion() || Motion.reduced
        val auto = count > 1 && !still
        // Whether the remote is on Play or Details. Read only by [CarouselTurns]: read here, the
        // first Down from Play to the rows composed the whole carousel again, its page, its buttons
        // and its dots, in the frame the remote moved (Mi TV, 2026-10-23).
        val focusedIn = remember { mutableStateOf(false) }
        CarouselTurns(
            pageKey = currentKey,
            focusedIn = focusedIn,
            active = active,
            auto = auto,
            count = count,
            idle = idle,
            onTurn = {
                // The page after the one up now, found in the pages as they are now: they may have
                // refilled while this page stood.
                val now = latest
                if (now.isNotEmpty()) {
                    val at = now.indexOfFirst { it.key == currentKey }
                    currentKey = now[(at + 1).mod(now.size)].key
                }
            },
        )

        // The heading's height for the page's fades and its title's room, read where they are laid
        // out and drawn: handed over as a number, the heading's first measure composed the page
        // again a frame after Home appeared.
        val headerFade: () -> Float = remember(header != null) { if (header != null) ({ headerPx.toFloat() }) else ({ 0f }) }
        // A page turns at once on a television: no two pages drawn together for a fade.
        Crossfade(targetState = pick, animationSpec = if (Motion.television) androidx.compose.animation.core.snap() else Motion.standard(), label = "tvFeatured", modifier = Modifier.matchParentSize()) { shown ->
            // The heading's words over any picture: a fade from the top, deeper than the heading,
            // under the page's own words.
            TvFeaturedArt(shown, chatTitle, watch, start = start, headerFade = headerFade, roomy = tvHeroRoomy(height))
        }

        // What Play starts, worked out as the phone's page does.
        val series = pick.series
        val showProgress = remember(series, watch) { series?.let { watch.progress(it) } }
        val episode = series?.let { showProgress?.next ?: it.episodes.firstOrNull() }
        val playItem = if (series != null && episode != null && showProgress != null) watch.pick(episode, showProgress) else pick.item
        val playLabel = if (series != null && episode != null && showProgress != null) {
            seriesPlayLabel(episode.code, watch.pointOf(episode), showProgress.watched > 0, withTimeLeft = false)
        } else if (pick.loneEpisodeCode != null) {
            // A lone episode on its show's page: Resume or Play names the episode, as a show's page does.
            seriesPlayLabel(pick.loneEpisodeCode.orEmpty(), watch.point(pick.item), anyWatched = false, withTimeLeft = false)
        } else if ((watch.point(pick.item)?.positionMs ?: 0L) > 0L) {
            s.commonResume
        } else {
            s.commonPlay
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
        val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight

        // The remote's way back in from the rows (Up) or the top bar: onto the button it was on.
        val playRequester = playFocus ?: remember { androidx.compose.ui.focus.FocusRequester() }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = start, bottom = PAGE_PAD)
                .onFocusChanged { focusedIn.value = it.hasFocus }
                .focusProperties { enter = { if (spot.intValue == 1) detailsFocus else playRequester } }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroPill(
                label = playLabel,
                onClick = { onPlay(playItem, chatTitle(playItem.chatId)) },
                // Calm until the remote is on it: the one bright fill on Home is the focused one.
                calm = true,
                modifier = Modifier.focusRequester(playRequester)
                    .onFocusChanged { if (it.isFocused) spot.intValue = 0 }
                    .warmUpOnIntent(playItem)
                    .onPreviewKeyEvent { event ->
                        // Back a page, round to the last from the first (as Right on Details goes
                        // round the other way): one press turns the page, the place stays.
                        if (event.type == KeyEventType.KeyDown && event.key == back && count > 1) {
                            go(index - 1)
                            true
                        } else {
                            false
                        }
                    },
            )
            TvDetailsPill(
                label = s.detailOpenDetails,
                onClick = { onDetails(pick) },
                modifier = Modifier.focusRequester(detailsFocus)
                    .onFocusChanged { if (it.isFocused) spot.intValue = 1 }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == forward && count > 1) {
                            go(index + 1)
                            true
                        } else {
                            false
                        }
                    },
            )
            // Which page is up, beside the buttons where the eyes are: ten-foot dots and "2 / 5".
            // Only a mark, not a stop: Left on Play and Right on Details already turn the pages.
            TvCarouselPager(count = count, current = index, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/**
 * Where the carousel is, drawn for a sofa: the page up a wide pill among ten-foot dots, and the
 * number of it and of all ("2 / 5") in type. Nothing here takes the remote; the page's own
 * description says "Page 2 of 5" for a screen reader. Nothing at all for a carousel of one page.
 */
@Composable
internal fun TvCarouselPager(count: Int, current: Int, modifier: Modifier = Modifier) {
    if (count < 2) return
    val s = LocalStrings.current
    Row(
        modifier.clearAndSetSemantics { contentDescription = s.homeFeaturedPage(current + 1, count) },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarouselDots(count = count, current = current, large = true)
        Text(
            "${current + 1} / $count",
            style = MaterialTheme.typography.titleSmall,
            color = Tone.text,
            maxLines = 1,
        )
    }
}

/**
 * The carousel's clock: it turns the page every [Motion.HeroAdvanceMs] while [active] and the remote is not
 * on Play or Details ([focusedIn]), and stops once [idle] says nobody has pressed a key for a
 * while. A composable of its own so the remote coming and going composes only this, not the page.
 */
@Composable
private fun CarouselTurns(
    pageKey: String,
    focusedIn: androidx.compose.runtime.State<Boolean>,
    active: Boolean,
    auto: Boolean,
    count: Int,
    idle: HomeIdle?,
    onTurn: () -> Unit,
) {
    val paused = focusedIn.value || !active
    // Changes only when the pages stop for want of a key and when the next key comes.
    val resting = idle?.resting == true
    // The carousel coming back into view (the player closed, a sheet gone, the remote off it)
    // counts as the viewer being here: the wait for a key starts again from now.
    LaunchedEffect(paused, idle) { if (!paused) idle?.touched() }
    // The time a page has stood, kept as a number rather than animated: nothing draws it, and
    // an animation woke the main thread every frame of the seven seconds.
    val spent = remember { longArrayOf(0L) }
    val progressKey = remember { arrayOfNulls<String>(1) }
    val turn by rememberUpdatedState(onTurn)
    LaunchedEffect(pageKey, paused, auto, count, resting) {
        // A new page starts its time from empty; a pause keeps it where it stopped.
        if (progressKey[0] != pageKey) {
            spent[0] = 0L
            progressKey[0] = pageKey
        }
        if (!auto || paused || resting) return@LaunchedEffect
        val began = System.currentTimeMillis()
        try {
            kotlinx.coroutines.delay((Motion.HeroAdvanceMs - spent[0]).coerceAtLeast(0L))
        } finally {
            spent[0] += System.currentTimeMillis() - began
        }
        if (idle != null && idle.quietFor() >= IDLE_MS) {
            // Nobody has pressed a key for a while: stay on this page, and give it a whole
            // turn once a key starts the pages again.
            spent[0] = 0L
            idle.rest()
            return@LaunchedEffect
        }
        turn()
    }
}

/** A page's picture, the fades that let its words read, and the name at its start. */
@Composable
private fun TvFeaturedArt(pick: FeaturedPick, chatTitle: (Long) -> String, watch: SeriesWatch, start: Dp, headerFade: () -> Float, roomy: Boolean) {
    val s = LocalStrings.current
    val item = pick.item
    val leftSec = remember(pick, watch) { watch.leftSec(pick) }
    val series = pick.series
    val chat = chatTitle(item.chatId)
    // A show's backdrop rather than one episode's still: the page stands for the whole show.
    val metaState = rememberFeaturedMetaState(pick)
    val meta = metaState.value
    val cover = rememberCover(item, chat)
    // An uploader's advert on the cover is not the hero's picture: the generated cover stands in, and a provider's art still wins.
    val promo = com.tmplayer.ui.components.rememberIsPromoCover(item.miniThumbnail, item.thumbnailFileId, item.thumbnailKey)
    // The picture the viewer chose for this video ("Fix this video"), where there is no wide one.
    val ownPoster = com.tmplayer.ui.browse.rememberOwnPosterUrl(item).takeIf { !pick.isShow }
    val source = remember(item, meta?.wideUrl, meta?.posterUrl, ownPoster, cover, promo) {
        if (promo) BackdropSource(null, 0, cover, meta?.wideUrl, ownPoster ?: meta?.posterUrl, gated = item) else BackdropSource(item.miniThumbnail, item.thumbnailFileId, cover, meta?.wideUrl, ownPoster ?: meta?.posterUrl, gated = item)
    }
    val title = remember(pick) { series?.title?.ifBlank { null } ?: pick.loneEpisode?.title ?: SeriesShelf.tileTitle(item) }
    val facts = remember(pick, chat, s) { featuredFacts(pick, title, chat, s) }
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = listOf(title, facts).filter { it.isNotBlank() }.joinToString(". ") },
    ) {
        // The picture at the end, melting into the page at its start and foot, so the words at the
        // start and the heading above stand on the page itself; the clock and the account at the
        // heading's end stand on a glow of the page's colour.
        EdgeBackdrop(
            source,
            Modifier.fillMaxSize(),
            // The picture melts into the page's ground towards the top, across the whole width, so
            // every item of the top bar reads over it in every theme.
            topFadePx = { headerFade() * BAR_FADE_REACH },
            overhang = com.tmplayer.ui.components.EDGE_OVERHANG,
            onPictured = HomeFirstPaint::markReady,
        )
        // Over Play and Details: the title's logo where TMDB has one, the facts line and the
        // overview, as the desktop's page.
        TvHeroWords(
            pick, meta, title, leftSec, start, headerFade, roomy,
            Modifier.align(Alignment.BottomStart),
            settled = metaState.settled,
        )
    }
}

/**
 * The words over Play and Details: the title's logo where TMDB has one (the name in type until
 * then and otherwise), the facts line, the scores and the overview. Stands at [start], the same
 * edge as the buttons under it and the rows below, with no extra inset of its own. Never higher
 * than [TITLE_TOP_GAP] under the top bar: a tall logo over two lines of overview climbed to the
 * bar's foot and read as part of it (user, 2026-10-23), where Netflix and Google TV keep the title
 * block clear in the picture's lower part. The overview takes whole lines of whatever height is left
 * ([wholeLinesOnly]) and goes altogether when not one fits, so no line is ever drawn cut at the
 * foot (2026-12-08: the Signal page's description showed half a line ending in an ellipsis).
 */
@Composable
internal fun TvHeroWords(
    pick: FeaturedPick,
    meta: com.tmplayer.online.MetaInfo?,
    title: String,
    leftSec: Long?,
    start: Dp,
    headerFade: () -> Float,
    roomy: Boolean,
    modifier: Modifier = Modifier,
    extras: com.tmplayer.online.MetaExtras? = com.tmplayer.ui.online.rememberMetaExtras(meta),
    settled: Boolean = meta != null,
) {
    // The words stop growing at 1.3 times the font, as the pills' do ([HeroPill]): the hero is a
    // fixed share of the window, and a title and a description at twice the size had no room.
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale.coerceAtMost(HERO_WORDS_MAX_SCALE)),
    ) {
    Column(
        modifier
            .fillMaxWidth(TEXT_SHARE)
            .padding(start = start, bottom = PAGE_PAD + HERO_LARGE_HEIGHT + TITLE_GAP)
            // The room above, as padding would keep it, worked out as the column is measured.
            .layout { measurable, constraints ->
                val top = (headerFade().toDp() + if (roomy) TITLE_TOP_GAP else TITLE_TOP_GAP_SHORT).roundToPx().coerceAtLeast(0)
                val placeable = measurable.measure(constraints.offset(vertical = -top))
                layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height + top)) {
                    placeable.place(0, top)
                }
            },
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        com.tmplayer.ui.online.TitleArt(
            meta,
            maxWidth = TV_LOGO_MAX_WIDTH,
            maxHeight = if (roomy) TV_LOGO_MAX_HEIGHT else TV_LOGO_SHORT_HEIGHT,
            settled = settled,
            name = title,
            markBox = if (roomy) MarkBox.Hero else MarkBox.Detail,
            maxLines = if (roomy) 2 else 1,
        )
        // Ten-foot sizes: the marks at 24 dp (16 dp is a phone's), two lines for them so none is
        // clipped, three of the overview where the hero has the room for them.
        FeaturedInfo(pick, meta, overviewLines = if (roomy) 3 else 2, scoreLogoHeight = 24.dp, scoreLines = if (roomy) 2 else 1, leftSec = leftSec, extras = extras)
    }
    }
}

/** The most the hero's words grow with the system font. */
private const val HERO_WORDS_MAX_SCALE = 1.3f

/**
 * Details beside Play: a quieter grey fill so Play leads (user, 2026-11-02, replacing the
 * 2026-11-01 same-fill rule); no scale and no ring, a fill swap to [Tone.focusFill] alone carries focus, the
 * same as [HeroPill] beside it.
 */
@Composable
internal fun TvDetailsPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val fill by animateColorAsState(if (focused) Tone.focusFill else Tone.surfaceHigh, Motion.standard(Motion.Fast), label = "detailsFill")
    val ink by animateColorAsState(if (focused) Tone.onFocusFill else Tone.text, Motion.standard(Motion.Fast), label = "detailsInk")
    Row(
        modifier
            .widthIn(min = com.tmplayer.ui.browse.HERO_TV_MIN_WIDTH)
            .heightIn(min = com.tmplayer.ui.browse.HERO_LARGE_HEIGHT)
            .clip(CircleShape)
            .background(fill)
            .focusRingOnHighContrast(focused, CircleShape)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = com.tmplayer.ui.browse.HERO_TV_SIDE_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(TmIcons.Info, contentDescription = null, tint = ink, modifier = Modifier.size(com.tmplayer.ui.browse.HERO_TV_ICON))
        Text(label, style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = ink, maxLines = 1)
    }
}

/** The carousel's frame while the starred chats are still being asked: the same size, shimmering. */
@Composable
private fun TvFeaturedSkeleton(start: Dp, modifier: Modifier = Modifier) {
    val shimmer = rememberShimmer()
    Box(modifier) {
        SkeletonBox(
            shimmer,
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(EDGE_SHARE)
                .fillMaxHeight()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithCache {
                    // Never quite erased at the start, where the words go, visible towards the end
                    // edge: the same reach and floor as the real picture's own start fade
                    // ([com.tmplayer.ui.components.EDGE_SHARE] and its start fade, both private to
                    // EdgeBackdrop.kt), so the stand-in does not flash a different fade than the
                    // picture that replaces it.
                    val across = if (layoutDirection == LayoutDirection.Rtl) {
                        Brush.horizontalGradient(0f to Color.Black, 0.28f to Color.Black, 1f to Color.Black.copy(alpha = 0.18f))
                    } else {
                        Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.18f), 0.72f to Color.Black, 1f to Color.Black)
                    }
                    val down = Brush.verticalGradient(0f to Color.Black, 0.6f to Color.Black, 1f to Color.Transparent)
                    onDrawWithContent {
                        drawContent()
                        drawRect(across, blendMode = BlendMode.DstIn)
                        drawRect(down, blendMode = BlendMode.DstIn)
                    }
                },
            RectangleShape,
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = start, bottom = PAGE_PAD),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SkeletonBox(shimmer, Modifier.width(280.dp).height(28.dp), RoundedCornerShape(8.dp))
            SkeletonBox(shimmer, Modifier.width(180.dp).height(14.dp), RoundedCornerShape(7.dp))
            SkeletonBox(shimmer, Modifier.padding(top = 6.dp).width(160.dp).height(48.dp), CircleShape)
        }
    }
}

/**
 * The most the carousel is under its heading on a television, and what it was before the hero was
 * cut to about 55 percent of the window (user, 2026-11-25: Continue watching sat under a hero that
 * took three quarters of the screen). 328 dp, not 280: at 280 the logo, facts, two lines of marks
 * and Play left room for two lines of the overview, which Compose ellipsizes at on the Mi TV (HX55,
 * 2026-11-03), so the third line had no room. A shorter hero ([tvFeaturedHeight]) shows two lines.
 */
internal val TV_FEATURED_HEIGHT = 328.dp

/** The least the carousel is under its heading: Play, the title or its logo, the facts and two lines of overview. */
internal val TV_FEATURED_MIN_HEIGHT = 232.dp

/** What share of the window the heading and the carousel together take: the hero is about 55 percent of the height. */
internal const val TV_HERO_SHARE = 0.55f

/**
 * How tall the carousel is under its heading in a window [windowHeight] tall: the heading and the
 * carousel together take [TV_HERO_SHARE] of it, between [TV_FEATURED_MIN_HEIGHT] and
 * [TV_FEATURED_HEIGHT]. Worked out from the window alone, never measured, so it is the same in the
 * first frame and after the pages arrive and the hero never jumps; the first row's title and its
 * cards then stand whole under it instead of being covered.
 */
internal fun tvFeaturedHeight(windowHeight: Dp): Dp =
    (windowHeight * TV_HERO_SHARE - TV_BAR_HEIGHT).coerceIn(TV_FEATURED_MIN_HEIGHT, TV_FEATURED_HEIGHT)

/** Whether a hero this tall has room for three lines of overview, else it shows two. */
internal fun tvHeroRoomy(height: Dp): Boolean = height >= TV_FEATURED_HEIGHT - 24.dp

/** How long without a key on Home before the pages stop moving by themselves: about eight turns. */
private const val IDLE_MS = 60_000L

/**
 * When a key was last pressed on the television's Home, for its carousel to stop turning once
 * nobody is there ([TvFeaturedCarousel]). The time is a plain number, so a key press costs no
 * composition; only [resting] is state, and it changes twice in an idle spell, when the pages stop
 * and when the next key comes.
 */
@androidx.compose.runtime.Stable
internal class HomeIdle {
    @Volatile
    private var lastKeyAt = android.os.SystemClock.uptimeMillis()

    /** Whether the pages have stopped for want of a key. */
    var resting by mutableStateOf(false)
        private set

    /** A key on Home, or the carousel back in view: the wait starts again. */
    fun touched() {
        lastKeyAt = android.os.SystemClock.uptimeMillis()
        if (resting) resting = false
    }

    /** How long since the last key, in milliseconds. */
    fun quietFor(): Long = android.os.SystemClock.uptimeMillis() - lastKeyAt

    /** The pages stop until the next [touched]. */
    fun rest() {
        resting = true
    }
}

/** The inset of the words and the buttons from the picture's edge. */
private val PAGE_PAD = 16.dp

/** The share of the width the name and facts may take, over the start's fade. */
private const val TEXT_SHARE = 0.6f

/** Between the name and Play: the hero is the name and its two buttons. */
private val TITLE_GAP = 8.dp

/**
 * How far down the picture fades in from the top under the TV top bar, as a share of the bar's
 * height: just past the bar itself, not deep into the picture (user, 2026-11-01: a deeper reach,
 * together with the fade running to the page's own colour outright, read as a heavy cap over the
 * top of the picture; [com.tmplayer.ui.components.EdgeBackdrop] now also keeps this fade short of
 * solid at its own deepest point).
 */
private const val BAR_FADE_REACH = 1.2f

/** The most a title logo takes over the television's carousel. */
private val TV_LOGO_MAX_WIDTH = 340.dp
private val TV_LOGO_MAX_HEIGHT = 56.dp

/** On the shorter hero the logo gives up 16 dp, so the overview keeps its two lines. */
private val TV_LOGO_SHORT_HEIGHT = 40.dp

/** The least room between the TV top bar and the carousel's title block. */
private val TITLE_TOP_GAP = 32.dp

/** The same on the shorter hero, where every dp counts. */
private val TITLE_TOP_GAP_SHORT = 8.dp

