package com.tmplayer

import android.app.Application
import com.tmplayer.data.AndroidLogSink
import com.tmplayer.data.AndroidStorage
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.ChatGate
import com.tmplayer.data.AppLocales
import com.tmplayer.data.AppNightMode
import com.tmplayer.data.CrashReports
import com.tmplayer.data.DownloadRelocation
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.NetworkMonitor
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.RemoveAfterWatching
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.start
import com.tmplayer.data.Thumbnails
import com.tmplayer.data.trim
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.Updates
import com.tmplayer.data.configureForAndroid
import com.tmplayer.data.WatchCache
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.onboarding.SetupChoice
import com.tmplayer.ui.onboarding.SetupImages
import com.tmplayer.ui.onboarding.TourPage
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.OnlineSubtitlesStore
import com.tmplayer.online.SubtitleCache

class App : Application() {

    /** The device's own locale, read once ([AppLocales.system] asks the system each time) until its settings change. */
    @Volatile
    private var deviceTag: String? = null

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        deviceTag = null
    }

    /**
     * A sheet that moves with the finger keeps the finger at the same place on it, and Compose 1.12
     * drops such a move as "nothing happened": at an even speed every second step was lost and the
     * sheet went half the way in jerks. Compose 1.13 has this on; drop the line with that update.
     */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun followSteadyFingers() {
        androidx.compose.ui.ComposeUiFlags.isTriggerMoveEventsWhenLocationHasNotChangedEnabled = true
    }

    override fun onCreate() {
        super.onCreate()
        // The layout switch's own process only reopens the app (HX78): nothing to start there.
        if (FormRestart.inRestartProcess(this)) return
        followSteadyFingers()
        // Ahead of the first frame's need for it, on a thread of its own (Android 9 and older).
        warmBlendModes()
        // Before that: two crashes in a row soon after opening make this start a safe one (SafeMode).
        com.tmplayer.data.SafeMode.watch(this)
        val safe = com.tmplayer.data.SafeMode.active
        // First of all, so a crash anywhere below is written down for the next start to offer.
        CrashReports.watch(this)
        // Before anything reads them: a television trades looks for speed (see [Motion.television]).
        com.tmplayer.ui.theme.Motion.television = com.tmplayer.data.FormFactor.isTv(this)
        // A weak device draws cheaply ([Motion.lowEnd]): no glass, a carousel that stands still, smaller
        // posters. The stored choice against it is read below. What keeps memory safe reads the probe itself.
        val facts = com.tmplayer.data.LowEndProbe.facts(this)
        com.tmplayer.data.DeviceMemory.lowEnd = com.tmplayer.data.LowEndProbe.isLowEnd(this)
        com.tmplayer.ui.theme.Motion.lowEnd =
            com.tmplayer.data.FastMode.resolve(com.tmplayer.data.FastChoice.Automatic, facts, slow = false, effectsStored = null).on
        com.tmplayer.ui.theme.Motion.still =
            com.tmplayer.data.FastMode.still(com.tmplayer.data.FastChoice.Automatic, facts, slow = false, effectsStored = null)
        com.tmplayer.data.SettingsDefaults.evenVolume = !com.tmplayer.data.FormFactor.isTv(this)
        // The shared code logs through a facade; on Android it goes to logcat as it always has.
        Logger.sink = AndroidLogSink
        // And into the app's own log file (L4), written off the main thread; the file only starts when a line arrives.
        com.tmplayer.data.AppLog.install(
            this, AndroidLogSink, BuildConfig.BUILD_TYPE, BuildConfig.VERSION_NAME,
            SettingsStore(this).detailedLogs, backgroundScope,
        )
        if (safe) Logger.w("tm-safe", "Safe mode: the last two runs crashed soon after opening, so Home and the background loading are off for this run")
        // A run that stays up this long ends a loop: the next start is an ordinary one.
        backgroundScope.launch {
            delay(com.tmplayer.data.CrashLoop.EARLY_MS)
            com.tmplayer.data.SafeMode.stayedUp()
        }
        // Why this device got the TV or the phone layout, for a generic box's report (HX78).
        Logger.i("tm-form", com.tmplayer.data.FormFactor.describe(this))
        // The Continue watching widget's receiver is off on a television, on elsewhere (one cheap read, no write when it is right).
        if (!safe) backgroundScope.launch { com.tmplayer.widget.WidgetAvailability.sync(this@App) }
        // A background job or a view model's job that throws is logged and reported (with the
        // switch on), never the end of the process (HX10).
        com.tmplayer.platform.JobFailures.report = CrashReports::handled
        // The clock Home's first paint is timed against (adb logcat -s tm-perf).
        // From the process's real start on API 24 and later, so time before App.onCreate counts too.
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            com.tmplayer.data.PerfLog.startedAt(android.os.Process.getStartElapsedRealtime(), android.os.SystemClock.elapsedRealtime())
        } else {
            com.tmplayer.data.PerfLog.processStart
        }
        Updates.configureForAndroid(this)
        Updates.enabled = BuildConfig.UPDATE_CHECK
        // The Google Play build is updated by the Play Store itself: no in-app prompt, no feed check.
        // The reviewer demo (CP35), Google Play only: anything a demo left on disk when the process
        // ended inside it goes before any screen can open.
        com.tmplayer.data.Store.demo = com.tmplayer.data.createDemoEntry()
        com.tmplayer.data.Store.demo?.sweep(this)
        // The Play build leaves out the release-tag notes, the "ask the admin" line, online titles and the MSone gateway.
        PlayPolicy.storeBuild = BuildConfig.STORE_UPDATES
        // The sponsor flow's three gates (S1), one build flag (-PtmSupport): the Play build turns all
        // three off (no card, no link, no notification), every other build has them on.
        SupportReminder.asking = BuildConfig.SUPPORT_ENABLED
        SupportReminder.links = BuildConfig.SUPPORT_ENABLED
        SupportReminder.notify = BuildConfig.SUPPORT_ENABLED
        // The UI language: the Settings choice, else the system's list, else English. Before the
        // promo return, so the screenshot fixture speaks whatever the emulator is set to. Only a
        // debug build may pick the en-XA pseudo-locale.
        Translator.pseudoEnabled = BuildConfig.DEBUG
        // Why the hero shows a name in place of a logo, counted in debug builds.
        if (BuildConfig.DEBUG) com.tmplayer.ui.online.HeroLogoLog.sink = { android.util.Log.d("TMPlayer", it) }
        // The debug tools' words ("No poster only"), found by name in debug and preview builds.
        NoPosterDebugHook.install()
        NoPosterDebugHook.installProfiler(this)
        // Android 13 and later also keep a per-app language of their own, which AppLocales holds
        // in step with this one in both directions.
        backgroundScope.launch {
            val store = SettingsStore(this@App)
            AppLocales.adopt(this@App, store.language.first())?.let { store.setLanguage(it) }
            store.language.collect { saved ->
                Translator.select(saved, AppLocales.system(this@App))
                AppLocales.apply(this@App, saved)
                // The chosen language's locale data, loaded here rather than in a frame.
                val _ = runCatching { Translator.messages.formatter.warmUp() }
            }
        }
        // The chosen theme as Android's night mode for this app (Android 12 and later, WP-44): the resources
        // Android picks before Compose runs follow the choice, not only the system's setting.
        backgroundScope.launch {
            SettingsStore(this@App).themeChoice.collect { AppNightMode.apply(this@App, it) }
        }
        // The system's first load of a locale's data (numbers, dates) is heavy, and on a 1 GB
        // television a frame that did it on the main thread was caught waiting on a garbage
        // collection long enough for an ANR (Sentry 156073936, HX2). The device's own locale (what
        // String.format and the platform's views use) and the UI language are loaded here, off
        // the main thread, once; the first frames then find them in the platform's cache.
        backgroundScope.launch {
            val _ = runCatching {
                val began = System.nanoTime()
                val _ = String.format(java.util.Locale.getDefault(), "%d %.1f", 1, 1.5)
                java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())
                Translator.messages.formatter.warmUp()
                // Next to Home's first paint in the same log (adb logcat -s tm-perf).
                com.tmplayer.data.PerfLog.mark("locale data warmed", began)
                com.tmplayer.data.PerfLog.sinceStart("locale data warmed")
            }
        }
        // A card in focus or under the finger warms its stream, unless the file is whole here
        // already (a download, the watch cache) or is pieces played joined. Not on a television:
        // moving the focus along a row there started two video downloads ahead of every poster
        // and thumbnail, and on the TV sticks and boxes the pictures stopped arriving (1.28.0).
        // Pressing Play still warms its own video at once ([MainActivity]'s playNow).
        val focusWarms = !com.tmplayer.data.FormFactor.isTv(this)
        com.tmplayer.player.HotSliceCache.lowEnd = { com.tmplayer.data.LowEndProbe.isLowEnd(this@App) }
        com.tmplayer.player.StreamWarmup.unmetered = {
            !NetworkMonitor.metered.value && NetworkMonitor.canTryInternet()
        }
        suspend fun warmAndroidItem(item: com.tmplayer.data.MediaItem, resumeHintMs: Long? = null) {
            com.tmplayer.player.StreamWarmup.noteItemProtection(item)
            val store = SettingsStore(this@App)
            val picked = if (item.versions.size > 1) runCatchingCancellable { store.copyToPlay(item) }.getOrDefault(item) else item
            com.tmplayer.player.StreamWarmup.noteItemProtection(picked)
            if (picked.locality == com.tmplayer.data.MediaItem.Locality.Downloaded) return
            if (picked.isJoined) {
                val playable = com.tmplayer.data.SplitPieces.playablePieces(picked.pieces)
                if (playable.isEmpty()) return
                val remote = playable.filter { piece ->
                    val rec = runCatchingCancellable { store.downloadRecord(piece.chatId, piece.messageId) }.getOrNull()
                    com.tmplayer.data.LocalDownloads.presentVideo(rec) == null
                }
                if (remote.isEmpty()) return
                com.tmplayer.player.StreamWarmup.warmPieces(
                    first = playable.first().takeIf { it in remote },
                    last = playable.last().takeIf { it.fileId != playable.first().fileId && it in remote },
                    archive = com.tmplayer.data.Archives.opensAsContainer(picked.fileName) ||
                        com.tmplayer.data.Archives.opensAsContainer(playable.first().fileName),
                    canBeSaved = picked.canBeSaved,
                )
                return
            }
            val first = if (picked.parts.size > 1) picked.parts.first() else picked
            if (first.fileId <= 0) return
            val rec = runCatchingCancellable { store.downloadRecord(first.chatId, first.messageId) }.getOrNull()
            if (com.tmplayer.data.LocalDownloads.presentVideo(rec) != null) return
            val local = runCatchingCancellable { com.tmplayer.data.Td.localFileAvailability(first.fileId) }.getOrNull()
            if (local == com.tmplayer.data.LocalFileAvailability.Complete) return
            com.tmplayer.player.StreamWarmup.warm(
                picked,
                if (picked.parts.size > 1) {
                    null
                } else {
                    {
                        resumeHintMs?.takeIf { it > 0L && picked.id == item.id } ?: store.resumeStartFor(picked)
                    }
                },
            )
        }
        com.tmplayer.player.StreamWarmup.detailWarmer = { item, watched ->
            warmAndroidItem(item, watched?.positionMs)
        }
        // The cards then leave out their focus watcher and timer altogether (warmUpOnIntent).
        com.tmplayer.data.PlaybackWarmup.onIntent = focusWarms
        com.tmplayer.data.PlaybackWarmup.warmer = com.tmplayer.data.PlaybackWarmup.Warmer { item ->
            if (!focusWarms || item.locality == com.tmplayer.data.MediaItem.Locality.Downloaded) return@Warmer
            backgroundScope.launch { warmAndroidItem(item) }
        }
        // The stream warm-up stays out of "Save mobile data" on a metered line, whatever asks for
        // it, and in Low storage mode brings the head and the index only
        // ([com.tmplayer.player.StreamWarmup]).
        backgroundScope.launch {
            val store = SettingsStore(this@App)
            val tv = com.tmplayer.data.FormFactor.isTv(this@App)
            kotlinx.coroutines.flow.combine(store.lowStorageMode, store.saveMobileData) { low, save -> low to save }
                .collect { (low, save) ->
                    val saving = com.tmplayer.data.MeteredPolicy.saveMobileDataInForce(save, tv)
                    com.tmplayer.player.StreamWarmup.lowStorage = { low }
                    com.tmplayer.player.StreamWarmup.queueRead = { com.tmplayer.data.OfflineDownloads.rowsOwner == it }
                    com.tmplayer.player.StreamWarmup.allowed = { !(saving && NetworkMonitor.metered.value) }
                }
        }
        // Animations and effects and the picture size, from the stored choice and whenever it changes.
        // Short of memory is read first: it decides the automatic picture size. Before the promo return, so the fixture shows a screen as a low-end device draws it.
        com.tmplayer.data.DeviceMemory.short =
            runCatching { com.tmplayer.ui.onboarding.DeviceProbes.fit(this).shortOfMemory }.getOrDefault(false)
        backgroundScope.launch {
            val store = SettingsStore(this@App)
            // First, so the first frame finds the interface size without reading the file itself.
            launch { val _ = runCatchingCancellable { com.tmplayer.ui.theme.primeUiScale(store.uiScale.first()) } }
            // Last run's measured verdict, before the mode is read.
            val measured = launch { val _ = runCatchingCancellable { store.applyFrameVerdict() } }
            launch {
                measured.join()
                kotlinx.coroutines.flow.combine(store.lighterPictures, store.fastMode(facts)) { lighter, fast -> lighter to fast.on }
                    .collect { (lighter, fast) ->
                        com.tmplayer.ui.theme.Motion.lowEnd = fast
                        Thumbnails.light = fast || lighter
                    }
            }
            // 18+ videos: the profile's blur setting and Telegram's own option, read for every card (LG7).
            launch { com.tmplayer.ui.components.SensitiveGate.follow(store) }
            launch {
                kotlinx.coroutines.flow.combine(store.effects, store.still(facts)) { effects, still -> effects to still }
                    .collect { (effects, still) ->
                        com.tmplayer.ui.theme.Motion.still = still
                        // A really weak television is at most Subtle: nothing grows, slides or sinks.
                        com.tmplayer.ui.theme.Motion.level =
                            if (still && effects == com.tmplayer.data.Effects.Full) com.tmplayer.data.Effects.Subtle else effects
                    }
            }
            if (!safe) {
                launch {
                    measured.join()
                    com.tmplayer.ui.theme.followFastNotice(store, facts)
                }
                launch { com.tmplayer.data.followPlayNotice(this@App, store) }
            }
            // No glass under high contrast, the app's switch or the system's.
            launch {
                kotlinx.coroutines.flow.combine(store.highContrast, com.tmplayer.ui.theme.systemHighContrast(this@App)) { app, system -> app || system }
                    .collect { com.tmplayer.ui.theme.Frost.highContrast = it }
            }
            // "Reduce blur", and the system's own switch for it, which Automatic follows.
            launch { store.blurChoice.collect { com.tmplayer.ui.theme.Frost.choice = it } }
            launch { com.tmplayer.ui.theme.systemBlurOff(this@App).collect { com.tmplayer.ui.theme.Frost.deviceOff = it } }
            // "Vibrate on tap" covers the app's toggles as well as the player's.
            launch { store.touchPrefs.collect { com.tmplayer.ui.components.Micro.haptics = it.haptics } }
        }
        // Measures how the app really draws, for Fast mode under Automatic and for Send logs.
        if (!safe && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            FrameWatch.install(this, facts, SettingsStore(this), backgroundScope)
        }
        // The setup's pictures are this app's drawables, which the shared :ui code cannot name.
        SetupImages.drawable = ::setupDrawable
        SetupImages.tour = ::tourDrawable
        // The PIN's waits run on time since boot, deep sleep included, which no date setting moves.
        com.tmplayer.data.PinClock.source = { android.os.SystemClock.elapsedRealtime() }
        // Before anything else that could throw: a crash reporter that starts after the crash is
        // worth nothing. It reads one flag off the disk on a background thread and stays inert
        // unless that flag is true, so no SDK is initialised and no endpoint is contacted on a
        // device where the viewer has not asked for this. Before the promo return too, which has
        // no Telegram in it, so the crash question can be tried in the fixture (CP102c), and the
        // review always runs, since MainActivity may be holding its shell back for its answer.
        if (CrashReports.available) {
            backgroundScope.launch {
                val enabled = runCatchingCancellable { SettingsStore(this@App).crashReportsNow() }.getOrDefault(false)
                val _ = runCatching { CrashReports.start(this@App, enabled) }
                val _ = runCatching { CrashReports.review(this@App, enabled) }
            }
        }
        // The isolated screenshot fixture must never open TDLib or touch a Telegram account.
        // BuildConfig is variant-specific, and the promo package is never part of a release APK.
        if (BuildConfig.APPLICATION_ID.endsWith(".promo")) return
        // Where downloads go (HX26): mirrored into a plain var so resolving a download's folder
        // never waits on a DataStore read, then an unfinished move from an earlier run (a kill, a
        // crash) is picked up and finished before the viewer could notice it never was.
        AndroidStorage.appContext = this
        backgroundScope.launch {
            val settings = SettingsStore(this@App)
            launch { settings.downloadRoot.collect { AndroidStorage.currentRoot = it } }
            AndroidStorage.currentRoot = settings.downloadRootNow()
            DownloadRelocation.resumePending(this@App, settings)
        }
        // Home as it was last built, read now so its first frame finds it in memory (HomeCache).
        // Before the added chats are followed: the folder book stands beside this file.
        com.tmplayer.data.HomeCache.file = java.io.File(filesDir, "home/home-cache.json")
        // The kids lock (CP57), read once here for every list of chats in the process.
        ChatGate.follow(SettingsStore(this))
        // The chats the viewer added (HX27), read once here for every list that browses.
        com.tmplayer.data.AddedChats.follow(SettingsStore(this))
        // The viewer's corrections to names and groups, read once here for every screen that
        // arranges a chat.
        com.tmplayer.data.VideoCorrections.follow(SettingsStore(this))
        // The pictures viewers chose as a video's poster ("Choose your own picture"): kept in the app's
        // own folder, per profile, never in a cache the system or "Clear pictures" may empty.
        com.tmplayer.platform.Background.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val _ = runCatching { com.tmplayer.data.CustomPosters.start(java.io.File(filesDir, "custom-posters"), SettingsStore(this@App)) }
        }
        // "Wrong title?" (N1): the one sender a process has, none without an inbox address in the
        // build. The pairs that waited for a connection are tried once, a minute after a normal start.
        com.tmplayer.data.TitleReports.install(SettingsStore(this).titleLedger, BuildConfig.LOG_UPLOAD_URL)
        if (!safe) com.tmplayer.data.TitleReports.flushSoon()
        // "Report a problem" and "Request a feature" written in the app (HX64), to the same inbox,
        // with the scrubbed log bundle when the viewer ticks it. A report that waited is tried once.
        // Screenshots on it (T3) are kept in a private folder beside the draft until they are sent; a TV
        // has no file picker, so its form only says to send them from the phone or the web.
        com.tmplayer.data.FeedbackReports.install(
            SettingsStore(this).feedbackDraft,
            BuildConfig.LOG_UPLOAD_URL,
            buildLogs = { com.tmplayer.ui.settings.logBundle(this).text },
            shotStore = com.tmplayer.data.FileFeedbackShots(java.io.File(filesDir, "feedback-shots")),
        )
        if (!safe) com.tmplayer.data.FeedbackReports.flushSoon()
        // "Ask when the app opens": the app is opened again once its last activity has left the
        // screen. Counted across activities, so the player starting in front of the browse screen
        // (and the browse screen stopping behind it) does not count as leaving.
        registerActivityLifecycleCallbacks(LockOnLeave())
        registerActivityLifecycleCallbacks(AwayTrim(backgroundScope, AwayTrim::giveBack))
        // Online subtitles: the build's OpenSubtitles key, the viewer's account in private files,
        // and the cache under the app's cache. A build without a key gets an instance that says
        // so (inBuild false), and nothing of the feature is drawn.
        OnlineSubtitles.current = OnlineSubtitles(
            apiKey = BuildConfig.OPENSUBTITLES_API_KEY,
            msoneKey = BuildConfig.MSONE_GATEWAY_KEY,
            store = OnlineSubtitlesStore(java.io.File(filesDir, "online/account.properties")),
            cache = SubtitleCache(java.io.File(cacheDir, "online-subtitles")),
            appVersion = BuildConfig.VERSION_NAME,
            // The picks are small and kept under files, not cache: the system may clear a cache (HX25).
            picks = com.tmplayer.online.SubtitlePicks(java.io.File(filesDir, "online/picks.json")),
        ).also { online -> backgroundScope.launch { val _ = runCatching { online.cache.prune() } } }
        // Sized against this device's heap before anything is cached. A stick and a phone are an
        // order of magnitude apart, and one fixed figure is wrong for both.
        val memory = (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
        Thumbnails.sizeFor(memory)
        // What a chat's grid keeps once it is left, and the shelves kept for a quick reopen, on the
        // same measure (Mi TV 2026-12-06: three chats left 21 MB of listings behind on a 160 MB heap).
        val tight = com.tmplayer.data.LowEndProbe.isMemoryTight(this)
        com.tmplayer.data.MediaItem.keepLongCaptions = !com.tmplayer.data.MemoryBudget.small(memory, tight)
        com.tmplayer.data.PageQueries.keptItems = com.tmplayer.data.MemoryBudget.keptGridItems(memory, tight)
        com.tmplayer.ui.browse.ShelfMemo.chats = com.tmplayer.data.MemoryBudget.keptShelves(memory, tight)
        com.tmplayer.ui.browse.ShelfMemo.maxItems = com.tmplayer.data.MemoryBudget.shelfItems(memory, tight)
        // Posters and overviews: the build's TMDB key, the switches in private files, the answers
        // and pictures under the app's cache. Off until the viewer turns it on in Settings.
        // Home's thumbnails by Telegram's stable id, drawn sharp on a cold start's first frame: in
        // the cache folder, so the system's cache clear takes them too (HomeThumbs, SP1).
        com.tmplayer.data.HomeThumbs.dir = cacheDir
        com.tmplayer.data.PieceHeadsDisk.attach(java.io.File(filesDir, "piece_heads"))
        com.tmplayer.data.HomeThumbs.capBytes = if (com.tmplayer.ui.theme.Motion.television) com.tmplayer.data.HomeThumbs.CAP_BYTES_TV else com.tmplayer.data.HomeThumbs.CAP_BYTES
        // The seek bar's own storyboard frames, kept while videos play (TP1): the cache folder too.
        com.tmplayer.data.PreviewStore.dir = cacheDir
        // Free up space's walks count what a file takes on the disk (Q2): a streamed video with
        // holes in it is as long as the whole video but holds only what was fetched.
        com.tmplayer.data.StorageLedger.allocated = { file -> android.system.Os.stat(file.path).st_blocks * 512L }
        // Sizes as the device's own settings write them, so the two can be compared (Q2).
        com.tmplayer.data.AndroidSizeText.install(this)
        // The lists from before a destructive sync answer, kept 30 days (HX96 review).
        com.tmplayer.data.SyncAnswerBackup.file = java.io.File(filesDir, "sync/before-answer.json")
        if (!safe) backgroundScope.launch { val _ = runCatching { com.tmplayer.data.HomeCache.preload() } }
        // And the chats opened most recently, so a cold start opens one of them at once (PageQueries).
        com.tmplayer.data.PageQueries.store = com.tmplayer.data.ChatGridDisk(java.io.File(filesDir, "home/chat-grids.json"))
        if (!safe) backgroundScope.launch { val _ = runCatching { com.tmplayer.data.PageQueries.preload() } }
        // The index of listed videos, for browsing across chats: nothing is read here.
        com.tmplayer.data.LibraryIndexDisk(java.io.File(filesDir, "home/library-index.txt")).install(
            if (com.tmplayer.data.LowEndProbe.isLowEnd(this) && com.tmplayer.data.FormFactor.isTv(this)) com.tmplayer.data.LibraryIndex.MAX_WEAK_TV else com.tmplayer.data.LibraryIndex.MAX,
        )
        // Every store that keeps a profile's data is open now (HX88, review LOW 1): the first sweep
        // of a removed profile's folders may clear its keys and cache files from all of them.
        SettingsStore(this)
        com.tmplayer.data.WatchedStore(this)
        com.tmplayer.data.BookmarkStore(this)
        com.tmplayer.data.Accounts.storesRegistered()
        // A profile's PIN (HX88): locked again on a switch, the app lock and a long absence, and
        // then its cards come off the TV's home screen, so nothing of it shows outside the app.
        com.tmplayer.data.ProfileUnlock.install()
        // Every notification and the cast's media session follow the open profile's lock (HX88).
        com.tmplayer.data.ProfileNotifications.follow(this, backgroundScope)
        // Its first value too: a cold start with the profile already locked (the process was
        // killed) clears what an earlier run left on the launcher.
        // The launcher's last chat shortcut follows the same lock (WP-42): off the moment anything hides it.
        if (!com.tmplayer.data.FormFactor.isTv(this)) com.tmplayer.data.LauncherShortcuts.follow(this, backgroundScope)
        if (com.tmplayer.data.FormFactor.isTv(this)) {
            com.tmplayer.data.OutsideSurfaces.follow(backgroundScope) {
                val _ = runCatchingCancellable { com.tmplayer.data.TvChannelsPublisher.clearPrograms(this@App) }.logFailure("App", "clearPrograms")
                val _ = runCatching { com.tmplayer.data.WatchNextPublisher.clearAll(this@App) }
            }
        }
        if (com.tmplayer.data.FormFactor.isTv(this)) {
            backgroundScope.launch {
                com.tmplayer.data.ChatGate.gated(kotlinx.coroutines.flow.flowOf(Unit)) { _, allowed -> allowed }.collect { allowed ->
                    val _ = runCatchingCancellable { com.tmplayer.data.WatchNextPublisher.screen(this@App, allowed) }.logFailure("App", "screen Play next")
                }
            }
        }
        OnlineMetadata.current = OnlineMetadata(
            buildKey = BuildConfig.TMDB_API_KEY,
            store = MetadataStore(java.io.File(filesDir, "online/metadata.properties")),
            cache = MetadataCache(java.io.File(cacheDir, "online-metadata")),
            appVersion = BuildConfig.VERSION_NAME,
            omdbProxyUrl = BuildConfig.OMDB_PROXY_URL,
            // Not Locale.getDefault(): with a per-app language it says the app's, so Spain's viewer would read as Latin American.
            deviceTag = { deviceTag ?: AppLocales.system(this).firstOrNull().orEmpty().also { deviceTag = it } },
        ).also { metadata -> if (!safe) backgroundScope.launch { val _ = runCatching { metadata.warmUp() }; val _ = runCatching { metadata.cache.prune() } } }
        // The intros the viewer marked in the player, kept here and sent nowhere.
        com.tmplayer.online.UserSkipMarks.open(com.tmplayer.online.FileSkipMarks(java.io.File(filesDir, "online/skip-marks.json")))
        Thumbnails.connectivity = NetworkMonitor
        // Under Android's Data Saver no picture is fetched for a card that is not on screen yet.
        com.tmplayer.online.Turns.saveData = dataSaver(getSystemService(android.net.ConnectivityManager::class.java))
        // Resume on other devices (ResumeSync): the shared watched file, the line's metered state for
        // Save mobile data, and whether this is a TV, where that switch holds nothing back.
        com.tmplayer.data.ResumeSync.install(
            watched = com.tmplayer.data.WatchedStore(this),
            connectivity = NetworkMonitor,
            television = com.tmplayer.data.FormFactor.isTv(this),
            appVersion = BuildConfig.VERSION_NAME,
            bookmarks = com.tmplayer.data.BookmarkStore(this),
            lowEnd = (getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true,
            // The name the viewer gave the device (Android 7.1 and later), else its model: what the
            // other devices call it when they ask which lists to keep (HX96). Never more than that.
            deviceName = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N_MR1) {
                    android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME)
                } else {
                    null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL.orEmpty(),
        )
        NetworkMonitor.start(this)
        // TDLib takes a moment to open its database; starting here means the login screen is
        // already showing a QR code by the time the user has finished reading the first line.
        com.tmplayer.platform.KeptLog.tdlibVerbosity = com.tmplayer.data.TdlibWarnings.levelFor(BuildConfig.BUILD_TYPE)
        com.tmplayer.platform.KeptLog.tdlibTags = com.tmplayer.data.TdlibWarnings.tagsFor(BuildConfig.BUILD_TYPE)
        Td.start(this)
        // Which pictures this device plays smoothly (HX2): the copy chooser and the player ask it.
        com.tmplayer.player.DeviceDecode.start(this)
        // Settings, Playback, Advanced, frame-rate matching: followed for the life of the process, so
        // the player (which cannot wait for a disk read) and a backup restore both see the setting.
        backgroundScope.launch {
            val _ = runCatchingCancellable { SettingsStore(this@App).frameRateMatching.collect { com.tmplayer.player.FrameRateMatch.enabled = it } }
        }
        // The half copies a killed move left in Downloads, which nothing else removes. The time is
        // taken now, before this run can have started a copy of its own.
        val startedAt = System.currentTimeMillis()
        if (!safe) backgroundScope.launch {
            val _ = runCatchingCancellable { com.tmplayer.data.AndroidStorage.sweepParts(this@App, SettingsStore(this@App), startedAt) }.logFailure("App", "sweepParts")
        }
        // "Remove after watching". Here, for the life of the process, rather than on a screen or in
        // the player: a video is marked watched from the grid, from the player's own button and by
        // the player reaching the end, and all three write the one list this reads.
        backgroundScope.launch {
            val settings = SettingsStore(this@App)
            RemoveAfterWatching(
                enabled = settings.removeAfterWatching,
                watched = WatchedStore(this@App).watched,
                downloads = { settings.downloadsNow() },
                delete = { LocalDownloads.deleteAnyKind(settings, it) },
            ).run()
        }
        // A downloaded video brings its chat subtitle along, and takes it away when it is removed.
        if (!safe) backgroundScope.launch {
            val settings = SettingsStore(this@App)
            com.tmplayer.data.DownloadSubtitles(
                picks = com.tmplayer.online.FileSubtitlePicks(java.io.File(filesDir, "online/file-picks.json")),
                records = { settings.downloadsNow() },
                preferences = { settings.trackPreferencesNow() },
                uiLanguage = { com.tmplayer.i18n.Translator.messages.tag },
                online = { keys -> com.tmplayer.online.OnlineSubtitles.current?.picks?.recall(keys) != null },
            ).follow(settings.downloadHistory)
        }
        // Smart downloads (WP-83): the next episodes of the shows that asked, on a mark, a network
        // change or a switch; nothing by itself, and not in safe mode. Phone and tablet only for
        // now: a TV has no switch for it, so a phone's list restored there keeps nothing.
        if (!safe && !com.tmplayer.data.FormFactor.isTv(this)) { val _ = runCatching { com.tmplayer.ui.browse.KeepNextDownloads.start(this) }.logFailure("App", "KeepNextDownloads.start") }
        // The checks a phone makes while the app is closed (new videos in starred chats, the
        // sponsor reminder), scheduled or cancelled to match the settings.
        if (!safe) backgroundScope.launch { val _ = runCatching { com.tmplayer.data.BackgroundChecks.schedule(this@App) } }
        // The Continue watching home screen widget (phone only), kept current while the app runs and
        // a widget is placed: at most one redraw a minute, nothing read with none placed.
        if (!safe) com.tmplayer.widget.ContinueWidgetFollower.start(this, backgroundScope)
        // Kept off the launch path: the storage ceiling is about tomorrow's disk, not this frame,
        // and TDLib has a database to open first. Waits for an authorized session, so on a device
        // nobody has signed into yet it never runs.
        backgroundScope.launch {
            Td.awaitAuthorizedSession()
            delay(CACHE_TRIM_DELAY_MS)
            Td.trimStorage()
            // The videos, which the trim above cannot touch because it cannot tell a download
            // from a cache. This can. See [WatchCache.sweep].
            val _ = runCatching { WatchCache.sweep(this@App) }
        }
    }

    /** Locks [AppLockSession] when no activity of this app is started any more. */
    private class LockOnLeave : ActivityLifecycleCallbacks {
        private var started = 0
        private val players = mutableSetOf<android.app.Activity>()

        override fun onActivityStarted(activity: android.app.Activity) {
            if (activity is com.tmplayer.player.PlayerActivity) players += activity
            // Back after more than a minute away: the open profile's PIN is asked again (HX88).
            if (started == 0) com.tmplayer.data.ProfileUnlock.onForeground()
            // Back after more than two minutes away: the Chats page is on All chats and All again.
            // Counted across activities, so watching in the player's is not being away.
            if (started == 0) com.tmplayer.ui.browse.ChatPageVisit.app.appBack()
            started++
            inFront = true
            // A cast's keep-alive Android refused to start while the app was away starts now (Q4).
            com.tmplayer.cast.AndroidKeepAlive.holders.onForeground()
            // The automatic update's wait for an idle app is called off (HX5).
            com.tmplayer.data.AutoUpdater.onForeground()
            // Back in view: TDLib reopens a line it lost in the background at once (Td).
            Td.onForegroundChanged(true)
            // A sync held back while the app was away (a low end device) goes on now.
            com.tmplayer.data.ResumeSync.setForeground(true)
            // Posters waiting out a source's pause ask again only while the app is in view.
            com.tmplayer.online.OnlineMetadata.current?.setForeground(true)
        }

        override fun onActivityStopped(activity: android.app.Activity) {
            players -= activity
            started = (started - 1).coerceAtLeast(0)
            inFront = started > 0
            // The Chats visit ends with the main window, though the small window keeps the app started.
            val playerOver = players.any { android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N || !it.isInPictureInPictureMode }
            if (chatsVisitEndsOnStop(activity is MainActivity, activity.isChangingConfigurations, playerOver)) {
                com.tmplayer.data.ChatsUnlock.lock()
            }
            // A rotation stops and starts the same activity; it is not the app being left.
            if (started == 0 && !activity.isChangingConfigurations) {
                com.tmplayer.data.ProfileUnlock.onBackground()
                com.tmplayer.ui.browse.ChatPageVisit.app.appLeft()
                AppLockSession.lock()
                // Settings' gate, and what a PIN was given for, go whatever the lock's options
                // (SEC-03): with "ask when the app opens" off the lock above changes nothing.
                com.tmplayer.data.SettingsUnlock.appLeft()
                Td.onForegroundChanged(false)
                com.tmplayer.data.ResumeSync.setForeground(false)
                com.tmplayer.online.OnlineMetadata.current?.setForeground(false)
                // With "Install updates by itself" on, one look a few minutes from now (HX5).
                com.tmplayer.data.AutoUpdater.onBackground(activity.applicationContext)
            }
        }

        override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
        override fun onActivityResumed(activity: android.app.Activity) = com.tmplayer.ui.browse.ChatPageVisit.app.resumed()
        override fun onActivityPaused(activity: android.app.Activity) = Unit
        override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: android.app.Activity) = Unit
    }

    /** The system out of memory altogether: everything [onTrimMemory] gives back at its last level. */
    @Deprecated("Android's own call, still made on the versions TMPlayer runs on")
    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(TRIM_MEMORY_COMPLETE)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The bitmap cache gives back without losing anything. On a low-end device (2 GB phone,
        // 1 GB stick) all of it from RUNNING_LOW up, with the answers kept for Home's shelves and
        // the chat grids that nobody asked for in the last minute ([com.tmplayer.data.MemoryTrim]);
        // what is on screen stays, and the rest is asked again when next needed. A 32-bit process
        // on about 2 GB is treated the same (TMP-8H4B, [com.tmplayer.data.LowEndDevice.tightMemory]).
        val lowEnd = com.tmplayer.data.LowEndProbe.isMemoryTight(this)
        Thumbnails.trim(level, lowEnd)
        if (com.tmplayer.data.MemoryTrim.of(level, lowEnd).dropIdleQueries) {
            val _ = runCatching {
                com.tmplayer.data.PageQueries.cache.dropIdle(com.tmplayer.data.MemoryTrim.IDLE_QUERY_MS)
                com.tmplayer.data.ChatVideoCount.forgetExpired()
            }
            // The shelves kept for a quick reopen are laid out again when next opened.
            com.tmplayer.ui.browse.ShelfMemo.clear()
        }
        // The system running short while the app is in front is the struggle the one-time hint
        // is for (CP68); the shell decides whether there is anything to offer.
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            com.tmplayer.data.DeviceFitHint.raise()
        }
    }

    companion object {
        /**
         * For work that has to finish even as a screen is going away (saving where playback
         * stopped, trimming the cache), where a lifecycle scope would be cancelled too early.
         */
        val backgroundScope: CoroutineScope = com.tmplayer.platform.Background.scope

        /**
         * Whether one of this app's activities is on screen, for the background checks: a new
         * videos or sponsor notification is not posted over the app itself.
         */
        @Volatile
        var inFront: Boolean = false
            private set

        /** Long enough to be past the first screen and whatever it wanted off the disk. */
        private const val CACHE_TRIM_DELAY_MS = 20_000L
    }
}

/**
 * The picture of a setup answer: a cropped, marked shot of the part of the app it changes. A
 * television gets its own (dark, as a television mostly is); a phone gets light or dark to match
 * the theme. The storage step draws its own picture, so it has none.
 */
private fun setupDrawable(choice: SetupChoice, tv: Boolean, dark: Boolean): Int = when (choice) {
    SetupChoice.PostersOn -> when {
        tv -> R.drawable.setup_posters_on_tv
        dark -> R.drawable.setup_posters_on_dark
        else -> R.drawable.setup_posters_on
    }
    SetupChoice.PostersOff -> when {
        tv -> R.drawable.setup_posters_off_tv
        dark -> R.drawable.setup_posters_off_dark
        else -> R.drawable.setup_posters_off
    }
    SetupChoice.KeepWhilePlaying, SetupChoice.LowStorage, SetupChoice.SaveData, SetupChoice.NoLimits,
    SetupChoice.ApplyRecommended, SetupChoice.NotNow -> 0
}

/**
 * A quick tour page's picture (CP69), named in full so resource shrinking keeps each one. The phone
 * player has a dark look of its own, so its light and dark pictures are the same shot. The TV home
 * screen row is a television page only.
 */
private fun tourDrawable(page: TourPage, tv: Boolean, dark: Boolean): Int = when (page) {
    TourPage.Videos -> when {
        tv -> R.drawable.tour_videos_tv
        dark -> R.drawable.tour_videos_dark
        else -> R.drawable.tour_videos
    }
    TourPage.Home -> when {
        tv -> R.drawable.tour_home_tv
        dark -> R.drawable.tour_home_dark
        else -> R.drawable.tour_home
    }
    TourPage.Player -> when {
        tv -> R.drawable.tour_player_tv
        dark -> R.drawable.tour_player_dark
        else -> R.drawable.tour_player
    }
    TourPage.Controls -> when {
        tv -> R.drawable.tour_controls_tv
        dark -> R.drawable.tour_controls_dark
        else -> R.drawable.tour_controls
    }
    TourPage.Downloads -> when {
        tv -> R.drawable.tour_downloads_tv
        dark -> R.drawable.tour_downloads_dark
        else -> R.drawable.tour_downloads
    }
    TourPage.TvHome -> if (tv) R.drawable.tour_tvhome_tv else 0
    TourPage.Settings -> when {
        tv -> R.drawable.tour_settings_tv
        dark -> R.drawable.tour_settings_dark
        else -> R.drawable.tour_settings
    }
}

/** Whether Android's Data Saver holds this app, read at most once a minute. */
private fun dataSaver(connectivity: android.net.ConnectivityManager?): () -> Boolean {
    var readAt = -60_000L
    var on = false
    return {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - readAt >= 60_000L) {
            readAt = now
            on = runCatching { connectivity?.restrictBackgroundStatus }.getOrNull() ==
                android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }
        on
    }
}
