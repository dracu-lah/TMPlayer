package com.tmplayer.data

import java.io.File

/**
 * One screenshot a viewer attached to a report (T3): the bytes of a PNG, JPEG or WebP the device
 * itself wrote (see [FeedbackShots]), never the picture they chose. Equal when the bytes are.
 */
class Shot(val bytes: ByteArray, val type: FeedbackShots.Type) {
    override fun equals(other: Any?): Boolean = other is Shot && other.type == type && other.bytes.contentEquals(bytes)

    override fun hashCode(): Int = 31 * type.hashCode() + bytes.contentHashCode()

    override fun toString(): String = "Shot(${type.ext}, ${bytes.size} bytes)"
}

/**
 * The rules for screenshots on a feedback report, apart from every platform's decoder so a test can
 * pin them. The inbox (`workers/log-inbox/src/shots.ts`) checks the same things again.
 *
 *  - Up to [MAX_COUNT] pictures, each at most [MAX_BYTES].
 *  - A picture the viewer picks is never sent as it is: the platform decodes it and writes a new one
 *    ([ladder] says how, smaller and smaller until it fits), which drops EXIF, XMP and the location
 *    with everything else that is not pixels. [check] is the last lock, run on what was written and
 *    again on what was stored, so a decoder that kept metadata, or a file that is not a picture,
 *    never goes.
 *  - The type is told from the bytes, never from a file name or a header.
 */
object FeedbackShots {

    const val MAX_COUNT = 3

    /** The inbox's cap for one picture, after the downscale. */
    const val MAX_BYTES = 2 * 1024 * 1024

    /** The longest side after the downscale: a phone screen at full size, and readable. */
    const val MAX_SIDE = 1920

    /** A chosen file bigger than this is not read at all. */
    const val MAX_SOURCE_BYTES = 25 * 1024 * 1024

    /** A chosen picture with more pixels than this is not decoded (a bomb of a few KB can ask for gigabytes). */
    const val MAX_PIXELS = 100_000_000L

    enum class Type(val mime: String, val ext: String) {
        Png("image/png", "png"),
        Jpeg("image/jpeg", "jpg"),
        Webp("image/webp", "webp"),
    }

    /** What a walk through the file's own structure found. */
    enum class Inspection { Ok, Metadata, Malformed }

    /** Why a picture cannot be attached. */
    enum class Refusal { NotAnImage, TooLarge, HasMetadata }

    /** The type the bytes are (by signature), or null when they are none of PNG, JPEG and WebP. */
    fun sniff(bytes: ByteArray): Type? = when {
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && ascii(bytes, 1, "PNG") &&
            bytes[4] == 0x0d.toByte() && bytes[5] == 0x0a.toByte() && bytes[6] == 0x1a.toByte() && bytes[7] == 0x0a.toByte() -> Type.Png
        bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> Type.Jpeg
        bytes.size >= 12 && ascii(bytes, 0, "RIFF") && ascii(bytes, 8, "WEBP") -> Type.Webp
        else -> null
    }

    /**
     * Walks the file's own structure, bounded by its length, for what a picture must not carry: EXIF,
     * XMP or IPTC (JPEG APP1 or APP13, PNG `eXIf` or XMP `iTXt`, WebP `EXIF` or `XMP `). A file cut
     * short or not built as its type says is [Inspection.Malformed]. Never throws.
     */
    fun inspect(bytes: ByteArray, type: Type): Inspection = try {
        when (type) {
            Type.Png -> inspectPng(bytes)
            Type.Jpeg -> inspectJpeg(bytes)
            Type.Webp -> inspectWebp(bytes)
        }
    } catch (e: Exception) {
        Inspection.Malformed
    }

    /** The reason [bytes] cannot go as a screenshot, or null when it can: a PNG, JPEG or WebP, at most [MAX_BYTES], with no metadata. */
    fun check(bytes: ByteArray): Refusal? {
        if (bytes.size > MAX_BYTES) return Refusal.TooLarge
        val type = sniff(bytes) ?: return Refusal.NotAnImage
        return when (inspect(bytes, type)) {
            Inspection.Ok -> null
            Inspection.Metadata -> Refusal.HasMetadata
            Inspection.Malformed -> Refusal.NotAnImage
        }
    }

    /** The [Shot] for [bytes] when [check] passes. */
    fun accept(bytes: ByteArray): Shot? = if (check(bytes) == null) sniff(bytes)?.let { Shot(bytes, it) } else null

    /** One try at writing the picture: scaled so its longest side is at most [maxSide], as [format] (with [quality] 1 to 100 for JPEG). */
    data class Attempt(val maxSide: Int, val format: Type, val quality: Int = 100)

    /**
     * The tries in order, the first whose result is at most [MAX_BYTES] wins. A screenshot is tried as
     * PNG first (lossless, so text stays sharp); a photo (a JPEG or WebP source, or one with no
     * transparency to keep) skips straight to JPEG, since a PNG of a photo is several megabytes and
     * the time to write it is wasted.
     */
    fun ladder(photo: Boolean): List<Attempt> = buildList {
        if (!photo) add(Attempt(MAX_SIDE, Type.Png))
        add(Attempt(MAX_SIDE, Type.Jpeg, 90))
        add(Attempt(MAX_SIDE, Type.Jpeg, 80))
        add(Attempt(1440, Type.Jpeg, 80))
        add(Attempt(1080, Type.Jpeg, 70))
        add(Attempt(720, Type.Jpeg, 60))
    }

    /** The size to draw at: [width] by [height] scaled down (never up) so the longest side is at most [maxSide], each at least 1. */
    fun scaled(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val factor = maxSide.toDouble() / longest
        return maxOf(1, (width * factor).toInt()) to maxOf(1, (height * factor).toInt())
    }

    /** Whether a picture of this size may be decoded at all ([MAX_PIXELS]). */
    fun decodable(width: Int, height: Int): Boolean = width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS

    /**
     * The first picture [encode] writes (it is given each [Attempt] of [ladder] in turn, null where it
     * cannot) that [accept] takes, or null when none fits: the caller says it is too large. [encode]
     * is where a platform's decoder and encoder come in, off the main thread.
     */
    inline fun fit(photo: Boolean, encode: (Attempt) -> ByteArray?): Shot? {
        for (attempt in ladder(photo)) {
            val bytes = try {
                encode(attempt)
            } catch (e: OutOfMemoryError) {
                null
            } ?: continue
            accept(bytes)?.let { return it }
        }
        return null
    }

    // ---- structure walks, the same as the inbox's (shots.ts) ----

    private fun ascii(b: ByteArray, at: Int, text: String): Boolean {
        if (at < 0 || at + text.length > b.size) return false
        for (i in text.indices) if (b[at + i].toInt() != text[i].code) return false
        return true
    }

    private fun u32be(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xff) shl 24) or ((b[at + 1].toLong() and 0xff) shl 16) or ((b[at + 2].toLong() and 0xff) shl 8) or (b[at + 3].toLong() and 0xff)

    private fun u32le(b: ByteArray, at: Int): Long =
        ((b[at + 3].toLong() and 0xff) shl 24) or ((b[at + 2].toLong() and 0xff) shl 16) or ((b[at + 1].toLong() and 0xff) shl 8) or (b[at].toLong() and 0xff)

    private fun inspectPng(b: ByteArray): Inspection {
        var at = 8
        var first = true
        while (at + 12 <= b.size) {
            val length = u32be(b, at)
            val type = String(CharArray(4) { (b[at + 4 + it].toInt() and 0xff).toChar() })
            if (first && type != "IHDR") return Inspection.Malformed
            first = false
            val data = at + 8
            if (length > b.size - data - 4) return Inspection.Malformed
            if (type == "eXIf") return Inspection.Metadata
            if (type == "iTXt" && ascii(b, data, "XML:com.adobe.xmp")) return Inspection.Metadata
            if (type == "IEND") return Inspection.Ok
            at = (data + length + 4).toInt()
        }
        return Inspection.Malformed
    }

    private fun inspectJpeg(b: ByteArray): Inspection {
        var at = 2
        while (at < b.size) {
            if ((b[at].toInt() and 0xff) != 0xff) return Inspection.Malformed
            while (at < b.size && (b[at].toInt() and 0xff) == 0xff) at++
            if (at >= b.size) return Inspection.Malformed
            val marker = b[at++].toInt() and 0xff
            if (marker == 0xd9) return Inspection.Ok
            if (marker == 0x01 || marker in 0xd0..0xd8) continue
            if (at + 2 > b.size) return Inspection.Malformed
            val length = ((b[at].toInt() and 0xff) shl 8) or (b[at + 1].toInt() and 0xff)
            if (length < 2 || at + length > b.size) return Inspection.Malformed
            val data = at + 2
            if (marker == 0xe1 && (ascii(b, data, "Exif\u0000") || ascii(b, data, "http://ns.adobe.com/xap/"))) return Inspection.Metadata
            if (marker == 0xed) return Inspection.Metadata
            if (marker == 0xda) return Inspection.Ok
            at += length
        }
        return Inspection.Malformed
    }

    private fun inspectWebp(b: ByteArray): Inspection {
        var at = 12
        var any = false
        while (at + 8 <= b.size) {
            val size = u32le(b, at + 4)
            val data = at + 8
            if (size > b.size - data) return Inspection.Malformed
            if (ascii(b, at, "EXIF") || ascii(b, at, "XMP ")) return Inspection.Metadata
            any = true
            at = (data + size + (size and 1)).toInt()
        }
        return if (any) Inspection.Ok else Inspection.Malformed
    }
}

/**
 * Where the screenshots of the one draft being written live while the viewer fills the form and,
 * when the line is down, until they can go. Keyed by the draft's id so a stale file is never taken
 * for another draft's. Everything read from it is checked again ([FeedbackShots.accept]).
 */
interface FeedbackShotStore {
    suspend fun read(id: String): List<Shot>

    /** Keeps exactly [shots] for [id] and nothing else: the files of any other draft are removed. */
    suspend fun write(id: String, shots: List<Shot>)

    suspend fun clear()
}

/** A [FeedbackShotStore] in memory, for tests and for builds with no folder to write to. */
class MemoryFeedbackShots : FeedbackShotStore {
    var id: String? = null
    var shots: List<Shot> = emptyList()

    override suspend fun read(id: String): List<Shot> = if (this.id == id) shots else emptyList()

    override suspend fun write(id: String, shots: List<Shot>) {
        this.id = id
        this.shots = shots
    }

    override suspend fun clear() {
        id = null
        shots = emptyList()
    }
}

/**
 * Screenshots as files in [dir], private to the app (its own files folder, never the gallery): named
 * `<draft id>-<n>.shot`, written to a temporary name first and renamed, so a kill part way leaves
 * no half picture. A name or a file that is not ours is ignored on read and removed on the next write.
 */
class FileFeedbackShots(private val dir: File) : FeedbackShotStore {

    override suspend fun read(id: String): List<Shot> {
        if (!ID.matches(id)) return emptyList()
        return (1..FeedbackShots.MAX_COUNT).mapNotNull { n ->
            val file = File(dir, "$id-$n.shot")
            runCatching {
                if (!file.isFile || file.length() > FeedbackShots.MAX_BYTES) null else FeedbackShots.accept(file.readBytes())
            }.getOrNull()
        }
    }

    override suspend fun write(id: String, shots: List<Shot>) {
        if (!ID.matches(id)) return
        val _ = runCatching {
            dir.mkdirs()
            val keep = shots.take(FeedbackShots.MAX_COUNT).mapIndexed { i, _ -> "$id-${i + 1}.shot" }.toSet()
            dir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
            shots.take(FeedbackShots.MAX_COUNT).forEachIndexed { i, shot ->
                val target = File(dir, "$id-${i + 1}.shot")
                val temp = File(dir, "$id-${i + 1}.tmp")
                temp.writeBytes(shot.bytes)
                if (!temp.renameTo(target)) {
                    target.delete()
                    temp.renameTo(target)
                }
            }
        }
    }

    override suspend fun clear() {
        val _ = runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    private companion object {
        val ID = Regex("[0-9a-f]{32}")
    }
}
