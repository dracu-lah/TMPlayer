package com.tmplayer.data

import com.tmplayer.platform.concurrentMap

/**
 * What picture a copy is, decided one way for every card, badge and order (HX38): the picture the
 * player decoded, else the size Telegram states, else the tag in the file's name, else nothing. A
 * name that says 720p over a file stated 1920 wide is a mislabelled 1080p, and the badge, the copies
 * list and the order all say so, with [mismatch] telling a caller that the name was wrong. Uploaders
 * also state sizes too small: a name and a caption that both say a larger picture beat those, and so
 * does either of them alone where the file is far too large for the size stated.
 *
 * Pure and total: a blank, odd or huge name gives null, never an error.
 */
object QualityRead {

    /** "4K", "1080p", "720p", "SD" or null when neither the stated size nor the name says. */
    fun of(item: MediaItem): String? = pictureOf(item) ?: named(item)

    /** [of] without the name alone: null when neither a decode, a size nor the agreed words say. */
    fun pictureOf(item: MediaItem): String? {
        decoded[item.id]?.let { return it }
        val stated = MediaFacts.resolutionOf(item.width, item.height) ?: return null
        overLowSize(item)?.let { return it }
        if (item.caption.isBlank()) return stated
        val name = named(item) ?: return stated
        val said = MediaText.qualityTags(item.caption.take(MAX_NAME)).firstOrNull()
        if (said != name || rank(name) <= rank(stated)) return stated
        // "4K.Remastered.1080p" or "1080p.UHD.BluRay" names its source too: the size is not overruled.
        val tags = MediaText.everyQualityTag(item.fileName.ifBlank { item.title }) + MediaText.everyQualityTag(item.caption.take(MAX_NAME))
        return if (tags.any { rank(it) < rank(name) }) stated else name
    }

    /**
     * The picture the name or caption says, where the stated size cannot be right: a short side of
     * 360 or less on a file over 1 GB that also spends more than 1 Mbps over its length, which no
     * picture that small is made with. Null otherwise, and where any tag names a picture that low.
     */
    private fun overLowSize(item: MediaItem): String? {
        if (minOf(item.width, item.height) > LOW_SIDE || item.sizeBytes <= LOW_SIZE_BYTES) return null
        if (item.durationSec <= 0 || item.sizeBytes / item.durationSec < LOW_BYTES_PER_SEC) return null
        val name = item.fileName.ifBlank { item.title }.take(MAX_NAME)
        val caption = item.caption.take(MAX_NAME)
        if ((EpisodeCopies.markers(name) + EpisodeCopies.markers(caption)).any { (it.toIntOrNull() ?: Int.MAX_VALUE) <= LOW_MARK }) return null
        val lowest = (MediaText.everyQualityTag(name) + MediaText.everyQualityTag(caption)).minByOrNull(::rank) ?: return null
        return lowest.takeIf { rank(it) > rank("SD") }
    }

    /** The label of a picture as decoded, its pixels' shape applied; null for no picture. */
    fun ofDecoded(width: Int, height: Int, pixelRatio: Float = 1f): String? {
        val ratio = pixelRatio.takeIf { it > 0.1f && it < 10f } ?: 1f
        if (width <= 0) return null
        return MediaFacts.resolutionOf((width * ratio.toDouble()).toInt(), height)
    }

    /**
     * Keeps what the player decoded for [id] ([MediaItem.id]), so the lists agree from then on; in
     * memory, for this run. True when that changed something. Null (no picture) keeps what was there.
     */
    fun noteDecoded(id: String, label: String?): Boolean {
        if (label == null || decoded[id] == label) return false
        if (decoded.size >= MAX_DECODED) decoded.clear()
        decoded[id] = label
        return true
    }

    private val decoded = concurrentMap<String, String>()

    private const val MAX_DECODED = 2_000

    /** The name's own tag, whatever the size says. */
    fun named(item: MediaItem): String? =
        (if (item.fileName.isBlank()) MediaText.qualityTags(item.title) else item.qualityTags).firstOrNull()

    /** True when the name and the stated size name two different pictures: the size is right. */
    fun mismatch(item: MediaItem): Boolean {
        val stated = pictureOf(item) ?: return false
        val name = named(item) ?: return false
        return stated != name
    }

    /** 4 for 4K down to 1 for SD, 0 for an unknown label. */
    fun rank(label: String): Int = when (label.uppercase()) {
        "4K" -> 4
        "1080P" -> 3
        "720P" -> 2
        "SD" -> 1
        else -> 0
    }

    /** The label a picture height (480, 720, 1080, 2160) goes by. */
    fun labelOfHeight(height: Int): String = when {
        height >= 2100 -> "4K"
        height >= 1060 -> "1080p"
        height >= 700 -> "720p"
        else -> "SD"
    }

    /**
     * A copy nobody means to watch where a better one exists: a low quality copy (a screen recording or an early cut).
     * Read from the name only; a copy that names none of these is not low grade.
     */
    fun lowGrade(item: MediaItem): Boolean {
        val name = item.fileName.ifBlank { item.title }
        if (name.length > MAX_NAME) return false
        return LOW_GRADE.containsMatchIn(name)
    }

    private const val MAX_NAME = 600

    private const val LOW_SIDE = 360
    private const val LOW_MARK = 576
    private const val LOW_SIZE_BYTES = 1_000_000_000L
    private const val LOW_BYTES_PER_SEC = 125_000L

    private val LOW_GRADE = Regex(
        """(?<![\p{L}\p{N}])(?:hd[-._ ]?cam|cam[-._ ]?rip|telesync|hd[-._ ]?ts|pre[-._ ]?dvd|hq[-._ ]?cam)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE,
    )
}
