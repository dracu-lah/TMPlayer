package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.tmplayer.ui.components.drawRoundedImage
import com.tmplayer.ui.components.imageBrush
import com.tmplayer.ui.components.rememberBackdropArt
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.delay
import com.tmplayer.ui.theme.Tone
import kotlin.math.roundToInt

/*
 * The television hero's picture and the fades that let its words read (TH-1): a 16:9 box at the end
 * edge running on below the carousel, on a page colour taken from the picture itself. Everything is
 * painted over in one draw, with no offscreen layer, so a weak stick fills about 2.4 screens.
 */

/** The picture's box: 816 by 459 dp at the end, top 0, on a window 960 dp wide. */
private val PICTURE_WIDTH = 816.dp
private const val PICTURE_SHARE = 0.85f

/** The width the hero's picture is decoded for, in pixels, on a window [windowPx] wide. */
@Composable
internal fun tvHeroPictureWidth(windowPx: Int): Int {
    val max = with(LocalDensity.current) { PICTURE_WIDTH.roundToPx() }
    return if (windowPx > 0) minOf(max, (windowPx * PICTURE_SHARE).roundToInt()) else max
}

/** A picture this narrow or narrower (a Telegram thumbnail) is never stretched: it stands framed. */
internal const val HERO_FRAMED_MAX = 480

private val FRAME_WIDTH = 334.dp
private val FRAME_HEIGHT = 188.dp
private val FRAME_TOP = 90.dp
private val FRAME_END = 48.dp
private val TOP_FADE_HEIGHT = 160.dp

private val ACROSS = floatArrayOf(0f, 1f, .10f, .98f, .28f, .93f, .42f, .80f, .52f, .60f, .64f, .34f, .78f, .12f, .92f, .04f, 1f, .04f)
private val FOOT = floatArrayOf(0f, 0f, .24f, .18f, .48f, .55f, .72f, .88f, 1f, 1f)
private val TOP = floatArrayOf(0f, .80f, .40f, .66f, .62f, .34f, .82f, .10f, 1f, 0f)
private val UPRIGHT = floatArrayOf(0f, 1f, .12f, .88f, .36f, .40f, .62f, .08f, 1f, .04f)
private val FOOT_START = 0.5f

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
    val boxPx = tvHeroPictureWidth(widthPx)
    // A hidden 18+ video's picture is not asked for at all: the page colour and the label stand.
    val art: BackdropArt? = if (load && hidden == null) rememberBackdropArt(source, boxPx) else null
    com.tmplayer.ui.components.edgeDrawnWidth = boxPx
    val pictured by rememberUpdatedState(onPictured)
    LaunchedEffect(art != null || hidden != null) { if (art != null || hidden != null) pictured() }
    Box(modifier.onSizeChanged { widthPx = it.width }) {
        TvHeroPicture(art, cover, ground, topFade, Modifier.fillMaxSize(), clear = hidden != null)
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
    /** Drop the picture up at once: the page now is one whose picture is hidden. */
    clear: Boolean = false,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val background = Tone.background
    // No picture of any kind: the generated cover's own colour, as a soft glow.
    val glow = remember(cover) { CoverArt.Pairs[cover.pair.mod(CoverArt.Pairs.size)].first }
    // The blurred stand-in is not drawn: the page colour waits for the picture itself.
    val incoming = art?.takeIf { it.picture != null || it.field == null }?.let { HeroFrame(it, glow) }
    val motion = rememberHeroTurnMotion()
    val plain = motion.pictureMs == 0
    fun colourOf(frame: HeroFrame, now: Boolean): Color? = frame.art.picture?.let { if (now) HeroTints.readNow(it) else HeroTints.of(it) } ?: frame.glow.takeIf { frame.art.picture == null }
    // A plain change waits for nothing: the picture and its tint are final on its first frame.
    val at = incoming?.takeIf { plain }
    // The picture up, and the one it is cross-fading from. A page whose picture is still on the way
    // keeps the last one up for a moment rather than going blank.
    val here = incoming?.takeIf { it.art.picture == null || HeroTints.has(it.art.picture!!) }
    var held by remember { mutableStateOf(here) }
    var under by remember { mutableStateOf<HeroFrame?>(null) }
    var to by remember(background) { mutableStateOf(heroGround(held?.let { colourOf(it, false) }, background)) }
    var from by remember(background) { mutableStateOf(to) }
    // A picture that was here at once is drawn at once; one that arrives later fades in.
    val fade = remember { Animatable(if (here != null) 1f else 0f) }
    // Keyed on the picture, not the art: the same picture comes again with its bars found, and
    // that must not end the fade.
    LaunchedEffect(incoming?.art?.picture, incoming?.glow, incoming == null, clear, plain, background) {
        if (incoming == null) {
            if (!clear) delay(HERO_KEEP_MS)
            held = null
            under = null
            // A covered picture leaves no tint behind it.
            if (clear) {
                to = background
                from = background
            }
            return@LaunchedEffect
        }
        // Read before anything moves, so the picture and its tint change in one draw.
        val colour = incoming.art.picture?.let { HeroTints.read(it) } ?: incoming.glow.takeIf { incoming.art.picture == null }
        val up = held
        val ground = heroGround(colour, background)
        from = lerp(from, to, fade.value.coerceIn(0f, 1f))
        to = ground
        held = incoming
        under = up?.takeIf { it.art.picture !== incoming.art.picture || it.glow != incoming.glow }
        if (plain) {
            fade.snapTo(1f)
        } else {
            // From nothing, or from another picture; the same one again only moves its tint.
            if (up == null || under != null || from != to) fade.snapTo(if (up != null && under == null) 1f else 0f)
            fade.animateTo(1f, Motion.settle(motion.pictureMs))
        }
        under = null
        from = to
    }
    // The held picture again (its bars found) is drawn as it now is.
    val front = when {
        clear -> null
        at != null -> at
        incoming != null && held?.art?.picture === incoming.art.picture && held?.glow == incoming.glow -> incoming
        else -> held
    }
    val back = under.takeIf { !plain && !clear }
    val plainGround = if (clear) background else at?.let { heroGround(colourOf(it, true), background) }
    val target = plainGround ?: to
    LaunchedEffect(target) { ground.value = target }

    Spacer(
        // A layer of its own: a frame of the fade or the glide records this picture and nothing round it.
        modifier.graphicsLayer { }.drawWithCache {
            val width = size.width
            val boxW = minOf(PICTURE_WIDTH.toPx(), width * PICTURE_SHARE)
            val boxH = boxW * 9f / 16f
            val boxLeft = if (rtl) 0f else width - boxW
            val foot = Brush.verticalGradient(*stops(background, FOOT), startY = boxH * FOOT_START, endY = boxH)
            // The fades into the page's colour are made once, in white, and tinted as they are
            // drawn: a new gradient for every colour of the glide is a texture a frame.
            val acrossLeft = boxLeft - if (rtl) 0f else 1f
            val across = startFade(Color.White, ACROSS, acrossLeft, acrossLeft + boxW + 1f, rtl)
            val top = Brush.verticalGradient(*stops(Color.White, TOP), startY = 0f, endY = TOP_FADE_HEIGHT.toPx())
            var upright: Brush? = null
            var uprightOf: HeroFrame? = null
            onDrawBehind {
                val alpha = fade.value
                // The tint goes with the picture, in the same draw.
                val ground = plainGround ?: lerp(from, to, alpha.coerceIn(0f, 1f))
                val tinted = ColorFilter.tint(ground, BlendMode.SrcIn)
                val frame = front
                val shape = frame?.art?.shapeIn()
                // Not under a picture that covers its box whole: only the strip beside it is the
                // page's colour alone, and a stick pays for every pixel painted twice.
                val below = if (frame != null && (plain || alpha >= 1f)) frame else back
                val covered = below?.art?.picture != null && below.art.shapeIn() == HeroShape.Wide
                if (covered) {
                    drawRect(ground, Offset(if (rtl) boxW - 1f else 0f, 0f), Size(width - boxW + 1f, boxH))
                } else {
                    drawRect(ground, size = Size(width, boxH))
                }
                fun uprightWidth(art: BackdropArt) = boxH * (art.picture?.width ?: 0) / art.pictureHeight.coerceAtLeast(1)
                fun DrawScope.picture(of: HeroFrame, alpha: Float) {
                    val drawn = of.art.picture
                    when {
                        drawn == null -> drawRect(
                            Brush.radialGradient(
                                0f to of.glow.copy(alpha = 0.95f).compositeOver(background),
                                0.7f to of.glow.copy(alpha = 0.25f).compositeOver(background),
                                center = Offset(boxLeft + boxW * if (rtl) 0.26f else 0.74f, boxH * 0.4f),
                                radius = boxW * 0.75f,
                            ),
                            Offset(boxLeft, 0f),
                            Size(boxW, boxH),
                            alpha = alpha,
                        )
                        of.art.shapeIn() == HeroShape.Framed -> of.brush?.let { drawFramed(it, drawn, of.art, alpha, rtl) }
                        of.art.shapeIn() == HeroShape.Upright -> {
                            val w = uprightWidth(of.art)
                            drawCrop(drawn, of.art, if (rtl) 0f else width - w, 0f, w, boxH, alpha)
                        }
                        else -> drawCrop(drawn, of.art, boxLeft, 0f, boxW, boxH, alpha)
                    }
                }
                if (frame != null) {
                    val alpha = if (plain) 1f else alpha
                    if (alpha < 1f) back?.let { picture(it, 1f) }
                    picture(frame, alpha)
                }
                when (shape) {
                    HeroShape.Wide -> drawRect(across, Offset(acrossLeft, 0f), Size(boxW + 1f, boxH), colorFilter = tinted)
                    HeroShape.Upright -> {
                        val w = uprightWidth(frame.art)
                        val left = if (rtl) 0f else width - w
                        if (uprightOf !== frame) {
                            uprightOf = frame
                            upright = startFade(Color.White, UPRIGHT, left, left + w, rtl)
                        }
                        upright?.let { drawRect(it, Offset(left, 0f), Size(w, boxH), colorFilter = tinted) }
                    }
                    else -> Unit
                }
                drawRect(foot, Offset(0f, boxH * FOOT_START), Size(width, boxH * (1f - FOOT_START)))
                if (topFade) drawRect(top, size = Size(width, TOP_FADE_HEIGHT.toPx()), colorFilter = tinted)
            }
        },
    )
}

/** One picture of the hero, with the glow that stands for it where the video has none. */
private class HeroFrame(val art: BackdropArt, val glow: Color) {
    /** Made once a picture, not in the draw: a crossfade draws every frame of it. */
    val brush by lazy(LazyThreadSafetyMode.NONE) { art.picture?.let(::imageBrush) }
}

/** How a picture stands in the hero: small and framed, upright at the end, or across the box (the glow too). */
private enum class HeroShape { Framed, Upright, Wide }

private fun BackdropArt.shapeIn(): HeroShape {
    val drawn = picture ?: return HeroShape.Wide
    return when {
        drawn.width <= HERO_FRAMED_MAX -> HeroShape.Framed
        pictureHeight > drawn.width -> HeroShape.Upright
        else -> HeroShape.Wide
    }
}

/** How long the last picture stays up while the next page's is still on the way. */
internal const val HERO_KEEP_MS = 1_000L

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
private fun DrawScope.drawFramed(brush: ShaderBrush, picture: ImageBitmap, art: BackdropArt, alpha: Float, rtl: Boolean) {
    val w = FRAME_WIDTH.toPx()
    val h = FRAME_HEIGHT.toPx()
    val left = if (rtl) FRAME_END.toPx() else size.width - FRAME_END.toPx() - w
    val top = FRAME_TOP.toPx()
    val corner = CornerRadius(Corner.Medium.toPx())
    // Painted, not clipped: a path clip leaves this corner jagged on a television.
    val height = art.pictureHeight.coerceAtLeast(1)
    val scale = maxOf(w / picture.width, h / height)
    val srcW = (w / scale).coerceAtMost(picture.width.toFloat())
    val srcH = (h / scale).coerceAtMost(height.toFloat())
    val from = Offset((picture.width - srcW) / 2f, art.cropTop.toFloat())
    drawRoundedImage(brush, from, Size(srcW, srcH), Offset(left, top), Size(w, h), corner.x, alpha)
    drawRoundRect(Color.White.copy(alpha = 0.12f * alpha), Offset(left, top), Size(w, h), corner, style = Stroke(1.dp.toPx()))
}
