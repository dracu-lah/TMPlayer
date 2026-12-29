package com.tmplayer.ui.online

import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.runCatchingInterruptible
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.overhang
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.components.rememberGlideRoom
import com.tmplayer.ui.components.EdgeStep
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.theme.focusEdge
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.tmplayer.ui.components.scrimDismiss
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NameInitial
import com.tmplayer.i18n.Messages
import com.tmplayer.i18n.Translator
import com.tmplayer.online.askedByViewer
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.KnownTitle
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaPerson
import com.tmplayer.online.onePerName
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.withProviderScore
import androidx.compose.ui.text.font.FontWeight
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.online.MetaTrailer
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.TrailerRoute
import com.tmplayer.online.TrailerRules
import com.tmplayer.ui.auth.QrCode
import com.tmplayer.ui.browse.DetailRowFacts
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The detail page's extras in Compose, shared by the phone, the television and the desktop: the
 * facts line, the cast, the trailer and "More like this". Like the rest of this package, each
 * piece draws nothing while lookups are off, before the answer arrives, or when the provider had
 * nothing, so the page is the page it was without them.
 *
 * Memory on a 1 GB television: the cast is ten faces at most, fetched at TMDB's w185 and decoded
 * at the size they are drawn; none is fetched until its row is on screen, and the lazy row only
 * composes the faces in view. "More like this" is worked out only once its place is on screen.
 */

/** The extras for [info], once asked for; null while off, before they arrive, or with no match. */
@Composable
fun rememberMetaExtras(info: MetaInfo?): MetaExtras? = rememberMetaExtrasState(info, infoSettled = true).value

/**
 * [rememberMetaExtras], with whether the answer is in ([MetaState.settled]). Without [info] they
 * are settled once [infoSettled] is (no match, so no extras to come). An answer kept from before
 * the scores were asked for is the value at once and not settled until the scores have been asked.
 */
@Composable
fun rememberMetaExtrasState(info: MetaInfo?, infoSettled: Boolean): MetaState<MetaExtras> {
    info ?: return MetaState(null, infoSettled)
    val online = OnlineMetadata.current ?: return MetaState(null, true)
    val settings by online.settings.collectAsState()
    if (!settings.enabled) return MetaState(null, true)
    val language by Translator.active.collectAsState()
    val known = remember(info.provider, info.kind, info.id, language.tag) { online.peekExtras(info) }
    val done = known?.scoresAsked == true
    // An anime AniList lists no seasons for: its run, counted straight through, comes from the
    // episode guide (T11) and is laid in the extras so every page lists it as it lists a TMDB show's.
    val anime = info.provider == MetaProvider.AniList && info.kind == MetaKind.Show
    val peeked = known?.let { if (anime) online.peekAnimeExtras(info, it) else it }
    val extras by produceState(MetaState(peeked, done && (!anime || online.peekAnimeGuide(info) != null)), info.provider, info.kind, info.id, language.tag) {
        value = MetaState(peeked, done && (!anime || online.peekAnimeGuide(info) != null))
        // An answer kept from before the scores were asked for is shown at once, then refreshed with them.
        // An unavailable answer counts as settled for layout while waiting for the next network epoch.
        var base: MetaExtras? = if (done) known else null
        if (!done) {
            online.epoch.untilKnown(
                ask = { withContext(Dispatchers.IO) { runCatching { askedByViewer { online.extras(info) } }.getOrNull() } },
                unknown = { it == null },
                answer = { got ->
                    val candidate = got ?: known
                    base = candidate
                    if (!anime || candidate == null) value = MetaState(candidate, true)
                },
            )
        }
        val resolved = base ?: return@produceState
        if (!anime) return@produceState
        if (online.peekAnimeGuide(info) != null) {
            value = MetaState(online.peekAnimeExtras(info, resolved), true)
            return@produceState
        }
        // The page waits a moment for the guide so its first paint already lists the run; a slow
        // answer lands when it comes, and each source asked so far is kept, so nothing is asked twice.
        value = MetaState(resolved, false)
        val quick = withTimeoutOrNull(ANIME_GUIDE_WAIT_MS) { withContext(Dispatchers.IO) { runCatchingCancellable { online.animeExtras(info, resolved) }.getOrNull() } }
        if (quick != null) {
            value = MetaState(quick, true)
            return@produceState
        }
        value = MetaState(resolved, true)
        value = MetaState(withContext(Dispatchers.IO) { runCatchingCancellable { online.animeExtras(info, resolved) }.getOrNull() } ?: resolved, true)
    }
    return extras
}

/**
 * "Drama, Crime  ·  56 min  ·  5 seasons  ·  TV-MA", or null with nothing to say. The scores are
 * not in it: [NamedScores] draws them under it. A page whose own
 * facts line already says the length or the number of seasons leaves them out here
 * ([runtime], [seasons] false), so neither is said twice.
 */
fun metaFactsLine(extras: MetaExtras, s: Messages, runtime: Boolean = true, seasons: Boolean = true): String? = listOfNotNull(
    extras.genres.take(3).joinToString(", ").ifBlank { null },
    extras.runtimeMin?.takeIf { runtime }?.let { s.formatter.duration(it * 60L) },
    extras.seasons?.takeIf { seasons }?.let { s.metadataSeasons(it) },
    com.tmplayer.online.CertificationText.readable(extras.certification, s.detailRatingAdults, s.detailRatingEveryone),
).joinToString("  ·  ").ifBlank { null }

/** "Directed by …" for a film, "Created by …" for a show, or null. */
fun metaPeopleLine(extras: MetaExtras, s: Messages): String? = when {
    extras.directors.isNotEmpty() -> s.metadataDirectedBy(extras.directors.joinToString(", "))
    extras.creators.isNotEmpty() -> s.metadataCreatedBy(extras.creators.joinToString(", "))
    else -> null
}

/**
 * The facts line, the scores under it, and the director or creators. [runtime] false leaves the
 * length out, for a page that has already said the file's own.
 */
@Composable
fun MetaFactsLines(extras: MetaExtras?, modifier: Modifier = Modifier, maxLines: Int = 2, runtime: Boolean = true) {
    extras ?: return
    val s = LocalStrings.current
    val facts = metaFactsLine(extras, s, runtime = runtime)
    val people = metaPeopleLine(extras, s)
    val scored = MetaScore.detailPick(extras.withProviderScore(MetaProvider.Tmdb).scores).isNotEmpty()
    if (facts == null && people == null && !scored) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        facts?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = maxLines, overflow = TextOverflow.Ellipsis) }
        if (scored) NamedScores(extras, maxLines = maxLines)
        people?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = maxLines, overflow = TextOverflow.Ellipsis) }
    }
}

/** The one rating of [extras] as [StarRating]; nothing, no gap, when there is none. */
@Composable
fun RatingLine(
    extras: MetaExtras,
    modifier: Modifier = Modifier,
    provider: MetaProvider = MetaProvider.Tmdb,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val score = remember(extras, provider) { MetaScore.rating(extras.withProviderScore(provider).scores) }
    StarRating(score ?: return, modifier, style)
}

/** The scores a title's page names ([MetaScore.detailPick]), as plain text; nothing when there is none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NamedScores(
    extras: MetaExtras,
    modifier: Modifier = Modifier,
    provider: MetaProvider = MetaProvider.Tmdb,
    centered: Boolean = false,
    maxLines: Int = 1,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val s = LocalStrings.current
    val scores = remember(extras, provider) { MetaScore.detailPick(extras.withProviderScore(provider).scores) }
    if (scores.isEmpty()) return
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Space.X3, if (centered) Alignment.CenterHorizontally else Alignment.Start),
        maxLines = maxLines,
    ) {
        for (score in scores) {
            val (value, spoken) = DetailRowFacts.scoreText(score, s) ?: continue
            Text(
                "${scoreSiteName(score.source)} $value",
                Modifier.semantics { contentDescription = spoken },
                style = style,
                color = Tone.text,
                maxLines = 1,
            )
        }
    }
}

/** One rating everywhere: a star and the figure out of ten, no site's name or mark; the screen reader hears both. */
@Composable
fun StarRating(
    score: MetaScore,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelLarge,
    ink: Color = Tone.text,
) {
    val s = LocalStrings.current
    val value = score.outOfTen ?: return
    val spoken = DetailRowFacts.scoreText(score, s)?.second.orEmpty()
    Row(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(Space.X1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(com.tmplayer.ui.icons.TmIcons.Star, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(with(LocalDensity.current) { style.fontSize.toDp() }))
        Text(s.formatter.decimal(value, 1), style = style, color = ink, maxLines = 1)
    }
}

/**
 * [meta]'s one card score ([MetaScore.cardPick]) from what is already on this device, or null: no
 * lookup, no placeholder. The state behind [CardScore], shared with the detail rows.
 */
@Composable
fun rememberCardScore(meta: MetaInfo?): MetaScore? {
    meta ?: return null
    val online = OnlineMetadata.current ?: return null
    val settings by com.tmplayer.ui.components.rememberMetaSettings(online)
    if (!settings.enabled) return null
    val known = remember(meta) { online.peekCardScore(meta) }
    val score by produceState(known?.score, meta) {
        if (known == null) value = withContext(Dispatchers.IO) { runCatching { online.cachedCardScore(meta) }.getOrNull() }
    }
    return score
}

/**
 * A card's one rating in a small dark pill for the corner of a poster or a tile: only from what is
 * already on this device ([OnlineMetadata.cachedCardScore]), never a lookup per card, and nothing
 * at all, no placeholder, when none is kept. [meta] is the card's match, or null for none.
 */
@Composable
fun CardScore(meta: MetaInfo?, modifier: Modifier = Modifier, compact: Boolean = false) {
    val shown = rememberCardScore(meta) ?: return
    StarRating(
        shown,
        modifier
            // A rounded fill, not a clip layer per card, as the tiles' other badges.
            .background(com.tmplayer.ui.components.TileBadgeFill, CircleShape)
            .padding(horizontal = if (compact) Space.X1 else Space.X2, vertical = Space.X1),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        ink = Color.White,
    )
}

/** Brand names stay as the sites write them, in every language. */
private fun scoreSiteName(source: ScoreSource): String = when (source) {
    ScoreSource.Imdb -> "IMDb"
    ScoreSource.RottenTomatoes -> "Rotten Tomatoes"
    ScoreSource.Metacritic -> "Metacritic"
    ScoreSource.Tmdb -> "TMDB"
    ScoreSource.AniList -> "AniList"
    ScoreSource.TvMaze -> "TVmaze"
}

/** How long a show's page holds its first paint for the anime episode guide (T11), before it lists what it has. */
private const val ANIME_GUIDE_WAIT_MS = 2_500L


// ---- the trailer ------------------------------------------------------------------------------

/**
 * Opens trailers, for every trailer button on every platform. With the viewer's
 * `trailers_in_app` setting on ([inAppSetting]) and a platform player behind [LocalTrailerOpener]
 * ([seam]), [TrailerRules.route] decides: in the app through [seam], whose fallback is
 * [openElsewhere]; else outside.
 *
 * While a platform has no player of its own ([TrailerOpener.External]), the order from before the
 * seam stands: on Android the YouTube app first where there is one ([appFirst]), since it is made
 * for the remote and plays every trailer where a WebView is weakest; then the WebView player where
 * the system has one ([inApp], [playing], drawn by [TrailerHost]), only with the setting on; else
 * the YouTube app or the browser. Remembers the one nothing on this device could open, so its QR
 * code can be shown in its place.
 */
@Stable
class TrailerLauncher internal constructor(
    private val opener: (MetaTrailer) -> Boolean,
    private val inApp: Boolean,
    private val appFirst: ((MetaTrailer) -> Boolean)? = null,
    private val seam: TrailerOpener = TrailerOpener.External,
    private val inAppSetting: () -> Boolean = { true },
) {
    var unopened by mutableStateOf<MetaTrailer?>(null)
        private set

    /** The trailer playing inside the app, if any. */
    var playing by mutableStateOf<MetaTrailer?>(null)
        private set

    fun open(trailer: MetaTrailer) {
        unopened = null
        val setting = inAppSetting()
        if (seam !== TrailerOpener.External) {
            when (TrailerRules.route(setting, trailer.key, seam.online, canEmbed = true)) {
                TrailerRoute.InApp -> {
                    // Once only, whatever the platform does: a second call opens nothing more.
                    var fellBack = false
                    seam.open(trailer) {
                        if (!fellBack) {
                            fellBack = true
                            openElsewhere(trailer)
                        }
                    }
                }
                TrailerRoute.External -> openElsewhere(trailer)
            }
            return
        }
        if (appFirst?.invoke(trailer) == true) return
        if (TrailerRules.route(setting, trailer.key, online = true, canEmbed = inApp) == TrailerRoute.InApp) {
            playing = trailer
        } else {
            openElsewhere(trailer)
        }
    }

    /** YouTube's own app or the browser, for a trailer that will not play embedded. */
    fun openElsewhere(trailer: MetaTrailer) {
        playing = null
        unopened = if (opener(trailer)) null else trailer
    }

    /** Closes the in-app player. */
    fun close() {
        playing = null
    }
}

@Composable
fun rememberTrailerLauncher(): TrailerLauncher {
    val opener = rememberTrailerOpener()
    val inApp = rememberInAppTrailers()
    val appFirst = rememberTrailerAppFirst()
    val seam = LocalTrailerOpener.current
    return remember(opener, inApp, appFirst, seam) {
        // Read at the tap, so a change in Settings counts without the page recomposing.
        TrailerLauncher(opener, inApp, appFirst, seam) { OnlineMetadata.current?.settings?.value?.trailersInApp != false }
    }
}

/** The in-app trailer player, while [launcher] has one playing. Place it once beside the trailer button. */
@Composable
fun TrailerHost(launcher: TrailerLauncher) {
    val trailer = launcher.playing ?: return
    TrailerPlayer(
        trailer,
        onClose = launcher::close,
        onOpenElsewhere = { launcher.openElsewhere(trailer) },
        fallback = { TrailerQr(trailer, text = LocalStrings.current.metadataTrailerScanPhone) },
    )
}

/** The trailer's YouTube link as a QR code on a white plate, with a sentence saying what it is for. */
@Composable
fun TrailerQr(trailer: MetaTrailer, modifier: Modifier = Modifier, text: String? = null) {
    val s = LocalStrings.current
    val bitmap: ImageBitmap? by produceState<ImageBitmap?>(null, trailer.key) {
        value = withContext(Dispatchers.Default) { QrCode.render(trailer.watchUrl, QR_PIXELS) }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(QR_SIZE).clip(RoundedCornerShape(Corner.Medium)).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let { Image(it, contentDescription = s.metadataTrailerQr, modifier = Modifier.fillMaxSize().padding(8.dp)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Where the trailer plays: YouTube's tile and name (HX93), drawn only.
            com.tmplayer.ui.components.ServiceBadge(
                com.tmplayer.ui.components.Service.YouTube,
                size = com.tmplayer.ui.components.ServiceBadgeSize.Line,
                showName = true,
            )
            Text(text ?: s.metadataTrailerScan, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
        }
    }
}

/** The trailer's button glyph. */
val TrailerIcon: ImageVector get() = TmIcons.Trailer

/** "Watch trailer" as an outlined pill, for the series page's row beside the play button. */
@Composable
fun TrailerPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    Row(
        modifier
            .height(if (tv) 48.dp else 40.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(if (focused) Tone.focusFill else Color.Transparent)
            .border(1.dp, if (focused) Color.Transparent else Tone.muted.copy(alpha = 0.6f), CircleShape)
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val ink = if (focused) Tone.onFocusFill else Tone.text
        // The trailer plays from YouTube: its tile leads the pill (HX93), drawn only, never a stop of its own.
        com.tmplayer.ui.components.ServiceBadge(com.tmplayer.ui.components.Service.YouTube, size = com.tmplayer.ui.components.ServiceBadgeSize.Line)
        Text(s.metadataTrailer, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
    }
}

// ---- the cast ---------------------------------------------------------------------------------

/** True once any of this has been on screen, and from then on: the gate for fetching what it shows. */
private fun Modifier.onceOnScreen(seen: Boolean, onSeen: () -> Unit): Modifier =
    if (seen) this else onGloballyPositioned { if (!it.boundsInWindow().isEmpty) onSeen() }

/** A heading, then the cast as a row of faces with their names and parts. Nothing without a cast. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MetaCastRow(cast: List<MetaPerson>, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(0.dp)) {
    if (cast.isEmpty()) return
    val people = remember(cast) { cast.onePerName() }
    val s = LocalStrings.current
    val tv = !isTouch()
    var seen by remember { mutableStateOf(false) }
    Column(modifier.onceOnScreen(seen) { seen = true }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.metadataCast, style = MaterialTheme.typography.titleSmall, color = Tone.text, modifier = Modifier.padding(contentPadding.startOnly()))
        val room = rememberGlideRoom()
        EdgeStep(start = room, end = room + 6.dp, enabled = room > 0.dp) { StepList { stepState ->
            LazyRow(
                // Under a remote the first face is the row's left edge: Left there stays put.
                modifier = if (tv) {
                    Modifier.focusProperties {
                        exit = { if (it == FocusDirection.Left) FocusRequester.Cancel else FocusRequester.Default }
                    }.focusGroup()
                } else {
                    Modifier
                }.glideJumps(horizontal = true).overhang(room),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 8.dp),
                // Room for a focused face to grow without its edge being cut off.
                contentPadding = posterRowPadding(contentPadding, tv, room),
                state = stepState,
            ) {
                items(people) { person -> PersonCard(person, loadPhoto = seen) }
            }
        } }
    }
}

/**
 * The cast row's place while the extras are on their way: its heading and a row of soft faces with
 * a line of name under each, about as tall as the row it stands for, so the cast comes in where
 * its place was rather than pushing what is under it down.
 */
@Composable
fun MetaCastPlaceholder(modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val face = if (tv) FACE_TV else FACE
    val shimmer = com.tmplayer.ui.components.rememberShimmer()
    Column(modifier.semantics { contentDescription = s.metadataCast }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.metadataCast, style = MaterialTheme.typography.titleSmall, color = Tone.text)
        Row(
            Modifier.padding(start = if (tv) 6.dp else 0.dp, top = if (tv) 6.dp else 0.dp, bottom = if (tv) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 8.dp),
        ) {
            repeat(CAST_PLACEHOLDERS) {
                Column(Modifier.width(face + 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.size(face), CircleShape)
                    com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.width(face * 0.8f).height(10.dp))
                    com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.width(face * 0.55f).height(10.dp))
                }
            }
        }
    }
}

/** How many soft faces stand in for the cast. */
private const val CAST_PLACEHOLDERS = 5

@Composable
private fun PersonCard(person: MetaPerson, loadPhoto: Boolean) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val face = if (tv) FACE_TV else FACE
    var enlarged by remember { mutableStateOf(false) }
    if (enlarged) PersonEnlarged(person) { enlarged = false }
    Column(
        Modifier
            .width(face + 16.dp)
            // A face is small in a row; a press shows it large, with the name and the part.
            .pressScale(interactions, Micro.PillPressScale)
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                onClick = { enlarged = true },
            )
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(face)
                .clip(CircleShape)
                .background(Tone.surfaceHigh)
                .focusEdge(focused, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(person.name), style = MaterialTheme.typography.titleMedium, color = Tone.muted)
            if (loadPhoto) MetaPicture(person.photoUrl, Modifier.fillMaxSize(), maxWidth = FACE_PIXELS)
        }
        com.tmplayer.ui.components.WholeWordsText(
            person.name,
            width = face + 16.dp,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) Tone.accent else Tone.text,
        )
        if (person.role.isNotBlank()) {
            com.tmplayer.ui.components.WholeWordsText(
                person.role,
                width = face + 16.dp,
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
            )
        }
    }
}

/**
 * One of the cast, as large as the screen allows: the photo in its own proportions, the name and
 * the part under it, Close at the top end. Back, a tap outside or Close puts it away.
 */
@Composable
private fun PersonEnlarged(person: MetaPerson, onClose: () -> Unit) {
    val tv = !isTouch()
    val close = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.88f))
                .scrimDismiss(onClose),
            contentAlignment = Alignment.Center,
        ) {
            val photoHeight = (maxHeight * 0.7f).coerceAtMost(maxWidth * 1.2f)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .height(photoHeight)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(Corner.Large))
                        .background(Tone.surfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(initials(person.name), style = MaterialTheme.typography.displayMedium, color = Tone.muted)
                    MetaPicture(person.photoUrl, Modifier.fillMaxSize(), maxWidth = ENLARGED_PIXELS)
                }
                Text(person.name, style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center)
                if (person.role.isNotBlank()) {
                    Text(person.role, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                }
            }
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusVisibleAsState()
            if (tv) {
                com.tmplayer.ui.components.CloseButton(onClose, Modifier.align(Alignment.TopEnd).padding(32.dp).focusRequester(close))
            } else com.tmplayer.ui.components.IconTip(
                LocalStrings.current.commonClose,
                Modifier.align(Alignment.TopEnd).padding(16.dp),
                side = com.tmplayer.ui.components.TipSide.Below,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .pressScale(interactions)
                        .clip(CircleShape)
                        .background(if (focused) Tone.focusFill else Color.White.copy(alpha = 0.15f))
                        .clickable(interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        TmIcons.Close,
                        contentDescription = LocalStrings.current.commonClose,
                        tint = if (focused) Tone.onFocusFill else Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (tv) LaunchedEffect(Unit) { val _ = runCatching { close.requestFocus() } }
    }
}

private fun initials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.let { listOfNotNull(it.firstOrNull(), it.drop(1).lastOrNull()) }
        .mapNotNull(NameInitial::of).joinToString("")

// ---- more like this ---------------------------------------------------------------------------

/**
 * What the provider recommends for [self], narrowed to the videos the viewer has in their chats,
 * as a row of posters; [onOpen] opens one's detail. Nothing when none of them is here, or when
 * there is nowhere to open them.
 */
@Composable
fun MoreLikeThisRow(
    self: MetaInfo,
    extras: MetaExtras,
    onOpen: ((MediaItem) -> Unit)?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    if (onOpen == null || extras.similar.isEmpty()) return
    val online = OnlineMetadata.current ?: return
    val s = LocalStrings.current
    val tv = !isTouch()
    // Back from a video opened here: the row is wanted at once, to put the focus back on its tile.
    val back = com.tmplayer.ui.browse.LocalDetailReturn.current
    var seen by remember { mutableStateOf(back != null) }
    val titles by produceState(emptyList<KnownTitle>(), self.id, extras, seen) {
        if (seen) value = withContext(Dispatchers.IO) { online.moreLikeThis(self, extras, KnownMedia.all()) }
    }
    if (titles.isEmpty()) {
        // A place holder one pixel tall, so being scrolled to is what starts the work.
        if (!seen) Spacer(modifier.fillMaxWidth().height(1.dp).onceOnScreen(seen) { seen = true })
        return
    }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val returnFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val returnView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val returnId = back?.toId?.takeIf { id -> titles.any { it.item.id == id } }
    if (back != null && returnId != null) {
        // The tile Back came from: scrolled to in the row, then given the remote's focus (which
        // brings the row into view on the page), or on a touch screen just brought into view.
        LaunchedEffect(back, returnId) {
            if (back.done) return@LaunchedEffect
            rowState.scrollToItem(titles.indexOfFirst { it.item.id == returnId })
            repeat(RETURN_FOCUS_TRIES) {
                androidx.compose.runtime.withFrameNanos { }
                if (back.done) return@LaunchedEffect
                val placed = if (tv) runCatching { returnFocus.requestFocus() }.isSuccess else true
                if (placed && back.claim()) {
                    val _ = runCatchingInterruptible { returnView.bringIntoView() }
                    return@LaunchedEffect
                }
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.metadataMoreLikeThis, style = MaterialTheme.typography.titleSmall, color = Tone.text, modifier = Modifier.padding(contentPadding.startOnly()))
        val room = rememberGlideRoom()
        EdgeStep(start = room, end = room + 6.dp, enabled = room > 0.dp) { StepList(rowState) {
            LazyRow(
                modifier = Modifier.glideJumps(horizontal = true).overhang(room),
                state = rowState,
                horizontalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 8.dp),
                contentPadding = posterRowPadding(contentPadding, tv, room),
            ) {
                items(titles, key = { it.item.id }) { known ->
                    KnownPoster(
                        known,
                        onClick = { onOpen(known.item) },
                        modifier = if (known.item.id == returnId) {
                            Modifier.focusRequester(returnFocus).bringIntoViewRequester(returnView)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        } }
    }
}

@Composable
private fun KnownPoster(known: KnownTitle, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val width = if (tv) POSTER_TV else POSTER
    val shape = RoundedCornerShape(Corner.Medium)
    Column(Modifier.width(width).then(modifier), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .pressScale(interactions, Micro.PillPressScale)
                .clip(shape)
                .background(Tone.surfaceHigh)
                .focusEdge(focused, shape)
                .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(known.item, onClick) }),
        ) {
            com.tmplayer.ui.components.SensitiveShield(known.item) {
                MediaArt(known.item.miniThumbnail, known.item.thumbnailFileId, Modifier.fillMaxSize()) {}
                MetaPicture(known.info.posterUrl, Modifier.fillMaxSize(), maxWidth = 240)
            }
        }
        Text(
            known.info.title + (known.info.year?.takeIf { known.info.kind == MetaKind.Film }?.let { " ($it)" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) Tone.accent else Tone.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun PaddingValues.startOnly(): PaddingValues =
    PaddingValues(start = calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr))

/**
 * The content padding of a row of faces or posters: the caller's start, on a television the space a
 * focused tile grows into, and the glide's [room], which [overhang] takes back.
 */
private fun posterRowPadding(contentPadding: PaddingValues, tv: Boolean, room: Dp): PaddingValues {
    val grow = if (tv) 6.dp else 0.dp
    return PaddingValues(
        start = contentPadding.startOnly().calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) + grow + room,
        end = 6.dp + room,
        top = grow,
        bottom = grow,
    )
}

private val FACE: Dp = 72.dp
private val FACE_TV: Dp = 88.dp

/** A face is drawn at most 88 dp, so about 160 px decoded is plenty for a face that small. */
private const val FACE_PIXELS = 160

/** The enlarged photo: sharp at its size on a 1080p screen. */
private const val ENLARGED_PIXELS = 780

/** Frames the tile Back came from is asked for the focus over, once its row is drawn. */
private const val RETURN_FOCUS_TRIES = 10

private val POSTER: Dp = 112.dp
private val POSTER_TV: Dp = 140.dp
private val QR_SIZE: Dp = 132.dp
private const val QR_PIXELS = 360
