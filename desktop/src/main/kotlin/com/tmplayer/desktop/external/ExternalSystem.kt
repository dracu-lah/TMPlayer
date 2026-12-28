package com.tmplayer.desktop.external

import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayAll
import com.tmplayer.data.Td
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopServices
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.desktop.cast.DesktopCast
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.desktop.os.OsInfo
import com.tmplayer.desktop.player.TelegramPlayerMedia
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CoroutineScope
import java.io.File

/** The real computer behind [ExternalPlayback]: its programs, its processes and the app's services. */
object ExternalSystem {

    fun playback(
        scope: CoroutineScope,
        prefs: () -> DesktopPrefs,
        resumeAt: suspend (MediaItem) -> Long,
        notice: (String) -> Unit,
        closePlayer: () -> Unit,
        playHere: (ExternalPress) -> Unit,
    ): ExternalPlayback = ExternalPlayback(
        ExternalDeps(
            os = OsInfo.osTag,
            sandboxed = sandboxed(System::getenv, File("/.flatpak-info").isFile),
            choice = { runCatching { DesktopChoice.parse(prefs().now.externalPlayer) }.getOrDefault(DesktopChoice.TmPlayer) },
            setChoice = { choice -> prefs().update { it.copy(externalPlayer = choice.encode()) } },
            detect = { PlayerDetector(OsInfo.osTag, System::getenv, System.getProperty("user.home").orEmpty(), ::isProgram).detect() },
            isProgram = ::isProgram,
            lookup = { chat, message -> Td.lookupMedia(chat, message) },
            lastKnown = Td::lastKnownSavable,
            downloaded = { DownloadIndex.fileFor(DesktopServices.settings, it.chatId, it.messageId) != null },
            casting = { DesktopCast.state.value != DesktopCast.State.Idle },
            playAll = { PlayAll.isArmed(it.chatId, it.messageId) },
            media = { item, title -> media(item, title, DesktopServices.downloads, DesktopServices.watchCache) },
            resumeAt = resumeAt,
            spawn = ::spawn,
            openFile = OpenExternal::open,
            notice = notice,
            closePlayer = closePlayer,
            playHere = playHere,
            stamp = { com.tmplayer.data.Accounts.stamp },
        ),
        scope,
    )

    /** As the built-in player opens it, but never "Download the whole video first": ours is closed, with nowhere to show it. */
    fun media(item: MediaItem, title: String, downloads: DownloadRunner?, cache: DesktopWatchCache?): TelegramPlayerMedia =
        TelegramPlayerMedia(item, title, downloads, cache, downloadFirst = { false })

    fun sandboxed(env: (String) -> String?, flatpakInfo: Boolean): Boolean =
        flatpakInfo || env("FLATPAK_ID") != null || env("SNAP") != null

    /** A file that can be started: a `.app` bundle on macOS, never a script cmd.exe would reread on Windows. */
    fun isProgram(path: String): Boolean = runCatching {
        val file = File(path)
        when {
            !file.isAbsolute -> false
            OsInfo.isMac && path.trimEnd('/').endsWith(".app", ignoreCase = true) -> file.isDirectory
            OsInfo.isWindows -> file.isFile && file.extension.lowercase() !in setOf("bat", "cmd")
            else -> file.isFile && file.canExecute()
        }
    }.getOrDefault(false)

    private fun spawn(command: List<String>): Started {
        val builder = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
        cleanEnvironment(builder.environment())
        val process = builder.start()
        Logger.i("ExternalPlayback", "Player started")
        return object : Started {
            override fun exitCode(): Int? = if (process.isAlive) null else process.exitValue()
        }
    }

    /**
     * An AppImage puts its own libraries on the loader's path; another program started with them
     * crashes on the mismatch, so what points into the AppImage is taken out.
     */
    fun cleanEnvironment(env: MutableMap<String, String>) {
        val own = env["APPDIR"]?.takeIf { it.length > 1 } ?: return
        for (key in listOf("LD_LIBRARY_PATH", "LD_PRELOAD", "PATH", "XDG_DATA_DIRS")) {
            val value = env[key] ?: continue
            val kept = value.split(':').filterNot { it.startsWith(own) }.joinToString(":")
            if (kept.isEmpty()) env.remove(key) else env[key] = kept
        }
    }
}
