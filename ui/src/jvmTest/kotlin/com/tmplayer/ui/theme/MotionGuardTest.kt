package com.tmplayer.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No screen writes motion of its own (docs/agents/motion.md): no bare tween, spring, duration,
 * interpolator or curve outside the system, in Kotlin, XML, CSS or the web's TypeScript. What did
 * so before MS-1 is counted by file in `resources/motion-todo/`, one list per task. A count only
 * shrinks: more fails, and fewer fails until the list says so. A finished task deletes its list.
 */
class MotionGuardTest {

    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { it.resolve("docs/agents/motion.md").isFile }

    private val kotlin = Regex(
        """\b(tween|spring)\s*(<[^<>()]*>)?\(|setDuration\s*\((?!\s*duration\b)|\b\w*Interpolator\s*\(""" +
            """|CubicBezierEasing\s*\(|durationMillis\s*=\s*\d|\bkeyframes\s*[<({]|\.duration\s*=\s*\d""" +
            """|\b(fadeIn|fadeOut|scaleIn|scaleOut|expandIn|shrinkOut|expandVertically|expandHorizontally|shrinkVertically|shrinkHorizontally)\(\s*\)""",
    )
    private val xml = Regex("""android:(duration|interpolator|startOffset)\s*=|<\w*[Ii]nterpolator""")
    private val css = Regex("""(?<![\w-])(transition|animation)(-duration|-delay|-timing-function)?\s*:\s*[^;{}]*?(?<![\w.-])\d*\.?\d+m?s\b|cubic-bezier\(|(?<![\w-])linear\(""")
    private val script = Regex("""duration\s*:\s*(?!0\b(?!\.))\d|cubic-bezier\(""")

    /** The system itself. */
    private val system = setOf(
        "ui/src/shared/kotlin/com/tmplayer/ui/theme/Motion.kt",
        "app/src/main/java/com/tmplayer/player/ViewMotion.kt",
        "app/src/main/res/anim/tm_settle.xml",
        "app/src/main/res/anim/tm_window_out.xml",
        // The launch splash's one moving picture, run by the system, not by the app.
        "app/src/main/res/drawable-v31/splash_icon_motion.xml",
        // The start's own slider (SL-1): StartFill's numbers on the web.
        "webapp/src/ui/startLoader.ts",
    )

    private val sources = listOf(
        "ui/src/shared/kotlin", "ui/src/androidMain", "ui/src/jvmMain/kotlin", "app/src/main", "desktop/src/main", "webapp/src",
    )

    private fun offences(file: File): Int {
        val path = file.relativeTo(root).invariantSeparatorsPath
        val text = file.readText().replace(Regex("""/\*[\s\S]*?\*/|<!--[\s\S]*?-->"""), "")
        return when (file.extension) {
            "kt" -> kotlin.findAll(text.replace(Regex("""(?m)(^|\s)//.*$"""), ""))
            "xml" -> xml.findAll(text)
            // The system's own names, and what only loops.
            "css" -> css.findAll(text.replace(Regex("""--settle\s*:[^;]+;"""), ""))
            "ts", "tsx" -> if (".test." in path) return 0 else script.findAll(text.replace(Regex("""(?m)(^|\s)//.*$"""), ""))
            else -> return 0
        }.count()
    }

    private fun found(): Map<String, Int> = sources.asSequence()
        .flatMap { root.resolve(it).walkTopDown() }
        .filter { it.isFile && it.relativeTo(root).invariantSeparatorsPath !in system }
        .filter { "/rules/core/" !in it.invariantSeparatorsPath }
        .associate { it.relativeTo(root).invariantSeparatorsPath to offences(it) }
        .filterValues { it > 0 }

    private fun listed(): Map<String, Int> {
        val lists = root.resolve("ui/src/jvmTest/resources/motion-todo").listFiles().orEmpty()
        val lines = lists.sorted().flatMap { it.readLines() }.filter { it.isNotBlank() && !it.startsWith("#") }
        val out = lines.associate { it.substringBeforeLast(' ') to it.substringAfterLast(' ').toInt() }
        assertEquals("a file is in one list only", lines.size, out.size)
        return out
    }

    @Test
    fun `no motion outside the system, and the old offenders only shrink`() {
        val found = found()
        val listed = listed()
        val wrong = (found.keys + listed.keys).sorted().mapNotNull { path ->
            val has = found[path] ?: 0
            val may = listed[path] ?: 0
            when {
                has > may -> "$path: $has bare motions, $may listed. Use a Motion.Role."
                has < may -> "$path: now $has, $may listed. Lower it in motion-todo."
                else -> null
            }
        }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }

    @Test
    fun `each kind of bare motion is caught`() {
        for (line in listOf("tween(140)", "spring<Float>(1f)", "x.setDuration(3)", "PathInterpolator(0f)", "fadeIn()", "durationMillis = 5")) {
            assertTrue(line, kotlin.containsMatchIn(line))
        }
        for (line in listOf("transition: opacity 120ms", "animation: x .3s linear", "cubic-bezier(0,0,1,1)")) assertTrue(line, css.containsMatchIn(line))
        assertTrue(!css.containsMatchIn("transition: opacity var(--fade-in) var(--settle)"))
        assertTrue(!kotlin.containsMatchIn("Motion.enter(Motion.Role.Part, shown)"))
        // A video's length is not a motion.
        assertTrue(!kotlin.containsMatchIn("timeBar.setDuration(duration)"))
        assertTrue(!kotlin.containsMatchIn(".setDurationUs(length)"))
        assertTrue(xml.containsMatchIn("""android:duration="200""""))
    }
}
