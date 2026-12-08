package com.tmplayer.ui.browse

import com.tmplayer.data.NoPosterFilter
import com.tmplayer.data.VideoFilter
import com.tmplayer.data.VideoSort
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Messages
import com.tmplayer.i18n.Translator
import org.junit.Before
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug "No poster only" switch is absent by default, which is every release build: nothing
 * sets the hook there (its only implementation lives in the debug and preview source sets), so the
 * Sort menu has no such line and the grids apply no screen.
 */
class DebugGridToolsTest {

    private val s: Messages get() = Translator.messages

    @Before
    fun english() = Translator.use(Languages.ENGLISH)

    @After
    fun reset() {
        if (DebugGridTools.noPosterOnly) DebugGridTools.toggle()
        DebugGridTools.hook = null
    }

    private val hook = object : DebugGridHook {
        override val groupTitle = "Debug"
        override val noPosterLabel = "No poster only"
        override fun caption(why: NoPosterFilter.Why, title: String, year: Int?) = "$title $year $why"
    }

    private fun groups() = videoMenuGroups(VideoMenuState(VideoSort.Newest, VideoFilter.All, onSort = {}, onFilter = {}), s)

    @Test
    fun `without the hook the menu has no debug line and the grids apply no screen`() {
        assertNull(DebugGridTools.hook)
        assertFalse(DebugGridTools.available)
        assertFalse(groups().any { it.title == "Debug" })
        // The switch cannot be turned on without the hook.
        DebugGridTools.toggle()
        assertFalse(DebugGridTools.noPosterOnly)
        assertNull(DebugGridTools.screener())
        assertEquals(0, DebugGridTools.stamp)
    }

    @Test
    fun `with the hook the menu has one switch that turns the screen on and off`() {
        DebugGridTools.hook = hook
        val group = groups().single { it.title == "Debug" }
        val line = group.choices.single()
        assertEquals("No poster only", line.label)
        assertFalse(line.chosen)
        assertNull(DebugGridTools.screener())
        line.onPick()
        assertTrue(DebugGridTools.noPosterOnly)
        assertTrue(groups().single { it.title == "Debug" }.choices.single().chosen)
        assertTrue(DebugGridTools.screener() != null)
        assertTrue(DebugGridTools.stamp != 0)
        line.onPick()
        assertFalse(DebugGridTools.noPosterOnly)
        assertNull(DebugGridTools.screener())
    }
}
