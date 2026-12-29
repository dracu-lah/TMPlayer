package com.tmplayer.player

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import com.tmplayer.platform.Logger

/**
 * Repairs videos whose pictures are stamped in decode order (every AVI with B-frames, some MP4).
 *
 * The decoder puts pictures out in display order and repeats the stamp each one came in with, so
 * the stamps run 0, 2, 3, 1 and the player drops what looks late: a third of an Xvid clip. A
 * correct file's stamps only rise on the way out, and are never touched. After the first step back
 * with no flush in between, each picture gets the smallest stamp that went in and was not yet
 * handed out, until the next flush (a seek, a new video).
 *
 * Holds [CAPACITY] stamps at most, delays nothing and only rewrites the stamp of a picture that is
 * on its way out anyway.
 */
internal class DecodeOrderStamps {
    /** Went in and not yet handed out as a stamp. */
    private val free = Stamps()

    /** Went in and not yet seen coming out of the decoder: what is lost stays here. */
    private val inside = Stamps()

    private var newestIn = NONE
    private var lastOut = NONE

    var sorting = false
        private set

    /** Pictures out since the last [clear], for the log line. */
    var pictures = 0
        private set

    fun queued(us: Long) {
        if (us !in PLAUSIBLE) return
        // A jump back on the way in is the stream's own (a broken broadcast), not reordering.
        if (newestIn != NONE && us < newestIn - WINDOW_US) clear()
        if (us > newestIn) newestIn = us
        free.add(us)
        inside.add(us)
    }

    /** The stamp to hand on for a picture the decoder stamped [us]. */
    fun output(us: Long): Long {
        if (us !in PLAUSIBLE) return us
        pictures++
        inside.remove(us)
        // A picture the decoder swallowed would keep every later stamp one picture early.
        while (inside.size > 0 && inside.first() < us - WINDOW_US) {
            inside.removeFirst()
            if (sorting) free.removeFirst() else free.remove(inside.lastRemoved)
        }
        if (!sorting) {
            if (lastOut != NONE && us < lastOut && lastOut - us <= WINDOW_US) {
                sorting = true
            } else {
                free.remove(us)
                lastOut = us
                return us
            }
        }
        val next = if (free.size > 0) free.removeFirst() else us
        // The first step back was already seen: nothing goes out below what went out before.
        lastOut = if (next > lastOut) next else lastOut + 1
        return lastOut
    }

    fun clear() {
        free.clear()
        inside.clear()
        newestIn = NONE
        lastOut = NONE
        sorting = false
        pictures = 0
    }

    /** Up to [CAPACITY] stamps, smallest first. A full list lets the smallest go. */
    private class Stamps {
        private val values = LongArray(CAPACITY)
        var size = 0
            private set
        var lastRemoved = NONE
            private set

        fun first(): Long = values[0]

        fun add(us: Long) {
            if (size == CAPACITY) removeFirst()
            var at = size
            while (at > 0 && values[at - 1] > us) {
                values[at] = values[at - 1]
                at--
            }
            values[at] = us
            size++
        }

        fun removeFirst(): Long = removeAt(0)

        fun remove(us: Long) {
            for (i in 0 until size) {
                if (values[i] == us) {
                    removeAt(i)
                    return
                }
            }
        }

        fun clear() {
            size = 0
        }

        private fun removeAt(index: Int): Long {
            val value = values[index]
            values.copyInto(values, index, index + 1, size)
            size--
            lastRemoved = value
            return value
        }
    }

    companion object {
        const val CAPACITY = 64

        /** Further back than any reordering reaches. */
        const val WINDOW_US = 1_000_000L

        private const val NONE = -1L

        /** The player's own stamps are positive and far from overflowing; anything else passes by. */
        private val PLAUSIBLE = 0L..Long.MAX_VALUE / 2
    }
}

/** Puts [DecodeOrderStamps] around every video decoder. Sound and tunneled playback are left alone. */
@UnstableApi
internal class SortedStampsCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
) : MediaCodecAdapter.Factory {

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val adapter = delegate.createAdapter(configuration)
        if (!configuration.format.sampleMimeType.orEmpty().startsWith("video/")) return adapter
        // Tunneled: the pictures never come back through here.
        if (configuration.mediaFormat.containsKey(MediaFormat.KEY_AUDIO_SESSION_ID)) return adapter
        return SortedStampsCodecAdapter(adapter)
    }
}

@UnstableApi
private class SortedStampsCodecAdapter(private val delegate: MediaCodecAdapter) : PassingCodecAdapter(delegate) {

    private val stamps = DecodeOrderStamps()
    private var logged = false

    override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) {
        if (size > 0 && flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) stamps.queued(presentationTimeUs)
        delegate.queueInputBuffer(index, offset, size, presentationTimeUs, flags)
    }

    override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) {
        if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) stamps.queued(presentationTimeUs)
        delegate.queueSecureInputBuffer(index, offset, info, presentationTimeUs, flags)
    }

    override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int {
        val index = delegate.dequeueOutputBufferIndex(bufferInfo)
        if (index >= 0 && isPicture(bufferInfo)) {
            bufferInfo.presentationTimeUs = stamps.output(bufferInfo.presentationTimeUs)
            if (stamps.sorting && !logged) {
                logged = true
                Logger.i("TMPlayer", "Pictures stamped in decode order: sorted (from picture ${stamps.pictures})")
            }
        }
        return index
    }

    private fun isPicture(info: MediaCodec.BufferInfo): Boolean =
        info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 &&
            !(info.size == 0 && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)

    override fun flush() {
        stamps.clear()
        delegate.flush()
    }
}
