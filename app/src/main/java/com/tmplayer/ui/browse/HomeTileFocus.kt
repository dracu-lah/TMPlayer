package com.tmplayer.ui.browse

import com.tmplayer.data.HomeRow
import com.tmplayer.data.ShelfEntry

/** A tile of Recently added or of a chat's row: the row's key and place, the tile's key (null for the row as a whole) and place. */
internal data class TileSpot(val row: String, val rowIndex: Int, val key: String?, val index: Int)

private fun tilesOf(row: HomeRow): List<ShelfEntry> = when (row) {
    is HomeRow.Chat -> row.entries
    is HomeRow.Recent -> row.entries
    is HomeRow.Releases -> row.entries
    else -> emptyList()
}

/**
 * Where the remote goes when a rebuild takes away the tile it is on at [spot] (Hide watched, after
 * the player): the tile now in its place, or, the row gone, the first of the row now in the row's
 * place. Null while the tile is still there.
 */
internal fun standInFor(rows: List<HomeRow>, spot: TileSpot): TileSpot? {
    val at = rows.indexOfFirst { it.key == spot.row }
    val tiles = rows.getOrNull(at)?.let(::tilesOf).orEmpty()
    if (tiles.any { it.key == spot.key }) return null
    if (tiles.isNotEmpty()) {
        val index = spot.index.coerceIn(0, tiles.lastIndex)
        return TileSpot(spot.row, at, tiles[index].key, index)
    }
    if (rows.isEmpty()) return null
    val next = spot.rowIndex.coerceIn(0, rows.lastIndex)
    return TileSpot(rows[next].key, next, tilesOf(rows[next]).firstOrNull()?.key, 0)
}
