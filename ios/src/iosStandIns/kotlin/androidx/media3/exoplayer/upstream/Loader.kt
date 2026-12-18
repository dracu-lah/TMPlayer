package androidx.media3.exoplayer.upstream

/** Media3's background loader; only the error type the engine fallback checks for exists on iOS, where none is thrown. */
class Loader {
    /** A load that died on an unexpected exception, Media3's. */
    class UnexpectedLoaderException(cause: Throwable) : java.io.IOException(cause)
}
