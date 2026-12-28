package com.tmplayer.desktop.external

/** Which command line a player understands; [Other] is any program the viewer picked. */
enum class PlayerKind { Vlc, Mpv, Mpc, PotPlayer, Iina, Other }

/** A program TMPlayer can hand a video to: [id] is what the setting keeps, [path] what is started. */
data class DesktopPlayer(val id: String, val name: String, val path: String, val kind: PlayerKind)

/**
 * The computer's "Default player" setting, kept in `desktop.properties` (a program's path means
 * nothing on another device, so it is not the phone's synced `default_player`). The stored text is
 * a file anyone can edit: anything unknown is [TmPlayer].
 */
sealed interface DesktopChoice {
    data object TmPlayer : DesktopChoice
    data object Ask : DesktopChoice

    /** A detected player by [id]. */
    data class Known(val id: String) : DesktopChoice

    /** The program the viewer picked in a file dialog. */
    data class Program(val path: String) : DesktopChoice

    fun encode(): String = when (this) {
        TmPlayer -> ""
        Ask -> ASK
        is Known -> "$KNOWN$id"
        is Program -> "$PROGRAM$path"
    }

    companion object {
        private const val ASK = "ask"
        private const val KNOWN = "player:"
        private const val PROGRAM = "program:"
        private const val MAX = 4096

        fun parse(stored: String?): DesktopChoice {
            val text = stored.orEmpty()
            if (text.length > MAX || text.any { it.isISOControl() }) return TmPlayer
            return when {
                text == ASK -> Ask
                text.startsWith(KNOWN) -> text.removePrefix(KNOWN).takeIf { it in PlayerDetector.IDS }?.let(::Known) ?: TmPlayer
                text.startsWith(PROGRAM) -> text.removePrefix(PROGRAM).takeIf { ABSOLUTE.containsMatchIn(it) }?.let(::Program) ?: TmPlayer
                else -> TmPlayer
            }
        }

        /** A full path of any OS, read the same everywhere; whether it can be started is asked when it is. */
        private val ABSOLUTE = Regex("""^(/|\\\\|[A-Za-z]:[\\/])""")
    }
}

/**
 * Finds the players installed on this computer: the usual install folders and the PATH on Windows,
 * /Applications on macOS, the PATH and Flatpak's launchers on Linux. The file system and the
 * environment are passed in, so every OS is tested on any.
 */
class PlayerDetector(
    private val os: String,
    private val env: (String) -> String?,
    private val home: String,
    private val isProgram: (String) -> Boolean,
) {
    fun detect(): List<DesktopPlayer> = SPECS.mapNotNull { spec ->
        val path = candidates(spec).firstOrNull(isProgram) ?: return@mapNotNull null
        DesktopPlayer(spec.id, spec.name, path, spec.kind)
    }

    private fun candidates(spec: Spec): List<String> = when (os) {
        "windows" -> {
            val roots = listOfNotNull(env("ProgramFiles"), env("ProgramW6432"), env("ProgramFiles(x86)"), env("LOCALAPPDATA")?.let { "$it\\Programs" })
            val folders = path(';') + roots.flatMap { root -> spec.windowsFolders.map { "$root\\$it" } }
            spec.windowsExes.flatMap { exe -> folders.map { "${it.trimEnd('\\')}\\$exe" } }
        }
        "macos" -> {
            val bundles = listOfNotNull(spec.macBinary).flatMap { listOf("/Applications/$it", "$home/Applications/$it") }
            bundles + listOfNotNull(spec.command).flatMap { command ->
                (path(':') + listOf("/opt/homebrew/bin", "/usr/local/bin")).map { "$it/$command" }
            }
        }
        else -> {
            val own = listOfNotNull(spec.command).flatMap { command -> path(':').map { "$it/$command" } }
            own + listOfNotNull(spec.flatpak).flatMap {
                listOf("/var/lib/flatpak/exports/bin/$it", "$home/.local/share/flatpak/exports/bin/$it")
            }
        }
    }

    /** The PATH's folders; a relative one would depend on where TMPlayer was started from, so it is skipped. */
    private fun path(separator: Char): List<String> = env("PATH").orEmpty().split(separator)
        .map { it.trim().trim('"').trimEnd('/') }
        .filter { it.startsWith('/') || (it.length > 2 && it[1] == ':') }

    private class Spec(
        val id: String,
        val name: String,
        val kind: PlayerKind,
        val command: String? = null,
        val flatpak: String? = null,
        val macBinary: String? = null,
        val windowsExes: List<String> = emptyList(),
        val windowsFolders: List<String> = emptyList(),
    )

    companion object {
        private val SPECS = listOf(
            Spec(
                "vlc", "VLC", PlayerKind.Vlc, "vlc", "org.videolan.VLC", "VLC.app/Contents/MacOS/VLC",
                listOf("vlc.exe"), listOf("VideoLAN\\VLC"),
            ),
            Spec("mpv", "mpv", PlayerKind.Mpv, "mpv", "io.mpv.Mpv", "mpv.app/Contents/MacOS/mpv", listOf("mpv.exe"), listOf("mpv", "mpv.net")),
            Spec("iina", "IINA", PlayerKind.Iina, macBinary = "IINA.app/Contents/MacOS/iina-cli"),
            Spec(
                "mpc-hc", "MPC-HC", PlayerKind.Mpc,
                windowsExes = listOf("mpc-hc64.exe", "mpc-hc.exe"),
                windowsFolders = listOf("MPC-HC", "MPC-HC64", "K-Lite Codec Pack\\MPC-HC64"),
            ),
            Spec(
                "potplayer", "PotPlayer", PlayerKind.PotPlayer,
                windowsExes = listOf("PotPlayerMini64.exe", "PotPlayerMini.exe"),
                windowsFolders = listOf("DAUM\\PotPlayer"),
            ),
        )

        val IDS: Set<String> = SPECS.mapTo(HashSet()) { it.id }

        /** The id a program picked by hand goes under in a list. */
        const val PROGRAM_ID = "program"

        /** [path] as a player: the command line of the one its file name is, else a plain "open this". */
        fun program(path: String): DesktopPlayer {
            val file = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            val base = file.substringBeforeLast('.').ifBlank { file }
            val kind = if (file.endsWith(".app", ignoreCase = true)) {
                PlayerKind.Other
            } else {
                when (base.lowercase()) {
                    "vlc" -> PlayerKind.Vlc
                    "mpv" -> PlayerKind.Mpv
                    "mpc-hc", "mpc-hc64", "mpc-be", "mpc-be64" -> PlayerKind.Mpc
                    "potplayermini", "potplayermini64" -> PlayerKind.PotPlayer
                    "iina-cli" -> PlayerKind.Iina
                    else -> PlayerKind.Other
                }
            }
            return DesktopPlayer(PROGRAM_ID, base, path, kind)
        }
    }
}

/**
 * The argument list that starts a player, never a shell line. [target] is our own loopback address
 * or an absolute file path, so it can never be read as an option; the title comes from a chat and
 * is cleaned.
 */
object PlayerCommand {

    fun of(player: DesktopPlayer, target: String, title: String, startMs: Long, os: String): List<String> {
        require(isTarget(target)) { "Not an address or a full path" }
        val name = clean(title)
        val seconds = (startMs / 1000).coerceAtLeast(0)
        return when (player.kind) {
            PlayerKind.Vlc -> buildList {
                add(player.path)
                if (name.isNotEmpty()) add("--meta-title=$name")
                if (seconds > 0) add("--start-time=$seconds")
                add(target)
            }
            PlayerKind.Mpv -> buildList {
                add(player.path)
                if (name.isNotEmpty()) add("--force-media-title=$name")
                if (seconds > 0) add("--start=$seconds")
                add("--")
                add(target)
            }
            PlayerKind.Iina -> buildList {
                add(player.path)
                add("--no-stdin")
                if (name.isNotEmpty()) add("--mpv-force-media-title=$name")
                if (seconds > 0) add("--mpv-start=$seconds")
                add(target)
            }
            PlayerKind.Mpc -> listOf(player.path, target) + if (seconds > 0) listOf("/start", (seconds * 1000).toString()) else emptyList()
            PlayerKind.PotPlayer -> listOf(player.path, target) +
                if (seconds > 0) listOf("/seek=%02d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)) else emptyList()
            PlayerKind.Other ->
                if (os == "macos" && player.path.trimEnd('/').endsWith(".app", ignoreCase = true)) {
                    listOf("open", "-a", player.path, target)
                } else {
                    listOf(player.path, target)
                }
        }
    }

    private fun isTarget(target: String): Boolean =
        target.startsWith("http://127.0.0.1:") || target.startsWith('/') || target.startsWith("\\\\") ||
            (target.length > 2 && target[0].isLetter() && target[1] == ':')

    /**
     * No control characters or new lines; no double quote and no backslash at the end, which the
     * JDK does not escape in a Windows command line and would let a title add arguments.
     */
    fun clean(title: String): String =
        title.map { if (it.isISOControl() || it == '\u2028' || it == '\u2029') ' ' else if (it == '"') '\'' else it }
            .joinToString("").take(MAX_TITLE).trim().trimEnd('\\')

    private const val MAX_TITLE = 200
}
