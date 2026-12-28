package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.os.MiniPlayerWindow
import com.tmplayer.desktop.os.NativeFullscreen
import com.tmplayer.desktop.os.NonReparentingWm
import kotlinx.coroutines.delay
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Toolkit
import java.io.File
import kotlin.system.exitProcess

/**
 * Plays a file on disk through the same [PlayerScreen] the app uses, without a Telegram account.
 *
 * ```
 * ./gradlew :desktop:runPlayerDev --args="--file /path/to/clip.mkv"
 * ```
 *
 * Options:
 * - `--growing <MB/s>` streams the file through [TdMediaData] off a copy that fills at that rate,
 *   the way TDLib's partial file does, re-aiming on a far seek.
 * - `--settings <dir>` keeps resume points and the like there (default: a temp folder).
 * - `--from-start` ignores the saved position.
 * - `--size <W>x<H>` the window size.
 * - `--seek-after <ms> --seek-to <ms>` and `--pause-after <ms>` script a run, for screenshots.
 *   `--play-after <ms>` plays again after that pause.
 *   A change of renderer prints `dev: before` with the place and pause state it came at, and
 *   `dev: held` three seconds later.
 * - `--details` opens the Playback details panel from the start.
 * - `--menu <page>` opens the menu at that page from the start (`Main`, `Sleep`, as in [MenuPage]).
 * - `--idle-limit <ms>` asks "Still watching?" after that much playback without input, in place
 *   of two hours, to see the card.
 * - `--volume-boost on|off` sets the Volume boost setting before the player opens.
 * - `--mini-after <ms>` turns the mini player on, prints the window's bounds, and off again a second later.
 * - `--sub <file>` loads a subtitle file once playing, as dropping it on the picture does.
 * - `--fullscreen-after <ms>` goes fullscreen, prints the window's bounds, and back a second later.
 *   Each print carries the frame's bounds, its client area, the work area of its monitor, the
 *   Compose placement and AWT's `extendedState`, so a script can check where the window landed.
 * - `--fullscreen-rounds <n>` repeats that round trip n times (default 1), to show drift.
 * - `--fullscreen-every <ms>` is how long each half of a round lasts (default 1000).
 * - `--gpu-lost-after <ms>[,<ms>...]` removes the Direct3D device as a driver reset would
 *   (Windows), at each time, and prints `dev: gpu removed`. On Windows `dev: gpu reason=0x...` says when a device was lost.
 * - `--maximized` starts maximized, so the round trip above is the maximized one.
 * - `--keys-after <ms> --keys <chars>` types the keys into the window through `java.awt.Robot`,
 *   so a run goes through the real keyboard table: letters as themselves, `-` and `=` with Ctrl
 *   held (the audio delay pair). Pair it with `--pause-after` to read the result off the log.
 * - `--sub-style-after <ms> --sub-style <Size>[,box][,<Position>]` writes the subtitle look to
 *   the settings mid run (names as in [com.tmplayer.player.SubtitleSize] and
 *   [com.tmplayer.player.SubtitlePosition]), the way the Settings page does, to show it reaching
 *   the video already playing.
 * - `--shortcuts` opens the "?" sheet from the start.
 * - `--shots <dir>` puts S's screenshots there instead of Pictures/TMPlayer.
 * - `--press "<ms>:<key>;<ms>:<key>"` presses each key at its time through `java.awt.Robot`, for
 *   keys that need their own moment (A-B repeat, chapters). A key is a letter, or a name with
 *   modifiers in front: `r`, `shift+s`, `ctrl+right`, `ctrl+left`, `up` (volume), `alt+-` (zoom out).
 * - `--stereo <sbs|tab|rows|cols>[,rc|gm|yb|2d|vr][,swap]` turns 3D video on once the file plays, as the
 *   menu's 3D video page would.
 * - `--quit-after <ms>` closes the window, so a scripted run ends on its own.
 * - `--expect <expected.tsv> --media <dir>`, in place of `--file`: plays every clip of the playback
 *   matrix (testmedia/make-media.sh), prints a line each, and ends 1 if one is not as the table says.
 */
fun main(argv: Array<String>) {
    val args = argv.toList()
    fun value(name: String): String? = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    fun flag(name: String): Boolean = name in args

    val expect = value("--expect")
    if (expect != null) exitProcess(runMatrix(File(expect), File(value("--media") ?: "."), value("--settings")))
    val file = value("--file")?.let(::File)
    if (file == null || !file.isFile) {
        System.err.println("Usage: runPlayerDev --args=\"--file <video> [--growing <MB/s>] [--from-start]\"")
        exitProcess(2)
    }
    val rate = value("--growing")?.toDoubleOrNull()?.let { (it * 1024 * 1024).toLong() }
    val settingsDir = File(value("--settings") ?: File(System.getProperty("java.io.tmpdir"), "tmplayer-dev").path)
        .apply { mkdirs() }
    val store = SettingsStore(SettingsStore.openDataStore(File(settingsDir, SettingsStore.FILE_NAME)))
    val watched = WatchedStore(WatchedStore.openDataStore(File(settingsDir, WatchedStore.FILE_NAME)))
    val prefs = DesktopPrefs(File(settingsDir, "desktop.properties"))
    val (w, h) = (value("--size") ?: "1280x720").split("x").map { it.toInt() }
    val seekAfter = value("--seek-after")?.toLongOrNull()
    val seekTo = value("--seek-to")?.toLongOrNull()
    val pauseAfter = value("--pause-after")?.toLongOrNull()
    val playAfter = value("--play-after")?.toLongOrNull()
    val quitAfter = value("--quit-after")?.toLongOrNull()
    val sub = value("--sub")
    val keysAfter = value("--keys-after")?.toLongOrNull()
    val keys = value("--keys").orEmpty()
    val styleAfter = value("--sub-style-after")?.toLongOrNull()
    val style = value("--sub-style")?.split(',')?.let { parts ->
        com.tmplayer.player.SubtitleStyle.from(parts.first(), "box" in parts, parts.drop(1).firstOrNull { it != "box" })
    }
    val miniAfter = value("--mini-after")?.toLongOrNull()
    val fullscreenAfter = value("--fullscreen-after")?.toLongOrNull()
    val fullscreenRounds = value("--fullscreen-rounds")?.toIntOrNull() ?: 1
    val fullscreenEvery = value("--fullscreen-every")?.toLongOrNull() ?: 1_000
    val gpuLostAfter = value("--gpu-lost-after").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    val menuPage = value("--menu")
    val stereo = value("--stereo")?.split(',')?.let { parts ->
        com.tmplayer.player.Stereo3d(
            layout = when (parts[0]) {
                "tab" -> com.tmplayer.player.Stereo3d.Layout.TopBottom
                "rows" -> com.tmplayer.player.Stereo3d.Layout.RowInterleaved
                "cols" -> com.tmplayer.player.Stereo3d.Layout.ColumnInterleaved
                else -> com.tmplayer.player.Stereo3d.Layout.SideBySide
            },
            view = com.tmplayer.player.Stereo3d.View.ofKey(parts.getOrNull(1)),
            swapEyes = "swap" in parts,
        )
    }
    val idleLimit = value("--idle-limit")?.toLongOrNull()
    val presses = value("--press").orEmpty().split(';').mapNotNull { step ->
        val (at, key) = step.split(':', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        at.trim().toLongOrNull()?.let { it to key.trim() }
    }
    // Written before the player opens, as the menu's toggle would have left it.
    value("--volume-boost")?.let { on -> kotlinx.coroutines.runBlocking { store.setVolumeBoost(on == "on") } }

    // Online subtitles with this build's key, its account kept with the harness's settings.
    com.tmplayer.online.OnlineSubtitles.current = com.tmplayer.online.OnlineSubtitles(
        apiKey = com.tmplayer.desktop.BuildInfo.OPENSUBTITLES_API_KEY,
        msoneKey = com.tmplayer.desktop.BuildInfo.MSONE_GATEWAY_KEY,
        store = com.tmplayer.online.OnlineSubtitlesStore(File(settingsDir, "online-subtitles.properties")),
        cache = com.tmplayer.online.SubtitleCache(File(settingsDir, "online-subtitles")),
        appVersion = com.tmplayer.desktop.BuildInfo.VERSION,
    )

    NonReparentingWm.applyIfNeeded()
    application {
        val state = rememberWindowState(
            placement = if (flag("--maximized")) WindowPlacement.Maximized else WindowPlacement.Floating,
            size = DpSize(w.dp, h.dp),
        )
        var fullscreen by remember { mutableStateOf(false) }
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = "TMPlayer player (dev): ${file.name}",
            onPreviewKeyEvent = PlayerKeyRoute::onWindowKey,
        ) {
            // The same ways in as the app's window takes (see Main.kt).
            LaunchedEffect(Unit) { watchGpu(window, gpuLostAfter) }
            androidx.compose.runtime.DisposableEffect(window) {
                val undo = com.tmplayer.desktop.os.WindowKeyFocus.install(window)
                PlayerKeyRoute.textInput = { com.tmplayer.desktop.os.WindowKeyFocus.textInputActive(window) }
                onDispose {
                    undo()
                    PlayerKeyRoute.textInput = { false }
                }
            }
            val native = remember(window) { NativeFullscreen(window) }
            LaunchedEffect(fullscreen) {
                if (native.set(fullscreen)) return@LaunchedEffect
                state.placement = if (fullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating
            }
            val media = remember { LocalPlayerMedia(file, rate, settingsDir) }
            var engine by remember { mutableStateOf<PlaybackEngine?>(null) }
            LaunchedEffect(Unit) {
                var said = false
                window.onRenderApiChanged {
                    // Before the restart, and once for a loss that walks through several renderers.
                    val now = engine?.state?.value
                    val first = !said
                    if (first && now != null) println("dev: before position=${now.positionMs} playing=${now.playing || now.brokeWhilePlaying} opened=${now.opened}")
                    said = true
                    javax.swing.SwingUtilities.invokeLater {
                        said = false
                        com.tmplayer.desktop.os.RenderCheck.apply(window) { println("dev: $it") }
                        com.tmplayer.desktop.os.RendererChanges.note()
                        // How the video stands once it is back, for scripts/check-device-loss.py.
                        if (first) {
                            javax.swing.Timer(HELD_AFTER_MS) { _ ->
                                engine?.state?.value?.let { println("dev: held position=${it.positionMs} playing=${it.playing}") }
                            }.apply { isRepeats = false }.start()
                        }
                    }
                }
            }
            val mini = remember { MiniPlayerWindow(window) }
            PlayerScreen(
                media = media,
                startFromBeginning = flag("--from-start"),
                onBack = ::exitApplication,
                fullscreen = fullscreen,
                onToggleFullscreen = { fullscreen = !fullscreen },
                settings = store,
                watched = watched,
                prefs = prefs,
                modifier = Modifier.fillMaxSize(),
                onToggleAlwaysOnTop = { window.isAlwaysOnTop = !window.isAlwaysOnTop },
                onQuit = ::exitApplication,
                onEngine = { engine = it },
                onMiniPlayer = mini::toggle,
                detailsOpen = flag("--details"),
                menuOpen = menuPage,
                idleLimitMs = idleLimit ?: com.tmplayer.player.StillWatching.IDLE_LIMIT_MS,
                shortcutsOpen = flag("--shortcuts"),
                screenshotDir = value("--shots")?.let { dir -> { File(dir) } } ?: { File(com.tmplayer.desktop.os.UserDirs.pictures(), "TMPlayer") },
            )
            LaunchedEffect(engine) {
                val e = engine ?: return@LaunchedEffect
                val t0 = System.currentTimeMillis()
                suspend fun at(ms: Long) {
                    // Counted from the first frame, not from launch, so a slow open does not eat the script.
                    while (!e.state.value.opened) delay(20)
                    val wait = ms - (System.currentTimeMillis() - t0)
                    if (wait > 0) delay(wait)
                }
                if (stereo != null) {
                    at(300)
                    e.setStereo3d(stereo)
                    println("dev: stereo $stereo")
                }
                if (sub != null) {
                    at(500)
                    println("dev: sub-add ${e.addSubtitle(File(sub).absolutePath)}")
                }
                if (miniAfter != null) {
                    at(miniAfter)
                    println("dev: window ${window.bounds}")
                    mini.enter()
                    delay(1_000)
                    println("dev: mini ${window.bounds} on top ${window.isAlwaysOnTop}")
                    mini.leave()
                    delay(500)
                    println("dev: back ${window.bounds} on top ${window.isAlwaysOnTop}")
                }
                if (fullscreenAfter != null) {
                    at(fullscreenAfter)
                    println("dev: start ${geometry(window, state.placement)}")
                    repeat(fullscreenRounds) {
                        fullscreen = true
                        delay(fullscreenEvery)
                        println("dev: fullscreen ${geometry(window, state.placement)}")
                        fullscreen = false
                        delay(fullscreenEvery)
                        println("dev: back ${geometry(window, state.placement)}")
                    }
                }
                if (styleAfter != null && style != null) {
                    at(styleAfter)
                    store.setSubtitleStyle(style)
                    println("dev: style $style")
                }
                if (keysAfter != null && keys.isNotEmpty()) {
                    at(keysAfter)
                    window.toFront()
                    delay(300)
                    typeKeys(keys)
                    delay(300)
                    println("dev: after keys '$keys' ${e.state.value.delays}")
                }
                if (seekAfter != null && seekTo != null) {
                    at(seekAfter)
                    e.seekTo(seekTo)
                }
                for ((ms, key) in presses.sortedBy { it.first }) {
                    at(ms)
                    window.toFront()
                    pressKey(key)
                    println("dev: pressed $key at ${e.state.value.positionMs} ms")
                }
                if (pauseAfter != null) {
                    at(pauseAfter)
                    e.pause()
                    // What the run ended up with, for whoever reads the log.
                    println("dev: state ${e.state.value}")
                    e.tracks.value.forEach { println("dev: track $it") }
                    e.details().forEach { (k, v) -> println("dev: $k = $v") }
                }
                if (playAfter != null) {
                    at(playAfter)
                    e.play()
                }
                if (quitAfter != null) {
                    at(quitAfter)
                    println("dev: end position=${e.state.value.positionMs} playing=${e.state.value.playing}")
                    exitApplication()
                }
            }
        }
    }
}

/** See `--expect`: one window, a fresh [PlayerScreen] a clip, muted. 0 when every row is as the table says. */
private fun runMatrix(table: File, dir: File, settings: String?): Int {
    val rows = matrixRows(table.readText())
    val settingsDir = settings?.let(::File) ?: kotlin.io.path.createTempDirectory("tmplayer-matrix").toFile()
    settingsDir.mkdirs()
    val store = SettingsStore(SettingsStore.openDataStore(File(settingsDir, SettingsStore.FILE_NAME)))
    val prefs = DesktopPrefs(File(settingsDir, "desktop.properties"))
    // Muted, not turned off: the sound is still decoded and sent out.
    prefs.update { it.copy(muted = true) }
    // No audio device on a CI machine: the sound is decoded into mpv's null output.
    MpvNatives.matrixAudioOutput = "null"
    var bad = 0
    var done = 0
    NonReparentingWm.applyIfNeeded()
    application(exitProcessOnExit = false) {
        var index by remember { mutableStateOf(0) }
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(size = DpSize(800.dp, 500.dp)),
            title = "TMPlayer playback matrix",
        ) {
            val row = rows.getOrNull(index)
            if (row == null) {
                LaunchedEffect(Unit) { exitApplication() }
                return@Window
            }
            fun report(word: String, note: String) {
                println("matrix: $word\t${row.name}\t${row.desktop}\t$note")
                done++
                index++
            }
            androidx.compose.runtime.key(index) {
                val file = File(dir, row.name)
                if (!file.isFile) {
                    // Only DTS may be missing: not every FFmpeg can make it (make-media.sh).
                    LaunchedEffect(Unit) {
                        val optional = row.audio == "dts"
                        if (!optional) bad++
                        report(if (optional) "SKIP" else "FAIL", "not generated")
                    }
                } else {
                    val media = remember { MatrixMedia(file) }
                    var engine by remember { mutableStateOf<PlaybackEngine?>(null) }
                    PlayerScreen(
                        media = media,
                        startFromBeginning = true,
                        onBack = ::exitApplication,
                        fullscreen = false,
                        onToggleFullscreen = {},
                        settings = store,
                        prefs = prefs,
                        modifier = Modifier.fillMaxSize(),
                        onEngine = { engine = it },
                    )
                    LaunchedEffect(engine) {
                        val e = engine ?: return@LaunchedEffect
                        val fault = matrixWatch(row, media, e)
                        val gap = fault != null && matrixGap(row, e.state.value, media.failure)
                        if (fault != null && !gap) bad++
                        val word = if (fault == null) "OK" else if (gap) "GAP" else "FAIL"
                        val note = if (gap) "$fault: ${row.gap}" else fault ?: media.failure ?: e.state.value.error.orEmpty()
                        report(word, note)
                    }
                }
            }
        }
    }
    // A window closed early leaves rows unplayed, and those are not a pass.
    println("matrix: $done of ${rows.size} clips, $bad not as expected")
    return if (bad == 0 && done == rows.size) 0 else 1
}

/**
 * See `--gpu-lost-after`. Says each loss once, flushed at once since a crash may follow. Times are
 * counted from the window's start. The device is read anew each time: a new renderer has its own.
 */
private suspend fun watchGpu(window: java.awt.Window, lostAfterMs: List<Long>) {
    if (!com.tmplayer.desktop.os.OsInfo.isWindows) return
    val t0 = System.currentTimeMillis()
    val due = lostAfterMs.sorted().toMutableList()
    var said = 0L
    while (true) {
        delay(50)
        val device = com.tmplayer.desktop.os.GpuDevice.find(window) ?: continue
        val reason = device.removedReason()
        if (reason != 0) {
            if (device.address != said) {
                said = device.address
                println("dev: gpu reason=0x${Integer.toHexString(reason)}")
                System.out.flush()
            }
        } else if (due.isNotEmpty() && System.currentTimeMillis() - t0 >= due.first()) {
            due.removeAt(0)
            println(if (device.remove()) "dev: gpu removed" else "dev: gpu cannot be removed")
            // A paused picture draws nothing by itself, and the loss is seen as a frame is drawn.
            window.repaint()
            System.out.flush()
        }
    }
}

/** When a video restarted on a new renderer has long been open. */
private const val HELD_AFTER_MS = 3_000

/** See `--keys`: each character pressed and let go, `-` and `=` with Ctrl held. */
private suspend fun typeKeys(keys: String) {
    val robot = java.awt.Robot()
    for (c in keys) {
        val ctrl = c == '-' || c == '='
        val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(c.code)
        if (ctrl) robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL)
        robot.keyPress(code)
        robot.keyRelease(code)
        if (ctrl) robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL)
        delay(120)
    }
}

/** See `--press`: one key with its modifiers held, `ctrl+right` or `s`. */
private fun pressKey(spec: String) {
    val robot = java.awt.Robot()
    val parts = spec.lowercase().split('+')
    val mods = parts.dropLast(1).mapNotNull {
        when (it) {
            "ctrl" -> java.awt.event.KeyEvent.VK_CONTROL
            "shift" -> java.awt.event.KeyEvent.VK_SHIFT
            "alt" -> java.awt.event.KeyEvent.VK_ALT
            "meta", "cmd" -> java.awt.event.KeyEvent.VK_META
            else -> null
        }
    }
    val code = when (val name = parts.last()) {
        "left" -> java.awt.event.KeyEvent.VK_LEFT
        "right" -> java.awt.event.KeyEvent.VK_RIGHT
        "up" -> java.awt.event.KeyEvent.VK_UP
        "down" -> java.awt.event.KeyEvent.VK_DOWN
        "space" -> java.awt.event.KeyEvent.VK_SPACE
        "slash", "?" -> java.awt.event.KeyEvent.VK_SLASH
        else -> java.awt.event.KeyEvent.getExtendedKeyCodeForChar(name.first().code)
    }
    mods.forEach(robot::keyPress)
    robot.keyPress(code)
    robot.keyRelease(code)
    mods.reversed().forEach(robot::keyRelease)
}

/**
 * Where [window] is, as one line a script can read: the frame's bounds, its client area (the
 * frame less its insets, whose bottom edge is the one a maximized window lines up with the work
 * area), the work area of its monitor, the Compose [placement] and AWT's `extendedState`.
 * Rectangles read `x,y,WxH`.
 */
private fun geometry(window: Frame, placement: WindowPlacement): String {
    fun Rectangle.text() = "$x,$y,${width}x$height"
    val b = window.bounds
    val i = window.insets
    val client = Rectangle(b.x + i.left, b.y + i.top, b.width - i.left - i.right, b.height - i.top - i.bottom)
    val gc = window.graphicsConfiguration
    val s = Toolkit.getDefaultToolkit().getScreenInsets(gc)
    val work = gc.bounds.let { Rectangle(it.x + s.left, it.y + s.top, it.width - s.left - s.right, it.height - s.top - s.bottom) }
    return "bounds=${b.text()} client=${client.text()} work=${work.text()} " +
        "placement=$placement extendedState=${window.extendedState}"
}
