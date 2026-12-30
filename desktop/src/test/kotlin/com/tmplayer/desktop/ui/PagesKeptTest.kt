package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Test

/** Home keeps its place while another page is looked at (ux-basics finding 9). */
@OptIn(ExperimentalTestApi::class)
class PagesKeptTest {

    @Test
    fun `a page left and opened again stands where it was`() = runComposeUiTest {
        var shown by mutableStateOf(Destination.Home)
        setContent {
            val pages = rememberPages()
            pages.SaveableStateProvider(shown.name) {
                LazyColumn(Modifier.size(200.dp).testTag("page")) {
                    items(100) { Text("${shown.name} $it", Modifier.height(40.dp)) }
                }
            }
        }
        onNodeWithTag("page").performScrollToIndex(60)
        shown = Destination.History
        waitForIdle()
        onNodeWithText("History 0").assertIsDisplayed()
        shown = Destination.Home
        waitForIdle()
        onNodeWithText("Home 60").assertIsDisplayed()
    }
}
