package com.tmplayer.ui.theme

import com.tmplayer.data.Effects
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Home offers the recommended settings, and that every language names the setting and the card. */
class EffectsNoticeTest {

    @Test
    fun `the card shows only with everything on, on a weak device that moves, never answered`() {
        for (due in listOf(false, true)) for (level in Effects.entries) for (weak in listOf(false, true)) for (still in listOf(false, true)) {
            val expected = due && level == Effects.Full && weak && !still
            assertEquals("$due $level $weak $still", expected, EffectsNotice.shows(due, level, weak, still))
        }
        assertTrue(EffectsNotice.shows(due = true, level = Effects.Full, weak = true, systemStill = false))
    }

    @Test
    fun `every locale has the setting and the card in its own words`() {
        val en = Translator.english()
        for (language in Languages.all) {
            val s = Translator.load(language.tag)
            val lines = listOf(s.settingsEffects, s.settingsEffectsCardTitle, s.settingsEffectsCardNo, s.settingsEffectsCardBody, s.effectsDetail(Effects.Full, false), s.effectsDetail(Effects.Full, true))
            assertTrue(language.tag, lines.all { it.isNotBlank() })
            assertFalse(language.tag, lines.any { '\u2013' in it || '\u2014' in it })
            if (language.tag != Languages.ENGLISH) assertNotEquals(language.tag, en.settingsEffects, s.settingsEffects)
            if (language.tag != Languages.ENGLISH) assertNotEquals(language.tag, en.settingsEffectsCardBody, s.settingsEffectsCardBody)
        }
    }
}
