package com.tmplayer.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import com.tmplayer.ui.components.BackdropSource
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
        /** Full all of it, Subtle one short fade with the tint in it, Off a plain change. */
        fun of(shown: Effects): HeroTurnMotion = when (shown) {
            Effects.Full -> HeroTurnMotion(Motion.Slow, Motion.ArtLeadMs, Motion.Normal, Motion.HeroTintMs)
            Effects.Subtle -> HeroTurnMotion(Motion.Fast, 0, Motion.Fast, Motion.Fast)
            Effects.Off -> HeroTurnMotion(0, 0, 0, 0)
        }
    }
}

/** [HeroTurnMotion] for this composition; the system's "remove animations" wins. */
@Composable
fun rememberHeroTurnMotion(): HeroTurnMotion = HeroTurnMotion.of(Motion.shown(Motion.level, rememberReducedMotion()))

private const val TINT_SHARE = 0.20f
private const val DARK_GROUND = 0.018f
private const val LIGHT_GROUND = 0.80f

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

/** Each picture's colour, read once. The most recent [MAX_TINTS] are kept, by the picture itself. */
internal object HeroTints {
    private const val MAX_TINTS = 24
    private val known = ArrayList<Pair<ImageBitmap, Color?>>()

    fun has(picture: ImageBitmap): Boolean = synchronized(known) { known.any { it.first === picture } }

    fun of(picture: ImageBitmap): Color? = synchronized(known) { known.firstOrNull { it.first === picture }?.second }

    fun keep(picture: ImageBitmap, colour: Color?) = synchronized(known) {
        known.removeAll { it.first === picture }
        known.add(picture to colour)
        if (known.size > MAX_TINTS) known.removeAt(0)
        Unit
    }
}

/**
 * [picture]'s colour, read off the main thread and kept for it. While a new picture is being read
 * the colour before stays, so the page never drops to no tint between two pages.
 */
@Composable
fun rememberHeroTint(picture: ImageBitmap?): Color? {
    var tint by remember { mutableStateOf(picture?.let { HeroTints.of(it) }) }
    LaunchedEffect(picture) {
        if (picture == null) return@LaunchedEffect
        if (!HeroTints.has(picture)) {
            val read = withContext(Dispatchers.Default) { runCatching { pictureColour(picture) }.getOrNull() }
            HeroTints.keep(picture, read)
        }
        tint = HeroTints.of(picture)
    }
    return picture?.let { HeroTints.of(it) } ?: tint
}

/** [target] reached over [ms] (0 at once). The value is for the draw phase: reading it composes nothing. */
@Composable
fun rememberGlidingTint(target: Color, ms: Int): State<Color> =
    animateColorAsState(target, if (ms <= 0) snap() else tween(ms, easing = Motion.Standard), label = "heroTint")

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
            BackdropSource(item.miniThumbnail, item.thumbnailFileId, cover, meta?.wideUrl, poster, gated = item)
        }
    }
}

/** How long after a turn the next page's picture is asked for. */
private const val HERO_PREPARE_AFTER_MS = 1_000L

/** How long a picture may then take to come before its page is passed over at the turn: within the dwell. */
const val HERO_PICTURE_WAIT_MS = 5_000L

/**
 * The pages the carousel may turn to by itself. The one to come is decoded ahead
 * ([PrepareHeroPicture]); a page whose picture did not come is passed over, so a turn never shows a
 * spinner or an empty frame. A press of Left or Right goes anywhere.
 */
class HeroPictures {
    private val state = mutableStateMapOf<String, Boolean>()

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
    val nothingToFetch = source.wideUrl == null && source.posterUrl == null && source.thumbnailFileId == 0
    val ready = art != null && (art.picture != null || nothingToFetch)
    // The colour is read now too, so the tint starts with the picture.
    rememberHeroTint(art?.picture)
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
    return rememberGlidingTint(heroGround(rememberHeroTint(art?.picture), ground), rememberHeroTurnMotion().tintMs)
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
