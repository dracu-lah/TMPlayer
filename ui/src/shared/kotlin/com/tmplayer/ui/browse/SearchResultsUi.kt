package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.HidingFilter
import com.tmplayer.data.NameInitial
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchKind
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.DrawnLetter
import com.tmplayer.ui.components.NameArt
import com.tmplayer.ui.components.NameArtTile
import com.tmplayer.ui.components.PosterArt
import com.tmplayer.ui.components.ProgressLine
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.WideTitleCard
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.rememberMeta
import com.tmplayer.ui.online.rememberMetaState
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.fillsAsFocus
import com.tmplayer.ui.theme.focusFillOver
import com.tmplayer.ui.theme.focusRing

// The search across every chat as the three platforms draw it (CP73): a result card, the chats
// stacked as avatars, the words for its states. The phone and the desktop use the card as it is;
// the television its poster. Taps, focus and keys are the caller's.

/** A chat's picture in a circle, or in [shape], its first letter where it has none. */
@Composable
fun ChatAvatar(
    chat: ChatBrief?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape? = null,
    sharper: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    // On the television the circle is painted, never clipped: a clip is a layer per avatar there
    // (HX76) and a canvas path clip has jagged edges. Elsewhere the layer is cheap, and it also
    // cuts what the pointer can hit.
    val paint = if (shape == null && Motion.television) CircleShape else RectangleShape
    MediaArt(
        miniThumbnail = chat?.miniThumbnail,
        thumbnailFileId = chat?.photoFileId ?: 0,
        modifier = modifier.size(size).let { if (paint == CircleShape) it else it.clip(shape ?: CircleShape) },
        paintShape = paint,
        sharper = sharper,
    ) {
        // No photo: the chat's own colour with its letter on it, never a grey disc (HX30 a).
        // One glyph only (NameInitial.of never returns two), so the circle can take a letter
        // close to its own height: scaled off the circle's size rather than a fixed style, or an
        // 80dp avatar (the search chat-matches row) was left with the same small letter as a
        // 20dp one (user, 2026-11-01).
        NameArtTile(chat?.title, shape = paint) {
            if (NameInitial.of(chat?.title).isNullOrEmpty()) {
                // No name to take a letter from: a video glyph, never an empty disc.
                Icon(TmIcons.Video, contentDescription = null, tint = NameArt.onLetter, modifier = Modifier.size(size * 0.5f).testTag(AVATAR_GLYPH_TAG))
                return@NameArtTile
            }
            val letter = NameInitial.of(chat?.title).orEmpty()
            val style = MaterialTheme.typography.titleMedium.copy(fontSize = (size.value * 0.4f).coerceIn(11f, 40f).sp)
            // Drawn on the television, where a held Down composes a row of these per jump (HX76).
            if (Motion.television) {
                DrawnLetter(letter, style.copy(color = NameArt.onLetter))
            } else {
                // A picture sized to its disc, not text to read larger: at twice the font the letter outgrew
                // the circle, so it is laid out at font scale 1 (phone audit, 2026-11-25).
                val density = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1f),
                ) {
                    Text(letter, style = style, color = NameArt.onLetter)
                }
            }
        }
    }
}

const val AVATAR_GLYPH_TAG = "avatar-glyph"

/**
 * Up to three of [chatIds]' avatars, overlapping, then "and 4 more": where a video was posted,
 * at a glance. The names are what a screen reader says.
 */
@Composable
fun AvatarStack(
    chatIds: List<Long>,
    chats: Map<Long, ChatBrief>,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    max: Int = 3,
) {
    val s = LocalStrings.current
    val shown = chatIds.take(max)
    val more = chatIds.size - shown.size
    // Each name isolated, so a Hebrew chat between two English ones does not reorder the list.
    val names = chatIds.mapNotNull { chats[it]?.title }.joinToString(", ") { "\u2068$it\u2069" }
    Row(
        modifier.semantics { contentDescription = s.searchInChats(names) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(size + (size * 0.6f) * (shown.size - 1).coerceAtLeast(0)).height(size)) {
            shown.forEachIndexed { index, id ->
                ChatAvatar(
                    chats[id],
                    size,
                    Modifier
                        .offset(x = size * 0.6f * index)
                        .border(1.5.dp, Tone.background, CircleShape),
                )
            }
        }
        val single = shown.singleOrNull()?.let { chats[it]?.title }
        val label = when {
            more > 0 -> s.searchAndMore(more)
            single != null -> "\u2068$single\u2069"
            else -> null
        }
        if (label != null) {
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The facts under a card's title: the year when the title does not already say it, the best
 * picture, the length, and the sizes from the smallest copy to the largest.
 */
fun resultFacts(group: ResultGroup): String {
    val title = GlobalSearch.titleOf(group)
    val year = if (group.isShow) null else (group.lead.titleYear ?: SeriesShelf.episodeOf(group.lead).year)?.toString()?.takeIf { it !in title }
    val episodes = if (group.isShow) L.searchEpisodes(group.episodeCount) else null
    val duration = group.lead.durationSec.takeIf { it > 0 && !group.isShow }?.let(MediaMapper::formatDuration)
    val size = group.sizeRange?.let { range -> L.messages.formatter.sizeSpan(range.first, range.last).ifEmpty { null } }
    return listOfNotNull(year, episodes, if (group.isShow) group.bestQuality else group.leadQuality, duration, size).joinToString("  ·  ")
}

/**
 * The idle search's card (a show, a film or a recently added video): the picture the viewer chose
 * or the match's, as every other title card draws it, else the video's own frame. [showOnly] reads
 * the show's match rather than one episode's.
 */
@Composable
fun SearchBrowseCard(
    item: MediaItem,
    title: String,
    onClick: () -> Unit,
    width: Dp,
    showOnly: Boolean = false,
    kindChip: String? = null,
    copies: Int = 1,
    progress: Float = 0f,
    /** A touch hold: the card's menu, with its haptic and its accessibility action. */
    onLongClick: (() -> Unit)? = null,
) {
    val meta = rememberMetaState(item, showOnly).value
    val own = rememberOwnPosterUrl(item)
    WideTitleCard(
        title = title,
        onClick = onClick,
        onLongClick = onLongClick,
        width = width,
        cover = rememberCover(item),
        backdropUrl = own ?: meta?.backdropUrl ?: meta?.posterUrl,
        video = item,
        meta = meta,
        kindChip = kindChip,
        copies = copies,
        progress = progress,
    )
}

/**
 * 16:9 top result card on a strong title match (T3.49): [WideTitleCard] with kind chip, concise
 * facts, copies line with avatar stack, and a Play button inside; tap opens detail. Unmatched
 * items use their own video frame and [com.tmplayer.ui.components.TitleMark] via [WideTitleCard].
 *
 * [sideBySide] puts the art in half the width with the facts and Play beside it, one grid row
 * tall: on a television the stacked card was taller than the list beside the keyboard, so the
 * rows over it (the count, the titles) were scrolled away. [artModifier] goes on the art, the
 * card's focus target (the remote's return and Page keys).
 */
@Composable
fun TopResultCard(
    group: ResultGroup,
    chats: Map<Long, ChatBrief>,
    progress: (MediaItem) -> Float?,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    sideBySide: Boolean = false,
    artModifier: Modifier = Modifier,
    /** A touch hold on the picture; a remote's keys are the caller's, on [modifier]. */
    onHold: (() -> Unit)? = null,
    /** The picture's most height when [sideBySide], for a screen on its side; unspecified takes half the width. */
    artMaxHeight: Dp = Dp.Unspecified,
) {
    val s = LocalStrings.current
    val item = remember(group) { group.asItem() }
    val title = remember(group) { GlobalSearch.titleOf(group) }
    val facts = remember(group) { resultFacts(group) }
    // A show's card reads the show's match, not one episode's.
    val metaState = rememberMetaState(item, showOnly = group.isShow)
    val meta = metaState.value
    val own = rememberOwnPosterUrl(item)
    val fraction = group.copies.firstNotNullOfOrNull { progress(it) } ?: 0f
    val kindChip = when {
        group.isShow -> s.gridFilterShows
        GlobalSearch.isFilm(group) -> s.searchFilmsHeading
        else -> s.searchVideosHeading
    }
    val art: @Composable (Modifier) -> Unit = { size ->
        WideTitleCard(
            title = title,
            onClick = onClick,
            onLongClick = onHold,
            modifier = size.then(artModifier),
            cover = rememberCover(item),
            backdropUrl = own ?: meta?.backdropUrl ?: meta?.posterUrl,
            video = item,
            meta = meta,
            kindChip = kindChip,
            progress = fraction,
            copies = if (group.isShow) 1 else group.fileCount,
        )
    }
    val factsLine: @Composable () -> Unit = {
        if (facts.isNotEmpty()) {
            Text(facts, style = MaterialTheme.typography.bodySmall, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val files = remember(group.copies) { group.fileCount }
    val copiesChip: @Composable () -> Unit = { if (files > 1 && !group.isShow) CopiesChip(files) }
    val play: @Composable () -> Unit = { TopResultPlay(resume = fraction > 0f, onPlay = onPlay) }
    val card = modifier
        .fillMaxWidth()
        .testTag("search-top-result")
        .clip(RoundedCornerShape(Corner.Large))
        .background(Tone.surface)
        .padding(12.dp)
    if (sideBySide) {
        Row(card, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            art(
                if (artMaxHeight == Dp.Unspecified) Modifier.weight(1f)
                else Modifier.weight(1f, fill = false).widthIn(max = artMaxHeight * CardSize.WideAspect),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                factsLine()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AvatarStack(group.chatIds, chats)
                    copiesChip()
                }
                play()
            }
        }
        return
    }
    Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        art(Modifier.fillMaxWidth())
        factsLine()
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AvatarStack(group.chatIds, chats, Modifier.weight(1f))
            copiesChip()
            play()
        }
    }
}

/**
 * The top card's Play (or Resume). Accent-filled at rest, so on a television focus keeps the fill
 * and draws the flush ring ([focusRing] with `rest`): one indicator, never a focused button that
 * looks like an unfocused one.
 */
@Composable
private fun TopResultPlay(resume: Boolean, onPlay: () -> Unit) {
    val s = LocalStrings.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val rest = Tone.primaryAction
    val shape = ButtonDefaults.shape
    PressButton(
        onClick = onPlay,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) focusFillOver(rest) else rest,
            contentColor = if (focused && !fillsAsFocus(rest)) Tone.onFocusFill else Tone.onPrimaryAction,
        ),
        // The television's 48 dp target; Material's own button is 40.
        modifier = Modifier.testTag("search-top-play").heightIn(min = if (isTouch()) 0.dp else 48.dp).focusRing(focused, shape, rest = rest),
        shape = shape,
        interactionSource = source,
    ) {
        Icon(TmIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (resume) s.commonResume else s.commonPlay)
    }
}

/**
 * One result as a card a list holds (T3.50): a 120 dp 16:9 thumbnail on the start side, then the
 * full title, its facts, the chats it is in and how many copies there are, with watch progress
 * along the thumbnail's foot. [highlighted] is the keyboard's or the remote's selection.
 */
@Composable
fun SearchResultCard(
    group: ResultGroup,
    chats: Map<Long, ChatBrief>,
    progress: (MediaItem) -> Float?,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    posterWidth: Dp = 120.dp,
    /** At the card's end: the phone's Resume button on a result with progress. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    val item = remember(group) { group.asItem() }
    val title = remember(group) { GlobalSearch.titleOf(group) }
    val facts = remember(group) { resultFacts(group) }
    val fraction = group.copies.firstNotNullOfOrNull { progress(it) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.Medium))
            .background(if (highlighted) Tone.focusFill.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResultPoster(item, Modifier.width(posterWidth), fraction)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) {
                Text(facts, style = MaterialTheme.typography.bodySmall, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AvatarStack(group.chatIds, chats, Modifier.weight(1f, fill = false))
                // Files, as the page counts its versions: the same file in two chats is one.
                val files = remember(group.copies) { group.fileCount }
                if (files > 1 && !group.isShow) CopiesChip(files)
                if (group.copies.any { it.onDevice }) {
                    Icon(TmIcons.Download, contentDescription = s.searchOnDevice, tint = Tone.accent, modifier = Modifier.size(14.dp))
                }
                if (group.copies.all { !it.canBeSaved }) {
                    Icon(TmIcons.Lock, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(14.dp))
                }
            }
        }
        trailing?.invoke()
    }
}

/**
 * A result's 16:9 thumbnail (T3.50, T3.53): while metadata is still pending, stays softly blurred
 * and resolves its art at most once so a settled card never swaps art mid-browse.
 */
@Composable
fun ResultPoster(item: MediaItem, modifier: Modifier = Modifier, fraction: Float? = null) {
    val metaState = rememberMetaState(item)
    val own = rememberOwnPosterUrl(item)
    var lockedUrl by remember(item.id) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var resolvedOnce by remember(item.id) { androidx.compose.runtime.mutableStateOf(false) }
    val candidate = own ?: metaState.value?.backdropUrl ?: metaState.value?.posterUrl
    if (!resolvedOnce && (candidate != null || metaState.settled)) {
        lockedUrl = candidate
        resolvedOnce = true
    }
    val pending = !resolvedOnce && !metaState.settled
    PickArt(
        LocalTicked.current,
        modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(Corner.Small)),
        corner = Corner.Small,
        small = true,
    ) {
        com.tmplayer.ui.components.SensitiveShield(item) {
            PosterArt(
                miniThumbnail = item.miniThumbnail,
                thumbnailFileId = item.thumbnailFileId,
                cover = rememberCover(item),
                posterUrl = lockedUrl,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (pending) 0.72f else 1f),
                soften = if (pending && !Motion.television) 6.dp else 0.dp,
                compactCover = true,
                showCoverTitle = false,
            )
        }
        if (fraction != null && fraction > 0f) {
            ProgressLine(fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
        }
    }
}

/** "3 copies", as a small pill. */
@Composable
fun CopiesChip(count: Int, modifier: Modifier = Modifier, onArt: Boolean = false) {
    val s = LocalStrings.current
    Box(
        modifier
            .clip(CircleShape)
            .background(if (onArt) Tone.scrim else Tone.surfaceHigh)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(s.detailVersions(count), style = MaterialTheme.typography.labelSmall, color = if (onArt) Tone.onArt else Tone.text, maxLines = 1)
    }
}

/** A 16:9 result card's shape while the first answer is on its way (T3.50). */
@Composable
fun SearchResultSkeleton(modifier: Modifier = Modifier, posterWidth: Dp = 120.dp) {
    val shimmer = rememberShimmer()
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonBox(shimmer, Modifier.width(posterWidth).aspectRatio(16f / 9f))
        Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonBox(shimmer, Modifier.fillMaxWidth(0.7f).height(14.dp))
            SkeletonBox(shimmer, Modifier.fillMaxWidth(0.5f).height(10.dp))
            SkeletonBox(shimmer, Modifier.width(60.dp).height(16.dp), CircleShape)
        }
    }
}

/** The chip's words for a quality. */
val SearchQuality.label: String get() = tag ?: L.searchFilterAnyQuality

val SearchSort.label: String get() = when (this) {
    SearchSort.BestMatch -> L.searchSortBest
    SearchSort.Newest -> L.searchSortNewest
    SearchSort.BestQuality -> L.searchSortQuality
    SearchSort.Largest -> L.searchSortLargest
}

val SearchChatType.label: String get() = when (this) {
    SearchChatType.All -> L.browseFilterAll
    SearchChatType.Channels -> L.browseFilterChannels
    SearchChatType.Groups -> L.browseFilterGroups
    SearchChatType.People -> L.browseFilterPeople
}

/** What the empty state says a filter hid. */
fun HidingFilter.message(state: GlobalSearchState): String = when (this) {
    HidingFilter.Quality -> L.searchHiddenByQuality(
        state.filters.quality.tag ?: state.query.quality.tag.orEmpty(),
    )
    HidingFilter.SmallClips -> L.searchHiddenBySmall
    HidingFilter.ChatType -> L.searchHiddenByType(state.filters.chatType.label)
    HidingFilter.Archived -> L.searchHiddenByArchived
    HidingFilter.Kind -> L.searchHiddenByKind(state.filters.kind.label)
}

/** The kind tab's words: All, Shows, Films, Videos, Chats (T3.51). */
val SearchKind.label: String get() = when (this) {
    SearchKind.All -> L.browseFilterAll
    SearchKind.Shows -> L.gridFilterShows
    SearchKind.Films -> L.searchFilmsHeading
    SearchKind.Videos -> L.searchVideosHeading
    SearchKind.Chats -> L.searchChatsHeading
}

/**
 * The one line a search says about itself above or in place of its results, or null when the
 * results speak for themselves. Distinguishes signed out, timeout and busy errors (T3.53).
 */
fun searchStatus(state: GlobalSearchState): String? = when {
    state.floodWait > 0 -> L.searchFloodWait(state.floodWait)
    state.offline -> L.searchOffline
    state.error != null -> when (state.errorKind) {
        SearchErrorKind.SignedOut -> L.searchErrorSignedOut
        SearchErrorKind.Timeout -> L.searchErrorTimeout
        SearchErrorKind.Busy -> L.searchErrorBusy
        SearchErrorKind.Other, null -> L.searchFailed(state.error)
    }
    state.tooShort -> L.searchKeepTyping
    // Chosen chats streamed one by one: how far it has got, rather than a spinner with no end.
    state.progress != null -> state.progress?.let { (read, total) -> L.searchProgress(read, total) }
    state.stillSearching -> L.searchStillSearching
    // Counted, so Try again that leaves a chat still refusing says how many are left, rather than
    // the same words as before it was pressed (2026-12-06).
    state.partial && state.slowChats > 0 -> "${failedLine(state)} ${L.searchSlowChats(state.slowChats)}"
    state.partial -> failedLine(state)
    state.slowChats > 0 -> L.searchSlowChats(state.slowChats)
    else -> null
}

/**
 * Returns up to 6 distinct matched TMDB/online titles from already-loaded [known] items (never raw
 * file names), respecting [allowed] (kids lock / added chats), for the rotating search placeholder.
 */
fun matchedPlaceholderTitles(known: List<MediaItem>, allowed: Set<Long>?): List<String> {
    val online = com.tmplayer.online.OnlineMetadata.current ?: return emptyList()
    return known
        .asSequence()
        .filter { com.tmplayer.data.KidsLock.allows(allowed, it.chatId) }
        .mapNotNull { item ->
            val q = com.tmplayer.data.VideoCorrections.queryOf(item) ?: return@mapNotNull null
            (runCatching { online.peek(q) }.getOrNull() as? com.tmplayer.online.MetaResult.Found)?.info?.title
        }
        .distinct()
        .take(6)
        .toList()
}

/**
 * Rotating placeholder that cycles up to 3 matched TMDB titles once and then rests on the default
 * hint (T3.53). Static under Reduce motion, TalkBack, kids lock or history-off.
 */
@Composable
fun rememberRotatingSearchPlaceholder(
    defaultHint: String,
    matchedTitles: List<String>,
    staticOnly: Boolean,
    stepMs: Long = 3_500L,
): String {
    val s = LocalStrings.current
    val examples = remember(matchedTitles) { com.tmplayer.data.SearchSuggestions.rotatingExamples(matchedTitles, max = 3) }
    var shown by remember(defaultHint, examples, staticOnly) { androidx.compose.runtime.mutableStateOf(defaultHint) }
    androidx.compose.runtime.LaunchedEffect(defaultHint, examples, staticOnly) {
        if (staticOnly || examples.isEmpty()) {
            shown = defaultHint
            return@LaunchedEffect
        }
        for (title in examples) {
            shown = s.searchTryPlaceholder(title)
            kotlinx.coroutines.delay(stepMs)
        }
        shown = defaultHint
    }
    return shown
}

/** "Other kinds have results" with a single tap to switch back to All (T3.53). */
@Composable
fun OtherKindsHint(onShowAll: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Row(
        modifier.fillMaxWidth().testTag("search-other-kinds").padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        Text(s.searchOtherKinds, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
        PressOutlinedButton(onClick = onShowAll, modifier = Modifier.testTag("search-show-all-kinds")) {
            Text(s.searchShowAllKinds)
        }
    }
}

private fun failedLine(state: GlobalSearchState): String =
    if (state.failedChats > 0) L.searchFailedChats(state.failedChats) else L.searchSomeFailed

/**
 * Whether the status line offers Try again: a failure, offline, chats that failed or were too
 * slow. Not while the next chats are being read: that read is still adding to the list.
 */
fun searchRetryable(state: GlobalSearchState): Boolean =
    state.error != null || state.offline || (!state.busy && !state.loadingMore && (state.partial || state.slowChats > 0))

/**
 * How far a streamed search has got, 0 to 1, for a thin bar over the results; null when it is
 * not streaming chats or has nothing listed yet (the skeleton says it then).
 */
fun searchProgressFraction(state: GlobalSearchState): Float? {
    val (read, total) = state.progress ?: return null
    if (total <= 0) return null
    return (read.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * The count line over the videos, "23 videos in 6 chats" (EG-F8), or null while nothing is listed
 * or the typing has not settled. While Telegram is still being asked and every card came from
 * what this device already knew, it says so: "From your recent chats". The same on the phone,
 * the television, the desktop and the web.
 */
fun searchCountLine(state: GlobalSearchState): String? {
    if (state.settling && !state.recentOnly) return null
    if (state.recentOnly) return L.searchFromRecent
    val tally = state.tally ?: return null
    return L.searchCount(tally.videos, tally.chats)
}

/**
 * [now], changed at most once per [everyMs]: the words of a line in a polite live region (the
 * search's progress and count), so a screen reader is told once a second at most, never once per
 * chat that answers, and the line does not flicker as chats stream in. [immediate] (the search
 * has ended) says the final words at once.
 */
@Composable
fun rememberThrottled(now: String?, immediate: Boolean = false, everyMs: Long = 1_000L): String? {
    var said by remember { androidx.compose.runtime.mutableStateOf(now) }
    var saidAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    // Each change waits out what is left of the second since the last announcement; a newer
    // change replaces it, so the newest words are said, once a second at most, and nothing runs
    // once the words stop changing.
    // A line that comes or goes does so at once: only changes of its words wait.
    androidx.compose.runtime.LaunchedEffect(now) {
        val wait = saidAt + everyMs - System.currentTimeMillis()
        if (!immediate && now != null && said != null && wait > 0) kotlinx.coroutines.delay(wait)
        said = now
        saidAt = System.currentTimeMillis()
    }
    return if (immediate) now else said
}
