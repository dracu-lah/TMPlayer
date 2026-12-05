package com.tmplayer.ui.browse

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CustomPoster
import com.tmplayer.data.CustomPosters
import com.tmplayer.data.MediaItem
import com.tmplayer.data.decodeImage
import com.tmplayer.i18n.Strings
import com.tmplayer.ui.components.rememberCorrection
import com.tmplayer.ui.online.MetaPicture
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * "Choose your own picture" (issue 37, 2026-12-05), the part every screen shares: reading a chosen
 * file safely into a stored-size poster, the words for each way that can fail, the preview, and the
 * address a tile draws a video's own picture by. Nothing here reads the network or writes to Telegram.
 */

/** Why a picture was not taken, or not kept. Each has a plain sentence ([ownPosterMessage]). */
enum class OwnPosterFault { Empty, TooBig, Type, Animated, Pixels, Damaged, Small, Read, Full, Space, Failed }

/** What a chosen file came to. */
sealed interface OwnPosterPrep {
    /** [jpeg] is what is stored; [preview] is that same picture decoded, the crop the viewer sees. */
    class Ready(val jpeg: ByteArray, val preview: ImageBitmap?) : OwnPosterPrep

    class Refused(val fault: OwnPosterFault) : OwnPosterPrep
}

/**
 * Checks and prepares a file the viewer picked. [bytes] is what the host read (at most
 * [CustomPoster.MAX_FILE_BYTES] plus one, null when the file could not be opened); [tooBig] when the
 * host stopped reading at the cap. The type comes from the bytes, never the name. Runs off the main
 * thread; every failure is a [OwnPosterPrep.Refused], none is thrown.
 */
suspend fun prepareOwnPoster(bytes: ByteArray?, tooBig: Boolean = false): OwnPosterPrep = withContext(Dispatchers.Default) {
    if (tooBig) return@withContext OwnPosterPrep.Refused(OwnPosterFault.TooBig)
    if (bytes == null) return@withContext OwnPosterPrep.Refused(OwnPosterFault.Read)
    when (val probe = CustomPoster.probe(bytes)) {
        is CustomPoster.Probe.Refused -> OwnPosterPrep.Refused(faultOf(probe.why))
        is CustomPoster.Probe.Picture -> {
            val jpeg = encodeOwnPosterOrNull(bytes, probe)
            if (jpeg == null) OwnPosterPrep.Refused(OwnPosterFault.Damaged) else OwnPosterPrep.Ready(jpeg, decodeImage(jpeg))
        }
    }
}

private fun encodeOwnPosterOrNull(bytes: ByteArray, picture: CustomPoster.Probe.Picture): ByteArray? =
    com.tmplayer.data.encodeOwnPoster(bytes, picture)?.takeIf { it.isNotEmpty() && it.size <= CustomPoster.MAX_STORED_BYTES }

private fun faultOf(why: CustomPoster.Refusal): OwnPosterFault = when (why) {
    CustomPoster.Refusal.Empty -> OwnPosterFault.Empty
    CustomPoster.Refusal.TooBig -> OwnPosterFault.TooBig
    CustomPoster.Refusal.NotAPicture -> OwnPosterFault.Type
    CustomPoster.Refusal.Animated -> OwnPosterFault.Animated
    CustomPoster.Refusal.TooManyPixels -> OwnPosterFault.Pixels
    CustomPoster.Refusal.Damaged -> OwnPosterFault.Damaged
    CustomPoster.Refusal.TooSmall -> OwnPosterFault.Small
}

/** The sentence for [fault], in the viewer's language. */
fun ownPosterMessage(fault: OwnPosterFault, s: Strings): String = when (fault) {
    OwnPosterFault.Empty -> s.fixOwnErrEmpty
    OwnPosterFault.TooBig -> s.fixOwnErrBig
    OwnPosterFault.Type -> s.fixOwnErrType
    OwnPosterFault.Animated -> s.fixOwnErrAnimated
    OwnPosterFault.Pixels -> s.fixOwnErrPixels
    OwnPosterFault.Damaged, OwnPosterFault.Failed -> s.fixOwnErrDamaged
    OwnPosterFault.Small -> s.fixOwnErrSmall
    OwnPosterFault.Read -> s.fixOwnErrRead
    OwnPosterFault.Full -> s.fixOwnErrFull(CustomPoster.MAX_COUNT)
    OwnPosterFault.Space -> s.fixOwnErrSpace
}

/** What [CustomPosters.put] not being done means to the viewer. */
fun faultOf(put: CustomPosters.Put): OwnPosterFault = when (put) {
    CustomPosters.Put.Done -> OwnPosterFault.Failed
    CustomPosters.Put.Full -> OwnPosterFault.Full
    CustomPosters.Put.NoSpace -> OwnPosterFault.Space
    CustomPosters.Put.Refused, CustomPosters.Put.Failed -> OwnPosterFault.Failed
}

/**
 * The address to draw [item]'s own picture by, or null: the correction says it has one (a flag that
 * also travels to other devices) and this device holds the file. Falls back to the online poster or
 * the thumbnail for a flag with no file here. Redraws when the picture is chosen, replaced or removed.
 */
@Composable
fun rememberOwnPosterUrl(item: MediaItem): String? {
    val flagged = rememberCorrection(item.id)?.ownPoster == true
    if (!flagged) return null
    val held: State<Map<String, Long>> = CustomPosters.state.collectAsState()
    val id = item.id
    return remember(id, held.value[id]) { CustomPosters.urlOf(id) }
}

/**
 * The same, for code that is not composing (a widget, a Watch Next row): from the corrections now.
 */
fun ownPosterUrlNow(id: String): String? =
    if (com.tmplayer.data.VideoCorrections.current[id]?.ownPoster == true) CustomPosters.urlOf(id) else null

/** The poster the viewer chose: what a tile draws in place of an online one. */
fun posterUrlFor(own: String?, meta: com.tmplayer.online.MetaInfo?): String? = own ?: meta?.posterUrl

/**
 * The picture chosen in the open sheet (the crop as it will be stored), else the one already kept,
 * at [width], always two by three, with a plain frame so a dark picture still reads on a dark sheet.
 */
@Composable
fun OwnPosterPreview(state: FixVideoState, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 72.dp, description: String? = null) {
    val shape = RoundedCornerShape(6.dp)
    val chosen = state.ownPreview
    val kept = rememberOwnPosterUrl(state.item).takeIf { state.fix.ownPoster && chosen == null }
    Box(
        modifier
            .width(width)
            .aspectRatio(2f / 3f)
            .clip(shape)
            .background(Tone.surface),
    ) {
        when {
            chosen != null -> Image(chosen, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            kept != null -> MetaPicture(kept, Modifier.fillMaxSize(), maxWidth = 240, contentDescription = description)
        }
    }
}
