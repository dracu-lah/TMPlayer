package com.tmplayer.ui.browse

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Thumbnails
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.components.CoverArt
import com.tmplayer.ui.components.SensitiveBackdropChip
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.components.pictureColour
import com.tmplayer.ui.components.rememberBackdropArt
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/*
 * The television hero's picture and the fades that let its words read (TH-1): a 16:9 box at the end
 * edge running on below the carousel, on a page colour taken from the picture itself. Everything is
 * painted over in one draw, with no offscreen layer, so a weak stick fills about 2.4 screens.
 */

/** The picture's box: 816 by 459 dp at the end, top 0, on a window 960 dp wide. */
private val PICTURE_WIDTH = 816.dp
private const val PICTURE_SHARE = 0.85f

/** A picture this narrow or narrower (a Telegram thumbnail) is never stretched: it stands framed. */
internal const val HERO_FRAMED_MAX = 480

private val FRAME_WIDTH = 334.dp
private val FRAME_HEIGHT = 188.dp
private val FRAME_TOP = 90.dp
private val FRAME_END = 48.dp
private val TOP_FADE_HEIGHT = 160.dp

private const val TINT_SHARE = 0.20f
private const val DARK_GROUND = 0.018f
private const val LIGHT_GROUND = 0.80f

private val ACROSS = floatArrayOf(0f, 1f, .10f, .98f, .28f, .93f, .42f, .80f, .52f, .60f, .64f, .34f, .78f, .12f, .92f, .04f, 1f, .04f)
private val FOOT = floatArrayOf(0f, 0f, .24f, .18f, .48f, .55f, .72f, .88f, 1f, 1f)
private val TOP = floatArrayOf(0f, .80f, .40f, .66f, .62f, .34f, .82f, .10f, 1f, 0f)
private val UPRIGHT = floatArrayOf(0f, 1f, .12f, .88f, .36f, .40f, .62f, .08f, 1f, .04f)
private val FOOT_START = 0.5f

/**
 * The page's colour behind a picture of mean colour [tint]: 20 per cent of it mixed into the
 * theme's [ground], the mix lowered until the page stays dark (or, in a light theme, light) enough
 * for its words.
 */
internal fun heroGround(tint: Color?, ground: Color): Color {
    if (tint == null) return ground
    val light = ground.luminance() > 0.5f
    var share = TINT_SHARE
    while (share > 0f) {
        val mixed = tint.copy(alpha = share).compositeOver(ground)
        val l = mixed.luminance()
        if (if (light) l >= LIGHT_GROUND else l <= maxOf(DARK_GROUND, ground.luminance())) return mixed
        share -= 0.01f
    }
    return ground
}

private fun stops(color: Color, table: FloatArray): Array<Pair<Float, Color>> =
    Array(table.size / 2) { table[it * 2] to color.copy(alpha = table[it * 2 + 1]) }

/** A horizontal fade whose stops count from the start edge of [left] to [right]. */
private fun startFade(color: Color, table: FloatArray, left: Float, right: Float, rtl: Boolean): Brush =
    Brush.horizontalGradient(*stops(color, table), startX = if (rtl) right else left, endX = if (rtl) left else right)

/**
 * The picture of the page up. [load] false draws the page colour alone, for a page a held key is
 * passing over. [ground] is written with the page's colour once it is known, for the veil and the
 * dots; [topFade] says whether the fade under the bar is drawn (not with a notice above the hero).
 */
@Composable
internal fun TvHeroBackdrop(
    source: BackdropSource,
    cover: Cover,
    load: Boolean,
    ground: MutableState<Color>,
    topFade: Boolean,
    modifier: Modifier = Modifier,
    onPictured: () -> Unit = {},
) {
    val hidden = source.gated?.takeIf { SensitiveGate.hidden(it) }
    var widthPx by remember { mutableIntStateOf(0) }
    val max = with(LocalDensity.current) { PICTURE_WIDTH.roundToPx() }
    val boxPx = if (widthPx > 0) minOf(max, (widthPx * PICTURE_SHARE).roundToInt()) else max
    // A hidden 18+ video's picture is not asked for at all: the page colour and the label stand.
    val art: BackdropArt? = if (load && hidden == null) rememberBackdropArt(source, boxPx) else null
    com.tmplayer.ui.components.edgeDrawnWidth = boxPx
    val pictured by rememberUpdatedState(onPictured)
    LaunchedEffect(art != null || hidden != null) { if (art != null || hidden != null) pictured() }
    Box(modifier.onSizeChanged { widthPx = it.width }) {
        TvHeroPicture(art, cover, ground, topFade, Modifier.fillMaxSize())
        if (hidden != null) SensitiveBackdropChip(hidden, Modifier.align(Alignment.TopEnd).padding(top = FRAME_TOP, end = FRAME_END))
    }
}

/** [art] drawn as the television hero draws it: the page colour, the picture in its box and the fades. */
@Composable
internal fun TvHeroPicture(
    art: BackdropArt?,
    cover: Cover,
    ground: MutableState<Color>,
    topFade: Boolean,
    modifier: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val background = Tone.background
    // The blurred stand-in is not drawn: the page colour waits for the picture itself.
    val picture = art?.picture
    // No picture of any kind: the generated cover's own colour, as a soft glow.
    val glow = remember(cover) { CoverArt.Pairs[cover.pair.mod(CoverArt.Pairs.size)].first }
    val empty = art != null && art.picture == null && art.field == null
    var tint by remember(cover) { mutableStateOf<Color?>(null) }
    LaunchedEffect(picture, empty) {
        tint = when {
            picture != null -> withContext(Dispatchers.Default) { runCatching { pictureColour(picture) }.getOrNull() }
            empty -> glow
            else -> tint
        }
    }
    val page = heroGround(tint, background)
    LaunchedEffect(page) { ground.value = page }

    // A picture that was here at once is drawn at once; one that arrives later fades in.
    val still = rememberReducedMotion() || Motion.reduced || Motion.lowEnd
    val shown = remember(cover) { Animatable(if (picture != null) 1f else 0f) }
    LaunchedEffect(picture != null, still) {
        if (picture == null) return@LaunchedEffect
        if (still) shown.snapTo(1f) else shown.animateTo(1f, tween(Motion.Normal))
    }

    Spacer(
        modifier.drawWithCache {
            val width = size.width
            val boxW = minOf(PICTURE_WIDTH.toPx(), width * PICTURE_SHARE)
            val boxH = boxW * 9f / 16f
            val boxLeft = if (rtl) 0f else width - boxW
            val framed = picture != null && picture.width <= HERO_FRAMED_MAX
            val upright = picture != null && !framed && art.pictureHeight > picture.width
            // The across fade begins a pixel before the picture, so no seam shows.
            val acrossLeft = boxLeft - if (rtl) 0f else 1f
            val across = if (empty || (picture != null && !framed && !upright)) {
                startFade(page, ACROSS, acrossLeft, acrossLeft + boxW + 1f, rtl)
            } else {
                null
            }
            val foot = Brush.verticalGradient(*stops(background, FOOT), startY = boxH * FOOT_START, endY = boxH)
            val top = Brush.verticalGradient(*stops(page, TOP), startY = 0f, endY = TOP_FADE_HEIGHT.toPx())
            onDrawBehind {
                drawRect(page, size = Size(width, boxH))
                val alpha = shown.value
                when {
                    picture != null && framed -> drawFramed(picture, art, alpha, rtl)
                    picture != null && upright -> {
                        val w = boxH * picture.width / art.pictureHeight.coerceAtLeast(1)
                        val left = if (rtl) 0f else width - w
                        drawCrop(picture, art, left, 0f, w, boxH, alpha)
                        drawRect(startFade(page, UPRIGHT, left, left + w, rtl), Offset(left, 0f), Size(w, boxH))
                    }
                    picture != null -> drawCrop(picture, art, boxLeft, 0f, boxW, boxH, alpha)
                    empty -> drawRect(
                        Brush.radialGradient(
                            0f to glow.copy(alpha = 0.95f).compositeOver(background),
                            0.7f to glow.copy(alpha = 0.25f).compositeOver(background),
                            center = Offset(boxLeft + boxW * if (rtl) 0.26f else 0.74f, boxH * 0.4f),
                            radius = boxW * 0.75f,
                        ),
                        Offset(boxLeft, 0f),
                        Size(boxW, boxH),
                    )
                }
                across?.let { drawRect(it, Offset(acrossLeft, 0f), Size(boxW + 1f, boxH)) }
                drawRect(foot, Offset(0f, boxH * FOOT_START), Size(width, boxH * (1f - FOOT_START)))
                if (topFade) drawRect(top, size = Size(width, TOP_FADE_HEIGHT.toPx()))
            }
        },
    )
}

/** [picture] covering the box, its black bars left out, cropped from the foot and evenly at the sides. */
private fun DrawScope.drawCrop(picture: ImageBitmap, art: BackdropArt, left: Float, top: Float, width: Float, height: Float, alpha: Float) {
    val h = art.pictureHeight.coerceAtLeast(1)
    val scale = maxOf(width / picture.width, height / h)
    val srcW = (width / scale).roundToInt().coerceIn(1, picture.width)
    val srcH = (height / scale).roundToInt().coerceIn(1, h)
    drawImage(
        picture,
        srcOffset = IntOffset((picture.width - srcW) / 2, art.cropTop),
        srcSize = IntSize(srcW, srcH),
        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(width.roundToInt(), height.roundToInt()),
        alpha = alpha,
        filterQuality = Thumbnails.drawFilter,
    )
}

/** A small picture as it is, framed at the end over the page colour. */
private fun DrawScope.drawFramed(picture: ImageBitmap, art: BackdropArt, alpha: Float, rtl: Boolean) {
    val w = FRAME_WIDTH.toPx()
    val h = FRAME_HEIGHT.toPx()
    val left = if (rtl) FRAME_END.toPx() else size.width - FRAME_END.toPx() - w
    val top = FRAME_TOP.toPx()
    val corner = CornerRadius(Corner.Medium.toPx())
    val round = RoundRect(left, top, left + w, top + h, corner)
    clipPath(Path().apply { addRoundRect(round) }) { drawCrop(picture, art, left, top, w, h, alpha) }
    drawRoundRect(Color.White.copy(alpha = 0.12f * alpha), Offset(left, top), Size(w, h), corner, style = Stroke(1.dp.toPx()))
}
