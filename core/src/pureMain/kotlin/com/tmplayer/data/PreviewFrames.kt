package com.tmplayer.data

/**
 * What the seek bar's card may show for a moment (TP1, owner 2026-12-08), on every device.
 *
 * Only real frames of the video: Telegram's storyboard tile for the moment, a frame read from the
 * bytes already downloaded or cached, or one of our own storyboard's frames, kept while the video
 * played. Never Telegram's poster or any other single still standing in for the moment: that is
 * what the card showed until 2026-10-28, and why it was taken away. Where no real frame is of the
 * moment, the nearest real one is shown dimmed with a small hint ([PreviewFace.Nearest]); with no
 * frame at all, the time alone ([PreviewFace.TimeOnly]).
 *
 * Nothing is ever downloaded for a picture beyond the storyboard's two small files.
 */
object PreviewFrames {

    /** One frame of our own storyboard about every ten seconds of the downloaded part. */
    const val OWN_STEP_MS = Trickplay.STEP_MS

    /** How often the player makes one more frame of its own storyboard while it plays. */
    const val BUILD_EVERY_MS = 3_000L

    /** How often the player's loop asks the [PreviewBuildClock] whether a frame is due. */
    const val BUILD_TICK_MS = 500L

    /**
     * How often the player looks again while no frame has been made yet (the first one right after the
     * first video frame renders; a file whose part is not here yet is tried again soon): a card has a
     * nearest frame from the first seconds on, never the time alone while a picture is on the screen.
     */
    const val EARLY_EVERY_MS = 1_000L

    /** How long a seek landing keeps asking for a frame of the place it landed at, while the bytes arrive. */
    const val SEEK_WINDOW_MS = 15_000L

    /** The size a frame of our own storyboard is made at, at most: 320 by 180, the video's shape kept inside it. */
    const val FRAME_WIDTH_PX = 320
    const val FRAME_HEIGHT_PX = 180

    /**
     * The size to make a frame of a [videoWidth] by [videoHeight] video at: inside [FRAME_WIDTH_PX] by
     * [FRAME_HEIGHT_PX], never larger than the video, null for a size that is not one (zero, negative).
     */
    fun frameSize(videoWidth: Int, videoHeight: Int): Pair<Int, Int>? {
        if (videoWidth <= 0 || videoHeight <= 0) return null
        val scale = minOf(1.0, FRAME_WIDTH_PX.toDouble() / videoWidth, FRAME_HEIGHT_PX.toDouble() / videoHeight)
        return maxOf(1, (videoWidth * scale).toInt()) to maxOf(1, (videoHeight * scale).toInt())
    }

    /** The most our own storyboard's frames take on the disk, every profile together. */
    const val DISK_CAP_BYTES = 20L * 1024 * 1024

    /**
     * How many slots either side of the playing one our own storyboard looks at, ten minutes each
     * way: a length that is garbage (days, billions of milliseconds) never makes a walk of every slot.
     */
    const val BUILD_REACH_SLOTS = 60L

    /** The lengths a video may have for our own storyboard: a second to a day. Anything else is not trusted. */
    const val MIN_BUILD_DURATION_MS = 1_000L
    const val MAX_BUILD_DURATION_MS = 24L * 60 * 60 * 1000

    /** Whether [durationMs] is a length our own storyboard is built for. */
    fun buildableLength(durationMs: Long): Boolean = durationMs in MIN_BUILD_DURATION_MS..MAX_BUILD_DURATION_MS

    /**
     * Whether a video's frames may be kept on the disk: only once Telegram has said it may be
     * saved ([savable] true). A protected chat or message (content protection, "no forwards") and
     * one not checked yet ([savable] null) keep their frames in memory only, the gate the app uses
     * for downloads and Open in another app.
     */
    fun mayKeepOnDisk(savable: Boolean?): Boolean = savable == true

    /** How the card shows a frame a source answered with, or none. */
    fun face(frame: Held?): PreviewFace = when {
        frame == null -> PreviewFace.TimeOnly
        frame.exact -> PreviewFace.Exact
        else -> PreviewFace.Nearest
    }

    /**
     * A real frame a source has, the moment it shows ([atMs]) and whether it is the picture of the
     * moment asked for ([exact]) or only the nearest one there is.
     */
    data class Held(val atMs: Long, val exact: Boolean)

    /**
     * The moment the card looks a picture up for: inside the video, the very end one millisecond
     * short of it (a storyboard's tile and a decoder's frame start at a moment, none at the end
     * itself). With no length known (a live stream) only below zero is out.
     */
    fun clamp(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0) positionMs.coerceIn(0, durationMs - 1) else positionMs.coerceAtLeast(0)

    /**
     * The frame to show for [positionMs] out of [held] (the moments some source has a real frame
     * for, each standing for [stepMs] from its start): the one whose step holds the moment, else
     * the nearest, an earlier one winning a tie. Null with none held.
     */
    fun pick(positionMs: Long, held: Collection<Long>, stepMs: Long = OWN_STEP_MS): Held? {
        if (held.isEmpty()) return null
        var best = -1L
        var bestDistance = Long.MAX_VALUE
        for (at in held) {
            if (at < 0) continue
            val distance = when {
                positionMs < at -> at - positionMs
                positionMs < at + stepMs -> 0L
                else -> positionMs - (at + stepMs - 1)
            }
            if (distance < bestDistance || (distance == bestDistance && at < best)) {
                best = at
                bestDistance = distance
            }
        }
        if (best < 0) return null
        return Held(best, exact = bestDistance == 0L)
    }

    /**
     * Of two answers for [positionMs], the one to show: a frame of the moment over a nearest one,
     * and of two nearest ones the closer, [first] winning a tie.
     */
    fun better(positionMs: Long, first: Held?, second: Held?): Held? = when {
        first == null -> second
        second == null -> first
        first.exact -> first
        second.exact -> second
        kotlin.math.abs(second.atMs - positionMs) < kotlin.math.abs(first.atMs - positionMs) -> second
        else -> first
    }

    /**
     * Whether this device reads frames from the video's own bytes: the setting on, not a television
     * (a 1 GB stick must not spend its CPU on a second decoder beside the video), and the memory
     * for it ([Trickplay.memoryAllows]).
     */
    fun decodes(on: Boolean, tv: Boolean, memoryAllows: Boolean): Boolean = on && !tv && memoryAllows

    /** Whether Telegram's storyboard is used: wherever the setting is on, a television too. */
    fun usesStoryboard(on: Boolean): Boolean = on

    /**
     * Whether our own storyboard is built for this video: where frames are read at all
     * ([decodes]), and only for a video of a known length (a live stream has no slots to fill).
     */
    fun buildsOwn(on: Boolean, tv: Boolean, memoryAllows: Boolean, durationMs: Long): Boolean =
        decodes(on, tv, memoryAllows) && buildableLength(durationMs)

    /**
     * The next slot of our own storyboard to make while the video plays at [playMs]: the playing
     * slot first, then outward from it, the later one first at each distance; only a slot whose
     * bytes are here ([covered]) and that [have] lacks, no further than [BUILD_REACH_SLOTS] either
     * way, or all along a file that is [whole] on this device (downloaded or kept, covered everywhere).
     * Null when every such slot is made, or the length is not known or not believable
     * ([buildableLength]): [covered] is asked at most 121 times whatever the length, unless [whole].
     */
    fun nextBuildSlot(playMs: Long, durationMs: Long, have: Set<Long>, whole: Boolean = false, covered: (Long) -> Boolean): Long? {
        if (!buildableLength(durationMs)) return null
        val last = (durationMs - 1) / OWN_STEP_MS * OWN_STEP_MS
        val here = Trickplay.bucketMs(playMs.coerceIn(0, durationMs - 1))
        // A whole file on this device is walked end to end ([covered] is then a plain yes, at most a day of slots).
        val reach = minOf(maxOf(here, last - here) / OWN_STEP_MS, if (whole) Long.MAX_VALUE else BUILD_REACH_SLOTS)
        for (i in 0..reach) {
            for (slot in if (i == 0L) longArrayOf(here) else longArrayOf(here + i * OWN_STEP_MS, here - i * OWN_STEP_MS)) {
                if (slot < 0 || slot > last || slot in have) continue
                if (covered(slot)) return slot
            }
        }
        return null
    }
}

/**
 * When the player makes the next frame of our own storyboard (the same clock on the phone, the tablet
 * and the desktop; a television builds none). A frame is made at once when none has been yet (the first
 * video frame just rendered), then about every [PreviewFrames.BUILD_EVERY_MS], and as soon as a seek
 * lands, again until one is made of where it landed (its bytes may still be arriving) for up to
 * [PreviewFrames.SEEK_WINDOW_MS]. A look that made none is repeated at [PreviewFrames.EARLY_EVERY_MS]
 * while there is no frame at all. Pure: the caller passes the time.
 */
class PreviewBuildClock {
    private var lastTryAt = Long.MIN_VALUE
    private var madeAny = false
    private var seekAt = Long.MIN_VALUE

    /** Whether it is time to look for a frame at [nowMs]. */
    fun due(nowMs: Long): Boolean {
        if (seekAt != Long.MIN_VALUE) return true
        if (lastTryAt == Long.MIN_VALUE) return true
        val every = if (madeAny) PreviewFrames.BUILD_EVERY_MS else PreviewFrames.EARLY_EVERY_MS
        return nowMs - lastTryAt >= every
    }

    /** A seek landed at [nowMs]: look for a frame of the place right away, and keep looking for a while. */
    fun seeked(nowMs: Long) {
        seekAt = nowMs
    }

    /** The first video frame rendered: the first look is due now. */
    fun rendered() {
        lastTryAt = Long.MIN_VALUE
    }

    /** A look at [nowMs] has been made, with a frame ([made]) or none. */
    fun tried(nowMs: Long, made: Boolean) {
        lastTryAt = nowMs
        if (made) {
            madeAny = true
            seekAt = Long.MIN_VALUE
        } else if (seekAt != Long.MIN_VALUE && nowMs - seekAt > PreviewFrames.SEEK_WINDOW_MS) {
            seekAt = Long.MIN_VALUE
        }
    }

    /** Whether a seek has landed and no frame of the place it landed at has been made yet. */
    val seekPending: Boolean get() = seekAt != Long.MIN_VALUE

    /** Whether any frame has been made for this video. */
    val hasAny: Boolean get() = madeAny

    /** A frame made some other way (the picture on the screen, a scrub's decode) counts as one. */
    fun noteMade() {
        madeAny = true
    }
}

/** What the seek bar's card shows: a frame of the moment, the nearest one dimmed with a hint, or the time alone. */
enum class PreviewFace { Exact, Nearest, TimeOnly }
