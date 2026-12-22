package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class CueDirectionTest {

    private val r = CueDirection.MARK

    @Test
    fun linesAreMarkedOnlyWhereADirectionWouldBeGuessedWrong() {
        val table = listOf(
            // Arabic, Persian, Hebrew, Urdu opening with a Latin word: marked in front.
            "Netflix قال إنه سيعود." to "${r}Netflix قال إنه سيعود.",
            "TV را خاموش کن" to "${r}TV را خاموش کن",
            "OK, בוא נלך." to "${r}OK, בוא נלך.",
            "TV بند کرو۔" to "${r}TV بند کرو۔",
            // Ending in punctuation after a Latin word or a number: marked behind.
            "او گفت سلام به Tom." to "او گفت سلام به Tom.$r",
            "كان ذلك عام 2023!" to "كان ذلك عام 2023!$r",
            "Tom قال: أهلا يا Sam." to "${r}Tom قال: أهلا يا Sam.$r",
            // Already right: the first letter is right to left.
            "مرحبا بك." to "مرحبا بك.",
            "- مرحبا بك." to "- مرحبا بك.",
            "(يضحك) لا أعرف." to "(يضحك) لا أعرف.",
            "2023 كان عاما جيدا." to "2023 كان عاما جيدا.",
            // Two speakers: only the line that needs it.
            "- مرحبا يا صديقي.\n- Tom هنا." to "- مرحبا يا صديقي.\n${r}- Tom هنا.",
            // Mostly Latin with one Arabic word stays as it is.
            "He said مرحبا to everyone." to "He said مرحبا to everyone.",
            // No right to left letter, or no letter at all.
            "Hello, world." to "Hello, world.",
            "- (laughs) 42!" to "- (laughs) 42!",
            "2023." to "2023.",
            "♪ ♪" to "♪ ♪",
            "" to "",
            "\n\n" to "\n\n",
            // A file that says its own direction is left alone.
            "\u200ENetflix قال إنه سيعود." to "\u200ENetflix قال إنه سيعود.",
            "\u2067Netflix قال إنه سيعود.\u2069" to "\u2067Netflix قال إنه سيعود.\u2069",
            "\u202BTom. قال إنه سيعود\u202C" to "\u202BTom. قال إنه سيعود\u202C",
        )
        for ((given, expected) in table) {
            assertEquals(expected, CueDirection.mark(given), given)
            assertEquals(expected, CueDirection.mark(CueDirection.mark(given)), "twice: $given")
        }
    }

    @Test
    fun linesOfARightToLeftCueAreEmbeddedForMedia3() {
        fun embed(text: String): String {
            val at = CueDirection.embeddings(text)
            val out = StringBuilder(text)
            for (i in at.indices.reversed()) out.insert(at[i], if (i % 2 == 0) CueDirection.EMBED else CueDirection.POP)
            return out.toString()
        }
        val open = CueDirection.EMBED
        val close = CueDirection.POP
        // Arabic first as much as Latin first: Media3 forces both left to right.
        assertEquals("$open- مرحبا بك.$close\r\n$open- أهلا.$close", embed("- مرحبا بك.\r\n- أهلا."))
        assertEquals("$open${r}Netflix قال إنه سيعود.$close", embed("${r}Netflix قال إنه سيعود."))
        assertEquals("$open- مرحبا يا صديقي.$close\nTom.\n${open}2023.$close\n", embed("- مرحبا يا صديقي.\nTom.\n2023.\n"))
        for (same in listOf("Hello.", "He said مرحبا to everyone.", "\u200Eمرحبا بك", "\u2067مرحبا بك\u2069", "", "\n\n")) {
            assertEquals(same, embed(same), same)
        }
        val once = embed("مرحبا بك.\nأهلا.")
        assertEquals(once, embed(once))
    }

    @Test
    fun aShortLineEndingRightToLeftIsMarked() {
        for (line in listOf("Netflix قال.", "Netflix قال 2023!", "2023: Netflix قال...", "(Netflix) قال؟")) {
            // A line ending in a number keeps its closing mark too.
            val end = if (line.endsWith("2023!")) r else ""
            assertEquals("$r$line$end", CueDirection.mark(line), line)
            assertContentEquals(intArrayOf(0, line.length), CueDirection.embeddings(line), line)
        }
        for (line in listOf("He said مرحبا.", "Netflix قال OK.", "2023.")) {
            assertEquals(line, CueDirection.mark(line), line)
            assertContentEquals(intArrayOf(), CueDirection.embeddings(line), line)
        }
    }

    @Test
    fun webVttTagsAreNotWords() {
        assertEquals("<i>مرحبا.</i>", CueDirection.mark("<i>مرحبا.</i>", markup = true))
        assertEquals("<v Narrator>مرحبا.", CueDirection.mark("<v Narrator>مرحبا.", markup = true))
        assertEquals("$r<i>Tom قال لا أعرف</i>", CueDirection.mark("<i>Tom قال لا أعرف</i>", markup = true))
        assertEquals("&rlm;Tom قال لا أعرف", CueDirection.mark("&rlm;Tom قال لا أعرف", markup = true))
    }

    @Test
    fun hostileTextIsBoundedAndNeverThrows() {
        val long = "Tom ".repeat(10) + "ب".repeat(10_000) + "."
        assertContentEquals(intArrayOf(0), CueDirection.marks(long))
        CueDirection.mark("\uD800 مرحبا \uDC00.")
        CueDirection.mark("<<<< مرحبا", markup = true)
        CueDirection.mark("\n".repeat(10_000) + "مرحبا")
    }
}
