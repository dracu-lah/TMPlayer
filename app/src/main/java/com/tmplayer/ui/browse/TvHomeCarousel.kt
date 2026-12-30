package com.tmplayer.ui.browse

import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.theme.focusRingOnHighContrast
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.CompositingStrategy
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
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.withFrameMillis
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.rememberFeaturedMetaState
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.rememberReducedMotion

/**
 * The television's featured carousel at the top of Home: the same newest five different films,
 * shows and videos in the starred chats as the phone's ([FeaturedCarousel],
 * [com.tmplayer.data.HomeFeatured]), one picture at a time across the whole width of the page and
 * up behind its [header], with its name and Play and Details at the start, the phone's order.
 *
 * Made for a remote and a 1 GB stick rather than a finger:
 * - One page is composed at a time: no pager. A turn cross-fades the picture, brings the words in
 *   after it and glides the page's tint ([HeroTurn]); only the next page's picture is held ahead,
 *   and a page whose picture does not come is passed over ([HeroPictures]).
 * - Play and Details stay put while the pages change under them, so the remote never loses its
 *   place. Left on Play goes back a page, Right on Details goes on a page (both round the ends),
 *   Right on Play and Left on Details move between the two buttons; OK on Play plays; Down goes
 *   to the rows and Up from them comes back to the button the remote was on.
 * - One thing says "the remote is here": the focused button's bright fill. Unfocused, Play is a
 *   calm tint ([HeroPill] `calm`), so it never reads as selected while the remote is in a row.
 *   Where the carousel is stands at the end of the buttons' line ([TvCarouselPager]).
 * - It moves on by itself every [Motion.HeroAdvanceMs] on every device, also with the remote resting
 *   on Play (where Home opens), but not on Details, not with something over it ([active]) and never
 *   with motion off or spoken feedback on. No page turns within [KEY_HOLD_MS] of a key or while OK is held, so OK plays
 *   what is on screen. After [IDLE_MS] with no key pressed on Home ([idle]) it stops on the page it
 *   is on, so a television left on Home is not decoding a new picture for hours.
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
    /** Told each time a page's picture is asked for, with the page's key: what a test counts. */
    onPictureAsked: (String) -> Unit = {},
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
    /** False while Home holds the carousel composed but scrolled away: it keeps what it had and fetches nothing. */
    inView: Boolean = true,
) {
    var headerPx by remember { mutableIntStateOf(0) }
    // The pages as they were when last in sight: a refill behind the viewer's back asks for no picture.
    val inSight = remember { arrayOf(picks) }
    if (inView) inSight[0] = picks
    @Suppress("NAME_SHADOWING")
    val picks = inSight[0]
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
            // Its shimmer is an endless animation: none while nobody can see it.
            if (inView) TvFeaturedSkeleton(start, Modifier.matchParentSize())
            return@Box
        }
        val s = LocalStrings.current
        val count = picks.size
        val latest by rememberUpdatedState(picks)
        // The page up, by key, so a carousel that refills stays on the page being looked at.
        var currentKey by remember { mutableStateOf(picks.first().key) }
        val index = picks.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
        val still = rememberReducedMotion() || Motion.reduced
        // TalkBack on a television explores by the remote, not by touch: a page turning under it is read out every time.
        val auto = count > 1 && !still && !rememberSpokenFeedback() && !Motion.lowEnd &&
            // "Reduce animations" (Subtle) and a weak box standing still: only the remote turns the page.
            !Motion.level.reduced && !Motion.still
        val turn = rememberHeroTurn(currentKey, rememberHeroTurnMotion())
        // The page drawn: the one before until the veil is up, the one the remote is on after.
        val shownIndex = picks.indexOfFirst { it.key == turn.shownKey }.takeIf { it >= 0 } ?: index
        val pick = picks[index]
        val shown = picks[shownIndex]
        val pictured = picks.firstOrNull { it.key == turn.pictureKey } ?: shown
        // The page whose logo and neighbours are held ready: it rests with the picture while a key is
        // held. Nothing of another page is fetched or decoded while a turn runs, which a 1 GB stick
        // cannot do beside the fade: no prefetch of every page here, unlike the phone's.
        val restIndex = picks.indexOfFirst { it.key == turn.loadKey }.coerceAtLeast(0)
        // The page the carousel turns to next by itself, its picture decoded ahead.
        val pictures = rememberHeroPictures(picks)
        val keysOfPages = remember(picks) { picks.map { it.key } }
        // The logos of the page up, the next and the one before are the hero's own to keep.
        val logos = remember { com.tmplayer.ui.online.HeroLogoHold() }
        // The page come to rest on, none while a key is held: a neighbour's wait starts from there.
        val rest = turn.loadKey.takeUnless { turn.hurrying }
        for (index in listOf(0, 1, count - 1).map { (restIndex + it) % count }.distinct()) {
            // The page up at once; a neighbour once the turn is over, as its picture is.
            key(picks[index].key) { HoldPageLogo(picks[index], logos, now = index == restIndex, rest = rest) }
        }
        if (count > 1) {
            val next = pictures.next(keysOfPages, currentKey)
            val nextPick = picks.firstOrNull { it.key == next }
            // With reduced motion or a screen reader too: Right turns the page there as well.
            if (!turn.hurrying && nextPick != null) {
                key(next) { PrepareNextHeroPicture(nextPick, chatTitle, pictures) }
            }
        }
        // Worked out from the page the remote is on at the press, not the one last composed, so no
        // press of a held key is lost.
        val go: (Int, androidx.compose.ui.input.key.KeyEvent) -> Unit = { way, event ->
            // Read off separately: on iOS the native event is no KeyEvent, and stand-ins answer.
            turn.pressed(event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.eventTime)
            val now = latest
            val at = now.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
            now.getOrNull((at + way).mod(now.size.coerceAtLeast(1)))?.let {
                turn.way = way
                currentKey = it.key
            }
        }
        // Whether the remote is on Play or Details. Read only by [CarouselTurns]: read here, the
        // first Down from Play to the rows composed the whole carousel again, its page, its buttons
        // and its dots, in the frame the remote moved (Mi TV, 2026-10-23).
        val focusedIn = remember { mutableStateOf(false) }
        val onDetailsHeld = remember(spot) { derivedStateOf { focusedIn.value && spot.intValue == 1 } }
        val keys = idle ?: remember { HomeIdle() }
        // The time the page up has stood, 0 to 1: drawn by its pill and read nowhere else.
        val progress = remember { mutableFloatStateOf(0f) }
        CarouselTurns(
            pageKey = currentKey,
            focusedDetails = onDetailsHeld,
            active = active,
            auto = auto,
            count = count,
            idle = idle,
            keys = keys,
            progress = progress,
            nextReady = {
                // The page after the one up now, found in the pages as they are now: they may have
                // refilled while this page stood. Null until its picture is in.
                val now = latest.map { it.key }
                pictures.next(now, currentKey)?.takeIf { pictures.isReady(it) }
            },
            onTurn = { next ->
                turn.way = 1
                turn.held = false
                currentKey = next
            },
        )

        // Every page's logo, on the disk and small in memory before a quick turn reaches it.
        com.tmplayer.ui.online.WarmHeroLogos(remember(picks) { picks.map { it.item to it.isShow } }, restIndex, rest, logos)

        androidx.compose.runtime.CompositionLocalProvider(com.tmplayer.ui.online.LocalHeroLogoHold provides logos) {
            TvHeroPage(
                pick = shown,
                pictured = pictured,
                turn = turn,
                chatTitle = chatTitle,
                watch = watch,
                start = start,
                barred = header != null,
                onPictureAsked = onPictureAsked,
                modifier = Modifier.matchParentSize(),
            )
        }

        // What Play starts, worked out as the phone's page does.
        val series = pick.series
        val showProgress = remember(series, watch) { series?.let { watch.progress(it) } }
        val episode = series?.let { showProgress?.next ?: it.episodes.firstOrNull() }
        val playItem = playTarget(pick, watch)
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

        // The page on screen: during a turn's veil the labels are already the next one's.
        val onScreen = { latest.firstOrNull { it.key == turn.shownKey } ?: pick }
        // The remote's way back in from the rows (Up) or the top bar: onto the button it was on.
        val playRequester = playFocus ?: remember { androidx.compose.ui.focus.FocusRequester() }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = start, bottom = BUTTONS_FOOT)
                .onFocusChanged { focusedIn.value = it.hasFocus }
                .onPreviewKeyEvent {
                    keys.key(it)
                    false
                }
                .focusProperties { enter = { if (spot.intValue == 1) detailsFocus else playRequester } }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroPill(
                label = playLabel,
                onClick = {
                    val item = playTarget(onScreen(), watch)
                    onPlay(item, chatTitle(item.chatId))
                },
                // See-through until the remote is on it: the one bright fill on Home is the focused one.
                hero = true,
                modifier = Modifier.focusRequester(playRequester)
                    .onFocusChanged { if (it.isFocused) spot.intValue = 0 }
                    .warmUpOnIntent(playItem)
                    .onPreviewKeyEvent { event ->
                        // Back a page, round to the last from the first (as Right on Details goes
                        // round the other way): one press turns the page, the place stays.
                        if (event.type == KeyEventType.KeyDown && event.key == back && count > 1) {
                            go(-1, event)
                            true
                        } else {
                            false
                        }
                    },
            )
            TvDetailsPill(
                label = s.detailOpenDetails,
                onClick = { onDetails(onScreen()) },
                modifier = Modifier.focusRequester(detailsFocus)
                    .onFocusChanged { if (it.isFocused) spot.intValue = 1 }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == forward && count > 1) {
                            go(1, event)
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        // Which page is up, at the end of the buttons' line, in from the side as far as they are.
        // Only a mark, not a stop: Left on Play and Right on Details already turn the pages.
        TvCarouselPager(
            count = count,
            current = index,
            progress = if (auto) ({ progress.floatValue }) else null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                // The dots' own 4 dp of target room hangs past the safe area, so the last dot ends on it.
                .padding(end = maxOf(end, Tv.SafeH) - PAGER_HANG, bottom = BUTTONS_FOOT)
                .height(HERO_PILL_HEIGHT),
        )
    }
}

/**
 * Where the carousel is, drawn for a sofa: the page up a wide pill among ten-foot dots, filling with its time.
 * Nothing here takes the remote; its description says "Page 2 of 5" for a screen reader. Nothing at
 * all for a carousel of one page.
 */
@Composable
internal fun TvCarouselPager(count: Int, current: Int, modifier: Modifier = Modifier, progress: (() -> Float)? = null) {
    if (count < 2) return
    val s = LocalStrings.current
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = s.homeFeaturedPage(current + 1, count)
            liveRegion = LiveRegionMode.Polite
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarouselDots(count = count, current = current, large = true, progress = progress)
    }
}

/** What Play starts for [pick]: the video, or the episode of the show the viewer is up to. */
private fun playTarget(pick: FeaturedPick, watch: SeriesWatch): MediaItem {
    val series = pick.series ?: return pick.item
    val shown = watch.progress(series)
    val episode = shown.next ?: series.episodes.firstOrNull() ?: return pick.item
    return watch.pick(episode, shown)
}

/**
 * The carousel's clock: it fills [progress] over [Motion.HeroAdvanceMs] while [active] and the remote is
 * not on Details ([focusedDetails]), then turns the page once no key is fresh or held ([keys]), and
 * stops once [idle] says nobody has pressed a key for a while. A composable of its own so the remote
 * coming and going composes only this, not the page.
 */
@Composable
private fun CarouselTurns(
    pageKey: String,
    focusedDetails: State<Boolean>,
    active: Boolean,
    auto: Boolean,
    count: Int,
    idle: HomeIdle?,
    keys: HomeIdle,
    progress: MutableFloatState,
    nextReady: () -> String?,
    onTurn: (String) -> Unit,
) {
    val paused = focusedDetails.value || !active
    // Changes only when the pages stop for want of a key and when the next key comes.
    val resting = idle?.resting == true
    // The carousel coming back into view (the player closed, a sheet gone, the remote off Details)
    // counts as the viewer being here: the wait for a key starts again from now. An OK whose release
    // went to what covered Home is let go of too.
    LaunchedEffect(paused, idle) {
        if (!paused) {
            keys.release()
            idle?.touched()
        }
    }
    LaunchedEffect(keys) {
        snapshotFlow { keys.presses }.collectLatest {
            delay(KEY_HOLD_MS)
            keys.cool()
        }
    }
    val dwell = remember { HeroDwell() }
    val stepMs = rememberHeroDwellStepMs(large = true)
    val progressKey = remember { arrayOfNulls<String>(1) }
    val turn by rememberUpdatedState(onTurn)
    val ready by rememberUpdatedState(nextReady)
    LaunchedEffect(pageKey, paused, auto, count, resting, stepMs) {
        // A new page starts its time from empty; a pause keeps it where it stopped.
        if (progressKey[0] != pageKey || progress.floatValue >= 1f) {
            progress.floatValue = 0f
            progressKey[0] = pageKey
            dwell.reset()
        }
        if (!auto || paused || resting) {
            dwell.hold(progress, stepMs)
            return@LaunchedEffect
        }
        dwell.run(progress, stepMs)
        if (idle != null && idle.quietFor() >= IDLE_MS) {
            // Nobody has pressed a key for a while: stay on this page, and give it a whole
            // turn once a key starts the pages again.
            progress.floatValue = 0f
            idle.rest()
            return@LaunchedEffect
        }
        // Held while a key is fresh or down, and until the next page's picture is in.
        turn(snapshotFlow { if (keys.hot || keys.okHeld) null else ready() }.filterNotNull().first())
    }
}

/**
 * A turn from the page drawn to the page the remote is on: the picture starts cross-fading at once
 * ([pictureKey]), the words follow [HeroTurnMotion.wordsLagMs] later ([shownKey]) and fade in. A
 * held key's repeat, or a key within [HERO_HURRY_MS] of the last ([pressed]), cuts instead, and a
 * hurried turn loads no picture until the key has rested [HERO_REST_MS].
 */
@androidx.compose.runtime.Stable
internal class HeroTurn(key: String) {
    /** The page whose words and buttons are up. */
    var shownKey by mutableStateOf(key)

    /** The page whose picture is up or cross-fading in: a little ahead of [shownKey]. */
    var pictureKey by mutableStateOf(key)

    /** The page whose picture and logo are loaded: [pictureKey] once a held key has rested. */
    var loadKey by mutableStateOf(key)

    /** How many pages have been drawn: a new visit every time one is. */
    var visit by mutableIntStateOf(0)

    /** A key is held or hurried: nothing is loaded until it rests. */
    var hurrying by mutableStateOf(false)

    /** The words' alpha, 0 to 1. */
    val words = Animatable(1f)

    /** The side the page turns from: 1 the end, -1 the start. */
    var way = 1
    var lastAt = Long.MIN_VALUE / 2

    /**
     * The press that asked for this turn is a repeat, or came within [HERO_HURRY_MS] of the one
     * before. Known at the press: a held key repeats only after 400 to 500 ms.
     */
    var held = false
    private var pressAt = Long.MIN_VALUE / 2

    /** A press of the remote that turns the page. */
    fun pressed(repeatCount: Int, eventTime: Long) {
        held = repeatCount > 0 || eventTime - pressAt < HERO_HURRY_MS
        pressAt = eventTime
    }
}

@Composable
internal fun rememberHeroTurn(key: String, motion: HeroTurnMotion): HeroTurn {
    val turn = remember { HeroTurn(key) }
    LaunchedEffect(key, motion) {
        // Also a turn taken back before the words were swapped: nothing is left faded or waiting.
        if (key == turn.shownKey) {
            turn.pictureKey = key
            turn.loadKey = key
            turn.hurrying = false
            turn.words.snapTo(1f)
            return@LaunchedEffect
        }
        val now = withFrameMillis { it }
        val hurried = turn.held || now - turn.lastAt < HERO_HURRY_MS
        turn.lastAt = now
        fun swap() {
            turn.shownKey = key
            turn.visit++
        }
        turn.hurrying = hurried
        turn.pictureKey = key
        if (hurried) {
            turn.words.snapTo(1f)
            swap()
            delay(HERO_REST_MS)
            turn.loadKey = key
            turn.hurrying = false
        } else {
            turn.loadKey = key
            // The new words are composed once the picture's fade is over: composing them beside it
            // drops the fade's frames on a stick.
            if (motion.moves) turn.words.animateTo(0f, Motion.settle(motion.pictureMs))
            if (motion.wordsMs > 0) {
                turn.words.snapTo(0f)
                swap()
                turn.words.animateTo(1f, Motion.settle(motion.wordsMs))
            } else {
                turn.words.snapTo(1f)
                swap()
            }
        }
    }
    return turn
}

/**
 * A page's match and logo, ready before the turn and held after it: [now] for the page up, else
 * [HERO_PREPARE_AFTER_MS] after the carousel came to [rest]. Once held it stays, so a neighbour that becomes the page up starts
 * nothing again.
 */
@Composable
private fun HoldPageLogo(pick: FeaturedPick, logos: com.tmplayer.ui.online.HeroLogoHold, now: Boolean, rest: String?) {
    var due by remember { mutableStateOf(now) }
    LaunchedEffect(now, rest) {
        if (!now && !due) {
            if (rest == null) return@LaunchedEffect
            delay(HERO_PREPARE_AFTER_MS)
        }
        due = true
    }
    if (due || now) com.tmplayer.ui.online.HoldHeroLogo(rememberFeaturedMetaState(pick).value, logos)
}

/** The next page's picture, decoded and its colour read, before the turn. */
@Composable
private fun PrepareNextHeroPicture(next: FeaturedPick, chatTitle: (Long) -> String, pictures: HeroPictures) {
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val drawn = tvHeroPictureWidth(window)
    PrepareHeroPicture(next, chatTitle(next.item.chatId), rememberFeaturedMetaState(next).value, drawn, pictures)
}

/** The page drawn: its picture and its words. */
@Composable
private fun TvHeroPage(
    /** The page whose words are up. */
    pick: FeaturedPick,
    /** The page whose picture is up: [pick], or the one about to be. */
    pictured: FeaturedPick,
    turn: HeroTurn,
    chatTitle: (Long) -> String,
    watch: SeriesWatch,
    start: Dp,
    /** The top bar stands over the hero's picture (no notice above it). */
    barred: Boolean,
    onPictureAsked: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val item = pick.item
    val chat = chatTitle(item.chatId)
    val series = pick.series
    // A show's backdrop rather than one episode's still: the page stands for the whole show.
    // Keyed: kept across pages, the answer of the page before stood for one frame, and its logo stayed.
    val metaState = key(pick.key) { rememberFeaturedMetaState(pick) }
    val load = !turn.hurrying && turn.loadKey == turn.pictureKey
    val meta = metaState.value
    val pictureMeta = if (pictured.key == pick.key) meta else key(pictured.key) { rememberFeaturedMetaState(pictured) }.value
    val source = rememberHeroSource(pictured, chatTitle(pictured.item.chatId), pictureMeta)
    val cover = source.cover
    LaunchedEffect(load, pictured.key) { if (load) onPictureAsked(pictured.key) }
    val title = remember(pick) { series?.title?.ifBlank { null } ?: pick.loneEpisode?.title ?: SeriesShelf.tileTitle(item) }
    val described = remember(pick, chat, s) { featuredFacts(pick, title, chat, s) }
    val ground = Tone.background
    val pageGround = remember { mutableStateOf(ground) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.semantics { contentDescription = listOf(title, described).filter { it.isNotBlank() }.joinToString(". ") }) {
        TvHeroBackdrop(source, cover, load, pageGround, barred, Modifier.fillMaxSize(), onPictured = HomeFirstPaint::markReady)
        val leftSec = remember(pick, watch) { watch.leftSec(pick) }
        val progress = remember(pick, watch) {
            val point = if (series != null) {
                (watch.progress(series).next ?: series.episodes.firstOrNull())?.let { watch.pointOf(it) }
            } else {
                watch.point(item)
            }
            point?.fraction
        }
        key(pick.key) {
            TvHeroWords(
                pick, meta.takeIf { load }, title, leftSec, progress, start,
                topLimit = if (barred) TV_BAR_HEIGHT + LOGO_BAR_GAP else NOTICE_TOP,
                visit = turn.visit,
                first = turn.visit == 0,
                settled = metaState.settled && load,
                logoMeta = meta,
                load = load,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val shown = turn.words.value
                        alpha = shown
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        // In from the side turned to; going out it only fades.
                        translationX = if (turn.shownKey == turn.pictureKey) turn.way * (if (rtl) -1f else 1f) * WORDS_SHIFT.toPx() * (1f - shown) else 0f
                    },
            )
        }
    }
}

/** The foot of the picture, and of the veil over it, as a share of the width: 459 on 960. */
private const val PICTURE_FOOT_SHARE = 459f / 960f

/**
 * The words over Play and Details: the title's logo or name, the facts and the description, stacked
 * from [BUTTONS_FOOT] up ([HeroStack]). A part known to be absent has no place; a part not known yet
 * keeps one for the whole visit, so nothing on the page moves as answers arrive.
 */
@Composable
internal fun TvHeroWords(
    pick: FeaturedPick,
    meta: com.tmplayer.online.MetaInfo?,
    title: String,
    leftSec: Long?,
    progress: Float?,
    start: Dp,
    topLimit: Dp,
    visit: Int,
    first: Boolean,
    modifier: Modifier = Modifier,
    extras: com.tmplayer.online.MetaExtras? = com.tmplayer.ui.online.rememberMetaExtras(meta),
    settled: Boolean = meta != null,
    /** The match the logo is for, known even while the pages are turned quickly and [meta] is held back. */
    logoMeta: com.tmplayer.online.MetaInfo? = meta,
    /** False while the pages are turned quickly: the logo shows what is in memory and loads nothing. */
    load: Boolean = true,
) {
    val s = LocalStrings.current
    val facts = remember(pick, meta, extras, s, leftSec, progress) { heroFacts(pick, meta, extras, s, leftSec, progress) }
    val overview = meta?.overview?.trim().orEmpty()
    // Fixed at the visit's first frame.
    val unknown = remember(visit) { !settled }
    // Fixed too: a description arriving in the interface's marked script would otherwise move the words over it.
    val marked = remember(visit) { heroMarked(s.detailOpenDetails + title + overview) }
    val logo = com.tmplayer.ui.online.rememberHeroLogo(
        logoMeta,
        settled,
        if (first) com.tmplayer.ui.online.HERO_LOGO_FIRST_WAIT_MS else com.tmplayer.ui.online.HERO_LOGO_TURN_WAIT_MS,
        visit,
        load,
    )
    BoxWithConstraints(modifier) {
        HeroStack(
            title = title,
            logo = logo,
            facts = facts,
            description = overview,
            reservedLines = if (unknown) 2 else 0,
            reserveFacts = unknown,
            marked = marked,
            bottom = maxHeight - BUTTONS_FOOT - HERO_PILL_HEIGHT - HERO_STEP,
            topLimit = topLimit,
            modifier = Modifier.align(Alignment.TopStart).padding(start = start).fillMaxHeight().width(HERO_FACTS_WIDTH),
        )
    }
}

/**
 * Details beside Play: a quieter grey fill so Play leads (user, 2026-11-02, replacing the
 * 2026-11-01 same-fill rule); no scale and no ring, a fill swap to [Tone.focusFill] alone carries focus, the
 * same as [HeroPill] beside it.
 */
@Composable
internal fun TvDetailsPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val fill by animateColorAsState(if (focused) Tone.focusFill else Tone.text.copy(alpha = HERO_DETAILS_ALPHA), Motion.standard(Motion.Fast), label = "detailsFill")
    val ink by animateColorAsState(if (focused) Tone.onFocusFill else Tone.text, Motion.standard(Motion.Fast), label = "detailsInk")
    Row(
        modifier
            .widthIn(min = HERO_HOME_MIN_WIDTH, max = HERO_HOME_MAX_WIDTH)
            .heightIn(min = HERO_PILL_HEIGHT)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(fill)
            .focusRingOnHighContrast(focused, CircleShape)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = HERO_HOME_SIDE_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(TmIcons.Info, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = ink, maxLines = 1)
    }
}

/** The carousel's frame while the starred chats are still being asked: the stack's places and the buttons', shimmering. */
@Composable
private fun TvFeaturedSkeleton(start: Dp, modifier: Modifier = Modifier) {
    val shimmer = rememberShimmer()
    Box(modifier) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = start, bottom = BUTTONS_FOOT),
            verticalArrangement = Arrangement.spacedBy(HERO_STEP),
        ) {
            SkeletonBox(shimmer, Modifier.width(HERO_BLOCK_WIDTH).height(HERO_BLOCK_HEIGHT), RoundedCornerShape(Corner.Medium))
            SkeletonBox(shimmer, Modifier.width(220.dp).height(12.dp), RoundedCornerShape(Corner.Small))
            SkeletonBox(shimmer, Modifier.width(360.dp).height(36.dp), RoundedCornerShape(Corner.Small))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonBox(shimmer, Modifier.width(HERO_HOME_MIN_WIDTH).height(HERO_PILL_HEIGHT), CircleShape)
                SkeletonBox(shimmer, Modifier.width(HERO_HOME_MIN_WIDTH).height(HERO_PILL_HEIGHT), CircleShape)
            }
        }
    }
}

/** Where the hero ends: 65 per cent of the window, between these, the first row's cards standing under it. */
internal const val TV_HERO_END_SHARE = 0.652f
internal val TV_HERO_END_MIN = 300.dp
internal val TV_HERO_END_MAX = 352.dp

/**
 * How tall the carousel is under its heading in a window [windowHeight] tall. Worked out from the
 * window alone, never measured, so it is the same in the first frame and after the pages arrive and
 * the hero never jumps.
 */
internal fun tvFeaturedHeight(windowHeight: Dp): Dp =
    (windowHeight * TV_HERO_END_SHARE).coerceIn(TV_HERO_END_MIN, TV_HERO_END_MAX) - TV_BAR_HEIGHT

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

    /** Counts the keys, so a wait after one starts again with the next. */
    var presses by mutableIntStateOf(0)
        private set

    /** A key within [KEY_HOLD_MS]: no page turns under it. */
    var hot by mutableStateOf(false)
        private set

    /** OK is down: the page under it is the one it plays. */
    var okHeld by mutableStateOf(false)
        private set

    /** A key on Home, down or up. */
    fun key(event: androidx.compose.ui.input.key.KeyEvent) {
        touched()
        okHeld = event.type == KeyEventType.KeyDown && event.key in OK_KEYS
        hot = true
        presses++
    }

    /** The last key is [KEY_HOLD_MS] old. */
    fun cool() {
        hot = false
    }

    /** An OK whose release never reached Home. */
    fun release() {
        okHeld = false
    }
}

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)

/** How long after a key the pages hold still. */
internal const val KEY_HOLD_MS = 3_000L

/** The buttons' foot above the hero's end, and the least room between the top bar and a logo. */
internal val BUTTONS_FOOT = 4.dp
private val PAGER_HANG = 4.dp
private val LOGO_BAR_GAP = 3.dp
private val NOTICE_TOP = 12.dp

/** A key this soon after the last is a key held or hurried: the page cuts and loads once it rests. */
internal const val HERO_HURRY_MS = 350L
internal const val HERO_REST_MS = 150L
private val WORDS_SHIFT = 12.dp
