package com.tmplayer.ui.browse

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.HandMerge
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.i18n.Messages

/**
 * The cards of [item]'s chat that "Same video as..." offers, searched on [owner]'s client only
 * (HX88): none, and no more pages, once another profile is open or a switch is under way.
 */
suspend fun sameVideoCards(item: MediaItem, owner: AccountStamp): List<MediaItem> {
    val session = Td.sessionFor(owner) ?: return emptyList()
    val repository = ChatRepository(session.client)
    return HandMerge.find(item) { query, cursors ->
        if (OwnedSessions.mayAct(owner)) repository.mediaPage(item.chatId, cursors, query = query) else null
    }
}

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
