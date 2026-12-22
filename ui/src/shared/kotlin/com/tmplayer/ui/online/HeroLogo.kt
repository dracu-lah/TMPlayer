package com.tmplayer.ui.online

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.tmplayer.data.Thumbnails
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How big a title logo is drawn on a hero, in dp. */
data class LogoBox(val width: Float, val height: Float)

/** The area a hero's title logo takes, whatever its shape, in dp squared: a square one and a long one weigh the same. */
const val HERO_LOGO_AREA = 26_000f
const val HERO_LOGO_MAX_WIDTH = 448f
const val HERO_LOGO_MAX_HEIGHT = 120f

/** The least a logo's ink stands, unless that would make it wider than [HERO_LOGO_MAX_WIDTH]. */
const val HERO_LOGO_MIN_HEIGHT = 28f

/**
 * The box of a logo whose ink is [ratio] wide for one high, with [room] dp of height free: every
 * card's area rule ([logoDrawn]) with the hero's own figures, and never under [HERO_LOGO_MIN_HEIGHT]
 * unless the width is the limit. Null for a ratio that is no shape.
 */
fun heroLogoBox(ratio: Float, room: Float): LogoBox? {
    if (!ratio.isFinite() || ratio <= 0f) return null
    // In tenths of a dp, of a picture too large for the upscale limit to matter.
    val max = if (room.isFinite()) minOf(HERO_LOGO_MAX_HEIGHT, room) else HERO_LOGO_MAX_HEIGHT
    val drawn = logoDrawn(
        (ratio.coerceAtMost(1000f) * PROBE).toInt().coerceAtLeast(1),
        PROBE,
        (HERO_LOGO_MAX_WIDTH * 10).toInt(),
        (max * 10).toInt().coerceAtLeast(1),
        HERO_LOGO_AREA * 100,
    )
    val height = maxOf(drawn.height / 10f, minOf(HERO_LOGO_MIN_HEIGHT, HERO_LOGO_MAX_WIDTH / ratio))
    return LogoBox((height * ratio).coerceAtMost(HERO_LOGO_MAX_WIDTH), height)
}

private const val PROBE = 10_000

/** A decoded logo, the box of its ink in it, and how light that ink is (see [LogoScan.reads]). */
@androidx.compose.runtime.Immutable
data class HeroLogoPicture(
    val picture: ImageBitmap,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val light: Float = 1f,
    val shade: Float = 1f,
) {
    val ratio: Float get() = width.toFloat() / height.coerceAtLeast(1)
}

/** The page's ink for a hero logo that would not read on the page, as every other title logo is inked. */
@Composable
fun heroLogoTint(logo: HeroLogoPicture): androidx.compose.ui.graphics.ColorFilter? =
    logoTint(LogoScan(logo.light, logo.shade, logo.left, logo.top, logo.width, logo.height))

/** What a hero's title is: its place held for a logo, the name in type, or the logo. */
sealed interface HeroLogoState {
    data object Held : HeroLogoState
    data object Name : HeroLogoState
    data class Shown(val logo: HeroLogoPicture) : HeroLogoState
}

/** How long a page turned to holds the logo's place before setting the name. */
const val HERO_LOGO_TURN_WAIT_MS = 1_500L

/** The same for the first page after a start. */
const val HERO_LOGO_FIRST_WAIT_MS = 2_500L

/** A hero's logo is decoded at this width, sharp on a 1080p screen. */
private const val HERO_LOGO_PIXELS = 900

/**
 * The title of [meta] for one visit of a page ([visit]): the logo at once when it is already here,
 * else held for [waitMs], else the name. A name once set stays for the visit, so a late logo never
 * swaps in under the viewer's eyes.
 */
@Composable
fun rememberHeroLogo(meta: MetaInfo?, settled: Boolean, waitMs: Long, visit: Any): HeroLogoState {
    val online = OnlineMetadata.current
    val enabled = online?.settings?.collectAsState()?.value?.enabled == true
    var state by remember(visit) { mutableStateOf(peekHero(online.takeIf { enabled }, meta) ?: HeroLogoState.Held) }
    var expired by remember(visit) { mutableStateOf(waitMs <= 0L) }
    LaunchedEffect(visit) {
        if (!expired) {
            delay(waitMs)
            expired = true
        }
    }
    val off = online == null || !enabled
    LaunchedEffect(visit, meta, off, settled) {
        if (state !is HeroLogoState.Held) return@LaunchedEffect
        if (off || (meta == null && settled)) {
            state = HeroLogoState.Name
            return@LaunchedEffect
        }
        if (meta == null || online == null) return@LaunchedEffect
        val loaded = loadHeroLogo(online, meta)
        if (state is HeroLogoState.Held) state = loaded?.let { HeroLogoState.Shown(it) } ?: HeroLogoState.Name
    }
    LaunchedEffect(visit, expired) {
        if (expired && state is HeroLogoState.Held) state = HeroLogoState.Name
    }
    return state
}

/** The next page's logo fetched and decoded before the turn. */
@Composable
fun PrefetchHeroLogo(meta: MetaInfo?) {
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    if (meta == null || !settings.enabled) return
    LaunchedEffect(meta) { loadHeroLogo(online, meta) }
}

private fun peekHero(online: OnlineMetadata?, meta: MetaInfo?): HeroLogoState? {
    if (online == null || meta == null) return null
    val known = online.peekLogo(meta) ?: return null
    val url = known.url ?: return HeroLogoState.Name
    val picture = Thumbnails.peekOnline(url, HERO_LOGO_PIXELS, full = true) ?: return null
    val scan = LogoTone.known(url, picture) ?: return null
    return HeroLogoState.Shown(picture.withScan(scan))
}

/** [picture] with the box and the lightness of its ink, as a hero draws it. */
fun scanHeroLogo(picture: ImageBitmap): HeroLogoPicture = picture.withScan(scanLogo(picture))

private suspend fun loadHeroLogo(online: OnlineMetadata, meta: MetaInfo): HeroLogoPicture? {
    return try {
        val known = online.peekLogo(meta)
        val url = (if (known != null) known.url else withContext(Dispatchers.IO) { online.logo(meta) }) ?: return null
        val picture = Thumbnails.peekOnline(url, HERO_LOGO_PIXELS, full = true)
            ?: Thumbnails.online(url, HERO_LOGO_PIXELS, alpha = true, full = true) { online.image(url) }
            ?: return null
        picture.withScan(LogoTone.known(url, picture) ?: withContext(Dispatchers.Default) { LogoTone.of(url, picture) })
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

private fun ImageBitmap.withScan(scan: LogoScan): HeroLogoPicture {
    val left = scan.left.coerceIn(0, (width - 1).coerceAtLeast(0))
    val top = scan.top.coerceIn(0, (height - 1).coerceAtLeast(0))
    return HeroLogoPicture(
        this,
        left,
        top,
        scan.width.coerceIn(1, (width - left).coerceAtLeast(1)),
        scan.height.coerceIn(1, (height - top).coerceAtLeast(1)),
        light = scan.light,
        shade = scan.shade,
    )
}
