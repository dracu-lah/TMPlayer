package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A listing arranged again under the remote: the focus stays on the card, or on the one that took it
 * in. The late match's own rule is CalmPageTest's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class LateShelfTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    /** The qualifiers alone do not make [FormFactor] say TV, and [returnTile] does nothing on touch. */
    @Before
    fun tv() = FormFactor.override(true)

    @After
    fun tearDown() = FormFactor.override(false)

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Lantern $id", sizeBytes = 900L * 1024 * 1024,
        durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    @Test
    fun `the card that took the focused one's copies in under a new key gets the remote`() {
        val one = video(1)
        val two = video(2)
        val three = video(3)
        val before = listOf<ShelfEntry>(ShelfEntry.File(one), ShelfEntry.File(two))
        val lead = three.copy(versions = listOf(three, two))
        val after = listOf<ShelfEntry>(ShelfEntry.File(one), ShelfEntry.File(lead))
        var listing by mutableStateOf(before)
        rule.setContent {
            val tileReturn = rememberTileReturn()
            val page = remember { CalmPage() }
            val now = listing
            val shown = rememberLateShelf<List<ShelfEntry>>(
                page = page,
                inputs = listOf(now),
                items = emptyList(),
                cards = { it },
                arrange = { now },
                tv = true,
                focused = { tileReturn.focused },
                request = tileReturn::request,
            )
            LazyVerticalGrid(GridCells.Fixed(2)) {
                items(shown.orEmpty(), key = { it.key }) { entry ->
                    Box(Modifier.size(100.dp).testTag(entry.key).returnTile(tileReturn, entry.key).focusable())
                }
            }
        }
        rule.onNodeWithTag(before[1].key).requestFocus()
        rule.waitForIdle()
        listing = after
        rule.waitForIdle()
        rule.onNodeWithTag(after[1].key).assertIsFocused()
    }
}
