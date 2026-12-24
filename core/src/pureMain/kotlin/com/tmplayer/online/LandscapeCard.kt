package com.tmplayer.online

/** What a film's or a show's card draws with Card shape set to Landscape (the `card_shape_landscape` setting). */
object LandscapeCard {
    enum class Art { Backdrop, Frame, Poster, Cover }

    /**
     * The viewer's own picture, fitted; else the backdrop; else the video's own thumbnail; else the
     * poster fitted on a plain ground; else a designed cover. A poster is never stretched or cropped.
     */
    fun art(ownPoster: String?, backdrop: String?, hasFrame: Boolean, poster: String?): Art = when {
        !ownPoster.isNullOrBlank() -> Art.Poster
        !backdrop.isNullOrBlank() -> Art.Backdrop
        hasFrame -> Art.Frame
        !poster.isNullOrBlank() -> Art.Poster
        else -> Art.Cover
    }

    /** The backdrop's address for a card [pixels] wide: TMDB's small copy where that is enough. */
    fun backdropAt(url: String, pixels: Int): String =
        if (pixels in 1..SMALL_BACKDROP) MetaImageSize.tiny(url) ?: url else url

    private const val SMALL_BACKDROP = 320
}
