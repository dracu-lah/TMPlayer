package com.tmplayer.ui.browse

import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatBackLabelTest {
    @Test
    fun backNamesTheTabItGoesTo() {
        val s = Translator.load("en")
        assertEquals(s.browseTabHome, chatBackLabel(s, null))
        assertEquals(s.browseTabHome, chatBackLabel(s, BrowseSection.of(BrowseTab.Home)))
        assertEquals(s.gridBackToChats, chatBackLabel(s, BrowseSection.of(BrowseTab.Chats)))
        assertEquals(s.commonBack, chatBackLabel(s, BrowseSection.of(BrowseTab.History)))
    }
}
