package com.tmplayer.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.tmplayer.data.Effects
import com.tmplayer.data.FeaturedPick
import com.tmplayer.online.MetaInfo
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.components.pictureColour
import com.tmplayer.ui.components.rememberBackdropArt
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.components.rememberIsPromoCover
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * What one turn of the Home carousel does, shared by television, phone, tablet and desktop: the
 * figures of the turn, the page's tint taken from the picture, and the next picture held ready.
 */

/** The figures of one turn, in milliseconds. All 0 is a plain change. */
data class HeroTurnMotion(
    /** The old picture cross-fading into the new one. */
    val pictureMs: Int,
    /** How long the words trail the picture. */
    val wordsLagMs: Int,
    /** The new words fading in. */
    val wordsMs: Int,
    /** The page's tint gliding to the new picture's colour. */
    val tintMs: Int,
) {
    /** Full: things travel. Otherwise a turn only fades or changes. */
    val moves: Boolean get() = wordsLagMs > 0

    companion object {
        /** Full all of it, Subtle one short fade, Off a plain change. The tint goes with the picture. */
        fun of(shown: Effects): HeroTurnMotion = when (shown) {
            Effects.Full -> HeroTurnMotion(Motion.Medium, Motion.ArtLeadMs, Motion.Medium, Motion.Medium)
            Effects.Subtle -> HeroTurnMotion(Motion.Short, 0, Motion.Short, Motion.Short)
            Effects.Off -> HeroTurnMotion(0, 0, 0, 0)
        }
    }
}

/** [HeroTurnMotion] for this composition; the system's "remove animations" wins. */
@Composable
fun rememberHeroTurnMotion(): HeroTurnMotion =
    HeroTurnMotion.of(if (Motion.still) Effects.Off else Motion.shown(Motion.level, rememberReducedMotion()))

private const val TINT_SHARE = 0.20f
private const val DARK_GROUND = 0.018f
private const val LIGHT_GROUND = 0.80f
private const val GLOW_SHARE = 0.55f
private const val GLOW_DARK = 0.038f
private const val GLOW_LIGHT = 0.68f

/**
 * The page's colour behind a picture of mean colour [tint]: 20 per cent of it mixed into the
 * theme's [ground], the mix lowered until the page stays dark (or, in a light theme, light) enough
 * for its words.
 */
fun heroGround(tint: Color?, ground: Color): Color {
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

/** How a picture's colour is read. Only a test sets it, to decide when the answer comes. */
var heroColourReader: (ImageBitmap) -> Color? = ::pictureColour

/** Each picture's colour, read once and kept for as long as the picture itself lives: never the picture. */
object HeroTints {
    private val known = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageBitmap, Color>())

    fun has(picture: ImageBitmap): Boolean = known.containsKey(picture)

    /** [picture]'s colour if it has been read; null before that, and for one that cannot be read. */
    fun of(picture: ImageBitmap): Color? = known[picture]?.takeIf { it != Color.Unspecified }

    fun keep(picture: ImageBitmap, colour: Color?) {
        known[picture] = colour ?: Color.Unspecified
    }

    /** Reads it on this thread: only for a plain change, which may not wait for another one. */
    fun readNow(picture: ImageBitmap): Color? {
        if (!has(picture)) keep(picture, runCatching { heroColourReader(picture) }.getOrNull())
        return of(picture)
    }

    suspend fun read(picture: ImageBitmap): Color? =
        if (has(picture)) of(picture) else withContext(Dispatchers.Default) { readNow(picture) }
}

/**
 * [picture]'s colour, read off the main thread. While a new picture is being read the colour before
 * stays, so the page never drops to no tint between two pages. [now] reads it at once instead, for
 * a change that is plain. A [hidden] picture gives no colour at all.
 */
@Composable
fun rememberHeroTint(picture: ImageBitmap?, now: Boolean = false, hidden: Boolean = false): Color? {
    var tint by remember { mutableStateOf<Color?>(null) }
    if (hidden) return null
    val at = picture?.let { if (now) HeroTints.readNow(it) else HeroTints.of(it) }
    LaunchedEffect(picture) {
        if (picture != null) tint = HeroTints.read(picture)
    }
    return if (picture != null && HeroTints.has(picture)) at ?: HeroTints.of(picture) else tint
}

/** [target] reached over [ms] (0 at once). The value is for the draw phase: reading it composes nothing. */
@Composable
fun rememberGlidingTint(target: Color, ms: Int): State<Color> =
    animateColorAsState(target, Motion.settle(ms.coerceAtLeast(0)), label = "heroTint")

private fun isCovered(source: BackdropSource): Boolean = source.gated?.let { SensitiveGate.hidden(it) } == true

/** What a page's picture is drawn from: the same answer on every device and for the page to come. */
@Composable
fun rememberHeroSource(pick: FeaturedPick, chat: String, meta: MetaInfo?): BackdropSource {
    val item = pick.item
    val cover = rememberCover(item, chat)
    // An uploader's advert on the cover is not the hero's picture: the generated cover stands in, and a provider's art still wins.
    val promo = rememberIsPromoCover(item.miniThumbnail, item.thumbnailFileId, item.thumbnailKey)
    // The picture the viewer chose for this video ("Fix this video"), where there is no wide one.
    val ownPoster = rememberOwnPosterUrl(item).takeIf { !pick.isShow }
    return remember(item, meta?.wideUrl, meta?.posterUrl, ownPoster, cover, promo) {
        val poster = ownPoster ?: meta?.posterUrl
        if (promo) {
            BackdropSource(null, 0, cover, meta?.wideUrl, poster, gated = item)
        } else {
            BackdropSource(item.miniThumbnail, item.thumbnailFileId, cover, meta?.wideUrl, poster, gated = item, largeFileId = item.largeCoverFileId)
        }
    }
}

/** How long after a turn the next page's picture is asked for. */
const val HERO_PREPARE_AFTER_MS = 1_000L

/** How long a picture may then take to come before its page is passed over at the turn: within the dwell. */
const val HERO_PICTURE_WAIT_MS = 5_000L

/**
 * The pages the carousel may turn to by itself. The one to come is decoded ahead
 * ([PrepareHeroPicture]); a page whose picture did not come is passed over, so a turn never shows a
 * spinner or an empty frame. A press of Left or Right goes anywhere.
 */
class HeroPictures {
    private val state = mutableStateMapOf<String, Boolean>()

    val hasFailed: Boolean get() = state.containsValue(false)

    /** Gives every failed page its turn again: its picture is asked for anew. */
    fun retry() {
        state.keys.filter { state[it] == false }.forEach { state.remove(it) }
    }

    /** The picture of [key] is in, or there is none to fetch for it. */
    fun ready(key: String) {
        state[key] = true
    }

    /** [key]'s picture did not come; a later [ready] takes this back. */
    fun failed(key: String) {
        if (state[key] != true) state[key] = false
    }

    fun isReady(key: String): Boolean = state[key] == true

    /** The key to turn to from [current], passing over the failed; null where every other page failed. */
    fun next(keys: List<String>, current: String): String? {
        val at = keys.indexOf(current).coerceAtLeast(0)
        val step = turnStep(keys.size, at) { state[keys[it]] == false }
        return if (step == 0) null else keys[(at + step) % keys.size]
    }
}

/** How long a page whose picture failed is passed over before it is tried again. */
const val HERO_RETRY_MS = 30_000L

/** The [HeroPictures] of one set of pages; a failed one is tried again after [HERO_RETRY_MS]. */
@Composable
fun rememberHeroPictures(pages: Any): HeroPictures {
    val pictures = remember(pages) { HeroPictures() }
    val failed = pictures.hasFailed
    LaunchedEffect(pictures, failed) {
        if (failed) {
            delay(HERO_RETRY_MS)
            pictures.retry()
        }
    }
    return pictures
}

/** A covered (18+) picture is never fetched, so there is nothing to wait for: the page stands as it is. */
fun heroPictureReady(source: BackdropSource, art: BackdropArt?, covered: Boolean): Boolean =
    art != null && (art.picture != null || covered || (source.wideUrl == null && source.posterUrl == null && source.thumbnailFileId == 0))

/** How many pages on from [current] the next turn goes: the first that has not [failed], else 0. */
fun turnStep(count: Int, current: Int, failed: (Int) -> Boolean): Int =
    (1 until count).firstOrNull { !failed((current + it).mod(count)) } ?: 0

/** Fetches and decodes [pick]'s picture ahead of its turn and tells [pictures] how it went. Draws nothing. */
@Composable
fun PrepareHeroPicture(pick: FeaturedPick, chat: String, meta: MetaInfo?, drawn: Int, pictures: HeroPictures) {
    // Not while the turn before is still moving: a fetch and a decode beside it drop its frames on a weak device.
    var due by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(HERO_PREPARE_AFTER_MS)
        due = true
    }
    if (due) PreparedPicture(pick, chat, meta, drawn, pictures)
}

@Composable
private fun PreparedPicture(pick: FeaturedPick, chat: String, meta: MetaInfo?, drawn: Int, pictures: HeroPictures) {
    val source = rememberHeroSource(pick, chat, meta)
    val art = rememberBackdropArt(source, drawn)
    val covered = isCovered(source)
    val ready = heroPictureReady(source, art, covered)
    // The colour is read now too, so the tint starts with the picture.
    rememberHeroTint(art?.picture, hidden = covered)
    LaunchedEffect(pick.key, ready, pictures) { if (ready) pictures.ready(pick.key) }
    LaunchedEffect(pick.key, pictures) {
        delay(HERO_PICTURE_WAIT_MS)
        pictures.failed(pick.key)
    }
}

/**
 * The tint behind a phone's, tablet's or desktop's carousel: the colour of [source]'s picture,
 * held dark (or light) enough for the words, gliding from page to page. Read it in the draw phase.
 */
@Composable
fun rememberHeroPageTint(source: BackdropSource?, drawn: Int): State<Color> {
    val art = source?.let { rememberBackdropArt(it, drawn) }
    val ground = Tone.background
    val ms = rememberHeroTurnMotion().tintMs
    val tint = rememberHeroTint(art?.picture, now = ms == 0, hidden = source != null && isCovered(source))
    return rememberGlidingTint(heroGround(tint, ground), ms)
}

/**
 * [tint] as a glow on the page under a phone's carousel: more of the colour than [heroGround]
 * takes, still dark (or light) enough that a heading reads at 4.5:1 and more on it.
 */
fun heroGlowColour(tint: Color?, ground: Color): Color {
    if (tint == null) return ground
    val light = ground.luminance() > 0.5f
    var share = GLOW_SHARE
    while (share > 0f) {
        val mixed = tint.copy(alpha = share).compositeOver(ground)
        val l = mixed.luminance()
        if (if (light) l >= GLOW_LIGHT else l <= GLOW_DARK) return mixed
        share -= 0.01f
    }
    return ground
}

/** [rememberHeroPageTint] for the glow under the carousel: the same picture, gliding the same way. */
@Composable
fun rememberHeroPageGlow(source: BackdropSource?, drawn: Int): State<Color> {
    val art = source?.let { rememberBackdropArt(it, drawn) }
    val ms = rememberHeroTurnMotion().tintMs
    val tint = rememberHeroTint(art?.picture, now = ms == 0, hidden = source != null && isCovered(source))
    return rememberGlidingTint(heroGlowColour(tint, Tone.background), ms)
}

/** [tint] at the top going into [ground] at the foot, as one flat gradient, behind the content. It shows where the picture fades out. */
fun Modifier.heroTintGround(tint: State<Color>, ground: Color): Modifier = drawWithCache {
    var of = Color.Unspecified
    var brush: Brush? = null
    onDrawBehind {
        val now = tint.value
        if (now == ground) return@onDrawBehind
        if (now != of) {
            of = now
            brush = Brush.verticalGradient(0f to now, 1f to ground)
        }
        brush?.let { drawRect(it) }
    }
}
