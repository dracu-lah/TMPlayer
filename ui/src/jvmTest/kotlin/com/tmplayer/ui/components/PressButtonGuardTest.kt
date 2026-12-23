package com.tmplayer.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MI5: every native filled, tonal and outlined button and every round icon button is one of
 * [PressButton], [PressTonalButton], [PressOutlinedButton] and [PressIconButton], so the press feel
 * (0.98 pills, 0.92 round, 100 ms, no bounce) is one thing and a new screen cannot forget it. A bare
 * Material `Button(...)`, `OutlinedButton(...)`, `FilledTonalButton(...)` or `IconButton(...)` in the
 * app, the shared screens or the desktop fails. Text buttons are not part of it.
 *
 * Reads the sources as text, so it needs no device.
 */
class PressButtonGuardTest {

    private val names = listOf("Button", "OutlinedButton", "FilledTonalButton", "IconButton")

    private fun sources(): List<File> {
        val roots = listOf(File("src"), File("../app/src/main"), File("../desktop/src/main"))
        return roots.filter { it.isDirectory }.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" && "/build/" !in it.path && "/jvmTest/" !in it.path }.toList()
        }
    }

    /** The calls of Material's [name] in [text]: the line is a call by that name, and the file imports it from Material or writes it in full. */
    private fun offences(text: String): List<String> {
        val out = mutableListOf<String>()
        for (name in names) {
            val imported = Regex("""import androidx\.compose\.material3\.($name|\*)\s*$""", RegexOption.MULTILINE).containsMatchIn(text)
            val bare = Regex("""(?<![A-Za-z0-9_.])$name\(""")
            val full = Regex("""androidx\.compose\.material3\.$name\(""")
            for (line in text.lineSequence()) {
                val t = line.trim()
                if (t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")) continue
                if ((imported && bare.containsMatchIn(t)) || full.containsMatchIn(t)) out += t
            }
        }
        return out
    }

    @Test
    fun noBareMaterialButtonOutsideThePressButtons() {
        val all = sources()
        assertTrue("the sources are found from ${File(".").absoluteFile}", all.any { it.name == "PressButtons.kt" })
        assertTrue("the desktop's sources are found", all.any { it.path.contains("desktop") })
        val bad = all.filter { it.name != "PressButtons.kt" }.flatMap { f -> offences(f.readText()).map { "${f.path}: $it" } }
        assertEquals(
            "a bare Material button has no press feel; use PressButton, PressTonalButton, PressOutlinedButton or PressIconButton:\n" + bad.joinToString("\n"),
            emptyList<String>(),
            bad,
        )
    }

    @Test
    fun theGuardSeesWhatItShould() {
        assertTrue(offences("import androidx.compose.material3.Button\n\nButton(onClick = a) { }").isNotEmpty())
        assertTrue(offences("import androidx.compose.material3.OutlinedButton\n    OutlinedButton(onClick = a) { }").isNotEmpty())
        assertTrue(offences("    androidx.compose.material3.IconButton(onClick = a) { }").isNotEmpty())
        assertTrue(offences("import androidx.compose.material3.*\nFilledTonalButton(onClick = a) { }").isNotEmpty())
        assertTrue("the press versions are fine", offences("PressButton(onClick = a) { }\nPressIconButton(onClick = a) { }").isEmpty())
        assertTrue("a name from elsewhere is not Material's", offences("import androidx.tv.material3.Button as TvButton\nTvButton(onClick = a) { }").isEmpty())
        assertTrue("a text button is not part of it", offences("import androidx.compose.material3.TextButton\nTextButton(onClick = a) { }").isEmpty())
    }

    /** AN-1a: switches, ticks, radios and chips that can be chosen go through Toggles.kt, so their motion is one. */
    @Test
    fun noBareMaterialToggleOutsideTheSharedOnes() {
        val bare = Regex("""(?<![A-Za-z0-9_])(Switch|Checkbox|TriStateCheckbox|RadioButton|FilterChip)\(""")
        // The profile screens are another task's (AN-1a leaves them).
        val skip = setOf("Toggles.kt", "ProfileFlow.kt")
        val bad = sources().filter { it.name !in skip }.flatMap { f ->
            val text = f.readText()
            if (!text.contains("androidx.compose.material3")) return@flatMap emptyList()
            // The app's Settings has its own private `Switch(`, a drawn one for its rows: only that name is let off there.
            val own = f.name == "SettingsScreen.kt" && text.contains("private fun Switch(") && !text.contains("import androidx.compose.material3.Switch\n")
            text.lineSequence().map { it.trim() }.filter { line -> !line.startsWith("*") && !line.startsWith("//") && bare.findAll(line).any { !(own && it.groupValues[1] == "Switch") } }
                .map { "${f.path}: $it" }.toList()
        }
        assertEquals("use TmSwitch, TmCheckbox, TmRadioButton or TmFilterChip:\n" + bad.joinToString("\n"), emptyList<String>(), bad)
    }
}
