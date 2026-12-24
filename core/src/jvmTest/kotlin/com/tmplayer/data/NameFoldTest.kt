package com.tmplayer.data

import java.text.Normalizer
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameFoldTest {

    /** The name, what is typed, and whether the search inside a chat finds it. Each in both directions. */
    private val pairs = listOf(
        "Spider-Kid" to "spiderkid",
        "X-Men" to "xmen",
        "Don't" to "dont",
        "\u0D05\u0D35\u0D28\u0D4D\u200D" to "\u0D05\u0D35\u0D7B",
        "\u0645\u06CC\u200C\u0631\u0648\u0645" to "\u0645\u06CC\u0631\u0648\u0645",
        "\u0643\u062A\u0627\u0628\u064A" to "\u06A9\u062A\u0627\u0628\u06CC",
        "K\u0131z" to "kiz",
        "Stra\u00DFe" to "strasse",
        "\uFF34\uFF2F\uFF2B\uFF39\uFF2F" to "tokyo",
        "\u0967\u0968" to "12",
        "K\u00F8benhavn" to "kobenhavn",
        "\u0141\u00F3d\u017A" to "lodz",
        "I\u015F\u0131k" to "isik",
        "Wall-E" to "walle",
    )

    @Test
    fun `every name is found however it is written, inside a chat too`() {
        for ((a, b) in pairs) {
            for ((name, typed) in listOf(a to b, b to a)) {
                assertTrue("$name by $typed", Fuzzy.score(name, typed) > 0)
                assertTrue("$name by $typed inside a chat", ChatSearch.matches(name, typed))
            }
        }
    }

    @Test
    fun `two typos in a long word are forgiven across chats, never inside one`() {
        // "ressurecton", as the plan wrote it, is three edits from the word and stays unfound.
        for ((name, typed) in listOf("Resurrection" to "resurecton", "Kilimanjaro" to "kilamanjoro")) {
            assertEquals("$name by $typed", 1, Fuzzy.score(name, typed))
            assertEquals("$typed by $name", 1, Fuzzy.score(typed, name))
            assertFalse(ChatSearch.matches(name, typed))
        }
        assertEquals("the first letter must agree", 0, Fuzzy.score("Kilimanjaro", "gilamanjaro"))
        assertEquals("three edits", 0, Fuzzy.score("Kilimanjaro", "kalamanjoro"))
        assertEquals("seven letters", 0, Fuzzy.score("Harbour", "hirbovr"))
        assertEquals("a digit", 0, Fuzzy.score("Kilimanjaro2", "kilamanjoro2"))
    }

    @Test
    fun `an Indian word is not another word with other vowel signs`() {
        val kaala = "\u0915\u093E\u0932\u093E"
        val keeli = "\u0915\u0940\u0932\u0940"
        assertEquals(0, Fuzzy.score(kaala, keeli))
        assertEquals(0, Fuzzy.score(keeli, kaala))
        assertFalse(ChatSearch.matches(kaala, keeli))
        assertTrue(Fuzzy.score(kaala, kaala) >= 12)
        // Signs left out: found, as a typo is, from three letters.
        val typed = "\u0915\u092E\u0932"
        val name = "\u0915\u093E\u092E\u0932\u0940"
        assertEquals(2, Fuzzy.score(name, typed))
        assertEquals(2, Fuzzy.score(typed, name))
        assertTrue(ChatSearch.matches(name, typed))
        assertTrue("the right word first", Fuzzy.score(typed, typed) > Fuzzy.score(name, typed))
    }

    @Test
    fun `what was not to change`() {
        assertEquals(0, Fuzzy.score("The Bear", "she"))
        assertFalse(ChatSearch.matches("The Bear", "she"))
        assertEquals(0, Fuzzy.score("Harbour.S01E02.mkv", "s01e01"))
        assertFalse(ChatSearch.matches("Harbour.S01E02.mkv", "s01e01"))
        assertTrue(Fuzzy.score("L'amour", "amour") > 0)
        assertTrue(ChatSearch.matches("L'amour", "amour"))
    }

    @Test
    fun `typed words written apart find a name written together`() {
        assertTrue(Fuzzy.score("Spiderkid.mkv", "spi derkid") > 0)
        assertTrue(ChatSearch.matches("Spiderkid.mkv", "spider kid"))
        assertTrue(ChatSearch.matches("Walle 2008", "wall e"))
        assertFalse(ChatSearch.matches("The Spider Kid", "spiderman"))
    }

    @Test
    fun `switched off, the joined words and two typos are gone`() {
        Fuzzy.wide = false
        try {
            assertEquals(0, Fuzzy.score("X-Men", "xmen"))
            assertEquals(0, Fuzzy.score("Kilimanjaro", "kilamanjoro"))
            assertTrue(Fuzzy.score("\u0915\u093E\u0932\u093E", "\u0915\u0940\u0932\u0940") >= 12)
        } finally {
            Fuzzy.wide = Fuzzy.WIDE
        }
    }

    @Test
    fun `Telegram is asked Indian words as typed and others without their accents too`() {
        val word = "\u0915\u093E\u0932\u093E"
        assertEquals(
            listOf("$word Pok\u00E9mon", "$word pokemon", "${word}_pokemon", "$word.pokemon", "pokemon", word),
            ChatSearch.spellings("$word Pok\u00E9mon"),
        )
        assertEquals(listOf("amelie_poulain", "amelie.poulain"), GlobalSearch.variants("Am\u00E9lie Poulain"))
        assertEquals("Am\u00E9lie Poulain", ChatSearch.spellings("Am\u00E9lie Poulain").first())
        assertEquals("as many requests as without the accent", ChatSearch.spellings("Amelie Poulain").size + 1, ChatSearch.spellings("Am\u00E9lie Poulain").size)
        assertEquals("$word$word", AllChatsSearch.fallbackQuery("$word$word ab"))
    }

    @Test
    fun `short words do not hit across the border of two words`() {
        for ((name, typed) in listOf("The Night" to "then", "As In" to "asin", "For All" to "fora")) {
            assertEquals("$typed in $name", 0, Fuzzy.score(name, typed))
            assertFalse("$typed in $name", ChatSearch.matches(name, typed))
        }
        assertTrue(ChatSearch.matches("Spider-Kid 2", "spiderkid"))
        assertTrue(ChatSearch.matches("Harbour Don't", "dont"))
        assertTrue(ChatSearch.matches("Spider Kidnap", "spiderkid"))
    }

    @Test
    fun `the two Malayalam au signs are one, and so are the two ways of writing nta`() {
        val au = "\u0D17\u0D57\u0D30\u0D3F"
        for (other in listOf("\u0D17\u0D4C\u0D30\u0D3F", "\u0D17\u0D46\u0D57\u0D30\u0D3F")) {
            assertEquals(au, NameFold.fold(other))
            assertTrue(ChatSearch.matches(au, other))
            assertTrue(ChatSearch.matches(other, au))
        }
        val nta = "\u0D0E\u0D28\u0D4D\u0D31\u0D46"
        for (other in listOf("\u0D0E\u0D7B\u0D4D\u0D31\u0D46", "\u0D0E\u0D7B\u0D31\u0D46")) {
            assertEquals(nta, NameFold.fold(other))
            assertTrue(ChatSearch.matches(nta, other))
        }
    }

    /**
     * What was found before the folding is found still. Left out, as the plan has it: a word with
     * other vowel signs and fewer than three letters, and a word behind an invisible character,
     * which no longer parts two words.
     */
    @Test
    fun `old hits are hits still`() {
        val raja = "\u0930\u093E\u091C\u093E"
        val kamaleen = "\u0915\u093E\u092E\u0932\u0940\u0928"
        val inChat = listOf(
            raja to "\u0930\u091C",
            raja to "\u0930",
            raja to raja,
            kamaleen to "\u0915\u092E",
            kamaleen to "\u0915\u092E\u0932\u0940\u0928",
            "Am\u00E9lie (1080p).mkv" to "amelie",
            "Amelie.mkv" to "am\u00E9lie",
            "Pokemon" to "pok\u00E9mon",
            "The.Office_(US)" to "office us",
            "Night_Train-2019.mkv" to "train night",
            "Breaking Bad Season 1" to "season 1",
            "Harbour" to "harb",
            "\u0641\u064A\u0644\u0645 \u0627\u0644\u0639\u0627\u0626\u0644\u0629" to "\u0627\u0644\u0639\u0627\u0626\u0644\u0629",
        )
        for ((name, typed) in inChat) {
            assertTrue("$name by $typed", Fuzzy.score(name, typed) > 0)
            assertTrue("$name by $typed inside a chat", ChatSearch.matches(name, typed))
        }
        val across = listOf(
            "Friends S03E12.mkv" to "freinds",
            "Severance" to "sevrance",
            "Breaking Bad Season 1" to "breaking bad zebra",
            "L'amour" to "amour",
            // Another way of writing the episode was found across chats alone.
            "Harbour Lights 1x01.mkv" to "harbour s01e01",
            "Harbour" to "bour",
            // Signs left out and a letter wrong besides.
            kamaleen to "\u0915\u092E\u0930\u0940\u0928".filterNot { it == '\u0940' },
        )
        for ((name, typed) in across) assertTrue("$name by $typed", Fuzzy.score(name, typed) > 0)
    }

    @Test
    fun `the Indian blocks agree with the JDK, nuktas gone, chillus and digits as they should be`() {
        val nuktas = setOf('\u093C', '\u09BC', '\u0A3C', '\u0ABC', '\u0B3C', '\u0C3C', '\u0CBC')
        for (code in 0x0900..0x0DFF) {
            if (!Character.isDefined(code) || code == 0x0D4C || code in 0x0D7A..0x0D7F || Character.isDigit(code)) continue
            val c = code.toChar().toString()
            val expected = Normalizer.normalize(c, Normalizer.Form.NFD).filterNot { it in nuktas }
            assertEquals("U+%04X".format(code), expected, NameFold.fold(c))
        }
        assertEquals("0123456789", NameFold.fold("\u0D66\u0D67\u0D68\u0D69\u0D6A\u0D6B\u0D6C\u0D6D\u0D6E\u0D6F"))
    }

    @Test
    fun `folding twice is folding once`() {
        val alphabet = "aZ 1.\u00DF\u00E9\u00F8\u0130\u1E9E\u0301\u0643\u0649\u0629\u0640\u30AB\u30F4\uFF21\uFF11\uAC00" +
            "\u200C\u200D\uFE0F\u0915\u093C\u0958\u09CB\u0D7B\u0D4A\u0CCB\u0967"
        val random = Random(7)
        repeat(10_000) {
            val text = String(CharArray(random.nextInt(12)) { alphabet[random.nextInt(alphabet.length)] })
            val once = NameFold.fold(text)
            assertEquals(text, once, NameFold.fold(once))
        }
    }

    @Test
    fun `garbage neither crashes nor takes long`() {
        val garbage = listOf(
            "\uD800", "\uDC00\uD800", "a\uD800 b", "\u0301".repeat(100_000), "\u093E".repeat(100_000),
            "", "\u200C\u200D\u200B", "a".repeat(100_000),
        )
        for (text in garbage) {
            val times = (1..5).map {
                val start = System.nanoTime()
                Fuzzy.score(text, "harbour kilamanjoro \u0915\u093E\u0932\u093E")
                Fuzzy.score("Harbour.S01E01.mkv", text.take(80))
                ChatSearch.matches(text, "\u0915\u092E\u0932 harbour")
                (System.nanoTime() - start) / 1_000_000
            }
            assertTrue("${text.length} characters: $times ms", times.min() < 50)
        }
    }
}
