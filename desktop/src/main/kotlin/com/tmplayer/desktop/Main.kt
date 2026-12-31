package com.tmplayer.desktop

import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.OnlineSubtitlesStore
import com.tmplayer.online.SubtitleCache
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import com.tmplayer.data.RemoveAfterWatching
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.ThemeChoice
import com.tmplayer.desktop.os.AppExit
import com.tmplayer.desktop.os.ClassArchive
import com.tmplayer.desktop.os.DesktopLog
import com.tmplayer.desktop.os.DesktopTransferNotifier
import com.tmplayer.desktop.os.FirstPaint
import com.tmplayer.desktop.os.NativeFullscreen
import com.tmplayer.desktop.os.NonReparentingWm
import com.tmplayer.desktop.os.NativeInventory
import com.tmplayer.desktop.os.SingleInstance
import com.tmplayer.desktop.os.StartupFailure
import com.tmplayer.desktop.os.SystemQuit
import com.tmplayer.desktop.os.MacMenuBar
import com.tmplayer.desktop.os.fromMenu
import com.tmplayer.desktop.os.WindowMemory
import com.tmplayer.desktop.os.WindowsTitleBar
import com.tmplayer.desktop.os.UndecoratedFrame
import com.tmplayer.desktop.os.WindowChromeMode
import com.tmplayer.desktop.ui.LocalWindowChrome
import com.tmplayer.desktop.ui.ResizeEdges
import com.tmplayer.desktop.ui.WindowChrome
import com.tmplayer.desktop.ui.WindowControlsFallback
import com.tmplayer.ui.theme.Tone
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.tmplayer.desktop.ui.DesktopShell
import com.tmplayer.desktop.ui.ShellState
import com.tmplayer.i18n.Translator
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.platform.Background
import com.tmplayer.ui.components.AppLogo
import com.tmplayer.ui.components.LocalStartArt
import com.tmplayer.ui.components.RESTING
import com.tmplayer.ui.components.StartArt
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.TmSchemes
import com.tmplayer.desktop.ui.ProvideFocusVisibility
import com.tmplayer.desktop.ui.idleCursor
import com.tmplayer.desktop.ui.WindowDropKind
import com.tmplayer.desktop.ui.trackFocusVisibility
import com.tmplayer.desktop.ui.windowDropTarget
import com.tmplayer.ui.theme.rememberUiScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

import java.util.Locale
import kotlin.system.exitProcess

private const val QUIT_GRACE_MS = 3_000L

/** Past the start's loader (StartFill). */
private const val LOADER_GONE_MS = 2_000L

/** The loader goes on from the splash's slider, on the page's own ground so only the page fades in. */
private val desktopStartArt = StartArt(sliderFrom = RESTING)

/** How long a fullscreen change is given to land before the window asks for the keyboard again. */
private const val FULLSCREEN_SETTLE_MS = 250L

fun main(args: Array<String>) {
    // First of all, before anything can create AWT's toolkit: a screen reader bridge named in the
    // user's Java settings that this runtime lacks would end the app there (Sentry 4M).
    com.tmplayer.desktop.os.AssistiveTechnologyGuard.apply()
    // The splash is up already (`-splash`): neither of the runs with no window keeps it.
    if (args.any(SelfTest::matches) || args.firstOrNull() == com.tmplayer.desktop.trailer.CefProbe.ARG) FirstPaint.closeSplash()
    // Loads every native library, reports, exits: no window, no second instance check.
    args.firstOrNull(SelfTest::matches)?.let { exitProcess(SelfTest.run(it)) }
    // The trailer player's start, tried in a child process first (trailer/CefProbe): no window.
    if (args.firstOrNull() == com.tmplayer.desktop.trailer.CefProbe.ARG) exitProcess(com.tmplayer.desktop.trailer.CefProbe.child(args))
    com.tmplayer.data.PerfLog.processStart
    // -PtmSupport=off (BuildInfo.SUPPORT_ENABLED) turns every support surface off, as in the app.
    com.tmplayer.data.SupportReminder.asking = BuildInfo.SUPPORT_ENABLED
    com.tmplayer.data.SupportReminder.links = BuildInfo.SUPPORT_ENABLED
    com.tmplayer.data.SupportReminder.notify = BuildInfo.SUPPORT_ENABLED
    // Before the first window: sway and its kind never reparent, which AWT has to be told.
    NonReparentingWm.applyIfNeeded()
    // A fractional output scale on sway and kin: an unscaled X server of our own (see XwaylandSatellite).
    com.tmplayer.desktop.os.XwaylandSatellite.applyIfNeeded()
    // A Mac's menu bar goes to the top of the screen only when AWT is told before it starts.
    com.tmplayer.desktop.os.MacMenu.beforeAwt()
    // Linux fractional scale for X11/XWayland, also before AWT loads (see LinuxScale).
    com.tmplayer.desktop.os.LinuxScale.applyIfNeeded()
    // TDLib's Windows DLL needs the C++ runtime; take the bundled JVM's copy (see WindowsRuntime).
    WindowsRuntime.preload()
    // TDLib's macOS build needs OpenSSL 3, which the app carries (see MacOpenSsl). A failure here
    // shows as TDLib's own load error at sign in, which names the library.
    val _ = runCatching { MacOpenSsl.preload() }
    // A second launch hands its arguments (a pressed Windows toast's tmplayer: link, later tg:
    // links) to the first and leaves.
    var raise: () -> Unit = {}
    // `--tv`, `--desktop`, `--fullscreen` (plan 8.7): the layout and full screen for this run.
    val launch = com.tmplayer.desktop.ui.LaunchOptions.parse(args.toList())
    val handedOver: (List<String>) -> Unit = { forwarded ->
        java.awt.EventQueue.invokeLater {
            raise()
            // A media PC's autostart that finds TMPlayer already open: its layout, in this window.
            com.tmplayer.desktop.ui.LaunchOptions.parse(forwarded).layout?.let { com.tmplayer.desktop.ui.BigScreen.override = it }
            // The launcher's actions (Continue watching, Downloads, Search) open their page in this window.
            com.tmplayer.desktop.ui.LaunchOptions.parse(forwarded).go?.let { com.tmplayer.desktop.ui.LaunchGo.pending.value = it }
            com.tmplayer.desktop.os.ToastPresses.handle(forwarded)
        }
    }
    if (!SingleInstance.acquire(args.toList(), handedOver)) return
    // On this thread and before any other is started: the window is named after whoever is first
    // to make the toolkit, and the launcher matches that name (see WindowClass).
    com.tmplayer.desktop.os.WindowClass.claim()
    // Windows only: the installer changes the jars' times (see ClassArchive).
    if (com.tmplayer.desktop.os.OsInfo.isWindows) {
        Thread({ com.tmplayer.desktop.os.ClassArchive.fixJarTimes() }, "jar-times").start()
    }
    // Only the first instance, so a second launch never rotates the log of the one running.
    DesktopLog.install(java.io.File(DesktopPaths.dataDir, "logs"))
    // A crash in native code reaches no handler below: the next start copies where it was to the log.
    Thread({ NativeCrashNote.report() }, "native-crash-note").apply { isDaemon = true }.start()
    // An uncaught exception is written down while crash reports are off, to be offered on the next
    // start; before StartupFailure, whose handler runs this one first (DesktopCrashReports).
    DesktopCrashReports.watch(java.io.File(DesktopPaths.dataDir, "crash"))
    // Two runs in a row that crashed soon after opening: this one opens on Chats, not Home (HX8).
    val crashLoop = com.tmplayer.data.CrashLoop(java.io.File(DesktopPaths.dataDir, "crash/early.txt"))
    val openOnChats = crashLoop.looping()
    if (openOnChats) System.err.println("W/Crash: crashed soon after opening twice in a row; opening on Chats rather than Home")
    run {
        val startedAt = System.nanoTime()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            crashLoop.note((System.nanoTime() - startedAt) / 1_000_000)
            previous?.uncaughtException(thread, error)
        }
        // Up long enough: the crashes before this run are forgotten.
        Thread({
            val _ = runCatching { Thread.sleep(com.tmplayer.data.CrashLoop.EARLY_MS) }
            crashLoop.clean()
        }, "crash-loop-clean").apply { isDaemon = true }.start()
    }
    // Windows 11 dynamic refresh, before the first window; off unless switched on (WindowsRefresh).
    val _ = runCatching { com.tmplayer.desktop.os.WindowsRefresh.optOut() }
    SystemQuit.install()
    // The system's theme and accessibility, read beside the start rather than in front of the window.
    Thread({ com.tmplayer.desktop.os.SystemAppearance.dark }, "look-ahead-theme").apply { isDaemon = true }.start()
    Thread({ com.tmplayer.desktop.os.SystemAccessibility.reading }, "look-ahead-accessibility").apply { isDaemon = true }.start()
    // Until the window is up, an error ends the launch out loud instead of leaving a process with
    // no window that holds the single instance lock (see StartupFailure).
    StartupFailure.install()
    try {
        // TDLib first: it opens its database on its own threads, and the settings read below is
        // the first of the process, about a tenth of a second of class loading and disk that the
        // database no longer waits behind. A failure in it is caught and shown at sign in, and
        // [DesktopCrashReports.watch] above already writes down anything uncaught.
        // The profile list (HX88) first: TDLib and every store open the open profile's folders and keys.
        com.tmplayer.data.Accounts.open(java.io.File(DesktopPaths.dataDir, "accounts"))
        Td.start(DesktopPaths, desktopDeviceInfo(), desktopCredentials())
        DesktopPaths.unusableRoot?.let {
            com.tmplayer.platform.Logger.w("Main", "storage location ${it.path} cannot be used now; this run uses the default folders")
        }
        // The crash reports switch next, so whatever fails from here on can be reported, and a
        // crash left from the last run is sent or asked about before anything else is built.
        DesktopCrashReports.launch(DesktopServices.settings)
        // A background job that throws is logged and reported (switch on), never left to the thread (HX10).
        com.tmplayer.platform.JobFailures.report = DesktopCrashReports::handled
        // `-Dtmplayer.crashAtStart=true`: a launch that fails before the window, for testing that.
        DesktopCrashReports.crashAtStartIfAsked()
        // For the log only, and about 60 ms of resource lookups and JNA's loading on a cold start:
        // off the thread that has the window to build.
        Background.scope.launch { val _ = runCatching { NativeInventory.log() } }
        // Warm bundled CJK/Indic/Arabic fallback fonts off the AWT EDT so frame 1 never stalls on font discovery.
        com.tmplayer.ui.theme.warmFallbackFonts()
        OnlineSubtitles.current = desktopOnlineSubtitles()
        com.tmplayer.desktop.player.ChatSubtitleMemory.current = desktopChatSubtitleMemory()
        val settings = DesktopServices.settings
        // The interface size for a viewer who never chose one, from the screen (see UiScale.forScreen).
        settings.unchosenUiScale = unchosenUiScale()
        // Home as it was last built, read now so its first frame finds it in memory (HomeCache).
        // Before the added chats are followed: the folder book stands beside this file.
        com.tmplayer.data.HomeCache.file = java.io.File(DesktopPaths.dataDir, "home-cache.json")
        // The kids lock (CP57), read once here for every list of chats in the process.
        com.tmplayer.data.ChatGate.follow(settings)
        // The chats the viewer added (HX27), read once here for every list that browses.
        com.tmplayer.data.AddedChats.follow(settings)
        Background.scope.launch { desktopDownloadSubtitles(settings).follow(settings.downloadHistory) }
        // The viewer's corrections to names and groups, for every screen that arranges a chat.
        com.tmplayer.data.VideoCorrections.follow(settings)
        // The pictures viewers chose as a video's poster, in the app's own data folder, per profile.
        com.tmplayer.platform.Background.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val _ = runCatching { com.tmplayer.data.CustomPosters.start(java.io.File(DesktopPaths.dataDir, "custom-posters"), settings) }
        }
        // "Wrong title?" (N1): the process's sender, none without an inbox address in the build.
        com.tmplayer.data.TitleReports.install(settings.titleLedger, BuildInfo.LOG_UPLOAD_URL)
        com.tmplayer.data.TitleReports.flushSoon()
        // "Report a problem" and "Request a feature" written in the app (HX64), to the same inbox,
        // with the scrubbed log bundle when the viewer ticks it. A report that waited is tried once.
        // Screenshots on it (T3) are kept in a folder of their own beside the draft, until they are sent.
        com.tmplayer.data.FeedbackReports.install(
            settings.feedbackDraft,
            BuildInfo.LOG_UPLOAD_URL,
            buildLogs = { com.tmplayer.desktop.ui.SendLogs.bundleText() },
            shotStore = com.tmplayer.data.FileFeedbackShots(java.io.File(DesktopPaths.dataDir, "feedback-shots")),
        )
        com.tmplayer.data.FeedbackReports.flushSoon()
        OnlineMetadata.current = desktopOnlineMetadata()
        // The intros the viewer marked in the player, kept here and sent nowhere.
        com.tmplayer.online.UserSkipMarks.open(com.tmplayer.online.FileSkipMarks(java.io.File(DesktopPaths.dataDir, "skip-marks.json")))
        // Home's thumbnails by Telegram's stable id, drawn sharp on a cold start's first frame (HomeThumbs, SP1).
        com.tmplayer.data.HomeThumbs.dir = DesktopPaths.cacheDir
        com.tmplayer.data.PieceHeadsDisk.attach(java.io.File(DesktopPaths.dataDir, "piece-heads"))
        // The seek bar's own storyboard frames, kept while videos play (TP1).
        com.tmplayer.data.PreviewStore.dir = DesktopPaths.cacheDir
        // The lists from before a destructive sync answer, kept 30 days (HX96 review).
        com.tmplayer.data.SyncAnswerBackup.file = java.io.File(DesktopPaths.dataDir, "sync-before-answer.json")
        Background.scope.launch { val _ = runCatching { com.tmplayer.data.HomeCache.preload() } }
        // And the chats opened most recently, so a cold start opens one of them at once (PageQueries).
        com.tmplayer.data.PageQueries.store = com.tmplayer.data.ChatGridDisk(java.io.File(DesktopPaths.dataDir, "chat-grids.json"))
        Background.scope.launch { val _ = runCatching { com.tmplayer.data.PageQueries.preload() } }
        // The index of listed videos, for browsing across chats: nothing is read here.
        com.tmplayer.data.LibraryIndexDisk(java.io.File(DesktopPaths.dataDir, "library-index.txt")).install()
        // Every store that keeps a profile's data is open now (HX88, review LOW 1): the first sweep
        // of a removed profile's folders may clear its keys and cache files from all of them.
        DesktopServices.watched
        DesktopServices.bookmarks
        com.tmplayer.data.Accounts.storesRegistered()
        // A profile's PIN (HX88): locked again on a switch, the app lock and a long absence (the
        // window minimised or hidden for more than a minute, WindowPresence).
        com.tmplayer.data.ProfileUnlock.install()
        // The system's notifications and media controls follow the open profile's lock (HX88).
        com.tmplayer.desktop.os.ProfileOutside.follow(Background.scope)
        // What an earlier run was in the middle of comes back paused, once there is an account to
        // ask TDLib about.
        // A storage move a crash or a kill cut short is finished first: it needs the settings store
        // and the disk, not TDLib, which is already starting over the new folders.
        Background.scope.launch { val _ = runCatchingCancellable { DesktopStorage.relocation.resumePending() } }
        // The UI language: the Settings choice, else the system's, else English. The en-XA
        // pseudo-locale is for development runs only (-Dtmplayer.pseudo=true).
        Translator.pseudoEnabled = System.getProperty("tmplayer.pseudo") == "true"
        // Development runs built with -PtmDevTools: the debug "No poster only" switch (app/src/dev/shared).
        if (System.getProperty("tmplayer.dev") == "true") {
            runCatching { Class.forName("com.tmplayer.dev.NoPosterDebug").getMethod("install").invoke(null) }
        }
        Background.scope.launch {
            settings.language.collect { saved -> Translator.select(saved, listOf(Locale.getDefault().toLanguageTag())) }
        }
        // The picture size is automatic here too: a computer is short of memory only by an older
        // choice a backup carried.
        // Pictures are decoded at full size here and the carousel's can be a 4K screen wide (33 MB
        // decoded), past the phone's cap: a sixth of the heap, between 64 and 256 MB.
        com.tmplayer.data.Thumbnails.budget(DesktopServices.pictureBudgetBytes())
        // Fast mode, from this computer's facts and what was measured; it also picks the picture size.
        com.tmplayer.desktop.os.DesktopFastMode.shared.follow(Background.scope, settings)
        // 18+ videos: the profile's blur setting and Telegram's own option, read for every card (LG7).
        Background.scope.launch { com.tmplayer.ui.components.SensitiveGate.follow(settings) }
        // In Low storage mode the stream warm-up brings the head and the index only
        // ([com.tmplayer.player.StreamWarmup]). Allowed once the setting is known.
        Background.scope.launch {
            settings.lowStorageMode.collect { low ->
                com.tmplayer.player.StreamWarmup.lowStorage = { low }
                com.tmplayer.player.StreamWarmup.unmetered = {
                    !DesktopConnectivity.metered.value && DesktopConnectivity.canTryInternet()
                }
                com.tmplayer.player.StreamWarmup.queueRead = { com.tmplayer.data.OfflineDownloads.rowsOwner == it }
                com.tmplayer.player.StreamWarmup.allowed = { true }
            }
        }
        // Animations and effects; the system's animations off wins (WP-50).
        com.tmplayer.desktop.ui.SystemDefaults.followEffects(Background.scope, settings)
        com.tmplayer.desktop.ui.SystemDefaults.followBlur(Background.scope, settings)
        // `-Dtmplayer.lowend=true`: the low-end verdict, short of storage, for checking the card and the step.
        if (System.getProperty("tmplayer.lowend") == "true") {
            com.tmplayer.data.DeviceFitOverride.forced = com.tmplayer.data.DeviceFit(shortOfMemory = false, shortOfStorage = true)
        }
        // Each time a profile's client is signed in (the launch, a switch, a sign in after Add
        // account, HX88): its own queue, paused. Restore is safe to run twice.
        Background.scope.launch {
            Td.auth.map { it == com.tmplayer.data.AuthState.Ready }.distinctUntilChanged().collect { ready ->
                if (ready) { val _ = runCatching { DesktopServices.downloads.restore() } }
            }
        }
        // "Remove after watching", for the life of the process: the grid, the player's button and the
        // player reaching the end all write the one watched list this reads.
        Background.scope.launch {
            RemoveAfterWatching(
                enabled = settings.removeAfterWatching,
                watched = DesktopServices.watched.watched,
                downloads = { settings.downloadsNow() },
                delete = { DownloadIndex.delete(settings, it) },
            ).run()
        }
        DesktopUpdates.configure()
        // Before anything can rewrite desktop.properties, which would drop the old update keys.
        Background.scope.launch { val _ = runCatchingCancellable { DesktopUpdates.migrate(DesktopServices.prefs, settings) } }
        // Compose would end the process itself once the last window closes, with System.exit, which on
        // Linux can hang for good (see AppExit). It returns here instead, and AppExit ends it.
        // Who draws minimize, maximize and close: Windows gets an undecorated window with the app's
        // own buttons, a tiling Linux window manager gets the app's close and fullscreen buttons
        // over its plain window, everything else keeps the system's title bar (WindowChromeMode).
        // The Layout setting before the first frame, so a television never sees the desktop's
        // layout drawn first, then followed as Settings changes it.
        com.tmplayer.desktop.ui.BigScreen.layout = DesktopServices.prefs.now.layout
        com.tmplayer.desktop.ui.BigScreen.override = launch.layout
        launch.go?.let { com.tmplayer.desktop.ui.LaunchGo.pending.value = it }
        Background.scope.launch {
            DesktopServices.prefs.state.collect { com.tmplayer.desktop.ui.BigScreen.layout = it.layout }
        }
        val startFullscreen = launch.fullscreen ?: DesktopServices.prefs.now.startFullscreen
        com.tmplayer.platform.Logger.i("Main", "layout: ${com.tmplayer.desktop.ui.BigScreen.effective}, full screen at start: $startFullscreen")
        val chromeMode = WindowChromeMode.current(DesktopServices.prefs.now.systemTitleBar)
        com.tmplayer.platform.Logger.i("Main", "window buttons: $chromeMode")
        val undecorated = chromeMode == WindowChromeMode.Custom
        // A touchpad's sideways swipe on Linux is a sideways scroll, not the mouse's Back button.
        com.tmplayer.desktop.os.X11SideScroll.install()
        // The theme the window opens in, so a chosen light one is not drawn dark first.
        val firstTheme = runBlocking { withTimeoutOrNull(500) { settings.themeChoice.first() } } ?: ThemeChoice.Default
        val firstPureBlack = runBlocking { withTimeoutOrNull(500) { settings.pureBlack.first() } } ?: false
        val systemDark = com.tmplayer.desktop.os.SystemAppearance.dark.value
        val firstGround = TmSchemes.of(
            firstTheme.isDark(systemDark),
            com.tmplayer.data.pureBlackGround(firstTheme, firstPureBlack, systemDark),
        ).background.toArgb()
        FirstPaint.holdSplash()
        application(exitProcessOnExit = false) {
            val windowState = remember { WindowMemory.load() }
            LaunchedEffect(windowState) { WindowMemory.follow(windowState) }
            // Sleep or a locked screen ends what a PIN opened, with or without a player.
            DisposableEffect(Unit) {
                val watch = com.tmplayer.desktop.os.SleepWatch.start { event ->
                    javax.swing.SwingUtilities.invokeLater { com.tmplayer.desktop.os.lockWhenAway(event) }
                }
                onDispose { watch.close() }
            }
            // The window's state is the open profile's (HX88): a switch builds it again, so no page,
            // chat, player or search of one profile is ever drawn for the next. With one profile it
            // is made once, as before. Full screen is the window's, and carries over.
            val profiles = remember { com.tmplayer.desktop.profiles.DesktopProfiles.flow() }
            val openProfile by remember(profiles) {
                profiles?.switcher?.profiles?.map { it.activeId } ?: kotlinx.coroutines.flow.flowOf(null)
            }.collectAsState(initial = profiles?.switcher?.profiles?.value?.activeId)
            val lastShell = remember { arrayOfNulls<ShellState>(1) }
            val shell = remember(openProfile) {
                ShellState(settings, DesktopServices.downloads, DesktopServices.watched, bookmarks = DesktopServices.bookmarks).also {
                    val before = lastShell[0]
                    if (before == null && openOnChats) it.openAfterCrashLoop()
                    // Another profile is another visit.
                    if (before != null) com.tmplayer.data.ChatsUnlock.lock()
                    if (before != null) it.fullscreen = before.fullscreen
                    lastShell[0] = it

                }
            }
            // For what outlives a switch (the trailers' notices, a notification's press): the shell now.
            val shellNow = androidx.compose.runtime.rememberUpdatedState(shell)
            // A launcher action's place, taken once by whichever shell is up (WP-52).
            LaunchedEffect(shell) {
                com.tmplayer.desktop.ui.LaunchGo.pending.collect { place ->
                    if (place == null) return@collect
                    com.tmplayer.desktop.ui.LaunchGo.pending.value = null
                    com.tmplayer.desktop.ui.LaunchGo.apply(place, shellNow.value)
                }
            }
            // In-app trailers (private/TRAILERS-PLAN.md, T4): nothing is looked at, downloaded or
            // started until a trailer is pressed; the fallback lines show as the window's notices.
            val trailerScope = androidx.compose.runtime.rememberCoroutineScope()
            val trailers = remember {
                com.tmplayer.desktop.trailer.DesktopTrailers(
                    engine = com.tmplayer.desktop.trailer.CefTrailerEngine(places = DesktopPaths::browserPlaces),
                    scope = trailerScope,
                    notify = { shellNow.value.notices.tryEmit(it) },
                    isOnline = { DesktopConnectivity.status.value != com.tmplayer.data.NetworkStatus.Offline },
                )
            }
            // A card under the pointer or a key on it warms its stream (PlaybackWarmup, StreamWarmup).
            androidx.compose.runtime.DisposableEffect(shell) {
                com.tmplayer.data.PlaybackWarmup.warmer = com.tmplayer.data.PlaybackWarmup.Warmer { shell.warmStream(it) }
                onDispose { com.tmplayer.data.PlaybackWarmup.warmer = null }
            }
            val quitNow = {
                // Saving is a courtesy; a failure there must never keep the app from closing.
                val _ = runCatching { WindowMemory.save(windowState) }
                val _ = runCatching { com.tmplayer.desktop.player.MpvNatives.releasePool() }
                // Should taking the window down hang (a native player that will not let go), the
                // process still ends.
                Thread {
                    // Writing the class archive takes longer than a quit may.
                    Thread.sleep(if (ClassArchive.training) QUIT_GRACE_MS * 20 else QUIT_GRACE_MS)
                    AppExit.now()
                }.apply { isDaemon = true }.start()
                exitApplication()
            }
            // Every way out asks first while a download runs (WP-46): Keep running, Quit and pause,
            // Do not ask again (a device choice, in desktop.properties).
            val quitGuard = remember {
                com.tmplayer.desktop.ui.QuitGuard(
                    running = { com.tmplayer.data.OfflineDownloads.runningCount(com.tmplayer.data.OfflineDownloads.active.value) },
                    skip = { DesktopServices.prefs.now.quitWithoutAsking },
                    rememberSkip = { DesktopServices.prefs.update { it.copy(quitWithoutAsking = true) } },
                    pauseAll = { com.tmplayer.data.OfflineDownloads.pauseAll(DesktopServices.downloads) },
                )
            }
            val quit = { quitGuard.request(quitNow) }
            // The system asking: downloads paused, the window saved, no question.
            androidx.compose.runtime.SideEffect {
                SystemQuit.quit = {
                    val _ = runCatching { com.tmplayer.data.OfflineDownloads.pauseAll(DesktopServices.downloads) }
                    quitNow()
                }
            }
            // The title follows the page and the video, and is only the name while a PIN profile is hidden (WP-51).
            val profileHidden by remember { com.tmplayer.data.ProfileUnlock.hidden() }
                .collectAsState(initial = com.tmplayer.desktop.os.ProfileOutside.hiddenNow())
            val windowTitle = com.tmplayer.desktop.ui.WindowTitle.of(
                hidden = profileHidden,
                page = shell.destination.label,
                video = shell.nowPlaying?.item?.title,
                videoOwner = shell.nowPlaying?.owner,
            )
            // Focus drawn for the keyboard only: a click hides it, Tab and the arrows show it.
            com.tmplayer.desktop.ui.FocusVisible.install()
            // A screen that throws is put away behind an error card, not the end of the app (HX10).
            val recovery = remember { com.tmplayer.desktop.ui.WindowRecovery() }
            com.tmplayer.desktop.ui.RecoveringWindow(
                recovery = recovery,
                onCloseRequest = quit,
                state = windowState,
                title = windowTitle,
                undecorated = undecorated,
                icon = rememberVectorPainter(AppLogo.Mark),
                // The open player hears its keys from the window too, wherever Compose's focus went
                // (PlayerKeyRoute).
                onPreviewKeyEvent = { shell.onPreviewKey(it) || com.tmplayer.desktop.player.PlayerKeyRoute.onWindowKey(it) },
                onKeyEvent = shell::onKey,
            ) {
                // The layouts are made for 960 by 600 at the Default size, so the least the window
                // can be grows with the interface size, as far as the screen allows.
                val uiScale by rememberUiScale(settings)
                val hugeSize by remember { DesktopServices.prefs.state.map { it.hugeSize }.distinctUntilChanged() }.collectAsState(initial = DesktopServices.prefs.now.hugeSize)
                // The big-screen mode scales to the window it is given, so it asks for no more room.
                val bigScreen = com.tmplayer.desktop.ui.BigScreen.on
                val sizeFactor = com.tmplayer.desktop.ui.DesktopSize.of(uiScale, hugeSize).factor
                LaunchedEffect(sizeFactor, bigScreen) { window.minimumSize = minimumWindow(window, (if (bigScreen) 1f else sizeFactor) * com.tmplayer.desktop.os.LinuxScale.extraDensity) }
                // Before the window is first shown: its ground, and out of sight until it has painted.
                val reveal = remember(window) { FirstPaint.cover(window, firstGround) }
                LaunchedEffect(reveal) {
                    // The second frame: the first one is on the screen by then.
                    repeat(2) { withFrameNanos { } }
                    reveal.show()
                    com.tmplayer.desktop.os.WindowClass.log()
                }
                // Before the window is first shown, so one that opens maximized stops at the taskbar.
                if (undecorated) UndecoratedFrame.holdToWorkArea(window)
                DisposableEffect(window) {
                    val follow = object : java.awt.event.ComponentAdapter() {
                        override fun componentMoved(e: java.awt.event.ComponentEvent) = UndecoratedFrame.holdToWorkArea(window)
                    }
                    if (undecorated) window.addComponentListener(follow)
                    onDispose { window.removeComponentListener(follow) }
                }
                LaunchedEffect(Unit) {
                    if (!undecorated) return@LaunchedEffect
                    repeat(100) { if (!window.isDisplayable) delay(50) }
                    UndecoratedFrame.restoreCaptionStyles(window)
                    UndecoratedFrame.holdToWorkArea(window)
                }
                // A window drawn without a graphics card drops the blur and the hero's own turning.
                LaunchedEffect(Unit) {
                    val check = {
                        val software = com.tmplayer.desktop.os.RenderCheck.apply(window) { com.tmplayer.platform.Logger.i("Window", it) }
                        com.tmplayer.desktop.os.DesktopFastMode.shared.renderer(software)
                    }
                    // Two frames on, the renderer has drawn and says what it is.
                    repeat(2) { androidx.compose.runtime.withFrameMillis { } }
                    check()
                    // Skiko says so while it is still switching, after a lost graphics device above all.
                    window.onRenderApiChanged {
                        javax.swing.SwingUtilities.invokeLater {
                            check()
                            com.tmplayer.desktop.os.RendererChanges.note()
                        }
                    }
                }
                // When Home may ask for episode dates (HomeInput): keys and the mouse heard, and no video playing.
                androidx.compose.runtime.DisposableEffect(Unit) {
                    val heard = java.awt.event.AWTEventListener { com.tmplayer.online.HomeInput.touched() }
                    val events = java.awt.AWTEvent.KEY_EVENT_MASK or java.awt.AWTEvent.MOUSE_EVENT_MASK or
                        java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK or java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK
                    com.tmplayer.online.HomeInput.playing = { com.tmplayer.data.BeforeSwitch.playerCount > 0 }
                    com.tmplayer.online.HomeInput.watched = runCatching {
                        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(heard, events)
                    }.isSuccess
                    onDispose { runCatching { java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(heard) } }
                }
                // How the screens do, for a report of lag (WindowMeter): counts and times by kind of page.
                LaunchedEffect(Unit) {
                    repeat(3) { androidx.compose.runtime.withFrameMillis { } }
                    val meter = com.tmplayer.desktop.os.WindowMeter.Watch(com.tmplayer.desktop.os.WindowMeter()) {
                        com.tmplayer.platform.Logger.i("Window", it)
                    }
                    // The same frames judged for Fast mode, while a key, the wheel or a button is at work.
                    val frames = com.tmplayer.desktop.os.DesktopFrameWatch(window, settings, com.tmplayer.desktop.BuildInfo.VERSION)
                    try {
                        meter.start(window, frames::drawn)
                        frames.start(this)
                        androidx.compose.runtime.snapshotFlow {
                            val now = shellNow.value
                            if (now.playerUp) com.tmplayer.desktop.os.WindowMeter.PLAYER else now.destination.name.lowercase()
                        }.collect {
                            meter.page(it)
                            frames.page = it
                        }
                    } finally {
                        frames.close()
                        meter.close()
                    }
                }
                // Linux: Skiko's frame limiter at the real rate of the window's display (LinuxDisplayRate).
                DisposableEffect(window) { onDispose(com.tmplayer.desktop.os.LinuxDisplayRate.follow(window)) }
                // Minimised or hidden for more than a minute, the open profile asks its PIN again
                // when the window is back (HX88); a window that only lost the focus is still shown.
                // Away for a while, the pictures go too, unless a video is open (AwayMemory).
                DisposableEffect(window) {
                    com.tmplayer.desktop.os.AwayMemory.live.busy = { shell.playerUp }
                    onDispose(com.tmplayer.desktop.profiles.WindowPresence.live.follow(window))
                }
                // AWT's focus kept on Compose's content rather than the frame around it, and the
                // player told when a text field is being typed into (WindowKeyFocus, PlayerKeyRoute).
                DisposableEffect(window) {
                    val undo = com.tmplayer.desktop.os.WindowKeyFocus.install(window)
                    com.tmplayer.desktop.player.PlayerKeyRoute.textInput = { com.tmplayer.desktop.os.WindowKeyFocus.textInputActive(window) }
                    onDispose {
                        undo()
                        com.tmplayer.desktop.player.PlayerKeyRoute.textInput = { false }
                    }
                }
                DisposableEffect(window) { onDispose(com.tmplayer.desktop.os.WindowsRefresh.follow(window)) }
                val chrome = remember(window) {
                    if (!chromeMode.inApp) {
                        null
                    } else if (undecorated) {
                        WindowChrome(
                            mode = chromeMode,
                            window = window,
                            onMinimize = { windowState.isMinimized = true },
                            onToggleMaximize = {
                                UndecoratedFrame.holdToWorkArea(window)
                                windowState.placement = if (windowState.placement == WindowPlacement.Maximized) {
                                    WindowPlacement.Floating
                                } else {
                                    WindowPlacement.Maximized
                                }
                            },
                            onClose = quit,
                            maximized = { windowState.placement == WindowPlacement.Maximized },
                        )
                    } else {
                        // A tiling window manager sizes the window itself: the middle button is
                        // fullscreen, and there is nowhere to minimize to.
                        WindowChrome(
                            mode = chromeMode,
                            window = window,
                            onMinimize = null,
                            onToggleMaximize = { shell.fullscreen = !shell.fullscreen },
                            onClose = quit,
                            maximized = { shell.fullscreen },
                        )
                    }
                }
                // Windows 11 shows its Snap Layouts flyout over a maximize button it recognises: the hit
                // test answers for the app's own button (WP-51). Where it cannot be put in, the window
                // is as it was, and the system title bar stays a setting away.
                if (undecorated && chrome != null) {
                    LaunchedEffect(window, chrome) {
                        if (!com.tmplayer.desktop.os.SnapLayouts.supported()) return@LaunchedEffect
                        repeat(100) { if (!window.isDisplayable) delay(50) }
                        val win32 = com.tmplayer.desktop.os.SnapLayoutsWindows(window)
                        val logic = com.tmplayer.desktop.os.SnapLayouts(
                            host = win32.host,
                            maximizeButton = { chrome.maximizeBounds },
                            onToggleMaximize = { javax.swing.SwingUtilities.invokeLater { chrome.onToggleMaximize() } },
                            onHover = { chrome.snapHover = it },
                        )
                        val installed = com.tmplayer.desktop.os.SnapLayouts.install(logic, win32)
                        com.tmplayer.platform.Logger.i("Main", "Snap Layouts hit test: ${installed.outcome}")
                        try {
                            kotlinx.coroutines.awaitCancellation()
                        } finally {
                            installed.close()
                        }
                    }
                }
                // Restart now asks before its helper starts; the quit itself is then not asked twice.
                DesktopServices.selfUpdate.quit = quitNow
                DesktopServices.selfUpdate.beforeQuit = quitGuard::request
                shell.quit = quit
                shell.minimize = if (undecorated) ({ windowState.isMinimized = true }) else null
                MacMenuBar { item -> shell.fromMenu(item) { windowState.isMinimized = true } }
                LaunchedEffect(Unit) {
                    fun settingsPage(open: ShellState.() -> Unit) {
                        val now = shellNow.value
                        if (!now.shellShown) return
                        raise()
                        if (now.playerUp) now.closePlayer()
                        now.open()
                    }
                    com.tmplayer.desktop.os.MacMenu.handlers(
                        about = { settingsPage { openSettings(com.tmplayer.desktop.ui.SettingsCategory.About) } },
                        settings = { settingsPage { go(com.tmplayer.desktop.ui.Destination.Settings) } },
                        quit = { answer ->
                            if (quitGuard.wouldAsk()) {
                                // The system's quit is turned down, and ours asks in the window.
                                answer(false)
                                raise()
                                quitGuard.request(quitNow)
                            } else {
                                quitGuard.request {
                                    quitNow()
                                    answer(true)
                                }
                            }
                        },
                    )
                }
                // Transfers show outside the window too, once there is a window for the taskbar bar.
                LaunchedEffect(Unit) {
                    DesktopStorage.closePlayer = { shellNow.value.closePlayer() }
                    DesktopTransferNotifier.raise = { java.awt.EventQueue.invokeLater { raise() } }
                    DesktopStorage.notifier = DesktopTransferNotifier.create({ window }) {
                        java.awt.EventQueue.invokeLater {
                            raise()
                            shellNow.value.go(com.tmplayer.desktop.ui.Destination.Downloads)

                        }
                    }
                }
                // The update check, on every launch and before sign in too: the first one ten seconds
                // after the first frame, then every six hours while the window is open.
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    if (!ClassArchive.training) DesktopServices.updates.run()
                }
                // The build's run that records the class archive: up for a while, then out.
                LaunchedEffect(Unit) {
                    val stay = ClassArchive.trainingMs ?: return@LaunchedEffect
                    delay(stay)
                    quitNow()
                }
                // Fullscreen is the shell's to ask for and the window's to do. The window system is
                // asked directly where it can be (see NativeFullscreen); elsewhere Compose's placement
                // does it, and leaving goes back to whatever the window was before.
                val native = remember(window) { NativeFullscreen(window) }
                var beforeFullscreen by remember { mutableStateOf(WindowPlacement.Floating) }
                LaunchedEffect(shell.fullscreen) {
                    WindowMemory.freeze(WindowMemory.Hold.Fullscreen, shell.fullscreen)
                    if (native.set(shell.fullscreen)) return@LaunchedEffect
                    if (shell.fullscreen && windowState.placement != WindowPlacement.Fullscreen) {
                        beforeFullscreen = windowState.placement
                        windowState.placement = WindowPlacement.Fullscreen
                    } else if (!shell.fullscreen && windowState.placement == WindowPlacement.Fullscreen) {
                        windowState.placement = beforeFullscreen
                    }
                }
                // The change remaps the window, and the window system may hand it back without the
                // keyboard, or with AWT's focus on the frame rather than Compose's content (Esc and
                // Space then reach nothing until a click). Once it has settled, the keyboard goes
                // back to the content, raising the window first if it lost it; the player takes it
                // from there (PlayerScreen, PlayerKeyRoute).
                var fullscreenSeen by remember { mutableStateOf(shell.fullscreen) }
                LaunchedEffect(shell.fullscreen) {
                    if (fullscreenSeen == shell.fullscreen) return@LaunchedEffect
                    fullscreenSeen = shell.fullscreen
                    delay(FULLSCREEN_SETTLE_MS)
                    if (!window.isShowing) return@LaunchedEffect
                    if (!window.isActive) window.toFront()
                    com.tmplayer.desktop.os.WindowKeyFocus.focus(window)
                }
                // "Start in full screen", `--fullscreen` and `--tv`: once the window is shown, so the
                // window system is asked directly (NativeFullscreen) and leaving it later undoes
                // what was done rather than a placement nobody set.
                LaunchedEffect(Unit) {
                    if (!startFullscreen) return@LaunchedEffect
                    repeat(100) { if (!window.isDisplayable) delay(50) }
                    shell.fullscreen = true
                }
                raise = {
                    window.isVisible = true
                    if (window.extendedState and java.awt.Frame.ICONIFIED != 0) {
                        window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
                    }
                    window.toFront()
                    com.tmplayer.desktop.os.WindowKeyFocus.focus(window)
                }
                // The first frame is on screen: later launches may hand over to this one now.
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    SingleInstance.markReady()
                    StartupFailure.started()
                    // `-Dtmplayer.crashAfterWindow=true`: an uncaught exception with the window up.
                    DesktopCrashReports.crashAfterWindowIfAsked()
                    // Pre-warm one reusable libmpv engine off the AWT EDT, once the start's loader has
                    // gone: it competes with it for the processor.
                    delay(LOADER_GONE_MS)
                    com.tmplayer.desktop.player.MpvNatives.warmInBackground(
                        com.tmplayer.desktop.player.OpenPrefs.hwdecFor(DesktopServices.prefs.now.softwareDecoding),
                    )
                }
                DesktopTheme(settings, firstTheme, firstPureBlack) {
                    val colors = MaterialTheme.colorScheme
                    // The ground under the pictures is the page's: it shows while the window is resized.
                    LaunchedEffect(colors.background) { FirstPaint.ground(window, colors.background.toArgb()) }
                    LaunchedEffect(colors.background, colors.onBackground) {
                        if (undecorated) return@LaunchedEffect
                        // The handle exists once the window is shown, which is just after the first frame.
                        repeat(100) { if (!window.isDisplayable) delay(50) }
                        WindowsTitleBar.apply(
                            window,
                            dark = colors.background.luminance() < 0.5f,
                            caption = colors.background.toArgb() and 0xFFFFFF,
                            text = colors.onBackground.toArgb() and 0xFFFFFF,
                        )
                    }
                    // A television in full screen has no window buttons: nothing to drag, nothing to
                    // minimise, and the remote leaves full screen with Back.
                    CompositionLocalProvider(
                        LocalWindowChrome provides if (bigScreen && shell.fullscreen) null else chrome,
                        LocalStartArt provides desktopStartArt,
                    ) {
                        // The pointer hides while it rests in the big-screen mode (IdleCursor).
                        Box(
                            Modifier.fillMaxSize().trackFocusVisibility().idleCursor(bigScreen).windowDropTarget { kind ->
                                when (kind) {
                                    is WindowDropKind.Link -> shell.searchEverywhere(kind.text)
                                    is WindowDropKind.Backup -> {
                                        shell.go(com.tmplayer.desktop.ui.Destination.Settings)
                                        shell.notices.tryEmit(com.tmplayer.i18n.L.windowDropBackup)
                                    }
                                    WindowDropKind.Unsupported -> shell.notices.tryEmit(com.tmplayer.i18n.L.windowDropNotSupported)
                                }
                            },
                        ) {
                            com.tmplayer.desktop.ui.ShellOrFailure(
                                recovery,
                                onTryAgain = { shell.closePlayer() },
                                onSettings = {
                                    shell.closePlayer()
                                    shell.go(com.tmplayer.desktop.ui.Destination.Settings)
                                },
                            ) {
                                CompositionLocalProvider(com.tmplayer.ui.online.LocalTrailerOpener provides trailers) {
                                DesktopShell(shell) { request, close ->
                                    PlayerHost(
                                        request = request,
                                        onClose = {
                                            // A television stays full screen between videos.
                                            if (!com.tmplayer.desktop.ui.BigScreen.on) shell.fullscreen = false
                                            close()
                                        },
                                        settings = settings,
                                        fullscreen = shell.fullscreen,
                                        onToggleFullscreen = { shell.fullscreen = !shell.fullscreen },
                                        onToggleAlwaysOnTop = { window.isAlwaysOnTop = !window.isAlwaysOnTop },
                                        onQuit = quit,
                                        onRaise = raise,
                                        onOpenElsewhere = { item, at -> shell.external.openWith(item, request.chatTitle, at) },
                                        onFreeUpSpace = {
                                            if (!com.tmplayer.desktop.ui.BigScreen.on) shell.fullscreen = false
                                            shell.freeUpSpace()
                                        },
                                    )
                                }
                                }
                            }
                            // Over the page as before, but only while the open profile's shell is what
                            // shows (HX88): never over its PIN or the picker, and keyed on the open
                            // profile, so a trailer or a report never carries over a switch.
                            if (com.tmplayer.ui.lock.profileShellShown(profiles)) {
                                androidx.compose.runtime.key(openProfile) {
                                    // The trailer's consent, download and sheet, over the detail page.
                                    com.tmplayer.desktop.trailer.DesktopTrailerHost(trailers, window)
                                    // "Wrong title?" and the question after a rename (N1): over the page, so it outlives the pane whose rename asked it.
                                    com.tmplayer.ui.components.TitleReportHost()
                                }
                            }
                            // Nothing on screen with a page header (sign in, the PIN pad): the
                            // buttons on their own, top right. The player has its own in its bar.
                            if (!shell.playerUp || recovery.failure != null) WindowControlsFallback(Modifier.align(Alignment.TopEnd))
                            // A crash from the last run, signed in or not (DesktopCrashReports).
                            com.tmplayer.desktop.ui.CrashQuestionHost(settings)
                            // Closing with a download running (WP-46).
                            com.tmplayer.desktop.ui.QuitQuestionHost(quitGuard)
                            // Undecorated and floating: a hairline for the edge the system no
                            // longer draws, and the edges to resize by.
                            if (undecorated && windowState.placement == WindowPlacement.Floating && !shell.fullscreen) {
                                val hairline = with(LocalDensity.current) { 1.toDp() }
                                Box(Modifier.fillMaxSize().border(hairline, Tone.outline))
                                ResizeEdges(window)
                            }
                        }
                    }
                }
            }
        }
    } catch (e: Throwable) {
        StartupFailure.report(e)
    }
    // TDLib's, libmpv's and D-Bus's threads are not daemons; with the window gone, nothing is left
    // that should keep the process alive.
    val _ = runCatching { com.tmplayer.desktop.player.MpvNatives.releasePool() }
    AppExit.now()
}

/**
 * [com.tmplayer.data.UiScale.forScreen] for the screen the window opens on: the default one, in
 * the units the window's size is in (pixels over the system's scaling). Default without a screen.
 */
private fun unchosenUiScale(): com.tmplayer.data.UiScale = runCatching {
    val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
    com.tmplayer.data.UiScale.forScreen(screen.width, screen.height)
}.getOrDefault(com.tmplayer.data.UiScale.Default).also {
    com.tmplayer.platform.Logger.i("Main", "interface size when none is chosen: $it")
}

/** 960 by 600 at [factor], no larger than the usable part of the screen [window] is on. */
private fun minimumWindow(window: java.awt.Window, factor: Float): java.awt.Dimension {
    val config = window.graphicsConfiguration
        ?: return com.tmplayer.desktop.ui.WindowFloor.minimum(factor, Int.MAX_VALUE, Int.MAX_VALUE).let { java.awt.Dimension(it.first, it.second) }
    val insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(config)
    val bounds = config.bounds
    // Down to 800 by 480 on a small or scaled screen (WP-51), where the layouts scroll.
    val (width, height) = com.tmplayer.desktop.ui.WindowFloor.minimum(
        factor,
        bounds.width - insets.left - insets.right,
        bounds.height - insets.top - insets.bottom,
    )
    return java.awt.Dimension(width, height)
}

/**
 * The theme the Settings choice asks for. "System" follows the OS (SystemAppearance: Windows,
 * macOS, and on Linux the desktop portal or gsettings) and changes with it while the app runs;
 * where the OS says nothing, dark, which is the right default for a window that plays video.
 * Drawn at the viewer's interface size.
 */
@Composable
fun DesktopTheme(
    settings: SettingsStore,
    first: ThemeChoice = ThemeChoice.Default,
    firstPureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val choice by settings.themeChoice.collectAsState(initial = first)
    val systemDark by com.tmplayer.desktop.os.SystemAppearance.dark.collectAsState()
    val dark = choice.isDark(systemDark)
    // The Pure black switch, wherever the window is dark, System on a dark desktop included.
    val pureBlack by settings.pureBlack.collectAsState(initial = firstPureBlack)
    val black = com.tmplayer.data.pureBlackGround(choice, pureBlack, systemDark)
    // The interface size (CP59) for the whole window, the player's controls included; the video
    // fills whatever space it is given, so it is the same at every size.
    val scale by rememberUiScale(settings)
    val accent by settings.accent.collectAsState(initial = com.tmplayer.data.Accent.Default)
    val customAccent by settings.customAccent.collectAsState(initial = null)
    val highContrast by remember(settings) { com.tmplayer.desktop.ui.SystemDefaults.highContrast(settings, DesktopServices.prefs) }
        .collectAsState(initial = false)
    val desktopPrefs by DesktopServices.prefs.state.collectAsState()
    val textScale by com.tmplayer.desktop.os.SystemAccessibility.reading.collectAsState()
    val typeface by settings.typeface.collectAsState(initial = com.tmplayer.data.AppTypeface.Default)
    TmMaterialTheme(dark = dark, black = black, accent = accent, customAccent = customAccent, highContrast = highContrast, typeface = typeface) {
        // The big-screen mode (plan 8.7) sizes the whole window for a sofa's distance (TvScale).
        ProvideFocusVisibility { com.tmplayer.desktop.ui.ProvideInterfaceScale(scale, com.tmplayer.desktop.ui.BigScreen.on, desktopPrefs.hugeSize, textScale.textScale) {
            com.tmplayer.ui.components.ProvideNotes(settings, content)
        } }
    }
}

/**
 * Online subtitles with this build's OpenSubtitles key: the account beside the settings in the
 * data directory, the cache in the cache directory. A build without a key gets one that says so.
 */
internal fun desktopOnlineSubtitles(): OnlineSubtitles = OnlineSubtitles(
    apiKey = BuildInfo.OPENSUBTITLES_API_KEY,
    msoneKey = BuildInfo.MSONE_GATEWAY_KEY,
    store = OnlineSubtitlesStore(java.io.File(DesktopPaths.dataDir, "online-subtitles.properties")),
    cache = SubtitleCache(java.io.File(DesktopPaths.cacheDir, "online-subtitles")),
    appVersion = BuildInfo.VERSION,
    picks = com.tmplayer.online.SubtitlePicks(java.io.File(DesktopPaths.dataDir, "online-subtitle-picks.json")),
).also { online -> Background.scope.launch { val _ = runCatching { online.cache.prune() } } }

private fun desktopFilePicks() = com.tmplayer.online.FileSubtitlePicks(java.io.File(DesktopPaths.dataDir, "file-subtitle-picks.json"))

/** A downloaded video brings its chat subtitle along, and takes it away when it is removed. */
internal fun desktopDownloadSubtitles(settings: com.tmplayer.data.SettingsStore) = com.tmplayer.data.DownloadSubtitles(
    picks = desktopFilePicks(),
    records = { settings.downloadsNow() },
    preferences = { settings.trackPreferencesNow() },
    uiLanguage = { com.tmplayer.i18n.Translator.messages.tag },
    online = { keys -> OnlineSubtitles.current?.picks?.recall(keys) != null },
)

/** The subtitle picked from a chat for a video, beside the online picks in the data directory. */
internal fun desktopChatSubtitleMemory() = com.tmplayer.desktop.player.ChatSubtitleMemory(
    picks = desktopFilePicks(),
    folder = java.io.File(DesktopPaths.cacheDir, "chat-subtitles"),
)

/**
 * Posters and overviews with this build's TMDB key: the switches beside the settings in the data
 * directory, the answers and pictures in the cache directory. Off until the viewer turns it on.
 */
internal fun desktopOnlineMetadata(): OnlineMetadata = OnlineMetadata(
    buildKey = BuildInfo.TMDB_API_KEY,
    store = MetadataStore(java.io.File(DesktopPaths.dataDir, "online-metadata.properties")),
    cache = MetadataCache(java.io.File(DesktopPaths.cacheDir, "online-metadata")),
    appVersion = BuildInfo.VERSION,
    omdbProxyUrl = BuildInfo.OMDB_PROXY_URL,
).also { metadata -> Background.scope.launch { val _ = runCatching { metadata.warmUp() }; val _ = runCatching { metadata.cache.prune() } } }
