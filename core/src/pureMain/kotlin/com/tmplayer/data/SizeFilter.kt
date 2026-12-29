package com.tmplayer.data

import com.tmplayer.i18n.L
import kotlin.concurrent.Volatile

/**
 * Which files are listed, by size.
 *
 * The smallest video shown is [DEFAULT_MIN], the clip floor of 50 MB ([CLIP_MIN]), so basic clips
 * and GIFs stay out of chats, Home and the library by default (the user's decision, 2026-12-06,
 * which reverses R1's "every video by default"). The largest is "No limit". Two ways to change it,
 * both writing the same two stored values: a chat's Sort sheet and Settings have the "Hide small
 * clips" switch (on from [CLIP_MIN] up, off is "Any size", an explicit 0), and Settings (Home and
 * library) has the "Video size limits" rows, a smallest and a largest video shown picked from
 * [MIN_CHOICES] and [MAX_CHOICES] and checked by [checkMin] and [checkMax] (the smallest stays below
 * the largest). Chats, Home and the library all follow it; the new video and episode alerts keep
 * a floor of their own ([NOTIFY_MIN]) unless the smallest video shown is larger.
 *
 * "Never set" is told from "set on purpose" by the stored key: absent, or the old implicit 400 MB
 * default of before 2026-11 ([OLD_DEFAULT_MIN]), reads as the default 50 MB; any other number the
 * viewer's own, 0 included (Any size); nothing is written on read.
 */
object SizeFilter {

    const val MB = 1024L * 1024
    const val GB = 1024L * MB

    /** No minimum: "Any size", the bottom of the old slider. Stored explicitly, since it is not the default. */
    const val FLOOR = 0L
    const val CEILING = 8 * GB

    /** What "Hide small clips" hides below: trailers, samples, short clips. */
    const val CLIP_MIN = 50 * MB

    /**
     * The smallest video shown by default: the clip floor, which skips basic clips and GIFs (user,
     * 2026-12-06). It was 400 MB until 2026-11, which hid every phone clip; R1 (2026-11) made it 0.
     */
    const val DEFAULT_MIN = CLIP_MIN

    /**
     * The default until 2026-11. It was never a choice, so a stored value equal to it reads as
     * "not set" ([effectiveMin]).
     */
    const val OLD_DEFAULT_MIN = 400 * MB

    /** New video and episode alerts leave out what is under this, so a clip does not ping. */
    const val NOTIFY_MIN = CLIP_MIN

    /** No upper bound: the top of the old slider, which [matches] reads as "anything". */
    const val DEFAULT_MAX = CEILING

    /** Under this a video with no episode in its name may be a clip. */
    private const val NOT_A_CLIP_SEC = 8 * 60

    /** Whether the smallest video shown is the viewer's own pick ([readMin]), which holds strictly. */
    @Volatile
    var minPicked: Boolean = false

    /** [effectiveMin] of the setting as it is read, noting whether the viewer picked it. */
    fun readMin(stored: Long?): Long {
        minPicked = stored != null && stored >= FLOOR && stored != OLD_DEFAULT_MIN
        return effectiveMin(stored)
    }

    /**
     * [matches] for a video whose length and name are known: under the default floor (not one the
     * viewer picked) a video of 8 minutes or more, or an episode, is no clip and shows. A trailer
     * or a sample named as one stays hidden.
     */
    fun passes(item: MediaItem, minBytes: Long, maxBytes: Long): Boolean =
        matches(item.sizeBytes, minBytes, maxBytes) ||
            minBytes == DEFAULT_MIN && !minPicked && item.sizeBytes < minBytes && !GlobalSearch.namesExtra(item) &&
            (item.durationSec >= NOT_A_CLIP_SEC || SeriesShelf.episodeOf(item).episode != null)

    /**
     * [items] within the limits, a piece of a cut video judged by the total of the set it belongs
     * to: asked before [SplitPieces.join], a small last piece would else be lost and the video left short.
     */
    fun keep(items: List<MediaItem>, minBytes: Long, maxBytes: Long): List<MediaItem> = shown(items, minBytes, maxBytes).kept

    /**
     * [keep], with the count of what it left out. [items] may be one page of a listing, so a set may
     * be only partly in them: a small piece is hidden only where what is here says it is no video's.
     */
    fun shown(items: List<MediaItem>, minBytes: Long, maxBytes: Long): Split<MediaItem> {
        class SetFacts(val total: Long, val certain: Boolean, val cut: Boolean, val ended: Boolean, val hasFirst: Boolean)
        // Each piece's own upload's size: versions cut to one name are not added together.
        val sets = HashMap<String, SetFacts>()
        val named = items.filter { it.pieces.isEmpty() && it.splitPiece != null }.groupBy { it.chatId to it.splitPiece?.key }
        for (upload in named.values.flatMap { SplitPieces.uploads(it) }) {
            val ordered = SplitPieces.ordered(upload)
            val certain = upload.all { it.splitPiece?.certain == true }
            val facts = SetFacts(
                total = upload.sumOf { it.sizeBytes.coerceAtLeast(0) },
                certain = certain,
                cut = certain || (ordered.size > 1 && SplitPieces.cutAlike(ordered) && !SplitPieces.wholeVideos(ordered)),
                ended = SplitPieces.ended(ordered),
                hasFirst = upload.any { (it.splitPiece?.number ?: 1) <= 1 },
            )
            upload.forEach { sets[it.id] = facts }
        }
        val kept = items.filter { item ->
            val set = sets[item.id] ?: return@filter passes(item, minBytes, maxBytes)
            val small = item.sizeBytes > 0 && item.sizeBytes < minBytes
            // A raw piece after the first states no length: its set's start is on another page.
            val rest = !set.hasFirst && item.durationSec <= 0 && (item.splitPiece?.number ?: 1) > 1
            when {
                !set.cut -> passes(item, minBytes, maxBytes) || rest
                maxBytes < CEILING && set.total > maxBytes -> false
                !small -> true
                set.certain -> set.total >= minBytes || !set.ended
                else -> set.total >= minBytes
            }
        }
        return Split(kept, items.size - kept.size)
    }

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
     * The minimum a stored `min_size_bytes` means: nothing stored, the old implicit default of
     * 400 MB or a negative (garbage) is "not set" ([DEFAULT_MIN]); zero is "Any size" chosen on
     * purpose, and any other value chosen on purpose keeps working.
     */
    fun effectiveMin(stored: Long?): Long = when {
        stored == null || stored < FLOOR || stored == OLD_DEFAULT_MIN -> DEFAULT_MIN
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
     * The floor to store when "Hide small clips" is pressed. On keeps a floor of the clip floor or
     * higher already chosen (a 300 MB floor is not overwritten by 50 MB; Reset still removes it) and
     * writes [CLIP_MIN] over a lower one; off writes 0, "Any size", which is not the default, so it is stored.
     */
    fun clipSwitchFloor(storedMin: Long?, on: Boolean): Long {
        if (!on) return FLOOR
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
     * removes the key: "No limit", the default; a smallest is always stored, "Any size" as 0); [refusal] is a plain sentence, set when the change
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
        if (value == FLOOR) return SizeCheck(FLOOR, null)
        val max = effectiveMax(currentMax)
        if (value >= max) return SizeCheck(null, L.settingsSizeMinRefused(maxLabel(max)))
        // 400 MB stored would read as "never set" (the old implicit default): one byte more says the same and is kept.
        return SizeCheck(if (value == OLD_DEFAULT_MIN) value + 1 else value, null)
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
     * it says every video is listed. Search has its own filter and says so, and a smallest size under
     * the alerts' floor says that the alerts keep their own ([NOTIFY_MIN]).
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
        // New video alerts keep a floor of their own, so a tiny file does not ping.
        val alerts = if (min < NOTIFY_MIN) " ${L.settingsSizeAlertsFloor(label(NOTIFY_MIN))}" else ""
        return "$base ${L.settingsSizeSearchOwn}$alerts"
    }

    /** A floor that is neither off nor the switch's: one chosen on purpose before, kept and shown with a Reset. */
    fun isCustomMin(minBytes: Long): Boolean = minBytes > FLOOR && minBytes != CLIP_MIN

    /** Whether the Sort sheet has a custom floor or ceiling to report, which Reset removes. */
    fun hasCustomLimits(minBytes: Long, maxBytes: Long): Boolean = isCustomMin(minBytes) || maxBytes < CEILING

    /** Home's floor: the smallest video shown, as the chats have it (Home follows the setting, 2026-12-06). */
    fun homeMin(minBytes: Long): Long = minBytes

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
