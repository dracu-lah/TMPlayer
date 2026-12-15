package com.tmplayer.data

import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The marks drawn over a Settings search result, and the in-memory index behind the instant filter. */
class SettingsSearchHighlightTest {

    @Before
    fun english() {
        Translator.use(Languages.ENGLISH)
    }

    private fun text(key: String): String = Translator.messages.text(key)

    @Test
    fun marksTheStartOfEveryWordTyped() {
        assertEquals(listOf(0..4), SettingsSearch.highlight("Audio language", "audio"))
        assertEquals(listOf(0..2, 6..9), SettingsSearch.highlight("Audio language", "aud lang"))
    }

    @Test
    fun foldsCaseAndAccentsWithoutMovingTheRanges() {
        assertEquals(listOf(0..3), SettingsSearch.highlight("Café mode", "CAFE"))
        assertEquals(listOf(5..7), SettingsSearch.highlight("Cafe Mode", "mod"))
    }

    @Test
    fun anApostropheInsideAWordIsStepped() {
        // "wallpaper's" reads as one word "wallpapers": typing "wallpapers" marks all of it.
        assertEquals(listOf(0..10), SettingsSearch.highlight("Wallpaper's", "wallpapers"))
    }

    @Test
    fun garbageMarksNothingAndNeverThrows() {
        assertTrue(SettingsSearch.highlight("", "x").isEmpty())
        assertTrue(SettingsSearch.highlight("Audio", "").isEmpty())
        assertTrue(SettingsSearch.highlight("Audio", "   ").isEmpty())
        assertTrue(SettingsSearch.highlight("Audio", "zzzz").isEmpty())
        assertTrue(SettingsSearch.highlight("Audio", "audiooooooooo").isEmpty())
        assertTrue(SettingsSearch.highlight("''' ,,, ---", "'").isEmpty())
        assertTrue(SettingsSearch.highlight("A😀B", "\uD83D").isEmpty())
        SettingsSearch.highlight("x".repeat(5000), "x".repeat(200))
    }

    @Test
    fun theIndexAnswersLikeMatchForEveryQuery() {
        val rows = SettingsMap.on(DeviceForm.Phone)
        val index = SettingsSearch.index(rows, DeviceForm.Phone, ::text)
        for (query in listOf("audio lang", "log out", "back up", "subtitle", "zzqx", "", "  ")) {
            assertEquals(
                query,
                SettingsSearch.match(query, rows, DeviceForm.Phone, ::text).map { it.row.id },
                index.match(query).map { it.row.id },
            )
        }
    }

    @Test
    fun aSynonymHitMarksOnlyTheWordsTheTitleHolds() {
        val rows = SettingsMap.on(DeviceForm.Phone)
        val hit = SettingsSearch.match("log out", rows, DeviceForm.Phone, ::text).first()
        assertEquals("sign_out", hit.row.id)
        // "log" is a synonym, not in the title: only "out" is marked.
        val marks = SettingsSearch.highlight(hit.title, "log out")
        assertEquals(listOf("out"), marks.map { hit.title.substring(it) })
    }

    @Test
    fun arabicHarakatAndHebrewNiqqudAreIgnored() {
        // "كَتَبَ" (with fatha) found by the bare letters, and the mark stays inside the range.
        assertEquals(listOf("\u0643\u064E\u062A\u064E\u0628\u064E".indices), SettingsSearch.highlight("\u0643\u064E\u062A\u064E\u0628\u064E", "\u0643\u062A\u0628"))
        val hebrew = "\u05E9\u05B8\u05C1\u05DC\u05D5\u05B9\u05DD"
        assertEquals(listOf(hebrew.indices), SettingsSearch.highlight(hebrew, "\u05E9\u05DC\u05D5\u05DD"))
        assertEquals(listOf("\u05E9\u05DC\u05D5\u05DD"), SettingsSearch.words("\u05E9\u05B8\u05C1\u05DC\u05D5\u05B9\u05DD"))
        assertEquals(listOf("\u0643\u062A\u0628"), SettingsSearch.words("\u0643\u064E\u062A\u064E\u0628\u064E"))
    }
}
