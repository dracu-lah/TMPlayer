package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * "Add to the app menu" for the AppImage, which nothing installs: off until asked, it writes the
 * packaged launcher and icons to the user's data folder, with `Exec` pointing at the AppImage.
 *
 * As with [LaunchAtLogin] the state is read from disk, never stored. A launcher TMPlayer wrote
 * carries [MARK] and lists the icons it brought, and only those files are ever changed or removed.
 * Where the menu already has an entry from elsewhere (AppImageLauncher, Gear Lever, one made by
 * hand) the switch is not offered at all.
 */
class AppMenuEntry(
    /** The AppImage file and the folder it is mounted at, or null for any other kind of run. */
    private val appImage: AppImage?,
    /** `$XDG_DATA_HOME`, usually `~/.local/share`. */
    private val dataHome: File,
) {
    data class AppImage(val file: String, val appDir: File)

    enum class State { Off, On, OtherCopy, Unavailable }

    data class Result(val state: State, val ok: Boolean)

    private val applications get() = File(dataHome, "applications")
    private val entry get() = File(applications, ENTRY)
    private fun packaged(image: AppImage) = File(image.appDir, "usr/share")

    /** What the menu has now. Never throws. */
    fun state(): State {
        val image = appImage ?: return State.Unavailable
        return runCatching { stateOf(image) }
            .onFailure { Logger.w(TAG, "app menu: ${it.message}") }
            .getOrDefault(State.Unavailable)
    }

    /** Adds or removes the entry and says what is on disk afterwards. */
    fun set(on: Boolean): Result {
        val image = appImage
        val before = state()
        if (image == null || before == State.Unavailable) return Result(State.Unavailable, ok = false)
        val done = runCatching { if (on) write(image) else remove() }
            .onFailure { Logger.w(TAG, "app menu: ${it.message}") }
            .isSuccess
        val after = state()
        return Result(after, ok = done && after == if (on) State.On else State.Off)
    }

    private fun stateOf(image: AppImage): State {
        if (!exists(entry)) {
            return when {
                anotherEntryFor(image.file) -> State.Unavailable
                !File(packaged(image), "applications/$ENTRY").isFile -> State.Unavailable
                else -> State.Off
            }
        }
        val lines = ours() ?: return State.Unavailable
        if (lines.any { it.trim() == "Hidden=true" }) return State.Off
        val exec = lines.firstOrNull { it.startsWith(EXEC) } ?: return State.Off
        val program = LinuxAutostart.firstToken(unescape(exec.removePrefix(EXEC)))
        return if (program == image.file) State.On else State.OtherCopy
    }

    /** The lines of the launcher at our name if TMPlayer wrote it, else null. */
    private fun ours(): List<String>? = lines(entry)?.takeIf { MARK in it }

    private fun lines(file: File): List<String>? {
        val path = file.toPath()
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_ENTRY_BYTES) return null
        return runCatching { file.readText().lines() }.getOrNull()
    }

    /** Some other launcher in the user's menu already starts this AppImage. */
    private fun anotherEntryFor(appImage: String): Boolean {
        val quoted = LinuxAutostart.quote(appImage)
        val bare = Regex("(^|\\s)" + Regex.escape(appImage) + "(\\s|$)")
        return applications.listFiles().orEmpty()
            .filter { it.name.endsWith(".desktop") && it.name != ENTRY }
            .any { file ->
                lines(file).orEmpty().filter { it.startsWith(EXEC) }.any { line ->
                    val exec = unescape(line.removePrefix(EXEC))
                    quoted in exec || bare.containsMatchIn(exec)
                }
            }
    }

    private fun write(image: AppImage) {
        val source = File(packaged(image), "applications/$ENTRY").readText()
        val before = ours()?.let(::listedIcons).orEmpty()
        // An icon already there that no earlier entry of ours brought belongs to someone else.
        val icons = packagedIcons(packaged(image)).filter { it in before || !exists(File(dataHome, it)) }
        replace(entry, launcher(source, image.file, icons).toByteArray())
        for (icon in icons) replace(File(dataHome, icon), File(packaged(image), icon).readBytes())
    }

    private fun remove() {
        val lines = ours() ?: return
        for (icon in listedIcons(lines)) Files.deleteIfExists(File(dataHome, icon).toPath())
        Files.delete(entry.toPath())
    }

    /** The icons our launcher says it brought; anything that is not one of our icons' paths is ignored. */
    private fun listedIcons(lines: List<String>): List<String> =
        lines.firstOrNull { it.startsWith(ICONS_KEY) }?.removePrefix(ICONS_KEY)
            ?.split(';').orEmpty().filter { ICON_PATH.matches(it) && ".." !in it }

    private fun packagedIcons(share: File): List<String> =
        File(share, "icons/hicolor").listFiles().orEmpty()
            .flatMap { size -> listOf("png", "svg").map { "icons/hicolor/${size.name}/apps/$ID.$it" } }
            .filter { File(share, it).isFile }
            .sorted()

    /** Whole or not at all, and never through a link someone left at the name. */
    private fun replace(target: File, bytes: ByteArray) {
        val folder: Path = target.parentFile.toPath()
        Files.createDirectories(folder)
        val part = Files.createTempFile(folder, ".tmplayer", ".part")
        try {
            Files.write(part, bytes)
            // A temporary file is made for its owner alone.
            part.toFile().setReadable(true, false)
            Files.move(part, target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(part)
        }
    }

    private fun exists(file: File) = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    companion object {
        private const val TAG = "AppMenuEntry"
        private const val ID = "io.github.dracu_lah.TMPlayer"
        internal const val ENTRY = "$ID.desktop"
        internal const val MARK = "X-TMPlayer-Written=true"
        private const val ICONS_KEY = "X-TMPlayer-Icons="
        private const val EXEC = "Exec="
        private const val MAX_ENTRY_BYTES = 256 * 1024L
        private val ICON_PATH = Regex("icons/hicolor/[0-9a-z]+/apps/${Regex.escape(ID)}\\.(png|svg)")

        /** The packaged launcher, started from [appImage] and marked as TMPlayer's own. */
        internal fun launcher(packaged: String, appImage: String, icons: List<String>): String {
            val program = escape(LinuxAutostart.quote(appImage))
            val out = mutableListOf<String>()
            for (line in packaged.trimEnd().lines()) {
                if (!line.startsWith(EXEC)) {
                    out += line
                    if (line.trim() == "[Desktop Entry]") {
                        out += MARK
                        out += ICONS_KEY + icons.joinToString("") { "$it;" }
                        // A menu hides the entry once the AppImage is deleted. TryExec is a plain path, never quoted.
                        out += "TryExec=" + escape(appImage)
                    }
                    continue
                }
                val command = line.removePrefix(EXEC)
                val space = command.indexOf(' ')
                out += EXEC + program + if (space < 0) "" else command.substring(space)
            }
            return out.joinToString("\n", postfix = "\n")
        }

        /** A desktop file value writes a backslash twice, on top of `Exec`'s own quoting. */
        private fun escape(value: String) = value.replace("\\", "\\\\")

        private fun unescape(value: String) = value.replace("\\\\", "\\")

        /**
         * The AppImage this run was started from, or null. `APPIMAGE` alone is not enough: a
         * program started by another AppImage inherits its variables, so the running launcher has
         * to be inside `APPDIR` too.
         */
        internal fun appImage(
            env: Map<String, String> = System.getenv(),
            property: (String) -> String? = System::getProperty,
        ): AppImage? = runCatching {
            if (env["FLATPAK_ID"] != null || env["SNAP"] != null) return null
            val file = env["APPIMAGE"].orEmpty()
            val dir = env["APPDIR"].orEmpty()
            val launcher = property("jpackage.app-path").orEmpty()
            // A line break in the path would write lines of its own into the launcher.
            if (!File(file).isAbsolute || !File(file).isFile || file.any { it.isISOControl() }) return null
            if (dir.isBlank() || launcher.isBlank()) return null
            if (!File(launcher).canonicalFile.toPath().startsWith(File(dir).canonicalFile.toPath())) return null
            AppImage(file, File(dir))
        }.getOrNull()

        /** For this run, with the real places. */
        fun system(): AppMenuEntry {
            val dataHome = System.getenv("XDG_DATA_HOME")?.let(::File)?.takeIf { it.isAbsolute }
                ?: File(System.getProperty("user.home").orEmpty(), ".local/share")
            return AppMenuEntry(if (OsInfo.isWindows || OsInfo.isMac) null else appImage(), dataHome)
        }
    }
}
