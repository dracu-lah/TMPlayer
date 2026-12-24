package com.tmplayer.ui.browse

import com.tmplayer.data.VideoFacets
import com.tmplayer.data.VideoFilter
import com.tmplayer.data.VideoSort
import com.tmplayer.data.WatchPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** A chat's grid is laid out again for a video newly started, not for a saved position that moved on. */
class ShelfInputsTest {

    private fun inputs(progress: Map<String, WatchPoint>) =
        shelfInputs(emptyList(), progress, true, VideoSort.Newest, emptyMap(), emptyMap<String, Unit>(), VideoFilter.All, VideoFacets.NONE, emptyMap(), 0)

    @Test
    fun `a position that moved on keeps the shelf`() {
        assertEquals(inputs(mapOf("1_2" to WatchPoint(10, 100))), inputs(mapOf("1_2" to WatchPoint(60, 100))))
    }

    @Test
    fun `a video newly started lays it out again`() {
        assertNotEquals(inputs(emptyMap()), inputs(mapOf("1_2" to WatchPoint(10, 100))))
    }
}
