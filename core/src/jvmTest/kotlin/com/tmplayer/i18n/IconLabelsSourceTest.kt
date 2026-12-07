package com.tmplayer.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every icon-only control has a name and a tooltip, and the next one cannot lose them (user,
 * 2026-12-06: "add meaning to icons since some might be missing"). Reads the sources as text, so it
 * needs no device and fails the build on the line that is wrong.
 *
 * Four rules, one per kind of control:
 *
 *  1. COMPOSE NAME. An `Icon(...)` with `contentDescription = null` inside a clickable control (an
 *     IconButton or anything with `.clickable`, `onClick =`, `.toggleable`...) that holds no words
 *     (`Text`, `FitText`...) and no semantics is a control with no name: TalkBack says "button".
 *  2. COMPOSE TOOLTIP. Every `IconButton` (and its filled, tonal and outlined kin) stands in an
 *     `IconTip`, `BarTooltip`, `TooltipBox`, `TooltipArea` or `FocusTipBox`: on a phone a long press
 *     says what it does, on a desktop a hover, on a television the focus.
 *  3. XML. An `ImageButton` has a `contentDescription`, and so does an `ImageView` unless it is marked
 *     decorative (`importantForAccessibility="no"` or `contentDescription="@null"`).
 *  4. NO ENGLISH IN CODE. `contentDescription = "Literal"` is a name that is never translated; it
 *     comes from the catalog. A brand name is the one exception (listed in the allowlist).
 *
 * What is allowed to break a rule is `icon-labels-allowlist.txt` (test resources): one line per
 * place, `path :: rule :: the line's text # why`, so a moved line stays allowed and a new one does not.
 * The web page has the same two rules in `webapp/src/ui/iconLabels.test.ts`.
 */
class IconLabelsSourceTest {

    // Gradle runs the tests from the module directory.
    private val root = File("..")
    private val kotlinRoots = listOf("ui/src", "app/src/main", "desktop/src/main")
    private val skipped = listOf("/build/", "/jvmTest/", "/commonTest/", "/test/", "/androidTest/", "/synthetic/", "/iosStandIns/", "/iosMain/")

    // The source tree is walked and read once for the whole class (a companion cache, because JUnit
    // makes one instance per test), not again by every test.
    private fun kotlinSources(): List<File> = scanned.kotlinFiles ?: kotlinRoots.flatMap { dir ->
        File(root, dir).walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { f -> skipped.none { f.invariantSeparatorsPath.contains(it) } }
            .toList()
    }.also { scanned.kotlinFiles = it }

    private fun layouts(): List<File> = scanned.layoutFiles ?: File(root, "app/src").walkTopDown()
        .filter { it.isFile && it.extension == "xml" && it.invariantSeparatorsPath.contains("/res/layout") }
        .filter { f -> skipped.none { f.invariantSeparatorsPath.contains(it) } }
        .toList()
        .also { scanned.layoutFiles = it }

    private fun textOf(file: File): String = scanned.texts.getOrPut(file) { file.readText() }

    private fun rel(file: File) = file.relativeTo(root).invariantSeparatorsPath

    // ---------------------------------------------------------------------------------------------
    // Reading Kotlin as text

    /** The code with comments blanked (same length, same lines). */
    internal fun blank(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' && text.startsWith("\"\"\"", i) -> {
                    val end = text.indexOf("\"\"\"", i + 3).let { if (it < 0) text.length else it + 3 }
                    out.append(text, i, end)
                    i = end
                }
                c == '"' -> {
                    var j = i + 1
                    while (j < text.length && text[j] != '"' && text[j] != '\n') {
                        if (text[j] == '\\') j++
                        j++
                    }
                    val end = minOf(j + 1, text.length)
                    out.append(text, i, end)
                    i = end
                }
                c == '/' && text.startsWith("//", i) -> {
                    var j = i
                    while (j < text.length && text[j] != '\n') j++
                    repeat(j - i) { out.append(' ') }
                    i = j
                }
                c == '/' && text.startsWith("/*", i) -> {
                    val end = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                    for (k in i until end) out.append(if (text[k] == '\n') '\n' else ' ')
                    i = end
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /** Where each bracket opened closes: `(`, `{` and `[`. Strings and character literals are skipped. */
    internal fun pairs(s: String): Map<Int, Int> {
        val pairs = HashMap<Int, Int>()
        val stack = ArrayDeque<Int>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' && s.startsWith("\"\"\"", i) -> i = s.indexOf("\"\"\"", i + 3).let { if (it < 0) s.length else it + 2 }
                c == '"' -> {
                    i++
                    while (i < s.length && s[i] != '"' && s[i] != '\n') {
                        if (s[i] == '\\') i++
                        i++
                    }
                }
                c == '\'' && i + 2 < s.length && (s[i + 2] == '\'' || (s[i + 1] == '\\' && i + 3 < s.length && s[i + 3] == '\'')) ->
                    i += if (s[i + 1] == '\\') 3 else 2
                c == '(' || c == '{' || c == '[' -> stack.addLast(i)
                c == ')' || c == '}' || c == ']' -> if (stack.isNotEmpty()) pairs[stack.removeLast()] = i
            }
            i++
        }
        return pairs
    }

    /** The top level arguments of the call whose `(` is at [open]. */
    internal fun args(s: String, open: Int, close: Int): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        val cur = StringBuilder()
        var i = open + 1
        while (i < close) {
            val c = s[i]
            if (c == '"') {
                var j = i + 1
                while (j < close && s[j] != '"') {
                    if (s[j] == '\\') j++
                    j++
                }
                cur.append(s, i, minOf(j + 1, close))
                i = j + 1
                continue
            }
            if (c == '(' || c == '{' || c == '[') depth++
            if (c == ')' || c == '}' || c == ']') depth--
            if (c == ',' && depth == 0) {
                out += cur.toString().trim()
                cur.clear()
            } else cur.append(c)
            i++
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out
    }

    private val wrapperNames = Regex("""IconButton|FilledIconButton|FilledTonalIconButton|OutlinedIconButton|TipIconButton|HeadIconButton|RingIconButton|OverlayButton|TmIconButton""")
    private val clickWords = Regex("""\.(clickable|combinedClickable|toggleable|selectable|triStateToggleable)\b|\bonClick\s*=""")
    private val words = Regex("""contentDescription\s*=\s*[^n\s]|\bsemantics\b|clearAndSetSemantics|\b(Text|FitText|M3Text|TmText|Label|Caption)\(|\.text\b""")
    private val tips = Regex("""\b(IconTip|BarTooltip|TooltipBox|TooltipArea|FocusTipBox|FocusTip|TipIconButton|HeadIconButton|OverlayButton|RingIconButton|ChooseChatsButton)\b""")

    class Finding(val file: String, val line: Int, val rule: String, val text: String) {
        val key get() = "$file :: $rule :: ${text.trim()}"
        override fun toString() = "$file:$line [$rule] ${text.trim()}"
    }

    /** The iconDescription argument of an `Icon(` call: null text for the absent or `null` one. */
    private fun descriptionOf(args: List<String>): String? {
        val named = args.firstOrNull { it.startsWith("contentDescription") }
        if (named != null) return named.substringAfter('=').trim()
        val positional = args.filter { !Regex("""^\w+\s*=""").containsMatchIn(it) }
        return positional.getOrNull(1)
    }

    internal fun composeFindings(file: String, text: String): List<Finding> {
        val s = blank(text)
        val pairs = pairs(s)
        val opens = pairs.keys.sorted()
        fun lineOf(p: Int) = s.substring(0, p).count { it == '\n' } + 1
        fun lineText(p: Int) = text.lines()[lineOf(p) - 1]
        val found = ArrayList<Finding>()

        // Rule 1: an Icon with no description in a control that holds no words.
        for (m in Regex("""(?<![A-Za-z.])(?:M3)?Icon\(""").findAll(s)) {
            val open = m.range.last
            val close = pairs[open] ?: continue
            val desc = descriptionOf(args(s, open, close))
            if (desc != null && desc != "null") continue
            val p = m.range.first
            val enclosing = opens.filter { it < p && p < (pairs[it] ?: -1) }.sortedDescending()
            var control: Triple<Int, Int, String>? = null
            for (o in enclosing) {
                val ls = s.lastIndexOf('\n', o) + 1
                val head = s.substring(ls, o + 1)
                val name = Regex("""^\s*(?:[\w.]+\s*=\s*)?(?:[\w.]*\.)?(\w+)""").find(head)?.groupValues?.get(1).orEmpty()
                if (wrapperNames.matches(name) || clickWords.containsMatchIn(head)) {
                    control = Triple(o, ls, name)
                    break
                }
            }
            val (o, ls, _) = control ?: continue
            val controlText = s.substring(ls, (pairs[o] ?: ls) + 1)
            if (!words.containsMatchIn(controlText)) found += Finding(file, lineOf(p), "icon-name", lineText(p))
        }

        // Rule 2: an IconButton outside any tooltip.
        for (m in Regex("""(?<![A-Za-z.])(IconButton|FilledIconButton|FilledTonalIconButton|OutlinedIconButton)\(""").findAll(s)) {
            val p = m.range.first
            val enclosing = opens.filter { it < p && p < (pairs[it] ?: -1) }
            // A trailing lambda's head is the call before it: "IconTip(" over several lines, then ") {".
            val reverse = pairs.entries.associate { it.value to it.key }
            fun head(o: Int): String {
                var b = o - 1
                while (b >= 0 && s[b].isWhitespace()) b--
                val start = if (s[o] == '{' && b >= 0 && s[b] == ')') reverse[b] ?: o else o
                return s.substring(s.lastIndexOf('\n', start) + 1, start + 1)
            }
            val tipped = enclosing.any { o -> tips.containsMatchIn(head(o)) }
            if (!tipped) found += Finding(file, lineOf(p), "icon-tip", lineText(p))
        }

        // Rule 4: a name written in English in the code.
        for (m in Regex("""contentDescription\s*=\s*"([A-Za-z][^"$]*)"""").findAll(s)) {
            found += Finding(file, lineOf(m.range.first), "english-name", lineText(m.range.first))
        }
        return found
    }

    internal fun xmlFindings(file: String, text: String): List<Finding> {
        val found = ArrayList<Finding>()
        for (m in Regex("""<(ImageButton|ImageView|androidx\.appcompat\.widget\.AppCompat(?:ImageButton|ImageView))\b([^>]*)>""", RegexOption.DOT_MATCHES_ALL).findAll(text)) {
            val tag = m.groupValues[1]
            val body = m.groupValues[2]
            val description = Regex("""android:contentDescription="([^"]*)"""").find(body)?.groupValues?.get(1)
            val ignored = Regex("""android:importantForAccessibility="(no|noHideDescendants)"""").containsMatchIn(body)
            val button = tag.endsWith("ImageButton")
            val named = !description.isNullOrBlank() && description != "@null"
            val ok = if (button) named else named || ignored || description == "@null"
            if (!ok) found += Finding(file, text.substring(0, m.range.first).count { it == '\n' } + 1, "xml-name", m.value.lines().first())
        }
        return found
    }

    private fun allowed(): Map<String, String> = (javaClass.getResourceAsStream("/icon-labels-allowlist.txt")?.bufferedReader()?.readLines() ?: emptyList())
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .associate { line ->
            val key = line.substringBefore(" # ").trim()
            key to line.substringAfter(" # ", "").trim()
        }

    private fun check(rule: String, all: List<Finding>) {
        val allow = allowed()
        val bad = all.filter { it.rule == rule && it.key !in allow }
        assertEquals(
            "$rule: name the control (a string from the catalog), give it a tooltip (IconTip), or list it in icon-labels-allowlist.txt with the reason:\n" +
                bad.joinToString("\n") { "  $it\n    allowlist line: ${it.key} # why" },
            emptyList<Finding>(),
            bad,
        )
    }

    private val compose: List<Finding>
        get() = scanned.compose ?: kotlinSources().flatMap { composeFindings(rel(it), textOf(it)) }.also { scanned.compose = it }

    private val xml: List<Finding>
        get() = scanned.xml ?: layouts().flatMap { xmlFindings(rel(it), textOf(it)) }.also { scanned.xml = it }

    @Test
    fun theScannerFindsWhatItShould() {
        val bare = """
            IconButton(onClick = { go() }) {
                Icon(TmIcons.Close, contentDescription = null)
            }
        """.trimIndent()
        assertEquals(listOf("icon-name", "icon-tip"), composeFindings("x.kt", bare).map { it.rule }.sorted())
        val named = """
            IconTip(s.commonClose) {
                IconButton(onClick = { go() }) { Icon(TmIcons.Close, s.commonClose) }
            }
        """.trimIndent()
        assertEquals(emptyList<Finding>(), composeFindings("x.kt", named))
        val withWords = "Row(Modifier.clickable { go() }) { Icon(TmIcons.Close, null); Text(s.commonClose) }"
        assertEquals(emptyList<Finding>(), composeFindings("x.kt", withWords))
        // A variable that happens to be called "toggleable" does not make its block a control.
        val named2 = "Row(Modifier) { if (toggleable) { Icon(TmIcons.ChevronDown, contentDescription = null) } }"
        assertEquals(emptyList<Finding>(), composeFindings("x.kt", named2))
        val english = "Icon(TmIcons.Close, contentDescription = \"Close\")"
        assertEquals(listOf("english-name"), composeFindings("x.kt", english).map { it.rule })
        val commented = "// IconButton(onClick = {}) { Icon(x, null) }\n/* IconButton( */"
        assertEquals(emptyList<Finding>(), composeFindings("x.kt", commented))
        assertEquals(1, xmlFindings("x.xml", "<ImageButton android:id=\"@+id/a\" />").size)
        assertEquals(0, xmlFindings("x.xml", "<ImageButton android:contentDescription=\"Back\" />").size)
        assertEquals(1, xmlFindings("x.xml", "<ImageView android:src=\"@drawable/a\" />").size)
        assertEquals(0, xmlFindings("x.xml", "<ImageView android:contentDescription=\"@null\" />").size)
        assertEquals(0, xmlFindings("x.xml", "<ImageView android:importantForAccessibility=\"no\" />").size)
    }

    @Test
    fun theSourcesAreFound() {
        assertTrue("the Kotlin sources are found from ${File(".").absoluteFile}", kotlinSources().size > 200)
        assertTrue("the layouts are found", layouts().any { it.name == "player_controls.xml" })
        assertTrue("some icons are there to look at", compose.isNotEmpty() || kotlinSources().any { textOf(it).contains("IconTip(") })
    }

    @Test
    fun everyIconOnlyControlInComposeHasAName() = check("icon-name", compose)

    @Test
    fun everyIconButtonHasATooltip() = check("icon-tip", compose)

    @Test
    fun noNameIsWrittenInEnglishInCode() = check("english-name", compose)

    @Test
    fun everyImageInTheLayoutsIsNamedOrMarkedDecorative() {
        check("xml-name", xml)
    }

    /**
     * The player row's layout keeps English names for its preview ("Back 10 seconds"); PlayerControls
     * replaces them from the catalog before the first draw. An ImageButton added to the layout and not
     * named there would read in English in every language, so each one's id must appear in PlayerControls.kt.
     */
    @Test
    fun everyImageButtonOfThePlayerRowIsNamedFromTheCatalogInCode() {
        val layout = textOf(layouts().first { it.name == "player_controls.xml" })
        val code = File(root, "app/src/main/java/com/tmplayer/player/PlayerControls.kt").readText()
        val ids = Regex("""<ImageButton\b[^>]*?android:id="@\+id/(\w+)"""", RegexOption.DOT_MATCHES_ALL).findAll(layout).map { it.groupValues[1] }.toList()
        assertTrue("the row has its image buttons (${ids.size})", ids.size >= 15)
        val unnamed = ids.filter { "R.id.$it" !in code }
        assertEquals("these image buttons are named only in English in the layout, name them in PlayerControls.describeFromCatalog: $unnamed", emptyList<String>(), unnamed)
    }

    @Test
    fun theAllowlistHasNoStaleLinesAndAReasonOnEveryLine() {
        val allow = allowed()
        val all = (compose + xml).map { it.key }.toSet()
        for ((key, why) in allow) {
            assertTrue("a reason after ' # ' for: $key", why.isNotBlank())
            assertTrue("this allowlist line matches nothing any more, remove it: $key", key in all)
        }
    }

    private class Scanned {
        var kotlinFiles: List<File>? = null
        var layoutFiles: List<File>? = null
        var compose: List<Finding>? = null
        var xml: List<Finding>? = null
        val texts = HashMap<File, String>()
    }

    private companion object {
        val scanned = Scanned()
    }
}
