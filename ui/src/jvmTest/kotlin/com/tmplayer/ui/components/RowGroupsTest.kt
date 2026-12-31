package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RowGroupsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun place(first: Boolean, last: Boolean, later: Boolean = false) = GroupPlace(first, last, later)

    @Test
    fun `an empty list has no places`() {
        assertEquals(emptyList<GroupPlace>(), groupPlaces(emptyList()))
    }

    @Test
    fun `one row is a group on its own`() {
        assertEquals(listOf(GroupPlace.Alone), groupPlaces(listOf(2)))
    }

    @Test
    fun `one group is round at both ends only`() {
        assertEquals(
            listOf(place(first = true, last = false), place(first = false, last = false), place(first = false, last = true)),
            groupPlaces(listOf(1, 1, 1)),
        )
    }

    @Test
    fun `a new group starts where the number changes`() {
        assertEquals(
            listOf(
                place(first = true, last = true),
                place(first = true, last = false, later = true),
                place(first = false, last = true, later = true),
                place(first = true, last = true, later = true),
            ),
            groupPlaces(listOf(0, 2, 2, 0)),
        )
    }

    @Test
    fun `a folded row is no one's neighbour`() {
        val places = groupPlaces(listOf(0, 0, 1, 1), folded = setOf(1, 2))
        assertEquals(GroupPlace.Alone, places[0])
        assertEquals(place(first = true, last = true, later = true), places[3])
        // A whole group folded away leaves no wider gap behind it.
        assertEquals(GroupPlace.Alone, groupPlaces(listOf(0, 1), folded = setOf(0))[1])
    }

    @Test
    fun `the first row of a later group takes the wider gap, and none when folded`() {
        val later = place(first = true, last = true, later = true)
        rule.setContent {
            Column {
                for (form in listOf(DeviceForm.Phone, DeviceForm.Tv)) {
                    Box(Modifier.testTag("$form").groupedCard(later, form = form).fillMaxWidth().height(40.dp))
                }
                Box(Modifier.testTag("folded").groupedCard(later, form = DeviceForm.Phone).fillMaxWidth().height(0.dp))
            }
        }
        rule.onNodeWithTag("${DeviceForm.Phone}").assertHeightIsEqualTo(52.dp)
        rule.onNodeWithTag("${DeviceForm.Tv}").assertHeightIsEqualTo(56.dp)
        rule.onNodeWithTag("folded").assertHeightIsEqualTo(0.dp)
    }
}
