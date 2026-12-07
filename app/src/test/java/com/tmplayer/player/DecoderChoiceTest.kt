package com.tmplayer.player

import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelectorResult
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder

/**
 * HX71: which decoder takes the picture, the device's or the app's FFmpeg, decided by Media3's own
 * renderer and track selector over fake codec lists. The 4K-wide 10-bit HEVC at 60 frames of the
 * vivo V2270A and realme RMX3710 reports went to FFmpeg although the phone's chip takes Main 10 at
 * that size: it was rated for fewer frames there. The device's decoder now takes it, and FFmpeg
 * still gets what the chip truly cannot do (no 10-bit, a picture larger than the chip's largest).
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DecoderChoiceTest {

    private val context = RuntimeEnvironment.getApplication()

    /**
     * A fake decoder: [profiles] each with its highest level (the system's constants), pictures
     * up to [maxWidth]x[maxHeight], and [maxBlocksPerSecond] 16x16 blocks a second, which is its
     * rated frame rate at each size.
     */
    private fun codec(
        name: String,
        mime: String,
        profiles: List<Pair<Int, Int>>,
        maxWidth: Int,
        maxHeight: Int,
        maxBlocksPerSecond: Long,
        hardware: Boolean = true,
    ): MediaCodecInfo {
        val blocks = ((maxWidth + 15) / 16) * ((maxHeight + 15) / 16)
        val format = MediaFormat().apply {
            setString(MediaFormat.KEY_MIME, mime)
            setString("size-range", "64x64-${maxWidth}x$maxHeight")
            setString("block-size", "16x16")
            setString("block-count-range", "1-$blocks")
            setString("blocks-per-second-range", "1-$maxBlocksPerSecond")
            setString("frame-rate-range", "1-960")
            setInteger("max-width", maxWidth)
            setInteger("max-height", maxHeight)
        }
        val caps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(format)
            .setIsEncoder(false)
            .setProfileLevels(profiles.map { (p, l) -> CodecProfileLevel().apply { profile = p; level = l } }.toTypedArray())
            .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        return MediaCodecInfo.newInstance(name, mime, mime, caps, hardware, !hardware, hardware, false, false)
    }

    private class Device(private val list: List<MediaCodecInfo>) : MediaCodecSelector {
        override fun getDecoderInfos(mimeType: String, requiresSecureDecoder: Boolean, requiresTunnelingDecoder: Boolean): List<MediaCodecInfo> =
            if (requiresSecureDecoder || requiresTunnelingDecoder) emptyList() else list.filter { it.mimeType == mimeType }
    }

    /** NextLib's FFmpeg video renderer as the selector sees it: every picture handled, in software. */
    private val ffmpeg = object : RendererCapabilities {
        override fun getName() = "FfmpegVideoRenderer"
        override fun getTrackType() = C.TRACK_TYPE_VIDEO
        override fun supportsFormat(format: Format): Int =
            RendererCapabilities.create(C.FORMAT_HANDLED, RendererCapabilities.ADAPTIVE_SEAMLESS, RendererCapabilities.TUNNELING_NOT_SUPPORTED)
        override fun supportsMixedMimeTypeAdaptation() = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED
    }

    private enum class Side { DEVICE, FFMPEG, NONE }

    /**
     * The side Media3's track selector gives [format] to, the device's renderer first as the app
     * builds them: [lenient] is the player as built now (hardware first list, lenient renderer),
     * otherwise Media3's plain renderer as before HX71.
     */
    private fun choice(device: Device, format: Format, lenient: Boolean = true): Side {
        val hardware = if (lenient) {
            LevelLenientVideoRenderer(MediaCodecVideoRenderer(context, HardwareFirstCodecSelector(device))).capabilities
        } else {
            MediaCodecVideoRenderer(context, device).capabilities
        }
        val selector = DefaultTrackSelector(context)
        selector.init(
            object : TrackSelector.InvalidationListener {
                override fun onTrackSelectionsInvalidated(parameters: TrackSelectionParameters?) = Unit
            },
            DefaultBandwidthMeter.Builder(context).build(),
        )
        val result = selector.selectTracks(
            arrayOf(hardware, ffmpeg),
            TrackGroupArray(TrackGroup(format)),
            MediaSource.MediaPeriodId(Any()),
            Timeline.EMPTY,
        )
        return when {
            result.selections[0] != null -> Side.DEVICE
            result.selections[1] != null -> Side.FFMPEG
            else -> Side.NONE
        }
    }

    private fun hevc(codecs: String, width: Int, height: Int, fps: Float): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_H265)
        .setCodecs(codecs)
        .setWidth(width)
        .setHeight(height)
        .setFrameRate(fps)
        .build()

    /** 3840x2160 at 30 frames, in 16x16 blocks: what a mid-range phone chip is rated for. */
    private val uhd30 = 240L * 135 * 30

    private val main10 = CodecProfileLevel.HEVCProfileMain10
    private val main = CodecProfileLevel.HEVCProfileMain

    /** A MediaTek phone (vivo V2270A class): Main and Main 10 to level 5.1, 4K rated for 30 frames, and Google's software decoder. */
    private val phone = Device(
        listOf(
            codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51, main10 to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30),
            codec("c2.android.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2304, uhd30 / 2, hardware = false),
        ),
    )

    /** The vivo V2270A report: `hvc1.2.4.L153.90`, 3840x1604, 60 frames. */
    private val vivo = hevc("hvc1.2.4.L153.90", 3840, 1604, 60f)

    @Test
    fun theOldChoiceGaveThe4k60PictureToFfmpeg() {
        assertEquals("what the reports showed, before the frame rate is forgiven", Side.FFMPEG, choice(phone, vivo, lenient = false))
    }

    @Test
    fun aChipRatedForFewerFramesStillTakes4k10Bit() {
        assertEquals(Side.DEVICE, choice(phone, vivo))
        // The realme RMX3710 report: level 5.0, 3840x1616, on a chip that lists Main 10 only to 5.0.
        val realme = Device(listOf(codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel5), 4096, 2176, uhd30)))
        assertEquals(Side.DEVICE, choice(realme, hevc("hvc1.2.4.L150.90", 3840, 1616, 60f)))
        // A 4K file stamped level 5.1 at 60 frames on that 5.0 chip: the size needs 5.0 at 30.
        assertEquals(Side.DEVICE, choice(realme, hevc("hvc1.2.4.L153.90", 3840, 2160, 60f)))
    }

    @Test
    fun aPictureTheChipIsRatedForIsTheChipsAsBefore() {
        assertEquals(Side.DEVICE, choice(phone, hevc("hvc1.2.4.L150.90", 3840, 2160, 24f)))
        assertEquals(Side.DEVICE, choice(phone, hevc("hvc1.1.6.L120.90", 1920, 1080, 60f)))
    }

    @Test
    fun theMiTvsLevelStamped1080pStaysOnTheChip() {
        val tv = Device(
            listOf(codec("OMX.amlogic.hevc.decoder.awesome2", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel41), 4096, 2304, 245L * 136 * 60)),
        )
        assertEquals(Side.FFMPEG, choice(tv, hevc("hvc1.2.4.L153.90", 1920, 1080, 24f), lenient = false))
        assertEquals(Side.DEVICE, choice(tv, hevc("hvc1.2.4.L153.90", 1920, 1080, 24f)))
    }

    @Test
    fun whatTheChipTrulyCannotDoStaysWithFfmpeg() {
        // An 8-bit only chip and a 10-bit picture: the profile is never forgiven.
        val eightBit = Device(listOf(codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30)))
        assertEquals(Side.FFMPEG, choice(eightBit, vivo))
        // A chip whose largest picture is 1080p: the size is never forgiven.
        val fullHd = Device(listOf(codec("OMX.MTK.VIDEO.DECODER.HEVC", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel41), 1920, 1088, 120L * 68 * 60)))
        assertEquals(Side.FFMPEG, choice(fullHd, vivo))
        // No hardware decoder for HEVC at all, only Google's software one: FFmpeg's threads beat it.
        val softwareOnly = Device(listOf(codec("c2.android.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2304, uhd30 / 2, hardware = false)))
        assertEquals(Side.FFMPEG, choice(softwareOnly, vivo))
        // 8K is past any phone chip's rating, and no rate is forgiven there.
        assertEquals(Side.FFMPEG, choice(phone, hevc("hvc1.2.4.L183.90", 7680, 4320, 30f)))
    }

    /** Media3's renderer with the list it opens decoders from, in order, for [format]: the first is the one opened. */
    private class Opening(context: android.content.Context, private val selector: MediaCodecSelector) : MediaCodecVideoRenderer(context, selector) {
        fun order(format: Format): List<String> = getDecoderInfos(selector, format, false).map { it.name }
    }

    /** What the player builds: hardware decoders listed first ([HardwareFirstCodecSelector]). */
    private fun opened(device: Device, format: Format): String? = Opening(context, HardwareFirstCodecSelector(device)).order(format).firstOrNull()

    private fun hardwareAnswer(device: Device, format: Format): Int =
        RendererCapabilities.getHardwareAccelerationSupport(
            LevelLenientVideoRenderer(MediaCodecVideoRenderer(context, HardwareFirstCodecSelector(device))).capabilities.supportsFormat(format),
        )

    @Test
    fun aPictureLetThroughPastTheRatingOpensTheChip() {
        // A device that lists Google's software decoder first, rated below the picture as well.
        val softwareListedFirst = Device(
            listOf(
                codec("c2.android.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2304, uhd30 / 2, hardware = false),
                codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30),
            ),
        )
        assertEquals(Side.DEVICE, choice(softwareListedFirst, vivo))
        // Before: the software decoder answered first, past its own rating too, so FFmpeg got it.
        assertEquals(Side.FFMPEG, choice(softwareListedFirst, vivo, lenient = false))
        assertEquals("the chip said yes, so the chip opens", "c2.mtk.hevc.decoder", opened(softwareListedFirst, vivo))
        assertEquals("without the hardware first list Media3 opened the software one", "c2.android.hevc.decoder", Opening(context, softwareListedFirst).order(vivo).firstOrNull())
        assertEquals(RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED, hardwareAnswer(softwareListedFirst, vivo))
        assertEquals("c2.mtk.hevc.decoder", opened(phone, vivo))
    }

    @Test
    fun eightBit4k60OnAChipRatedFor30() {
        val uhd8 = hevc("hvc1.1.6.L153.90", 3840, 2160, 60f)
        // Only the chip: it takes the picture past its rating, as before HX71 for nothing else.
        val hardwareOnly = Device(listOf(codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30)))
        assertEquals(Side.DEVICE, choice(hardwareOnly, uhd8))
        assertEquals("c2.mtk.hevc.decoder", opened(hardwareOnly, uhd8))
        // A system software decoder rated for 60 there takes the real format, so Media3's answer
        // to the selector comes from it (in software) and the rate-free ask is never made. Media3
        // then orders the list it opens from by profile and level alone, which both take, so the
        // chip, listed first, is what opens: playback never lands on the slower software decoder.
        val fasterSoftware = Device(
            listOf(
                codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30),
                codec("c2.android.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel52), 4096, 2304, uhd30 * 3, hardware = false),
            ),
        )
        assertEquals(Side.DEVICE, choice(fasterSoftware, uhd8))
        assertEquals(Side.DEVICE, choice(fasterSoftware, uhd8, lenient = false))
        assertEquals(RendererCapabilities.HARDWARE_ACCELERATION_NOT_SUPPORTED, hardwareAnswer(fasterSoftware, uhd8))
        assertEquals("c2.mtk.hevc.decoder", opened(fasterSoftware, uhd8))
        // The same with the software decoder listed first by the device.
        val fasterSoftwareFirst = Device(fasterSoftware.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).reversed())
        assertEquals("c2.android.hevc.decoder", Opening(context, fasterSoftwareFirst).order(uhd8).firstOrNull())
        assertEquals("c2.mtk.hevc.decoder", opened(fasterSoftwareFirst, uhd8))
    }

    @Test
    fun theFitTheStutterReportCarriesMatchesTheChoice() {
        fun fitOn(device: Device, format: Format): CodecLevel.Fit {
            val hw = device.getDecoderInfos(format.sampleMimeType ?: "", false, false).filter { it.hardwareAccelerated }
            return CodecLevel.fit(format) { asked -> hw.any { it.isFormatSupported(context, asked) } }
        }
        assertEquals(CodecLevel.Fit.RATE, fitOn(phone, vivo))
        assertEquals(CodecLevel.Fit.RATED, fitOn(phone, hevc("hvc1.2.4.L150.90", 3840, 2160, 24f)))
        val tv = Device(listOf(codec("OMX.amlogic.hevc.decoder.awesome2", MimeTypes.VIDEO_H265, listOf(main10 to CodecProfileLevel.HEVCMainTierLevel41), 4096, 2304, 245L * 136 * 60)))
        assertEquals(CodecLevel.Fit.LEVEL, fitOn(tv, hevc("hvc1.2.4.L153.90", 1920, 1080, 24f)))
        val eightBit = Device(listOf(codec("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265, listOf(main to CodecProfileLevel.HEVCMainTierLevel51), 4096, 2176, uhd30)))
        assertEquals(CodecLevel.Fit.NONE, fitOn(eightBit, vivo))
    }

    // Merged in from DecoderGateTest (tests moved unchanged).
    // "Try the other decoder" against Media3's real track selection (PB2-01): two video renderers and
    // two sound renderers that both take the format, as the device's decoder and FFmpeg's do, in the
    // order the player builds them. The switch must move the track's selection to the other renderer,
    // both ways, for the picture and for the sound. The old way (the selector's disabled renderers)
    // is kept as a case too: it leaves the track with no renderer at all, which played as sound over
    // a black picture.

    /** A renderer that takes every format of its type, as both decoders answer for a common file. */
    private class Takes(private val type: Int, private val name: String) : RendererCapabilities {
        override fun getName() = name
        override fun getTrackType() = type
        override fun supportsFormat(format: Format) = RendererCapabilities.create(
            if (MimeTypes.getTrackType(format.sampleMimeType) == type) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_TYPE,
        )
        override fun supportsMixedMimeTypeAdaptation() = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED
    }

    private val gate = DecoderGate()

    /** The player's order: device video, FFmpeg video, device sound, FFmpeg sound. */
    private val gated: Array<RendererCapabilities> = arrayOf(
        GatedCapabilities(Takes(C.TRACK_TYPE_VIDEO, "MediaCodecVideoRenderer"), gate, ffmpeg = false),
        GatedCapabilities(Takes(C.TRACK_TYPE_VIDEO, "FfmpegVideoRenderer"), gate, ffmpeg = true),
        GatedCapabilities(Takes(C.TRACK_TYPE_AUDIO, "MediaCodecAudioRenderer"), gate, ffmpeg = false),
        GatedCapabilities(Takes(C.TRACK_TYPE_AUDIO, "FfmpegAudioRenderer"), gate, ffmpeg = true),
    )

    private val groups = TrackGroupArray(
        TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setWidth(1920).setHeight(1080).build()),
        TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2).setSampleRate(48_000).build()),
    )

    private fun select(capabilities: Array<RendererCapabilities>, selector: DefaultTrackSelector = DefaultTrackSelector(context)): TrackSelectorResult {
        selector.init({}, DefaultBandwidthMeter.getSingletonInstance(context))
        return selector.selectTracks(capabilities, groups, MediaSource.MediaPeriodId(Any()), Timeline.EMPTY)
    }

    /** The renderer index the track of [type] was selected on, or null when none took it. */
    private fun TrackSelectorResult.on(type: Int): Int? {
        val picked = (0 until length).filter { isRendererEnabled(it) && selections[it] != null && gated[it].trackType == type }
        return picked.singleOrNull()
    }

    @Test
    fun theFirstRendererTakesATieAsBefore() {
        val result = select(gated)
        assertEquals("device video", 0, result.on(C.TRACK_TYPE_VIDEO))
        assertEquals("device sound", 2, result.on(C.TRACK_TYPE_AUDIO))
    }

    @Test
    fun thePictureMovesToFfmpegAndBack() {
        gate.choose(C.TRACK_TYPE_VIDEO, toFfmpeg = true)
        val soft = select(gated)
        assertEquals("the picture is on FFmpeg's renderer", 1, soft.on(C.TRACK_TYPE_VIDEO))
        assertEquals("the sound stays where it was", 2, soft.on(C.TRACK_TYPE_AUDIO))
        gate.choose(C.TRACK_TYPE_VIDEO, toFfmpeg = false)
        assertEquals("back on the device's renderer", 0, select(gated).on(C.TRACK_TYPE_VIDEO))
    }

    @Test
    fun theSoundMovesToFfmpegAndBack() {
        gate.choose(C.TRACK_TYPE_AUDIO, toFfmpeg = true)
        val soft = select(gated)
        assertEquals("the sound is on FFmpeg's renderer", 3, soft.on(C.TRACK_TYPE_AUDIO))
        assertEquals("the picture stays where it was", 0, soft.on(C.TRACK_TYPE_VIDEO))
        gate.choose(C.TRACK_TYPE_AUDIO, toFfmpeg = false)
        assertEquals(2, select(gated).on(C.TRACK_TYPE_AUDIO))
    }

    @Test
    fun withFfmpegFirstTheSwitchGoesToTheDevice() {
        // Prefer software video: FFmpeg's renderer is ahead and takes the tie.
        val preferred = arrayOf(gated[1], gated[0], gated[2], gated[3])
        gate.choose(C.TRACK_TYPE_VIDEO, toFfmpeg = false)
        val result = DefaultTrackSelector(context).let { select(preferred, it) }
        val on = (0 until result.length).single { result.isRendererEnabled(it) && result.selections[it] != null && preferred[it].trackType == C.TRACK_TYPE_VIDEO }
        assertEquals("the device's renderer took the picture", "MediaCodecVideoRenderer", preferred[on].name)
    }

    @Test
    fun theSelectorsDisabledRendererLeavesTheTrackWithNoRenderer() {
        // Why the gate (PB2-01): Media3 maps the group to the first renderer that takes it, then
        // drops a disabled renderer's selection, so the picture plays on nothing.
        val plain: Array<RendererCapabilities> = arrayOf(
            Takes(C.TRACK_TYPE_VIDEO, "MediaCodecVideoRenderer"),
            Takes(C.TRACK_TYPE_VIDEO, "FfmpegVideoRenderer"),
            Takes(C.TRACK_TYPE_AUDIO, "MediaCodecAudioRenderer"),
            Takes(C.TRACK_TYPE_AUDIO, "FfmpegAudioRenderer"),
        )
        val selector = DefaultTrackSelector(context)
        selector.setParameters(selector.buildUponParameters().setRendererDisabled(0, true))
        val result = select(plain, selector)
        assertNull("no picture renderer", result.selections[1])
        assertNull(result.selections[0])
    }

    @Test
    fun applyReachesTheGateTheRenderersShare() {
        val factory = NextRenderersFactory(context)
        factory.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val built = factory.createRenderers(
            Handler(Looper.getMainLooper()),
            object : VideoRendererEventListener {},
            object : AudioRendererEventListener {},
            TextOutput { },
            MetadataOutput { },
        ).toList()
        val shared = DecoderGate()
        val wrapped = built.map {
            if (it.trackType == C.TRACK_TYPE_VIDEO || it.trackType == C.TRACK_TYPE_AUDIO) GatedRenderer(it, shared) else it
        }
        val video = wrapped.filterIsInstance<GatedRenderer>().filter { it.trackType == C.TRACK_TYPE_VIDEO }
        assertTrue("both video sides are gated", video.any { it.ffmpeg } && video.any { !it.ffmpeg })
        assertTrue("FFmpeg is still told apart behind the gate", wrapped.filterIsInstance<GatedRenderer>().any { DecoderSwitch.isFfmpeg(it) })
        assertTrue(DecoderSwitch.apply(wrapped, DecoderSwitch.Plan(C.TRACK_TYPE_VIDEO, toFfmpeg = true)))
        assertFalse("the device's picture side is off", video.single { !it.ffmpeg }.open())
        assertTrue(video.single { it.ffmpeg }.open())
        assertTrue("the sound is untouched", wrapped.filterIsInstance<GatedRenderer>().filter { it.trackType == C.TRACK_TYPE_AUDIO }.all { it.open() })
        assertFalse("a player without gated renderers is not switched", DecoderSwitch.apply(built, DecoderSwitch.Plan(C.TRACK_TYPE_VIDEO, toFfmpeg = true)))
    }

    // Merged in from DecoderPolicyTest (tests moved unchanged).
    // The decoder policy (RL5): a decoder name the ladder left out is never offered to Media3 again,
    // the sound's decoders are never touched, the queueing mode follows the path and the device list,
    // and decoder fallback stays on in every policy.

    private fun codec(name: String, mime: String, hardware: Boolean = true): MediaCodecInfo =
        MediaCodecInfo.newInstance(name, mime, mime, null, hardware, !hardware, hardware, false, false)

    /** A fake device codec list: two HEVC decoders, one AVC, one AAC. Counts the questions asked. */
    private class FakeSelector(private val list: Map<String, List<MediaCodecInfo>>) : MediaCodecSelector {
        var asked = 0
        override fun getDecoderInfos(mimeType: String, requiresSecureDecoder: Boolean, requiresTunnelingDecoder: Boolean): List<MediaCodecInfo> {
            asked++
            return list[mimeType].orEmpty()
        }
    }

    private val device = FakeSelector(
        mapOf(
            MimeTypes.VIDEO_H265 to listOf(codec("OMX.amlogic.hevc.decoder.awesome2", MimeTypes.VIDEO_H265), codec("c2.android.hevc.decoder", MimeTypes.VIDEO_H265, hardware = false)),
            MimeTypes.VIDEO_H264 to listOf(codec("OMX.amlogic.avc.decoder.awesome2", MimeTypes.VIDEO_H264)),
            MimeTypes.AUDIO_AAC to listOf(codec("OMX.amlogic.hevc.decoder.awesome2", MimeTypes.AUDIO_AAC)),
        ),
    )

    @Test
    fun anExcludedNameIsNeverOffered() {
        val selector = DecoderPolicy(excluded = setOf("omx.AMLOGIC.hevc.decoder.awesome2")).selector(device)
        val hevc = selector.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).map { it.name }
        assertEquals("the next listed decoder takes the picture", listOf("c2.android.hevc.decoder"), hevc)
        // Secure and tunneling asks go through the same filter.
        assertFalse(selector.getDecoderInfos(MimeTypes.VIDEO_H265, true, true).any { it.name.startsWith("OMX.amlogic.hevc") })
    }

    @Test
    fun theSoundAndOtherFormatsAreLeftAlone() {
        val selector = DecoderPolicy(excluded = setOf("OMX.amlogic.hevc.decoder.awesome2")).selector(device)
        assertEquals(1, selector.getDecoderInfos(MimeTypes.AUDIO_AAC, false, false).size)
        assertEquals(1, selector.getDecoderInfos(MimeTypes.VIDEO_H264, false, false).size)
    }

    @Test
    fun leavingEveryDecoderOutKeepsTheList() {
        val selector = DecoderPolicy(excluded = setOf("OMX.amlogic.avc.decoder.awesome2")).selector(device)
        assertEquals(
            "an exclusion alone never leaves a picture with no decoder",
            listOf("OMX.amlogic.avc.decoder.awesome2"),
            selector.getDecoderInfos(MimeTypes.VIDEO_H264, false, false).map { it.name },
        )
    }

    @Test
    fun noExclusionIsTheStockList() {
        assertSame(device, DecoderPolicy.Default.selector(device))
    }

    @Test
    fun queueingFollowsThePathThenTheList() {
        assertEquals(DecoderPolicy.Async.On, DecoderPolicy.of(RemedyPath(asyncFlipped = true), null, 28).async)
        assertEquals(DecoderPolicy.Async.On, DecoderPolicy.of(RemedyPath(), knownAsync = true, sdk = 28).async)
        assertEquals("Media3 already queues asynchronously from API 31", DecoderPolicy.Async.Default, DecoderPolicy.of(RemedyPath(), knownAsync = true, sdk = 33).async)
        assertEquals(DecoderPolicy.Async.Off, DecoderPolicy.of(RemedyPath(), knownAsync = false, sdk = 33).async)
        assertEquals(DecoderPolicy.Async.Default, DecoderPolicy.of(RemedyPath(), knownAsync = false, sdk = 28).async)
        assertEquals(DecoderPolicy.Async.Default, DecoderPolicy.of(RemedyPath(), null, 0).async)
    }

    @Test
    fun thePathCarriesOver() {
        val policy = DecoderPolicy.of(
            RemedyPath(software = true, excluded = setOf("c2.mtk.hevc.decoder"), tunnelingOff = true, audioSoftware = true),
            knownAsync = null,
            sdk = 30,
        )
        assertEquals(setOf("c2.mtk.hevc.decoder"), policy.excluded)
        assertTrue(policy.softwareVideo && policy.softwareAudio && policy.tunnelingOff)
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER, policy.extensionMode(preferSoftwareVideo = false))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, DecoderPolicy.Default.extensionMode(preferSoftwareVideo = false))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER, DecoderPolicy.Default.extensionMode(preferSoftwareVideo = true))
        val line = policy.describe()
        assertTrue(line, line.contains("fallback on") && line.contains("left out c2.mtk.hevc.decoder") && line.contains("tunneling off"))
    }

    /** The stutter report's "why this decoder" class: fixed words, no decoder name, kept whole by the report's check. */
    @Test
    fun theShortClassSaysThePathInFixedWords() {
        assertEquals("async_default+pic_hw+snd_hw+tun_auto+out_0", DecoderPolicy.Default.shortClass())
        val changed = DecoderPolicy(
            excluded = setOf("c2.mtk.hevc.decoder", "OMX.MS.HEVC.Decoder"),
            async = DecoderPolicy.Async.On,
            softwareVideo = true,
            tunnelingOff = true,
        )
        assertEquals("async_on+pic_sw+snd_hw+tun_off+out_2", changed.shortClass())
        assertFalse(changed.shortClass().contains("mtk"))
        for (async in DecoderPolicy.Async.entries) {
            for (sw in listOf(true, false)) {
                val text = DecoderPolicy(async = async, softwareVideo = sw, softwareAudio = !sw, excluded = (1..20).map { "d$it" }.toSet()).shortClass()
                assertEquals(text, com.tmplayer.data.StutterReport.policyOf(text))
            }
        }
    }

    @Test
    fun theFactoryTakesThePolicyAndKeepsFallbackOn() {
        // Every policy builds; the renderers then ask the policy's codec list, not the stock one.
        for (async in DecoderPolicy.Async.entries) {
            val factory = DecoderPolicy(excluded = setOf("x"), async = async).applyTo(NextRenderersFactory(RuntimeEnvironment.getApplication()))
            val renderers = factory.createRenderers(
                android.os.Handler(android.os.Looper.getMainLooper()),
                object : androidx.media3.exoplayer.video.VideoRendererEventListener {},
                object : androidx.media3.exoplayer.audio.AudioRendererEventListener {},
                { },
                { },
            )
            assertTrue(renderers.any { it is androidx.media3.exoplayer.video.MediaCodecVideoRenderer })
        }
        val fallback = DefaultRenderersFactory::class.java.getDeclaredField("enableDecoderFallback").apply { isAccessible = true }
        val factory = DecoderPolicy.Default.applyTo(DefaultRenderersFactory(RuntimeEnvironment.getApplication()))
        assertTrue("decoder fallback stays on", fallback.getBoolean(factory))
        val selector = DefaultRenderersFactory::class.java.getDeclaredField("mediaCodecSelector").apply { isAccessible = true }
        val excluding = DecoderPolicy(excluded = setOf("x")).applyTo(DefaultRenderersFactory(RuntimeEnvironment.getApplication()))
        assertTrue(selector.get(excluding) is ExcludingCodecSelector)
    }
}
