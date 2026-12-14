package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure [BackdropChain.order] tests (T1.23): tall vs wide, ownPoster priority, episode backdrop over still, frame width cap. */
class BackdropChainTest {

    private val showWithEpisode = MetaInfo(
        provider = MetaProvider.Tmdb,
        id = "100",
        kind = MetaKind.Show,
        title = "Harbour Notes",
        year = 2024,
        posterUrl = "https://image.tmdb.org/t/p/w342/poster.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w780/backdrop.jpg",
        episode = MetaEpisode(
            season = 1,
            number = 4,
            name = "The Lighthouse",
            stillUrl = "https://image.tmdb.org/t/p/w300/still.jpg",
        ),
    )

    @Test
    fun tallBoxPrefersOwnPosterThenPosterThenBackdropThenFrameThenCover() {
        val steps = BackdropChain.order(
            meta = showWithEpisode,
            ownPoster = "own-poster://1",
            frameWidth = 320,
            boxAspect = 0.67f,
        )
        assertEquals(
            listOf(
                BackdropChain.Step.OwnPoster("own-poster://1"),
                BackdropChain.Step.Poster("https://image.tmdb.org/t/p/w342/poster.jpg"),
                BackdropChain.Step.Backdrop("https://image.tmdb.org/t/p/w780/backdrop.jpg"),
                BackdropChain.Step.Frame,
                BackdropChain.Step.Cover,
            ),
            steps,
        )
    }

    @Test
    fun wideBoxPrefersOwnPosterThenBackdropThenPosterAndNeverUsesEpisodeStill() {
        val steps = BackdropChain.order(
            meta = showWithEpisode,
            ownPoster = null,
            frameWidth = 320,
            boxAspect = 16f / 9f,
        )
        assertEquals(
            listOf(
                BackdropChain.Step.Backdrop("https://image.tmdb.org/t/p/w780/backdrop.jpg"),
                BackdropChain.Step.Poster("https://image.tmdb.org/t/p/w342/poster.jpg"),
                BackdropChain.Step.Frame,
                BackdropChain.Step.Cover,
            ),
            steps,
        )
        // Episode page primaryUrl uses the show's backdrop, never the episode still.
        assertEquals("https://image.tmdb.org/t/p/w780/backdrop.jpg", BackdropChain.primaryUrl(showWithEpisode))
    }

    @Test
    fun narrowFrameUnder160PxIsSkippedToCover() {
        val steps = BackdropChain.order(meta = null, ownPoster = null, frameWidth = 159, boxAspect = 16f / 9f)
        assertEquals(listOf(BackdropChain.Step.Cover), steps)

        val exact = BackdropChain.order(meta = null, ownPoster = null, frameWidth = 160, boxAspect = 16f / 9f)
        assertEquals(listOf(BackdropChain.Step.Frame, BackdropChain.Step.Cover), exact)
    }

    @Test
    fun nullAndNonFiniteInputsStaySafe() {
        assertEquals(listOf(BackdropChain.Step.Cover), BackdropChain.order(null, "   ", -10, Float.NaN))
        assertEquals(listOf(BackdropChain.Step.Cover), BackdropChain.order(null, null, 0, 0f))
        assertNull(BackdropChain.primaryUrl(null))
        assertNull(BackdropChain.fallbackPosterUrl(null))
    }
}
