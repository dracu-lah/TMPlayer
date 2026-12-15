package com.tmplayer.data

import kotlin.math.roundToInt

/**
 * The value mapping of a slider that walks a short list of stored choices (double tap seconds, the
 * controls timeout, the interface size) instead of a free number. The slider's position is the
 * index into the list, so the stored values and what [com.tmplayer.player.TouchPrefs] sanitises
 * against never change: a drag only ever lands on one of them.
 */
object ChoiceScale {

    /**
     * The choices with [current] among them when the list lacks it (a value set before the list
     * shrank, or restored from a backup), so a slider never shows a value it cannot sit on.
     * [order] decides where it goes; the default is the list's own order with the value last.
     */
    fun <T> including(choices: List<T>, current: T, order: Comparator<T>? = null): List<T> =
        if (current in choices) choices else if (order == null) choices + current else (choices + current).sortedWith(order)

    /** The slider position of [value]: its index, or the first when it is not there. */
    fun <T> positionOf(choices: List<T>, value: T): Int = choices.indexOf(value).coerceAtLeast(0)

    /** The choice a slider [raw] position (a float from a drag) snaps to, held inside the list. Null for an empty list. */
    fun <T> valueAt(choices: List<T>, raw: Float): T? {
        if (choices.isEmpty() || raw.isNaN()) return null
        return choices[snap(raw, choices.size)]
    }

    /** The index a raw slider position snaps to among [count] choices; garbage lands on the first. */
    fun snap(raw: Float, count: Int): Int {
        if (count <= 0 || raw.isNaN()) return 0
        return raw.roundToInt().coerceIn(0, count - 1)
    }

    /** The number of in-between stops a Material slider over [count] choices takes (its ends are not counted). */
    fun stops(count: Int): Int = (count - 2).coerceAtLeast(0)
}

/**
 * The two thumbs of the video size limits slider. Both sit on one ladder of sizes, "Any size" to
 * "No limit", but each stops only on the choices its own row has always offered
 * ([SizeFilter.MIN_CHOICES] for the smallest, [SizeFilter.MAX_CHOICES] for the largest, plus a
 * custom value kept from before), so what is stored is the same as with the old rows.
 */
class SizeLadder private constructor(
    minChoices: List<Long>,
    maxChoices: List<Long>,
) {
    /** Every stop, ascending: "Any size" first, "No limit" last. */
    val stops: List<Long> = (minChoices + maxChoices).distinct().sorted()

    /** The stops (indices into [stops]) the smallest thumb may take. */
    val minStops: List<Int> = stops.indices.filter { stops[it] in minChoices }

    /** The stops (indices into [stops]) the largest thumb may take. */
    val maxStops: List<Int> = stops.indices.filter { stops[it] in maxChoices }

    fun minPosition(bytes: Long): Int = ChoiceScale.positionOf(stops, SizeFilter.effectiveMin(bytes))
    fun maxPosition(bytes: Long): Int = ChoiceScale.positionOf(stops, SizeFilter.effectiveMax(bytes))

    /** The nearest stop the smallest thumb may take to a raw slider [position]. */
    fun snapMin(position: Float): Int = nearest(minStops, position)

    /** The nearest stop the largest thumb may take to a raw slider [position]. */
    fun snapMax(position: Float): Int = nearest(maxStops, position)

    private fun nearest(allowed: List<Int>, position: Float): Int {
        if (allowed.isEmpty()) return 0
        if (position.isNaN()) return allowed.first()
        return allowed.minByOrNull { kotlin.math.abs(it - position) } ?: allowed.first()
    }

    companion object {
        /** The ladder for the limits now stored, with a custom floor or ceiling kept on it. */
        fun of(storedMin: Long, storedMax: Long): SizeLadder =
            SizeLadder(SizeFilter.minChoices(storedMin), SizeFilter.maxChoices(storedMax))
    }
}
