package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AppMenuEntryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** The entry is the AppImage's, so its paths are Linux's; on Windows the app never makes one. */
    @Before
    fun notOnWindows() = assumeFalse(OsInfo.isWindows)

    private val dataHome by lazy { tmp.newFolder("share") }
    private val applications get() = File(dataHome, "applications")
    private val entry get() = File(applications, AppMenuEntry.ENTRY)
    private val icon get() = File(dataHome, "icons/hicolor/256x256/apps/io.github.dracu_lah.TMPlayer.png")
    private val appDir by lazy {
        tmp.newFolder("mount").also { dir ->
            File(dir, "usr/share/applications").mkdirs()
            File("packaging/linux/${AppMenuEntry.ENTRY}").copyTo(File(dir, "usr/share/applications/${AppMenuEntry.ENTRY}"))
            File(dir, "usr/share/icons/hicolor/256x256/apps").mkdirs()
            File(dir, "usr/share/icons/hicolor/256x256/apps/io.github.dracu_lah.TMPlayer.png").writeText("icon")
        }
    }

    private fun image(name: String = "TMPlayer.AppImage"): String = File(tmp.root, name).apply { writeText("app") }.absolutePath

    private fun menu(file: String = image()) = AppMenuEntry(AppMenuEntry.AppImage(file, appDir), dataHome)

    @Test
    fun `off until pressed, then the launcher and icon are written and taken away again`() {
        val file = image()
        val menu = menu(file)
        assertEquals(AppMenuEntry.State.Off, menu.state())
        assertFalse(entry.exists())

        assertEquals(AppMenuEntry.Result(AppMenuEntry.State.On, ok = true), menu.set(true))
        val lines = entry.readText().lines()
        assertTrue("TryExec=$file" in lines)
        assertTrue("Exec=\"$file\"" in lines)
        assertTrue("Exec=\"$file\" --go=resume" in lines)
        assertFalse(lines.any { it.startsWith("Exec=tmplayer") })
        assertEquals("icon", icon.readText())

        assertEquals(AppMenuEntry.Result(AppMenuEntry.State.Off, ok = true), menu.set(false))
        assertFalse(entry.exists())
        assertFalse(icon.exists())
        assertEquals(listOf<String>(), applications.list()?.toList())
    }

    @Test
    fun `spaces, percents, quotes, dollars and backslashes in the path survive`() {
        val menu = menu(image("My \"TM\" 100% \$HOME `x` a\\b.AppImage"))
        assertEquals(AppMenuEntry.Result(AppMenuEntry.State.On, ok = true), menu.set(true))
        assertEquals(AppMenuEntry.State.On, menu.state())
    }

    @Test
    fun `a moved AppImage reads as another copy and turning it on repoints the entry`() {
        menu(image("old.AppImage")).set(true)
        val moved = menu(image("new.AppImage"))
        assertEquals(AppMenuEntry.State.OtherCopy, moved.state())
        assertEquals(AppMenuEntry.Result(AppMenuEntry.State.On, ok = true), moved.set(true))
        moved.set(false)
        assertFalse(icon.exists())
    }

    @Test
    fun `a file TMPlayer did not write is never touched`() {
        applications.mkdirs()
        entry.writeText("[Desktop Entry]\nName=Mine\nExec=tmplayer\n")
        val menu = menu()
        assertEquals(AppMenuEntry.State.Unavailable, menu.state())
        assertFalse(menu.set(false).ok)
        assertFalse(menu.set(true).ok)
        assertEquals("[Desktop Entry]\nName=Mine\nExec=tmplayer\n", entry.readText())
    }

    @Test
    fun `a link at the name is left alone, and so is what it points at`() {
        applications.mkdirs()
        val elsewhere = tmp.newFile("elsewhere.desktop").apply { writeText("${AppMenuEntry.MARK}\n") }
        Files.createSymbolicLink(entry.toPath(), elsewhere.toPath())
        val menu = menu()
        assertEquals(AppMenuEntry.State.Unavailable, menu.state())
        menu.set(false)
        assertTrue(Files.isSymbolicLink(entry.toPath()))
        assertEquals("${AppMenuEntry.MARK}\n", elsewhere.readText())
    }

    @Test
    fun `an icon that was already there stays, on the way in and out`() {
        icon.parentFile.mkdirs()
        icon.writeText("theirs")
        val menu = menu()
        assertTrue(menu.set(true).ok)
        assertTrue(menu.set(false).ok)
        assertEquals("theirs", icon.readText())
    }

    @Test
    fun `an entry of ours naming other files removes none of them`() {
        val keep = tmp.newFile("keep")
        applications.mkdirs()
        entry.writeText("[Desktop Entry]\n${AppMenuEntry.MARK}\nX-TMPlayer-Icons=../keep;${keep.absolutePath};\nExec=x\n")
        assertTrue(menu().set(false).ok)
        assertTrue(keep.exists())
    }

    @Test
    fun `no switch where AppImageLauncher or Gear Lever already made an entry`() {
        applications.mkdirs()
        val file = image()
        File(applications, "appimagekit_abc-TMPlayer.desktop").writeText("[Desktop Entry]\nExec=$file %U\n")
        assertEquals(AppMenuEntry.State.Unavailable, menu(file).state())
        File(applications, "appimagekit_abc-TMPlayer.desktop").writeText("[Desktop Entry]\nExec=env A=1 \"$file\"\n")
        assertEquals(AppMenuEntry.State.Unavailable, menu(file).state())
        // One for a different file is not this one.
        File(applications, "appimagekit_abc-TMPlayer.desktop").writeText("[Desktop Entry]\nExec=$file.old\n")
        assertEquals(AppMenuEntry.State.Off, menu(file).state())
    }

    @Test
    fun `a data folder that cannot be written says so and stays off`() {
        applications.writeText("a file where the folder should be")
        assertEquals(AppMenuEntry.Result(AppMenuEntry.State.Off, ok = false), menu().set(true))
    }

    @Test
    fun `only an AppImage that this program runs from counts`() {
        val file = image()
        val env = mapOf("APPIMAGE" to file, "APPDIR" to appDir.path)
        val inside = { _: String -> File(appDir, "usr/lib/tmplayer/bin/TMPlayer").path }
        assertEquals(file, AppMenuEntry.appImage(env, inside)?.file)
        // Another AppImage's variables, inherited by an installed copy.
        assertNull(AppMenuEntry.appImage(env) { "/opt/tmplayer/bin/TMPlayer" })
        assertNull(AppMenuEntry.appImage(env) { null })
        assertNull(AppMenuEntry.appImage(env - "APPIMAGE", inside))
        assertNull(AppMenuEntry.appImage(env - "APPDIR", inside))
        assertNull(AppMenuEntry.appImage(env + ("FLATPAK_ID" to "x"), inside))
        assertNull(AppMenuEntry.appImage(env + ("APPIMAGE" to image("a\nExec=b.AppImage")), inside))
        assertEquals(AppMenuEntry.State.Unavailable, AppMenuEntry(null, dataHome).state())
    }
}
