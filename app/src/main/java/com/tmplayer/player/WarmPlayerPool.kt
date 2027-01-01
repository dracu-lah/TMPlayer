package com.tmplayer.player

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlaybackLooperProvider
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.LowEndProbe
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Td
import com.tmplayer.data.WatchCache
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reusable [ExoPlayer] pool and next-episode preload coordinator for Android.
 *
 * Memory tiers:
 * - Low-RAM / 1 GB TV sticks (`isLowRamDevice || memoryClass <= 128 || LowEndProbe.isLowEnd`):
 *   never pool, and tear down [ExoPlayer] plus its hardware codecs immediately in `onStop` and exit.
 * - Mid/high-RAM devices (`memoryClass > 192`, `!isLowRamDevice`, `!LowEndProbe.isLowEnd`):
 *   retain one stopped, media-cleared, surface-cleared, listener-cleared [ExoPlayer] across video
 *   opens, releasing immediately on `onTrimMemory(TRIM_MEMORY_RUNNING_LOW+)` or `Accounts.onSwitch`.
 * - High-RAM devices (`memoryClass > 256`, `!isLowRamDevice`, `!LowEndProbe.isLowEnd`) when the
 *   next episode's dimensions are known and `<= 1080p`: enable 5 s [ExoPlayer.PreloadConfiguration]
 *   plus MediaCodec video renderer prewarming and 5 s [DefaultPreloadManager] sample loading.
 *   For 4K (`> 1080p`), unknown dimensions, or `memoryClass <= 256`, pre-buffer demuxer/stream
 *   bytes only without pre-allocating a second hardware video `MediaCodec`.
 */
@UnstableApi
object WarmPlayerPool {

    const val LOW_RAM_RELEASE_MAX_HEAP_MB = 128
    const val POOL_MIN_HEAP_EXCLUSIVE_MB = 192
    const val CODEC_PREWARM_MIN_HEAP_EXCLUSIVE_MB = 256
    const val PRELOAD_DURATION_US = 5_000_000L
    const val PRELOAD_DURATION_MS = 5_000L
    const val FULL_HD_MAX_LONG_EDGE = 1920
    const val FULL_HD_MAX_SHORT_EDGE = 1088

    data class PreloadPolicy(
        val poolPlayer: Boolean,
        val immediateReleaseOnStop: Boolean,
        val codecPrewarm: Boolean,
        val targetPreloadDurationUs: Long,
        val demuxerPreloadOnly: Boolean,
    )

    data class Spec(
        val clientToken: Any,
        val policy: DecoderPolicy,
        val preferSoftwareVideo: Boolean,
        val pictureTone: ToneMapChoice,
        val pictureRange: RangeChoice,
        val downmixWanted: Boolean,
        val trackSpeed: Boolean,
        val codecPrewarmCapable: Boolean,
    )

    interface Host {
        fun subtitleDelayUs(): Long
        fun durationHintUs(): Long
        fun onLeftPiece(uri: Uri)

        /** The reading of a joined video is near a seam: start fetching [lead] bytes of the next piece from [offset] ([PieceSeam]). */
        fun onNearSeam(uri: Uri, offset: Long, lead: Long) = Unit

        /** The video's bitrate in bytes a second, 0 when unknown: sets how far ahead of a seam the next piece is fetched. */
        fun bytesPerSecond(): Long = 0L
        fun onCodecOutputFacts(facts: Map<String, String>)
        val transferListener: TransferListener
    }

    class Binding {
        @Volatile
        var host: Host? = null
            private set

        @Volatile
        var audioOffset: AudioOffsetProcessor? = null

        @Volatile
        var volumeBoost: VolumeBoostProcessor? = null

        @Volatile
        var codecPrewarmActive: Boolean = false

        val transferListener: TransferListener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                host?.transferListener?.onTransferInitializing(source, dataSpec, isNetwork)
            }

            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                host?.transferListener?.onTransferStart(source, dataSpec, isNetwork)
            }

            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                host?.transferListener?.onBytesTransferred(source, dataSpec, isNetwork, bytesTransferred)
            }

            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                host?.transferListener?.onTransferEnd(source, dataSpec, isNetwork)
            }
        }

        fun attach(next: Host) {
            host = next
        }

        fun detach() {
            host = null
        }
    }

    class LooperToken internal constructor() {
        internal val provider = PlaybackLooperProvider()
    }

    class Entry(
        val player: ExoPlayer,
        val spec: Spec,
        val binding: Binding,
        val trackSelector: DefaultTrackSelector,
        val loadGate: AheadFirstLoadControl,
        val decoderGate: DecoderGate,
        val mediaSourceFactory: MediaSource.Factory,
        /**
         * What the next episode's preload builds to ask what can be played. Not the player's own
         * factory: building renderers writes their sound processors into the factory's [Binding].
         */
        val preloadRenderersFactory: RenderersFactory,
        val looperToken: LooperToken,
        var accountStamp: AccountStamp = Accounts.stamp,
    ) {
        internal var attachedPlayerListener: Player.Listener? = null
        internal var attachedAnalyticsListener: AnalyticsListener? = null
    }

    /** True only when both dimensions are known (`> 0`) and fit within 1080p (allowing 1088 macroblock height). */
    fun isKnownAtMost1080p(width: Int, height: Int): Boolean =
        width > 0 &&
            height > 0 &&
            maxOf(width, height) <= FULL_HD_MAX_LONG_EDGE &&
            minOf(width, height) <= FULL_HD_MAX_SHORT_EDGE

    /** True on `<= 1 GB` / low-RAM / low-end devices that must release codecs immediately on stop and exit. */
    fun shouldReleaseImmediatelyOnStop(lowRamDevice: Boolean, memoryClassMb: Int, lowEnd: Boolean): Boolean =
        lowRamDevice || memoryClassMb <= LOW_RAM_RELEASE_MAX_HEAP_MB || lowEnd

    /** True on `> 2 GB` RAM devices (`memoryClass > 192`) that are neither low-RAM nor low-end. */
    fun canPoolPlayer(lowRamDevice: Boolean, memoryClassMb: Int, lowEnd: Boolean): Boolean =
        !lowRamDevice && !lowEnd && memoryClassMb > POOL_MIN_HEAP_EXCLUSIVE_MB

    /** True on `> 4 GB` RAM devices (`memoryClass > 256`) capable of prewarming a secondary 1080p decoder. */
    fun canSupportCodecPrewarming(lowRamDevice: Boolean, memoryClassMb: Int, lowEnd: Boolean): Boolean =
        !lowRamDevice && !lowEnd && memoryClassMb > CODEC_PREWARM_MIN_HEAP_EXCLUSIVE_MB

    /** True only when `memoryClass > 256`, not low-RAM/low-end, and the next episode is known `<= 1080p`. */
    fun canPrewarmNextCodec(
        lowRamDevice: Boolean,
        memoryClassMb: Int,
        lowEnd: Boolean,
        nextWidth: Int,
        nextHeight: Int,
    ): Boolean =
        canSupportCodecPrewarming(lowRamDevice, memoryClassMb, lowEnd) &&
            isKnownAtMost1080p(nextWidth, nextHeight)

    fun decidePolicy(
        lowRamDevice: Boolean,
        memoryClassMb: Int,
        lowEnd: Boolean,
        nextWidth: Int = 0,
        nextHeight: Int = 0,
        hasNextEpisode: Boolean = nextWidth > 0 || nextHeight > 0,
    ): PreloadPolicy {
        val immediate = shouldReleaseImmediatelyOnStop(lowRamDevice, memoryClassMb, lowEnd)
        val pool = !immediate && canPoolPlayer(lowRamDevice, memoryClassMb, lowEnd)
        val codecPrewarm = hasNextEpisode && canPrewarmNextCodec(lowRamDevice, memoryClassMb, lowEnd, nextWidth, nextHeight)
        return PreloadPolicy(
            poolPlayer = pool,
            immediateReleaseOnStop = immediate,
            codecPrewarm = codecPrewarm,
            targetPreloadDurationUs = if (codecPrewarm) PRELOAD_DURATION_US else C.TIME_UNSET,
            demuxerPreloadOnly = hasNextEpisode && !codecPrewarm,
        )
    }

    fun shouldReleaseOnStop(context: Context): Boolean {
        val am = activityManager(context)
        return shouldReleaseImmediatelyOnStop(
            lowRamDevice = am == null || am.isLowRamDevice,
            memoryClassMb = am?.memoryClass ?: 0,
            lowEnd = LowEndProbe.isLowEnd(context),
        )
    }

    fun canPool(context: Context): Boolean {
        val am = activityManager(context) ?: return false
        return canPoolPlayer(
            lowRamDevice = am.isLowRamDevice,
            memoryClassMb = am.memoryClass,
            lowEnd = LowEndProbe.isLowEnd(context),
        )
    }

    fun canSupportCodecPrewarming(context: Context): Boolean {
        val am = activityManager(context) ?: return false
        return canSupportCodecPrewarming(
            lowRamDevice = am.isLowRamDevice,
            memoryClassMb = am.memoryClass,
            lowEnd = LowEndProbe.isLowEnd(context),
        )
    }

    fun decideForContext(context: Context, next: MediaItem?): PreloadPolicy {
        val am = activityManager(context)
        return decidePolicy(
            lowRamDevice = am == null || am.isLowRamDevice,
            memoryClassMb = am?.memoryClass ?: 0,
            lowEnd = LowEndProbe.isLowEnd(context),
            nextWidth = next?.width ?: 0,
            nextHeight = next?.height ?: 0,
            hasNextEpisode = next != null,
        )
    }

    fun newLooperToken(): LooperToken = LooperToken()

    fun attachLooperToken(builder: ExoPlayer.Builder, token: LooperToken): ExoPlayer.Builder =
        builder.setPlaybackLooperProvider(token.provider)

    fun configureRendererPrewarming(factory: DefaultRenderersFactory, enabled: Boolean) {
        factory.experimentalSetEnableMediaCodecVideoRendererPrewarming(enabled)
    }

    fun wrapRenderersFactory(
        context: Context,
        delegate: DefaultRenderersFactory,
        policy: DecoderPolicy,
        codecAdapterFactoryProvider: () -> MediaCodecAdapter.Factory,
        decoderGate: DecoderGate,
        codecPrewarmCapable: Boolean,
    ): RenderersFactory = object : RenderersFactory {
        override fun createRenderers(
            eventHandler: Handler,
            videoRendererEventListener: VideoRendererEventListener,
            audioRendererEventListener: AudioRendererEventListener,
            textRendererOutput: TextOutput,
            metadataRendererOutput: MetadataOutput,
        ): Array<Renderer> = delegate.createRenderers(
            eventHandler,
            videoRendererEventListener,
            audioRendererEventListener,
            textRendererOutput,
            metadataRendererOutput,
        )

        override fun createSecondaryRenderer(
            renderer: Renderer,
            eventHandler: Handler,
            videoRendererEventListener: VideoRendererEventListener,
            audioRendererEventListener: AudioRendererEventListener,
            textRendererOutput: TextOutput,
            metadataRendererOutput: MetadataOutput,
        ): Renderer? {
            if (!codecPrewarmCapable) return null
            if (renderer.trackType != C.TRACK_TYPE_VIDEO || DecoderSwitch.isFfmpeg(renderer)) return null
            val secondary = MediaCodecVideoRenderer.Builder(context.applicationContext)
                .setCodecAdapterFactory(codecAdapterFactoryProvider())
                .setMediaCodecSelector(HardwareFirstCodecSelector(policy.selector()))
                .setEnableDecoderFallback(true)
                .setAllowedJoiningTimeMs(DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS)
                .setEventHandler(eventHandler)
                .setEventListener(videoRendererEventListener)
                .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                .build()
            return GatedRenderer(LevelLenientVideoRenderer(secondary), decoderGate)
        }
    }

    private class PreloadSlot(
        val manager: DefaultPreloadManager,
        val looperToken: LooperToken,
        val spec: Spec,
        val stamp: AccountStamp,
        val statusHolder: AtomicBoolean,
        var targetUri: Uri? = null,
        var targetItem: Media3Item? = null,
        var remoteFileId: Int = 0,
        @Volatile var codecPrewarm: Boolean = false,
    )

    private val lock = Any()
    private val callbacksInstalled = AtomicBoolean(false)
    private val switchHookInstalled = AtomicBoolean(false)

    private var pooledEntry: Entry? = null
    private var preloadSlot: PreloadSlot? = null
    private var poolEpoch: Long = 0L

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        @Suppress("DEPRECATION")
        override fun onLowMemory() = releaseAll()
        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) = this@WarmPlayerPool.onTrimMemory(level)
    }

    fun install(context: Context) {
        if (callbacksInstalled.compareAndSet(false, true)) {
            val _ = runCatching { context.applicationContext.registerComponentCallbacks(memoryCallbacks) }
        }
        if (switchHookInstalled.compareAndSet(false, true)) {
            Accounts.onSwitch { releaseAll() }
        }
    }

    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            releaseAll()
        }
    }

    val hasWarmPlayer: Boolean
        get() = synchronized(lock) { pooledEntry != null }

    /**
     * Pre-warms an idle [Entry] when [canPool] allows and the pool is currently empty. If another
     * player entered the pool or the profile switched meanwhile, the newly built one is released.
     */
    fun prewarmIfIdle(context: Context, spec: Spec, build: () -> Entry): Boolean {
        install(context)
        if (!canPool(context)) return false
        val startEpoch: Long
        val startStamp: AccountStamp
        synchronized(lock) {
            if (pooledEntry != null) return false
            startEpoch = poolEpoch
            startStamp = Accounts.stamp
        }
        val built = build()
        prepareEntryForStorage(built)
        val stored = synchronized(lock) {
            if (pooledEntry == null && poolEpoch == startEpoch && Accounts.stamp == startStamp && !built.player.isReleased) {
                built.accountStamp = startStamp
                pooledEntry = built
                true
            } else {
                false
            }
        }
        if (!stored) destroyEntry(built)
        return stored
    }

    /**
     * Takes a matching warm [Entry] from the pool if one is available for [spec] and the open
     * profile, otherwise builds a fresh one with [build].
     */
    fun acquire(
        context: Context,
        spec: Spec,
        host: Host,
        playerListener: Player.Listener,
        analyticsListener: AnalyticsListener,
        build: () -> Entry,
    ): Entry {
        install(context)
        val nowStamp = Accounts.stamp
        var stale: Entry? = null
        var reused: Entry? = null
        if (canPool(context)) {
            synchronized(lock) {
                val candidate = pooledEntry
                pooledEntry = null
                if (candidate != null) {
                    if (!candidate.player.isReleased && candidate.spec == spec && candidate.accountStamp == nowStamp) {
                        reused = candidate
                    } else {
                        stale = candidate
                    }
                }
            }
        } else {
            synchronized(lock) {
                stale = pooledEntry
                pooledEntry = null
            }
        }
        stale?.let(::destroyEntry)
        val entry = reused ?: build()
        var mismatchedPreload: PreloadSlot? = null
        synchronized(lock) {
            val slot = preloadSlot
            if (slot != null && (slot.stamp != nowStamp || slot.looperToken !== entry.looperToken)) {
                preloadSlot = null
                mismatchedPreload = slot
            }
        }
        mismatchedPreload?.let { releasePreloadSlot(it, cancelUnplayedDownload = true) }
        entry.accountStamp = nowStamp
        entry.binding.codecPrewarmActive = false
        entry.binding.attach(host)
        entry.attachedPlayerListener = playerListener
        entry.attachedAnalyticsListener = analyticsListener
        entry.player.addAnalyticsListener(analyticsListener)
        entry.player.addListener(playerListener)
        return entry
    }

    /**
     * Updates [ExoPlayer.PreloadConfiguration] for [next] and, when allowed, preloads [next] via
     * [DefaultPreloadManager] (5 s samples when `memoryClass > 256` and `<= 1080p`; source header
     * only otherwise, never pre-allocating a second hardware video `MediaCodec`).
     */
    fun updateNextEpisodePreload(
        context: Context,
        entry: Entry?,
        next: MediaItem?,
        localUri: Uri? = null,
        preloadMediaSource: Boolean = true,
    ) {
        entry ?: return
        val policy = decideForContext(context, next)
        val activeCodecPrewarm = preloadMediaSource && policy.codecPrewarm
        entry.binding.codecPrewarmActive = activeCodecPrewarm
        val preloadConfig = if (activeCodecPrewarm) {
            ExoPlayer.PreloadConfiguration(PRELOAD_DURATION_US)
        } else {
            ExoPlayer.PreloadConfiguration.DEFAULT
        }
        val _ = runCatching { entry.player.setPreloadConfiguration(preloadConfig) }

        if (!preloadMediaSource || next == null || !policy.poolPlayer || next.pieces.isNotEmpty() || next.fileId <= 0) {
            clearPreloadSlot(cancelUnplayedDownload = true)
            return
        }
        val canStreamPreload = localUri != null || next.onDevice ||
            (StreamWarmup.allowed() && !StreamWarmup.lowStorage())
        if (!canStreamPreload) {
            clearPreloadSlot(cancelUnplayedDownload = true)
            return
        }
        val uri = localUri ?: tdFileUri(next.fileId, streamType(next.mimeType, next.fileName))
        val stamp = Accounts.stamp
        val existingToInvalidate = synchronized(lock) {
            val existing = preloadSlot
            if (existing != null && existing.spec == entry.spec && existing.stamp == stamp && existing.targetUri == uri) {
                if (existing.codecPrewarm != policy.codecPrewarm) {
                    existing.codecPrewarm = policy.codecPrewarm
                    existing.statusHolder.set(policy.codecPrewarm)
                    existing.manager
                } else {
                    return
                }
            } else {
                null
            }
        }
        if (existingToInvalidate != null) {
            val _ = runCatching { existingToInvalidate.invalidate() }
            return
        }
        clearPreloadSlot(cancelUnplayedDownload = true)
        val slot = runCatching {
            val statusHolder = AtomicBoolean(policy.codecPrewarm)
            val statusControl = TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> { ranking ->
                if (ranking == 1) {
                    if (statusHolder.get()) {
                        DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(PRELOAD_DURATION_MS)
                    } else {
                        DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_SOURCE_PREPARED
                    }
                } else {
                    DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
                }
            }
            val looper = entry.looperToken.provider.obtainLooper()
            val manager = try {
                DefaultPreloadManager.Builder(context.applicationContext, statusControl)
                    .setMediaSourceFactory(entry.mediaSourceFactory)
                    .setRenderersFactory(entry.preloadRenderersFactory)
                    .setLoadControl(entry.loadGate)
                    .setPreloadLooper(looper)
                    .build()
            } catch (t: Throwable) {
                entry.looperToken.provider.releaseLooper()
                throw t
            }
            val item = Media3Item.fromUri(uri)
            manager.add(item, 1)
            manager.setCurrentPlayingIndex(0)
            manager.invalidate()
            PreloadSlot(
                manager = manager,
                looperToken = entry.looperToken,
                spec = entry.spec,
                stamp = stamp,
                statusHolder = statusHolder,
                targetUri = uri,
                targetItem = item,
                remoteFileId = if (localUri == null && !next.onDevice) next.fileId else 0,
                codecPrewarm = policy.codecPrewarm,
            )
        }.getOrNull() ?: return

        var discarded: PreloadSlot? = null
        synchronized(lock) {
            if (Accounts.stamp == stamp) {
                discarded = preloadSlot
                preloadSlot = slot
            } else {
                discarded = slot
            }
        }
        discarded?.let { releasePreloadSlot(it, cancelUnplayedDownload = true) }
    }

    /**
     * Attaches a preloaded [MediaSource] from [DefaultPreloadManager] when [sourceUri] matches the
     * preloaded next episode for the open profile; otherwise sets [mediaItem] directly and releases
     * any unconsumed preload slot.
     */
    fun setMediaItemOrPreloaded(
        entry: Entry,
        mediaItem: Media3Item,
        sourceUri: Uri,
        resumeMs: Long,
    ) {
        val taken = synchronized(lock) {
            val slot = preloadSlot
            preloadSlot = null
            slot
        }
        if (taken != null) {
            val usable = resumeMs <= 0L &&
                taken.stamp == Accounts.stamp &&
                taken.spec.clientToken === entry.spec.clientToken &&
                taken.looperToken === entry.looperToken &&
                taken.targetUri == sourceUri
            if (usable) {
                val keyItem = taken.targetItem
                val preloaded = keyItem?.let { runCatching { taken.manager.getMediaSource(it) }.getOrNull() }
                if (preloaded != null && runCatching { preloaded.canUpdateMediaItem(mediaItem) }.getOrDefault(false)) {
                    val applied = runCatching {
                        preloaded.updateMediaItem(mediaItem)
                        entry.player.setMediaSource(preloaded)
                    }.isSuccess
                    releasePreloadSlot(taken, cancelUnplayedDownload = false)
                    if (applied) return
                } else {
                    releasePreloadSlot(taken, cancelUnplayedDownload = false)
                }
            } else {
                releasePreloadSlot(taken, cancelUnplayedDownload = taken.targetUri != sourceUri)
            }
        }
        entry.player.setMediaItem(mediaItem)
    }

    /**
     * Returns [entry] cleanly to the pool when [reusable] and [canPool] hold; otherwise stops and
     * releases its [ExoPlayer] immediately. Clears any active [DefaultPreloadManager] unless
     * [keepPreloadForHandover] is true for an immediate episode handover.
     */
    fun returnOrRelease(
        context: Context,
        entry: Entry,
        reusable: Boolean,
        keepPreloadForHandover: Boolean = false,
    ) {
        entry.binding.codecPrewarmActive = false
        entry.binding.detach()
        if (!keepPreloadForHandover) {
            clearPreloadSlot(cancelUnplayedDownload = true)
        }
        val keep = reusable &&
            canPool(context) &&
            !entry.player.isReleased &&
            entry.accountStamp == Accounts.stamp &&
            decoderGateClean(entry.decoderGate)
        if (!keep) {
            destroyEntry(entry)
            return
        }
        prepareEntryForStorage(entry)
        var evicted: Entry? = null
        val stored = synchronized(lock) {
            if (!entry.player.isReleased && entry.accountStamp == Accounts.stamp) {
                evicted = pooledEntry
                pooledEntry = entry
                true
            } else {
                false
            }
        }
        evicted?.takeIf { it !== entry }?.let(::destroyEntry)
        if (!stored) destroyEntry(entry)
    }

    /** Immediately stops and releases any pooled [ExoPlayer] and [DefaultPreloadManager]. */
    fun releaseAll() {
        val entryToRelease: Entry?
        val slotToRelease: PreloadSlot?
        synchronized(lock) {
            poolEpoch++
            entryToRelease = pooledEntry
            pooledEntry = null
            slotToRelease = preloadSlot
            preloadSlot = null
        }
        slotToRelease?.let { releasePreloadSlot(it, cancelUnplayedDownload = true) }
        entryToRelease?.let(::destroyEntry)
    }

    internal fun clearPreloadSlot(cancelUnplayedDownload: Boolean) {
        val slot = synchronized(lock) {
            val old = preloadSlot
            preloadSlot = null
            old
        }
        slot?.let { releasePreloadSlot(it, cancelUnplayedDownload) }
    }

    private fun clearPreloadSlotForToken(token: LooperToken, cancelUnplayedDownload: Boolean) {
        val slot = synchronized(lock) {
            val old = preloadSlot
            if (old != null && old.looperToken === token) {
                preloadSlot = null
                old
            } else {
                null
            }
        }
        slot?.let { releasePreloadSlot(it, cancelUnplayedDownload) }
    }

    private fun runOnMainThread(action: () -> Unit) {
        val mainLooper = Looper.getMainLooper()
        if (mainLooper == null || Looper.myLooper() == mainLooper) {
            action()
        } else {
            Handler(mainLooper).post(action)
        }
    }

    private fun releasePreloadSlot(slot: PreloadSlot, cancelUnplayedDownload: Boolean) {
        runOnMainThread {
            val _ = runCatching { slot.manager.reset() }
            val _ = runCatching { slot.manager.release() }
            val _ = runCatching { slot.looperToken.provider.releaseLooper() }
        }
        val fileId = slot.remoteFileId
        if (cancelUnplayedDownload && fileId > 0 && !WatchCache.isPlaying(fileId)) {
            val owner = slot.stamp
            com.tmplayer.App.backgroundScope.launch {
                if (WatchCache.isPlaying(fileId) || OfflineDownloads.isFetching(fileId)) return@launch
                val owned = Td.sessionFor(owner) ?: return@launch
                val _ = runCatchingCancellable { owned.client.cancelDownloadFile(fileId = fileId, onlyIfPending = false) }.logFailure("WarmPlayerPool", "cancelDownloadFile")
            }
        }
    }

    private fun detachListenersAndBinding(entry: Entry) {
        entry.binding.codecPrewarmActive = false
        entry.binding.detach()
        entry.attachedPlayerListener?.let { listener ->
            val _ = runCatching { entry.player.removeListener(listener) }
        }
        entry.attachedPlayerListener = null
        entry.attachedAnalyticsListener?.let { listener ->
            val _ = runCatching { entry.player.removeAnalyticsListener(listener) }
        }
        entry.attachedAnalyticsListener = null
    }

    /**
     * Clears a player for the pool. It never calls `setVideoEffects`, not even with an empty list:
     * in Media3 any call, empty included, routes every later video through the effects pipeline
     * for the player's whole life, and that pipeline keeps the colours of the first video it drew:
     * after an SDR video an HDR10 one came out 8-bit SDR, after an HDR10 one an SDR video failed
     * to play. A player that had the pipeline is not handed back ([returnOrRelease] with
     * `reusable = false`).
     */
    internal fun prepareEntryForStorage(entry: Entry) {
        detachListenersAndBinding(entry)
        val exo = entry.player
        if (exo.isReleased) return
        val _ = runCatching { exo.playWhenReady = false }
        val _ = runCatching { exo.stop() }
        val _ = runCatching { exo.clearMediaItems() }
        val _ = runCatching { exo.clearVideoSurface() }
        val _ = runCatching { exo.setPreloadConfiguration(ExoPlayer.PreloadConfiguration.DEFAULT) }
        entry.loadGate.resetForNewItem()
    }

    private fun destroyEntry(entry: Entry) {
        entry.binding.codecPrewarmActive = false
        entry.binding.detach()
        clearPreloadSlotForToken(entry.looperToken, cancelUnplayedDownload = true)
        runOnMainThread {
            detachListenersAndBinding(entry)
            val exo = entry.player
            if (!exo.isReleased) {
                val _ = runCatching { exo.stop() }
                val _ = runCatching { exo.clearMediaItems() }
                val _ = runCatching { exo.clearVideoSurface() }
                val _ = runCatching { exo.release() }
            }
        }
    }

    private fun decoderGateClean(gate: DecoderGate): Boolean =
        gate.allows(C.TRACK_TYPE_VIDEO, true) &&
            gate.allows(C.TRACK_TYPE_VIDEO, false) &&
            gate.allows(C.TRACK_TYPE_AUDIO, true) &&
            gate.allows(C.TRACK_TYPE_AUDIO, false)

    private fun activityManager(context: Context): ActivityManager? =
        context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
}
