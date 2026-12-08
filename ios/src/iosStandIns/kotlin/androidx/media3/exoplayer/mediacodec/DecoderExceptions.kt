package androidx.media3.exoplayer.mediacodec

import androidx.media3.common.Format

// What a decoder fails with, Media3's, by name: no MediaCodec runs on iOS, so none is thrown, but the
// player's session facts (SessionFacts.decoderError) name the types.

/** A decoder that failed while decoding, Media3's. */
open class MediaCodecDecoderException(cause: Throwable?, val codecInfo: MediaCodecInfo?) : androidx.media3.decoder.DecoderException(cause) {
    val errorCode: Int get() = 0
    val diagnosticInfo: String? get() = null
}

/** Media3's renderer for a MediaCodec decoder, by its nested failure. */
abstract class MediaCodecRenderer private constructor() {
    /** A decoder that could not start, Media3's. */
    class DecoderInitializationException(val mimeType: String, cause: Throwable?, val codecInfo: MediaCodecInfo?, val diagnosticInfo: String?) :
        Exception(mimeType, cause) {
        constructor(format: Format, cause: Throwable?) : this(format.sampleMimeType.orEmpty(), cause, null, null)
    }
}
