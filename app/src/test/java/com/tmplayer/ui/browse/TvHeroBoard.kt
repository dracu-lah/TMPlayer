package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.online.HeroLogoPicture
import com.tmplayer.ui.online.HeroLogoState
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.TmType

/** The hero's words, buttons and dots at the carousel's own places, for the tests. */
@Composable
internal fun HeroBoard(
    title: String,
    logo: HeroLogoState,
    facts: HeroFacts,
    description: String,
    height: Dp,
    reservedLines: Int = 0,
    play: String = "Play",
    details: String = "Details",
    pages: Int = 5,
    words: Boolean = true,
) {
    Box(Modifier.fillMaxWidth().height(height)) {
        if (words) {
            HeroStack(
                title = title,
                logo = logo,
                facts = facts,
                description = description,
                reservedLines = reservedLines,
                reserveFacts = reservedLines > 0,
                bottom = height - BUTTONS_FOOT - HERO_PILL_HEIGHT - HERO_STEP,
                topLimit = TV_BAR_HEIGHT + 3.dp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = Tv.SafeH).fillMaxHeight().width(HERO_FACTS_WIDTH),
            )
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = Tv.SafeH, bottom = BUTTONS_FOOT),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeroPill(label = play, onClick = {}, hero = true)
            TvDetailsPill(label = details, onClick = {})
        }
        TvCarouselPager(
            count = pages,
            current = 0,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = Tv.SafeH - 4.dp, bottom = BUTTONS_FOOT).height(HERO_PILL_HEIGHT),
        )
    }
}

internal fun facts(
    year: String? = "2019",
    genres: List<String> = listOf("Drama", "Mystery"),
    length: String? = "2h 04m",
    rating: String? = "8.0",
    kind: String? = null,
    progress: Float? = null,
) = HeroFacts(
    kind, year, genres, progress, length,
    rating?.let { com.tmplayer.online.MetaScore(com.tmplayer.online.ScoreSource.Tmdb, it.toDouble()) }, rating,
)

internal val NO_FACTS = facts(year = null, genres = emptyList(), length = null, rating = null)

/** A flat logo [ratio] wide for one high, all ink. */
internal fun flatLogo(ratio: Float, colour: Int = -1): HeroLogoState {
    val h = 100
    val w = (h * ratio).toInt()
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
    return HeroLogoState.Shown(HeroLogoPicture(bitmap.asImageBitmap(), 0, 0, w, h))
}
