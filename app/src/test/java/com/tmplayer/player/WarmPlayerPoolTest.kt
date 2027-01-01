package com.tmplayer.player

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.Accounts
import com.tmplayer.data.LowEndProbe
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Profile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class WarmPlayerPoolTest {

    private lateinit var app: Application
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempDir = Files.createTempDirectory("warm-pool-test").toFile()
        WarmPlayerPool.releaseAll()
        resetLowEndProbeCache()
        configureDeviceMemory(memoryClassMb = 256, lowRam = false, totalGb = 4L)
    }

    @After
    fun tearDown() {
        WarmPlayerPool.releaseAll()
        resetLowEndProbeCache()
        tempDir.deleteRecursively()
    }

    private fun resetLowEndProbeCache() {
        for (fieldName in listOf("answer", "tight")) {
            val field = LowEndProbe::class.java.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(LowEndProbe, null)
        }
    }

    private fun configureDeviceMemory(memoryClassMb: Int, lowRam: Boolean, totalGb: Long) {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadow = shadowOf(am)
        shadow.setMemoryClass(memoryClassMb)
        shadow.setIsLowRamDevice(lowRam)
        val info = ActivityManager.MemoryInfo().apply {
            totalMem = totalGb * 1024L * 1024L * 1024L
            availMem = totalMem / 2
            lowMemory = lowRam
        }
        shadow.setMemoryInfo(info)
        resetLowEndProbeCache()
    }

    private class FakeExoState {
        var released = false
        var stopCount = 0
        var releaseCount = 0
        var clearMediaItemsCount = 0
        var clearVideoSurfaceCount = 0
        var playWhenReady = true
        var setVideoEffectsCount = 0
        var preloadConfig: ExoPlayer.PreloadConfiguration = ExoPlayer.PreloadConfiguration.DEFAULT
        val listeners = LinkedHashSet<Player.Listener>()
        val analyticsListeners = LinkedHashSet<AnalyticsListener>()

        private fun verifyMainThread() {
            check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                "ExoPlayer called off main thread: ${Thread.currentThread().name}"
            }
        }

        val player: ExoPlayer = Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java),
        ) { _, method, args ->
            when (method.name) {
                "isReleased" -> released
                "stop" -> {
                    verifyMainThread()
                    stopCount++
                    Unit
                }
                "release" -> {
                    verifyMainThread()
                    released = true
                    releaseCount++
                    Unit
                }
                "clearMediaItems" -> {
                    verifyMainThread()
                    clearMediaItemsCount++
                    Unit
                }
                "clearVideoSurface" -> {
                    verifyMainThread()
                    clearVideoSurfaceCount++
                    Unit
                }
                "setPlayWhenReady" -> {
                    verifyMainThread()
                    playWhenReady = args[0] as Boolean
                    Unit
                }
                "getPlayWhenReady" -> playWhenReady
                "setVideoEffects" -> {
                    verifyMainThread()
                    setVideoEffectsCount++
                    Unit
                }
                "setPreloadConfiguration" -> {
                    verifyMainThread()
                    preloadConfig = args[0] as ExoPlayer.PreloadConfiguration
                    Unit
                }
                "getPreloadConfiguration" -> preloadConfig
                "addListener" -> {
                    verifyMainThread()
                    listeners += args[0] as Player.Listener
                    Unit
                }
                "removeListener" -> {
                    verifyMainThread()
                    listeners -= args[0] as Player.Listener
                    Unit
                }
                "addAnalyticsListener" -> {
                    verifyMainThread()
                    analyticsListeners += args[0] as AnalyticsListener
                    Unit
                }
                "removeAnalyticsListener" -> {
                    verifyMainThread()
                    analyticsListeners -= args[0] as AnalyticsListener
                    Unit
                }
                "equals" -> args?.getOrNull(0) === this
                "hashCode" -> System.identityHashCode(this)
                "toString" -> "FakeExoPlayer"
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as ExoPlayer
    }

    private val clientTokenA = Any()

    private fun testSpec(preferSoftware: Boolean = false, codecPrewarmCapable: Boolean = false): WarmPlayerPool.Spec =
        WarmPlayerPool.Spec(
            clientToken = clientTokenA,
            policy = DecoderPolicy.Default,
            preferSoftwareVideo = preferSoftware,
            pictureTone = ToneMapChoice.Auto,
            pictureRange = RangeChoice.Auto,
            downmixWanted = false,
            trackSpeed = false,
            codecPrewarmCapable = codecPrewarmCapable,
        )

    private fun testHost(): WarmPlayerPool.Host = object : WarmPlayerPool.Host {
        override fun subtitleDelayUs(): Long = 0L
        override fun durationHintUs(): Long = C.TIME_UNSET
        override fun onLeftPiece(uri: Uri) = Unit
        override fun onCodecOutputFacts(facts: Map<String, String>) = Unit
        override val transferListener: TransferListener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }
    }

    private fun makeEntry(spec: WarmPlayerPool.Spec): Pair<WarmPlayerPool.Entry, FakeExoState> {
        val state = FakeExoState()
        val binding = WarmPlayerPool.Binding()
        val loadControl = AheadFirstLoadControl(
            delegate = DefaultLoadControl.Builder().build(),
            playbackUs = 1_000_000L,
            rebufferUs = 4_000_000L,
            ceilingBytes = 32L * 1024 * 1024,
            initialPlaybackUs = 250_000L,
        )
        val mediaSourceFactory = Proxy.newProxyInstance(
            MediaSource.Factory::class.java.classLoader,
            arrayOf(MediaSource.Factory::class.java),
        ) { _, _, _ -> null } as MediaSource.Factory
        val preloadRenderersFactory = RenderersFactory { _, _, _, _, _ -> emptyArray() }
        val entry = WarmPlayerPool.Entry(
            player = state.player,
            spec = spec,
            binding = binding,
            trackSelector = DefaultTrackSelector(app),
            loadGate = loadControl,
            decoderGate = DecoderGate(),
            mediaSourceFactory = mediaSourceFactory,
            preloadRenderersFactory = preloadRenderersFactory,
            looperToken = WarmPlayerPool.newLooperToken(),
        )
        return entry to state
    }

    private fun mediaItemWithDims(width: Int, height: Int, fileId: Int = 101): MediaItem = MediaItem(
        chatId = 1L,
        messageId = 2L,
        fileId = fileId,
        title = "Episode",
        sizeBytes = 100_000_000L,
        durationSec = 1400,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = "S01E02.mkv",
        width = width,
        height = height,
    )

    @Test
    fun memoryTiersAndNextEpisodeCodecPrewarmPolicyMatrix() {
        // <= 1 GB / low-RAM / low-end TV stick: immediate teardown on stop/exit, never pool, never prewarm codec.
        val stick1Gb = WarmPlayerPool.decidePolicy(
            lowRamDevice = false,
            memoryClassMb = 128,
            lowEnd = false,
            nextWidth = 1920,
            nextHeight = 1080,
        )
        assertTrue(stick1Gb.immediateReleaseOnStop)
        assertFalse(stick1Gb.poolPlayer)
        assertFalse(stick1Gb.codecPrewarm)
        assertEquals(C.TIME_UNSET, stick1Gb.targetPreloadDurationUs)

        val lowRamFlag = WarmPlayerPool.decidePolicy(
            lowRamDevice = true,
            memoryClassMb = 256,
            lowEnd = false,
            nextWidth = 1920,
            nextHeight = 1080,
        )
        assertTrue(lowRamFlag.immediateReleaseOnStop)
        assertFalse(lowRamFlag.poolPlayer)
        assertFalse(lowRamFlag.codecPrewarm)

        val lowEndProbe = WarmPlayerPool.decidePolicy(
            lowRamDevice = false,
            memoryClassMb = 256,
            lowEnd = true,
            nextWidth = 1920,
            nextHeight = 1080,
        )
        assertTrue(lowEndProbe.immediateReleaseOnStop)
        assertFalse(lowEndProbe.poolPlayer)
        assertFalse(lowEndProbe.codecPrewarm)

        // 192 MB boundary (<= 2 GB RAM): does not pool, does not prewarm codec.
        val boundary192 = WarmPlayerPool.decidePolicy(
            lowRamDevice = false,
            memoryClassMb = 192,
            lowEnd = false,
            nextWidth = 1920,
            nextHeight = 1080,
        )
        assertFalse(boundary192.immediateReleaseOnStop)
        assertFalse(boundary192.poolPlayer)
        assertFalse(boundary192.codecPrewarm)

        // 256 MB (3-4 GB RAM): pools player (> 192), but demuxer-only preload (no second hardware MediaCodec!).
        val mid256 = WarmPlayerPool.decidePolicy(
            lowRamDevice = false,
            memoryClassMb = 256,
            lowEnd = false,
            nextWidth = 1920,
            nextHeight = 1080,
        )
        assertFalse(mid256.immediateReleaseOnStop)
        assertTrue(mid256.poolPlayer)
        assertFalse(mid256.codecPrewarm)
        assertTrue(mid256.demuxerPreloadOnly)
        assertEquals(C.TIME_UNSET, mid256.targetPreloadDurationUs)

        // > 256 MB (> 4 GB RAM) + known <= 1080p (including 1088 macroblock height & portrait 1080x1920): 5 s codec prewarm ON!
        for ((w, h) in listOf(1920 to 1080, 1920 to 1088, 1080 to 1920, 1280 to 720)) {
            val high1080 = WarmPlayerPool.decidePolicy(
                lowRamDevice = false,
                memoryClassMb = 384,
                lowEnd = false,
                nextWidth = w,
                nextHeight = h,
            )
            assertTrue("expected poolPlayer for ${w}x$h", high1080.poolPlayer)
            assertTrue("expected codecPrewarm for ${w}x$h", high1080.codecPrewarm)
            assertFalse("expected full codec prewarm, not demuxer-only for ${w}x$h", high1080.demuxerPreloadOnly)
            assertEquals(WarmPlayerPool.PRELOAD_DURATION_US, high1080.targetPreloadDurationUs)
        }

        // > 256 MB (> 4 GB RAM) + 4K / > 1080p or unknown (0x0) dimensions: demuxer preload ONLY, NO second hardware MediaCodec!
        for ((w, h) in listOf(3840 to 2160, 3840 to 1606, 2560 to 1440, 1920 to 1200, 0 to 0, 1920 to 0, 0 to 1080, -1 to -1)) {
            val blocked = WarmPlayerPool.decidePolicy(
                lowRamDevice = false,
                memoryClassMb = 512,
                lowEnd = false,
                nextWidth = w,
                nextHeight = h,
                hasNextEpisode = true,
            )
            assertTrue("expected poolPlayer for ${w}x$h", blocked.poolPlayer)
            assertFalse("codecPrewarm must be off for ${w}x$h", blocked.codecPrewarm)
            assertTrue("demuxerPreloadOnly must be true for ${w}x$h", blocked.demuxerPreloadOnly)
            assertEquals(C.TIME_UNSET, blocked.targetPreloadDurationUs)
        }
    }

    @Test
    fun warmPoolRetainsAndCleanlyResetsPlayerOnDevicesOver192Mb() {
        configureDeviceMemory(memoryClassMb = 256, lowRam = false, totalGb = 4L)
        val spec = testSpec()
        var createdCount = 0
        var lastState: FakeExoState? = null
        val listener1 = object : Player.Listener {}
        val analytics1 = object : AnalyticsListener {}

        val prewarmed = WarmPlayerPool.prewarmIfIdle(app, spec) {
            createdCount++
            makeEntry(spec).also { lastState = it.second }.first
        }
        assertTrue(prewarmed)
        assertTrue(WarmPlayerPool.hasWarmPlayer)
        assertEquals(1, createdCount)

        val host1 = testHost()
        val acquired1 = WarmPlayerPool.acquire(app, spec, host1, listener1, analytics1) {
            createdCount++
            makeEntry(spec).first
        }
        assertEquals(1, createdCount)
        assertFalse(WarmPlayerPool.hasWarmPlayer)
        assertSame(host1, acquired1.binding.host)
        val state1 = lastState!!
        assertTrue(listener1 in state1.listeners)
        assertTrue(analytics1 in state1.analyticsListeners)

        // Return to pool: media items, surface, preload config, listeners, and host binding must all clear without release().
        WarmPlayerPool.returnOrRelease(app, acquired1, reusable = true)
        assertTrue(WarmPlayerPool.hasWarmPlayer)
        assertFalse(state1.released)
        assertEquals(0, state1.releaseCount)
        assertTrue(state1.stopCount >= 2) // once on prewarm, once on return
        assertTrue(state1.clearMediaItemsCount >= 2)
        assertTrue(state1.clearVideoSurfaceCount >= 2)
        // Never touched: even an empty list turns the effects pipeline on for good, and HDR10 with it.
        assertEquals(0, state1.setVideoEffectsCount)
        assertEquals(ExoPlayer.PreloadConfiguration.DEFAULT, state1.preloadConfig)
        assertFalse(state1.playWhenReady)
        assertTrue(state1.listeners.isEmpty())
        assertTrue(state1.analyticsListeners.isEmpty())
        assertNull("returning to pool must detach Activity host to avoid leaks", acquired1.binding.host)

        // Second video open with matching Spec reuses the exact same ExoPlayer instance!
        val listener2 = object : Player.Listener {}
        val analytics2 = object : AnalyticsListener {}
        val host2 = testHost()
        val acquired2 = WarmPlayerPool.acquire(app, spec, host2, listener2, analytics2) {
            createdCount++
            makeEntry(spec).first
        }
        assertSame(acquired1.player, acquired2.player)
        assertEquals(1, createdCount)
        assertSame(host2, acquired2.binding.host)
        assertEquals(setOf(listener2), state1.listeners)
        assertEquals(setOf(analytics2), state1.analyticsListeners)

        // Spec change (e.g. software video toggled) releases the old pooled player and builds a new one.
        WarmPlayerPool.returnOrRelease(app, acquired2, reusable = true)
        val swSpec = testSpec(preferSoftware = true)
        val acquired3 = WarmPlayerPool.acquire(app, swSpec, host2, listener2, analytics2) {
            createdCount++
            makeEntry(swSpec).first
        }
        assertTrue("mismatching pooled player must be released", state1.released)
        assertNotSame(acquired1.player, acquired3.player)
        assertEquals(2, createdCount)
        WarmPlayerPool.returnOrRelease(app, acquired3, reusable = false)
    }

    @Test
    fun trimMemoryRunningLowAndAboveImmediatelyReleasesPooledPlayer() {
        configureDeviceMemory(memoryClassMb = 384, lowRam = false, totalGb = 6L)
        val spec = testSpec()
        lateinit var state: FakeExoState
        WarmPlayerPool.prewarmIfIdle(app, spec) {
            makeEntry(spec).also { state = it.second }.first
        }
        assertTrue(WarmPlayerPool.hasWarmPlayer)

        // Moderate trim (< RUNNING_LOW) leaves warm player intact.
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
        assertTrue(WarmPlayerPool.hasWarmPlayer)
        assertFalse(state.released)

        // TRIM_MEMORY_RUNNING_LOW immediately releases the pooled player.
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertFalse(WarmPlayerPool.hasWarmPlayer)
        assertTrue(state.released)
        assertEquals(1, state.releaseCount)
    }

    @Test
    fun profileSwitchImmediatelyWipesPooledPlayer() {
        configureDeviceMemory(memoryClassMb = 384, lowRam = false, totalGb = 6L)
        val accountsDir = File(tempDir, "accounts").apply { mkdirs() }
        val book = Accounts.book ?: Accounts.open(accountsDir)
        val spec = testSpec()
        lateinit var state: FakeExoState
        WarmPlayerPool.prewarmIfIdle(app, spec) {
            makeEntry(spec).also { state = it.second }.first
        }
        assertTrue(WarmPlayerPool.hasWarmPlayer)
        assertFalse(state.released)

        val nextFolder = "prof-${System.nanoTime()}"
        val nextId = "id-$nextFolder"
        val previousId = book.active.id
        try {
            book.update { current ->
                current.copy(
                    profiles = current.profiles + Profile(id = nextId, folder = nextFolder),
                    activeId = nextId,
                )
            }
            assertFalse("profile switch must wipe WarmPlayerPool", WarmPlayerPool.hasWarmPlayer)
            assertTrue("pooled ExoPlayer must be released on profile switch", state.released)
        } finally {
            book.update { current ->
                current.copy(
                    profiles = current.profiles.filterNot { it.id == nextId },
                    activeId = previousId,
                )
            }
        }
    }

    @Test
    fun lowRamStickNeverPoolsAndReleasesImmediately() {
        configureDeviceMemory(memoryClassMb = 128, lowRam = true, totalGb = 1L)
        assertTrue(WarmPlayerPool.shouldReleaseOnStop(app))
        assertFalse(WarmPlayerPool.canPool(app))

        val spec = testSpec()
        assertFalse(
            "low-RAM stick must never pre-warm",
            WarmPlayerPool.prewarmIfIdle(app, spec) { makeEntry(spec).first },
        )

        lateinit var state: FakeExoState
        val entry = WarmPlayerPool.acquire(
            app,
            spec,
            testHost(),
            object : Player.Listener {},
            object : AnalyticsListener {},
        ) {
            makeEntry(spec).also { state = it.second }.first
        }
        WarmPlayerPool.returnOrRelease(app, entry, reusable = true)
        assertFalse("low-RAM stick must never retain player in pool", WarmPlayerPool.hasWarmPlayer)
        assertTrue("low-RAM stick must release ExoPlayer and codecs immediately", state.released)
        assertEquals(1, state.releaseCount)
    }

    @Test
    fun nextEpisodePreloadConfigEnables5sOnlyOnOver256MbAndKnown1080p() {
        val specHigh = testSpec(codecPrewarmCapable = true)
        val (entry, state) = makeEntry(specHigh)

        // > 256 MB (512 MB) + 1920x1080 next episode: 5 s PreloadConfiguration + codecPrewarmActive = true.
        configureDeviceMemory(memoryClassMb = 512, lowRam = false, totalGb = 8L)
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(1920, 1080),
            preloadMediaSource = true,
        )
        assertEquals(WarmPlayerPool.PRELOAD_DURATION_US, state.preloadConfig.targetPreloadDurationUs)
        assertTrue(entry.binding.codecPrewarmActive)

        // > 256 MB (512 MB) + 4K (3840x2160) next episode: resets PreloadConfiguration to DEFAULT (no second MediaCodec).
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(3840, 2160),
            preloadMediaSource = true,
        )
        assertEquals(C.TIME_UNSET, state.preloadConfig.targetPreloadDurationUs)
        assertFalse(entry.binding.codecPrewarmActive)

        // > 256 MB (512 MB) + unknown dimensions (0x0): stays DEFAULT.
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(0, 0),
            preloadMediaSource = true,
        )
        assertEquals(C.TIME_UNSET, state.preloadConfig.targetPreloadDurationUs)
        assertFalse(entry.binding.codecPrewarmActive)

        // <= 256 MB (256 MB) + 1920x1080 next episode: stays DEFAULT (<= 4 GB RAM).
        configureDeviceMemory(memoryClassMb = 256, lowRam = false, totalGb = 4L)
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(1920, 1080),
            preloadMediaSource = true,
        )
        assertEquals(C.TIME_UNSET, state.preloadConfig.targetPreloadDurationUs)
        assertFalse(entry.binding.codecPrewarmActive)
    }

    @Test
    fun offMainThreadProfileSwitchDispatchesExoPlayerReleaseToMainLooper() {
        configureDeviceMemory(memoryClassMb = 384, lowRam = false, totalGb = 6L)
        val accountsDir = File(tempDir, "accounts-bg").apply { mkdirs() }
        val book = Accounts.book ?: Accounts.open(accountsDir)
        val spec = testSpec()
        lateinit var state: FakeExoState
        WarmPlayerPool.prewarmIfIdle(app, spec) {
            makeEntry(spec).also { state = it.second }.first
        }
        assertTrue(WarmPlayerPool.hasWarmPlayer)

        val nextFolder = "prof-bg-${System.nanoTime()}"
        val nextId = "id-$nextFolder"
        val previousId = book.active.id
        var emptyImmediatelyOnBgThread = false
        try {
            val bg = Thread {
                book.update { current ->
                    current.copy(
                        profiles = current.profiles + Profile(id = nextId, folder = nextFolder),
                        activeId = nextId,
                    )
                }
                emptyImmediatelyOnBgThread = !WarmPlayerPool.hasWarmPlayer
            }
            bg.start()
            bg.join(5_000)
            assertTrue("pool reference must clear synchronously on background switch", emptyImmediatelyOnBgThread)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue("ExoPlayer release must execute on main looper without throwing", state.released)
            assertEquals(1, state.releaseCount)
        } finally {
            book.update { current ->
                current.copy(
                    profiles = current.profiles.filterNot { it.id == nextId },
                    activeId = previousId,
                )
            }
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun nonHandoverReturnAndPreloadUpgradeCleanUpPreloadSlotAndLooperRefcount() {
        configureDeviceMemory(memoryClassMb = 512, lowRam = false, totalGb = 8L)
        val spec = testSpec(codecPrewarmCapable = true)
        val realMediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(app)
        val state = FakeExoState()
        val entry = WarmPlayerPool.Entry(
            player = state.player,
            spec = spec,
            binding = WarmPlayerPool.Binding(),
            trackSelector = DefaultTrackSelector(app),
            loadGate = AheadFirstLoadControl(
                delegate = DefaultLoadControl.Builder().build(),
                playbackUs = 1_000_000L,
                rebufferUs = 4_000_000L,
                ceilingBytes = 32L * 1024 * 1024,
                initialPlaybackUs = 250_000L,
            ),
            decoderGate = DecoderGate(),
            mediaSourceFactory = realMediaSourceFactory,
            preloadRenderersFactory = RenderersFactory { _, _, _, _, _ -> emptyArray() },
            looperToken = WarmPlayerPool.newLooperToken(),
        )
        val localFile = File(tempDir, "ep2.mkv").apply { writeBytes(ByteArray(16)) }
        val localUri = Uri.fromFile(localFile)

        // Start with unknown dimensions (demuxer-only preload: statusHolder == false).
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(0, 0),
            localUri = localUri,
            preloadMediaSource = true,
        )
        val refField = androidx.media3.exoplayer.PlaybackLooperProvider::class.java.getDeclaredField("referenceCount").apply {
            isAccessible = true
        }
        val slotField = WarmPlayerPool::class.java.getDeclaredField("preloadSlot").apply {
            isAccessible = true
        }
        assertEquals(1, refField.getInt(entry.looperToken.provider))
        val slotBefore = slotField.get(WarmPlayerPool)!!
        val holderField = slotBefore.javaClass.getDeclaredField("statusHolder").apply { isAccessible = true }
        assertFalse((holderField.get(slotBefore) as java.util.concurrent.atomic.AtomicBoolean).get())

        // Same URI updated once 1080p dimensions arrive: statusHolder flips to true in place!
        WarmPlayerPool.updateNextEpisodePreload(
            context = app,
            entry = entry,
            next = mediaItemWithDims(1920, 1080),
            localUri = localUri,
            preloadMediaSource = true,
        )
        assertTrue((holderField.get(slotBefore) as java.util.concurrent.atomic.AtomicBoolean).get())

        // Non-handover return (user exited PlayerActivity) clears preloadSlot and drops PlaybackLooperProvider refcount to 0.
        WarmPlayerPool.returnOrRelease(app, entry, reusable = true, keepPreloadForHandover = false)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNull(slotField.get(WarmPlayerPool))
        assertEquals(0, refField.getInt(entry.looperToken.provider))
    }

    /** The RMS in dB [processor] adds to a steady quiet tone, once its ramps have settled. */
    private fun liftDb(processor: VolumeBoostProcessor): Double {
        processor.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        val amplitude = 0.02
        var out = 0.0
        var count = 0
        repeat(400) { block ->
            val input = java.nio.ByteBuffer.allocateDirect(1024 * 4).order(java.nio.ByteOrder.nativeOrder())
            repeat(1024) { i ->
                val v = (amplitude * 32768 * kotlin.math.sin(2 * Math.PI * 440 * (block * 1024 + i) / 48_000.0)).toInt().toShort()
                input.putShort(v).putShort(v)
            }
            input.flip()
            processor.queueInput(input)
            val o = processor.output.asShortBuffer()
            while (o.hasRemaining()) {
                val v = o.get() / 32768.0
                if (block > 350) { out += v * v; count++ }
            }
        }
        return 20 * kotlin.math.log10(kotlin.math.sqrt(out / count) / (amplitude / kotlin.math.sqrt(2.0)))
    }

    @Test
    fun preparingTheNextEpisodeKeepsThePlayersOwnSoundProcessors() {
        configureDeviceMemory(memoryClassMb = 512, lowRam = false, totalGb = 8L)
        val spec = testSpec(codecPrewarmCapable = true)
        val binding = WarmPlayerPool.Binding()
        var built = 0
        // As buildAudioSink does in PlayerActivity.buildRenderersFactory.
        val factoryFor = { target: WarmPlayerPool.Binding ->
            RenderersFactory { _, _, _, _, _ ->
                built++
                target.volumeBoost = VolumeBoostProcessor()
                target.audioOffset = AudioOffsetProcessor()
                emptyArray()
            }
        }
        factoryFor(binding).createRenderers(android.os.Handler(android.os.Looper.getMainLooper()),
            object : androidx.media3.exoplayer.video.VideoRendererEventListener {},
            object : androidx.media3.exoplayer.audio.AudioRendererEventListener {}, { }, { })
        val playing = binding.volumeBoost!!
        playing.enabled = false
        playing.level = false
        val offset = binding.audioOffset!!
        val entry = WarmPlayerPool.Entry(
            player = FakeExoState().player, spec = spec, binding = binding, trackSelector = DefaultTrackSelector(app),
            loadGate = AheadFirstLoadControl(
                delegate = DefaultLoadControl.Builder().build(), playbackUs = 1_000_000L, rebufferUs = 4_000_000L,
                ceilingBytes = 32L * 1024 * 1024, initialPlaybackUs = 250_000L,
            ),
            decoderGate = DecoderGate(),
            mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(app),
            preloadRenderersFactory = factoryFor(WarmPlayerPool.Binding()), looperToken = WarmPlayerPool.newLooperToken(),
        )
        val localFile = File(tempDir, "ep2.mkv").apply { writeBytes(ByteArray(16)) }
        WarmPlayerPool.updateNextEpisodePreload(app, entry, mediaItemWithDims(0, 0), Uri.fromFile(localFile), true)
        // Episode 2: acquirePlayerEntry sets what the binding holds, and the menu's Volume boost after it.
        val told = binding.volumeBoost!!
        told.level = false
        told.amount = 1f
        told.enabled = true
        assertSame(playing, told)
        assertSame(offset, binding.audioOffset)
        assertEquals("the preload did build renderers", 2, built)
        assertEquals(8.9, liftDb(playing), 0.2)
    }
}
