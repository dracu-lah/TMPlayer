package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.rememberFocusScale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.tmplayer.data.Accounts
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Td
import com.tmplayer.data.Thumbnails
import com.tmplayer.online.LandscapeCard
import com.tmplayer.online.LogoAnswer
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.online.MetaPicture
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.LogoScan
import com.tmplayer.ui.online.LogoTone
import com.tmplayer.ui.online.logoSize
import com.tmplayer.ui.online.scanLogo
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.OnArt
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.TmShape
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusEdge
import com.tmplayer.ui.theme.focusScale
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

const val WIDE_CARD_LOGO_TAG = "wide-card-logo"
const val WIDE_CARD_TITLE_TAG = "wide-card-title"
const val WIDE_CARD_KIND_TAG = "wide-card-kind"
const val WIDE_CARD_TIME_LEFT_TAG = "wide-card-time-left"
const val WIDE_CARD_VERSIONS_TAG = "wide-card-versions"
const val WIDE_CARD_PROGRESS_TAG = "wide-card-progress"
const val WIDE_CARD_CONTAINED_FILL_TAG = "wide-card-contained-fill"

/** Maximum decode width for a card's backdrop or still so an 8K source never blows memory. */
internal const val WIDE_CARD_DECODE_WIDTH = 640
private const val WIDE_CARD_LOGO_PIXELS = 400
private const val BADGE_MAX_FONT_SCALE = 1.3f
private val CONTAINED_BLUR = 18.dp
private val PROGRESS_HEIGHT = 3.dp

/** Card shape set to Landscape: films' and shows' cards are 16:9. False (Portrait) by default. */
val LocalLandscapeCards = staticCompositionLocalOf { false }

/**
 * A film's or show's picture in a 16:9 card ([LandscapeCard]): the backdrop over the video's own
 * thumbnail, or a poster fitted whole on a plain ground. Never stretched, never cropped from a
 * poster. The caller sizes it and lays [LandscapeMark] over it.
 */
@Composable
fun LandscapeArt(
    meta: MetaInfo?,
    ownPoster: String?,
    miniThumbnail: ByteArray?,
    thumbnailFileId: Int,
    cover: Cover,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    thumbnailKey: String = "",
) {
    BoxWithConstraints(modifier) {
        val pixels = constraints.maxWidth.takeIf { constraints.hasBoundedWidth } ?: 0
        val decode = if (pixels in 1..WIDE_CARD_DECODE_WIDTH) pixels else WIDE_CARD_DECODE_WIDTH
        val backdrop = meta?.backdropUrl
        val art = LandscapeCard.art(ownPoster, backdrop, miniThumbnail != null || thumbnailFileId != 0, meta?.posterUrl)
        if (art == LandscapeCard.Art.Poster) {
            Box(Modifier.fillMaxSize().background(Tone.surfaceHigh)) {
                MetaPicture(ownPoster?.takeIf { it.isNotBlank() } ?: meta?.posterUrl, Modifier.fillMaxSize(), ContentScale.Fit, maxWidth = decode)
            }
        } else {
            val url = backdrop?.takeIf { art == LandscapeCard.Art.Backdrop }?.let { LandscapeCard.backdropAt(it, pixels) }
            // A television drops the frame once the backdrop covers it, as [OnlineArt] does.
            var covered by remember(url) { mutableStateOf(false) }
            if (!covered) {
                MediaArt(miniThumbnail, thumbnailFileId, Modifier.fillMaxSize(), thumbnailKey = thumbnailKey) {
                    GeneratedCover(cover, Modifier.fillMaxSize(), compact = compact, showTitle = false)
                }
            }
            MetaPicture(url, Modifier.fillMaxSize(), maxWidth = decode, onShown = if (Motion.television) ({ covered = true }) else null)
        }
    }
}

/**
 * The name on a [LandscapeArt] card: the title logo, else the name in type, at the bottom start over
 * the card's foot shade. [bottomInset] lifts it clear of what the caller draws on the foot.
 */
@Composable
fun LandscapeMark(
    title: String,
    meta: MetaInfo?,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    /** A logo already in hand, in place of the one [meta] names. */
    logoBitmap: ImageBitmap? = null,
) {
    BoxWithConstraints(modifier) {
        val cardW = maxWidth
        val cardH = maxHeight
        val logo = rememberWideCardLogo(meta, null, logoBitmap)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(Scrims.CARD_FOOT_SHARE)
                .background(Scrims.cardFoot),
        )
        val density = LocalDensity.current
        val capped = remember(density) { Density(density.density, density.fontScale.coerceAtMost(BADGE_MAX_FONT_SCALE)) }
        // On a short card at large text two lines of name would run into the top edge: one then.
        val twoLines = with(capped) { MaterialTheme.typography.titleSmall.lineHeight.toDp() * 2 }
        val room = cardH - bottomInset - CardSize.WideMarkInset - MARK_TOP_ROOM
        // The estimate above is the Latin theme face's; fonts for other scripts, and another machine's,
        // draw taller. So two lines also answer to what was really laid out, with a little to spare.
        var tooTall by remember(title, cardW, cardH, bottomInset, density) { mutableStateOf(false) }
        val lines = if (tooTall || twoLines > room) 1 else 2
        val fits = with(density) { (room - MARK_SPARE).toPx() }
        val measured = { layout: TextLayoutResult -> if (layout.lineCount > 1 && layout.size.height > fits) tooTall = true }
        // Where even one line fills that room, the name stands a little lower instead of higher up the card.
        val foot = if (twoLines / 2 >= room) CardSize.WideMarkInset - MARK_TIGHT else CardSize.WideMarkInset
        CompositionLocalProvider(LocalDensity provides capped) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = CardSize.WideMarkInset, end = CardSize.WideMarkInset, bottom = foot + bottomInset),
                contentAlignment = Alignment.BottomStart,
            ) {
                if (logo != null) {
                    WideCardLogo(
                        logo = logo.first,
                        scan = logo.second,
                        maxWidth = (cardW * CardSize.WideLogoMaxWidthShare).coerceAtLeast(32.dp),
                        maxHeight = (cardH * CardSize.WideLogoMaxHeightShare).coerceAtLeast(20.dp),
                        modifier = Modifier.testTag(WIDE_CARD_LOGO_TAG),
                        // The logo is all the card says of its name, so a screen reader reads it here.
                        name = title.takeIf { it.isNotBlank() },
                    )
                } else if (title.isNotBlank()) {
                    if (TitleMarkRules.markable(title)) {
                        TitleMark(title, MarkBox.Card, alignment = Alignment.BottomStart, color = OnArt, maxLines = lines, modifier = Modifier.testTag(WIDE_CARD_TITLE_TAG), onTextLayout = measured)
                    } else {
                        Text(
                            title.trim(),
                            style = MaterialTheme.typography.titleSmall,
                            color = OnArt,
                            maxLines = lines,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = measured,
                            modifier = Modifier.testTag(WIDE_CARD_TITLE_TAG),
                        )
                    }
                }
            }
        }
    }
}

/** The least a [LandscapeMark]'s name keeps clear of its card's top edge. */
private val MARK_TOP_ROOM = 6.dp
private val MARK_TIGHT = 6.dp
/** What a two line name leaves free beyond [MARK_TOP_ROOM]. */
private val MARK_SPARE = 4.dp

/** Which art step a [WideTitleCard] shows: online backdrop/still > video frame > designed cover. */
enum class WideCardArtStep { Backdrop, Frame, Cover }

/**
 * Pure rule for vertical (`9:16`) and square (`1:1`) clips: drawn contained over their own blurred
 * fill (or a flat tint on low-end / TV devices) rather than cropped into a narrow middle strip.
 */
fun isContainedWideClip(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && width.toFloat() / height.toFloat() < 1.2f

/** Pure art priority picker: backdrop > frame > designed cover. */
fun pickWideCardArtStep(hasBackdrop: Boolean, hasFrame: Boolean): WideCardArtStep = when {
    hasBackdrop -> WideCardArtStep.Backdrop
    hasFrame -> WideCardArtStep.Frame
    else -> WideCardArtStep.Cover
}

/**
 * Shared 16:9 title card (T0.10) for rows, Continue watching and the phone chat grid:
 * - Art chain: online wide backdrop/still (capped at [WIDE_CARD_DECODE_WIDTH]) > video frame >
 *   [GeneratedCover] v2 (without duplicate foot text).
 * - Vertical (`9:16`) and square (`1:1`) clips sit contained at the centre over their own blurred
 *   fill, or over a flat tint on TV and low-end devices (no GPU blur there).
 * - Title logo at bottom-start (max 60 % wide x 36 % tall with optical breathing room) or
 *   [TitleMark] text fallback over [Scrims.cardFoot].
 * - Optional [kindChip], [timeLeft] (or computed from [remainingSec]), [copies] (`"4 versions"`
 *   when `> 1`), and [progress] bar.
 * - Platform states: TV [LocalFocusStyle] scale and [focusEdge]; desktop 1.03 inner art hover scale
 *   plus [Tone.hoverOverlay]; touch [pressScale].
 *
 * The video's own frame comes only from [video], never from raw bytes or a file id, so no caller
 * can draw it past [SensitiveGate] (LG7): while an 18+ video is hidden the art is [SensitiveCover],
 * no picture of it is fetched, and the first press reveals it instead of calling [onClick].
 */
@Composable
fun WideTitleCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = Dp.Unspecified,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    cover: Cover = remember(title) { CoverArt.of(0L, title) },
    backdropUrl: String? = null,
    backdropBitmap: ImageBitmap? = null,
    video: MediaItem? = null,
    frameBitmap: ImageBitmap? = null,
    meta: MetaInfo? = null,
    logoUrl: String? = null,
    logoBitmap: ImageBitmap? = null,
    kindChip: String? = null,
    progress: Float = 0f,
    remainingSec: Long = 0L,
    timeLeft: String? = null,
    copies: Int = 1,
) {
    val s = LocalStrings.current
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val desktop = !tv && deviceForm() == DeviceForm.Desktop
    val motionAllowed = rememberMotionAllowed()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val playHaptic = rememberHaptics()

    val outerScale by rememberFocusScale(tv && focused && motionAllowed, focusScale, "wideCardFocusScale")
    val artHoverScale by animateFloatAsState(
        targetValue = if (desktop && hovered && motionAllowed) CardSize.WideHoverScale else 1f,
        animationSpec = Motion.enter(Motion.Role.Focus, if (motionAllowed) rememberMotion() else Effects.Off),
        label = "wideCardArtHover",
    )

    val hidden = video != null && SensitiveGate.hidden(video)
    val press: () -> Unit = { if (video != null) SensitiveGate.openOrReveal(video, onClick) else onClick() }
    val resolvedBackdrop = if (hidden) null else rememberWideCardBackdrop(backdropUrl, backdropBitmap)
    val resolvedFrame = if (hidden) {
        null
    } else {
        rememberWideCardFrame(video?.miniThumbnail, video?.thumbnailFileId ?: 0, video?.id.orEmpty(), frameBitmap, skip = tv && resolvedBackdrop != null)
    }
    val resolvedLogo = rememberWideCardLogo(meta, logoUrl, logoBitmap)

    val activeArt = resolvedBackdrop ?: resolvedFrame
    val hasProgress = progress.isFinite() && progress > 0f
    val resolvedTimeLeft = timeLeft?.takeIf { it.isNotBlank() }
        ?: remainingSec.takeIf { it > 0L }?.let { s.browseTimeLeft(s.formatter.duration(it)) }
    val versionsText = copies.takeIf { it > 1 }?.let { s.detailVersions(it) }

    val indication = if (tv) null else LocalIndication.current
    val clickMod = if (onLongClick != null) {
        // press: on the card below
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { playHaptic(Haptic.Tap); press() },
            onLongClickLabel = onLongClickLabel,
            onLongClick = { playHaptic(Haptic.LongPress); onLongClick() },
        )
    } else {
        // press: on the card below
        Modifier.clickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { playHaptic(Haptic.Tap); press() },
        )
    }

    val sizedModifier = if (width.isSpecified) modifier.width(width) else modifier.fillMaxWidth()
    val spoken = remember(title, kindChip, resolvedTimeLeft, versionsText) {
        listOfNotNull(title.takeIf { it.isNotBlank() }, kindChip, resolvedTimeLeft, versionsText).joinToString(", ")
    }

    BoxWithConstraints(
        sizedModifier
            .aspectRatio(CardSize.WideAspect)
            .graphicsLayer {
                scaleX = outerScale
                scaleY = outerScale
            }
            .pressScale(interactions, Micro.PillPressScale)
            .clip(TmShape.Poster)
            .background(Tone.surface)
            .focusEdge(focused, TmShape.Poster)
            .then(clickMod)
            .semantics { if (spoken.isNotEmpty()) contentDescription = spoken },
    ) {
        val cardW = maxWidth
        val cardH = maxHeight
        val artLayerMod = Modifier.fillMaxSize().graphicsLayer {
            scaleX = artHoverScale
            scaleY = artHoverScale
        }

        if (hidden) {
            SensitiveCover(video?.miniThumbnail, artLayerMod)
        } else if (activeArt != null) {
            WideCardBitmapLayer(
                bitmap = activeArt,
                cover = cover,
                blurAllowed = !tv && !Motion.lowEnd && com.tmplayer.ui.theme.Frost.softPictures,
                modifier = artLayerMod,
            )
        } else {
            GeneratedCover(
                cover = cover,
                modifier = artLayerMod,
                compact = cardW < 180.dp,
                showTitle = false,
            )
        }

        // Bottom 45 % soft card foot scrim for the logo or TitleMark.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(Scrims.CARD_FOOT_SHARE)
                .background(Scrims.cardFoot),
        )

        val density = LocalDensity.current
        val cappedDensity = remember(density) {
            Density(density.density, density.fontScale.coerceAtMost(BADGE_MAX_FONT_SCALE))
        }

        CompositionLocalProvider(LocalDensity provides cappedDensity) {
            // Top-start: optional kind chip.
            if (!kindChip.isNullOrBlank()) {
                TileBadge(
                    label = kindChip,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(TileBadgeInset)
                        .testTag(WIDE_CARD_KIND_TAG),
                )
            }

            // Top-end: optional time-left chip.
            if (resolvedTimeLeft != null) {
                TileBadge(
                    label = resolvedTimeLeft,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(TileBadgeInset)
                        .testTag(WIDE_CARD_TIME_LEFT_TAG),
                )
            }

            val markBottomInset = if (hasProgress) CardSize.WideMarkInset + 4.dp else CardSize.WideMarkInset
            val logoMaxW = (cardW * CardSize.WideLogoMaxWidthShare).coerceAtLeast(32.dp)
            val logoMaxH = (cardH * CardSize.WideLogoMaxHeightShare).coerceAtLeast(20.dp)

            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = CardSize.WideMarkInset,
                        end = if (versionsText != null) TileBadgeInset + 2.dp else CardSize.WideMarkInset,
                        bottom = markBottomInset,
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.BottomStart) {
                    if (resolvedLogo != null) {
                        WideCardLogo(
                            logo = resolvedLogo.first,
                            scan = resolvedLogo.second,
                            maxWidth = logoMaxW,
                            maxHeight = logoMaxH,
                            modifier = Modifier.testTag(WIDE_CARD_LOGO_TAG),
                        )
                    } else if (title.isNotBlank()) {
                        if (TitleMarkRules.markable(title)) {
                            TitleMark(
                                name = title,
                                box = MarkBox.Card,
                                alignment = Alignment.BottomStart,
                                color = OnArt,
                                maxLines = 2,
                                modifier = Modifier.testTag(WIDE_CARD_TITLE_TAG),
                            )
                        } else {
                            Text(
                                text = title.trim(),
                                style = MaterialTheme.typography.titleSmall,
                                color = OnArt,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(WIDE_CARD_TITLE_TAG),
                            )
                        }
                    }
                }
                if (versionsText != null) {
                    TileBadge(
                        label = versionsText,
                        modifier = Modifier.testTag(WIDE_CARD_VERSIONS_TAG),
                    )
                }
            }
        }

        if (hasProgress) {
            WideCardProgressBar(
                fraction = progress,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
                    .testTag(WIDE_CARD_PROGRESS_TAG),
            )
        }

        if (desktop && hovered) {
            Box(Modifier.fillMaxSize().background(Tone.hoverOverlay))
        }
    }
}

/** Contained vertical/square clip over blurred fill (or flat tint on low-end TV), else standard crop. */
@Composable
private fun WideCardBitmapLayer(
    bitmap: ImageBitmap,
    cover: Cover,
    blurAllowed: Boolean,
    modifier: Modifier = Modifier,
) {
    val contained = isContainedWideClip(bitmap.width, bitmap.height)
    if (!contained) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = Thumbnails.drawFilter,
            modifier = modifier,
        )
        return
    }

    val dark = LocalDarkTheme.current
    val baseSurface = Tone.surface
    val fallbackTint = CoverArt.Pairs[cover.pair.mod(CoverArt.Pairs.size)].second
    var sampled by remember(bitmap, blurAllowed) { mutableStateOf<Color?>(null) }
    LaunchedEffect(bitmap, blurAllowed) {
        if (blurAllowed) {
            sampled = null
            return@LaunchedEffect
        }
        sampled = withContext(Dispatchers.Default) { averageArtBitmap(bitmap) }
    }
    val flatTint = remember(sampled, fallbackTint, dark, baseSurface, blurAllowed) {
        if (blurAllowed) {
            baseSurface
        } else {
            sampled?.let { artTint(it, baseSurface, dark = dark, pureBlack = false) } ?: fallbackTint
        }
    }

    Box(modifier.background(flatTint)) {
        if (blurAllowed) {
            BlurredPicture(
                bitmap,
                CONTAINED_BLUR,
                Modifier.fillMaxSize().testTag(WIDE_CARD_CONTAINED_FILL_TAG),
                alpha = 0.72f,
            )
        } else {
            Box(Modifier.fillMaxSize().background(flatTint).testTag(WIDE_CARD_CONTAINED_FILL_TAG))
        }
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.Center,
            filterQuality = Thumbnails.drawFilter,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun WideCardLogo(
    logo: ImageBitmap,
    scan: LogoScan,
    maxWidth: Dp,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    name: String? = null,
) {
    val left = scan.left.coerceIn(0, (logo.width - 1).coerceAtLeast(0))
    val top = scan.top.coerceIn(0, (logo.height - 1).coerceAtLeast(0))
    val cropW = scan.width.coerceIn(1, (logo.width - left).coerceAtLeast(1))
    val cropH = scan.height.coerceIn(1, (logo.height - top).coerceAtLeast(1))
    val filter = Thumbnails.drawFilter
    val painter = remember(logo, left, top, cropW, cropH, filter) {
        com.tmplayer.ui.online.InkPainter(logo, left, top, cropW, cropH, filter)
    }
    // Card foot scrim is always black, so a logo too dark to read on it is drawn white in both themes.
    val tint = if (scan.reads(0f)) null else ColorFilter.tint(OnArt)

    Box(
        modifier
            .sizeIn(maxWidth = maxWidth, maxHeight = maxHeight)
            .then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier),
        contentAlignment = Alignment.BottomStart,
    ) {
        // Not an Image, which clips: the glow round the ink is drawn past the box.
        Box(
            Modifier.logoSize(cropW, cropH, maxWidth, maxHeight)
                .paint(painter, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tint),
        )
    }
}

@Composable
private fun WideCardProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val track = Tone.track
    val fill = if (LocalDarkTheme.current) Tone.accent else MaterialTheme.colorScheme.inversePrimary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val done = fraction.coerceIn(0f, 1f)
    Canvas(modifier.height(PROGRESS_HEIGHT)) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(track, cornerRadius = radius)
        val w = (size.width * done).coerceAtLeast(if (done > 0f) size.height else 0f)
        if (w > 0f) {
            drawRoundRect(
                color = fill,
                topLeft = Offset(if (rtl) size.width - w else 0f, 0f),
                size = Size(w, size.height),
                cornerRadius = radius,
            )
        }
    }
}

@Composable
internal fun rememberWideCardBackdrop(url: String?, explicit: ImageBitmap?): ImageBitmap? {
    if (explicit != null) return explicit
    val online = OnlineMetadata.current
    val enabled = rememberOnlineArtEnabled()
    var decoded by remember(url, enabled) {
        mutableStateOf(
            if (url != null && enabled) Thumbnails.peekSharp(url, WIDE_CARD_DECODE_WIDTH, WIDE_CARD_DECODE_WIDTH) else null,
        )
    }
    LaunchedEffect(url, online, enabled) {
        if (url == null || !enabled || online == null || decoded != null) return@LaunchedEffect
        // Asked again on each epoch, a pause ending included, while the card is on screen.
        online.epoch.untilKnown(
            ask = { Thumbnails.sharp(url, WIDE_CARD_DECODE_WIDTH, WIDE_CARD_DECODE_WIDTH) { online.image(it) } },
            unknown = { it == null },
            answer = { decoded = it },
        )
    }
    return if (enabled) decoded else null
}

@Composable
private fun rememberWideCardFrame(
    miniThumbnail: ByteArray?,
    thumbnailFileId: Int,
    thumbnailKey: String,
    explicit: ImageBitmap?,
    skip: Boolean,
): ImageBitmap? {
    if (explicit != null) return explicit
    if (skip) return null
    val profile = Accounts.stamp
    val keep = LocalKeepThumbnails.current
    val stable = HomeThumbs.validKey(thumbnailKey)
    val promo = rememberIsPromoCover(miniThumbnail, thumbnailFileId, thumbnailKey)
    var full by remember(thumbnailFileId, thumbnailKey, profile) {
        mutableStateOf(Thumbnails.peekFull(thumbnailFileId, thumbnailKey))
    }
    var mini by remember(thumbnailFileId, thumbnailKey, profile) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(miniThumbnail, promo) {
        val bytes = miniThumbnail
        if (bytes == null || bytes.isEmpty() || promo || full != null) return@LaunchedEffect
        mini = withContext(Dispatchers.Default) { Thumbnails.mini(bytes) }
    }
    LaunchedEffect(thumbnailFileId, thumbnailKey, promo, profile) {
        if ((thumbnailFileId <= 0 && !stable) || promo) return@LaunchedEffect
        if (full == null) full = Thumbnails.full(thumbnailFileId, thumbnailKey, keep)
        if (full != null || thumbnailFileId <= 0) return@LaunchedEffect
        Td.connected.collectLatest { connected ->
            if (!connected || full != null) return@collectLatest
            full = Thumbnails.full(thumbnailFileId, thumbnailKey, keep)
        }
    }
    return if (promo) null else full ?: mini
}

@Composable
private fun rememberWideCardLogo(
    meta: MetaInfo?,
    explicitUrl: String?,
    explicitBitmap: ImageBitmap?,
): Pair<ImageBitmap, LogoScan>? {
    if (explicitBitmap != null) {
        val scan = remember(explicitBitmap) {
            runCatching { scanLogo(explicitBitmap) }
                .getOrElse { LogoScan.of(false, false, explicitBitmap.width.coerceAtLeast(1), explicitBitmap.height.coerceAtLeast(1)) }
        }
        return explicitBitmap to scan
    }
    val online = OnlineMetadata.current
    val enabled = rememberOnlineArtEnabled()
    var answer by remember(meta, explicitUrl, enabled) {
        mutableStateOf(
            when {
                explicitUrl != null -> LogoAnswer(explicitUrl)
                meta != null && online != null && enabled -> online.peekLogo(meta)
                else -> null
            },
        )
    }
    LaunchedEffect(meta, explicitUrl, online, enabled) {
        if (answer != null || meta == null || online == null || !enabled) return@LaunchedEffect
        answer = com.tmplayer.ui.online.settledLogo(online, meta)
    }
    val url = if (explicitUrl != null || enabled) answer?.url else null
    var bitmap by remember(url) { mutableStateOf(url?.let { Thumbnails.peekOnline(it, WIDE_CARD_LOGO_PIXELS) }) }
    LaunchedEffect(url, online) {
        if (url == null || bitmap != null || online == null) return@LaunchedEffect
        bitmap = com.tmplayer.ui.online.retried { Thumbnails.online(url, WIDE_CARD_LOGO_PIXELS, alpha = true) { online.image(url) } }
    }
    val shown = bitmap ?: return null
    var scan by remember(url, shown) { mutableStateOf(url?.let { LogoTone.known(it, shown) }) }
    LaunchedEffect(url, shown) {
        if (scan != null) return@LaunchedEffect
        scan = withContext(Dispatchers.Default) {
            if (url != null) LogoTone.of(url, shown) else scanLogo(shown)
        }
    }
    return scan?.let { shown to it }
}
