package com.tmplayer.player

import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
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

/** A Dolby Digital Plus 5.1 soundtrack, as it goes to a receiver untouched. */
@UnstableApi
internal val EAC3: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6).setSampleRate(48_000).build()

/** Plain PCM, what any decoder hands the output. */
@UnstableApi
internal val PCM: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
    .setChannelCount(2).setSampleRate(48_000).build()

/**
 * A fake sound output whose AudioTrack never starts: it takes [configure][AudioSink.configure],
 * then the first buffer throws [AudioSink.InitializationException] for the format it was configured
 * with, the way Media3's sink does when the device refuses the output. Every other call answers
 * the type's default.
 */
@UnstableApi
internal fun refusingSink(): AudioSink {
    var configured: Format? = null
    return Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
        when (method.name) {
            "configure" -> {
                configured = args?.firstOrNull() as? Format
                null
            }
            "handleBuffer" -> throw AudioSink.InitializationException(
                AudioTrack.STATE_UNINITIALIZED, 48_000, 0, 0, 0, configured ?: PCM, false, null,
            )
            "supportsFormat" -> true
            "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as AudioSink
}

/**
 * Plays [format] into the refusing sink and returns the player error that comes of it, built the
 * way Media3's audio renderer builds it from the sink's exception.
 */
@UnstableApi
internal fun refusedOutput(format: Format): ExoPlaybackException {
    val sink = refusingSink()
    sink.configure(format, 0, null)
    val refused = try {
        sink.handleBuffer(ByteBuffer.allocate(16), 0, 1)
        null
    } catch (e: AudioSink.InitializationException) {
        e
    }
    requireNotNull(refused) { "the fake sink always refuses" }
    return ExoPlaybackException.createForRenderer(
        refused, "MediaCodecAudioRenderer", 1, refused.format, C.FORMAT_HANDLED, refused.isRecoverable,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    )
}

/**
 * Audio passthrough off (A2): the output says no to Dolby and DTS and yes to PCM, through Media3's
 * own sink, so its renderer picks a decoder instead of passing the bitstream through. The fake
 * output takes everything, so any refusal seen here is the wrapper's.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PcmOnlyOutputProviderTest {

    /** An output that takes every format as it is, as a receiver that lists them all would. */
    private class TakesEverything : AudioOutputProvider {
        var released = false
        override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport =
            AudioOutputProvider.FormatSupport.Builder().setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY).build()
        override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.OutputConfig =
            throw UnsupportedOperationException("not opened in this test")
        override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput =
            throw UnsupportedOperationException("not opened in this test")
        override fun addListener(listener: AudioOutputProvider.Listener) = Unit
        override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
        override fun release() {
            released = true
        }
    }

    private val dts: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_DTS).setChannelCount(6).setSampleRate(48_000).build()
    private val ac3: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setChannelCount(6).setSampleRate(48_000).build()

    private fun support(provider: AudioOutputProvider, format: Format) =
        provider.getFormatSupport(AudioOutputProvider.FormatConfig.Builder(format).build()).supportLevel

    private val aac: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2).setSampleRate(48_000).build()
    private val trueHd: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_TRUEHD).setChannelCount(8).setSampleRate(48_000).build()

    @Test
    fun aDolbyOrDtsTrackNothingHereDecodesIsStillOfferedAsItIs() {
        // TrueHD on a stick with no decoder for it, the device's or FFmpeg's: refusing it would only be silence.
        val pcmOnly = PcmOnlyOutputProvider(TakesEverything()) { it.sampleMimeType != MimeTypes.AUDIO_TRUEHD }
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, support(pcmOnly, trueHd))
        assertEquals(AudioOutputProvider.FORMAT_UNSUPPORTED, support(pcmOnly, ac3))
        // A decoder check that throws refuses nothing.
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, support(PcmOnlyOutputProvider(TakesEverything()) { error("boom") }, ac3))
    }

    @Test
    fun aacAndOtherNonDolbyFormatsAreLeftToTheOutput() {
        val pcmOnly = PcmOnlyOutputProvider(TakesEverything()) { true }
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, support(pcmOnly, aac))
        assertFalse(AudioPolicy.dolbyOrDts(aac))
        assertTrue(AudioPolicy.dolbyOrDts(trueHd))
        assertFalse(AudioPolicy.dolbyOrDts(null))
    }

    @Test
    fun aTvsStoredOffIsNotFollowedOnAPhoneOrTablet() {
        assertTrue(AudioPolicy.passthroughAllowed(stored = false, television = false))
        assertFalse(AudioPolicy.passthroughAllowed(stored = false, television = true))
        assertTrue(AudioPolicy.passthroughAllowed(stored = true, television = true))
        assertTrue(AudioPolicy.passthroughAllowed(stored = true, television = false))
    }

    private fun tracks(vararg groups: Tracks.Group) = Tracks(com.google.common.collect.ImmutableList.copyOf(groups))

    private fun soundGroup(format: Format, supported: Boolean, selected: Boolean) = Tracks.Group(
        TrackGroup(format),
        false,
        intArrayOf(if (supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE),
        booleanArrayOf(selected),
    )

    private val joc: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC).setChannelCount(6).setSampleRate(48_000).build()
    private val dtsHd: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_DTS_HD).setChannelCount(8).setSampleRate(48_000).build()

    /** A device whose own decoders are [decoders], each type with the channels it takes. */
    private fun device(vararg decoders: Pair<String, Int>): (String) -> Int? = { type -> decoders.toMap()[type] }

    @Test
    fun atmosCountsAsDecodableOnAnEac3OnlyDeviceAsMediasRendererFallsBack() {
        val eac3Only = device(MimeTypes.AUDIO_E_AC3 to 8)
        assertTrue(AudioPolicy.deviceDecodes(joc, eac3Only))
        assertTrue(AudioPolicy.decodable(joc, eac3Only) { false })
    }

    @Test
    fun dtsHdCountsOnADtsOnlyDeviceAsMediasRendererPlaysItsCore() {
        val dtsOnly = device(MimeTypes.AUDIO_DTS to 8)
        assertTrue(AudioPolicy.deviceDecodes(dtsHd, dtsOnly))
        assertTrue(AudioPolicy.deviceDecodes(dts, dtsOnly))
        // An E-AC-3 decoder is no help for DTS-HD; FFmpeg's still makes it decodable.
        val eac3Only = device(MimeTypes.AUDIO_E_AC3 to 8)
        assertFalse(AudioPolicy.deviceDecodes(dtsHd, eac3Only))
        assertFalse(AudioPolicy.decodable(dtsHd, eac3Only) { false })
        assertTrue(AudioPolicy.decodable(dtsHd, eac3Only) { it == MimeTypes.AUDIO_DTS_HD })
    }

    @Test
    fun noDecoderTooFewChannelsAndAFailingLookupAllCountAsNot() {
        assertFalse(AudioPolicy.deviceDecodes(trueHd, device()))
        assertFalse(AudioPolicy.decodable(trueHd, device()) { false })
        // A stereo-only E-AC-3 decoder for a 5.1 track.
        assertFalse(AudioPolicy.deviceDecodes(EAC3, device(MimeTypes.AUDIO_E_AC3 to 2)))
        assertTrue(AudioPolicy.deviceDecodes(EAC3, device(MimeTypes.AUDIO_E_AC3 to 6)))
        assertFalse(AudioPolicy.deviceDecodes(EAC3) { error("query failed") })
        assertFalse(AudioPolicy.deviceDecodes(null, device(MimeTypes.AUDIO_E_AC3 to 8)))
        assertFalse(AudioPolicy.deviceDecodes(PCM.buildUpon().setSampleMimeType("video/avc").build(), device("video/avc" to 8)))
    }

    @Test
    fun theNoSoundLineIsSaidOncePerVideoAndNotOnAnotherEngine() {
        val silent = tracks(soundGroup(trueHd, supported = false, selected = false))
        val playing = tracks(soundGroup(ac3, supported = true, selected = true))
        val notice = SoundNotice()
        assertFalse("sound that plays does not use the line up", notice.shouldSay(playing, otherEngine = false))
        assertFalse("not on VLC", notice.shouldSay(silent, otherEngine = true))
        assertTrue(notice.shouldSay(silent, otherEngine = false))
        assertFalse("once per video", notice.shouldSay(silent, otherEngine = false))
        notice.newVideo()
        assertTrue(notice.shouldSay(silent, otherEngine = false))
    }

    @Test
    fun soundThatCannotPlayIsSaidAndSoundThatCanIsNot() {
        assertTrue(AudioPolicy.soundUnplayable(tracks(soundGroup(trueHd, supported = false, selected = false))))
        assertFalse(AudioPolicy.soundUnplayable(tracks(soundGroup(trueHd, supported = false, selected = false), soundGroup(ac3, supported = true, selected = true))))
        assertFalse(AudioPolicy.soundUnplayable(tracks(soundGroup(ac3, supported = true, selected = false))))
        // A video with no sound at all is not silent by fault.
        assertFalse(AudioPolicy.soundUnplayable(Tracks.EMPTY))
    }

    @Test
    fun bitstreamsAreRefusedAndPcmGoesThrough() {
        val inner = TakesEverything()
        val pcmOnly = PcmOnlyOutputProvider(inner) { true }
        for (format in listOf(EAC3, ac3, dts)) {
            assertEquals(format.sampleMimeType, AudioOutputProvider.FORMAT_UNSUPPORTED, support(pcmOnly, format))
            assertEquals(format.sampleMimeType, AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, support(inner, format))
        }
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, support(pcmOnly, PCM))
        // The rest is the output's own: released with it.
        pcmOnly.release()
        assertTrue(inner.released)
    }

    @Test
    fun passthroughAllowedKeepsTheOutputAsItIs() {
        val inner = TakesEverything()
        assertSame(inner, PcmOnlyOutputProvider.of(inner, passthroughOff = false))
        assertTrue(PcmOnlyOutputProvider.of(inner, passthroughOff = true) is PcmOnlyOutputProvider)
    }

    @Test
    fun mediaThreesSinkAsksTheOutputSoTheTrackIsDecodedInstead() {
        val context = RuntimeEnvironment.getApplication()
        val open = DefaultAudioSink.Builder(context).setAudioOutputProvider(TakesEverything()).build()
        val pcmOnly = DefaultAudioSink.Builder(context).setAudioOutputProvider(PcmOnlyOutputProvider(TakesEverything()) { true }).build()
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, open.getFormatSupport(EAC3))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, pcmOnly.getFormatSupport(EAC3))
        assertFalse(pcmOnly.supportsFormat(dts))
        assertTrue(pcmOnly.supportsFormat(PCM))
    }

    @Test
    fun theSettingAndTheLaddersHopBothBuildPcmOnly() {
        assertFalse(DecoderPolicy.Default.passthroughOff)
        assertSame(DecoderPolicy.Default, DecoderPolicy.Default.allowingPassthrough(true))
        assertTrue(DecoderPolicy.Default.allowingPassthrough(false).passthroughOff)
        val hopped = DecoderPolicy.of(RemedyPath(passthroughOff = true), knownAsync = null, sdk = 34)
        assertTrue(hopped.passthroughOff)
        assertTrue("the setting on never turns a hop back", hopped.allowingPassthrough(true).passthroughOff)
        assertTrue(hopped.describe().contains("passthrough off"))
        assertEquals("async_default+pic_hw+snd_hw+tun_auto+out_0", DecoderPolicy.Default.shortClass())
        assertEquals("async_default+pic_hw+snd_hw+tun_auto+out_0+pt_off", hopped.shortClass())
        assertEquals(hopped.shortClass(), com.tmplayer.data.StutterReport.policyOf(hopped.shortClass()))
    }

    // Merged in from RendererOrderTest (tests moved unchanged).
    // The renderer order the automatic software fallback stands on (C1): the device's decoder first and
    // the FFmpeg extension's right behind it, so a format the device has no decoder for, refuses or
    // fails to start with is taken by the extension with no setting ([DecoderSwitch] turns the failed
    // side off when a decoder breaks after the track was chosen), and with "Prefer software video"
    // the extension's video renderer is ahead of the device's. Same factory class PlayerActivity builds
    // on; its own overrides (sink, level-lenient wrapper) leave the order as Media3 gives it.
    //
    // What stays a device check: whether a given format really reaches the extension depends on the
    // device's codec list, which a JVM test has no real one of.

    private fun build(mode: Int): List<Renderer> {
        val context = RuntimeEnvironment.getApplication()
        val handler = Handler(Looper.getMainLooper())
        val factory = NextRenderersFactory(context)
        factory.setExtensionRendererMode(mode)
        factory.setEnableDecoderFallback(true)
        return factory.createRenderers(
            handler,
            object : VideoRendererEventListener {},
            object : AudioRendererEventListener {},
            TextOutput { },
            MetadataOutput { },
        ).toList()
    }

    private inline fun <reified T : Renderer> List<Renderer>.indexOfType(): Int = indexOfFirst { it is T }

    @Test
    fun deviceDecoderIsAheadOfTheExtensionByDefault() {
        val renderers = build(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val video = renderers.indexOfType<MediaCodecVideoRenderer>()
        val ffmpegVideo = renderers.indexOfType<FfmpegVideoRenderer>()
        val audio = renderers.indexOfType<MediaCodecAudioRenderer>()
        val ffmpegAudio = renderers.indexOfType<FfmpegAudioRenderer>()
        assertTrue("both video renderers are built", video >= 0 && ffmpegVideo >= 0)
        assertTrue("both audio renderers are built", audio >= 0 && ffmpegAudio >= 0)
        assertTrue("device video before FFmpeg video", video < ffmpegVideo)
        assertTrue("device audio before FFmpeg audio", audio < ffmpegAudio)
    }

    @Test
    fun preferSoftwareVideoPutsTheExtensionFirst() {
        val renderers = build(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        val video = renderers.indexOfType<MediaCodecVideoRenderer>()
        val ffmpegVideo = renderers.indexOfType<FfmpegVideoRenderer>()
        assertTrue("both video renderers are built", video >= 0 && ffmpegVideo >= 0)
        assertTrue("FFmpeg video before device video", ffmpegVideo < video)
    }

    @Test
    fun theExtensionIsAlwaysBuiltWhenNotTurnedOff() {
        for (mode in listOf(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
        )) {
            val renderers = build(mode)
            assertTrue(renderers.any { it is FfmpegVideoRenderer })
            assertTrue(renderers.any { it is FfmpegAudioRenderer })
        }
    }

    // Merged in from AudioPolicyTest (tests moved unchanged).
    // A Dolby Digital Plus 5.1 soundtrack, as it goes to a receiver untouched. */
    // @UnstableApi
    // internal val EAC3: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6).setSampleRate(48_000).build()
    //
    // /** Plain PCM, what any decoder hands the output. */
    // @UnstableApi
    // internal val PCM: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
    // .setChannelCount(2).setSampleRate(48_000).build()
    //
    // /**
    // A fake sound output whose AudioTrack never starts: it takes [configure][AudioSink.configure],
    // then the first buffer throws [AudioSink.InitializationException] for the format it was configured
    // with, the way Media3's sink does when the device refuses the output. Every other call answers
    // the type's default.
    // /
    // @UnstableApi
    // internal fun refusingSink(): AudioSink {
    // var configured: Format? = null
    // return Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
    // when (method.name) {
    // "configure" -> {
    // configured = args?.firstOrNull() as? Format
    // null
    // }
    // "handleBuffer" -> throw AudioSink.InitializationException(
    // AudioTrack.STATE_UNINITIALIZED, 48_000, 0, 0, 0, configured ?: PCM, false, null,
    // )
    // "supportsFormat" -> true
    // "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    // else -> when (method.returnType) {
    // java.lang.Boolean.TYPE -> false
    // java.lang.Integer.TYPE -> 0
    // java.lang.Long.TYPE -> 0L
    // java.lang.Float.TYPE -> 0f
    // else -> null
    // }
    // }
    // } as AudioSink
    // }
    //
    // /**
    // Plays [format] into the refusing sink and returns the player error that comes of it, built the
    // way Media3's audio renderer builds it from the sink's exception.
    // /
    // @UnstableApi
    // internal fun refusedOutput(format: Format): ExoPlaybackException {
    // val sink = refusingSink()
    // sink.configure(format, 0, null)
    // val refused = try {
    // sink.handleBuffer(ByteBuffer.allocate(16), 0, 1)
    // null
    // } catch (e: AudioSink.InitializationException) {
    // e
    // }
    // requireNotNull(refused) { "the fake sink always refuses" }
    // return ExoPlaybackException.createForRenderer(
    // refused, "MediaCodecAudioRenderer", 1, refused.format, C.FORMAT_HANDLED, refused.isRecoverable,
    // PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    // )
    // }
    //
    // /**
    // The sound's ladder (RL8): an output that refuses a bitstream teaches the class to start in PCM,
    // one that refuses PCM teaches nothing, and the app's decoder first moves only the sound.

    @Test
    fun aRefusedBitstreamTeachesPcm() {
        val error = refusedOutput(EAC3)
        assertEquals(MimeTypes.AUDIO_E_AC3, AudioPolicy.refusedFormat(error)?.sampleMimeType)
        assertTrue(AudioPolicy.bitstream(AudioPolicy.refusedFormat(error)))
        assertTrue(AudioPolicy.teachesSoftware(error, takes = true))
        assertTrue(AudioPolicy.softwareHelps(error, takes = true))
        assertFalse("without FFmpeg for the format nothing is learned", AudioPolicy.teachesSoftware(error, takes = false))
    }

    @Test
    fun aRefusedPcmOutputTeachesNothing() {
        val error = refusedOutput(PCM)
        assertFalse(AudioPolicy.bitstream(AudioPolicy.refusedFormat(error)))
        assertFalse(AudioPolicy.teachesSoftware(error, takes = true))
        assertFalse("FFmpeg's PCM would be refused the same", AudioPolicy.softwareHelps(error, takes = true))
    }

    @Test
    fun otherFailuresAreNotTheOutputs() {
        val decoding = ExoPlaybackException.createForRenderer(
            IllegalStateException("fake codec"), "MediaCodecAudioRenderer", 1, EAC3, C.FORMAT_HANDLED, false,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        assertNull(AudioPolicy.refusedFormat(decoding))
        assertFalse(AudioPolicy.teachesSoftware(decoding, takes = true))
        assertTrue("a failing decoder still may go to FFmpeg's", AudioPolicy.softwareHelps(decoding, takes = true))
        assertFalse(AudioPolicy.bitstream(null))
        assertFalse(AudioPolicy.softwareTakes("video/hevc"))
        assertFalse(AudioPolicy.softwareTakes(null))
    }

    @Test
    fun rendererModes() {
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER, AudioPolicy.rendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, softwareFirst = true))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, AudioPolicy.rendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER, softwareFirst = false))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, AudioPolicy.rendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, softwareFirst = false))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF, AudioPolicy.rendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF, softwareFirst = true))
    }

    /** The factory as the player builds it: only the sound's renderers take [AudioPolicy.rendererMode]. */
    private fun renderers(softwareAudio: Boolean): List<Renderer> {
        val factory = object : NextRenderersFactory(RuntimeEnvironment.getApplication()) {
            override fun buildAudioRenderers(
                context: android.content.Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) = super.buildAudioRenderers(
                context, AudioPolicy.rendererMode(extensionRendererMode, softwareAudio), mediaCodecSelector,
                enableDecoderFallback, audioSink, eventHandler, eventListener, out,
            )
        }
        factory.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        return factory.createRenderers(
            Handler(Looper.getMainLooper()),
            object : androidx.media3.exoplayer.video.VideoRendererEventListener {},
            object : AudioRendererEventListener {},
            { },
            { },
        ).toList()
    }

    @Test
    fun theSoundGoesToFfmpegFirstAndThePictureStays() {
        val pcm = renderers(softwareAudio = true)
        assertTrue("FFmpeg's sound first", pcm.indexOfFirst { it is FfmpegAudioRenderer } < pcm.indexOfFirst { it is MediaCodecAudioRenderer })
        assertTrue("the device's picture first", pcm.indexOfFirst { it is MediaCodecVideoRenderer } < pcm.indexOfFirst { it is FfmpegVideoRenderer })
        val stock = renderers(softwareAudio = false)
        assertTrue(stock.indexOfFirst { it is MediaCodecAudioRenderer } < stock.indexOfFirst { it is FfmpegAudioRenderer })
    }

    /** WP-24: the rule behind "Not applied": only a bitstream opened on the output is beyond Volume boost and Night mode. */
    @Test
    fun volumeBoostAndNightModeReachPcmAndNotABitstream() {
        for (pcm in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT)) {
            assertFalse("PCM $pcm is shaped", AudioPolicy.bitstreamEncoding(pcm))
            assertTrue(AudioPolicy.boostReaches(AudioPolicy.bitstreamEncoding(pcm)))
        }
        for (bits in listOf(C.ENCODING_AC3, C.ENCODING_E_AC3, C.ENCODING_E_AC3_JOC, C.ENCODING_DTS, C.ENCODING_DTS_HD, C.ENCODING_DOLBY_TRUEHD)) {
            assertTrue("bitstream $bits goes to the speakers untouched", AudioPolicy.bitstreamEncoding(bits))
            assertFalse(AudioPolicy.boostReaches(AudioPolicy.bitstreamEncoding(bits)))
        }
        // An output that did not say what it opened with is not called a bitstream.
        assertFalse(AudioPolicy.bitstreamEncoding(C.ENCODING_INVALID))
    }

    @Test
    fun theDetailLinesSayNotAppliedOnlyForABoostThatIsOnAndBypassed() {
        val line = { on: Boolean, bypassed: Boolean -> soundDetail(on, "On", bypassed, "Not applied", "Off") }
        assertEquals("Off", line(false, false))
        assertEquals("Off", line(false, true))
        assertEquals("On", line(true, false))
        assertEquals("Not applied", line(true, true))
    }
}
