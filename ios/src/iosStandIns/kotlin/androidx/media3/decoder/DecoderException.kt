package androidx.media3.decoder

/** What a decoder library fails with, Media3's: the base of the codec's own failures. */
open class DecoderException(cause: Throwable?) : Exception(cause)
