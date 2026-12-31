package com.tmplayer.ui.components

/**
 * Where each row of a menu or list of cards sits, from its group number: a new group starts where the
 * number changes. [folded] rows (by index) take no height, so they are no one's neighbour: the shown
 * row beside one gets the group's round corners. A row of a later group says so
 * ([GroupPlace.afterGroup]), and [groupedCard] leaves the wider gap over the group's first row.
 */
fun groupPlaces(groups: List<Int>, folded: Set<Int> = emptySet()): List<GroupPlace> {
    val places = MutableList(groups.size) { GroupPlace(first = false, last = false) }
    val shown = groups.indices.filter { it !in folded }
    var later = false
    shown.forEachIndexed { at, row ->
        val first = at == 0 || groups[shown[at - 1]] != groups[row]
        val last = at == shown.lastIndex || groups[shown[at + 1]] != groups[row]
        if (first && at > 0) later = true
        places[row] = GroupPlace(first, last, afterGroup = later)
    }
    return places
}
