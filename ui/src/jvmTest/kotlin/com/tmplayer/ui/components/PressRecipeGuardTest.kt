package com.tmplayer.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4 (1.29.12): everything that can be pressed answers the press. Walks the app's, the shared screens'
 * and the desktop's sources: every clickable, toggle, tick row or hold must hand its interaction source to
 * [pressScale] (or `tvPressScale` for a list row) in its own modifier chain, or to `rememberPressSink`
 * in the same function where a tile has a scale of its own. One that must not move says why on a
 * `// no-press:` line just above it; one answered elsewhere (a disc inside, a pill further down) says
 * where on a `// press:` line.
 * Material's buttons are `PressButtonGuardTest`'s, a television's `TmButton` is one of these.
 *
 * Reads the sources as text, so it needs no device.
 */
class PressRecipeGuardTest {

    private val site = Regex("""(?<![A-Za-z0-9_])(clickable|combinedClickable|selectable|toggleable|triStateToggleable|holdOrPress|holdable|pressable)\s*[({]""")
    private val declaration = Regex("""\bfun\s+(<[^>]+>\s*)?([\w.]+\.)?(clickable|holdOrPress|holdable|pressable)\(""")
    private val function = Regex("""^ {0,4}(?:@\w+\s+)*(?:(?:private|internal|public|actual|override|suspend)\s+)*fun\s""")
    private val modifier = Regex("""\b[Mm]odifier\b""")
    private val source = Regex("""interactionSource\s*=\s*([A-Za-z_][\w.]*)""")
    private val firstArgument = Regex("""(?:holdOrPress|holdable|pressable)\(\s*(?:interactionSource\s*=\s*)?([A-Za-z_][\w.]*)""")

    private fun sources(): List<File> {
        val roots = listOf(File("../app/src/main"), File("src/shared"), File("../desktop/src/main"))
        return roots.filter { it.isDirectory }.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
    }

    private fun comment(line: String) = line.trim().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") || it.startsWith("import ") }

    /** The pressables of [text] that have no press recipe and no `no-press` note, as "line: code". */
    private fun offences(text: String): List<String> {
        val lines = text.split('\n')
        val starts = lines.indices.filter { function.containsMatchIn(lines[it]) }
        return lines.indices.filter { i ->
            val line = lines[i]
            if (comment(line) || declaration.containsMatchIn(line) || !site.containsMatchIn(line)) return@filter false
            if ((maxOf(0, i - 3)..i).any { "press:" in lines[it] }) return@filter false
            val call = lines.subList(i, minOf(i + 8, lines.size)).joinToString("\n")
            val name = firstArgument.find(call.substringBefore('\n'))?.groupValues?.get(1) ?: source.find(call)?.groupValues?.get(1)
                ?: return@filter true
            val from = starts.lastOrNull { it <= i } ?: 0
            val to = starts.firstOrNull { it > i } ?: lines.size
            var head = i
            while (head > from && !(modifier.containsMatchIn(lines[head]) && !lines[head].trim().startsWith(".") && !lines[head].trim().startsWith(")"))) head--
            val chain = lines.subList(head, i + 1).filterNot(::comment).joinToString("\n")
            val whole = lines.subList(from, to).filterNot(::comment).joinToString("\n")
            val named = Regex.escape(name)
            !Regex("""(pressScale|tvPressScale)\(\s*$named\b""").containsMatchIn(chain) &&
                !Regex("""rememberPressSink\(\s*$named\b""").containsMatchIn(whole)
        }.map { "${it + 1}: ${lines[it].trim()}" }
    }

    @Test
    fun everyPressableHasThePressRecipe() {
        val all = sources()
        assertTrue("the sources are found from ${File(".").absoluteFile}", all.any { it.name == "TmButton.kt" } && all.any { it.name == "HeroPill.kt" })
        val bad = all.flatMap { f -> offences(f.readText()).map { "${f.path}:$it" } }
        assertEquals("no press recipe (pressScale, tvPressScale, rememberPressSink) and no `// no-press:` note:\n" + bad.joinToString("\n"), emptyList<String>(), bad)
    }

    @Test
    fun theGuardSeesWhatItShould() {
        fun body(chain: String) = "fun Pill(x: Int) {\n    Box(\n        Modifier$chain,\n    )\n}\n"
        assertTrue(offences(body(".clickable { go() }")).isNotEmpty())
        assertTrue(offences(body(".clickable(interactionSource = source, indication = null) { go() }")).isNotEmpty())
        assertTrue(offences(body(".holdable(source, onClick = a, onHold = b)")).isNotEmpty())
        assertTrue(offences(body(".pressScale(other).clickable(interactionSource = source, onClick = a)")).isNotEmpty())
        assertTrue(offences(body(".pressScale(source).clickable(interactionSource = source, onClick = a)")).isEmpty())
        assertTrue("a press in another chain does not count", offences("fun Two() {\n    Box(Modifier.pressScale(source))\n    Box(\n        Modifier.clickable(interactionSource = source, onClick = a),\n    )\n}\n").isNotEmpty())
        assertTrue(offences(body(".tvPressScale(source).holdable(source, a, b)")).isEmpty())
        assertTrue(offences(body("\n        // no-press: the scrim\n        .clickable { close() }")).isEmpty())
        assertTrue("a declaration is not a press", offences("fun Modifier.holdable(a: Int): Modifier = this\n").isEmpty())
    }
}
