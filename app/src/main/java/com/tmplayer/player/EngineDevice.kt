package com.tmplayer.player

import android.os.Build
import androidx.media3.common.PlaybackException
import com.tmplayer.data.DeviceFacts

/** This device as [EngineSelector] and the known device list see it (PR1, PR2). */
object EngineDevice {
    fun facts(): DeviceFacts = DeviceFacts(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        device = Build.DEVICE.orEmpty(),
        hardware = Build.HARDWARE.orEmpty(),
        board = Build.BOARD.orEmpty(),
        socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else "",
        sdk = Build.VERSION.SDK_INT,
    )
}

/**
 * An ExoPlayer failure as the engine choice sees it ([EngineFailure]): only the decoder's own
 * failures (Media3's 4000 codes) are the engine's fault; a source that stopped (the 2000 codes,
 * the network and the file) would stop any engine, and the rest is neither.
 */
object EngineFailures {
    fun of(errorCode: Int): EngineFailure = when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED,
        PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
        -> EngineFailure.Decoder
        in 2000..2999 -> EngineFailure.Source
        else -> EngineFailure.Other
    }

    /**
     * Whether a failure may pass when the stream is put back on its feet in place: the line
     * dropping, or a read landing on bytes Telegram has since moved away from. A read past the end
     * of TMPlayer's own stream is not one ([isReadPastEnd]): retrying it looped a dozen times on
     * one video (TMP-5XBU).
     */
    fun isRecoverable(error: PlaybackException): Boolean = !isReadPastEnd(error) && isRecoverable(error.errorCode)

    fun isRecoverable(errorCode: Int): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        -> true

        else -> false
    }

    /** Whether the failure is an open past the end of TMPlayer's own stream ([ReadPastEnd]). */
    fun isReadPastEnd(error: Throwable?): Boolean =
        generateSequence(error) { it.cause }.take(MAX_CAUSE_HOPS).any { it is ReadPastEnd }

    /**
     * [of] the error's code, except a player Media3 found playing with no progress
     * ([isStuckPlaying]): that is the render path's failure, so the engine choice counts it as the
     * decoder's and the other engine is tried or offered.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun of(error: PlaybackException): EngineFailure =
        if (isStuckPlaying(error)) EngineFailure.Decoder else of(error.errorCode)

    /**
     * Media3's "Player stuck playing with no progress" (`STUCK_PLAYING_NO_PROGRESS`, after 10 s):
     * ready, asked to play, the bytes loaded, and the position not moving. A stall for bytes is
     * buffering, never this, so another engine is worth a try where waiting is not (TMP-8H4B: a
     * TCL TV whose H.264 went from the chip to FFmpeg sat with 11 s loaded and the clock still,
     * three times in one evening, and ended on "This video wouldn't play").
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun isStuckPlaying(error: Throwable?): Boolean =
        generateSequence(error) { it.cause }.take(MAX_CAUSE_HOPS).any {
            it is androidx.media3.common.util.StuckPlayerException &&
                it.stuckType == androidx.media3.common.util.StuckPlayerException.STUCK_PLAYING_NO_PROGRESS
        }

    private const val MAX_CAUSE_HOPS = 8
}
