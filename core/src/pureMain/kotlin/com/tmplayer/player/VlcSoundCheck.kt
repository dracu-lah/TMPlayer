package com.tmplayer.player

/**
 * libVLC playing the picture with no sound. Mi TV stick, 2026-12-07: "failed to create audio output"
 * twice in libVLC's log, the video reached Ready and played, and nothing said the sound was gone,
 * so [EngineStartWatch] (which waits for Ready) never stepped in. libVLC 3.7.8 has no log hook and
 * no event for an audio output that failed, but its media counts what it played: pictures shown
 * and audio buffers played. A selected soundtrack with pictures going by and not one buffer played
 * is a sound that never reached the speakers. Pure, so the rule is tested alone.
 */
object VlcSoundCheck {
    /** How long after Ready the counts are first read, and how often after that. */
    const val LOOK_EVERY_MS = 2_000L

    /** Looks at most, so a paused or stalled video is not watched for ever. */
    const val MAX_LOOKS = 15

    /** Pictures shown with no buffer played before the sound counts as lost (about two seconds of video). */
    const val MIN_PICTURES = 48

    enum class Verdict {
        /** Too early to tell: few pictures shown yet. */
        Wait,

        /** A buffer was played: the sound comes out. */
        Sound,

        /** Nothing to check: no soundtrack, none selected, or the engine does not count. */
        Nothing,

        /** Pictures go by and no sound was played. */
        Silent,
    }

    /** What to do about it. */
    enum class Action { None, RetryOtherOutput, SayNoSound }

    /**
     * The verdict from [audioTracks] (real soundtracks, the "Disable" entry left out), whether one is
     * [audioSelected], and the counts so far: [pictures] shown and [playedAudio] buffers played (null
     * where the engine does not count). Garbage (negative counts) is read as nothing counted yet.
     */
    fun verdict(audioTracks: Int, audioSelected: Boolean, pictures: Int?, playedAudio: Int?): Verdict = when {
        pictures == null || playedAudio == null -> Verdict.Nothing
        audioTracks <= 0 || !audioSelected -> Verdict.Nothing
        playedAudio > 0 -> Verdict.Sound
        pictures.coerceAtLeast(0) < MIN_PICTURES -> Verdict.Wait
        else -> Verdict.Silent
    }

    /** Silent the first time: libVLC again with the other audio output, once; silent again: say so. */
    fun action(verdict: Verdict, outputRetried: Boolean): Action = when {
        verdict != Verdict.Silent -> Action.None
        !outputRetried -> Action.RetryOtherOutput
        else -> Action.SayNoSound
    }
}
