package com.tmplayer.player

import androidx.media3.common.util.ThrowingRunnable
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter

/**
 * The base of every wrapper the app puts around a [MediaCodecAdapter].
 *
 * Kotlin's `by` does not pass on a Java interface's default methods: the wrapper gets the
 * interface's own instead. For [registerOnBufferAvailableListener] that answers "no", so the
 * player asked every 10 ms for a ready picture instead of being woken, and [useBuffer] lost the
 * codec's lock. `PassingWrappersTest` fails when a Media3 upgrade adds a default method that is
 * not passed on here.
 */
@UnstableApi
internal open class PassingCodecAdapter(private val inner: MediaCodecAdapter) : MediaCodecAdapter by inner {

    override fun <E : Exception> useBuffer(runnable: ThrowingRunnable<E>) = inner.useBuffer(runnable)

    override fun registerOnBufferAvailableListener(listener: MediaCodecAdapter.OnBufferAvailableListener): Boolean =
        inner.registerOnBufferAvailableListener(listener)
}
