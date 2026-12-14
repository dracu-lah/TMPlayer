package com.tmplayer.online

/**
 * One pure ordering of the pictures a detail or series hero can draw, from best to last fallback
 * (T1.23).
 *
 * Tall boxes (portrait phone, [boxAspect] < 1) prefer a poster over a wide backdrop; wide boxes
 * (landscape, tablet, TV, desktop) prefer a wide backdrop over a poster. A viewer's own poster
 * always wins over online art. Episode pages use the show's backdrop here; episode stills belong
 * only on episode rows. A video frame narrower than [MIN_FRAME_WIDTH] (160 px) is not sharp
 * enough to stand on its own and falls through to the designed cover (used only as a blurred fill).
 */
object BackdropChain {

    const val MIN_FRAME_WIDTH = 160

    sealed interface Step {
        data class OwnPoster(val url: String) : Step
        data class Poster(val url: String) : Step
        data class Backdrop(val url: String) : Step
        data object Frame : Step
        data object Cover : Step
    }

    fun order(
        meta: MetaInfo?,
        ownPoster: String? = null,
        frameWidth: Int = 0,
        boxAspect: Float = 16f / 9f,
    ): List<Step> {
        val steps = ArrayList<Step>(5)
        val own = ownPoster?.trim()?.takeIf { it.isNotEmpty() }
        if (own != null) steps += Step.OwnPoster(own)
        val poster = meta?.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
        val backdrop = meta?.backdropUrl?.trim()?.takeIf { it.isNotEmpty() }
        val tall = boxAspect.isFinite() && boxAspect > 0f && boxAspect < 1f
        if (tall) {
            if (poster != null) steps += Step.Poster(poster)
            if (backdrop != null) steps += Step.Backdrop(backdrop)
        } else {
            if (backdrop != null) steps += Step.Backdrop(backdrop)
            if (poster != null) steps += Step.Poster(poster)
        }
        if (frameWidth >= MIN_FRAME_WIDTH) steps += Step.Frame
        steps += Step.Cover
        return steps
    }

    /** Primary URL for a hero/backdrop slot (never an episode still). */
    fun primaryUrl(
        meta: MetaInfo?,
        ownPoster: String? = null,
        boxAspect: Float = 16f / 9f,
    ): String? = order(meta, ownPoster, frameWidth = 0, boxAspect = boxAspect).firstNotNullOfOrNull {
        when (it) {
            is Step.OwnPoster -> it.url
            is Step.Backdrop -> it.url
            is Step.Poster -> it.url
            Step.Frame, Step.Cover -> null
        }
    }

    /** Fallback poster URL for a hero/backdrop slot when [primaryUrl] is a backdrop or absent. */
    fun fallbackPosterUrl(
        meta: MetaInfo?,
        ownPoster: String? = null,
    ): String? = ownPoster?.trim()?.takeIf { it.isNotEmpty() }
        ?: meta?.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
}
