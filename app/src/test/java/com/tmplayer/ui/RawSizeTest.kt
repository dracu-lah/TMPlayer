package com.tmplayer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Text sizes, corners, colours and spacing come from the theme. Each file's written-out figures are
 * counted against `raw-sizes.txt`, which may only shrink: a new one fails here with its line. A
 * figure that has to stay says why on the line, with `size-ok: reason`.
 */
class RawSizeTest {

    private val steps = setOf("0", "1", "2", "4", "8", "12", "16", "20", "24", "32", "40", "48")
    private val literal = Regex("""\b\d+(\.\d+)?\.sp\b|textSize="[0-9.]+sp"|RoundedCornerShape\(\d+(\.\d+)?\.dp|\bColor\(0x[0-9A-Fa-f]+""")
    private val spaced = Regex("""\b(padding|PaddingValues|spacedBy|height)\(([^()]*)\)""")
    private val dp = Regex("""\b(\d+(\.\d+)?)\.dp\b""")

    private fun offences(text: String): List<String> = text.lines().flatMapIndexed { index, line ->
        val code = line.substringBefore("//").trim()
        if ("size-ok:" in line || code.startsWith("*") || code.startsWith("/*")) return@flatMapIndexed emptyList()
        val off = spaced.findAll(code).flatMap { call -> dp.findAll(call.groupValues[2]) }
            .filter { it.groupValues[1] !in steps }.map { it.value }
        (literal.findAll(code).map { it.value } + off).map { "${index + 1}: $it" }.toList()
    }

    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    private fun sources(): List<File> = listOf("app/src/main/java", "ui/src", "app/src/main/res/layout").flatMap { folder ->
        File(root, folder).walkTopDown().filter { file ->
            val path = file.invariantSeparatorsPath
            (file.extension == "kt" || file.extension == "xml") && "/theme/" !in path && !path.contains(Regex("Test[/]"))
        }.toList()
    }

    @Test
    fun `no file gains a written out size, corner, colour or spacing`() {
        val allowedFile = File(root, "app/src/test/resources/raw-sizes.txt")
        val found = sources().associate { it.relativeTo(root).invariantSeparatorsPath to offences(it.readText()) }
            .filterValues { it.isNotEmpty() }
        if (System.getenv("RAW_SIZES_WRITE") != null) {
            allowedFile.parentFile!!.mkdirs()
            allowedFile.writeText(found.toSortedMap().entries.joinToString("") { "${it.value.size} ${it.key}\n" })
        }
        val allowed = allowedFile.readLines().filter { it.isNotBlank() }.associate { it.substringAfter(' ') to it.substringBefore(' ').toInt() }
        val grown = found.filter { (path, lines) -> lines.size > (allowed[path] ?: 0) }
        assertTrue(
            "Use a theme token (Space, Corner, Tone, a type style) or say `size-ok: reason`:\n" +
                grown.entries.joinToString("\n") { "${it.key} (${it.value.size}, allowed ${allowed[it.key] ?: 0})\n  " + it.value.joinToString("\n  ") },
            grown.isEmpty(),
        )
        val shrunk = allowed.filter { (path, count) -> (found[path]?.size ?: 0) < count }
        assertTrue("raw-sizes.txt may be lowered for: ${shrunk.keys}", shrunk.isEmpty())
    }

    @Test
    fun `the scan reads garbage and knows the four kinds`() {
        assertEquals(emptyList<String>(), offences("((( \u0000 padding( .dp ) Color(0x // 12.sp\n * 13.sp"))
        assertEquals(4, offences("Text(fontSize = 15.sp)\nRoundedCornerShape(7.dp)\nColor(0xFF111111)\nModifier.padding(10.dp, 8.dp)").size)
        assertEquals(emptyList<String>(), offences("fontSize = 56.sp, // size-ok: a code"))
    }
}
