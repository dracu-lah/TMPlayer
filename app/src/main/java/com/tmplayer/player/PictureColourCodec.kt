package com.tmplayer.player

import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import com.tmplayer.data.RemedyMemory
import com.tmplayer.platform.Logger

/**
 * HDR tone mapping and Video range (HX114, issue #40) on Android, and the log lines that say what
 * a video's picture was.
 *
 * ExoPlayer hands the decoded frames to a SurfaceView, so the app never converts a colour itself:
 * the decoder and the system's compositor do. What the app can do is tell the decoder, in its
 * configuration, (1) to tone map HDR to SDR (`KEY_COLOR_TRANSFER_REQUEST`, Android 12 and later; a
 * decoder that cannot ignores it, which the output line then shows), and (2) which range the video
 * is, which a decoder uses where the stream itself does not say. Both are left untouched while the
 * choices are Automatic, which is how every build before this one played.
 */
internal object PictureColourCodec {

    /**
     * Writes the choices into a video decoder's [format] before it is configured. True when
     * anything was set. [sdk] is the device's API level.
     */
    fun configure(format: MediaFormat, tone: ToneMapChoice, range: RangeChoice, sdk: Int = Build.VERSION.SDK_INT): Boolean {
        var changed = false
        if (PictureColour.requestsSdr(tone, sdk)) {
            format.setInteger(KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            changed = true
        }
        // The colour keys came with Android 7 (API 24); Android 6's decoders do not read them.
        val forced = PictureColour.mediaCodecRange(range)
        if (forced != null && sdk >= Build.VERSION_CODES.N) {
            format.setInteger(KEY_COLOR_RANGE, forced)
            changed = true
        }
        return changed
    }

    /**
     * [RemedyMemory.sdrKey] for [decoder] playing [format]. A file that declares no transfer counts
     * as SDR, which plain 10 bit AV1 does.
     */
    fun sdrKey(decoder: String, format: Format): String {
        val transfer = media3Transfer(format.colorInfo?.colorTransfer)?.takeIf { it == "pq" || it == "hlg" } ?: "sdr"
        return RemedyMemory.sdrKey(decoder, format.sampleMimeType.orEmpty(), transfer)
    }

    /** Media3's colour of [format] (from the container or the stream's own header) in the log's words. */
    fun facts(format: Format): PictureColour.Facts {
        val c = format.colorInfo
        val space = when (c?.colorSpace) {
            C.COLOR_SPACE_BT709 -> "bt.709"
            C.COLOR_SPACE_BT601 -> "bt.601"
            C.COLOR_SPACE_BT2020 -> "bt.2020"
            else -> null
        }
        val codecs = format.codecs.orEmpty()
        return PictureColour.Facts(
            // Media3 keeps the primaries and the matrix as one colour space.
            primaries = space,
            transfer = media3Transfer(c?.colorTransfer),
            matrix = space,
            range = rangeName(c?.colorRange),
            bitDepth = c?.lumaBitdepth?.takeIf { it > 0 } ?: 0,
            dolbyVision = format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || codecs.startsWith("dvh") || codecs.startsWith("dav1"),
        )
    }

    /** Media3's `C.COLOR_TRANSFER_*` in the log's words, or null when it is not known. */
    fun media3Transfer(transfer: Int?): String? = when (transfer) {
        C.COLOR_TRANSFER_LINEAR -> "linear"
        C.COLOR_TRANSFER_SRGB -> "srgb"
        C.COLOR_TRANSFER_SDR -> "sdr"
        C.COLOR_TRANSFER_GAMMA_2_2 -> "gamma2.2"
        C.COLOR_TRANSFER_ST2084 -> "pq"
        C.COLOR_TRANSFER_HLG -> "hlg"
        else -> null
    }

    /** `C.COLOR_RANGE_*` and `MediaFormat.COLOR_RANGE_*` have the same numbers: 1 full, 2 limited. */
    fun rangeName(range: Int?): String? = when (range) {
        PictureColour.MEDIA_RANGE_FULL -> "full"
        PictureColour.MEDIA_RANGE_LIMITED -> "limited"
        else -> null
    }

    /**
     * The screen's HDR types as [SessionFacts.display] lists them (`Display.HdrCapabilities`
     * numbers, "2,3"), in words: "none" is a screen without HDR, where an HDR video needs tone mapping.
     */
    fun displayHdr(raw: String?): String {
        if (raw.isNullOrBlank()) return "unknown"
        if (raw == "none") return "none"
        return raw.split(',').joinToString(",") {
            when (it.trim()) {
                "1" -> "dolby-vision"
                "2" -> "hdr10"
                "3" -> "hlg"
                "4" -> "hdr10+"
                else -> "other"
            }
        }
    }

    /** What the decoder says it puts out: the line that shows whether a request was honoured. */
    fun outputLine(format: MediaFormat, codecName: String): String {
        fun int(key: String): Int? = runCatching { if (format.containsKey(key)) format.getInteger(key) else null }.getOrNull()
        val standard = when (int(KEY_COLOR_STANDARD)) {
            MediaFormat.COLOR_STANDARD_BT709 -> "bt.709"
            MediaFormat.COLOR_STANDARD_BT601_PAL, MediaFormat.COLOR_STANDARD_BT601_NTSC -> "bt.601"
            MediaFormat.COLOR_STANDARD_BT2020 -> "bt.2020"
            null -> "unknown"
            else -> "other"
        }
        val transfer = when (int(KEY_COLOR_TRANSFER)) {
            MediaFormat.COLOR_TRANSFER_LINEAR -> "linear"
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "sdr"
            MediaFormat.COLOR_TRANSFER_ST2084 -> "pq"
            MediaFormat.COLOR_TRANSFER_HLG -> "hlg"
            null -> "unknown"
            else -> "other"
        }
        val range = rangeName(int(KEY_COLOR_RANGE)) ?: "unknown"
        // The decoder's name is the device's (c2.mtk.hevc.decoder), never the video's.
        val name = codecName.filter { it.isLetterOrDigit() || it in "._-" }.take(64)
        return "Picture out ($name): standard=$standard transfer=$transfer range=$range"
    }

    // The MediaFormat keys by their values, so reading them needs no API level check.
    private const val KEY_COLOR_TRANSFER_REQUEST = "color-transfer-request"
    private const val KEY_COLOR_RANGE = "color-range"
    private const val KEY_COLOR_STANDARD = "color-standard"
    private const val KEY_COLOR_TRANSFER = "color-transfer"
}

/**
 * Puts [PictureColourCodec.configure] in front of every video decoder the renderers factory makes,
 * and logs the decoder's first output colour once per decoder. Audio passes untouched.
 */
@UnstableApi
internal class PictureColourCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val tone: ToneMapChoice,
    private val range: RangeChoice,
    private val noSdrRequest: Set<String> = emptySet(),
) : MediaCodecAdapter.Factory {

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val mime = configuration.format.sampleMimeType.orEmpty()
        if (!mime.startsWith("video/")) return delegate.createAdapter(configuration)
        // A decoder that goes silent when asked for SDR plays as on Automatic.
        val asked = if (PictureColourCodec.sdrKey(configuration.codecInfo.name, configuration.format) in noSdrRequest) ToneMapChoice.Auto else tone
        runCatching { PictureColourCodec.configure(configuration.mediaFormat, asked, range) }
            .onFailure { Logger.w(PictureColour.LOG_TAG, "Could not set the picture choices on the decoder", it) }
        val adapter = delegate.createAdapter(configuration)
        val name = configuration.codecInfo.name
        return object : MediaCodecAdapter by adapter {
            private var logged = false

            override fun getOutputFormat(): MediaFormat {
                val format = adapter.outputFormat
                if (!logged) {
                    logged = true
                    runCatching { Logger.i(PictureColour.LOG_TAG, PictureColourCodec.outputLine(format, name)) }
                }
                return format
            }
        }
    }
}
