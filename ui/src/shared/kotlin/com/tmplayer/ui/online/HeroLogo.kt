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
import kotlin.math.sqrt

/** How big a title logo is drawn on a hero, in dp. */
data class LogoBox(val width: Float, val height: Float)

/** The area a hero's title logo takes, whatever its shape, in dp squared: a square one and a long one weigh the same. */
const val HERO_LOGO_AREA = 26_000f
const val HERO_LOGO_MAX_WIDTH = 448f
const val HERO_LOGO_MAX_HEIGHT = 120f

/** The least a logo's ink stands, unless that would make it wider than [HERO_LOGO_MAX_WIDTH]. */
const val HERO_LOGO_MIN_HEIGHT = 28f

/**
 * The box of a logo whose ink is [ratio] wide for one high, with [room] dp of height free: the same
 * [area] for every shape, no higher than [maxHeight] or [room], no wider than [maxWidth], and never
 * under [HERO_LOGO_MIN_HEIGHT] unless the width is the limit. Null for a ratio that is no shape.
 */
fun heroLogoBox(
    ratio: Float,
    room: Float,
    area: Float = HERO_LOGO_AREA,
    maxWidth: Float = HERO_LOGO_MAX_WIDTH,
    maxHeight: Float = HERO_LOGO_MAX_HEIGHT,
): LogoBox? {
    if (!ratio.isFinite() || ratio <= 0f) return null
    var height = minOf(sqrt(area / ratio), maxHeight, maxWidth / ratio)
    if (room.isFinite()) height = minOf(height, room)
    height = maxOf(height, minOf(HERO_LOGO_MIN_HEIGHT, maxWidth / ratio))
    return LogoBox((height * ratio).coerceAtMost(maxWidth), height)
}

/** A decoded logo and the box of its ink in it; [dark] or [bright] ink would not read on a dark or light page. */
@androidx.compose.runtime.Immutable
data class HeroLogoPicture(
    val picture: ImageBitmap,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val dark: Boolean,
    val bright: Boolean,
) {
    val ratio: Float get() = width.toFloat() / height.coerceAtLeast(1)
}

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
        dark = scan.dark,
        bright = scan.bright,
    )
}
