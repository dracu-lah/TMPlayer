package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * Which files are listed, by size.
 *
 * Every video of a chat is listed by default ([DEFAULT_MIN] is 0). Two ways to change that, both
 * writing the same two stored values: a chat's Sort sheet and Settings have the "Hide small clips"
 * switch ([CLIP_MIN]), and Settings (Home and library) has the "Video size limits" rows, a smallest
 * and a largest video shown picked from [MIN_CHOICES] and [MAX_CHOICES] and checked by [checkMin]
 * and [checkMax] (the smallest stays below the largest). Home and the notifications keep a floor of
 * their own ([HOME_MIN], [NOTIFY_MIN]) so trailers do not fill Recently added or ping, unless the
 * smallest video shown is larger. The sliders of before the R1 redesign (2026-11) are gone; the rows
 * came back as plain choices (2026-12, a viewer could no longer find the numbers).
 */
object SizeFilter {

    const val MB = 1024L * 1024
    const val GB = 1024L * MB

    /** No minimum: the bottom of the old slider, and now the default. */
    const val FLOOR = 0L
    const val CEILING = 8 * GB

    /**
     * Every video of a chat is listed. Was 400 MB until 2026-11: it hid every phone clip and
     * forwarded video, and the only cue was an "n hidden" chip (R1, design/redesign).
     */
    const val DEFAULT_MIN = FLOOR

    /** What "Hide small clips" hides below: trailers, samples, short clips. */
    const val CLIP_MIN = 50 * MB

    /**
     * The default until 2026-11. It was never a choice, so a stored value equal to it reads as
     * "not set" ([effectiveMin]).
     */
    const val OLD_DEFAULT_MIN = 400 * MB

    /** Home's rows leave out what is under this, so trailers and samples do not fill Recently added. */
    const val HOME_MIN = CLIP_MIN

    /** New video and episode alerts leave out what is under this, so a clip does not ping. */
    const val NOTIFY_MIN = CLIP_MIN

    /** No upper bound: the top of the old slider, which [matches] reads as "anything". */
    const val DEFAULT_MAX = CEILING

    /**
     * A file passes when it sits inside the bounds.
     *
     * Files of unknown size always pass: Telegram sometimes reports zero for a document, and
     * hiding something because it could not be measured would silently lose real videos.
     */
    fun matches(sizeBytes: Long, minBytes: Long, maxBytes: Long): Boolean {
        if (sizeBytes <= 0) return true
        if (sizeBytes < minBytes) return false
        // The top means "no upper bound" rather than "exactly 8 GB".
        if (maxBytes >= CEILING) return true
        return sizeBytes <= maxBytes
    }

    /**
     * The minimum a stored `min_size_bytes` means: nothing stored, zero or the old default of
     * 400 MB is "not set" (0); a value chosen on purpose keeps working.
     */
    fun effectiveMin(stored: Long?): Long = when {
        stored == null || stored <= FLOOR || stored == OLD_DEFAULT_MIN -> FLOOR
        else -> stored
    }

    /** The maximum a stored `max_size_bytes` means: nothing stored or a nonsense value is "no limit". */
    fun effectiveMax(stored: Long?): Long = when {
        stored == null || stored <= FLOOR || stored > CEILING -> CEILING
        else -> stored
    }

    /**
     * Whether the "Hide small clips" switch reads on: the smallest video shown is the clip floor
     * ([CLIP_MIN]) or higher, the switch's own 50 MB or a higher one chosen in Settings (which the
     * switch then keeps, see [clipSwitchFloor]). A floor below it (10 or 25 MB) leaves the switch off:
     * it hides no clip the switch is named for.
     */
    fun hidesSmallClips(minBytes: Long): Boolean = minBytes >= CLIP_MIN

    /**
     * The floor to store when "Hide small clips" is pressed, or null to store none ("Any size"). On
     * keeps a floor of the clip floor or higher already chosen (a 300 MB floor is not overwritten by
     * 50 MB; Reset still removes it) and writes [CLIP_MIN] over a lower one; off removes the key.
     */
    fun clipSwitchFloor(storedMin: Long?, on: Boolean): Long? {
        if (!on) return null
        val current = effectiveMin(storedMin)
        return if (current >= CLIP_MIN) current else CLIP_MIN
    }

    /** The smallest video shown, as Settings offers it: "Any size" and then the floors a viewer would pick. */
    val MIN_CHOICES: List<Long> = listOf(FLOOR, 10 * MB, 25 * MB, CLIP_MIN, 100 * MB, 250 * MB, 500 * MB, GB)

    /**
     * The largest video shown: "No limit" ([CEILING] is the top, which [matches] reads as anything),
     * then the caps. Nothing above 4 GB: Telegram's largest file is 4 GB, so 8 or 16 GB would read
     * as "No limit" with another name.
     */
    val MAX_CHOICES: List<Long> = listOf(CEILING, GB, 2 * GB, 4 * GB)

    /**
     * The smallest-size choices with [current] among them when it is a value the list lacks (a floor
     * set before, or restored from a backup), so a row never shows a value it cannot step from.
     */
    fun minChoices(current: Long): List<Long> {
        val value = effectiveMin(current)
        return if (value in MIN_CHOICES) MIN_CHOICES else (MIN_CHOICES + value).sorted()
    }

    /** The largest-size choices with [current] among them, "No limit" always first. */
    fun maxChoices(current: Long): List<Long> {
        val value = effectiveMax(current)
        return if (value in MAX_CHOICES) MAX_CHOICES else listOf(CEILING) + (MAX_CHOICES.drop(1) + value).sorted()
    }

    /** "Any size" for no minimum, else the size: the words of a choice in the smallest row. */
    fun minLabel(bytes: Long): String = if (bytes <= FLOOR) L.settingsSizeAny else label(bytes)

    /** "No limit" for the top, else the size: the words of a choice in the largest row. */
    fun maxLabel(bytes: Long): String = label(effectiveMax(bytes))

    /**
     * What a request to change one end of the limits comes to. [stored] is what to write (null
     * removes the key: "Any size", "No limit"); [refusal] is a plain sentence, set when the change
     * would put the smallest at or above the largest, in which case nothing is written.
     */
    data class SizeCheck(val stored: Long?, val refusal: String?) {
        val accepted: Boolean get() = refusal == null
    }

    /**
     * A request for [requested] as the smallest video shown, against the largest now in force
     * ([currentMax], as [effectiveMax] reads it). Garbage clamps: below zero is "Any size", above
     * the top is the top, and the top is never below "No limit", so it is refused.
     */
    fun checkMin(requested: Long, currentMax: Long): SizeCheck {
        val value = requested.coerceIn(FLOOR, CEILING)
        if (value == FLOOR) return SizeCheck(null, null)
        val max = effectiveMax(currentMax)
        if (value >= max) return SizeCheck(null, L.settingsSizeMinRefused(maxLabel(max)))
        return SizeCheck(value, null)
    }

    /**
     * A request for [requested] as the largest video shown, against the smallest now in force
     * ([currentMin]). Zero, below zero and the top or above are "No limit", always allowed; any
     * other value has to be above the smallest.
     */
    fun checkMax(requested: Long, currentMin: Long): SizeCheck {
        if (requested <= FLOOR || requested >= CEILING) return SizeCheck(null, null)
        val min = effectiveMin(currentMin)
        if (requested <= min) return SizeCheck(null, L.settingsSizeMaxRefused(minLabel(min)))
        return SizeCheck(requested, null)
    }

    /**
     * The one plain line under the rows: what the limits leave out of chats and Home. With no floor
     * it says every video is listed; a floor below Home's own says that chats and Home differ, and
     * what Home leaves out ([HOME_MIN]). Search has its own filter and says so.
     */
    fun hiddenLine(minBytes: Long, maxBytes: Long): String {
        val min = effectiveMin(minBytes)
        val max = effectiveMax(maxBytes)
        val hasMin = min > FLOOR
        val hasMax = max < CEILING
        val base = when {
            hasMin && hasMax -> L.settingsSizeHiddenBoth(label(min), label(max))
            hasMin -> L.settingsSizeHiddenMin(label(min))
            hasMax -> L.settingsSizeHiddenMax(label(max))
            else -> L.settingsSizeHiddenNone
        }
        // Home keeps its own floor, so under it Home leaves out more than the chats do.
        val home = if (min < HOME_MIN) " ${L.settingsSizeHomeFloor(label(HOME_MIN))}" else ""
        return "$base$home ${L.settingsSizeSearchOwn}"
    }

    /** A floor that is neither off nor the switch's: one chosen on purpose before, kept and shown with a Reset. */
    fun isCustomMin(minBytes: Long): Boolean = minBytes > FLOOR && minBytes != CLIP_MIN

    /** Whether the Sort sheet has a custom floor or ceiling to report, which Reset removes. */
    fun hasCustomLimits(minBytes: Long, maxBytes: Long): Boolean = isCustomMin(minBytes) || maxBytes < CEILING

    /** Home's floor: its own [HOME_MIN], or the viewer's custom floor when that is higher. */
    fun homeMin(minBytes: Long): Long = maxOf(HOME_MIN, minBytes)

    /** The alerts' floor: its own [NOTIFY_MIN], or the viewer's custom floor when that is higher. */
    fun notifyMin(minBytes: Long): Long = maxOf(NOTIFY_MIN, minBytes)

    /** Whether the bounds are the ones a fresh install starts with, which is what Reset restores. */
    fun isDefault(minBytes: Long, maxBytes: Long): Boolean =
        minBytes == DEFAULT_MIN && maxBytes >= DEFAULT_MAX

    fun label(bytes: Long): String = L.messages.formatter.sizeLimit(bytes)

    /**
     * The current bounds as a sentence, for the custom limits line in the Sort sheet.
     *
     * Four cases rather than one template, because the open ends are not values a viewer can be
     * shown: "between No minimum and 2.5 GB" is not English.
     */
    fun describe(minBytes: Long, maxBytes: Long): String = L.messages.formatter.sizeRange(minBytes, maxBytes)

    /** What the size limits let through, and how many they turned away. */
    data class Split<T>(val kept: List<T>, val hidden: Int)

    /**
     * [items] through [matches], counting what was left out, in one pass: the count is the hidden
     * set the app itself filtered, so a listing can say "12 small videos hidden" exactly once the
     * whole chat has been read.
     */
    fun <T> split(items: List<T>, minBytes: Long, maxBytes: Long, sizeOf: (T) -> Long): Split<T> {
        val kept = items.filter { matches(sizeOf(it), minBytes, maxBytes) }
        return Split(kept, items.size - kept.size)
    }
}
