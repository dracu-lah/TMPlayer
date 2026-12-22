package com.tmplayer.ui.components

import java.io.File
import org.junit.Test
import org.junit.Assert.assertTrue

/**
 * A file that opens a window or a sheet of its own must also draw a way out of it (CB-1): a button,
 * or one of the shared parts that brings Close with it. Back and a tap outside are not enough, for
 * a viewer who cannot see them.
 */
class WayOutSourceTest {

    private val opens = Regex("""(?<![A-Za-z])(Dialog|BasicAlertDialog|ModalBottomSheet|FloatingWindow)\(\s*(onDismiss|onDismissRequest)\b""")
    private val waysOut = Regex("""CloseButton|confirmButton|dismissButton|TextButton|TmButton|TmSecondaryButton|ReviewButton|TvPill|OverlayButton|PressIconButton""")

    /** A window with no button of its own: what it holds draws the way out, or it is a picture. */
    private val drawnElsewhere = setOf("ShowMenu.kt", "DetailHero.kt", "FloatingWindow.kt")

    @Test
    fun everyWindowHasAWayOutOnScreen() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val sources = listOf("ui/src/shared/kotlin", "app/src/main/java", "desktop/src/main/kotlin")
        val missing = sources.flatMap { File(root, it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .filter { it.name !in drawnElsewhere }
            .filter { file -> file.readText().let { opens.containsMatchIn(it) && !waysOut.containsMatchIn(it) } }
            .map { it.name }
        assertTrue("no way out on screen: $missing", missing.isEmpty())
    }
}
