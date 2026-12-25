package com.tmplayer.ui.online

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SizedLru
import com.tmplayer.data.Thumbnails
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.online.FanartApi
import com.tmplayer.online.MetaImageSize
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.browse.HERO_PREPARE_AFTER_MS
import kotlin.math.roundToInt
import kotlin.time.TimeSource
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

/**
 * A logo placed and sized by its ink box, [left], [top], [width] by [height] pixels of [image], with
 * the whole picture drawn, so a glow round the ink spills past the box. Nothing may clip it.
 */
class InkPainter(
    private val image: ImageBitmap,
    private val left: Int,
    private val top: Int,
    private val width: Int,
    private val height: Int,
    private val filterQuality: FilterQuality,
) : Painter() {
    private var alpha = 1f
    private var filter: ColorFilter? = null

    override val intrinsicSize: Size get() = Size(width.toFloat(), height.toFloat())

    // Both taken here: Painter's own way of applying them is a layer the size of the box.
    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        filter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        val sx = size.width / width
        val sy = size.height / height
        drawImage(
            image,
            dstOffset = IntOffset((-left * sx).roundToInt(), (-top * sy).roundToInt()),
            dstSize = IntSize((image.width * sx).roundToInt(), (image.height * sy).roundToInt()),
            alpha = alpha,
            colorFilter = filter,
            filterQuality = filterQuality,
        )
    }
}

/** Where the debug build hears how each hero logo went; null in every other build. No title in a line. */
object HeroLogoLog {
    var sink: ((String) -> Unit)? = null
}

/** The lines [HeroLogoLog] gets in one visit of Home. */
private const val HERO_LOGO_LINES = 5

/**
 * What the hero keeps for one visit of Home: the decoded logos of the page up, the next and the one
 * before ([HoldHeroLogo]), which a television's small picture cache drops while cards load, and the
 * count of lines logged.
 */
class HeroLogoHold {
    private val slots = HashMap<Any, Pair<String, HeroLogoPicture>>()
    private var logged = 0

    /**
     * A small copy of every page's logo ([keepStandIn]), in a few MB of its own: what a page shows
     * in the frame it is turned to quickly, until the sharp one is decoded.
     */
    private val standIns = SizedLru<String, HeroLogoPicture>(HERO_STAND_IN_BYTES) { it.picture.width * it.picture.height * 4 }

    internal fun standIn(url: String): HeroLogoPicture? = standIns.get(url)

    internal fun keepStandIn(url: String, logo: HeroLogoPicture) = standIns.put(url, logo)

    internal operator fun get(url: String): HeroLogoPicture? = slots.values.firstOrNull { it.first == url }?.second

    internal fun put(slot: Any, url: String, logo: HeroLogoPicture) {
        slots[slot] = url to logo
    }

    internal fun drop(slot: Any) {
        slots.remove(slot)
    }

    internal fun count(result: String, url: String?, ms: Long) {
        val sink = HeroLogoLog.sink ?: return
        if (logged >= HERO_LOGO_LINES) return
        logged++
        sink("heroLogo result=$result source=${logoSource(url)} ms=$ms")
    }
}

val LocalHeroLogoHold = staticCompositionLocalOf<HeroLogoHold?> { null }

internal fun logoSource(url: String?): String = when {
    url == null -> "none"
    url.startsWith("https://image.tmdb.org/") -> "tmdb"
    url.startsWith("https://${FanartApi.ASSETS_HOST}/") -> "fanart"
    "wikimedia.org/" in url -> "wikidata"
    else -> "other"
}

/**
 * The file of the logo at [url] sharp enough for a television: TMDB's original where [url] names its
 * 500 px copy, and that copy when the original cannot be had. The kept address stays as it is.
 */
internal suspend fun <T : Any> heroLogoFile(url: String, pixels: Int, fetch: suspend (String) -> T?): T? {
    val sharp = MetaImageSize.atLeast(url, pixels)
    return (if (sharp != url) fetch(sharp) else null) ?: fetch(url)
}

/** The page's ink for a hero logo that would not read on the page, as every other title logo is inked. */
@Composable
fun heroLogoTint(logo: HeroLogoPicture): ColorFilter? =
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

/** A stand-in's width, half the sharp one, so a quarter of its memory. */
private const val HERO_STAND_IN_PIXELS = 450

/** What all the stand-ins of one Home may take: about a dozen logos. */
private const val HERO_STAND_IN_BYTES = 4 * 1024 * 1024

/**
 * The title of [meta] for one visit of a page ([visit]): the logo at once when it is already here,
 * else held for [waitMs], else the name. A name once set stays for the visit, so a late logo never
 * swaps in under the viewer's eyes.
 *
 * [load] is false while the pages are turned quickly: nothing is fetched or decoded for a page
 * passed over. A visit that begins so shows what is in memory, a stand-in included, and the name
 * in place of an empty box until the logo it rests on is in.
 */
@Composable
fun rememberHeroLogo(meta: MetaInfo?, settled: Boolean, waitMs: Long, visit: Any, load: Boolean = true): HeroLogoState {
    val online = OnlineMetadata.current
    val enabled = online?.settings?.collectAsState()?.value?.enabled == true
    val hold = LocalHeroLogoHold.current
    val began = remember(visit) { TimeSource.Monotonic.markNow() }
    val hurried = remember(visit) { !load }
    val atOnce = remember(visit) { peekHero(online.takeIf { enabled }, meta, hold) }
    var state by remember(visit) { mutableStateOf(atOnce ?: HeroLogoState.Held) }
    var expired by remember(visit) { mutableStateOf(waitMs <= 0L) }
    // One line a visit of a page.
    var counted by remember(visit) { mutableStateOf(atOnce != null) }
    fun count(result: String, url: String?) {
        hold?.count(result, url, began.elapsedNow().inWholeMilliseconds)
    }
    LaunchedEffect(visit) {
        if (atOnce != null) {
            val url = meta?.let { online?.peekLogo(it)?.url }
            count(if (atOnce is HeroLogoState.Shown) "shown" else "none", url)
        }
        if (!expired) {
            delay(waitMs)
            expired = true
        }
    }
    val off = online == null || !enabled
    LaunchedEffect(visit, meta, off, settled, load) {
        if (counted) return@LaunchedEffect
        if (off || (meta == null && settled)) {
            if (state is HeroLogoState.Held) state = HeroLogoState.Name
            if (!off) {
                counted = true
                count("none", null)
            }
            return@LaunchedEffect
        }
        if (meta == null || online == null) return@LaunchedEffect
        if (!load) {
            peekHero(online, meta, hold)?.let { state = it }
            return@LaunchedEffect
        }
        // Asked even once the name is set, so a logo that came too late is counted as that.
        val loaded = loadHeroLogo(online, meta, hold)
        val inTime = state is HeroLogoState.Held
        if (inTime) state = loaded.logo?.let { HeroLogoState.Shown(it) } ?: HeroLogoState.Name
        counted = true
        count(
            when {
                loaded.logo != null -> if (inTime) "shown" else "late"
                !loaded.settled -> "unsettled"
                loaded.url == null -> "none"
                else -> "failed"
            },
            loaded.url,
        )
    }
    LaunchedEffect(visit, expired) {
        if (expired && state is HeroLogoState.Held) state = HeroLogoState.Name
    }
    if (state !is HeroLogoState.Held) return state
    val url = if (off || meta == null) null else online?.peekLogo(meta)?.url
    val standIn = url?.let { hold?.standIn(it) }
    return when {
        standIn != null -> HeroLogoState.Shown(standIn)
        hurried -> HeroLogoState.Name
        else -> HeroLogoState.Held
    }
}

/** A neighbouring page's logo fetched, decoded and held in [hold] while this is composed. */
@Composable
fun HoldHeroLogo(meta: MetaInfo?, hold: HeroLogoHold) {
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    val slot = remember { Any() }
    DisposableEffect(hold) { onDispose { hold.drop(slot) } }
    LaunchedEffect(meta, settings.enabled) {
        if (meta == null || !settings.enabled) {
            hold.drop(slot)
            return@LaunchedEffect
        }
        val loaded = loadHeroLogo(online, meta, hold)
        val url = loaded.url
        val logo = loaded.logo
        if (url != null && logo != null) hold.put(slot, url, logo) else hold.drop(slot)
    }
}

/**
 * The logo files of every page put on the disk, one after another from [from] outwards, and a small
 * stand-in of each decoded into [hold], so a quick turn after a turn shows its logo at once. [rest]
 * is the page come to rest on, null while a key is held: a turn cancels what was on its way.
 */
@Composable
fun WarmHeroLogos(items: List<Pair<MediaItem, Boolean>>, from: Int, rest: String?, hold: HeroLogoHold) {
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    LaunchedEffect(items, from, rest, settings.enabled) {
        if (rest == null || !settings.enabled) return@LaunchedEffect
        // Past the turn and the neighbours' own wait.
        delay(2 * HERO_PREPARE_AFTER_MS)
        for (page in prefetchOrder(items.size, from)) {
            val (item, show) = items[page]
            runCatchingCancellable {
                val info = metaFor(item, show) ?: return@runCatchingCancellable
                val url = withContext(Dispatchers.IO) { online.logoAnswer(info)?.url } ?: return@runCatchingCancellable
                if (hold.standIn(url) != null) return@runCatchingCancellable
                val file = withContext(Dispatchers.IO) {
                    heroLogoFile(url, Thumbnails.lighter(HERO_LOGO_PIXELS, full = true)) { online.image(it) }
                } ?: return@runCatchingCancellable
                val small = Thumbnails.standIn(file, HERO_STAND_IN_PIXELS) ?: return@runCatchingCancellable
                // Scanned here rather than through LogoTone, whose answer for [url] is the sharp copy's box.
                hold.keepStandIn(url, withContext(Dispatchers.Default) { scanHeroLogo(small) })
            }
        }
    }
}

private fun peekHero(online: OnlineMetadata?, meta: MetaInfo?, hold: HeroLogoHold?): HeroLogoState? {
    if (online == null || meta == null) return null
    val known = online.peekLogo(meta) ?: return null
    val url = known.url ?: return HeroLogoState.Name
    hold?.get(url)?.let { return HeroLogoState.Shown(it) }
    val picture = Thumbnails.peekOnline(url, HERO_LOGO_PIXELS, full = true) ?: return null
    val scan = LogoTone.known(url, picture) ?: return null
    return HeroLogoState.Shown(picture.withScan(scan))
}

/** [picture] with the box and the lightness of its ink, as a hero draws it. */
fun scanHeroLogo(picture: ImageBitmap): HeroLogoPicture = picture.withScan(scanLogo(picture))

/** What one ask for a hero logo came to. */
private class HeroLogoLoad(val settled: Boolean, val url: String?, val logo: HeroLogoPicture?)

private suspend fun loadHeroLogo(online: OnlineMetadata, meta: MetaInfo, hold: HeroLogoHold?): HeroLogoLoad {
    var url: String? = null
    return try {
        val answer = online.peekLogo(meta)
            ?: withContext(Dispatchers.IO) { online.logoAnswer(meta) }
            ?: return HeroLogoLoad(settled = false, url = null, logo = null)
        val address = answer.url ?: return HeroLogoLoad(settled = true, url = null, logo = null)
        url = address
        hold?.get(address)?.let { return HeroLogoLoad(true, address, it) }
        val picture = Thumbnails.peekOnline(address, HERO_LOGO_PIXELS, full = true)
            ?: Thumbnails.online(address, HERO_LOGO_PIXELS, alpha = true, full = true) {
                heroLogoFile(address, Thumbnails.lighter(HERO_LOGO_PIXELS, full = true)) { online.image(it) }
            }
            ?: return HeroLogoLoad(true, address, null)
        val scan = LogoTone.known(address, picture) ?: withContext(Dispatchers.Default) { LogoTone.of(address, picture) }
        HeroLogoLoad(true, address, picture.withScan(scan))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        HeroLogoLoad(true, url, null)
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
