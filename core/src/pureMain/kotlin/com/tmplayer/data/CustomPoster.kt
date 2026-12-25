package com.tmplayer.data

/**
 * The rules for "Choose your own picture" in Fix this video (issue 37, 2026-12-05): which files are
 * taken as a poster, how one is cropped and scaled, and the address a stored picture is drawn by.
 *
 * Pure, and the only place the limits are written, so the phone, the desktop and the tests agree.
 * A picture comes from the viewer's own device and is never trusted: [probe] reads only the file's
 * first bytes (its real type, not its extension, its size in pixels, whether it is animated) and
 * refuses before anything is decoded, so a garbage file, a decompression bomb or a 500 MB video
 * renamed to `.jpg` costs nothing. Nothing here touches the network or Telegram.
 */
object CustomPoster {
    /** The biggest file read at all. A 12 megapixel photo is about 5 MB. */
    const val MAX_FILE_BYTES: Int = 15 * 1024 * 1024

    /** The most pixels a picture may have (8000 by 6000), so a decode never needs a gigabyte. */
    const val MAX_PIXELS: Long = 48_000_000L

    /** The longest side, whatever the pixel count. */
    const val MAX_SIDE: Int = 16_384

    /** The cropped picture must be at least this on both sides: smaller reads as a smudge. */
    const val MIN_SIDE: Int = 48

    /** The width a stored poster is scaled down to; a smaller picture keeps its own size. */
    const val WIDTH: Int = 500

    /** A poster is two wide to three tall, as TMDB's are. */
    const val RATIO_WIDE: Int = 2
    const val RATIO_TALL: Int = 3

    /** The JPEG quality a stored poster is written at. */
    const val QUALITY: Int = 88

    /** The most pictures kept on one device. Past it nothing is evicted: the viewer is told, and removes one. */
    const val MAX_COUNT: Int = 500

    /** The largest stored picture; a 500 by 750 JPEG is far below it, so a bigger file is not ours. */
    const val MAX_STORED_BYTES: Int = 600 * 1024

    /** What a transparent picture is laid over before it is written as a JPEG (opaque, dark like the app). */
    const val GROUND_ARGB: Int = 0xFF15151A.toInt()

    /** The address a stored picture is drawn by: no network host, so nothing ever fetches it. */
    const val SCHEME: String = "tmplayer-poster:"

    enum class Kind { Jpeg, Png, Webp }

    /** Why a file was not taken. Each one has a plain sentence in the catalog (`fix.own_err_*`). */
    enum class Refusal { Empty, TooBig, NotAPicture, Animated, TooManyPixels, Damaged, TooSmall }

    /** What a file's first bytes say. [width] and [height] are as drawn, after the EXIF [orientation]. */
    sealed interface Probe {
        data class Picture(val kind: Kind, val width: Int, val height: Int, val orientation: Int = 1) : Probe

        data class Refused(val why: Refusal) : Probe
    }

    /** The part of the upright picture a poster keeps, and the size it is written at. */
    data class Crop(val x: Int, val y: Int, val width: Int, val height: Int, val outWidth: Int, val outHeight: Int)

    /**
     * Reads [bytes]'s type, size and animation from the header alone. [length] is the file's size
     * when [bytes] is only its beginning (the caller may read just the first 64 KB of a large file).
     */
    fun probe(bytes: ByteArray, length: Long = bytes.size.toLong()): Probe {
        if (length <= 0L || bytes.isEmpty()) return Probe.Refused(Refusal.Empty)
        if (length > MAX_FILE_BYTES) return Probe.Refused(Refusal.TooBig)
        val read = when {
            isJpeg(bytes) -> readJpeg(bytes)
            isPng(bytes) -> readPng(bytes)
            isWebp(bytes) -> readWebp(bytes)
            else -> return Probe.Refused(Refusal.NotAPicture)
        }
        return when (read) {
            null -> Probe.Refused(Refusal.Damaged)
            is Header.Animated -> Probe.Refused(Refusal.Animated)
            is Header.Size -> sized(read)
        }
    }

    private fun sized(read: Header.Size): Probe {
        val (w, h) = if (read.orientation in 5..8) read.height to read.width else read.width to read.height
        if (w <= 0 || h <= 0) return Probe.Refused(Refusal.Damaged)
        if (w > MAX_SIDE || h > MAX_SIDE || w.toLong() * h > MAX_PIXELS) return Probe.Refused(Refusal.TooManyPixels)
        if (cropFor(w, h) == null) return Probe.Refused(Refusal.TooSmall)
        return Probe.Picture(read.kind, w, h, read.orientation)
    }

    /**
     * The centre of an upright [width] by [height] picture, cut to two by three, and the size it is
     * written at: [WIDTH] wide, or its own where that is smaller (never scaled up). Null where the
     * cut would be under [MIN_SIDE], which a very long strip gives.
     */
    fun cropFor(width: Int, height: Int): Crop? {
        if (width <= 0 || height <= 0) return null
        val wide = width.toLong() * RATIO_TALL > height.toLong() * RATIO_WIDE
        val cutWidth = if (wide) (height.toLong() * RATIO_WIDE / RATIO_TALL).toInt() else width
        val cutHeight = if (wide) height else (width.toLong() * RATIO_TALL / RATIO_WIDE).toInt()
        if (cutWidth < MIN_SIDE || cutHeight < MIN_SIDE) return null
        val outWidth = minOf(cutWidth, WIDTH)
        val outHeight = if (outWidth == cutWidth) cutHeight else (outWidth.toLong() * RATIO_TALL / RATIO_WIDE).toInt()
        return Crop((width - cutWidth) / 2, (height - cutHeight) / 2, cutWidth, cutHeight, outWidth, outHeight)
    }

    /** The most pixels a sampled decode holds for the cut: 4 million is 16 MB as ARGB, safe on a 1 GB TV. */
    const val DECODE_PIXELS: Long = 4_000_000L

    /**
     * The power of two a decoder samples a [rawWidth] by [rawHeight] picture down by for [crop]: as far as the
     * cut stays at least [Crop.outWidth] wide, then, for a long strip whose cut is narrow but whose
     * picture is huge, further while the decode would hold more than [DECODE_PIXELS] and the cut
     * stays within a tenth of the result's width (so nothing is blurred visibly).
     */
    fun sampleFor(rawWidth: Int, rawHeight: Int, crop: Crop): Int {
        var sample = 1
        while (crop.width / (sample * 2) >= crop.outWidth) sample *= 2
        while ((rawWidth / sample).toLong() * (rawHeight / sample) > DECODE_PIXELS &&
            sample < 1024 && crop.width / (sample * 2) >= crop.outWidth * 9 / 10
        ) {
            sample *= 2
        }
        return sample
    }

    /**
     * The 2 by 3 matrix (x', y' = a x + b y + c, d x + e y + f, as `[a, b, c, d, e, f]`) that stands a
     * [width] by [height] picture upright for EXIF [orientation] 1 to 8. The platforms draw with it,
     * so a photo taken sideways is cropped as it is seen.
     */
    fun uprightMatrix(orientation: Int, width: Int, height: Int): FloatArray {
        val w = width.toFloat()
        val h = height.toFloat()
        return when (orientation) {
            2 -> floatArrayOf(-1f, 0f, w, 0f, 1f, 0f)
            3 -> floatArrayOf(-1f, 0f, w, 0f, -1f, h)
            4 -> floatArrayOf(1f, 0f, 0f, 0f, -1f, h)
            5 -> floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f)
            6 -> floatArrayOf(0f, -1f, h, 1f, 0f, 0f)
            7 -> floatArrayOf(0f, -1f, h, -1f, 0f, w)
            8 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, w)
            else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        }
    }

    // ---- the stored picture's address ----------------------------------------------------------

    /** The address of [id]'s picture, [version] being when it was written so a replaced picture is a new one to every cache. */
    fun urlOf(id: String, version: Long): String = "$SCHEME$id?v=$version"

    fun isCustom(url: String?): Boolean = url != null && url.startsWith(SCHEME)

    /** The video id ([MediaItem.id], `chat:message`) in [url], or null for anything else. */
    fun idOf(url: String?): String? {
        if (url == null || !isCustom(url)) return null
        val id = url.removePrefix(SCHEME).substringBefore('?')
        val parts = id.split(':')
        if (parts.size != 2 || parts[0].toLongOrNull() == null || parts[1].toLongOrNull() == null) return null
        return id
    }

    /** The file name a video's picture is kept under: `<chat>_<message>.jpg`, the same shape as a correction's stored name. */
    fun fileNameOf(id: String): String? {
        val parts = id.split(':')
        if (parts.size != 2) return null
        val chat = parts[0].toLongOrNull() ?: return null
        val message = parts[1].toLongOrNull() ?: return null
        return "${chat}_$message.jpg"
    }

    /** The video id a stored file name stands for, or null for a file that is not one of ours. */
    fun idOfFileName(name: String): String? {
        if (!name.endsWith(".jpg")) return null
        val parts = name.removeSuffix(".jpg").split('_')
        if (parts.size != 2) return null
        val chat = parts[0].toLongOrNull() ?: return null
        val message = parts[1].toLongOrNull() ?: return null
        return "$chat:$message"
    }

    // ---- headers --------------------------------------------------------------------------------

    private sealed interface Header {
        data class Size(val kind: Kind, val width: Int, val height: Int, val orientation: Int = 1) : Header

        data object Animated : Header
    }

    private fun isJpeg(b: ByteArray) = b.size >= 4 && b.u8(0) == 0xFF && b.u8(1) == 0xD8 && b.u8(2) == 0xFF
    private fun isPng(b: ByteArray) = b.size >= 8 && PNG_SIGNATURE.indices.all { b.u8(it) == PNG_SIGNATURE[it] }
    private fun isWebp(b: ByteArray) = b.size >= 16 && b.ascii(0, 4) == "RIFF" && b.ascii(8, 4) == "WEBP"

    private fun ByteArray.u8(at: Int): Int = if (at in indices) this[at].toInt() and 0xFF else -1
    private fun ByteArray.u16be(at: Int): Int = (u8(at) shl 8) or u8(at + 1)
    private fun ByteArray.u32be(at: Int): Long = (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()
    private fun ByteArray.u24le(at: Int): Int = u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16)
    private fun ByteArray.ascii(at: Int, n: Int): String =
        if (at < 0 || at + n > size) "" else CharArray(n) { this[at + it].toInt().and(0xFF).toChar() }.concatToString()

    /** Segments are walked to the frame header; the loop is bounded by the bytes, so garbage ends. */
    private fun readJpeg(b: ByteArray): Header? {
        var at = 2
        var orientation = 1
        var steps = 0
        while (at + 4 <= b.size && steps++ < 512) {
            if (b.u8(at) != 0xFF) return null
            var marker = b.u8(at + 1)
            // Fill bytes before a marker.
            while (marker == 0xFF && at + 2 < b.size) {
                at++
                marker = b.u8(at + 1)
            }
            at += 2
            // Markers with no length.
            if (marker == 0x01 || marker in 0xD0..0xD8) continue
            if (marker == 0xD9 || marker == 0xDA) return null
            val length = b.u16be(at)
            if (length < 2) return null
            if (marker == 0xE1 && b.ascii(at + 2, 6) == "Exif\u0000\u0000") {
                orientation = exifOrientation(b, at + 8, minOf(b.size, at + length)) ?: orientation
            }
            val frame = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (frame) {
                val height = b.u16be(at + 3)
                val width = b.u16be(at + 5)
                if (at + 7 > b.size) return null
                return Header.Size(Kind.Jpeg, width, height, orientation)
            }
            at += length
        }
        return null
    }

    /** The orientation (1 to 8) in the EXIF block at [start], or null when it is not there or garbled. */
    private fun exifOrientation(b: ByteArray, start: Int, end: Int): Int? {
        if (start + 8 > end) return null
        val little = when (b.ascii(start, 2)) {
            "II" -> true
            "MM" -> false
            else -> return null
        }
        fun u16(at: Int) = if (little) b.u8(at) or (b.u8(at + 1) shl 8) else b.u16be(at)
        fun u32(at: Int): Long = if (little) {
            b.u8(at).toLong() or (b.u8(at + 1).toLong() shl 8) or (b.u8(at + 2).toLong() shl 16) or (b.u8(at + 3).toLong() shl 24)
        } else {
            b.u32be(at)
        }
        val ifd = start + (u32(start + 4).takeIf { it in 8..0xFFFF }?.toInt() ?: return null)
        if (ifd + 2 > end) return null
        val count = u16(ifd).coerceAtMost(64)
        for (i in 0 until count) {
            val entry = ifd + 2 + i * 12
            if (entry + 12 > end) return null
            if (u16(entry) == 0x0112) return u16(entry + 8).takeIf { it in 1..8 }
        }
        return null
    }

    private fun readPng(b: ByteArray): Header? {
        // IHDR comes first: length, "IHDR", width, height.
        if (b.ascii(12, 4) != "IHDR" || b.u32be(8) != 13L) return null
        val width = b.u32be(16).takeIf { it in 1..Int.MAX_VALUE } ?: return null
        val height = b.u32be(20).takeIf { it in 1..Int.MAX_VALUE } ?: return null
        // An animated PNG says so in an acTL chunk before the first image data.
        var at = 8
        var steps = 0
        while (at + 8 <= b.size && steps++ < 64) {
            val length = b.u32be(at)
            when (b.ascii(at + 4, 4)) {
                "acTL" -> return Header.Animated
                "IDAT", "IEND" -> break
            }
            at = (at + 12 + length).takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt() ?: break
        }
        return Header.Size(Kind.Png, width.toInt(), height.toInt())
    }

    private fun readWebp(b: ByteArray): Header? {
        return when (b.ascii(12, 4)) {
            "VP8X" -> {
                if (b.size < 30) return null
                // Bit 1 of the flags is "animation".
                if (b.u8(20) and 0x02 != 0) return Header.Animated
                Header.Size(Kind.Webp, b.u24le(24) + 1, b.u24le(27) + 1)
            }
            "VP8L" -> {
                if (b.size < 25 || b.u8(20) != 0x2F) return null
                val bits = b.u8(21) or (b.u8(22) shl 8) or (b.u8(23) shl 16) or (b.u8(24) shl 24)
                Header.Size(Kind.Webp, (bits and 0x3FFF) + 1, ((bits shr 14) and 0x3FFF) + 1)
            }
            "VP8 " -> {
                if (b.size < 30 || b.u8(23) != 0x9D || b.u8(24) != 0x01 || b.u8(25) != 0x2A) return null
                Header.Size(Kind.Webp, (b.u8(26) or (b.u8(27) shl 8)) and 0x3FFF, (b.u8(28) or (b.u8(29) shl 8)) and 0x3FFF)
            }
            else -> null
        }
    }

    private val PNG_SIGNATURE = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}
