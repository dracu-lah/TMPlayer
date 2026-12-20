package com.tmplayer.data

import com.tmplayer.platform.concurrentMap

/**
 * A picture this device would decode in software and too slowly to watch: an AV1 film on a TV
 * stick with no AV1 silicon, where dav1d took about two cores of four and still dropped frames,
 * worst after a seek. Pure, so the line is tested alone; Android asks its codec list whether a
 * hardware decoder takes the format and hands the answer here.
 *
 * What the player does with the answer: on a television or a low-end device ([weak]), a video
 * with a lighter copy of Telegram's that decodes in hardware plays that copy, saying so, and the
 * quality list still offers the upload ([TelegramQualities.forSoftwareDecode]); one without such
 * a copy plays as it is, and a television says once that it may stutter.
 */
object SoftwareDecode {

    const val MIME_H264 = "video/avc"
    const val MIME_HEVC = "video/hevc"
    const val MIME_AV1 = "video/av01"
    const val MIME_VP9 = "video/x-vnd.on2.vp9"

    /**
     * Whether a picture of [mime] at [width] by [height] is too much for this device in software:
     * never with a [hardware] decoder for it, nor on a device that is not [weak]. AV1 from 720p up
     * (dav1d's frame threads are off in the FFmpeg decoder the app carries, so a small CPU gets
     * little help from its cores), and anything else from 1080p up: HEVC 10-bit or VP9 profile 2
     * where the hardware takes only 8-bit, VC-1, H.264 10-bit. Sizes go by either side, so a
     * 1920 by 800 film counts as 1080p. A size not known yet counts as large for AV1 only.
     */
    fun heavy(mime: String?, width: Int, height: Int, hardware: Boolean, weak: Boolean): Boolean {
        if (hardware || !weak || mime.isNullOrEmpty()) return false
        if (!mime.startsWith("video/")) return false
        val known = width > 0 || height > 0
        return if (mime == MIME_AV1) {
            !known || width >= HD_WIDTH || height >= HD_HEIGHT
        } else {
            known && (width >= FULL_HD_WIDTH || height >= FULL_HD_HEIGHT)
        }
    }

    /**
     * Whether a [heavy] picture is beyond watching altogether: 4K (either side, so a 3840 by 1600
     * scope film counts) in software on a weak device. A quad Cortex-A53 stick decodes 1080p HEVC
     * in software with dropped frames, and 4K at a few frames a second, so such a video is not
     * started in software to stutter: the player says plainly that it is too large for this device
     * and that a 1080p copy will play, as it does when the hardware decoder gives up.
     */
    fun unwatchable(mime: String?, width: Int, height: Int, hardware: Boolean, weak: Boolean): Boolean =
        heavy(mime, width, height, hardware, weak) && (width >= UHD_WIDTH || height >= UHD_HEIGHT)

    /**
     * Whether a picture is beyond software on any device: [unwatchable] where the device is
     * [weak], and also where the CPU judge ([DecodeJudge]) found it [judgedTooSlow]. A 4K 10-bit
     * HEVC picture is about 250 Mpx/s, far past what the cores of a phone with plenty of memory
     * decode, so such a device gets the same "too large" sheet instead of a ten second freeze.
     */
    fun beyondSoftware(
        mime: String?,
        width: Int,
        height: Int,
        hardware: Boolean,
        weak: Boolean,
        judgedTooSlow: Boolean,
    ): Boolean = unwatchable(mime, width, height, hardware, weak = weak || judgedTooSlow)

    /**
     * Whether a stop that found playback stuck is the software decoder failing a 4K picture:
     * [stuck] (nothing moved), not [starved] (not waiting for bytes), the FFmpeg decoder chosen
     * ([softwareChosen]) and the picture [beyondSoftware]. The player then shows the "too large"
     * sheet and offers no other engine, which would hit the same limit.
     */
    fun stallBeyondSoftware(
        stuck: Boolean,
        starved: Boolean,
        softwareChosen: Boolean,
        mime: String?,
        width: Int,
        height: Int,
        judgedTooSlow: Boolean,
    ): Boolean = stuck && !starved && softwareChosen &&
        beyondSoftware(mime, width, height, hardware = false, weak = false, judgedTooSlow = judgedTooSlow)

    /**
     * Whether a software decoder pick for this video is set aside on this start: on a television
     * ([tv]) the viewer's [softwarePick] (FFmpeg first) meets a picture the CPU judge found
     * [tooSlow] in software while a hardware decoder is [hardwareListed] for it. Nothing plays at
     * a few frames a second then, and the stuck stop 10 s later says nothing useful.
     */
    fun vetoSoftwarePick(tv: Boolean, softwarePick: Boolean, tooSlow: Boolean, hardwareListed: Boolean): Boolean =
        tv && softwarePick && tooSlow && hardwareListed

    /**
     * Whether a stuck stop on the FFmpeg decoder goes back to the device's decoder, once
     * ([alreadyHopped] false): on a television ([tv]), when nothing moved ([stuck]), the line was
     * not the cause ([starved]), the software decoder was playing ([softwareChosen]) and a
     * hardware decoder is [hardwareListed] for the picture.
     */
    fun hopBackToHardware(
        tv: Boolean,
        stuck: Boolean,
        starved: Boolean,
        softwareChosen: Boolean,
        hardwareListed: Boolean,
        alreadyHopped: Boolean,
    ): Boolean = tv && stuck && !starved && softwareChosen && hardwareListed && !alreadyHopped

    /**
     * Whether the device is weak enough for [heavy] to matter: a television (the sticks are
     * phone chips of years ago at best) or a phone [DeviceFit] finds short of memory.
     */
    fun weak(tv: Boolean, fit: DeviceFit): Boolean = tv || fit.shortOfMemory

    // A little under the named sizes, for a crop or an encoder's rounding.
    private const val HD_WIDTH = 1200
    private const val HD_HEIGHT = 700
    private const val FULL_HD_WIDTH = 1800
    private const val FULL_HD_HEIGHT = 1000
    private const val UHD_WIDTH = 3000
    private const val UHD_HEIGHT = 1600

    private val heavyUploads = concurrentMap<String, Boolean>()
    private val noted = concurrentMap<String, Boolean>()

    /**
     * Remembers that this video's upload is [heavy] here, for as long as the app runs, so opening
     * it again goes straight to a lighter copy instead of starting the upload to find out.
     */
    fun rememberHeavy(chatId: Long, messageId: Long) {
        heavyUploads[ProgressKeys.of(chatId, messageId)] = true
    }

    // Only ever true when present. containsKey rather than an index, which lint takes for a regex
    // group lookup (Android 8) through the expect/actual map and flags on Android 6.
    fun knownHeavy(chatId: Long, messageId: Long): Boolean = heavyUploads.containsKey(ProgressKeys.of(chatId, messageId))

    /** True the first time it is asked for a video while the app runs: the note is said once per video. */
    fun noteOnce(chatId: Long, messageId: Long): Boolean =
        noted.put(ProgressKeys.of(chatId, messageId), true) == null
}
