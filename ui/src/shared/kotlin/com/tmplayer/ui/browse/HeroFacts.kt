package com.tmplayer.ui.browse

import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaScore
import com.tmplayer.online.withProviderScore
import com.tmplayer.ui.online.scoreSiteName

/**
 * The television hero's facts, one part each, in the order they are drawn: Series (only a show says
 * what it is), the year, up to two genres, the length or the time left, then the one rating.
 */
data class HeroFacts(
    val kind: String?,
    val year: String?,
    val genres: List<String>,
    /** How far in, 0 to 1, for the bar before the time left; null when nothing is being watched. */
    val progress: Float?,
    val length: String?,
    /** Out of ten, as "8.0"; null for none. */
    val rating: String?,
    /** What a screen reader says for it, the site and the scale with it. */
    val ratingSpoken: String? = null,
) {
    val isEmpty: Boolean get() = kind == null && year == null && genres.isEmpty() && length == null && rating == null
}

fun heroFacts(
    pick: FeaturedPick,
    meta: MetaInfo?,
    extras: MetaExtras?,
    s: Messages,
    leftSec: Long? = null,
    progress: Float? = null,
): HeroFacts {
    val series = pick.series
    val item = pick.item
    val watching = leftSec != null && leftSec > 0
    val length = if (leftSec != null && leftSec > 0) {
        s.browseTimeLeft(s.formatter.duration(leftSec))
    } else if (series != null) {
        (extras?.seasons ?: series.seasons.count { it.number > 0 }.takeIf { it > 1 })?.let { s.metadataSeasons(it) }
    } else {
        (extras?.runtimeMin?.let { it * 60L } ?: item.durationSec.toLong().takeIf { it > 0 })?.let { s.formatter.duration(it) }
    }
    val score = heroScore(extras, meta)
    val outOfTen = score?.let { if (it.outOfHundred) it.value / 10.0 else it.value }?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
    val rating = outOfTen?.let { s.formatter.decimal(it, 1) }
    return HeroFacts(
        kind = if (pick.isShow) s.homeFeaturedSeries else null,
        year = (meta?.year ?: SeriesShelf.episodeOf(item).year)?.toString(),
        genres = extras?.genres?.take(2)?.filter { it.isNotBlank() }.orEmpty(),
        progress = progress?.takeIf { watching && it.isFinite() }?.coerceIn(0f, 1f),
        length = length,
        rating = rating,
        ratingSpoken = rating?.let { s.metadataScoreOutOfTen(site = scoreSiteName(score!!.source), score = it) },
    )
}

/** The one rating a hero names: the card's pick, which the provider's own score stands in for. */
private fun heroScore(extras: MetaExtras?, meta: MetaInfo?): MetaScore? {
    val scores = (if (meta != null) extras?.withProviderScore(meta.provider) else extras)?.scores ?: return null
    return MetaScore.cardPick(scores)
}
