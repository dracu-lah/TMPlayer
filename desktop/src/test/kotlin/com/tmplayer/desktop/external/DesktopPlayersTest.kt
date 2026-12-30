package com.tmplayer.desktop.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlayersTest {

    private fun detect(os: String, vars: Map<String, String>, vararg files: String) =
        PlayerDetector(os, vars::get, "/home/u", files.toSet()::contains).detect()

    @Test
    fun `linux looks on the PATH and in flatpak's launchers`() {
        val found = detect(
            "linux", mapOf("PATH" to "relative:/usr/bin"),
            "relative/mpv", "/usr/bin/vlc", "/var/lib/flatpak/exports/bin/io.mpv.Mpv",
        )
        assertEquals(listOf("/usr/bin/vlc", "/var/lib/flatpak/exports/bin/io.mpv.Mpv"), found.map { it.path })
    }

    @Test
    fun `macos looks in Applications`() {
        val found = detect("macos", emptyMap(), "/Applications/IINA.app/Contents/MacOS/iina-cli", "/home/u/Applications/VLC.app/Contents/MacOS/VLC", "/opt/homebrew/bin/mpv")
        assertEquals(listOf("vlc", "mpv", "iina"), found.map { it.id })
    }

    @Test
    fun `windows looks in the install folders and the PATH`() {
        val found = detect(
            "windows",
            mapOf("ProgramFiles" to "C:\\Program Files", "ProgramFiles(x86)" to "C:\\Program Files (x86)", "PATH" to "D:\\tools;\"C:\\x y\""),
            "C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe",
            "C:\\x y\\mpv.exe",
            "C:\\Program Files\\MPC-HC\\mpc-hc64.exe",
            "C:\\Program Files\\DAUM\\PotPlayer\\PotPlayerMini64.exe",
        )
        assertEquals(listOf("vlc", "mpv", "mpc-hc", "potplayer"), found.map { it.id })
    }

    @Test
    fun `nothing installed finds nothing`() {
        assertEquals(emptyList<DesktopPlayer>(), detect("linux", emptyMap()))
    }

    @Test
    fun `the arguments are a list, and a title from a chat cannot add one`() {
        val vlc = DesktopPlayer("vlc", "VLC", "/opt/My Players/vlc", PlayerKind.Vlc)
        val command = PlayerCommand.of(vlc, "http://127.0.0.1:5/t/a.mkv", "-x \"y\"\n--z\\", 90_500, "linux")
        assertEquals(listOf("/opt/My Players/vlc", "--meta-title=-x 'y' --z", "--start-time=90", "http://127.0.0.1:5/t/a.mkv"), command)
    }

    @Test
    fun `each player's own way of starting at a place`() {
        val url = "http://127.0.0.1:5/t/a.mkv"
        fun of(path: String, os: String = "linux") = PlayerCommand.of(PlayerDetector.program(path), url, "", 3_725_000, os).drop(1)
        assertEquals(listOf("--start=3725", "--", url), of("/usr/bin/mpv"))
        assertEquals(listOf(url, "/start", "3725000"), of("C:\\MPC-HC\\mpc-hc64.exe", "windows"))
        assertEquals(listOf(url, "/seek=01:02:05"), of("C:\\P\\PotPlayerMini64.exe", "windows"))
        assertEquals(listOf("--no-stdin", "--mpv-start=3725", url), of("/Applications/IINA.app/Contents/MacOS/iina-cli", "macos"))
        assertEquals(listOf(url), of("/usr/bin/celluloid"))
        assertEquals(listOf("open", "-a", "/Applications/Movist.app", url), PlayerCommand.of(PlayerDetector.program("/Applications/Movist.app"), url, "", 0, "macos"))
    }

    @Test
    fun `only our address or a full path is ever handed over`() {
        val mpv = PlayerDetector.program("/usr/bin/mpv")
        assertThrows(IllegalArgumentException::class.java) { PlayerCommand.of(mpv, "-script=x", "", 0, "linux") }
        assertThrows(IllegalArgumentException::class.java) { PlayerCommand.of(mpv, "http://example.org/a", "", 0, "linux") }
        assertEquals("/v/-a.mkv", PlayerCommand.of(mpv, "/v/-a.mkv", "", 0, "linux").last())
    }

    @Test
    fun `the stored choice survives garbage`() {
        for (choice in listOf(DesktopChoice.TmPlayer, DesktopChoice.Ask, DesktopChoice.Known("vlc"), DesktopChoice.Program("/usr/bin/x y"), DesktopChoice.Program("C:\\a.exe"), DesktopChoice.Program("\\\\pc\\share\\a.exe"))) {
            assertEquals(choice, DesktopChoice.parse(choice.encode()))
        }
        for (bad in listOf(null, "player:rm", "program:relative", "program:", "app:a.b/c.D", "program:/a\nb", "x".repeat(10_000))) {
            assertEquals(DesktopChoice.TmPlayer, DesktopChoice.parse(bad))
        }
    }

    @Test
    fun `a boxed copy is known, and an AppImage's libraries stay at home`() {
        assertTrue(ExternalSystem.sandboxed(mapOf("FLATPAK_ID" to "x")::get, false))
        assertTrue(ExternalSystem.sandboxed({ null }, true))
        assertFalse(ExternalSystem.sandboxed({ null }, false))
        val env = mutableMapOf("APPDIR" to "/tmp/.mount_x", "LD_LIBRARY_PATH" to "/tmp/.mount_x/usr/lib", "PATH" to "/tmp/.mount_x/usr/bin:/usr/bin")
        // An AppImage is Linux's, so its rule is asked with Linux's separator on every computer.
        com.tmplayer.desktop.os.ChildEnvironment.clean(env, launcher = null, separator = ':')
        assertEquals(null, env["LD_LIBRARY_PATH"])
        assertEquals("/usr/bin", env["PATH"])
        val started = mutableMapOf("APPDIR" to "/tmp/.mount_x")
        ExternalSystem.cleanEnvironment(started)
        assertEquals(emptyMap<String, String>(), started)
    }
}
