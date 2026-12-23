package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SplitPieces
import com.tmplayer.i18n.Messages

/** A card as "Same video as..." lists it: its name and year, then what tells it from another. */
fun sameVideoRow(card: MediaItem, s: Messages): Pair<String, String?> {
    val year = card.titleYear ?: SeriesShelf.episodeOf(card).year
    val name = SeriesShelf.tileTitle(card)
    val label = if (year == null || "$year" in name) name else "$name ($year)"
    val facts = listOfNotNull(
        card.durationSec.takeIf { it > 0 }?.let { s.formatter.duration(it.toLong()) },
        card.sizeBytes.takeIf { it > 0 }?.let { SplitPieces.sizeFact(card, s.formatter.size(it)) },
        com.tmplayer.data.VideoCopies.qualityLabel(card),
    ).joinToString("  ·  ")
    return label to facts.ifBlank { null }
}
